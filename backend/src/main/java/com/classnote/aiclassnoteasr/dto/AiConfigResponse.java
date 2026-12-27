package com.classnote.aiclassnoteasr.dto;

import java.util.List;

public record AiConfigResponse(
        String mode,
        String provider,
        String baseUrl,
        String model,
        boolean hasApiKey,
        String apiKeyMasked,
        Integer temperatureMilli,
        Integer maxOutputTokens,
        String defaultProvider,
        String defaultBaseUrl,
        String defaultModel,
        List<String> allowedModels,
        boolean defaultConfigured,
        /** 用户自定义保存的服务商列表（不含明文 Key）。 */
        List<ProviderView> providers,
        /** 当前自定义服务商 id（mode=custom 时可能非空）。 */
        String providerId
) {

    /** 服务商列表里的公开信息，永远不包含明文 apiKey。 */
    public record ProviderView(
            String id,
            String name,
            String provider,
            String baseUrl,
            String model,
            boolean hasApiKey,
            String apiKeyMasked
    ) {
    }
}
