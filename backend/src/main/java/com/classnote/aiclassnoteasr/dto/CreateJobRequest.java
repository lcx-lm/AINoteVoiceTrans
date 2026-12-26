package com.classnote.aiclassnoteasr.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateJobRequest(
        @NotBlank(message = "clientRequestId 不能为空")
        @Size(max = 128, message = "clientRequestId 长度不能超过 128 位")
        String clientRequestId,

        @NotBlank(message = "jobType 不能为空")
        String jobType,

        @NotBlank(message = "lectureUid 不能为空")
        String lectureUid,

        Integer audioRevision,

        @Size(max = 64, message = "summaryAngle 长度不能超过 64 位")
        String summaryAngle,

        @Size(max = 16, message = "language 长度不能超过 16 位")
        String language,

        @Size(max = 64, message = "asrProvider 长度不能超过 64 位")
        String asrProvider,

        @Size(max = 200000, message = "text 长度不能超过 200000 位")
        String text
) {
}