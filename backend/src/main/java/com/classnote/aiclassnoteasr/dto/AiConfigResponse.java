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
        boolean defaultConfigured
) {
}
