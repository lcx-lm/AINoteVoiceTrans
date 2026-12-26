package com.classnote.aiclassnoteasr.service;

import com.classnote.aiclassnoteasr.config.AiProperties;
import com.classnote.aiclassnoteasr.entity.AudioPart;
import com.classnote.aiclassnoteasr.entity.UsageEvent;
import com.classnote.aiclassnoteasr.entity.WorkerJob;
import com.classnote.aiclassnoteasr.mapper.AudioPartMapper;
import com.classnote.aiclassnoteasr.mapper.JobDataMapper;
import com.classnote.aiclassnoteasr.mapper.JobWorkerMapper;
import com.classnote.aiclassnoteasr.service.ai.AiCallException;
import com.classnote.aiclassnoteasr.service.ai.AsrClient;
import com.classnote.aiclassnoteasr.service.ai.AsrResult;
import com.classnote.aiclassnoteasr.service.ai.AsrSegment;
import com.classnote.aiclassnoteasr.service.ai.LlmCallUsage;
import com.classnote.aiclassnoteasr.service.ai.LlmConfig;
import com.classnote.aiclassnoteasr.service.ai.SummaryData;
import com.classnote.aiclassnoteasr.service.ai.SummaryService;
import com.classnote.aiclassnoteasr.service.ai.UserAiConfigService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

@Service
public class JobWorker {

    private static final Logger log = LoggerFactory.getLogger(JobWorker.class);
    private static final Set<String> SUPPORTED_ASR_PROVIDERS =
            Set.of("siliconflow", "silicon_flow", "silicon-flow", "openai_compatible", "openai-compatible");

    private final JobClaimService jobClaimService;
    private final JobWorkerMapper jobWorkerMapper;
    private final JobDataMapper jobDataMapper;
    private final AudioPartMapper audioPartMapper;
    private final AudioFileStorage audioFileStorage;
    private final AsrClient asrClient;
    private final SummaryService summaryService;
    private final UsageService usageService;
    private final UserAiConfigService userAiConfigService;
    private final AiProperties aiProperties;
    private final ObjectMapper objectMapper;

    private final ScheduledExecutorService heartbeatScheduler = Executors.newScheduledThreadPool(2, r -> {
        Thread thread = new Thread(r, "classnote-heartbeat");
        thread.setDaemon(true);
        return thread;
    });

    public JobWorker(
            JobClaimService jobClaimService,
            JobWorkerMapper jobWorkerMapper,
            JobDataMapper jobDataMapper,
            AudioPartMapper audioPartMapper,
            AudioFileStorage audioFileStorage,
            AsrClient asrClient,
            SummaryService summaryService,
            UsageService usageService,
            UserAiConfigService userAiConfigService,
            AiProperties aiProperties,
            ObjectMapper objectMapper
    ) {
        this.jobClaimService = jobClaimService;
        this.jobWorkerMapper = jobWorkerMapper;
        this.jobDataMapper = jobDataMapper;
        this.audioPartMapper = audioPartMapper;
        this.audioFileStorage = audioFileStorage;
        this.asrClient = asrClient;
        this.summaryService = summaryService;
        this.usageService = usageService;
        this.userAiConfigService = userAiConfigService;
        this.aiProperties = aiProperties;
        this.objectMapper = objectMapper;
    }

    @Scheduled(fixedDelayString = "${app.ai.worker.poll-interval-ms:2000}")
    public void poll() {
        if (!aiProperties.getWorker().isEnabled()) {
            return;
        }

        WorkerJob job;
        try {
            job = jobClaimService.claimNext();
        } catch (Exception e) {
            log.error("领取任务失败", e);
            return;
        }
        if (job == null) {
            return;
        }

        log.info("开始处理任务 jobId={} type={} attempt={}/{}",
                job.getId(), job.getJobType(), job.getAttempts(), job.getMaxAttempts());
        ScheduledFuture<?> heartbeatFuture = startHeartbeat(job);
        try {
            process(job);
        } catch (LeaseLostException e) {
            log.warn("任务租约已丢失，停止处理 jobId={}", job.getId());
        } catch (Exception e) {
            log.error("Worker 未预期异常 jobId={}", job.getId(), e);
        } finally {
            heartbeatFuture.cancel(false);
            log.info("结束处理任务 jobId={} attempt={}/{}",
                    job.getId(), job.getAttempts(), job.getMaxAttempts());
        }
    }

    private ScheduledFuture<?> startHeartbeat(WorkerJob job) {
        return heartbeatScheduler.scheduleAtFixedRate(() -> {
            try {
                long now = System.currentTimeMillis();
                int updated = jobWorkerMapper.heartbeat(
                        job.getId(), job.getLeaseToken(), now + jobClaimService.leaseMs(), now);
                if (updated != 1) {
                    log.warn("任务心跳续租失败 jobId={}", job.getId());
                }
            } catch (Exception e) {
                log.warn("任务心跳异常 jobId={}", job.getId(), e);
            }
        }, 5, 5, TimeUnit.SECONDS);
    }

    @PreDestroy
    public void shutdownHeartbeat() {
        heartbeatScheduler.shutdownNow();
    }

    private void process(WorkerJob job) {
        String stage = "LECTURE_PROCESS".equals(job.getJobType()) ? "TRANSCRIBING" : "SUMMARIZING";
        try {
            checkControl(job);
            usageService.assertCanRunJob(job.getUserId());

            JsonNode config = readConfig(job);
            String language = config.path("language").asText(aiProperties.getAsr().getLanguage());
            String summaryAngle = config.path("summaryAngle").asText("general");

            SummaryData summary;
            String transcript = null;
            List<TranscriptPart> transcriptParts = List.of();

            if ("LECTURE_PROCESS".equals(job.getJobType())) {
                stage = "TRANSCRIBING";
                checkAsrProvider(config.path("asrProvider").asText(""));
                List<AudioPart> parts = loadAudioParts(job);
                List<String> texts = new ArrayList<>();
                List<TranscriptPart> partResults = new ArrayList<>();

                for (int i = 0; i < parts.size(); i++) {
                    checkControl(job);
                    AudioPart part = parts.get(i);
                    AsrResult asrResult = transcribePart(job, part);
                    texts.add(asrResult.text());
                    partResults.addAll(toTranscriptParts(part, asrResult));

                    int progress = 5 + (int) Math.round((i + 1) * 60.0 / parts.size());
                    updateProgress(job, "TRANSCRIBING", Math.min(65, progress));
                }

                transcript = String.join("\n", texts).strip();
                transcriptParts = partResults;
                if (transcript.isEmpty()) {
                    throw new AiCallException("ASR_EMPTY_RESULT",
                            "未识别到有效人声，请靠近麦克风重新录音", false);
                }

                stage = "SUMMARIZING";
                checkControl(job);
                updateProgress(job, "SUMMARIZING", 70);
                LlmConfig llmConfig = userAiConfigService.resolve(job.getUserId());
                summary = summaryService.summarize(
                        llmConfig,
                        transcript,
                        summaryAngle,
                        language,
                        llmUsageConsumer(job, llmConfig),
                        () -> usageService.assertCanCallLlm(job.getUserId())
                );
            } else if ("TEXT_SUMMARY".equals(job.getJobType())) {
                stage = "SUMMARIZING";
                String text = jobDataMapper.findTextContent(job.getId(), System.currentTimeMillis());
                if (text == null || text.isBlank()) {
                    throw new AiCallException("TEXT_INPUT_MISSING", "文本输入不存在、已过期或已清理", false);
                }
                updateProgress(job, "SUMMARIZING", 30);
                LlmConfig llmConfig = userAiConfigService.resolve(job.getUserId());
                summary = summaryService.summarize(
                        llmConfig,
                        text,
                        summaryAngle,
                        language,
                        llmUsageConsumer(job, llmConfig),
                        () -> usageService.assertCanCallLlm(job.getUserId())
                );
            } else {
                throw new AiCallException("UNSUPPORTED_JOB_TYPE", "不支持的任务类型", false);
            }

            stage = "FINALIZING";
            checkControl(job);
            updateProgress(job, "FINALIZING", 95);

            long now = System.currentTimeMillis();
            ResultPayload payload = new ResultPayload(
                    1,
                    SummaryService.PROMPT_VERSION,
                    job.getJobType(),
                    job.getLectureUid(),
                    summary.title(),
                    summary.summary(),
                    summary.keyPoints(),
                    summary.actionItems(),
                    summary.keywords(),
                    transcript,
                    transcriptParts,
                    now
            );
            String resultJson = objectMapper.writeValueAsString(payload);
            String resultHash = sha256(resultJson);
            jobDataMapper.upsertResult(job.getId(), resultJson, resultHash, now);

            int updated = jobWorkerMapper.markDone(job.getId(), job.getLeaseToken(), resultHash, now);
            if (updated != 1) {
                throw new LeaseLostException();
            }
            log.info("任务完成 jobId={}", job.getId());
        } catch (LeaseLostException e) {
            throw e;
        } catch (JobCanceledException e) {
            long now = System.currentTimeMillis();
            jobWorkerMapper.markCanceled(job.getId(), job.getLeaseToken(), now);
            log.info("任务已取消 jobId={}", job.getId());
        } catch (AiCallException e) {
            fail(job, stage, e.getCode(), e.getMessage(), e.isRetryable());
        } catch (Exception e) {
            log.error("任务执行异常 jobId={} stage={}", job.getId(), stage, e);
            fail(job, stage, "WORKER_ERROR", "任务处理失败", true);
        }
    }

    private JsonNode readConfig(WorkerJob job) {
        try {
            if (job.getConfigSnapshot() == null || job.getConfigSnapshot().isBlank()) {
                return objectMapper.createObjectNode();
            }
            return objectMapper.readTree(job.getConfigSnapshot());
        } catch (Exception e) {
            throw new AiCallException("JOB_CONFIG_INVALID", "任务配置不是合法 JSON", false);
        }
    }

    private void checkAsrProvider(String provider) {
        if (provider == null || provider.isBlank()) {
            return;
        }
        String normalized = provider.trim().toLowerCase(Locale.ROOT);
        if (!SUPPORTED_ASR_PROVIDERS.contains(normalized)) {
            throw new AiCallException("ASR_PROVIDER_UNSUPPORTED",
                    "当前服务端未实现该 ASR 服务商：" + provider, false);
        }
    }

    private List<AudioPart> loadAudioParts(WorkerJob job) {
        if (job.getAudioRevision() == null || job.getAudioRevision() < 1) {
            throw new AiCallException("AUDIO_NOT_READY", "任务缺少音频版本", false);
        }
        List<AudioPart> parts = audioPartMapper.findByRevision(
                job.getUserId(), job.getLectureUid(), job.getAudioRevision());
        if (parts.isEmpty()) {
            throw new AiCallException("AUDIO_NOT_READY", "音频分片尚未上传", false);
        }
        int expected = parts.get(0).getExpectedPartCount();
        if (parts.size() != expected) {
            throw new AiCallException("AUDIO_NOT_READY",
                    "音频分片不完整：期望 " + expected + " 段，实际 " + parts.size() + " 段", false);
        }
        return parts;
    }

    private AsrResult transcribePart(WorkerJob job, AudioPart part) {
        String key = "asr:part:" + part.getPartIndex() + ":" + part.getSha256();
        String checkpoint = jobDataMapper.findCheckpoint(job.getId(), key);
        if (checkpoint != null && !checkpoint.isBlank()) {
            try {
                return objectMapper.readValue(checkpoint, AsrResult.class);
            } catch (Exception e) {
                log.warn("ASR checkpoint 无法解析，将重新转写 jobId={} part={}",
                        job.getId(), part.getPartIndex());
            }
        }

        Path path = audioFileStorage.resolve(part.getStoragePath());
        if (!Files.exists(path)) {
            throw new AiCallException("AUDIO_FILE_MISSING",
                    "音频文件不存在：第 " + part.getPartIndex() + " 段", false);
        }

        long start = System.currentTimeMillis();
        try {
            AsrResult result = asrClient.transcribe(path, aiProperties.getAsr().getLanguage(), part.getDurationMs());
            recordAsrUsage(job, part, "ok", null, result.text().length(),
                    (int) (System.currentTimeMillis() - start));
            try {
                jobDataMapper.upsertCheckpoint(
                        job.getId(), key, objectMapper.writeValueAsString(result), System.currentTimeMillis());
            } catch (Exception e) {
                log.warn("保存 ASR checkpoint 失败 jobId={} part={}", job.getId(), part.getPartIndex(), e);
            }
            return result;
        } catch (AiCallException e) {
            recordAsrUsage(job, part, "error", e.getCode(), null,
                    (int) (System.currentTimeMillis() - start));
            throw e;
        }
    }

    private Consumer<LlmCallUsage> llmUsageConsumer(WorkerJob job, LlmConfig llmConfig) {
        return usage -> recordLlmUsage(job, usage, llmConfig);
    }

    private void recordAsrUsage(
            WorkerJob job,
            AudioPart part,
            String status,
            String errorCode,
            Integer charCount,
            int latencyMs
    ) {
        UsageEvent event = new UsageEvent();
        event.setId(UUID.randomUUID().toString());
        event.setUserId(job.getUserId());
        event.setJobId(job.getId());
        event.setTaskType("ASR_TRANSCRIBE");
        event.setProvider(aiProperties.getAsr().getProvider());
        event.setModel(aiProperties.getAsr().getModel());
        event.setPromptVersion(null);
        event.setStatus(status);
        event.setErrorCode(errorCode);
        event.setInputTokens(null);
        event.setOutputTokens(null);
        event.setTotalTokens(null);
        event.setCharCount(charCount);
        event.setLatencyMs(latencyMs);
        event.setCreatedAt(System.currentTimeMillis());
        saveUsage(event);
    }

    private void recordLlmUsage(WorkerJob job, LlmCallUsage usage, LlmConfig llmConfig) {
        UsageEvent event = new UsageEvent();
        event.setId(UUID.randomUUID().toString());
        event.setUserId(job.getUserId());
        event.setJobId(job.getId());
        event.setTaskType(usage.taskType());
        event.setProvider(llmConfig != null && llmConfig.provider() != null
                ? llmConfig.provider() : aiProperties.getLlm().getProvider());
        event.setModel(llmConfig != null && llmConfig.model() != null
                ? llmConfig.model() : aiProperties.getLlm().getModel());
        event.setPromptVersion(usage.promptVersion());
        event.setStatus(usage.errorCode() == null ? "ok" : "error");
        event.setErrorCode(usage.errorCode());
        event.setInputTokens(usage.inputTokens());
        event.setOutputTokens(usage.outputTokens());
        event.setTotalTokens(usage.totalTokens());
        event.setCharCount(usage.charCount());
        event.setLatencyMs(usage.latencyMs());
        event.setCreatedAt(System.currentTimeMillis());
        saveUsage(event);
    }

    private void saveUsage(UsageEvent event) {
        try {
            jobDataMapper.insertUsage(event);
        } catch (Exception e) {
            log.warn("记录用量事件失败 jobId={} taskType={}", event.getJobId(), event.getTaskType(), e);
        }
    }

    private void updateProgress(WorkerJob job, String stage, int progress) {
        int updated = jobWorkerMapper.updateProgress(
                job.getId(), job.getLeaseToken(), stage, Math.max(0, Math.min(100, progress)),
                System.currentTimeMillis());
        if (updated != 1) {
            throw new LeaseLostException();
        }
    }

    private void checkControl(WorkerJob job) {
        long now = System.currentTimeMillis();
        int heartbeat = jobWorkerMapper.heartbeat(
                job.getId(), job.getLeaseToken(), now + jobClaimService.leaseMs(), now);
        if (heartbeat != 1) {
            throw new LeaseLostException();
        }
        Integer cancel = jobWorkerMapper.readCancelRequested(job.getId(), job.getLeaseToken());
        if (cancel == null) {
            throw new LeaseLostException();
        }
        if (cancel == 1) {
            throw new JobCanceledException();
        }
    }

    private void fail(WorkerJob job, String stage, String errorCode, String message, boolean retryable) {
        long now = System.currentTimeMillis();
        String safeCode = errorCode == null || errorCode.isBlank() ? "WORKER_ERROR" : errorCode;
        String safeMessage = message == null || message.isBlank() ? "任务处理失败" : message;
        if (safeMessage.length() > 1000) {
            safeMessage = safeMessage.substring(0, 1000);
        }

        try {
            if (retryable && job.getAttempts() < job.getMaxAttempts()) {
                long backoffMs = Math.min(300L, 30L * job.getAttempts()) * 1000L;
                jobWorkerMapper.markRetryQueued(
                        job.getId(), job.getLeaseToken(), now + backoffMs, now);
                log.warn("任务失败，稍后重试 jobId={} attempt={}/{} code={} message={}",
                        job.getId(), job.getAttempts(), job.getMaxAttempts(), safeCode, safeMessage);
            } else {
                jobWorkerMapper.markFailed(
                        job.getId(), job.getLeaseToken(), safeCode, safeMessage, stage, now);
                log.warn("任务最终失败 jobId={} attempt={}/{} code={} message={}",
                        job.getId(), job.getAttempts(), job.getMaxAttempts(), safeCode, safeMessage);
            }
        } catch (Exception e) {
            log.error("更新任务失败状态异常 jobId={}", job.getId(), e);
        }
    }

    private String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    public record ResultPayload(
            int schemaVersion,
            String summaryPromptVersion,
            String jobType,
            String lectureUid,
            String title,
            String summary,
            List<String> keyPoints,
            List<String> actionItems,
            List<String> keywords,
            String transcript,
            List<TranscriptPart> transcriptParts,
            long generatedAt
    ) {
    }

    public record TranscriptPart(int partIndex, long startMs, long durationMs, String text,
                                 boolean precise) {
    }

    /**
     * 优先把 ASR 返回的每个带真实时间戳的分段直接转成 transcriptPart，
     * 只在 ASR 没有返回分段时才退回整段音频粒度的估算。
     */
    private List<TranscriptPart> toTranscriptParts(AudioPart part, AsrResult result) {
        List<TranscriptPart> out = new ArrayList<>();
        long partStartMs = Math.max(0L, part.getStartMs());
        long partDurationMs = part.getDurationMs();
        long maxDuration = partDurationMs > 0 ? partDurationMs : Long.MAX_VALUE;
        if (result.segments() != null) {
            for (AsrSegment segment : result.segments()) {
                if (segment == null) {
                    continue;
                }
                String text = segment.text() == null ? "" : segment.text().strip();
                if (text.isEmpty()) {
                    continue;
                }
                long localStart = Math.max(0L, segment.startMs());
                if (maxDuration != Long.MAX_VALUE) {
                    localStart = Math.min(localStart, maxDuration);
                }
                long rawEnd = segment.endMs() > localStart ? segment.endMs() : localStart + 1L;
                long localEnd = maxDuration == Long.MAX_VALUE
                        ? rawEnd : Math.min(rawEnd, maxDuration);
                if (localEnd <= localStart) {
                    localEnd = localStart + 1L;
                }
                out.add(new TranscriptPart(
                        part.getPartIndex(),
                        partStartMs + localStart,
                        localEnd - localStart,
                        text,
                        true));
            }
        }
        if (out.isEmpty()) {
            out.add(new TranscriptPart(
                    part.getPartIndex(),
                    partStartMs,
                    Math.max(1L, partDurationMs),
                    result.text(),
                    false));
        }
        return out;
    }

    private static class LeaseLostException extends RuntimeException {
    }

    private static class JobCanceledException extends RuntimeException {
    }
}
