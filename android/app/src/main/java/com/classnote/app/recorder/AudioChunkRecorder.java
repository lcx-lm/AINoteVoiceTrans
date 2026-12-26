package com.classnote.app.recorder;

import android.annotation.SuppressLint;
import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

public class AudioChunkRecorder {

    /** 每 30 秒切一段：既及时落盘降低异常丢失，也供正式上传使用。 */
    public static final long CHUNK_DURATION_MS = 30_000L;
    public static final int SAMPLE_RATE = 16_000;
    private static final int BYTES_PER_SECOND = SAMPLE_RATE * 2;
    private static final int CHUNK_BYTES = (int) (BYTES_PER_SECOND * CHUNK_DURATION_MS / 1000L);
    private static final int READ_BYTES = 3200;
    private static final String STATE_FILE = "session.json";
    private static final long RECOVER_MAX_AGE_MS = 24L * 60 * 60 * 1000;

    public static class Chunk {

        private final int index;
        private final File file;
        private final long startMs;
        private final long durationMs;

        public Chunk(int index, File file, long startMs, long durationMs) {
            this.index = index;
            this.file = file;
            this.startMs = startMs;
            this.durationMs = durationMs;
        }

        public int getIndex() {
            return index;
        }

        public File getFile() {
            return file;
        }

        public long getStartMs() {
            return startMs;
        }

        public long getDurationMs() {
            return durationMs;
        }
    }

    public static class RecoverableSession {

        private final String lectureUid;
        private final int audioRevision;
        private final long completedDurationMs;
        private final long updatedAtMs;
        private final List<Chunk> chunks;
        private final File stateFile;

        RecoverableSession(String lectureUid, int audioRevision, long completedDurationMs,
                           long updatedAtMs, List<Chunk> chunks, File stateFile) {
            this.lectureUid = lectureUid;
            this.audioRevision = audioRevision;
            this.completedDurationMs = completedDurationMs;
            this.updatedAtMs = updatedAtMs;
            this.chunks = chunks;
            this.stateFile = stateFile;
        }

        public long getUpdatedAtMs() {
            return updatedAtMs;
        }

        public File getStateFile() {
            return stateFile;
        }

        public String getLectureUid() {
            return lectureUid;
        }

        public int getAudioRevision() {
            return audioRevision;
        }

        public long getCompletedDurationMs() {
            return completedDurationMs;
        }

        public List<Chunk> getChunks() {
            return chunks;
        }

        public void markIgnored() {
            writeFinished(stateFile);
        }

        public void discard() {
            for (Chunk chunk : chunks) {
                //noinspection ResultOfMethodCallIgnored
                chunk.getFile().delete();
            }
            if (stateFile != null && stateFile.getParentFile() != null) {
                File pending = new File(stateFile.getParentFile(), "pending.wav");
                //noinspection ResultOfMethodCallIgnored
                pending.delete();
            }
            //noinspection ResultOfMethodCallIgnored
            stateFile.delete();
        }
    }

    public interface ChunkListener {
        void onChunkCompleted(Chunk chunk);
    }

    public interface PcmListener {
        void onPcm(byte[] pcm, int length);
    }

    public interface ErrorListener {
        void onError(String message);
    }

    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Chunk> chunks = new ArrayList<>();
    private final ByteArrayOutputStream currentData = new ByteArrayOutputStream();
    private final AtomicInteger pendingPeak = new AtomicInteger(0);

    private AudioRecord audioRecord;
    private Thread captureThread;
    private File chunkDir;
    private File stateFile;
    private File currentFile;
    private File pendingFile;
    private long lastCheckpointAt;
    private long lastCheckpointBytes;
    private String sessionLectureUid;
    private int sessionAudioRevision;
    private int currentIndex;
    private long completedDurationMs;
    private volatile boolean recording;
    private volatile boolean paused;
    private volatile ErrorListener errorListener;
    private volatile ChunkListener chunkListener;
    private volatile PcmListener pcmListener;

    public AudioChunkRecorder(Context context) {
        this.context = context.getApplicationContext();
    }

    public void setChunkListener(ChunkListener listener) {
        this.chunkListener = listener;
    }

    public void setPcmListener(PcmListener listener) {
        this.pcmListener = listener;
    }

    @SuppressLint("MissingPermission")
    public void start(String lectureUid, int audioRevision, ErrorListener listener) throws IOException {
        if (recording) {
            throw new IllegalStateException("录音已在进行中");
        }

        errorListener = listener;
        File rootDir = rootDir(context);
        chunkDir = new File(rootDir, lectureUid + "/r" + audioRevision);
        if (!chunkDir.exists() && !chunkDir.mkdirs()) {
            throw new IOException("无法创建录音目录");
        }

        sessionLectureUid = lectureUid;
        sessionAudioRevision = audioRevision;
        stateFile = new File(chunkDir, STATE_FILE);
        pendingFile = new File(chunkDir, "pending.wav");
        //noinspection ResultOfMethodCallIgnored
        pendingFile.delete();
        lastCheckpointAt = 0L;
        lastCheckpointBytes = 0L;
        chunks.clear();
        currentData.reset();
        completedDurationMs = 0;
        currentIndex = 0;
        pendingPeak.set(0);

        startAudioRecord();
        recording = true;
        paused = false;
        writeState(false);
        captureThread = new Thread(this::captureLoop, "classnote-audio-capture");
        captureThread.start();
    }

    /**
     * 从上次未完成的录音会话继续录：保留已录分片与时长，新音频追加到同一个会话。
     */
    @SuppressLint("MissingPermission")
    public void resumeSession(RecoverableSession session, ErrorListener listener) throws IOException {
        if (recording) {
            throw new IllegalStateException("录音已在进行中");
        }
        errorListener = listener;
        stateFile = session.getStateFile();
        chunkDir = stateFile.getParentFile();
        if (chunkDir == null || !chunkDir.exists()) {
            throw new IOException("未找到未完成的录音");
        }
        sessionLectureUid = session.getLectureUid();
        sessionAudioRevision = session.getAudioRevision();
        chunks.clear();
        currentData.reset();
        pendingPeak.set(0);
        currentFile = null;
        pendingFile = new File(chunkDir, "pending.wav");
        lastCheckpointAt = 0L;
        lastCheckpointBytes = 0L;

        int nextIndex = 0;
        long restoredDuration = 0L;
        for (Chunk old : session.getChunks()) {
            File file = old.getFile();
            int index = old.getIndex();
            if ("pending.wav".equals(file.getName())) {
                index = nextIndex;
                File promoted = new File(chunkDir, String.format(Locale.US, "part-%03d.wav", index));
                while (promoted.exists()) {
                    index++;
                    promoted = new File(chunkDir, String.format(Locale.US, "part-%03d.wav", index));
                }
                if (!file.renameTo(promoted)) {
                    throw new IOException("恢复录音分片失败");
                }
                file = promoted;
            }
            nextIndex = Math.max(nextIndex, index + 1);
            Chunk restored = new Chunk(index, file, old.getStartMs(), old.getDurationMs());
            chunks.add(restored);
            restoredDuration += restored.getDurationMs();
        }
        if (chunks.isEmpty()) {
            throw new IOException("未找到可续录的音频");
        }
        completedDurationMs = restoredDuration;
        currentIndex = nextIndex;
        //noinspection ResultOfMethodCallIgnored
        pendingFile.delete();

        startAudioRecord();
        recording = true;
        paused = false;
        writeState(false);
        captureThread = new Thread(this::captureLoop, "classnote-audio-capture");
        captureThread.start();
    }

    @SuppressLint("MissingPermission")
    private void startAudioRecord() throws IOException {
        int minBuffer = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (minBuffer <= 0) {
            throw new IOException("当前设备不支持 16kHz 录音");
        }
        AudioRecord record;
        try {
            record = new AudioRecord.Builder()
                    .setAudioSource(MediaRecorder.AudioSource.MIC)
                    .setAudioFormat(new AudioFormat.Builder()
                            .setSampleRate(SAMPLE_RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                            .build())
                    .setBufferSizeInBytes(Math.max(minBuffer * 2, READ_BYTES * 4))
                    .build();
        } catch (RuntimeException e) {
            throw new IOException("启动录音失败：" + e.getMessage(), e);
        }
        if (record.getState() != AudioRecord.STATE_INITIALIZED) {
            record.release();
            throw new IOException("启动录音失败：麦克风不可用");
        }
        try {
            record.startRecording();
        } catch (RuntimeException e) {
            record.release();
            throw new IOException("启动录音失败：" + e.getMessage(), e);
        }
        audioRecord = record;
    }

    private void captureLoop() {
        byte[] readBuffer = new byte[READ_BYTES];
        while (recording) {
            AudioRecord record = audioRecord;
            if (record == null) {
                break;
            }
            int read;
            try {
                read = record.read(readBuffer, 0, readBuffer.length);
            } catch (RuntimeException e) {
                if (recording) {
                    fail("读取录音失败：" + e.getMessage());
                }
                break;
            }
            if (read <= 0) {
                if (!recording) {
                    break;
                }
                continue;
            }
            if (paused) {
                pendingPeak.set(0);
                continue;
            }
            byte[] pcm = Arrays.copyOf(readBuffer, read);
            trackPeak(pcm, read);
            PcmListener listener = pcmListener;
            if (listener != null) {
                listener.onPcm(pcm, read);
            }
            synchronized (this) {
                currentData.write(pcm, 0, read);
                checkpointPending();
                if (currentData.size() >= CHUNK_BYTES) {
                    finishCurrentChunk(true);
                }
            }
        }
    }

    private void fail(String message) {
        recording = false;
        ErrorListener listener = errorListener;
        if (listener != null) {
            handler.post(() -> listener.onError(message));
        }
    }

    private void trackPeak(byte[] pcm, int length) {
        ByteBuffer bb = ByteBuffer.wrap(pcm, 0, length).order(ByteOrder.LITTLE_ENDIAN);
        int peak = 0;
        while (bb.remaining() >= 2) {
            int value = Math.abs((int) bb.getShort());
            if (value > peak) {
                peak = value;
            }
        }
        pendingPeak.accumulateAndGet(peak, Math::max);
    }

    public List<Chunk> stopRecording() {
        if (!recording && audioRecord == null) {
            return new ArrayList<>(chunks);
        }
        recording = false;
        AudioRecord record = audioRecord;
        if (record != null) {
            try {
                record.stop();
            } catch (RuntimeException ignored) {
            }
        }
        joinCaptureThread();
        if (record != null) {
            try {
                record.release();
            } catch (RuntimeException ignored) {
            }
            audioRecord = null;
        }
        synchronized (this) {
            finalizePendingChunk();
            writeState(true);
        }
        return new ArrayList<>(chunks);
    }

    /**
     * 页面异常退出/被划掉时调用：停止音频采集并把当前缓冲写成分片，但保持会话“未完成”状态，
     * 下次进入 App 时可以弹出旧版未完成录音恢复弹窗。
     */
    public void abandon() {
        if (!recording && audioRecord == null) {
            return;
        }
        recording = false;
        AudioRecord record = audioRecord;
        if (record != null) {
            try {
                record.stop();
            } catch (RuntimeException ignored) {
            }
        }
        joinCaptureThread();
        if (record != null) {
            try {
                record.release();
            } catch (RuntimeException ignored) {
            }
            audioRecord = null;
        }
        synchronized (this) {
            finishCurrentChunk(false);
            if (stateFile != null && stateFile.exists()) {
                writeState(false);
            }
        }
    }

    public void cancel() {
        recording = false;
        AudioRecord record = audioRecord;
        if (record != null) {
            try {
                record.stop();
            } catch (RuntimeException ignored) {
            }
        }
        joinCaptureThread();
        if (record != null) {
            try {
                record.release();
            } catch (RuntimeException ignored) {
            }
            audioRecord = null;
        }
        synchronized (this) {
            currentData.reset();
            if (currentFile != null) {
                //noinspection ResultOfMethodCallIgnored
                currentFile.delete();
                currentFile = null;
            }
            if (pendingFile != null) {
                //noinspection ResultOfMethodCallIgnored
                pendingFile.delete();
            }
            if (stateFile != null && stateFile.exists()) {
                writeState(true);
            }
        }
    }

    private void joinCaptureThread() {
        Thread thread = captureThread;
        if (thread != null && thread != Thread.currentThread()) {
            try {
                thread.join(1500L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        captureThread = null;
    }

    public boolean isRecording() {
        return recording;
    }

    public boolean isPaused() {
        return paused;
    }

    public void pause() {
        if (recording) {
            paused = true;
            pendingPeak.set(0);
        }
    }

    public void resume() {
        if (recording) {
            paused = false;
        }
    }

    public int getMaxAmplitude() {
        return pendingPeak.getAndSet(0);
    }

    public long getElapsedMs() {
        synchronized (this) {
            return completedDurationMs + (long) currentData.size() * 1000L / BYTES_PER_SECOND;
        }
    }

    /** 仅持锁调用：把当前未满 30 秒的录音缓冲定期落盘，防止进程被杀导致最后一段音频丢失。 */
    private void checkpointPending() {
        if (pendingFile == null || currentData.size() < 3200) {
            return;
        }
        long now = System.currentTimeMillis();
        if (pendingFile.exists() && now - lastCheckpointAt < 900L
                && currentData.size() - lastCheckpointBytes < BYTES_PER_SECOND * 4) {
            return;
        }
        try {
            writeWav(pendingFile, currentData.toByteArray());
            lastCheckpointAt = now;
            lastCheckpointBytes = currentData.size();
        } catch (IOException ignored) {
        }
    }

    /** 仅在持锁状态下调用：把当前缓冲写成 WAV 文件并登记为一个分片。 */
    private void finishCurrentChunk(boolean notify) {
        byte[] pcm = currentData.toByteArray();
        currentData.reset();
        lastCheckpointAt = 0L;
        lastCheckpointBytes = 0L;
        deletePendingFile();
        int durationMs = (int) ((long) pcm.length * 1000L / BYTES_PER_SECOND);
        long startMs = completedDurationMs;
        currentFile = new File(chunkDir, String.format(Locale.US, "part-%03d.wav", currentIndex));
        if (pcm.length >= 1600) {
            try {
                writeWav(currentFile, pcm);
                Chunk completed = new Chunk(currentIndex, currentFile, startMs, Math.max(1L, durationMs));
                chunks.add(completed);
                completedDurationMs += completed.getDurationMs();
                currentIndex++;
                writeState(false);
                if (notify && chunkListener != null) {
                    handler.post(() -> chunkListener.onChunkCompleted(completed));
                }
                return;
            } catch (IOException e) {
                //noinspection ResultOfMethodCallIgnored
                currentFile.delete();
                ErrorListener listener = errorListener;
                if (listener != null) {
                    handler.post(() -> listener.onError("保存录音分片失败：" + e.getMessage()));
                }
            }
        }
        currentIndex++;
    }

    private void finalizePendingChunk() {
        finishCurrentChunk(false);
    }

    /**
     * 从已落盘的 WAV 分片中还原最近一段时间的波形采样（固定 100ms 一根柱子），
     * 供“继续录音”时把之前的波形接回界面。
     */
    public static List<float[]> buildWaveformSamples(List<Chunk> chunks, long endMs, long windowMs) {
        List<float[]> samples = new ArrayList<>();
        if (chunks == null || chunks.isEmpty() || endMs <= 0L) {
            return samples;
        }
        long fromMs = Math.max(0L, endMs - windowMs);
        int firstBucket = (int) (fromMs / 100L);
        int lastBucket = (int) (endMs / 100L);
        if (lastBucket < firstBucket) {
            return samples;
        }
        int bucketCount = lastBucket - firstBucket + 1;
        float[] peaks = new float[bucketCount];
        for (Chunk chunk : chunks) {
            File file = chunk.getFile();
            if (file == null || !file.isFile()) {
                continue;
            }
            long length = file.length();
            if (length <= 44L) {
                continue;
            }
            long chunkStart = chunk.getStartMs();
            long chunkDurationMs = Math.max(chunk.getDurationMs(),
                    (length - 44L) * 1000L / BYTES_PER_SECOND);
            if (chunkStart + chunkDurationMs < fromMs) {
                continue;
            }
            byte[] data;
            try (FileInputStream in = new FileInputStream(file)) {
                data = new byte[(int) Math.min(length, Integer.MAX_VALUE)];
                int read = 0;
                while (read < data.length) {
                    int n = in.read(data, read, data.length - read);
                    if (n < 0) {
                        break;
                    }
                    read += n;
                }
                if (read < data.length) {
                    data = Arrays.copyOf(data, read);
                }
            } catch (IOException e) {
                continue;
            }
            int pcmOffset = 44;
            int sampleCount = Math.max(0, (data.length - pcmOffset) / 2);
            for (int i = 0; i < sampleCount; i++) {
                long timeMs = chunkStart + i * 1000L / SAMPLE_RATE;
                if (timeMs < fromMs) {
                    continue;
                }
                if (timeMs > endMs) {
                    break;
                }
                int bucket = (int) (timeMs / 100L) - firstBucket;
                if (bucket < 0 || bucket >= bucketCount) {
                    continue;
                }
                int offset = pcmOffset + i * 2;
                int lo = data[offset] & 0xFF;
                int hi = data[offset + 1];
                short value = (short) ((hi << 8) | lo);
                float ratio = Math.min(1f, Math.abs((int) value) / 26000f);
                if (ratio > peaks[bucket]) {
                    peaks[bucket] = ratio;
                }
            }
        }
        for (int i = 0; i < bucketCount; i++) {
            long timeMs = (firstBucket + i) * 100L;
            if (timeMs > endMs) {
                break;
            }
            samples.add(new float[]{timeMs, Math.max(0f, Math.min(1f, peaks[i]))});
        }
        return samples;
    }

    private void deletePendingFile() {
        if (pendingFile != null && pendingFile.exists()) {
            //noinspection ResultOfMethodCallIgnored
            pendingFile.delete();
        }
    }

    private static void writeWav(File target, byte[] pcm) throws IOException {
        ByteBuffer header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        header.put("RIFF".getBytes(StandardCharsets.US_ASCII));
        header.putInt(36 + pcm.length);
        header.put("WAVE".getBytes(StandardCharsets.US_ASCII));
        header.put("fmt ".getBytes(StandardCharsets.US_ASCII));
        header.putInt(16);
        header.putShort((short) 1);
        header.putShort((short) 1);
        header.putInt(SAMPLE_RATE);
        header.putInt(BYTES_PER_SECOND);
        header.putShort((short) 2);
        header.putShort((short) 16);
        header.put("data".getBytes(StandardCharsets.US_ASCII));
        header.putInt(pcm.length);
        File temp = new File(target.getParentFile(), target.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temp)) {
            out.write(header.array());
            out.write(pcm);
            out.flush();
        }
        if (target.exists()) {
            //noinspection ResultOfMethodCallIgnored
            target.delete();
        }
        if (!temp.renameTo(target)) {
            //noinspection ResultOfMethodCallIgnored
            temp.delete();
            throw new IOException("写入音频文件失败");
        }
    }

    public static List<RecoverableSession> findRecoverableSessions(Context context) {
        List<RecoverableSession> result = new ArrayList<>();
        File root = rootDir(context);
        File[] lectureDirs = root.listFiles();
        if (lectureDirs == null) {
            return result;
        }
        long now = System.currentTimeMillis();
        for (File lectureDir : lectureDirs) {
            if (!lectureDir.isDirectory()) {
                continue;
            }
            File[] revisionDirs = lectureDir.listFiles();
            if (revisionDirs == null) {
                continue;
            }
            for (File revisionDir : revisionDirs) {
                if (!revisionDir.isDirectory()) {
                    continue;
                }
                RecoverableSession session = readSession(revisionDir, now);
                if (session != null) {
                    result.add(session);
                }
            }
        }
        return result;
    }

    private static RecoverableSession readSession(File revisionDir, long now) {
        File stateFile = new File(revisionDir, STATE_FILE);
        if (!stateFile.isFile()) {
            return null;
        }
        try {
            String raw = readText(stateFile);
            JSONObject json = new JSONObject(raw);
            if (json.optBoolean("finished", false)) {
                return null;
            }
            long updatedAt = json.optLong("updatedAt", 0L);
            if (updatedAt > 0 && now - updatedAt > RECOVER_MAX_AGE_MS) {
                return null;
            }
            String lectureUid = json.optString("lectureUid", "");
            int audioRevision = json.optInt("audioRevision", 1);
            long completedMs = json.optLong("completedMs", 0L);
            if (lectureUid.isEmpty()) {
                return null;
            }
            JSONArray array = json.optJSONArray("chunks");
            List<Chunk> chunkList = new ArrayList<>();
            if (array != null) {
                for (int i = 0; i < array.length(); i++) {
                    JSONObject item = array.optJSONObject(i);
                    if (item == null) {
                        continue;
                    }
                    File file = new File(revisionDir, item.optString("file", ""));
                    if (!file.isFile() || file.length() <= 0) {
                        continue;
                    }
                    chunkList.add(new Chunk(
                            item.optInt("index", i),
                            file,
                            item.optLong("startMs", 0L),
                            item.optLong("durationMs", 0L)
                    ));
                }
            }
            File pending = new File(revisionDir, "pending.wav");
            if (pending.isFile() && pending.length() > 44L + 3200L) {
                long pcmBytes = pending.length() - 44L;
                long pendingDurationMs = Math.max(1L, pcmBytes * 1000L / BYTES_PER_SECOND);
                if (pendingDurationMs >= 200L) {
                    int pendingIndex = 0;
                    for (Chunk existing : chunkList) {
                        pendingIndex = Math.max(pendingIndex, existing.getIndex() + 1);
                    }
                    chunkList.add(new Chunk(pendingIndex, pending, completedMs, pendingDurationMs));
                    completedMs += pendingDurationMs;
                }
            }
            if (chunkList.isEmpty()) {
                return null;
            }
            long timestamp = json.optLong("updatedAt", 0L);
            if (timestamp <= 0L && stateFile.lastModified() > 0L) {
                timestamp = stateFile.lastModified();
            }
            if (timestamp <= 0L) {
                timestamp = now;
            }
            return new RecoverableSession(lectureUid, audioRevision, completedMs, timestamp,
                    chunkList, stateFile);
        } catch (Exception e) {
            return null;
        }
    }

    /** 结果页进入后把该会话重新标记为未完成：进程若在此页被杀，下次启动仍可恢复。 */
    public static void markSessionPending(Context context, String lectureUid, int audioRevision) {
        updateSessionFinished(context, lectureUid, audioRevision, false);
    }

    /** 正常完成/离开结果页后把会话标记为已结束，不再弹出未完成录音。 */
    public static void markSessionFinished(Context context, String lectureUid, int audioRevision) {
        updateSessionFinished(context, lectureUid, audioRevision, true);
    }

    private static void updateSessionFinished(Context context, String lectureUid,
                                              int audioRevision, boolean finished) {
        if (context == null || lectureUid == null || lectureUid.isEmpty()) {
            return;
        }
        File stateFile = new File(new File(new File(rootDir(context), lectureUid),
                "r" + audioRevision), STATE_FILE);
        if (!stateFile.isFile()) {
            return;
        }
        try {
            JSONObject json = new JSONObject(readText(stateFile));
            json.put("finished", finished);
            json.put("updatedAt", System.currentTimeMillis());
            writeText(stateFile, json.toString());
        } catch (Exception ignored) {
        }
    }

    /**
     * 结果页真实静态波形：逐个读取 WAV 分片，按 200ms 切片计算 RMS 响度并合并为固定数量的竖条。
     */
    public static float[] buildResultLevels(List<String> paths, int barCount) {
        if (paths == null || paths.isEmpty() || barCount <= 0) {
            return new float[0];
        }
        final int sliceSamples = SAMPLE_RATE * 200 / 1000;
        List<Float> slices = new ArrayList<>();
        byte[] buffer = new byte[8192];
        for (String path : paths) {
            if (path == null) {
                continue;
            }
            File file = new File(path);
            if (!file.isFile() || file.length() <= 44L) {
                continue;
            }
            try (FileInputStream in = new FileInputStream(file)) {
                long skipped = 0L;
                while (skipped < 44L) {
                    long n = in.skip(44L - skipped);
                    if (n <= 0L) {
                        if (in.read() < 0) {
                            break;
                        }
                        skipped++;
                    } else {
                        skipped += n;
                    }
                }
                int pendingLow = -1;
                double sumSquares = 0d;
                int fill = 0;
                int read;
                while ((read = in.read(buffer)) > 0) {
                    int i = 0;
                    if (pendingLow >= 0 && read > 0) {
                        int hi = buffer[0];
                        short value = (short) ((hi << 8) | pendingLow);
                        sumSquares += (double) value * value;
                        fill++;
                        if (fill >= sliceSamples) {
                            slices.add(levelFromSquares(sumSquares, fill));
                            sumSquares = 0d;
                            fill = 0;
                        }
                        pendingLow = -1;
                        i = 1;
                    }
                    for (; i + 1 < read; i += 2) {
                        int lo = buffer[i] & 0xFF;
                        int hi = buffer[i + 1];
                        short value = (short) ((hi << 8) | lo);
                        sumSquares += (double) value * value;
                        fill++;
                        if (fill >= sliceSamples) {
                            slices.add(levelFromSquares(sumSquares, fill));
                            sumSquares = 0d;
                            fill = 0;
                        }
                    }
                    if (i < read) {
                        pendingLow = buffer[i] & 0xFF;
                    }
                }
                if (fill > 0) {
                    slices.add(levelFromSquares(sumSquares, fill));
                }
            } catch (IOException ignored) {
            }
        }
        if (slices.isEmpty()) {
            return new float[0];
        }
        float[] raw = new float[slices.size()];
        for (int i = 0; i < raw.length; i++) {
            raw[i] = slices.get(i);
        }
        float[] resampled = resampleLevels(raw, barCount);
        return normalizeLevelsForDisplay(resampled);
    }

    private static float levelFromSquares(double sumSquares, int count) {
        if (count <= 0 || sumSquares <= 0d) {
            return 0f;
        }
        double rms = Math.sqrt(sumSquares / count);
        if (rms < 1d) {
            return 0f;
        }
        double db = 20d * Math.log10(rms / 32768d);
        double normalized = clamp01((db + 50d) / 50d);
        return (float) clamp01(Math.pow(normalized, 0.85d));
    }

    private static float[] resampleLevels(float[] source, int targetCount) {
        float[] result = new float[targetCount];
        if (source == null || source.length == 0) {
            return result;
        }
        int sourceLength = source.length;
        for (int i = 0; i < targetCount; i++) {
            int start = (int) ((long) i * sourceLength / targetCount);
            int end = (int) ((long) (i + 1) * sourceLength / targetCount);
            if (end <= start) {
                end = Math.min(sourceLength, start + 1);
            }
            if (start >= sourceLength) {
                start = sourceLength - 1;
            }
            double sum = 0d;
            for (int j = start; j < end; j++) {
                sum += clamp01(source[j]);
            }
            int span = Math.max(1, end - start);
            result[i] = (float) clamp01(sum / span);
        }
        return result;
    }

    private static float[] normalizeLevelsForDisplay(float[] source) {
        if (source == null || source.length == 0) {
            return new float[0];
        }
        float max = 0f;
        for (float v : source) {
            if (v > max) {
                max = v;
            }
        }
        if (max <= 0.02f) {
            return Arrays.copyOf(source, source.length);
        }
        float[] out = new float[source.length];
        for (int i = 0; i < source.length; i++) {
            double rel = clamp01(source[i] / (double) max);
            out[i] = (float) clamp01(Math.pow(rel, 0.72d));
        }
        int voiced = 0;
        for (float v : out) {
            if (v >= 0.35f) {
                voiced++;
            }
        }
        if (voiced < Math.max(2, out.length / 12)) {
            return new float[0];
        }
        return out;
    }

    private static double clamp01(double value) {
        if (value < 0d) {
            return 0d;
        }
        if (value > 1d) {
            return 1d;
        }
        return value;
    }

    private static void writeFinished(File stateFile) {
        if (stateFile == null || !stateFile.isFile()) {
            return;
        }
        try {
            String raw = readText(stateFile);
            JSONObject json = new JSONObject(raw);
            json.put("finished", true);
            json.put("updatedAt", System.currentTimeMillis());
            writeText(stateFile, json.toString());
        } catch (Exception ignored) {
        }
    }

    private static String readText(File file) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static void writeText(File target, String content) {
        try (FileOutputStream out = new FileOutputStream(target)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
            out.flush();
        } catch (IOException ignored) {
        }
    }

    private static File rootDir(Context context) {
        File baseDir = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC);
        return baseDir == null
                ? new File(context.getFilesDir(), "audio")
                : new File(baseDir, "classnote_audio");
    }

    private void writeState(boolean finished) {
        if (stateFile == null) {
            return;
        }
        JSONObject json = new JSONObject();
        try {
            json.put("lectureUid", sessionLectureUid == null ? "" : sessionLectureUid);
            json.put("audioRevision", sessionAudioRevision);
            json.put("completedMs", completedDurationMs);
            json.put("finished", finished);
            json.put("updatedAt", System.currentTimeMillis());
            JSONArray array = new JSONArray();
            for (Chunk chunk : chunks) {
                JSONObject item = new JSONObject();
                item.put("index", chunk.getIndex());
                item.put("file", chunk.getFile().getName());
                item.put("startMs", chunk.getStartMs());
                item.put("durationMs", chunk.getDurationMs());
                array.put(item);
            }
            json.put("chunks", array);
            writeText(stateFile, json.toString());
        } catch (JSONException ignored) {
        }
    }
}
