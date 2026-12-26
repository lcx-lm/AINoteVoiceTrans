package com.classnote.aiclassnoteasr.dto;

import com.classnote.aiclassnoteasr.entity.Job;

public record JobResponse(
        String id,
        String lectureUid,
        String jobType,
        Integer audioRevision,
        String status,
        String stage,
        int progress,
        int attempts,
        int maxAttempts,
        int manualRetryCount,
        String clientRequestId,
        boolean cancelRequested,
        Long cancelRequestedAt,
        String errorCode,
        String failMessage,
        boolean resultAvailable,
        String resultHash,
        long createdAt,
        long updatedAt,
        Long startedAt,
        Long finishedAt,
        Long ackedAt
) {

    public static JobResponse from(Job job) {
        return new JobResponse(
                job.getId(),
                job.getLectureUid(),
                job.getJobType(),
                job.getAudioRevision(),
                job.getStatus(),
                job.getStage(),
                job.getProgress(),
                job.getAttempts(),
                job.getMaxAttempts(),
                job.getManualRetryCount(),
                job.getClientRequestId(),
                job.isCancelRequested(),
                job.getCancelRequestedAt(),
                job.getErrorCode(),
                job.getFailMessage(),
                job.isResultAvailable(),
                job.getResultHash(),
                job.getCreatedAt(),
                job.getUpdatedAt(),
                job.getStartedAt(),
                job.getFinishedAt(),
                job.getAckedAt()
        );
    }
}