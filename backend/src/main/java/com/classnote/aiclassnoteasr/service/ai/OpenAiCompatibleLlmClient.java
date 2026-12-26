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

        String body;
        try {
            body = doPost(payload, config);
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            if ((status == 400 || status == 422) && payload.containsKey("response_format")) {
                payload.remove("response_format");
                try {
                    body = doPost(payload, config);
                } catch (RestClientResponseException retryError) {
                    throw mapHttpError(retryError);
                } catch (ResourceAccessException retryNetwork) {
                    throw new AiCallException("LLM_TIMEOUT", "LLM 请求超时或网络连接失败", true);
                }
            } else {
                throw mapHttpError(e);
            }
        } catch (ResourceAccessException e) {
            throw new AiCallException("LLM_TIMEOUT", "LLM 请求超时或网络连接失败", true);
        }

        return parseResponse(body);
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
        if (isBlank(body)) {
            throw new AiCallException("LLM_UPSTREAM_ERROR", "LLM 未返回内容", true);
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(body);
        } catch (Exception e) {
            throw new AiCallException("LLM_UPSTREAM_ERROR", "LLM 响应不是合法 JSON", true);
        }

        JsonNode contentNode = root.path("choices").path(0).path("message").path("content");
        String content = contentNode.isTextual() ? contentNode.asText("") : "";
        if (content.isBlank()) {
            throw new AiCallException("LLM_OUTPUT_INVALID", "LLM 未返回有效内容", true);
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
        return new LlmResult(content, inputTokens, outputTokens, totalTokens);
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
