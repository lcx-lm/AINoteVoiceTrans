package com.classnote.app.capability;

import android.content.Context;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.database.Cursor;

import com.classnote.app.data.local.LectureRepository;
import com.classnote.app.data.remote.ApiCallback;
import com.classnote.app.data.remote.ApiClient;
import com.classnote.app.data.remote.ApiException;
import com.classnote.app.data.remote.JobPoller;
import com.classnote.app.data.remote.LectureUploadManager;
import com.classnote.app.model.CreateJobRequest;
import com.classnote.app.model.JobData;
import com.classnote.app.model.JobResultData;
import com.classnote.app.recorder.AudioChunkRecorder;
import com.classnote.app.util.AppExecutors;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Collections;
import java.util.Locale;
import java.util.UUID;

/** 首页「记更多」的三个导入入口：导入音频、导入文档、导入笔记包。 */
public final class ImportHelper {

    public interface Callback {
        void onSuccess(String message);

        void onError(String message);
    }

    public interface ProgressCallback extends Callback {
        void onProgress(String message);
    }

    private ImportHelper() {
    }

    public static void importDocument(Context context, Uri uri, Callback callback) {
        Context app = context.getApplicationContext();
        AppExecutors.get().io(() -> {
            try {
                if (uri == null) {
                    throw new IOException("未选择文档");
                }
                String name = queryDisplayName(app, uri, "导入的文档");
                String ext = extensionOf(name);
                File dir = new File(app.getFilesDir(), "documents");
                if (!dir.exists() && !dir.mkdirs()) {
                    throw new IOException("无法创建文档目录");
                }
                File dest = new File(dir, "doc_" + System.currentTimeMillis() + ext);
                try (InputStream in = app.getContentResolver().openInputStream(uri)) {
                    if (in == null) {
                        throw new IOException("无法读取文档");
                    }
                    try (OutputStream out = new FileOutputStream(dest)) {
                        byte[] buffer = new byte[16 * 1024];
                        int read;
                        while ((read = in.read(buffer)) > 0) {
                            out.write(buffer, 0, read);
                        }
                    }
                }
                String text = DocumentTextExtractor.extractText(dest, ext, app.getContentResolver().getType(uri));
                String title = stripExtension(name);
                long id = LectureRepository.get(app)
                        .insertDocumentLecture(title, text, name, dest.getAbsolutePath());
                AppExecutors.get().main(() -> {
                    if (callback != null) {
                        callback.onSuccess("已导入文档：" + title + "（ID " + id + "）");
                    }
                    //步骤1：导入完自动发起 AI 总结，生成摘要与关键词（旧版行为）
                    startAutoDocumentSummary(app, id, text);
                });
            } catch (Exception e) {
                String message = e.getMessage() == null ? "未知错误" : e.getMessage();
                AppExecutors.get().main(() -> {
                    if (callback != null) {
                        callback.onError(message);
                    }
                });
            }
        });
    }

    public static void importNotePackage(Context context, Uri uri, Callback callback) {
        Context app = context.getApplicationContext();
        AppExecutors.get().io(() -> {
            try {
                long id = NotePackageManager.importPackage(app, uri);
                AppExecutors.get().main(() -> {
                    if (callback != null) {
                        callback.onSuccess("笔记包已导入（ID " + id + "）");
                    }
                });
            } catch (Exception e) {
                String message = e.getMessage() == null ? "未知错误" : e.getMessage();
                AppExecutors.get().main(() -> {
                    if (callback != null) {
                        callback.onError(message);
                    }
                });
            }
        });
    }

    public static void importAudio(Context context, Uri uri, ProgressCallback callback) {
        Context app = context.getApplicationContext();
        AppExecutors.get().io(() -> {
            try {
                if (uri == null) {
                    throw new IOException("未选择音频");
                }
                String name = queryDisplayName(app, uri, "audio.m4a");
                String ext = extensionOf(name);
                if (ext.isEmpty()) {
                    String mime = app.getContentResolver().getType(uri);
                    ext = ".m4a";
                    if (mime != null && mime.contains("mpeg")) {
                        ext = ".mp3";
                    } else if (mime != null && mime.contains("wav")) {
                        ext = ".wav";
                    }
                }
                File dir = new File(app.getFilesDir(), "audio_imports");
                if (!dir.exists() && !dir.mkdirs()) {
                    throw new IOException("无法创建音频目录");
                }
                File dest = new File(dir, "import_" + System.currentTimeMillis() + ext);
                try (InputStream in = app.getContentResolver().openInputStream(uri)) {
                    if (in == null) {
                        throw new IOException("无法读取音频");
                    }
                    try (OutputStream out = new FileOutputStream(dest)) {
                        byte[] buffer = new byte[16 * 1024];
                        int read;
                        while ((read = in.read(buffer)) > 0) {
                            out.write(buffer, 0, read);
                        }
                    }
                }
                String lectureUid = "imp-" + UUID.randomUUID().toString().replace("-", "");
                AudioChunkRecorder.Chunk chunk = new AudioChunkRecorder.Chunk(0, dest, 0L, 1L);
                AppExecutors.get().main(() -> {
                    if (callback != null) {
                        callback.onProgress("正在上传音频 " + stripExtension(name) + "…");
                    }
                    LectureUploadManager manager = new LectureUploadManager(app);
                    manager.uploadAndCreateJob(lectureUid, 1,
                            Collections.singletonList(chunk),
                            new LectureUploadManager.Listener() {
                                @Override
                                public void onUploadProgress(int currentIndex, int totalCount) {
                                }

                                @Override
                                public void onJobCreated(JobData job) {
                                    pollImportedAudioJob(app, job.getId(), lectureUid, callback);
                                }

                                @Override
                                public void onError(String message) {
                                    if (callback != null) {
                                        callback.onError(message);
                                    }
                                }
                            });
                });
            } catch (Exception e) {
                String message = e.getMessage() == null ? "未知错误" : e.getMessage();
                AppExecutors.get().main(() -> {
                    if (callback != null) {
                        callback.onError(message);
                    }
                });
            }
        });
    }

    private static void pollImportedAudioJob(Context app, String jobId, String lectureUid,
                                             ProgressCallback callback) {
        if (callback != null) {
            callback.onProgress("AI 正在转写与总结…");
        }
        JobPoller poller = new JobPoller(app);
        poller.start(jobId, new JobPoller.Listener() {
            @Override
            public void onJobUpdate(JobData job) {
                if ("DONE".equals(job.getStatus()) && job.isResultAvailable()) {
                    poller.stop();
                    fetchResult(app, jobId, lectureUid, callback);
                } else if ("FAILED".equals(job.getStatus())) {
                    poller.stop();
                    String reason = job.getFailMessage() == null || job.getFailMessage().isEmpty()
                            ? "处理失败" : job.getFailMessage();
                    if (callback != null) {
                        callback.onError(reason);
                    }
                } else if ("CANCELED".equals(job.getStatus())) {
                    poller.stop();
                    if (callback != null) {
                        callback.onError("任务已取消");
                    }
                }
            }

            @Override
            public void onPollError(String message, boolean finalFailure) {
                if (finalFailure && callback != null) {
                    callback.onError(message);
                }
            }
        });
    }

    private static void fetchResult(Context app, String jobId, String lectureUid, ProgressCallback callback) {
        ApiClient.getInstance(app).getJobResult(jobId, new ApiCallback<JobResultData>() {
            @Override
            public void onSuccess(JobResultData data) {
                if (data == null || data.getResult() == null) {
                    if (callback != null) {
                        callback.onError("服务端没有返回有效结果");
                    }
                    return;
                }
                AppExecutors.get().io(() -> {
                    try {
                        LectureRepository.get(app).saveJobResult(data, lectureUid, 0L);
                        AppExecutors.get().main(() -> {
                            if (callback != null) {
                                callback.onSuccess("音频已转写并生成笔记");
                            }
                        });
                    } catch (RuntimeException e) {
                        String message = e.getMessage() == null ? "保存笔记失败" : e.getMessage();
                        AppExecutors.get().main(() -> {
                            if (callback != null) {
                                callback.onError(message);
                            }
                        });
                    }
                });
            }

            @Override
            public void onError(ApiException error) {
                if (callback != null) {
                    callback.onError(error.getMessage());
                }
            }
        });
    }

    public static String queryDisplayName(Context context, Uri uri, String fallback) {
        String name = null;
        try (Cursor cursor = context.getContentResolver()
                .query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) {
                    name = cursor.getString(index);
                }
            }
        } catch (RuntimeException ignored) {
        }
        return name == null || name.trim().isEmpty() ? fallback : name.trim();
    }

    public static String extensionOf(String name) {
        if (name == null) {
            return "";
        }
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return "";
        }
        String ext = name.substring(dot).toLowerCase(Locale.ROOT);
        return ext.matches("\\.[a-z0-9]{1,5}") ? ext : "";
    }

    public static String stripExtension(String name) {
        if (name == null) {
            return "";
        }
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    /** 文档导入后自动提交 TEXT_SUMMARY 任务，完成后把摘要/关键词/重点回写到该笔记。 */
    private static void startAutoDocumentSummary(Context app, long lectureId, String docText) {
        if (docText == null || docText.trim().isEmpty()) {
            return;
        }
        String random = UUID.randomUUID().toString().replace("-", "");
        String uid = "doc_" + random.substring(0, 24);
        CreateJobRequest request = CreateJobRequest.forText(
                "docsum-" + random.substring(0, 24), uid, docText, "general");
        AppExecutors.get().main(() -> ApiClient.getInstance(app).createJob(request,
                new ApiCallback<JobData>() {
                    @Override
                    public void onSuccess(JobData data) {
                        if (data == null || data.getId() == null) {
                            return;
                        }
                        final String jobId = data.getId();
                        JobPoller poller = new JobPoller(app);
                        poller.start(jobId, new JobPoller.Listener() {
                            @Override
                            public void onJobUpdate(JobData job) {
                                if (job == null) {
                                    return;
                                }
                                if ("DONE".equals(job.getStatus()) && job.isResultAvailable()) {
                                    poller.stop();
                                    ApiClient.getInstance(app).getJobResult(jobId,
                                            new ApiCallback<JobResultData>() {
                                                @Override
                                                public void onSuccess(JobResultData data) {
                                                    if (data == null || data.getResult() == null) {
                                                        return;
                                                    }
                                                    AppExecutors.get().io(() ->
                                                            LectureRepository.get(app)
                                                                    .applyJobResultToLecture(data, lectureId));
                                                }

                                                @Override
                                                public void onError(ApiException error) {
                                                }
                                            });
                                } else if ("FAILED".equals(job.getStatus())
                                        || "CANCELED".equals(job.getStatus())) {
                                    poller.stop();
                                }
                            }

                            @Override
                            public void onPollError(String message, boolean finalFailure) {
                                if (finalFailure) {
                                    poller.stop();
                                }
                            }
                        });
                    }

                    @Override
                    public void onError(ApiException error) {
                    }
                }));
    }
}
