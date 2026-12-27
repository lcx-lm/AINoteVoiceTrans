package com.classnote.aiclassnoteasr.controller;

import com.classnote.aiclassnoteasr.common.ApiResponse;
import com.classnote.aiclassnoteasr.dto.AuthResponse;
import com.classnote.aiclassnoteasr.dto.ForgotPasswordRequest;
import com.classnote.aiclassnoteasr.dto.ResetPasswordRequest;
import com.classnote.aiclassnoteasr.dto.LoginRequest;
import com.classnote.aiclassnoteasr.dto.RefreshRequest;
import com.classnote.aiclassnoteasr.dto.RegisterRequest;
import com.classnote.aiclassnoteasr.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    public ApiResponse<AuthResponse> register(@Valid @RequestBody RegisterRequest request) {
        return ApiResponse.ok(authService.register(request));
    }

    @PostMapping("/login")
    public ApiResponse<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        return ApiResponse.ok(authService.login(request));
    }

    @PostMapping("/refresh")
    public ApiResponse<AuthResponse> refresh(@Valid @RequestBody RefreshRequest request) {
        return ApiResponse.ok(authService.refresh(request.refreshToken()));
    }

    /** 忘记密码第一步：姓名+学号+手机号核对，返回 resetToken。 */
    @PostMapping("/forgot-password/verify")
    public ApiResponse<Map<String, Object>> forgotPasswordVerify(
            @Valid @RequestBody ForgotPasswordRequest request) {
        String token = authService.verifyPasswordReset(request);
        return ApiResponse.ok(Map.of("resetToken", token));
    }

    /** 忘记密码第二步：凭 resetToken 设置新密码（两次输入需一致）。 */
    @PostMapping("/forgot-password/reset")
    public ApiResponse<Map<String, Object>> forgotPasswordReset(
            @Valid @RequestBody ResetPasswordRequest request) {
        authService.resetPassword(request.resetToken(), request.newPassword(), request.confirmPassword());
        return ApiResponse.ok(Map.of("success", true));
    }

    @PostMapping("/logout")
    public ApiResponse<Map<String, Object>> logout(@Valid @RequestBody RefreshRequest request) {
        authService.logout(request.refreshToken());
        return ApiResponse.ok(Map.of("message", "已退出登录"));
    }
}