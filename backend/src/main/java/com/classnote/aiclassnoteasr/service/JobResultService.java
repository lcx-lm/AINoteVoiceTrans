package com.classnote.aiclassnoteasr.service;

import com.classnote.aiclassnoteasr.common.ApiException;
import com.classnote.aiclassnoteasr.common.ErrorCode;
import com.classnote.aiclassnoteasr.dto.AckRequest;
import com.classnote.aiclassnoteasr.dto.JobResponse;
import com.classnote.aiclassnoteasr.dto.JobResultResponse;
import com.classnote.aiclassnoteasr.entity.Job;
import com.classnote.aiclassnoteasr.entity.JobResult;
import com.classnote.aiclassnoteasr.mapper.JobMapper;
import com.classnote.aiclassnoteasr.mapper.JobResultMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

@Service
public class JobResultService {

    private final JobMapper jobMapper;
    private final JobResultMapper jobResultMapper;
    private final ObjectMapper objectMapper;

    public JobResultService(
            JobMapper jobMapper,
            JobResultMapper jobResultMapper,
            ObjectMapper objectMapper
    ) {
        this.jobMapper = jobMapper;
        this.jobResultMapper = jobResultMapper;
        this.objectMapper = objectMapper;
    }

    public JobResultResponse getResult(String userId, String jobId) {
        Job job = findOwnedJob(userId, jobId);
        ensureResultAvailable(job);

        JobResult result = jobResultMapper.findByJobId(jobId);
        if (result == null || result.getPurgedAt() != null) {
            throw new ApiException(ErrorCode.JOB_RESULT_NOT_READY);
        }

        JsonNode resultJson;
        try {
            resultJson = objectMapper.readTree(result.getResultJson());
        } catch (Exception e) {
            throw new ApiException(ErrorCode.INTERNAL_ERROR, "任务结果数据损坏");
        }

        return new JobResultResponse(
                jobId,
                result.getResultSchemaVersion(),
                result.getResultHash(),
                resultJson,
                result.getCreatedAt(),
                result.getAckClientTime()
        );
    }

    @Transactional
    public JobResponse ack(String userId, String jobId, AckRequest request) {
        Job job = findOwnedJob(userId, jobId);
        ensureResultAvailable(job);

        if (job.getAckedAt() != null) {
            return JobResponse.from(job);
        }

        JobResult result = jobResultMapper.findByJobId(jobId);
        if (result == null || result.getPurgedAt() != null) {
            throw new ApiException(ErrorCode.JOB_RESULT_NOT_READY);
        }

        long now = System.currentTimeMillis();
        Long clientTime = request == null ? null : request.clientTime();
        if (clientTime != null && clientTime <= 0) {
            throw new ApiException(
                    ErrorCode.VALIDATION_ERROR,
                    "clientTime 必须大于 0",
                    Map.of("field", "clientTime")
            );
        }
        long effectiveClientTime = clientTime == null ? now : clientTime;

        int updated = jobMapper.markAcked(jobId, userId, now);
        if (updated == 1) {
            jobResultMapper.markAckClientTime(jobId, effectiveClientTime);
        }

        Job latest = findOwnedJob(userId, jobId);
        if (latest.getAckedAt() == null) {
            throw new ApiException(ErrorCode.JOB_RESULT_NOT_READY);
        }
        return JobResponse.from(latest);
    }

    private Job findOwnedJob(String userId, String jobId) {
        Job job = jobMapper.findByIdAndUserId(jobId, userId);
        if (job == null) {
            throw new ApiException(ErrorCode.JOB_NOT_FOUND);
        }
        return job;
    }

    private void ensureResultAvailable(Job job) {
        if (!"DONE".equals(job.getStatus()) || !job.isResultAvailable()
                || job.getResultHash() == null || job.getResultHash().isBlank()) {
            throw new ApiException(ErrorCode.JOB_RESULT_NOT_READY);
        }
    }
}
