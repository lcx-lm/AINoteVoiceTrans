package com.classnote.app.data.remote;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import com.classnote.app.R;
import com.classnote.app.data.local.LectureRepository;
import com.classnote.app.ui.record.QuickRecordStore;
import com.classnote.app.model.JobData;
import com.classnote.app.model.JobResultData;
import com.classnote.app.model.Lecture;
import com.classnote.app.recorder.AudioChunkRecorder;
import com.classnote.app.util.AppExecutors;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 全局 AI 总结后台处理：上传音频 -> 创建任务 -> 轮询任务状态 -> 保存结果。
 * 首页和笔记页轮询本地数据库中的处理状态，用户离开结果页后任务仍会继续。
 */
public final class LectureProcessingManager {

    private static volatile LectureProcessingManager instance;

    private final Context appContext;
    private final LectureRepository repository;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<Long, JobPoller> pollers = new HashMap<>();
    private final Set<Long> activeLectures = new HashSet<>();

    private LectureProcessingManager(Context context) {
        this.appContext = context.getApplicationContext();
        this.repository = LectureRepository.get(appContext);
    }

    public static LectureProcessingManager getInstance(Context context) {
        if (instance == null) {
            synchronized (LectureProcessingManager.class) {
                if (instance == null) {
                    instance = new LectureProcessingManager(context);
                }
            }
        }
        return instance;
    }

    /** 记录中已存在、但尚未完成首次提交的任务（进程重启后恢复）。 */
    public void resumePending() {
        AppExecutors.get().io(() -> {
            List<Lecture> pending = repository.listProcessingLectures();
            if (pending == null || pending.isEmpty()) {
                return;
            }
            AppExecutors.get().main(() -> {
                for (Lecture lecture : pending) {
                    long lectureId = lecture.getId();
                    if (activeLectures.contains(lectureId)) {
                        continue;
                    }
                    String jobId = lecture.getCloudJobId();
                    if (!TextUtils.isEmpty(jobId)) {
                        activeLectures.add(lectureId);
                        startPolling(lectureId, jobId, lecture.getTitle(), lecture.getLectureUid(),
                                lecture.getAudioRevision(), lecture.getDurationMs(),
                                lecture.getAttachmentPath());
                    } else {
                        List<AudioChunkRecorder.Chunk> chunks = loadChunks(lecture.getAttachmentPath());
                        if (chunks.isEmpty()) {
                            markFailed(lectureId, "upload", "上传中断，请重新生成 AI 总结");
                        } else {
                            activeLectures.add(lectureId);
                            startUpload(lectureId, lecture.getTitle(), lecture.getLectureUid(),
                                    lecture.getAudioRevision(), lecture.getDurationMs(), chunks,
                                    lecture.getAttachmentPath());
                        }
                    }
                }
            });
        });
    }

    /** 点击 AI 总结：立即插入占位记录并返回 id，随后后台完成上传和生成。 */
    public long startProcessing(String title, String lectureUid, int audioRevision,
                                long durationMs, List<AudioChunkRecorder.Chunk> chunks,
                                String audioDir) {
        long lectureId = repository.insertProcessingLecture(title, lectureUid, audioRevision,
                durationMs, audioDir);
        activeLectures.add(lectureId);
        startUpload(lectureId, title, lectureUid, audioRevision, durationMs, chunks, audioDir);
        return lectureId;
    }

    private void startUpload(long lectureId, String title, String lectureUid, int audioRevision,
                             long durationMs, List<AudioChunkRecorder.Chunk> chunks,
                             String audioDir) {
        if (chunks == null || chunks.isEmpty()) {
            markFailed(lectureId, "upload", "没有可上传的音频");
            return;
        }
        LectureUploadManager uploadManager = new LectureUploadManager(appContext);
        uploadManager.uploadAndCreateJob(lectureUid, audioRevision, chunks,
                new LectureUploadManager.Listener() {
                    @Override
                    public void onUploadProgress(int currentIndex, int totalCount) {
                    }

                    @Override
                    public void onJobCreated(JobData job) {
                        if (job == null || job.getId() == null) {
                            markFailed(lectureId, "upload", "创建任务返回数据异常");
                            return;
                        }
                        String initialStatus = statusForJob(job);
                        AppExecutors.get().io(() -> repository.updateLectureJob(
                                lectureId, job.getId(), initialStatus));
                        startPolling(lectureId, job.getId(), title, lectureUid, audioRevision,
                                durationMs, audioDir);
                    }

                    @Override
                    public void onError(String message) {
                        markFailed(lectureId, "upload", message);
                    }
                });
    }

    private void startPolling(long lectureId, String jobId, String title, String lectureUid,
                              int audioRevision, long durationMs, String audioDir) {
        JobPoller existing = pollers.get(lectureId);
        if (existing != null) {
            existing.stop();
        }
        JobPoller poller = new JobPoller(appContext);
        pollers.put(lectureId, poller);
        poller.start(jobId, new JobPoller.Listener() {
            @Override
            public void onJobUpdate(JobData job) {
                if (job == null) {
                    return;
                }
                String status = job.getStatus() == null ? "" : job.getStatus();
                if ("DONE".equals(status)) {
                    stopPolling(lectureId);
                    fetchResult(lectureId, jobId, title, lectureUid, audioRevision, durationMs, audioDir);
                } else if ("FAILED".equals(status) || "CANCELED".equals(status)) {
                    stopPolling(lectureId);
                    String message = job.getFailMessage();
                    if (TextUtils.isEmpty(message)) {
                        message = job.getErrorCode();
                    }
                    if (TextUtils.isEmpty(message)) {
                        message = "生成失败，请重试";
                    }
                    markFailed(lectureId, failStageForJob(job), message);
                } else {
                    String stageStatus = statusForJob(job);
                    AppExecutors.get().io(() -> repository.updateLectureStatus(
                            lectureId, stageStatus, null, null));
                }
            }

            @Override
            public void onPollError(String message, boolean finalFailure) {
                if (finalFailure) {
                    stopPolling(lectureId);
                    markFailed(lectureId, "transcribe",
                            TextUtils.isEmpty(message) ? "任务查询失败，请重试" : message);
                }
            }
        });
    }

    private void fetchResult(long lectureId, String jobId, String title, String lectureUid,
                             int audioRevision, long durationMs, String audioDir) {
        ApiClient.getInstance(appContext).getJobResult(jobId,
                new ApiCallback<JobResultData>() {
                    @Override
                    public void onSuccess(JobResultData data) {
                        AppExecutors.get().io(() -> completeJob(
                                lectureId, jobId, title, lectureUid, durationMs, audioDir, data));
                    }

                    @Override
                    public void onError(ApiException error) {
                        markFailed(lectureId, "summary",
                                error == null || TextUtils.isEmpty(error.getMessage())
                                        ? "获取 AI 结果失败" : error.getMessage());
                    }
                });
    }

    private void completeJob(long lectureId, String jobId, String title, String lectureUid,
                             long durationMs, String audioDir, JobResultData data) {
        try {
            Lecture placeholder = repository.getLecture(lectureId);
            long savedId = repository.saveJobResult(data, lectureUid, durationMs);
            if (savedId <= 0L) {
                savedId = lectureId;
            }
            String defaultTitle = appContext.getString(R.string.record_title_default);
            if (placeholder != null && !TextUtils.isEmpty(placeholder.getTitle())
                    && !defaultTitle.equals(placeholder.getTitle().trim())) {
                repository.updateTitle(savedId, placeholder.getTitle().trim());
            }
            if (!TextUtils.isEmpty(audioDir)) {
                repository.updateAttachmentPath(savedId, audioDir);
            }
            repository.insertHighlightsIfEmpty(savedId,
                    QuickRecordStore.getRecords(appContext, lectureUid));
            repository.updateLectureStatus(savedId, LectureRepository.STATUS_DONE, null, null);
            if (savedId != lectureId) {
                repository.deleteLecture(lectureId);
            }
        } catch (RuntimeException e) {
            markFailed(lectureId, "summary",
                    "保存结果失败：" + (e.getMessage() == null ? "未知错误" : e.getMessage()));
            return;
        } finally {
            activeLectures.remove(lectureId);
        }
        ApiClient.getInstance(appContext).ackJob(jobId, System.currentTimeMillis(),
                new ApiCallback<com.google.gson.JsonElement>() {
                    @Override
                    public void onSuccess(com.google.gson.JsonElement element) {
                    }

                    @Override
                    public void onError(ApiException error) {
                    }
                });
    }

    private void markFailed(long lectureId, String stage, String message) {
        stopPolling(lectureId);
        activeLectures.remove(lectureId);
        AppExecutors.get().io(() -> repository.updateLectureStatus(
                lectureId, LectureRepository.STATUS_FAILED, stage, message));
    }

    private void stopPolling(long lectureId) {
        JobPoller poller = pollers.remove(lectureId);
        if (poller != null) {
            poller.stop();
        }
    }

    private static String statusForJob(JobData job) {
        String status = job.getStatus() == null ? "" : job.getStatus();
        String stage = job.getStage() == null ? "" : job.getStage();
        if ("DONE".equals(status)) {
            return LectureRepository.STATUS_TRANSCRIBING;
        }
        if ("SUMMARIZING".equals(stage)) {
            return LectureRepository.STATUS_SUMMARIZING;
        }
        return LectureRepository.STATUS_TRANSCRIBING;
    }

    private static String failStageForJob(JobData job) {
        String stage = job.getStage() == null ? "" : job.getStage();
        return "SUMMARIZING".equals(stage) ? "summary" : "transcribe";
    }

    private static List<AudioChunkRecorder.Chunk> loadChunks(String audioDir) {
        List<AudioChunkRecorder.Chunk> chunks = new ArrayList<>();
        if (TextUtils.isEmpty(audioDir)) {
            return chunks;
        }
        File dir = new File(audioDir);
        File[] files = dir.listFiles();
        if (files == null || files.length == 0) {
            return chunks;
        }
        List<File> parts = new ArrayList<>();
        File pending = null;
        for (File file : files) {
            if (!file.isFile()) {
                continue;
            }
            String name = file.getName();
            if ("pending.wav".equals(name)) {
                pending = file;
            } else if (name.startsWith("part-") && name.endsWith(".wav")) {
                parts.add(file);
            }
        }
        Collections.sort(parts, (a, b) -> a.getName().compareTo(b.getName()));
        if (pending != null) {
            parts.add(pending);
        }
        long startMs = 0L;
        int index = 0;
        for (File file : parts) {
            long durationMs = Math.max(1L, (file.length() - 44L) / 32L);
            chunks.add(new AudioChunkRecorder.Chunk(index++, file, startMs, durationMs));
            startMs += durationMs;
        }
        return chunks;
    }
}
