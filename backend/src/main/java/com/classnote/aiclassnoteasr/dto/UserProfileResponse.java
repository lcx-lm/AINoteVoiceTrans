package com.classnote.aiclassnoteasr.dto;

import com.classnote.aiclassnoteasr.entity.User;

public record UserProfileResponse(
        String id,
        String username,
        String realName,
        String studentId,
        String college,
        String phone,
        String gender,
        int dailyJobLimit,
        int dailyGenerateLimit,
        long dailyTokenLimit,
        long createdAt
) {

    public static UserProfileResponse from(User user) {
        return new UserProfileResponse(
                user.getId(),
                user.getUsername(),
                user.getRealName(),
                user.getStudentId(),
                user.getCollege(),
                user.getPhone(),
                user.getGender(),
                user.getDailyJobLimit(),
                user.getDailyGenerateLimit(),
                user.getDailyTokenLimit(),
                user.getCreatedAt()
        );
    }
}
