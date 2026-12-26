package com.classnote.aiclassnoteasr.service.ai;

public record LlmConfig(
        String provider,
        String baseUrl,
        String endpoint,
        String apiKey,
        String model,
        int temperatureMilli,
        int maxOutputTokens,
        int timeoutSeconds
) {
}
