package com.classnote.aiclassnoteasr.dto;

import com.classnote.aiclassnoteasr.entity.AudioPart;

public record AudioPartResponse(
        String id,
        String lectureUid,
        int audioRevision,
        int partIndex,
        int expectedPartCount,
        String sha256,
        long sizeBytes,
        String mimeType,
        long startMs,
        long durationMs,
        long overlapBeforeMs,
        long createdAt
) {

    public static AudioPartResponse from(AudioPart part) {
        return new AudioPartResponse(
                part.getId(),
                part.getLectureUid(),
                part.getAudioRevision(),
                part.getPartIndex(),
                part.getExpectedPartCount(),
                part.getSha256(),
                part.getSizeBytes(),
                part.getMimeType(),
                part.getStartMs(),
                part.getDurationMs(),
                part.getOverlapBeforeMs(),
                part.getCreatedAt()
        );
    }
}