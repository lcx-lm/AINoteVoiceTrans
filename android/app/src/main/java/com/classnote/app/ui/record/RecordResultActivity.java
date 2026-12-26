package com.classnote.app.ui.record;

import android.content.Intent;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.classnote.app.MainActivity;
import com.classnote.app.R;
import com.classnote.app.data.local.LectureRepository;
import com.classnote.app.data.remote.ApiClient;
import com.classnote.app.data.remote.ApiException;
import com.classnote.app.data.remote.JobPoller;
import com.classnote.app.data.remote.LectureProcessingManager;
import com.classnote.app.data.remote.LectureUploadManager;
import com.classnote.app.model.JobData;
import com.classnote.app.model.JobResultData;
import com.classnote.app.recorder.AudioChunkRecorder;
import com.classnote.app.ui.note.NoteActivity;
import com.classnote.app.util.AppExecutors;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 录音完成后的结果页：黑胶播放器 + 波形 + 生成AI总结 / 续录 / 查看记录。 */
public class RecordResultActivity extends AppCompatActivity {

    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_DURATION_MS = "duration_ms";
    public static final String EXTRA_LECTURE_UID = "lecture_uid";
    public static final String EXTRA_AUDIO_REVISION = "audio_revision";
    public static final String EXTRA_CHUNK_PATHS = "chunk_paths";
    public static final String EXTRA_CHUNK_STARTS = "chunk_starts";
    public static final String EXTRA_CHUNK_DURATIONS = "chunk_durations";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private JobPoller jobPoller;

    private VinylRecordView vinylView;
    private ResultAudioWaveView waveView;
    private ImageButton btnPlay;
    private TextView tvCurrent;
    private TextView tvTotal;
    private TextView tvAiTitle;
    private TextView tvResultStatus;
    private TextView tvAiDesc;
    private View optionAiSummary;
    private View optionResume;
    private View optionRecords;

    private String title;
    private String lectureUid;
    private int audioRevision;
    private long durationMs;
    private final List<String> chunkPaths = new ArrayList<>();
    private long[] chunkStarts = new long[0];
    private long[] chunkDurations = new long[0];

    private MediaPlayer mediaPlayer;
    private int currentChunkIndex;
    private boolean playing;
    private boolean seekPending;
    private long completedBeforeMs;
    private boolean uploading;
    private boolean jobDone;
    private boolean keepSessionPendingOnExit;
    private boolean savedOnly;
    private long savedLectureId = -1L;
    private String uploadStatusText;
    private long previewMs;

    private final Runnable progressRunnable = new Runnable() {
        @Override
        public void run() {
            if (!playing || mediaPlayer == null) {
                return;
            }
            boolean dragging = waveView != null && waveView.isDragging();
            if (!seekPending && !dragging) {
                try {
                    previewMs = Math.min(durationMs, completedBeforeMs + mediaPlayer.getCurrentPosition());
                } catch (IllegalStateException ignored) {
                }
                updateProgressUi();
            }
            handler.postDelayed(this, 100L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_record_result);
        jobPoller = new JobPoller(this);

        Intent intent = getIntent();
        title = intent.getStringExtra(EXTRA_TITLE);
        if (title == null || title.trim().isEmpty()) {
            title = getString(R.string.record_title_default);
        }
        lectureUid = intent.getStringExtra(EXTRA_LECTURE_UID);
        if (lectureUid == null) {
            lectureUid = "";
        }
        audioRevision = intent.getIntExtra(EXTRA_AUDIO_REVISION, 1);
        durationMs = Math.max(0L, intent.getLongExtra(EXTRA_DURATION_MS, 0L));
        ArrayList<String> paths = intent.getStringArrayListExtra(EXTRA_CHUNK_PATHS);
        if (paths != null) {
            chunkPaths.addAll(paths);
        }
        chunkStarts = intent.getLongArrayExtra(EXTRA_CHUNK_STARTS);
        if (chunkStarts == null) {
            chunkStarts = new long[0];
        }
        chunkDurations = intent.getLongArrayExtra(EXTRA_CHUNK_DURATIONS);
        if (chunkDurations == null) {
            chunkDurations = new long[0];
        }

        vinylView = findViewById(R.id.vinyl_record);
        waveView = findViewById(R.id.view_waveform);
        btnPlay = findViewById(R.id.btn_play);
        tvCurrent = findViewById(R.id.tv_time_current);
        tvTotal = findViewById(R.id.tv_time_total);
        tvAiTitle = findViewById(R.id.tv_ai_option_title);
        tvResultStatus = findViewById(R.id.tv_result_status);
        tvAiDesc = findViewById(R.id.tv_ai_option_desc);
        optionAiSummary = findViewById(R.id.option_ai_summary);
        optionResume = findViewById(R.id.option_resume);
        optionRecords = findViewById(R.id.option_records);

        TextView tvTitle = findViewById(R.id.tv_title);
        tvTitle.setText(title);

        // 进入结果页后恢复为未完成会话：进程若在此页被杀，下次打开 App 仍可弹出未完成录音恢复
        AudioChunkRecorder.markSessionPending(this, lectureUid, audioRevision);

        tvTotal.setText(formatShort(durationMs));
        tvCurrent.setText(formatShort(0L));
        waveView.setDurationMs(Math.max(1L, durationMs));
        waveView.setProgressMs(0L);
        loadWaveformLevels();
        waveView.setOnSeekListener(new ResultAudioWaveView.OnSeekListener() {
            @Override
            public void onSeekPreview(float ratio) {
                if (tvCurrent != null) {
                    tvCurrent.setText(formatShort((long) (durationMs * ratio)));
                }
            }

            @Override
            public void onSeekCommit(float ratio) {
                startPlaybackFrom((long) (durationMs * ratio));
            }
        });

        btnPlay.setOnClickListener(v -> togglePlay());
        vinylView.setOnClickListener(v -> togglePlay());
        optionAiSummary.setOnClickListener(v -> onAiSummaryClicked());
        optionResume.setOnClickListener(v -> {
            stopPlayback();
            keepSessionPendingOnExit = true;
            Intent resumeIntent = new Intent(this, RecordActivity.class);
            resumeIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            resumeIntent.putExtra(RecordActivity.EXTRA_RESUME_UID, lectureUid);
            resumeIntent.putExtra(RecordActivity.EXTRA_RESUME_REVISION, audioRevision);
            startActivity(resumeIntent);
            finish();
        });
        optionRecords.setOnClickListener(v -> {
            if (lectureUid == null || lectureUid.isEmpty()) {
                return;
            }
            startActivity(QuickRecordsActivity.newIntent(this, lectureUid, title));
        });

        updateOptionUi();
    }

    private void onAiSummaryClicked() {
        if (jobDone && savedLectureId > 0) {
            openNote();
            return;
        }
        if (uploading) {
            return;
        }
        if (chunkPaths.isEmpty()) {
            Toast.makeText(this, R.string.result_no_audio, Toast.LENGTH_SHORT).show();
            return;
        }
        startUploadAndSummarize();
    }

    private void startUploadAndSummarize() {
        stopPlayback();
        List<AudioChunkRecorder.Chunk> chunks = new ArrayList<>();
        for (int i = 0; i < chunkPaths.size(); i++) {
            long start = i < chunkStarts.length ? chunkStarts[i] : 0L;
            long dur = i < chunkDurations.length ? chunkDurations[i] : 0L;
            chunks.add(new AudioChunkRecorder.Chunk(i, new File(chunkPaths.get(i)), start, dur));
        }
        String audioDir = chunkPaths.isEmpty() ? ""
                : new File(chunkPaths.get(0)).getParent();
        keepSessionPendingOnExit = true;
        markRecoveredSessionIgnored();
        LectureProcessingManager.getInstance(this).startProcessing(
                title, lectureUid, audioRevision, durationMs, chunks, audioDir);
        // 生成任务已交给后台，立即回到主界面，首页会显示这条记录及 AI 总结状态
        Intent mainIntent = new Intent(this, MainActivity.class);
        mainIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(mainIntent);
        finish();
    }

    private void fetchAndSaveResult(String jobId) {
        jobPoller.stop();
        uploadStatusText = getString(R.string.result_status_saving);
        updateOptionUi();
        ApiClient.getInstance(this).getJobResult(jobId, new com.classnote.app.data.remote.ApiCallback<JobResultData>() {
            @Override
            public void onSuccess(JobResultData data) {
                AppExecutors.get().io(() -> {
                    try {
                        LectureRepository repository = LectureRepository.get(RecordResultActivity.this);
                        long id = repository.saveJobResult(data, lectureUid, durationMs);
                        if (title != null && !title.trim().isEmpty()
                                && !getString(R.string.record_title_default).equals(title.trim())) {
                            repository.updateTitle(id, title.trim());
                        }
                        String audioDir = chunkPaths.isEmpty() ? ""
                                : new File(chunkPaths.get(0)).getParent();
                        if (!audioDir.isEmpty()) {
                            repository.updateAttachmentPath(id, audioDir);
                        }
                        repository.insertHighlightsIfEmpty(id,
                                QuickRecordStore.getRecords(RecordResultActivity.this, lectureUid));
                        markRecoveredSessionIgnored();
                        AppExecutors.get().main(() -> {
                            savedLectureId = id;
                            jobDone = true;
                            uploading = false;
                            uploadStatusText = getString(R.string.result_status_done);
                            updateOptionUi();
                        });
                    } catch (RuntimeException e) {
                        AppExecutors.get().main(() -> {
                            uploading = false;
                            uploadStatusText = getString(R.string.result_status_failed) + "：" + e.getMessage();
                            updateOptionUi();
                        });
                    }
                });
            }

            @Override
            public void onError(ApiException error) {
                uploading = false;
                uploadStatusText = getString(R.string.result_status_failed) + "：" + error.getMessage();
                updateOptionUi();
            }
        });
    }

    private void markRecoveredSessionIgnored() {
        AudioChunkRecorder.markSessionFinished(this, lectureUid, audioRevision);
        List<AudioChunkRecorder.RecoverableSession> sessions =
                AudioChunkRecorder.findRecoverableSessions(this);
        if (sessions == null) {
            return;
        }
        for (AudioChunkRecorder.RecoverableSession session : sessions) {
            if (lectureUid.equals(session.getLectureUid())
                    && audioRevision == session.getAudioRevision()) {
                session.markIgnored();
            }
        }
    }

    /** 后台从真实 WAV 分片计算结果页波形响度，避免只显示占位波形。 */
    private void loadWaveformLevels() {
        if (waveView == null || chunkPaths.isEmpty()) {
            return;
        }
        List<String> paths = new ArrayList<>(chunkPaths);
        AppExecutors.get().io(() -> {
            float[] levels = AudioChunkRecorder.buildResultLevels(paths, 93);
            if (levels == null || levels.length == 0) {
                return;
            }
            AppExecutors.get().main(() -> {
                if (!isFinishing() && !isDestroyed() && waveView != null) {
                    waveView.setLevels(levels);
                }
            });
        });
    }

    private void updateOptionUi() {
        if (jobDone) {
            tvAiTitle.setText(R.string.result_ai_summary_done);
            tvResultStatus.setText(R.string.result_status_done);
            tvResultStatus.setVisibility(View.VISIBLE);
            tvAiDesc.setVisibility(View.VISIBLE);
        } else {
            tvAiTitle.setText(uploading
                    ? R.string.result_ai_summary_ongoing : R.string.result_ai_summary);
            if (uploadStatusText != null) {
                tvResultStatus.setText(uploadStatusText);
                tvResultStatus.setVisibility(View.VISIBLE);
                boolean failed = uploadStatusText.contains("失败");
                tvAiDesc.setVisibility(failed ? View.VISIBLE : View.GONE);
                if (failed) {
                    tvAiDesc.setText(R.string.result_ai_summary_retry);
                }
            } else {
                tvResultStatus.setVisibility(View.GONE);
                tvAiDesc.setVisibility(View.GONE);
            }
        }
        optionAiSummary.setEnabled(!uploading);
        optionAiSummary.setAlpha(uploading ? 0.72f : 1f);
    }

    private void openNote() {
        Intent intent = new Intent(this, NoteActivity.class);
        intent.putExtra(NoteActivity.EXTRA_LECTURE_ID, savedLectureId);
        startActivity(intent);
        finish();
    }

    // ---------------- Playback ----------------

    private void togglePlay() {
        if (playing) {
            pausePlayback();
        } else {
            startPlayback();
        }
    }

    private void startPlayback() {
        if (chunkPaths.isEmpty()) {
            Toast.makeText(this, R.string.result_no_audio, Toast.LENGTH_SHORT).show();
            return;
        }
        if (previewMs >= durationMs && durationMs > 0L) {
            previewMs = 0L;
            currentChunkIndex = 0;
            completedBeforeMs = 0L;
        }
        if (mediaPlayer == null) {
            startPlaybackFrom(previewMs);
            return;
        }
        playing = true;
        vinylView.setPlaying(true);
        btnPlay.setImageResource(R.drawable.ic_pause_white);
        btnPlay.setContentDescription(getString(R.string.action_pause));
        try {
            mediaPlayer.start();
        } catch (IllegalStateException e) {
            releasePlayer();
            startPlaybackFrom(previewMs);
            return;
        }
        handler.removeCallbacks(progressRunnable);
        handler.post(progressRunnable);
    }

    /** 从指定时间开始播放：点击/拖动波形后调用，自动起播并定位到目标位置。 */
    private void startPlaybackFrom(long ms) {
        if (chunkPaths.isEmpty()) {
            Toast.makeText(this, R.string.result_no_audio, Toast.LENGTH_SHORT).show();
            return;
        }
        long target = Math.max(0L, Math.min(durationMs, ms));
        if (durationMs > 0L && target >= durationMs - 50L) {
            target = 0L;
        }
        handler.removeCallbacks(progressRunnable);
        releasePlayer();
        previewMs = target;
        playing = true;
        seekPending = true;
        vinylView.setPlaying(true);
        btnPlay.setImageResource(R.drawable.ic_pause_white);
        btnPlay.setContentDescription(getString(R.string.action_pause));
        updateProgressUi();
        int index = chunkIndexAt(target);
        long offset = Math.max(0L, target - chunkStartAt(index));
        playChunk(index, offset);
        handler.post(progressRunnable);
    }

    private void pausePlayback() {
        playing = false;
        handler.removeCallbacks(progressRunnable);
        if (mediaPlayer != null) {
            try {
                if (mediaPlayer.isPlaying()) {
                    mediaPlayer.pause();
                    previewMs = Math.min(durationMs, completedBeforeMs + mediaPlayer.getCurrentPosition());
                }
            } catch (IllegalStateException ignored) {
            }
        }
        vinylView.setPlaying(false);
        btnPlay.setImageResource(R.drawable.ic_play_white);
        btnPlay.setContentDescription(getString(R.string.action_play));
        updateProgressUi();
    }

    private void stopPlayback() {
        playing = false;
        handler.removeCallbacks(progressRunnable);
        releasePlayer();
        if (vinylView != null) {
            vinylView.setPlaying(false);
        }
        if (btnPlay != null) {
            btnPlay.setImageResource(R.drawable.ic_play_white);
        }
    }

    private void releasePlayer() {
        seekPending = false;
        if (mediaPlayer != null) {
            try {
                mediaPlayer.reset();
                mediaPlayer.release();
            } catch (RuntimeException ignored) {
            }
            mediaPlayer = null;
        }
    }

    private void playChunk(int index, long startOffsetMs) {
        if (index < 0 || index >= chunkPaths.size()) {
            finishPlayback();
            return;
        }
        File file = new File(chunkPaths.get(index));
        if (!file.exists()) {
            finishPlayback();
            return;
        }
        releasePlayer();
        currentChunkIndex = index;
        completedBeforeMs = chunkStartAt(index);
        long offset = Math.max(0L, startOffsetMs);
        try {
            MediaPlayer player = new MediaPlayer();
            player.setDataSource(file.getAbsolutePath());
            player.prepare();
            player.setOnCompletionListener(mp -> {
                int next = currentChunkIndex + 1;
                if (next < chunkPaths.size()) {
                    playChunk(next, 0L);
                } else {
                    finishPlayback();
                }
            });
            player.setOnErrorListener((mp, what, extra) -> {
                stopPlayback();
                Toast.makeText(this, R.string.result_play_failed, Toast.LENGTH_SHORT).show();
                return true;
            });
            mediaPlayer = player;
            if (offset > 0L) {
                seekPending = true;
                player.setOnSeekCompleteListener(mp -> {
                    if (mediaPlayer != mp) {
                        return;
                    }
                    seekPending = false;
                    if (playing) {
                        try {
                            mp.start();
                        } catch (IllegalStateException ignored) {
                        }
                    }
                });
                player.seekTo((int) offset);
            } else {
                seekPending = false;
                if (playing) {
                    player.start();
                }
            }
        } catch (Exception e) {
            stopPlayback();
            Toast.makeText(this, R.string.result_play_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void finishPlayback() {
        playing = false;
        handler.removeCallbacks(progressRunnable);
        releasePlayer();
        previewMs = 0L;
        completedBeforeMs = 0L;
        currentChunkIndex = 0;
        if (vinylView != null) {
            vinylView.setPlaying(false);
        }
        if (btnPlay != null) {
            btnPlay.setImageResource(R.drawable.ic_play_white);
            btnPlay.setContentDescription(getString(R.string.action_play));
        }
        updateProgressUi();
    }

    private int chunkIndexAt(long ms) {
        if (chunkStarts.length == 0) {
            return 0;
        }
        int index = 0;
        for (int i = 0; i < chunkStarts.length; i++) {
            if (ms >= chunkStarts[i]) {
                index = i;
            }
        }
        return Math.min(index, chunkPaths.size() - 1);
    }

    private long chunkStartAt(int index) {
        if (index < 0 || index >= chunkStarts.length) {
            return 0L;
        }
        return chunkStarts[index];
    }

    private void updateProgressUi() {
        if (tvCurrent != null) {
            tvCurrent.setText(formatShort(previewMs));
        }
        if (waveView != null) {
            waveView.setProgressMs(previewMs);
        }
    }

    private static String formatShort(long ms) {
        long totalSeconds = Math.max(0L, ms) / 1000L;
        return String.format(Locale.CHINA, "%02d:%02d", totalSeconds / 60L, totalSeconds % 60L);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (playing) {
            pausePlayback();
        }
        // 正常离开（返回/查看笔记等）才收尾会话；切后台或划掉任务保持未完成，重启后可恢复
        if (isFinishing() && !keepSessionPendingOnExit) {
            markRecoveredSessionIgnored();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacks(progressRunnable);
        jobPoller.stop();
        releasePlayer();
    }
}
