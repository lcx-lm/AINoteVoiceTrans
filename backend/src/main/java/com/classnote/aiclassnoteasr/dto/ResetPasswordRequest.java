package com.classnote.aiclassnoteasr.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 忘记密码第二步：重置口令 + 新密码 + 确认密码。 */
public record ResetPasswordRequest(
        @NotBlank(message = "请先完成身份核对")
        String resetToken,

        @NotBlank(message = "请输入新密码")
        @Size(max = 64, message = "密码长度不能超过 64 位")
        String newPassword,

        @NotBlank(message = "请再次输入新密码")
        String confirmPassword
) {
}
