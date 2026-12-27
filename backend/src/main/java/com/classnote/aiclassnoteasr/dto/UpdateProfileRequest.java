package com.classnote.aiclassnoteasr.dto;

import jakarta.validation.constraints.Size;

/** 修改资料：真实姓名 / 学号 / 学院 / 手机号 / 性别（各字段可为空表示不改）。 */
public record UpdateProfileRequest(
        @Size(max = 32, message = "昵称长度不能超过 32 位")
        String username,

        @Size(max = 64, message = "真实姓名不能超过 64 位")
        String realName,

        @Size(max = 32, message = "学号不能超过 32 位")
        String studentId,

        @Size(max = 64, message = "学院名称不能超过 64 位")
        String college,

        @Size(max = 32, message = "手机号不能超过 32 位")
        String phone,

        @Size(max = 8, message = "性别不能超过 8 位")
        String gender
) {
}
