package com.classnote.aiclassnoteasr.dto;

public record SmsCodeResponse(
        int expiresInSeconds,
        String demoCode
) {
}
