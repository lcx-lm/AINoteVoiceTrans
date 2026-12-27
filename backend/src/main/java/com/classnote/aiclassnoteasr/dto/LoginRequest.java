package com.classnote.aiclassnoteasr.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LoginRequest(
        @Size(max = 32, message = "学号长度不能超过 32 位")
        String username,

        @NotBlank(message = "学号不能为空")
        @Size(max = 32, message = "学号长度不能超过 32 位")
        String studentId,

        @Size(max = 64, message = "学院名称不能超过 64 位")
        String college,

        @NotBlank(message = "密码不能为空")
        @Size(max = 64, message = "密码长度不能超过 64 位")
        String password
) {
}