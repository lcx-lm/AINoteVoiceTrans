package com.classnote.aiclassnoteasr.service.ai;

import com.classnote.aiclassnoteasr.common.ApiException;
import com.classnote.aiclassnoteasr.common.ErrorCode;
import com.classnote.aiclassnoteasr.config.AiProperties;
import com.classnote.aiclassnoteasr.dto.AiConfigRequest;
import com.classnote.aiclassnoteasr.dto.AiConfigResponse;
import com.classnote.aiclassnoteasr.dto.AiConfigTestResponse;
import com.classnote.aiclassnoteasr.entity.UserAiConfig;
import com.classnote.aiclassnoteasr.mapper.UserAiConfigMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class UserAiConfigService {

    public static final String MODE_DEFAULT = "default";
    public static final String MODE_CUSTOM = "custom";

    private static final String CHAT_COMPLETIONS_SUFFIX = "/chat/completions";
    private static final Map<String, String> PRESET_BASE_URLS = Map.of(
            "deepseek", "https://api.deepseek.com",
            "openai", "https://api.openai.com/v1",
            "siliconflow", "https://api.siliconflow.cn/v1",
            "openrouter", "https://openrouter.ai/api/v1",
            "dashscope", "https://dashscope.aliyuncs.com/compatible-mode/v1",
            "custom", ""
    );

    private final UserAiConfigMapper mapper;
    private final AiProperties aiProperties;
    private final ObjectMapper objectMapper;
    private final SecretKeySpec secretKey;
    private final SecureRandom secureRandom = new SecureRandom();
    private final RestClient testRestClient;

    public UserAiConfigService(UserAiConfigMapper mapper, AiProperties aiProperties,
                               ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.aiProperties = aiProperties;
        this.objectMapper = objectMapper;

        String rawSecret = aiProperties.getConfigSecret();
        if (isBlank(rawSecret)) {
            rawSecret = "classnote-local-ai-config-secret-change-me";
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(rawSecret.getBytes(StandardCharsets.UTF_8));
            this.secretKey = new SecretKeySpec(digest, "AES");
        } catch (Exception e) {
            throw new IllegalStateException("初始化 AI 配置加密密钥失败", e);
        }

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(8_000);
        factory.setReadTimeout(15_000);
        this.testRestClient = RestClient.builder().requestFactory(factory).build();
    }

    public AiConfigResponse getConfig(String userId) {
        AiProperties.Llm global = aiProperties.getLlm();
        UserAiConfig row = isBlank(userId) ? null : mapper.findByUserId(userId);
        String mode = row != null && MODE_CUSTOM.equals(row.getMode()) ? MODE_CUSTOM : MODE_DEFAULT;
        boolean hasKey = row != null && !isBlank(row.getApiKeyCipher());
        String masked = MODE_CUSTOM.equals(mode) && hasKey
                ? "****" + (row.getApiKeyLast4() == null ? "" : row.getApiKeyLast4()) : null;
        return new AiConfigResponse(
                mode,
                row == null ? null : row.getProvider(),
                row == null ? null : row.getBaseUrl(),
                row == null ? null : row.getModel(),
                MODE_CUSTOM.equals(mode) && hasKey,
                masked,
                row == null ? null : row.getTemperatureMilli(),
                row == null ? null : row.getMaxOutputTokens(),
                global.getProvider(),
                deriveBaseUrl(global.getEndpoint()),
                global.getModel(),
                allowedModels(),
                !isBlank(global.getApiKey())
                        && !global.getApiKey().toUpperCase(Locale.ROOT).startsWith("CHANGE_ME")
        );
    }

    public AiConfigResponse saveConfig(String userId, AiConfigRequest request) {
        if (isBlank(userId)) {
            throw new ApiException(ErrorCode.UNAUTHENTICATED, "未登录");
        }
        if (request == null) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "配置内容不能为空");
        }
        String mode = normalizeMode(request.mode());
        UserAiConfig existing = mapper.findByUserId(userId);
        long now = System.currentTimeMillis();

        UserAiConfig row = new UserAiConfig();
        row.setUserId(userId);
        row.setMode(mode);
        row.setCreatedAt(existing != null && existing.getCreatedAt() != null
                ? existing.getCreatedAt() : now);
        row.setUpdatedAt(now);

        if (MODE_DEFAULT.equals(mode)) {
            String model = trimToEmpty(request.model());
            if (!model.isEmpty() && !allowedModels().contains(model)
                    && !model.equals(aiProperties.getLlm().getModel())) {
                throw new ApiException(ErrorCode.VALIDATION_ERROR, "该模型不在系统允许的模型列表中");
            }
            row.setModel(model.isEmpty() ? null : model);
        } else {
            String provider = normalizeProvider(request.provider());
            String baseUrl = normalizeBaseUrl(provider, request.baseUrl());
            String model = trimToEmpty(request.model());
            if (model.isEmpty()) {
                throw new ApiException(ErrorCode.VALIDATION_ERROR, "请填写模型名称");
            }
            if (model.length() > 128) {
                throw new ApiException(ErrorCode.VALIDATION_ERROR, "模型名称过长");
            }

            String apiKey = trimToEmpty(request.apiKey());
            String cipher;
            String last4;
            if (!apiKey.isEmpty()) {
                cipher = encrypt(apiKey);
                last4 = apiKey.length() <= 4 ? apiKey : apiKey.substring(apiKey.length() - 4);
            } else if (existing != null && !isBlank(existing.getApiKeyCipher())) {
                cipher = existing.getApiKeyCipher();
                last4 = existing.getApiKeyLast4();
            } else {
                throw new ApiException(ErrorCode.VALIDATION_ERROR, "请填写 API Key");
            }

            row.setProvider(provider);
            row.setBaseUrl(baseUrl);
            row.setModel(model);
            row.setApiKeyCipher(cipher);
            row.setApiKeyLast4(last4);
            row.setTemperatureMilli(validateTemperature(request.temperatureMilli()));
            row.setMaxOutputTokens(validateMaxTokens(request.maxOutputTokens()));
        }

        mapper.upsert(row);
        return getConfig(userId);
    }

    public AiConfigResponse resetConfig(String userId) {
        if (isBlank(userId)) {
            throw new ApiException(ErrorCode.UNAUTHENTICATED, "未登录");
        }
        mapper.deleteByUserId(userId);
        return getConfig(userId);
    }

    /** 解析当前用户实际应使用的 LLM 配置：自定义配置优先，否则回退系统默认。 */
    public LlmConfig resolve(String userId) {
        AiProperties.Llm global = aiProperties.getLlm();
        UserAiConfig row = isBlank(userId) ? null : mapper.findByUserId(userId);
        if (row != null && MODE_CUSTOM.equals(row.getMode())) {
            String key;
            try {
                key = decrypt(row.getApiKeyCipher());
            } catch (Exception e) {
                throw new AiCallException("AI_CONFIG_INVALID",
                        "自定义 AI 密钥无法解析，请到「我的 → 设置 → AI 模型设置」重新填写", false);
            }
            return new LlmConfig(
                    row.getProvider(),
                    row.getBaseUrl(),
                    buildChatEndpoint(row.getBaseUrl()),
                    key,
                    row.getModel(),
                    valueOrDefault(row.getTemperatureMilli(), global.getTemperatureMilli()),
                    valueOrDefault(row.getMaxOutputTokens(), global.getMaxOutputTokens()),
                    global.getTimeoutSeconds()
            );
        }
        String model = row != null && !isBlank(row.getModel())
                ? row.getModel() : global.getModel();
        return new LlmConfig(
                global.getProvider(),
                deriveBaseUrl(global.getEndpoint()),
                global.getEndpoint(),
                global.getApiKey(),
                model,
                global.getTemperatureMilli(),
                global.getMaxOutputTokens(),
                global.getTimeoutSeconds()
        );
    }

    /** 测试当前表单（或已保存配置）能否正常访问模型服务，不落库。 */
    public AiConfigTestResponse testConfig(String userId, AiConfigRequest request) {
        UserAiConfig existing = isBlank(userId) ? null : mapper.findByUserId(userId);
        String requestedMode = request == null ? null : trimToEmpty(request.mode());
        String mode = requestedMode.isEmpty()
                ? (existing != null && MODE_CUSTOM.equals(existing.getMode()) ? MODE_CUSTOM : MODE_DEFAULT)
                : normalizeMode(requestedMode);

        LlmConfig candidate;
        if (MODE_DEFAULT.equals(mode)) {
            AiProperties.Llm global = aiProperties.getLlm();
            String requestedModel = request == null ? "" : trimToEmpty(request.model());
            if (!requestedModel.isEmpty() && !allowedModels().contains(requestedModel)
                    && !requestedModel.equals(global.getModel())) {
                throw new ApiException(ErrorCode.VALIDATION_ERROR, "该模型不在系统允许的模型列表中");
            }
            String model = !requestedModel.isEmpty()
                    ? requestedModel
                    : (existing != null && !isBlank(existing.getModel())
                    ? existing.getModel() : global.getModel());
            candidate = new LlmConfig(
                    global.getProvider(),
                    deriveBaseUrl(global.getEndpoint()),
                    global.getEndpoint(),
                    global.getApiKey(),
                    model,
                    global.getTemperatureMilli(),
                    global.getMaxOutputTokens(),
                    global.getTimeoutSeconds()
            );
        } else {
            if (request == null) {
                throw new ApiException(ErrorCode.VALIDATION_ERROR, "配置内容不能为空");
            }
            String provider = normalizeProvider(request.provider());
            String baseUrl = normalizeBaseUrl(provider, request.baseUrl());
            String model = trimToEmpty(request.model());
            if (model.isEmpty()) {
                throw new ApiException(ErrorCode.VALIDATION_ERROR, "请填写模型名称");
            }
            String apiKey = trimToEmpty(request.apiKey());
            if (apiKey.isEmpty() && existing != null && !isBlank(existing.getApiKeyCipher())) {
                try {
                    apiKey = decrypt(existing.getApiKeyCipher());
                } catch (Exception ignored) {
                    apiKey = "";
                }
            }
            if (apiKey.isEmpty()) {
                return new AiConfigTestResponse(false, "请先填写 API Key", List.of(), 0L);
            }
            candidate = new LlmConfig(
                    provider,
                    baseUrl,
                    buildChatEndpoint(baseUrl),
                    apiKey,
                    model,
                    valueOrDefault(request.temperatureMilli(), aiProperties.getLlm().getTemperatureMilli()),
                    valueOrDefault(request.maxOutputTokens(), aiProperties.getLlm().getMaxOutputTokens()),
                    aiProperties.getLlm().getTimeoutSeconds()
            );
        }

        if (isBlank(candidate.endpoint()) || isBlank(candidate.apiKey())
                || candidate.apiKey().toUpperCase(Locale.ROOT).startsWith("CHANGE_ME")) {
            return new AiConfigTestResponse(false, "未配置模型服务地址或 API Key", List.of(), 0L);
        }

        long start = System.currentTimeMillis();
        try {
            List<String> models = fetchModels(candidate.baseUrl(), candidate.apiKey());
            if (models != null) {
                long latency = System.currentTimeMillis() - start;
                return new AiConfigTestResponse(true,
                        "连接成功，可用模型 " + models.size() + " 个", models, latency);
            }
            minimalChat(candidate);
            long latency = System.currentTimeMillis() - start;
            return new AiConfigTestResponse(true,
                    "连接成功（该服务商不支持模型列表，已通过对话测试）", List.of(), latency);
        } catch (RestClientResponseException e) {
            return new AiConfigTestResponse(false, mapTestHttpError(e.getStatusCode().value()),
                    List.of(), System.currentTimeMillis() - start);
        } catch (ResourceAccessException e) {
            return new AiConfigTestResponse(false, "连接超时或网络不可达，请检查 Base URL",
                    List.of(), System.currentTimeMillis() - start);
        } catch (Exception e) {
            return new AiConfigTestResponse(false, "连接失败：" + safeMessage(e),
                    List.of(), System.currentTimeMillis() - start);
        }
    }

    private List<String> fetchModels(String baseUrl, String apiKey) throws Exception {
        try {
            String raw = testRestClient.get()
                    .uri(buildModelsUrl(baseUrl))
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(String.class);
            List<String> models = new ArrayList<>();
            if (isBlank(raw)) {
                return models;
            }
            JsonNode root = objectMapper.readTree(raw);
            JsonNode data = root.path("data");
            if (data.isArray()) {
                for (JsonNode item : data) {
                    String id = item.path("id").asText("");
                    if (!id.isBlank()) {
                        models.add(id);
                    }
                }
            } else if (root.isArray()) {
                for (JsonNode item : root) {
                    String id = item.isTextual() ? item.asText("") : item.path("id").asText("");
                    if (!id.isBlank()) {
                        models.add(id);
                    }
                }
            }
            return models;
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            if (status == 404 || status == 405) {
                return null;
            }
            throw e;
        }
    }

    private void minimalChat(LlmConfig config) throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", config.model());
        payload.put("max_tokens", 16);
        payload.put("messages", List.of(Map.of("role", "user", "content", "hi")));
        String json = objectMapper.writeValueAsString(payload);
        testRestClient.post()
                .uri(config.endpoint())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + config.apiKey())
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(json)
                .retrieve()
                .body(String.class);
    }

    private String mapTestHttpError(int status) {
        if (status == 401 || status == 403) {
            return "API Key 无效或没有权限（HTTP " + status + "）";
        }
        if (status == 404) {
            return "服务地址或模型不存在（HTTP 404）";
        }
        if (status == 429) {
            return "请求过于频繁或额度不足（HTTP 429）";
        }
        if (status >= 500) {
            return "服务商暂时不可用（HTTP " + status + "）";
        }
        return "服务商拒绝请求（HTTP " + status + "）";
    }

    private String normalizeMode(String raw) {
        String mode = trimToEmpty(raw).toLowerCase(Locale.ROOT);
        if (MODE_CUSTOM.equals(mode)) {
            return MODE_CUSTOM;
        }
        return MODE_DEFAULT;
    }

    private String normalizeProvider(String raw) {
        String provider = trimToEmpty(raw).toLowerCase(Locale.ROOT);
        if (provider.isEmpty() || !PRESET_BASE_URLS.containsKey(provider)) {
            return "custom";
        }
        return provider;
    }

    private String normalizeBaseUrl(String provider, String raw) {
        String base = trimToEmpty(raw);
        if (base.isEmpty()) {
            String preset = PRESET_BASE_URLS.get(provider);
            if (preset != null && !preset.isEmpty()) {
                base = preset;
            }
        }
        if (base.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "请填写服务地址 Base URL");
        }
        base = stripTrailingSlash(base);
        if (base.endsWith(CHAT_COMPLETIONS_SUFFIX)) {
            base = base.substring(0, base.length() - CHAT_COMPLETIONS_SUFFIX.length());
            base = stripTrailingSlash(base);
        }
        URI uri;
        try {
            uri = URI.create(base);
        } catch (Exception e) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "服务地址格式不正确");
        }
        String scheme = uri.getScheme();
        if (scheme == null
                || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))
                || isBlank(uri.getHost())) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "服务地址需以 http:// 或 https:// 开头");
        }
        if (base.length() > 512) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "服务地址过长");
        }
        return base;
    }

    private static String deriveBaseUrl(String endpoint) {
        if (isBlank(endpoint)) {
            return "";
        }
        String base = stripTrailingSlash(endpoint.trim());
        if (base.endsWith(CHAT_COMPLETIONS_SUFFIX)) {
            base = base.substring(0, base.length() - CHAT_COMPLETIONS_SUFFIX.length());
        }
        return stripTrailingSlash(base);
    }

    private static String buildChatEndpoint(String baseUrl) {
        String base = stripTrailingSlash(baseUrl == null ? "" : baseUrl.trim());
        if (base.endsWith(CHAT_COMPLETIONS_SUFFIX)) {
            return base;
        }
        return base + CHAT_COMPLETIONS_SUFFIX;
    }

    private static String buildModelsUrl(String baseUrl) {
        return stripTrailingSlash(baseUrl == null ? "" : baseUrl.trim()) + "/models";
    }

    private List<String> allowedModels() {
        List<String> configured = aiProperties.getLlm().getAllowedModels();
        List<String> models = new ArrayList<>();
        if (configured != null) {
            for (String model : configured) {
                if (!isBlank(model) && !models.contains(model.trim())) {
                    models.add(model.trim());
                }
            }
        }
        if (models.isEmpty()) {
            models.add("deepseek-chat");
            models.add("deepseek-reasoner");
        }
        return models;
    }

    private Integer validateTemperature(Integer value) {
        if (value == null) {
            return null;
        }
        if (value < 0 || value > 2000) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "temperature 需在 0 到 2 之间");
        }
        return value;
    }

    private Integer validateMaxTokens(Integer value) {
        if (value == null) {
            return null;
        }
        if (value < 16 || value > 32768) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "max_tokens 需在 16 到 32768 之间");
        }
        return value;
    }

    private String encrypt(String plain) {
        try {
            byte[] iv = new byte[12];
            secureRandom.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, new GCMParameterSpec(128, iv));
            byte[] encrypted = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[iv.length + encrypted.length];
            System.arraycopy(iv, 0, out, 0, iv.length);
            System.arraycopy(encrypted, 0, out, iv.length, encrypted.length);
            return Base64.getEncoder().encodeToString(out);
        } catch (Exception e) {
            throw new IllegalStateException("AI 密钥加密失败", e);
        }
    }

    private String decrypt(String cipherText) throws Exception {
        byte[] all = Base64.getDecoder().decode(cipherText);
        if (all.length < 13) {
            throw new IllegalArgumentException("cipher text too short");
        }
        byte[] iv = new byte[12];
        byte[] encrypted = new byte[all.length - 12];
        System.arraycopy(all, 0, iv, 0, iv.length);
        System.arraycopy(all, iv.length, encrypted, 0, encrypted.length);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, secretKey, new GCMParameterSpec(128, iv));
        return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
    }

    private static int valueOrDefault(Integer value, int fallback) {
        return value == null ? fallback : value;
    }

    private static String stripTrailingSlash(String value) {
        String result = value;
        while (result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }

    private static String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String safeMessage(Exception e) {
        String message = e.getMessage();
        return isBlank(message) ? e.getClass().getSimpleName() : message;
    }
}
