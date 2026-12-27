package com.classnote.aiclassnoteasr.controller;

import com.classnote.aiclassnoteasr.common.ApiException;
import com.classnote.aiclassnoteasr.common.ApiResponse;
import com.classnote.aiclassnoteasr.common.ErrorCode;
import com.classnote.aiclassnoteasr.dto.UpdateProfileRequest;
import com.classnote.aiclassnoteasr.dto.UserProfileResponse;
import com.classnote.aiclassnoteasr.entity.User;
import com.classnote.aiclassnoteasr.mapper.UserMapper;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users")
public class UserController {

    private final UserMapper userMapper;

    public UserController(UserMapper userMapper) {
        this.userMapper = userMapper;
    }

    @GetMapping("/me")
    public ApiResponse<UserProfileResponse> me(Authentication authentication) {
        User user = (User) authentication.getPrincipal();
        return ApiResponse.ok(UserProfileResponse.from(user));
    }

    /** 修改个人资料：真实姓名 / 学号 / 学院 / 手机号 / 性别。 */
    @PutMapping("/me/profile")
    public ApiResponse<UserProfileResponse> updateProfile(
            Authentication authentication, @Valid @RequestBody UpdateProfileRequest request) {
        User user = (User) authentication.getPrincipal();
        if (user == null) {
            throw new ApiException(ErrorCode.UNAUTHENTICATED, "未登录");
        }
        String username = valueOrFallback(request.username(), user.getUsername());
        if (username == null || username.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "昵称不能为空");
        }
        if (!username.matches("^[\\p{L}\\p{N}_]{3,32}$")) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "用户名只能包含字母、数字、下划线，长度为 3-32 位");
        }
        if (!username.equals(user.getUsername()) && userMapper.findByUsername(username) != null) {
            throw new ApiException(ErrorCode.USERNAME_ALREADY_EXISTS);
        }
        String realName = valueOrFallback(request.realName(), user.getRealName());
        String studentId = valueOrFallback(request.studentId(), user.getStudentId());
        String college = valueOrFallback(request.college(), user.getCollege());
        String phone = valueOrFallback(request.phone(), user.getPhone());
        String gender = valueOrFallback(request.gender(), user.getGender());
        userMapper.updateProfile(user.getId(), username, realName, studentId, college, phone, gender);
        User updated = userMapper.findById(user.getId());
        return ApiResponse.ok(UserProfileResponse.from(updated == null ? user : updated));
    }

    private String valueOrFallback(String value, String fallback) {
        return value == null ? fallback : value.trim();
    }
}
