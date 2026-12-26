package com.classnote.app.ui.record;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import com.classnote.app.MainActivity;
import com.classnote.app.R;
import com.classnote.app.data.remote.LiveStreamClient;
import com.classnote.app.model.Highlight;
import com.classnote.app.recorder.AudioChunkRecorder;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * 录音页：右侧为录音主界面（计时、波形、标重点、开始/结束），左滑进入实时转写页；
 * 实时转写页右上角可切换 英→中 / 中→英 / 不翻译；结束录音后进入结果页。
 */
public class RecordActivity extends AppCompatActivity {

    private static final long MIN_RECORD_MS = 2000L;
    private static final String MODE_EN_TO_ZH = "en_to_zh";
    private static final String MODE_ZH_TO_EN = "zh_to_en";
    private static final String MODE_OFF = "off";
    private static final String PREFS = "record_prefs";
    private static final String KEY_LIVE_MODE = "translate_mode";
    public static final String EXTRA_RESUME_UID = "resume_lecture_uid";
    public static final String EXTRA_RESUME_REVISION = "resume_audio_revision";

    // 供首页底部录音图标展示跟随声音起伏的波形（收起录音页后录音仍在后台继续）
    private static volatile boolean activeRecording;
    private static volatile boolean activePaused;
    private static volatile float activeWaveLevel;

    public static boolean isRecordingActive() {
        return activeRecording;
    }

    public static float getLiveWaveLevel() {
        return activeRecording && !activePaused ? activeWaveLevel : 0f;
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private AudioChunkRecorder recorder;
    private final List<LiveTranscriptAdapter.Entry> liveEntries = new ArrayList<>();
    private LiveTranscriptAdapter liveAdapter;

    private ViewPager2 pager;
    private View barRecord;
    private View barLive;
    private View bottomPanel;
    private View liveTimeRow;
    private TextView tvTitle;
    private TextView tvTimer;
    private TextView tvLimit;
    private TextView tvStatus;
    private TextView tvLiveStatus;
    private TextView tvLiveError;
    private TextView tvLiveEmpty;
    private TextView tvLiveTime;
    private TextView tvLiveSwapValue;
    private View btnHighlight;
    private View btnQuickPhoto;
    private View btnQuickNote;
    private View btnRecords;
    private TextView tvRecordBadge;
    private RecordingWaveView waveView;
    private List<float[]> restoredWaveSamples;
    private LiveTimeWaveView liveWaveLeft;
    private LiveTimeWaveView liveWaveRight;
    private RecyclerView rvLive;
    private ImageButton btnStart;
    private ImageButton btnFinish;
    private ImageButton btnCollapse;
    private ImageButton btnClose;

    private String lectureUid;
    private int audioRevision = 1;
    private String title;
    private boolean recording;
    private boolean paused;
    private long recordingStartedAt;
    private long highlightedCount;
    private String liveMode = MODE_OFF;
    private LiveStreamClient liveStream;
    private PopupWindow translatePopup;
    private boolean liveStarted;
    private boolean pageBound;
    private String liveStatusFromServer;
    private String liveErrorText;
    private boolean liveHasFinal;
    private long partialStartMs = -1L;
    private String partialText = "";
    private boolean suppressRecoverDialog;
    private File pendingPhotoFile;
    private long pendingPhotoAtMs;

    private final ActivityResultLauncher<Uri> takePictureLauncher =
            registerForActivityResult(new ActivityResultContracts.TakePicture(), this::onQuickPhotoTaken);

    private final ActivityResultLauncher<String> imagePickerLauncher =
            registerForActivityResult(new ActivityResultContracts.GetContent(), this::onQuickPhotoPicked);

    private final ActivityResultLauncher<String> micPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted) {
                    beginRecording();
                } else {
                    Toast.makeText(this, R.string.record_permission_denied, Toast.LENGTH_SHORT).show();
                }
            });

    private final Runnable timerRunnable = new Runnable() {
        @Override
        public void run() {
            if (!recording) {
                return;
            }
            long elapsed = recorder.getElapsedMs();
            if (tvTimer != null) {
                tvTimer.setText(formatDuration(elapsed));
            }
            if (tvLiveTime != null) {
                tvLiveTime.setText(formatDuration(elapsed));
            }
            if (waveView != null) {
                waveView.setElapsedMs(elapsed);
                if (!paused) {
                    int amp = recorder.getMaxAmplitude();
                    float ratio = Math.min(1f, amp / 26000f);
                    activeWaveLevel = ratio;
                    // 以真实录音时长对齐到固定 100ms 栅格；若定时器偶发延迟，补齐中间栅格避免缺一根柱子
                    long lastSample = waveView.getLastSampleMs();
                    long grid = (elapsed / 100L) * 100L;
                    if (grid > 0L && grid > lastSample) {
                        long start = lastSample <= 0L ? 100L : lastSample + 100L;
                        if (start > grid) {
                            start = grid;
                        }
                        for (long time = start; time <= grid; time += 100L) {
                            waveView.addSample(time, ratio);
                        }
                    }
                } else {
                    activeWaveLevel = 0f;
                }
            }
            handler.postDelayed(this, 100L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_record);
        recorder = new AudioChunkRecorder(this);
        lectureUid = UUID.randomUUID().toString();
        title = buildDefaultTitle();
        QuickRecordStore.setTimeProvider(() -> recording && recorder != null ? recorder.getElapsedMs() : 0L);
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        liveMode = normalizeMode(prefs.getString(KEY_LIVE_MODE, MODE_OFF));

        bindCommonViews();
        setupPager();
        setupPopup();
        refreshLiveModeUi();
        updateRecordPageState();
        updateLivePageState();
        updateActivePageUi(0);

        String resumeUid = getIntent().getStringExtra(EXTRA_RESUME_UID);
        if (resumeUid != null && !resumeUid.isEmpty()) {
            int resumeRevision = getIntent().getIntExtra(EXTRA_RESUME_REVISION, 1);
            AudioChunkRecorder.RecoverableSession target = null;
            for (AudioChunkRecorder.RecoverableSession session
                    : AudioChunkRecorder.findRecoverableSessions(this)) {
                if (resumeUid.equals(session.getLectureUid())
                        && resumeRevision == session.getAudioRevision()) {
                    target = session;
                    break;
                }
            }
            if (target != null) {
                resumeRecoveredSession(target);
            } else if (!suppressRecoverDialog) {
                handler.postDelayed(this::checkRecoverableSession, 300);
            }
        } else if (!suppressRecoverDialog) {
            handler.postDelayed(this::checkRecoverableSession, 300);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent == null) {
            return;
        }
        setIntent(intent);
        if (recording) {
            return;
        }
        String resumeUid = intent.getStringExtra(EXTRA_RESUME_UID);
        if (resumeUid == null || resumeUid.isEmpty()) {
            return;
        }
        int resumeRevision = intent.getIntExtra(EXTRA_RESUME_REVISION, 1);
        for (AudioChunkRecorder.RecoverableSession session
                : AudioChunkRecorder.findRecoverableSessions(this)) {
            if (resumeUid.equals(session.getLectureUid())
                    && resumeRevision == session.getAudioRevision()) {
                resumeRecoveredSession(session);
                return;
            }
        }
    }

    /** 从旧版未完成录音弹窗选择“继续录音”：保留已有分片和时长，继续往同一个会话追加录音。 */
    private void resumeRecoveredSession(AudioChunkRecorder.RecoverableSession session) {
        lectureUid = session.getLectureUid();
        audioRevision = session.getAudioRevision();
        title = buildDefaultTitle(session.getUpdatedAtMs());
        if (tvTitle != null) {
            tvTitle.setText(title);
        }
        recorder.setPcmListener((pcm, length) -> {
            LiveStreamClient stream = liveStream;
            if (stream != null) {
                stream.sendPcm(pcm, length);
            }
        });
        // 必须在 resumeSession 之前还原波形：续录会把 pending.wav 改名成正式分片，提前读取才能拿到完整旧音频
        long restoredMs = session.getCompletedDurationMs();
        List<float[]> restored = AudioChunkRecorder.buildWaveformSamples(
                session.getChunks(), restoredMs, 12_500L);
        try {
            recorder.resumeSession(session, message -> runOnUiThread(() -> {
                if (message != null && !message.trim().isEmpty()) {
                    Toast.makeText(this, getString(R.string.record_recorder_error, message),
                            Toast.LENGTH_LONG).show();
                }
            }));
        } catch (IOException | RuntimeException e) {
            Toast.makeText(this, getString(R.string.record_recorder_error,
                    e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()),
                    Toast.LENGTH_LONG).show();
            return;
        }
        recording = true;
        paused = false;
        activeRecording = true;
        activePaused = false;
        activeWaveLevel = 0f;
        recordingStartedAt = System.currentTimeMillis();
        refreshRecordBadge();
        if (waveView != null) {
            waveView.clear();
            waveView.setElapsedMs(restoredMs);
            waveView.setSamples(restored);
            restoredWaveSamples = null;
            syncWaveMarks();
        } else {
            restoredWaveSamples = restored;
        }
        if (tvTimer != null) {
            tvTimer.setText(formatDuration(recorder.getElapsedMs()));
        }
        updateRecordPageState();
        updateLivePageState();
        handler.removeCallbacks(timerRunnable);
        handler.post(timerRunnable);
        if (pager != null && pager.getCurrentItem() == RecordPagerAdapter.PAGE_LIVE) {
            startLiveStreamIfNeeded();
        }
    }

    private void bindCommonViews() {
        barRecord = findViewById(R.id.bar_record);
        barLive = findViewById(R.id.bar_live);
        bottomPanel = findViewById(R.id.bottom_panel);
        liveTimeRow = findViewById(R.id.live_time_row);
        tvTitle = findViewById(R.id.tv_title);
        tvLiveTime = findViewById(R.id.tv_live_time);
        tvTitle.setText(title);
        btnRecords = findViewById(R.id.btn_records);
        tvRecordBadge = findViewById(R.id.tv_record_badge);
        if (btnRecords != null) {
            btnRecords.setOnClickListener(v -> openQuickRecordsSheet());
        }

        btnCollapse = findViewById(R.id.btn_collapse);
        btnStart = findViewById(R.id.btn_start);
        btnFinish = findViewById(R.id.btn_finish);
        btnClose = findViewById(R.id.btn_close);

        btnCollapse.setOnClickListener(v -> onCollapse());
        btnClose.setOnClickListener(v -> onCloseClicked());
        btnStart.setOnClickListener(v -> onStartOrStopClicked());
        btnFinish.setOnClickListener(v -> onFinishClicked());
        barRecord.setOnClickListener(v -> {
            if (pager != null) {
                pager.setCurrentItem(RecordPagerAdapter.PAGE_RECORD, true);
            }
        });
        barLive.setOnClickListener(v -> {
            if (pager != null) {
                pager.setCurrentItem(RecordPagerAdapter.PAGE_LIVE, true);
            }
        });
        findViewById(R.id.iv_rename).setOnClickListener(v -> showRenameDialog());

        View quickPhoto = findViewById(R.id.btn_quick_photo);
        View quickNote = findViewById(R.id.btn_quick_note);
        btnQuickPhoto = quickPhoto;
        btnQuickNote = quickNote;
        quickPhoto.setOnClickListener(v -> onQuickPhotoClicked());
        quickNote.setOnClickListener(v -> {
            if (!recording) {
                Toast.makeText(this, R.string.record_not_started, Toast.LENGTH_SHORT).show();
                return;
            }
            showQuickNoteDialog();
        });
    }

    private void setupPager() {
        pager = findViewById(R.id.record_pager);
        RecordPagerAdapter adapter = new RecordPagerAdapter(getLayoutInflater(), new RecordPagerAdapter.PageCallback() {
            @Override
            public void onRecordPageReady(View root) {
                waveView = root.findViewById(R.id.wave_view);
                tvStatus = root.findViewById(R.id.tv_status);
                tvTimer = root.findViewById(R.id.tv_timer);
                tvLimit = root.findViewById(R.id.tv_limit);
                btnHighlight = root.findViewById(R.id.btn_highlight);
                btnHighlight.setOnClickListener(v -> onHighlightClicked());
                if (recording) {
                    tvStatus.setText(paused ? R.string.record_status_paused : R.string.record_status_recording);
                    waveView.setElapsedMs(recorder.getElapsedMs());
                    if (restoredWaveSamples != null && !restoredWaveSamples.isEmpty()
                            && waveView.getLastSampleMs() == 0L) {
                        waveView.setSamples(restoredWaveSamples);
                    }
                    restoredWaveSamples = null;
                    syncWaveMarks();
                    tvTimer.setText(formatDuration(recorder.getElapsedMs()));
                } else {
                    tvTimer.setText(R.string.record_timer_placeholder);
                            tvLimit.setText(getString(R.string.record_limit_note, 180));
                }
            }

            @Override
            public void onLivePageReady(View root) {
                pageBound = true;
                rvLive = root.findViewById(R.id.rv_live_transcript);
                tvLiveStatus = root.findViewById(R.id.tv_live_status);
                tvLiveError = root.findViewById(R.id.tv_live_error);
                tvLiveEmpty = root.findViewById(R.id.tv_live_empty);
                tvLiveSwapValue = root.findViewById(R.id.tv_live_swap_value);
                liveWaveLeft = findLiveWave(root, true);
                liveWaveRight = findLiveWave(root, false);
                liveAdapter = new LiveTranscriptAdapter();
                liveAdapter.setShowBilingual(!MODE_OFF.equals(liveMode));
                liveAdapter.setEntries(liveEntries);
                rvLive.setLayoutManager(new LinearLayoutManager(RecordActivity.this));
                rvLive.setAdapter(liveAdapter);
                root.findViewById(R.id.btn_live_swap).setOnClickListener(v -> showTranslatePopup(v));
                refreshLiveModeUi();
                updateLivePageState();
            }
        });
        pager.setAdapter(adapter);
        pager.setOffscreenPageLimit(2);
        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                updateActivePageUi(position);
                if (position == RecordPagerAdapter.PAGE_LIVE && recording) {
                    startLiveStreamIfNeeded();
                }
            }
        });
    }

    private LiveTimeWaveView findLiveWave(View root, boolean first) {
        View row = root.findViewById(R.id.live_time_row);
        if (!(row instanceof android.view.ViewGroup)) {
            return null;
        }
        android.view.ViewGroup group = (android.view.ViewGroup) row;
        LiveTimeWaveView found = null;
        int index = 0;
        boolean firstIndex = true;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child instanceof LiveTimeWaveView) {
                if (first && firstIndex) {
                    return (LiveTimeWaveView) child;
                }
                firstIndex = false;
                found = (LiveTimeWaveView) child;
                index++;
                if (!first && index >= 2) {
                    return found;
                }
            }
        }
        return first ? null : found;
    }

    private void updateActivePageUi(int position) {
        boolean live = position == RecordPagerAdapter.PAGE_LIVE;
        barRecord.setBackgroundResource(live ? R.drawable.bg_dash_gray : R.drawable.bg_dash_primary);
        barLive.setBackgroundResource(live ? R.drawable.bg_dash_primary : R.drawable.bg_dash_gray);
        // 旧版效果：底部白色面板在两页都保留；实时页顶部多一行“录音时长 + 两侧小波形”，
        // 随手拍/随手记与关闭/录音/结束按钮整体缩小一档。
        bottomPanel.setVisibility(View.VISIBLE);
        liveTimeRow.setVisibility(live ? View.VISIBLE : View.GONE);
        int padH = dp(live ? 16 : 20);
        bottomPanel.setPadding(padH, dp(live ? 8 : 14), padH, dp(live ? 12 : 18));
        View quickRow = findViewById(R.id.quick_row);
        if (quickRow != null && quickRow.getLayoutParams() instanceof android.widget.LinearLayout.LayoutParams) {
            android.widget.LinearLayout.LayoutParams qp =
                    (android.widget.LinearLayout.LayoutParams) quickRow.getLayoutParams();
            qp.topMargin = 0;
            quickRow.setLayoutParams(qp);
        }
        View actionRow = findViewById(R.id.action_row);
        if (actionRow != null && actionRow.getLayoutParams() instanceof android.widget.LinearLayout.LayoutParams) {
            android.widget.LinearLayout.LayoutParams ap =
                    (android.widget.LinearLayout.LayoutParams) actionRow.getLayoutParams();
            ap.topMargin = dp(live ? 2 : 16);
            actionRow.setLayoutParams(ap);
        }
        scaleBottomButtons(live);
        if (live) {
            dismissTranslatePopup();
        }
    }

    private void scaleBottomButtons(boolean live) {
        int quickH = dp(live ? 36 : 44);
        int quickIcon = dp(live ? 16 : 19);
        float quickText = live ? 13f : 15f;
        int[] quickIds = {R.id.btn_quick_photo, R.id.btn_quick_note};
        for (int id : quickIds) {
            View btn = findViewById(id);
            if (btn == null) {
                continue;
            }
            if (btn.getLayoutParams() instanceof android.widget.LinearLayout.LayoutParams) {
                android.widget.LinearLayout.LayoutParams lp =
                        (android.widget.LinearLayout.LayoutParams) btn.getLayoutParams();
                lp.height = quickH;
                btn.setLayoutParams(lp);
            }
            if (btn instanceof android.view.ViewGroup) {
                android.view.ViewGroup group = (android.view.ViewGroup) btn;
                for (int i = 0; i < group.getChildCount(); i++) {
                    View child = group.getChildAt(i);
                    if (child instanceof android.widget.ImageView) {
                        android.view.ViewGroup.LayoutParams ip = child.getLayoutParams();
                        ip.width = quickIcon;
                        ip.height = quickIcon;
                        child.setLayoutParams(ip);
                    } else if (child instanceof TextView) {
                        ((TextView) child).setTextSize(quickText);
                    }
                }
            }
        }
        View note = findViewById(R.id.btn_quick_note);
        if (note != null && note.getLayoutParams() instanceof android.widget.LinearLayout.LayoutParams) {
            android.widget.LinearLayout.LayoutParams lp =
                    (android.widget.LinearLayout.LayoutParams) note.getLayoutParams();
            lp.leftMargin = dp(live ? 8 : 10);
            note.setLayoutParams(lp);
        }
        int side = dp(live ? 40 : 52);
        int sidePad = dp(live ? 11 : 14);
        int center = dp(live ? 58 : 72);
        int centerPad = dp(live ? 16 : 20);
        if (btnClose != null) {
            android.view.ViewGroup.LayoutParams lp = btnClose.getLayoutParams();
            lp.width = side;
            lp.height = side;
            btnClose.setLayoutParams(lp);
            btnClose.setPadding(sidePad, sidePad, sidePad, sidePad);
        }
        if (btnFinish != null) {
            android.view.ViewGroup.LayoutParams lp = btnFinish.getLayoutParams();
            lp.width = side;
            lp.height = side;
            btnFinish.setLayoutParams(lp);
            btnFinish.setPadding(sidePad, sidePad, sidePad, sidePad);
        }
        if (btnStart != null) {
            android.view.ViewGroup.LayoutParams lp = btnStart.getLayoutParams();
            lp.width = center;
            lp.height = center;
            btnStart.setLayoutParams(lp);
            btnStart.setPadding(centerPad, centerPad, centerPad, centerPad);
        }
    }

    private void onStartOrStopClicked() {
        if (recording) {
            togglePause();
            return;
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO);
            return;
        }
        beginRecording();
    }

    private void beginRecording() {
        if (recording) {
            return;
        }
        lectureUid = UUID.randomUUID().toString();
        audioRevision = 1;
        title = buildDefaultTitle();
        if (tvTitle != null) {
            tvTitle.setText(title);
        }
        refreshRecordBadge();
        liveEntries.clear();
        liveStarted = false;
        liveHasFinal = false;
        liveStatusFromServer = null;
        liveErrorText = null;
        partialStartMs = -1L;
        partialText = "";
        highlightedCount = 0;
        if (waveView != null) {
            waveView.clear();
        }
        refreshLiveAdapter();
        updateActivePageUi(pager != null ? pager.getCurrentItem() : 0);

        recorder.setPcmListener((pcm, length) -> {
            LiveStreamClient stream = liveStream;
            if (stream != null) {
                stream.sendPcm(pcm, length);
            }
        });
        try {
            recorder.start(lectureUid, audioRevision, message -> runOnUiThread(() -> {
                if (message != null && !message.trim().isEmpty()) {
                    Toast.makeText(this, getString(R.string.record_recorder_error, message),
                            Toast.LENGTH_LONG).show();
                }
            }));
        } catch (IOException | RuntimeException e) {
            Toast.makeText(this, getString(R.string.record_recorder_error,
                    e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()),
                    Toast.LENGTH_LONG).show();
            return;
        }
        recording = true;
        paused = false;
        activeRecording = true;
        activePaused = false;
        activeWaveLevel = 0f;
        recordingStartedAt = System.currentTimeMillis();
        updateRecordPageState();
        updateLivePageState();
        handler.removeCallbacks(timerRunnable);
        handler.post(timerRunnable);
        if (pager != null && pager.getCurrentItem() == RecordPagerAdapter.PAGE_LIVE) {
            startLiveStreamIfNeeded();
        }
    }

    private void onFinishClicked() {
        if (!recording) {
            Toast.makeText(this, R.string.record_not_started, Toast.LENGTH_SHORT).show();
            return;
        }
        finishRecordingAndOpenResult();
    }

    private void togglePause() {
        if (!recording || recorder == null) {
            return;
        }
        paused = !paused;
        activePaused = paused;
        if (paused) {
            activeWaveLevel = 0f;
            recorder.pause();
            closeLiveStream();
        } else {
            recorder.resume();
        }
        updateRecordPageState();
        updateLivePageState();
        if (!paused && pager != null && pager.getCurrentItem() == RecordPagerAdapter.PAGE_LIVE) {
            startLiveStreamIfNeeded();
        }
    }

    private void finishRecordingAndOpenResult() {
        if (!recording) {
            return;
        }
        long elapsed = recorder.getElapsedMs();
        recording = false;
        handler.removeCallbacks(timerRunnable);
        closeLiveStream();
        List<AudioChunkRecorder.Chunk> chunks = recorder.stopRecording();
        if (timerRunnable != null) {
            handler.removeCallbacks(timerRunnable);
        }
        if (elapsed < MIN_RECORD_MS || chunks.isEmpty()) {
            recorder.cancel();
            QuickRecordStore.clear(this, lectureUid);
            QuickPhotoStore.deleteForLecture(this, lectureUid);
            resetToIdle();
            refreshRecordBadge();
            Toast.makeText(this, R.string.record_too_short, Toast.LENGTH_SHORT).show();
            return;
        }
        launchResultPage(chunks, elapsed);
        resetToIdle();
    }

    private void launchResultPage(List<AudioChunkRecorder.Chunk> chunks, long durationMs) {
        ArrayList<String> paths = new ArrayList<>();
        long[] starts = new long[chunks.size()];
        long[] durations = new long[chunks.size()];
        for (int i = 0; i < chunks.size(); i++) {
            AudioChunkRecorder.Chunk chunk = chunks.get(i);
            paths.add(chunk.getFile().getAbsolutePath());
            starts[i] = chunk.getStartMs();
            durations[i] = chunk.getDurationMs();
        }
        Intent intent = new Intent(this, RecordResultActivity.class);
        intent.putExtra(RecordResultActivity.EXTRA_TITLE, title);
        intent.putExtra(RecordResultActivity.EXTRA_DURATION_MS, durationMs);
        intent.putExtra(RecordResultActivity.EXTRA_LECTURE_UID, lectureUid);
        intent.putExtra(RecordResultActivity.EXTRA_AUDIO_REVISION, audioRevision);
        intent.putStringArrayListExtra(RecordResultActivity.EXTRA_CHUNK_PATHS, paths);
        intent.putExtra(RecordResultActivity.EXTRA_CHUNK_STARTS, starts);
        intent.putExtra(RecordResultActivity.EXTRA_CHUNK_DURATIONS, durations);
        startActivity(intent);
    }

    private void resetToIdle() {
        recording = false;
        paused = false;
        activeRecording = false;
        activePaused = false;
        activeWaveLevel = 0f;
        handler.removeCallbacks(timerRunnable);
        if (waveView != null) {
            waveView.clear();
        }
        if (tvTimer != null) {
            tvTimer.setText(R.string.record_timer_placeholder);
        }
        if (tvLiveTime != null) {
            tvLiveTime.setText(R.string.record_timer_placeholder);
        }
        updateRecordPageState();
        updateLivePageState();
    }

    private void updateRecordPageState() {
        if (tvStatus != null) {
            if (recording) {
                tvStatus.setText(paused ? R.string.record_status_paused : R.string.record_status_recording);
            } else {
                tvStatus.setText(R.string.record_status_idle);
            }
        }
        if (btnStart != null) {
            if (recording) {
                btnStart.setImageResource(paused ? R.drawable.ic_mic : R.drawable.ic_pause_white);
                btnStart.setContentDescription(getString(paused
                        ? R.string.record_resume : R.string.record_pause));
            } else {
                btnStart.setImageResource(R.drawable.ic_mic);
                btnStart.setContentDescription(getString(R.string.record_start_desc));
            }
            btnStart.setBackgroundResource(R.drawable.bg_circle_primary);
        }
        if (tvLimit != null) {
            tvLimit.setText(getString(R.string.record_limit_note, 180));
        }
    }

    private void onCollapse() {
        if (recording) {
            // 录音中（含暂停）收起：回到主界面，录音页保留在任务栈中继续运行
            Intent intent = new Intent(this, MainActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            startActivity(intent);
            return;
        }
        finish();
    }

    private void onCloseClicked() {
        if (!recording) {
            finish();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.record_close_confirm_title)
                .setMessage(R.string.record_close_confirm_message)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.record_discard, (dialog, which) -> discardRecording())
                .show();
    }

    private void discardRecording() {
        recording = false;
        handler.removeCallbacks(timerRunnable);
        closeLiveStream();
        recorder.cancel();
        QuickRecordStore.clear(this, lectureUid);
        QuickPhotoStore.deleteForLecture(this, lectureUid);
        liveEntries.clear();
        refreshLiveAdapter();
        resetToIdle();
        refreshRecordBadge();
        Toast.makeText(this, R.string.record_cancel_tip, Toast.LENGTH_SHORT).show();
    }

    private void showRenameDialog() {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setSingleLine(true);
        input.setText(title);
        input.setSelection(title.length());
        new AlertDialog.Builder(this)
                .setTitle(R.string.record_name_dialog)
                .setView(input)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.record_quick_note_save, (dialog, which) -> {
                    String value = input.getText().toString().trim();
                    if (!value.isEmpty()) {
                        title = value;
                        tvTitle.setText(title);
                    }
                })
                .show();
    }

    private void showQuickNoteDialog() {
        if (!recording) {
            Toast.makeText(this, R.string.record_not_started, Toast.LENGTH_SHORT).show();
            return;
        }
        QuickNoteSheet.show(this, "note_" + lectureUid,
                () -> recording && recorder != null ? recorder.getElapsedMs() : 0L,
                text -> {
                    if (!recording || recorder == null) {
                        return false;
                    }
                    long now = recorder.getElapsedMs();
                    QuickRecordStore.add(this, lectureUid, now,
                            getString(R.string.record_quick_note_label), text);
                    refreshRecordBadge();
                    Toast.makeText(this, getString(R.string.record_mark_done, text),
                            Toast.LENGTH_SHORT).show();
                    return true;
                });
    }

    private void onHighlightClicked() {
        if (!recording) {
            Toast.makeText(this, R.string.record_not_started, Toast.LENGTH_SHORT).show();
            return;
        }
        long now = recorder.getElapsedMs();
        QuickRecordStore.add(this, lectureUid, now,
                getString(R.string.record_highlight_label),
                getString(R.string.record_highlight_done));
        syncWaveMarks();
        refreshRecordBadge();
        Toast.makeText(this, R.string.record_highlight_done, Toast.LENGTH_SHORT).show();
    }

    private void onQuickPhotoClicked() {
        if (!recording) {
            Toast.makeText(this, R.string.record_not_started, Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.record_photo_chooser_title)
                .setItems(new CharSequence[]{
                        getString(R.string.record_photo_take),
                        getString(R.string.record_photo_pick)
                }, (dialog, which) -> {
                    if (which == 0) {
                        takeQuickPhoto();
                    } else {
                        pickQuickPhoto();
                    }
                })
                .show();
    }

    private void takeQuickPhoto() {
        pendingPhotoAtMs = recording && recorder != null ? recorder.getElapsedMs() : 0L;
        pendingPhotoFile = QuickPhotoStore.newPhotoFile(this, lectureUid);
        try {
            takePictureLauncher.launch(QuickPhotoStore.uriFor(this, pendingPhotoFile));
        } catch (ActivityNotFoundException | IllegalArgumentException e) {
            if (pendingPhotoFile != null) {
                pendingPhotoFile.delete();
                pendingPhotoFile = null;
            }
            Toast.makeText(this, R.string.quick_records_add_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void pickQuickPhoto() {
        pendingPhotoAtMs = recording && recorder != null ? recorder.getElapsedMs() : 0L;
        try {
            imagePickerLauncher.launch("image/*");
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.quick_records_add_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void onQuickPhotoTaken(Boolean success) {
        File file = pendingPhotoFile;
        pendingPhotoFile = null;
        if (!Boolean.TRUE.equals(success) || file == null || !file.exists() || file.length() == 0L) {
            if (file != null) {
                file.delete();
            }
            return;
        }
        addQuickPhotoRecord(file, recording && recorder != null ? recorder.getElapsedMs() : pendingPhotoAtMs);
    }

    private void onQuickPhotoPicked(Uri uri) {
        if (uri == null) {
            return;
        }
        final long atMs = recording && recorder != null ? recorder.getElapsedMs() : pendingPhotoAtMs;
        final String uid = lectureUid;
        new Thread(() -> {
            File file = QuickPhotoStore.copyFromUri(getApplicationContext(), uri, uid);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (file == null) {
                    Toast.makeText(this, R.string.quick_records_add_failed, Toast.LENGTH_SHORT).show();
                } else {
                    addQuickPhotoRecord(file, atMs);
                }
            });
        }).start();
    }

    private void addQuickPhotoRecord(File file, long atMs) {
        QuickRecordStore.add(this, lectureUid, atMs,
                getString(R.string.home_quick_photo), file.getAbsolutePath());
        refreshRecordBadge();
        Toast.makeText(this, R.string.record_photo_added, Toast.LENGTH_SHORT).show();
    }

    private void openQuickRecordsSheet() {
        startActivity(QuickRecordsActivity.newIntent(this, lectureUid, title));
    }

    private void refreshRecordBadge() {
        if (btnRecords == null || tvRecordBadge == null) {
            return;
        }
        int count = QuickRecordStore.count(this, lectureUid);
        if (count <= 0) {
            btnRecords.setVisibility(View.GONE);
            tvRecordBadge.setVisibility(View.GONE);
            return;
        }
        btnRecords.setVisibility(View.VISIBLE);
        tvRecordBadge.setVisibility(View.VISIBLE);
        tvRecordBadge.setText(count > 99 ? "99+" : String.valueOf(count));
    }

    /** 仅把“标重点”同步成波形三角标记，随手记和随手拍不显示三角。 */
    private void syncWaveMarks() {
        if (waveView == null) {
            return;
        }
        List<Long> marks = new ArrayList<>();
        String highlightType = getString(R.string.record_highlight_label);
        for (Highlight highlight : QuickRecordStore.getRecords(this, lectureUid)) {
            if (highlightType.equals(highlight.getType())) {
                marks.add(highlight.getTimeMs());
            }
        }
        waveView.setMarks(marks);
    }

    // ---------------- Live transcript ----------------

    private void setupPopup() {
        // Popup 在点击时按需创建
    }

    private void showTranslatePopup(View anchor) {
        if (translatePopup != null && translatePopup.isShowing()) {
            translatePopup.dismiss();
            return;
        }
        View content = getLayoutInflater().inflate(R.layout.popup_live_translate_mode, null);
        content.measure(
                View.MeasureSpec.makeMeasureSpec(dp(160f), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        translatePopup = new PopupWindow(content, dp(160f), content.getMeasuredHeight(), true);
        translatePopup.setOutsideTouchable(true);
        translatePopup.setBackgroundDrawable(null);
        content.findViewById(R.id.row_live_mode_en_to_zh).setOnClickListener(v -> {
            applyLiveMode(MODE_EN_TO_ZH);
            dismissTranslatePopup();
        });
        content.findViewById(R.id.row_live_mode_zh_to_en).setOnClickListener(v -> {
            applyLiveMode(MODE_ZH_TO_EN);
            dismissTranslatePopup();
        });
        content.findViewById(R.id.row_live_mode_off).setOnClickListener(v -> {
            applyLiveMode(MODE_OFF);
            dismissTranslatePopup();
        });
        refreshPopupChecks(content);
        translatePopup.setOnDismissListener(() -> translatePopup = null);
        translatePopup.showAsDropDown(anchor, -dp(28f), dp(2f));
    }

    private void refreshPopupChecks(View content) {
        content.findViewById(R.id.iv_live_mode_en_to_zh_check)
                .setVisibility(MODE_EN_TO_ZH.equals(liveMode) ? View.VISIBLE : View.INVISIBLE);
        content.findViewById(R.id.iv_live_mode_zh_to_en_check)
                .setVisibility(MODE_ZH_TO_EN.equals(liveMode) ? View.VISIBLE : View.INVISIBLE);
        androidx.appcompat.widget.SwitchCompat sw =
                content.findViewById(R.id.sw_live_translate_off);
        sw.setChecked(MODE_OFF.equals(liveMode));
    }

    private void dismissTranslatePopup() {
        if (translatePopup != null) {
            translatePopup.dismiss();
            translatePopup = null;
        }
    }

    private void applyLiveMode(String mode) {
        liveMode = normalizeMode(mode);
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_LIVE_MODE, liveMode).apply();
        if (liveStream != null) {
            liveStream.setTranslateMode(liveMode);
        }
        if (liveAdapter != null) {
            liveAdapter.setShowBilingual(!MODE_OFF.equals(liveMode));
        }
        refreshLiveModeUi();
    }

    private void refreshLiveModeUi() {
        if (tvLiveSwapValue == null) {
            return;
        }
        if (MODE_EN_TO_ZH.equals(liveMode)) {
            tvLiveSwapValue.setText(R.string.live_translate_en_to_zh);
        } else if (MODE_ZH_TO_EN.equals(liveMode)) {
            tvLiveSwapValue.setText(R.string.live_translate_zh_to_en);
        } else {
            tvLiveSwapValue.setText(R.string.live_translate_multi);
        }
    }

    private void startLiveStreamIfNeeded() {
        if (liveStream != null || !recording) {
            return;
        }
        liveStarted = true;
        liveStatusFromServer = null;
        liveErrorText = null;
        liveStream = new LiveStreamClient(this, liveMode, new LiveStreamClient.Listener() {
            @Override
            public void onReady() {
                liveStatusFromServer = "streaming";
                updateLivePageState();
            }

            @Override
            public void onPartial(String text) {
                acceptLivePartial(text);
            }

            @Override
            public void onFinal(String text, String translation) {
                acceptLiveFinal(text, translation);
            }

            @Override
            public void onError(String message) {
                liveErrorText = message;
                updateLivePageState();
            }

            @Override
            public void onDone() {
                liveStatusFromServer = "done";
                updateLivePageState();
            }
        });
        updateLivePageState();
    }

    private void acceptLivePartial(String text) {
        String value = text == null ? "" : text.trim();
        if (value.isEmpty()) {
            return;
        }
        if (partialStartMs < 0L) {
            partialStartMs = recording ? recorder.getElapsedMs() : 0L;
        }
        partialText = value;
        refreshLiveAdapter();
        scrollLiveToBottom();
        updateLivePageState();
    }

    private void acceptLiveFinal(String text, String translation) {
        String value = text == null ? "" : text.trim();
        if (value.isEmpty()) {
            return;
        }
        long start = partialStartMs >= 0L ? partialStartMs
                : (recording ? Math.max(0L, recorder.getElapsedMs() - 1500L) : 0L);
        liveEntries.add(new LiveTranscriptAdapter.Entry(start, value, translation, false));
        liveHasFinal = true;
        partialStartMs = -1L;
        partialText = "";
        refreshLiveAdapter();
        scrollLiveToBottom();
        updateLivePageState();
    }

    private void refreshLiveAdapter() {
        if (liveAdapter == null) {
            return;
        }
        List<LiveTranscriptAdapter.Entry> display = new ArrayList<>(liveEntries);
        if (!partialText.isEmpty()) {
            display.add(new LiveTranscriptAdapter.Entry(
                    Math.max(0L, partialStartMs), partialText, "", true));
        }
        liveAdapter.setEntries(display);
    }

    private void scrollLiveToBottom() {
        if (rvLive != null && liveAdapter != null && liveAdapter.getItemCount() > 0) {
            rvLive.scrollToPosition(liveAdapter.getItemCount() - 1);
        }
    }

    private void closeLiveStream() {
        LiveStreamClient stream = liveStream;
        liveStream = null;
        if (stream != null) {
            stream.close();
        }
    }

    private void updateLivePageState() {
        if (tvLiveStatus == null) {
            return;
        }
        String status;
        if (!recording) {
            if (liveHasFinal) {
                status = getString(R.string.live_status_done);
            } else if (liveErrorText != null) {
                status = getString(R.string.live_status_unavailable, liveErrorText);
            } else {
                status = getString(R.string.live_status_idle);
            }
        } else if (paused) {
            status = getString(R.string.live_status_paused);
        } else {
            String server = liveStatusFromServer == null ? "" : liveStatusFromServer.trim();
            if (!server.isEmpty()) {
                if ("streaming".equalsIgnoreCase(server) || "listening".equalsIgnoreCase(server)) {
                    status = getString(R.string.live_status_streaming);
                } else if ("connecting".equalsIgnoreCase(server)) {
                    status = getString(R.string.live_status_connecting);
                } else if ("finishing".equalsIgnoreCase(server)) {
                    status = getString(R.string.live_status_finishing);
                } else if ("done".equalsIgnoreCase(server)) {
                    status = getString(R.string.live_status_done);
                } else if (server.startsWith("unavailable")) {
                    status = server;
                } else {
                    status = getString(R.string.live_status_streaming);
                }
            } else if (liveStarted) {
                status = getString(R.string.live_status_connecting);
            } else {
                status = getString(R.string.live_status_recording);
            }
        }
        tvLiveStatus.setText(status);

        if (tvLiveError != null) {
            if (liveErrorText != null && !liveErrorText.trim().isEmpty() && recording) {
                tvLiveError.setText(getString(R.string.live_status_unavailable, liveErrorText));
                tvLiveError.setVisibility(View.VISIBLE);
            } else if (liveErrorText != null && !liveErrorText.trim().isEmpty() && !recording) {
                tvLiveError.setText(getString(R.string.live_error_prefix, liveErrorText));
                tvLiveError.setVisibility(View.VISIBLE);
            } else {
                tvLiveError.setVisibility(View.GONE);
            }
        }

        boolean hasContent = !liveEntries.isEmpty() || !partialText.isEmpty();
        if (rvLive != null) {
            rvLive.setVisibility(hasContent ? View.VISIBLE : View.GONE);
        }
        if (tvLiveEmpty != null) {
            tvLiveEmpty.setVisibility(hasContent ? View.GONE : View.VISIBLE);
            if (recording) {
                tvLiveEmpty.setText(paused ? R.string.live_empty_paused : R.string.live_empty_recording);
            } else {
                tvLiveEmpty.setText(R.string.live_empty_idle);
            }
        }
        boolean running = recording && !paused && liveStream != null;
        if (liveWaveLeft != null) {
            liveWaveLeft.setRunning(running);
        }
        if (liveWaveRight != null) {
            liveWaveRight.setRunning(running);
        }
    }

    // ---------------- Recovery ----------------

    private void checkRecoverableSession() {
        if (recording || suppressRecoverDialog) {
            return;
        }
        RecordingRecovery.showIfAvailable(this, this::finish);
    }

    // ---------------- Helpers ----------------

    private String buildDefaultTitle() {
        return buildDefaultTitle(System.currentTimeMillis());
    }

    private String buildDefaultTitle(long timeMs) {
        long at = timeMs > 0L ? timeMs : System.currentTimeMillis();
        String time = new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date(at));
        return getString(R.string.record_title_format, time);
    }

    private static String normalizeMode(String mode) {
        if (MODE_EN_TO_ZH.equals(mode) || MODE_ZH_TO_EN.equals(mode) || MODE_OFF.equals(mode)) {
            return mode;
        }
        return MODE_OFF;
    }

    private static String formatDuration(long ms) {
        long totalSeconds = Math.max(0L, ms) / 1000L;
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;
        return String.format(Locale.CHINA, "%02d:%02d:%02d", hours, minutes, seconds);
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshRecordBadge();
        syncWaveMarks();
    }

    @Override
    protected void onPause() {
        super.onPause();
        dismissTranslatePopup();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacks(timerRunnable);
        QuickRecordStore.setTimeProvider(null);
        closeLiveStream();
        if (recording) {
            recording = false;
            activeRecording = false;
            activePaused = false;
            activeWaveLevel = 0f;
            // 录音中途退出/划掉任务时保留未完成会话，下次进入可弹出旧版恢复弹窗
            recorder.abandon();
        }
    }
}
