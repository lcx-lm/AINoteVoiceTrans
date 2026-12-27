package com.classnote.aiclassnoteasr.dto;

public record AuthResponse(
        String accessToken,
        String refreshToken,
        String tokenType,
        long expiresIn,
        UserSummary user
) {

    public record UserSummary(
            String id,
            String username,
            String studentId,
            String college,
            String realName,
            String phone
    ) {
    }
}