package com.classnote.aiclassnoteasr.dto;

/**
 * 新增/编辑一条用户自定义服务商的请求体。
 * apiKey 为空时（编辑场景）沿用已保存的密钥。
 */
public record AiProviderRequest(
        String name,
        String provider,
        String baseUrl,
        String model,
        String apiKey,
        Integer temperatureMilli,
        Integer maxOutputTokens
) {
}
