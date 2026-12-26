package com.classnote.aiclassnoteasr.dto;

public record AiConfigRequest(
        String mode,
        String provider,
        String baseUrl,
        String model,
        String apiKey,
        Integer temperatureMilli,
        Integer maxOutputTokens
) {
}
