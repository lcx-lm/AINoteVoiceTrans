package com.classnote.app.data.remote;

import android.content.Context;

import com.classnote.app.model.AudioPartData;
import com.classnote.app.model.CreateJobRequest;
import com.classnote.app.model.JobData;
import com.classnote.app.recorder.AudioChunkRecorder;
import com.classnote.app.util.AppExecutors;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Locale;

public class LectureUploadManager {

    public interface Listener {

        void onUploadProgress(int currentIndex, int totalCount);

        void onJobCreated(JobData job);

        void onError(String message);
    }

    private final Context context;

    public LectureUploadManager(Context context) {
        this.context = context.getApplicationContext();
    }

    public void uploadAndCreateJob(String lectureUid, int audioRevision,
                                   List<AudioChunkRecorder.Chunk> chunks, Listener listener) {
        if (chunks == null || chunks.isEmpty()) {
            AppExecutors.get().main(() -> listener.onError("没有可上传的音频分片"));
            return;
        }
        uploadNext(lectureUid, audioRevision, chunks, 0, listener);
    }

    private void uploadNext(String lectureUid, int audioRevision,
                            List<AudioChunkRecorder.Chunk> chunks, int index, Listener listener) {
        if (index >= chunks.size()) {
            createJob(lectureUid, audioRevision, listener);
            return;
        }

        AudioChunkRecorder.Chunk chunk = chunks.get(index);
        AppExecutors.get().io(() -> {
            String sha256;
            try {
                sha256 = sha256Of(chunk.getFile());
            } catch (IOException e) {
                AppExecutors.get().main(() ->
                        listener.onError("读取第 " + (index + 1) + " 段音频失败：" + e.getMessage()));
                return;
            }

            AppExecutors.get().main(() -> {
                listener.onUploadProgress(index, chunks.size());
                ApiClient.getInstance(context).uploadAudioPart(
                        lectureUid,
                        audioRevision,
                        chunk.getIndex(),
                        chunks.size(),
                        chunk.getStartMs(),
                        chunk.getDurationMs(),
                        0L,
                        sha256,
                        chunk.getFile(),
                        new ApiCallback<AudioPartData>() {
                            @Override
                            public void onSuccess(AudioPartData data) {
                                uploadNext(lectureUid, audioRevision, chunks, index + 1, listener);
                            }

                            @Override
                            public void onError(ApiException error) {
                                listener.onError("上传第 " + (index + 1) + " 段失败：" + error.getMessage());
                            }
                        }
                );
            });
        });
    }

    private void createJob(String lectureUid, int audioRevision, Listener listener) {
        String clientRequestId = "android-" + lectureUid + "-r" + audioRevision;
        CreateJobRequest request = CreateJobRequest.forLecture(clientRequestId, lectureUid, audioRevision);

        ApiClient.getInstance(context).createJob(request, new ApiCallback<JobData>() {
            @Override
            public void onSuccess(JobData data) {
                if (data == null || data.getId() == null) {
                    listener.onError("创建任务返回数据异常");
                    return;
                }
                listener.onJobCreated(data);
            }

            @Override
            public void onError(ApiException error) {
                listener.onError("创建处理任务失败：" + error.getMessage());
            }
        });
    }

    private String sha256Of(File file) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("当前设备不支持 SHA-256", e);
        }

        byte[] buffer = new byte[8192];
        try (InputStream inputStream = new FileInputStream(file)) {
            int read;
            while ((read = inputStream.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
        }

        byte[] bytes = digest.digest();
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) {
            builder.append(String.format(Locale.US, "%02x", value));
        }
        return builder.toString();
    }
}
