package com.classnote.aiclassnoteasr.service.ai;

import com.classnote.aiclassnoteasr.config.AiProperties;
import com.classnote.aiclassnoteasr.dto.ChatTurn;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class OpenAiCompatibleLlmClient implements LlmClient {

    private static final int MAX_HISTORY_TURNS = 12;
    private static final int MAX_HISTORY_TURN_CHARS = 4000;
    /** 推理模型会先消耗思考 token：JSON 任务被截断时直接重试（同一上下文上加大预算并关闭思考）。 */
    private static final int MAX_STRUCTURED_RETRY = 2;
    private static final int REASONING_BUDGET_STEP = 2000;

    private final AiProperties properties;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public OpenAiCompatibleLlmClient(AiProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(10_000);
        factory.setReadTimeout(Math.max(10, properties.getLlm().getTimeoutSeconds()) * 1000);
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    @Override
    public LlmResult complete(LlmConfig config, String systemPrompt, String userPrompt) {
        validateConfig(config);
        Map<String, Object> payload = buildPayload(config, systemPrompt, userPrompt);
        payload.put("response_format", Map.of("type", "json_object"));

        payload.put("thinking", Map.of("type", "disabled"));
        String body = postJson(payload, config);

        for (int attempt = 0; attempt <= MAX_STRUCTURED_RETRY; attempt++) {
            ResponseInfo info = inspect(body);
            if (!info.truncated && !info.emptyContent) {
                return info.result;
            }
            if (attempt == MAX_STRUCTURED_RETRY) {
                break;
            }
            //推理模型会把 token 先花在思考上导致最终 content 为空或被截断：抬高本次预算再重试一次
            widenBudget(payload, config);
            body = postJson(payload, config);
        }
        throw new AiCallException("LLM_OUTPUT_INVALID", "LLM 未返回有效内容", true);
    }

    private String postJson(Map<String, Object> payload, LlmConfig config) {
        try {
            return doPost(payload, config);
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            if ((status == 400 || status == 422) && payload.remove("response_format") != null) {
                try {
                    return doPost(payload, config);
                } catch (RestClientResponseException retryError) {
                    throw mapHttpError(retryError);
                } catch (ResourceAccessException retryNetwork) {
                    throw new AiCallException("LLM_TIMEOUT", "LLM 请求超时或网络连接失败", true);
                }
            }
            throw mapHttpError(e);
        } catch (ResourceAccessException e) {
            throw new AiCallException("LLM_TIMEOUT", "LLM 请求超时或网络连接失败", true);
        }
    }

    /** 把本次请求的 max_tokens 抬高一档（上限 8192），给正文留出足够空间。 */
    private void widenBudget(Map<String, Object> payload, LlmConfig config) {
        int current = config.maxOutputTokens() > 0 ? config.maxOutputTokens() : 2048;
        payload.put("max_tokens", Math.min(8192, current + REASONING_BUDGET_STEP));
    }

    @Override
    public LlmResult completeChat(LlmConfig config, String systemPrompt, String userPrompt) {
        return completeChat(config, systemPrompt, null, userPrompt);
    }

    @Override
    public LlmResult completeChat(LlmConfig config, String systemPrompt, List<ChatTurn> history,
                                  String userPrompt) {
        validateConfig(config);
        Map<String, Object> payload = buildChatPayload(config, systemPrompt, history, userPrompt);
        String body;
        try {
            body = doPost(payload, config);
        } catch (RestClientResponseException e) {
            throw mapHttpError(e);
        } catch (ResourceAccessException e) {
            throw new AiCallException("LLM_TIMEOUT", "LLM 请求超时或网络连接失败", true);
        }
        return parseResponse(body);
    }

    private void validateConfig(LlmConfig config) {
        if (config == null || isBlank(config.endpoint()) || isBlank(config.apiKey())
                || config.apiKey().toUpperCase().startsWith("CHANGE_ME")) {
            throw new AiCallException("AI_NOT_CONFIGURED", "未配置 LLM 密钥或端点", false);
        }
    }

    private Map<String, Object> buildPayload(LlmConfig config, String systemPrompt, String userPrompt) {
        List<Map<String, String>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", systemPrompt));
        messages.add(Map.of("role", "user", "content", userPrompt));
        return buildPayload(config, messages);
    }

    private Map<String, Object> buildChatPayload(LlmConfig config, String systemPrompt,
                                                 List<ChatTurn> history, String userPrompt) {
        List<Map<String, String>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", systemPrompt));
        if (history != null && !history.isEmpty()) {
            int start = Math.max(0, history.size() - MAX_HISTORY_TURNS);
            for (int i = start; i < history.size(); i++) {
                ChatTurn turn = history.get(i);
                if (turn == null || turn.role() == null || turn.content() == null) {
                    continue;
                }
                String role = "assistant".equals(turn.role()) ? "assistant" : "user";
                String content = turn.content().strip();
                if (content.isEmpty()) {
                    continue;
                }
                if (content.length() > MAX_HISTORY_TURN_CHARS) {
                    content = content.substring(0, MAX_HISTORY_TURN_CHARS) + "…";
                }
                messages.add(Map.of("role", role, "content", content));
            }
        }
        messages.add(Map.of("role", "user", "content", userPrompt));
        return buildPayload(config, messages);
    }

    private Map<String, Object> buildPayload(LlmConfig config, List<Map<String, String>> messages) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", config.model());
        payload.put("temperature", Math.max(0, config.temperatureMilli()) / 1000.0);
        payload.put("max_tokens", config.maxOutputTokens());
        payload.put("messages", messages);
        return payload;
    }

    private String doPost(Map<String, Object> payload, LlmConfig config) {
        String json;
        try {
            json = objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            throw new IllegalStateException("LLM 请求序列化失败", e);
        }
        return restClient.post()
                .uri(config.endpoint())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + config.apiKey())
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(json)
                .retrieve()
                .body(String.class);
    }

    private AiCallException mapHttpError(RestClientResponseException e) {
        int status = e.getStatusCode().value();
        if (status == 401 || status == 403) {
            return new AiCallException("LLM_AUTH_FAILED",
                    "LLM 服务鉴权失败（HTTP " + status + "）", false);
        }
        if (status == 429 || status >= 500) {
            return new AiCallException("LLM_UPSTREAM_ERROR",
                    "LLM 上游服务暂时不可用（HTTP " + status + "）", true);
        }
        return new AiCallException("LLM_BAD_REQUEST",
                "LLM 请求被上游拒绝（HTTP " + status + "）", false);
    }

    private LlmResult parseResponse(String body) {
        ResponseInfo info = inspect(body);
        if (info.emptyContent) {
            throw new AiCallException("LLM_OUTPUT_INVALID", "LLM 未返回有效内容", true);
        }
        return info.result;
    }

    /**
     * 统一解析上游响应并识别「推理截断」：最终回答为空时，若 finish_reason=length
     * 说明 max_tokens 被思考过程耗尽，调用方应加大预算重试，而不是当成内容无效。
     */
    private ResponseInfo inspect(String body) {
        if (isBlank(body)) {
            throw new AiCallException("LLM_UPSTREAM_ERROR", "LLM 未返回内容", true);
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(body);
        } catch (Exception e) {
            throw new AiCallException("LLM_UPSTREAM_ERROR", "LLM 响应不是合法 JSON", true);
        }

        JsonNode choice = root.path("choices").path(0);
        String finishReason = choice.path("finish_reason").asText("");
        JsonNode contentNode = choice.path("message").path("content");
        String content = contentNode.isTextual() ? contentNode.asText("") : "";
        if (content.isBlank()) {
            return new ResponseInfo(null, "length".equals(finishReason), true);
        }

        JsonNode usage = root.path("usage");
        Integer inputTokens = intOrNull(usage.get("prompt_tokens"));
        Integer outputTokens = intOrNull(usage.get("completion_tokens"));
        Integer totalTokens = intOrNull(usage.get("total_tokens"));
        if (inputTokens == null) {
            inputTokens = intOrNull(usage.get("input_tokens"));
        }
        if (outputTokens == null) {
            outputTokens = intOrNull(usage.get("output_tokens"));
        }
        if (totalTokens == null && (inputTokens != null || outputTokens != null)) {
            totalTokens = (inputTokens == null ? 0 : inputTokens)
                    + (outputTokens == null ? 0 : outputTokens);
        }
        return new ResponseInfo(new LlmResult(content, inputTokens, outputTokens, totalTokens),
                "length".equals(finishReason), false);
    }

    private static final class ResponseInfo {
        final LlmResult result;
        final boolean truncated;
        final boolean emptyContent;

        ResponseInfo(LlmResult result, boolean truncated, boolean emptyContent) {
            this.result = result;
            this.truncated = truncated;
            this.emptyContent = emptyContent;
        }
    }

    private Integer intOrNull(JsonNode node) {
        if (node == null || node.isNull() || !node.isNumber()) {
            return null;
        }
        return node.asInt();
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
