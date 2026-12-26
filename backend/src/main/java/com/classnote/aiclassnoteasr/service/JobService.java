package com.classnote.aiclassnoteasr.service;

import com.classnote.aiclassnoteasr.common.ApiException;
import com.classnote.aiclassnoteasr.common.ErrorCode;
import com.classnote.aiclassnoteasr.dto.CreateJobRequest;
import com.classnote.aiclassnoteasr.dto.JobListResponse;
import com.classnote.aiclassnoteasr.dto.JobResponse;
import com.classnote.aiclassnoteasr.entity.AudioPart;
import com.classnote.aiclassnoteasr.entity.Job;
import com.classnote.aiclassnoteasr.entity.User;
import com.classnote.aiclassnoteasr.mapper.AudioPartMapper;
import com.classnote.aiclassnoteasr.mapper.JobMapper;
import com.classnote.aiclassnoteasr.mapper.LectureRefMapper;
import com.classnote.aiclassnoteasr.mapper.UserMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class JobService {

    private static final Pattern LECTURE_UID_PATTERN =
            Pattern.compile("^[A-Za-z0-9_-]{1,36}$");
    private static final Set<String> ALLOWED_STATUSES =
            Set.of("QUEUED", "RUNNING", "DONE", "FAILED", "CANCELED");

    private final JobMapper jobMapper;
    private final AudioPartMapper audioPartMapper;
    private final LectureRefMapper lectureRefMapper;
    private final UserMapper userMapper;
    private final UsageService usageService;
    private final ObjectMapper objectMapper;

    public JobService(
            JobMapper jobMapper,
            AudioPartMapper audioPartMapper,
            LectureRefMapper lectureRefMapper,
            UserMapper userMapper,
            UsageService usageService,
            ObjectMapper objectMapper
    ) {
        this.jobMapper = jobMapper;
        this.audioPartMapper = audioPartMapper;
        this.lectureRefMapper = lectureRefMapper;
        this.userMapper = userMapper;
        this.usageService = usageService;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public CreateOutcome create(String userId, CreateJobRequest request) {
        String clientRequestId = request.clientRequestId().trim();
        String lectureUid = normalizeLectureUid(request.lectureUid());
        String jobType = request.jobType().trim().toUpperCase(Locale.ROOT);

        String summaryAngle = blankToDefault(request.summaryAngle(), "general");
        String language = blankToDefault(request.language(), "zh");
        String asrProvider = blankToNull(request.asrProvider());

        Integer audioRevision = null;
        String audioManifestHash = null;
        String textInputHash = null;
        String normalizedText = null;

        if ("LECTURE_PROCESS".equals(jobType)) {
            if (request.audioRevision() == null || request.audioRevision() < 1) {
                throw validation(
                        "LECTURE_PROCESS 必须提供 audioRevision 且 >= 1",
                        "audioRevision"
                );
            }
            audioRevision = request.audioRevision();
            audioManifestHash = buildManifestHash(userId, lectureUid, audioRevision);
        } else if ("TEXT_SUMMARY".equals(jobType)) {
            if (request.audioRevision() != null) {
                throw validation("TEXT_SUMMARY 不能提供 audioRevision", "audioRevision");
            }
            normalizedText = request.text() == null ? "" : request.text().strip();
            if (normalizedText.isEmpty()) {
                throw validation("TEXT_SUMMARY 必须提供 text", "text");
            }
            textInputHash = sha256(normalizedText);
        } else {
            throw validation(
                    "jobType 只支持 LECTURE_PROCESS 或 TEXT_SUMMARY",
                    "jobType"
            );
        }

        Map<String, Object> config = new LinkedHashMap<>();
        config.put("summaryAngle", summaryAngle);
        config.put("language", language);
        if (asrProvider != null) {
            config.put("asrProvider", asrProvider);
        }

        String configSnapshot;
        try {
            configSnapshot = objectMapper.writeValueAsString(config);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("任务配置序列化失败", e);
        }

        String processingConfigHash = sha256(jobType + "|" + configSnapshot);
        String requestHash = sha256(String.join("|",
                jobType,
                lectureUid,
                audioRevision == null ? "" : String.valueOf(audioRevision),
                audioManifestHash == null ? "" : audioManifestHash,
                textInputHash == null ? "" : textInputHash,
                processingConfigHash
        ));

        // 锁住用户行，串行化同一用户的创建请求，避免额度并发超限
        User lockedUser = userMapper.findByIdForUpdate(userId);
        if (lockedUser == null) {
            throw new ApiException(ErrorCode.UNAUTHENTICATED);
        }

        Job existing = jobMapper.findByClientRequestId(userId, clientRequestId);
        if (existing != null) {
            return replayOrConflict(existing, requestHash);
        }

        usageService.assertCanCreateJob(lockedUser);

        long now = System.currentTimeMillis();

        // 先保证 lecture_refs 存在，再插入任务，满足外键约束
        lectureRefMapper.upsert(userId, lectureUid, now);

        Job job = new Job();
        job.setId(UUID.randomUUID().toString());
        job.setUserId(userId);
        job.setLectureUid(lectureUid);
        job.setJobType(jobType);
        job.setAudioRevision(audioRevision);
        job.setAudioManifestHash(audioManifestHash);
        job.setTextInputHash(textInputHash);
        job.setProcessingConfigHash(processingConfigHash);
        job.setConfigSnapshot(configSnapshot);
        job.setStatus("QUEUED");
        job.setProgress(0);
        job.setAttempts(0);
        job.setMaxAttempts(3);
        job.setManualRetryCount(0);
        job.setClientRequestId(clientRequestId);
        job.setRequestHash(requestHash);
        job.setCancelRequested(false);
        job.setResultAvailable(false);
        job.setCreatedAt(now);
        job.setUpdatedAt(now);

        try {
            jobMapper.insert(job);
        } catch (DuplicateKeyException e) {
            Job concurrent = jobMapper.findByClientRequestId(userId, clientRequestId);
            if (concurrent != null) {
                return replayOrConflict(concurrent, requestHash);
            }
            throw new ApiException(ErrorCode.INTERNAL_ERROR, "任务创建失败");
        }

        if ("TEXT_SUMMARY".equals(jobType)) {
            jobMapper.insertTextInput(
                    job.getId(),
                    normalizedText,
                    normalizedText.length(),
                    textInputHash,
                    now,
                    now + 24L * 60 * 60 * 1000
            );
        }

        return new CreateOutcome(JobResponse.from(job), true);
    }

    public JobResponse get(String userId, String jobId) {
        return JobResponse.from(findOwned(userId, jobId));
    }

    public JobListResponse list(
            String userId,
            String rawLectureUid,
            String rawStatus,
            Long before,
            int limit
    ) {
        String lectureUid = (rawLectureUid == null || rawLectureUid.isBlank())
                ? null
                : normalizeLectureUid(rawLectureUid);

        String status = (rawStatus == null || rawStatus.isBlank())
                ? null
                : rawStatus.trim().toUpperCase(Locale.ROOT);
        if (status != null && !ALLOWED_STATUSES.contains(status)) {
            throw validation("status 不合法", "status");
        }
        if (before != null && before <= 0) {
            throw validation("before 必须大于 0", "before");
        }

        int safeLimit = Math.max(1, Math.min(limit, 100));
        List<Job> rows = jobMapper.list(
                userId, lectureUid, status, before, safeLimit + 1);

        boolean hasMore = rows.size() > safeLimit;
        if (hasMore) {
            rows = rows.subList(0, safeLimit);
        }

        List<JobResponse> items = rows.stream()
                .map(JobResponse::from)
                .toList();
        Long nextBefore = hasMore && !rows.isEmpty()
                ? rows.get(rows.size() - 1).getCreatedAt()
                : null;

        return new JobListResponse(items, hasMore, nextBefore);
    }

    @Transactional
    public JobResponse cancel(String userId, String jobId) {
        Job job = findOwned(userId, jobId);
        String status = job.getStatus();

        if ("CANCELED".equals(status)) {
            return JobResponse.from(job);
        }

        long now = System.currentTimeMillis();

        if ("QUEUED".equals(status)) {
            if (jobMapper.cancelQueued(jobId, userId, now) == 1) {
                return JobResponse.from(findOwned(userId, jobId));
            }
            throw new ApiException(ErrorCode.JOB_NOT_CANCELABLE);
        }

        if ("RUNNING".equals(status)) {
            if (job.isCancelRequested()) {
                return JobResponse.from(job);
            }
            if (jobMapper.requestCancelRunning(jobId, userId, now) == 1) {
                return JobResponse.from(findOwned(userId, jobId));
            }
        }

        throw new ApiException(ErrorCode.JOB_NOT_CANCELABLE);
    }

    @Transactional
    public JobResponse retry(String userId, String jobId) {
        Job job = findOwned(userId, jobId);
        if (!"FAILED".equals(job.getStatus())) {
            throw new ApiException(ErrorCode.JOB_NOT_RETRYABLE);
        }

        if (jobMapper.retryFailed(jobId, userId, System.currentTimeMillis()) != 1) {
            throw new ApiException(ErrorCode.JOB_NOT_RETRYABLE);
        }

        return JobResponse.from(findOwned(userId, jobId));
    }

    private Job findOwned(String userId, String jobId) {
        Job job = jobMapper.findByIdAndUserId(jobId, userId);
        if (job == null) {
            throw new ApiException(ErrorCode.JOB_NOT_FOUND);
        }
        return job;
    }

    private CreateOutcome replayOrConflict(Job existing, String requestHash) {
        if (requestHash.equals(existing.getRequestHash())) {
            return new CreateOutcome(JobResponse.from(existing), false);
        }
        throw new ApiException(ErrorCode.JOB_REQUEST_CONFLICT);
    }

    private String buildManifestHash(String userId, String lectureUid, int audioRevision) {
        List<AudioPart> parts = audioPartMapper.findByRevision(
                userId, lectureUid, audioRevision);

        if (parts.isEmpty()) {
            throw new ApiException(ErrorCode.AUDIO_NOT_READY);
        }

        int expected = parts.get(0).getExpectedPartCount();
        if (parts.size() != expected) {
            throw new ApiException(
                    ErrorCode.AUDIO_NOT_READY,
                    ErrorCode.AUDIO_NOT_READY.getDefaultMessage(),
                    Map.of("expectedPartCount", expected, "uploadedCount", parts.size())
            );
        }

        StringBuilder sb = new StringBuilder();
        for (AudioPart part : parts) {
            sb.append(part.getPartIndex()).append(':')
                    .append(part.getSha256()).append(':')
                    .append(part.getSizeBytes()).append(':')
                    .append(part.getStartMs()).append(':')
                    .append(part.getDurationMs()).append(':')
                    .append(part.getOverlapBeforeMs()).append('\n');
        }
        return sha256(sb.toString());
    }

    private String normalizeLectureUid(String raw) {
        if (raw == null || !LECTURE_UID_PATTERN.matcher(raw).matches()) {
            throw validation(
                    "lectureUid 只允许字母、数字、下划线和短横线，长度 1-36",
                    "lectureUid"
            );
        }
        return raw;
    }

    private ApiException validation(String message, String field) {
        return new ApiException(
                ErrorCode.VALIDATION_ERROR,
                message,
                Map.of("field", field)
        );
    }

    private String blankToDefault(String value, String defaultValue) {
        return (value == null || value.isBlank()) ? defaultValue : value.trim();
    }

    private String blankToNull(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }

    private String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    public record CreateOutcome(JobResponse job, boolean created) {
    }
}