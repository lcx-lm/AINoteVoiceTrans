package com.classnote.aiclassnoteasr.dto;

public record AiConfigRequest(
        String mode,
        String provider,
        String baseUrl,
        String model,
        String apiKey,
        Integer temperatureMilli,
        Integer maxOutputTokens,
        /** 引用已保存的自定义服务商 id（可选）：带上它时不用重复传密钥。 */
        String providerId
) {
}
