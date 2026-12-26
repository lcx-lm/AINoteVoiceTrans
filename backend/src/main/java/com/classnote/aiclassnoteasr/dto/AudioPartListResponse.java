package com.classnote.aiclassnoteasr.dto;

import java.util.List;

public record AudioPartListResponse(
        String lectureUid,
        int audioRevision,
        int expectedPartCount,
        int uploadedCount,
        boolean complete,
        List<AudioPartResponse> parts
) {
}