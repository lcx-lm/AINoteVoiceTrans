package com.classnote.aiclassnoteasr.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 忘记密码：用户名 / 学号 + 学院，用于核对身份。 */
public record ForgotPasswordRequest(
        @NotBlank(message = "请输入用户名或学号")
        @Size(max = 128, message = "账号过长")
        String account,

        @Size(max = 64, message = "学院名称过长")
        String college,

        @Size(max = 32, message = "手机号过长")
        String phone
) {
}
