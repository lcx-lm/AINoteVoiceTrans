package com.classnote.aiclassnoteasr.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RefreshRequest(
        @NotBlank(message = "refreshToken 不能为空")
        @Size(max = 512, message = "refreshToken 长度不能超过 512 位")
        String refreshToken
) {
}