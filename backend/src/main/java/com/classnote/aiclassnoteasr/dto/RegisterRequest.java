package com.classnote.aiclassnoteasr.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank(message = "用户名不能为空")
        @Pattern(
                regexp = "^[\\p{L}\\p{N}_]{3,32}$",
                message = "用户名只能包含字母、数字、下划线，长度为 3-32 位"
        )
        String username,

        @Size(max = 64, message = "真实姓名不能超过 64 位")
        String realName,

        @Size(max = 32, message = "学号长度不能超过 32 位")
        String studentId,

        @Size(max = 64, message = "学院名称不能超过 64 位")
        String college,

        @Size(max = 32, message = "手机号不能超过 32 位")
        String phone,

        @NotBlank(message = "密码不能为空")
        @Size(min = 6, max = 64, message = "密码长度必须为 6-64 位")
        String password
) {
}
