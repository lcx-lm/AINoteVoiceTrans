package com.classnote.aiclassnoteasr.dto;

import com.classnote.aiclassnoteasr.entity.User;

public record UserProfileResponse(
        String id,
        String username,
        int dailyJobLimit,
        int dailyGenerateLimit,
        long dailyTokenLimit,
        long createdAt
) {

    public static UserProfileResponse from(User user) {
        return new UserProfileResponse(
                user.getId(),
                user.getUsername(),
                user.getDailyJobLimit(),
                user.getDailyGenerateLimit(),
                user.getDailyTokenLimit(),
                user.getCreatedAt()
        );
    }
}