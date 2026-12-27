package com.classnote.app.ui.xiaoling;

import android.annotation.SuppressLint;
import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.Manifest;
import android.content.pm.PackageManager;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.classnote.app.R;
import com.classnote.app.data.local.LectureRepository;
import com.classnote.app.data.remote.ApiCallback;
import com.classnote.app.data.remote.ApiClient;
import com.classnote.app.data.remote.ApiException;
import com.classnote.app.model.ChatResponse;
import com.classnote.app.model.Collection;
import com.classnote.app.model.Lecture;
import com.classnote.app.ui.note.NoteActivity;
import com.classnote.app.util.AppExecutors;
import com.classnote.app.util.CollectionCoverHelper;
import com.classnote.app.util.InlineEntityHelper;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 问小聆：旧版界面 + 云端 /api/v1/chat 回答 + 本地历史对话/参考笔记。 */
public class XiaolingActivity extends AppCompatActivity {

    private static final String PREFS = "xiaoling_prefs";
    private static final String LEGACY_PREFS = "xiaozhi_prefs";
    private static final String KEY_SESSIONS = "sessions";
    /** 当前正在看的对话 id：退出页面再进来时恢复上次所在的那条对话。 */
    private static final String KEY_CURRENT_ID = "current_id";
    private static final int MAX_REFERENCE_CHARS = 12000;

    private static final String TYPE_ALL = "all";
    private static final String TYPE_VOICE = "voice";
    private static final String TYPE_IMAGE = "image";
    private static final String TYPE_TEXT = "text";
    private static final String TYPE_DOC = "doc";
    private static final String TYPE_MIXED = "mixed";
    private static final String TYPE_CARD = "card";

    private static class Session {
        String id;
        String title;
        boolean pinned;
        long updatedAt;
        final List<Msg> messages = new ArrayList<>();
        final List<Long> attachedIds = new ArrayList<>();
    }

    private static class Msg {
        String role; // user / ai / loading / error
        String text;
        String think;
        int thinkSeconds;
        final List<Long> refIds = new ArrayList<>();
        final List<String> refTitles = new ArrayList<>();
        final List<String> attachedTitles = new ArrayList<>();
        final List<String> attachedTypes = new ArrayList<>();
        final List<Long> attachedIds = new ArrayList<>();
        boolean thinkExpanded;
    }

    private LectureRepository repository;
    private SharedPreferences prefs;
    private final List<Session> sessions = new ArrayList<>();
    private Session current;
    private final List<Lecture> selectedRefs = new ArrayList<>();

    /** 语音输入（旧版行为）：按住说话 → MediaRecorder 录音 → 上传云端 ASR → 回填输入框。 */
    private static final long MAX_VOICE_DURATION_MS = 60_000L;
    private static final long MIN_VOICE_DURATION_MS = 800L;
    private static final String TAG = "XiaolingChat";
    private MediaRecorder voiceRecorder;
    private File voiceFile;
    private long voiceStartMs;
    private boolean voiceRecording = false;
    private boolean voiceRecognizing = false;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ActivityResultLauncher<String> permissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (!granted) {
                    Toast.makeText(XiaolingActivity.this, R.string.ai_voice_permission_denied,
                            Toast.LENGTH_SHORT).show();
                }
            });
    private final Runnable voiceTimeoutRunnable = () -> {
        if (voiceRecording) {
            Toast.makeText(XiaolingActivity.this, R.string.ai_voice_max_duration,
                    Toast.LENGTH_SHORT).show();
            stopVoiceRecording(true);
        }
    };

    private View rootAi;
    private View viewDrawerDim;
    private View drawerPanel;
    private ScrollView scrollChat;
    private View welcomeBlock;
    private LinearLayout containerChat;
    private View panelAttachments;
    private View scrollAttachments;
    private LinearLayout llAttachments;
    private View btnInputToggle;
    private View cardVoiceMode;
    private TextView btnHoldVoice;
    private View cardInputMode;
    private EditText etChatInput;
    private View btnInputPlus;
    private View btnAiSend;
    private LinearLayout containerPinned;
    private LinearLayout containerHistory;
    private TextView tvPinnedLabel;
    private TextView tvHistoryLabel;
    private EditText etHistorySearch;
    private final Map<Long, String> lectureTitleCache = new HashMap<>();
    private final Map<Long, String> lectureTypeCache = new HashMap<>();
    private View messageMenuOverlay;
    private final List<View> blurredMessageViews = new ArrayList<>();
    /** 打开消息/会话菜单时隐藏了抽屉遮罩，关闭菜单时要恢复。 */
    private boolean restoreDrawerDimOnDismiss;
    private ImageButton btnInputExpand;
    private Dialog fullscreenEditDialog;

    @Override
    public void onBackPressed() {
        if (messageMenuOverlay != null) {
            dismissMessageMenu();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (voiceRecording) {
            stopVoiceRecording(false);
        }
        //步骤1：离开页面时保存会话（含当前会话 id），再回来能恢复到刚才那条
        saveSessions();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopVoiceRecording(false);
        mainHandler.removeCallbacks(voiceTimeoutRunnable);
        dismissMessageMenu();
        if (fullscreenEditDialog != null && fullscreenEditDialog.isShowing()) {
            fullscreenEditDialog.dismiss();
        }
        fullscreenEditDialog = null;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_xiaoling);

        repository = LectureRepository.get(this);
        prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        migrateLegacyPrefs();
        bindViews();
        loadSessions();
        if (sessions.isEmpty()) {
            current = newSession();
            sessions.add(current);
        } else {
            //步骤1：优先恢复上次所在的那条对话（current_id），没有记录时取第一条
            String lastId = prefs.getString(KEY_CURRENT_ID, null);
            Session found = null;
            if (lastId != null) {
                for (Session item : sessions) {
                    if (lastId.equals(item.id)) {
                        found = item;
                        break;
                    }
                }
            }
            current = found != null ? found : sessions.get(0);
        }
        bindListeners();
        updateInputModeViews();
        renderCurrentSession();
        renderHistoryList("");
        restoreAttachmentsForCurrent();
    }

    /** 旧版使用 xiaozhi_prefs 保存历史，首次进入时迁移到新的 xiaoling_prefs。 */
    private void migrateLegacyPrefs() {
        if (!TextUtils.isEmpty(prefs.getString(KEY_SESSIONS, ""))) {
            return;
        }
        SharedPreferences legacy = getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE);
        String raw = legacy.getString(KEY_SESSIONS, "");
        if (!TextUtils.isEmpty(raw)) {
            prefs.edit().putString(KEY_SESSIONS, raw).apply();
        }
    }

    private void bindViews() {
        rootAi = findViewById(R.id.root_ai);
        viewDrawerDim = findViewById(R.id.view_drawer_dim);
        drawerPanel = findViewById(R.id.drawer_panel);
        scrollChat = findViewById(R.id.scroll_chat);
        welcomeBlock = findViewById(R.id.welcome_block);
        containerChat = findViewById(R.id.container_chat);
        panelAttachments = findViewById(R.id.panel_attachments);
        scrollAttachments = findViewById(R.id.scroll_attachments);
        llAttachments = findViewById(R.id.ll_attachments);
        btnInputToggle = findViewById(R.id.btn_input_toggle);
        cardVoiceMode = findViewById(R.id.card_voice_mode);
        btnHoldVoice = findViewById(R.id.btn_hold_voice);
        cardInputMode = findViewById(R.id.card_input_mode);
        etChatInput = findViewById(R.id.et_chat_input);
        btnInputPlus = findViewById(R.id.btn_input_plus);
        btnAiSend = findViewById(R.id.btn_ai_send);
        btnInputExpand = findViewById(R.id.btn_input_expand);
        if (btnInputExpand != null) {
            btnInputExpand.setOnClickListener(v -> openFullscreenEditor());
        }
        containerPinned = findViewById(R.id.container_pinned);
        containerHistory = findViewById(R.id.container_history);
        tvPinnedLabel = findViewById(R.id.tv_pinned_label);
        tvHistoryLabel = findViewById(R.id.tv_history_label);
        etHistorySearch = findViewById(R.id.et_history_search);
        viewDrawerDim.setVisibility(View.GONE);
        drawerPanel.setVisibility(View.GONE);
    }

    private void bindListeners() {
        findViewById(R.id.btn_ai_close).setOnClickListener(v -> finish());
        findViewById(R.id.btn_ai_menu).setOnClickListener(v -> openDrawer());
        viewDrawerDim.setOnClickListener(v -> closeDrawer());
        findViewById(R.id.btn_new_chat).setOnClickListener(v -> startNewChat());
        btnAiSend.setOnClickListener(v -> sendMessage());
        btnInputPlus.setOnClickListener(v -> showPlusMenu());
        btnInputToggle.setOnClickListener(v -> toggleInputMode());
        btnHoldVoice.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    startVoiceRecording();
                    return true;
                case MotionEvent.ACTION_UP:
                    v.performClick();
                    stopVoiceRecording(true);
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    stopVoiceRecording(false);
                    return true;
                default:
                    return false;
            }
        });
        etHistorySearch.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                renderHistoryList(s == null ? "" : s.toString());
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
            }
        });
        etChatInput.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
                updateSendVisibility();
                scrollToBottom();
                etChatInput.post(() -> updateExpandButtonVisibility());
            }
        });
        updateSendVisibility();
    }

    private void updateSendVisibility() {
        boolean voiceMode = cardInputMode.getVisibility() != View.VISIBLE;
        boolean hasText = !TextUtils.isEmpty(etChatInput.getText().toString().trim());
        //步骤1：选了参考笔记（有附件）时，即使没输入文字也把「+」换成发送键
        boolean hasAttachment = !selectedRefs.isEmpty();
        boolean showSend = !voiceMode && (hasText || hasAttachment);
        btnAiSend.setVisibility(showSend ? View.VISIBLE : View.GONE);
        btnInputPlus.setVisibility(showSend ? View.INVISIBLE : View.VISIBLE);
    }

    // ==================== 输入 ====================

    private void toggleInputMode() {
        boolean toVoice = cardInputMode.getVisibility() == View.VISIBLE;
        cardInputMode.setVisibility(toVoice ? View.GONE : View.VISIBLE);
        cardVoiceMode.setVisibility(toVoice ? View.VISIBLE : View.GONE);
        btnInputToggle.setContentDescription(getString(
                toVoice ? R.string.ai_switch_keyboard : R.string.ai_switch_voice));
        if (btnInputToggle instanceof ImageButton) {
            ((ImageButton) btnInputToggle).setImageResource(
                    toVoice ? R.drawable.ic_keyboard : R.drawable.ic_voice_wave);
        }
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (toVoice) {
            etChatInput.clearFocus();
            if (imm != null) {
                imm.hideSoftInputFromWindow(etChatInput.getWindowToken(), 0);
            }
        } else {
            etChatInput.requestFocus();
            if (imm != null) {
                imm.showSoftInput(etChatInput, InputMethodManager.SHOW_IMPLICIT);
            }
        }
        updateSendVisibility();
        updateExpandButtonVisibility();
    }

    private void updateInputModeViews() {
        boolean voiceMode = cardInputMode.getVisibility() != View.VISIBLE;
        btnInputToggle.setContentDescription(getString(
                voiceMode ? R.string.ai_switch_keyboard : R.string.ai_switch_voice));
        if (btnInputToggle instanceof ImageButton) {
            ((ImageButton) btnInputToggle).setImageResource(
                    voiceMode ? R.drawable.ic_keyboard : R.drawable.ic_voice_wave);
        }
        updateSendVisibility();
        updateExpandButtonVisibility();
    }

    //================ 语音输入：按住说话 → 云端 ASR → 填入输入框 ================

    private void startVoiceRecording() {
        if (voiceRecording || voiceRecognizing) {
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO);
            return;
        }
        try {
            File dir = new File(getCacheDir(), "voice");
            if (!dir.exists() && !dir.mkdirs()) {
                throw new IllegalStateException("无法创建语音缓存目录");
            }
            voiceFile = new File(dir, "xiaoling_" + System.currentTimeMillis() + ".m4a");
            //步骤1：MediaRecorder(Context) 构造是 API 31 才有的，低版本用无参构造
            MediaRecorder recorder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    ? new MediaRecorder(this) : new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioSamplingRate(44100);
            recorder.setAudioEncodingBitRate(128000);
            recorder.setAudioChannels(1);
            recorder.setOutputFile(voiceFile.getAbsolutePath());
            recorder.prepare();
            recorder.start();
            voiceRecorder = recorder;
            voiceRecording = true;
            voiceStartMs = System.currentTimeMillis();
            btnHoldVoice.setText(R.string.ai_voice_recording);
            mainHandler.postDelayed(voiceTimeoutRunnable, MAX_VOICE_DURATION_MS);
        } catch (Exception e) {
            releaseRecorder();
            deleteVoiceFile();
            Log.w(TAG, "录音启动失败：" + e.getMessage());
            Toast.makeText(this, R.string.ai_voice_start_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void stopVoiceRecording(boolean recognize) {
        if (!voiceRecording) {
            return;
        }
        mainHandler.removeCallbacks(voiceTimeoutRunnable);
        long duration = System.currentTimeMillis() - voiceStartMs;
        voiceRecording = false;
        releaseRecorder();
        btnHoldVoice.setText(R.string.ai_hold_voice);
        File file = voiceFile;
        if (!recognize || duration < MIN_VOICE_DURATION_MS
                || file == null || !file.isFile() || file.length() <= 0L) {
            deleteVoiceFile();
            if (recognize && duration < MIN_VOICE_DURATION_MS) {
                Toast.makeText(this, R.string.ai_voice_too_short, Toast.LENGTH_SHORT).show();
            }
            return;
        }
        voiceRecognizing = true;
        btnHoldVoice.setText(R.string.ai_voice_recognizing);
        recognizeVoiceViaCloud(file);
    }

    /** 上传短音频到 /api/v1/live/transcribe，主线程回填输入框。 */
    private void recognizeVoiceViaCloud(final File file) {
        ApiClient.getInstance(this).liveTranscribe(file, false,
                new ApiCallback<com.classnote.app.model.LiveTranscriptData>() {
                    @Override
                    public void onSuccess(com.classnote.app.model.LiveTranscriptData data) {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        finishVoiceRecognition();
                        applyRecognizedVoiceText(data == null ? "" : data.getText());
                    }

                    @Override
                    public void onError(ApiException error) {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        finishVoiceRecognition();
                        String reason = error == null || error.getMessage() == null
                                ? "" : error.getMessage();
                        Log.w(TAG, "语音识别失败：" + reason);
                        Toast.makeText(XiaolingActivity.this,
                                getString(R.string.ai_voice_failed) + reason,
                                Toast.LENGTH_LONG).show();
                    }
                });
    }

    /** 把识别出的文字填回键盘输入框，并切到键盘模式展示。 */
    private void applyRecognizedVoiceText(String text) {
        if (text == null || text.trim().isEmpty()) {
            Toast.makeText(this, R.string.ai_voice_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        //步骤1：识别结果要放回键盘输入卡片，先切回键盘模式再填字，否则用户看不到文字
        if (cardInputMode.getVisibility() != View.VISIBLE) {
            toggleInputMode();
        }
        etChatInput.setText(text);
        etChatInput.setSelection(text.length());
        etChatInput.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(etChatInput, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    private void finishVoiceRecognition() {
        voiceRecognizing = false;
        btnHoldVoice.setText(R.string.ai_hold_voice);
        deleteVoiceFile();
    }

    private void releaseRecorder() {
        if (voiceRecorder == null) {
            return;
        }
        try {
            voiceRecorder.stop();
        } catch (Exception ignored) {
        }
        try {
            voiceRecorder.reset();
            voiceRecorder.release();
        } catch (Exception ignored) {
        }
        voiceRecorder = null;
    }

    private void deleteVoiceFile() {
        if (voiceFile != null) {
            voiceFile.delete();
            voiceFile = null;
        }
    }

    private void sendMessage() {
        String question = etChatInput.getText().toString().trim();
        //步骤1：只选了参考笔记没输入文字时，用默认问题发出（否则发送键点了没反应）
        if (question.isEmpty()) {
            if (selectedRefs.isEmpty()) {
                return;
            }
            question = getString(R.string.ai_default_question);
        }
        etChatInput.setText("");
        if (welcomeBlock.getVisibility() == View.VISIBLE) {
            welcomeBlock.setVisibility(View.GONE);
        }
        final List<Lecture> attachedSnapshot = new ArrayList<>(selectedRefs);
        final Msg userMsg = new Msg();
        userMsg.role = "user";
        userMsg.text = question;
        for (Lecture lecture : attachedSnapshot) {
            String type = lecture.getType() == null || lecture.getType().trim().isEmpty()
                    ? TYPE_VOICE : lecture.getType().trim();
            String title = lecture.getTitle() == null ? "" : lecture.getTitle().trim();
            if (title.isEmpty()) {
                title = getString(R.string.note_default_title_by_type, typeLabel(type));
            }
            userMsg.attachedTitles.add(title);
            userMsg.attachedTypes.add(type);
            userMsg.attachedIds.add(lecture.getId());
        }
        current.messages.add(userMsg);
        if (current.title == null || current.title.trim().isEmpty()
                || "新对话".equals(current.title)) {
            current.title = question.length() > 18 ? question.substring(0, 18) + "…" : question;
        }
        current.updatedAt = System.currentTimeMillis();
        // 参考笔记已经随消息发出，清空输入区托盘避免下一条消息重复携带
        selectedRefs.clear();
        current.attachedIds.clear();
        updateAttachmentPanel();
        renderCurrentSession();
        saveSessions();
        requestAiReply(current, userMsg);
    }

    /** 为指定用户消息请求 AI 回答；先把占位气泡加入会话，保证返回后能正常渲染和持久化。 */
    private void requestAiReply(final Session session, final Msg userMsg) {
        String loadingText = getString(R.string.ai_thinking);
        final Msg aiMsg = new Msg();
        aiMsg.role = "loading";
        aiMsg.text = loadingText;
        session.messages.add(aiMsg);
        if (session == current) {
            renderCurrentSession();
            scrollToBottom();
        }

        final String question = userMsg.text;
        final List<String[]> history = buildHistory(session, userMsg);
        final long thinkStartMs = SystemClock.elapsedRealtime();
        AppExecutors.get().io(() -> {
            List<Lecture> attachedNotes = new ArrayList<>();
            Set<Long> seen = new LinkedHashSet<>();
            for (Long id : userMsg.attachedIds) {
                Lecture lecture = repository.getLecture(id);
                if (lecture != null && seen.add(lecture.getId())) {
                    attachedNotes.add(lecture);
                }
            }
            List<Lecture> hits = repository.searchLectures(question);
            List<Lecture> refs = new ArrayList<>(attachedNotes);
            for (Lecture hit : hits) {
                if (seen.add(hit.getId())) {
                    refs.add(hit);
                }
                if (refs.size() >= 16) {
                    break;
                }
            }
            List<Lecture> validRefs = new ArrayList<>();
            List<String[]> refPayload = new ArrayList<>();
            for (Lecture lecture : refs) {
                String content = buildReferenceContent(lecture);
                if (content.trim().isEmpty()) {
                    continue;
                }
                if (content.length() > MAX_REFERENCE_CHARS) {
                    content = content.substring(0, MAX_REFERENCE_CHARS);
                }
                validRefs.add(lecture);
                refPayload.add(new String[]{lecture.getTitle(), content});
            }
            final String think = buildThinkText(validRefs, attachedNotes.size());
            final List<Long> sourceIds = new ArrayList<>();
            final List<String> sourceTitles = new ArrayList<>();
            for (Lecture lecture : validRefs) {
                if (sourceIds.size() >= 5) {
                    break;
                }
                sourceIds.add(lecture.getId());
                String title = lecture.getTitle() == null ? "" : lecture.getTitle().trim();
                sourceTitles.add(title.isEmpty()
                        ? getString(R.string.ai_attach_note_fallback) : title);
            }
            final List<String[]> finalHistory = history;
            AppExecutors.get().main(() -> {
                ApiClient.getInstance(this).chat(question, refPayload, finalHistory,
                        new ApiCallback<ChatResponse>() {
                            @Override
                            public void onSuccess(ChatResponse data) {
                                String answer = data == null || TextUtils.isEmpty(data.getAnswer())
                                        ? getString(R.string.ai_empty_answer) : data.getAnswer();
                                aiMsg.role = "ai";
                                aiMsg.text = answer;
                                aiMsg.think = think;
                                aiMsg.thinkExpanded = false;
                                aiMsg.thinkSeconds = Math.max(1, (int) Math.round(
                                        (SystemClock.elapsedRealtime() - thinkStartMs) / 1000.0));
                                aiMsg.refIds.clear();
                                aiMsg.refIds.addAll(sourceIds);
                                aiMsg.refTitles.clear();
                                aiMsg.refTitles.addAll(sourceTitles);
                                session.updatedAt = System.currentTimeMillis();
                                saveSessions();
                                if (isFinishing() || isDestroyed() || session != current) {
                                    return;
                                }
                                renderCurrentSession();
                                scrollToBottom();
                            }

                            @Override
                            public void onError(ApiException error) {
                                String message = error == null ? "未知错误" : error.getMessage();
                                if (error != null && "AI_NOT_CONFIGURED".equals(error.getCode())) {
                                    aiMsg.text = getString(R.string.ai_not_configured);
                                } else {
                                    aiMsg.text = getString(R.string.ai_request_failed,
                                            message == null ? "" : message);
                                }
                                aiMsg.role = "error";
                                aiMsg.think = think;
                                aiMsg.thinkExpanded = false;
                                aiMsg.thinkSeconds = Math.max(1, (int) Math.round(
                                        (SystemClock.elapsedRealtime() - thinkStartMs) / 1000.0));
                                session.updatedAt = System.currentTimeMillis();
                                saveSessions();
                                if (isFinishing() || isDestroyed() || session != current) {
                                    return;
                                }
                                renderCurrentSession();
                                scrollToBottom();
                            }
                        });
            });
        });
    }

    /** 统一思考内容的层级样式：一级用圆点「•」，命中笔记编号作为子级进一步缩进。 */
    private String formatThinkBody(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        String[] lines = raw.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            String trimmed = line.trim();
            if (trimmed.startsWith("·") || trimmed.startsWith("•")) {
                trimmed = trimmed.substring(1).trim();
                sb.append("• ").append(trimmed);
            } else if (trimmed.matches("^\\d+\\.\\s.*")) {
                sb.append("　　").append(trimmed);
            } else {
                sb.append(line);
            }
            if (i < lines.length - 1) {
                sb.append("\n");
            }
        }
        return sb.toString();
    }

    /** 深度思考摘要：展示本地检索到的线索（哪几篇命中）。 */
    private String buildThinkText(List<Lecture> refs, int attachedCount) {
        StringBuilder sb = new StringBuilder();
        if (attachedCount > 0) {
            sb.append("• 已附加用户指定的参考笔记 ").append(attachedCount).append(" 篇\n");
        }
        if (refs == null || refs.isEmpty()) {
            sb.append("• 在你的笔记库里没有检索到直接相关的片段\n");
            sb.append("• 下面按通用知识回答，并提醒用户补充笔记");
            return sb.toString();
        }
        sb.append("• 全库检索命中 ").append(refs.size()).append(" 篇笔记：\n");
        for (int i = 0; i < refs.size(); i++) {
            Lecture lecture = refs.get(i);
            String title = lecture.getTitle() == null ? "" : lecture.getTitle().trim();
            if (title.isEmpty()) {
                title = getString(R.string.ai_attach_note_fallback);
            }
            sb.append("　　").append(i + 1).append(". 《").append(title).append("》");
            String snippet = noteSnippet(lecture);
            if (!snippet.isEmpty()) {
                sb.append(" — ").append(snippet);
            }
            sb.append("\n");
        }
        sb.append("• 已把命中片段作为依据交给模型，要求引用来源");
        return sb.toString();
    }

    private String noteSnippet(Lecture lecture) {
        String raw = lecture.getSummary();
        if (TextUtils.isEmpty(raw)) {
            raw = lecture.getManualNote();
        }
        if (TextUtils.isEmpty(raw)) {
            raw = lecture.getTranscript();
        }
        String clean = raw == null ? "" : raw.replaceAll("\\s+", " ").trim();
        return clean.length() > 60 ? clean.substring(0, 60) + "…" : clean;
    }

    /** 取当前用户消息之前的历史对话，最多 10 轮，供模型理解上下文。 */
    private List<String[]> buildHistory(Session session, Msg userMsg) {
        List<String[]> history = new ArrayList<>();
        int end = session.messages.indexOf(userMsg);
        if (end < 0) {
            end = session.messages.size();
        }
        for (int i = 0; i < end; i++) {
            Msg msg = session.messages.get(i);
            if (msg == null || TextUtils.isEmpty(msg.text)) {
                continue;
            }
            if ("user".equals(msg.role)) {
                history.add(new String[]{"user", trimToMax(msg.text, 2000)});
            } else if ("ai".equals(msg.role)) {
                history.add(new String[]{"assistant", trimToMax(msg.text, 4000)});
            }
        }
        int maxTurns = 10;
        if (history.size() > maxTurns) {
            history = new ArrayList<>(history.subList(history.size() - maxTurns, history.size()));
        }
        return history;
    }

    private String trimToMax(String value, int maxLength) {
        String text = value == null ? "" : value.trim();
        if (text.length() <= maxLength) {
            return text;
        }
        return text.substring(0, maxLength) + "…";
    }

    private String buildReferenceContent(Lecture lecture) {
        StringBuilder builder = new StringBuilder();
        appendPart(builder, "标题", lecture.getTitle());
        appendPart(builder, "摘要", lecture.getSummary());
        appendPart(builder, "要点", lecture.getKeyPoints());
        appendPart(builder, "待办", lecture.getActionItems());
        appendPart(builder, "关键词", lecture.getKeywords());
        appendPart(builder, "笔记", lecture.getManualNote());
        String body = lecture.getDocumentText();
        if (TextUtils.isEmpty(body)) {
            body = lecture.getTranscript();
        }
        appendPart(builder, "原文", body);
        return builder.toString().trim();
    }

    private void appendPart(StringBuilder builder, String label, String value) {
        if (value == null || value.trim().isEmpty()) {
            return;
        }
        builder.append("【").append(label).append("】\n").append(value.trim()).append("\n\n");
    }

    // ==================== 渲染对话 ====================

    /** 重新渲染整个聊天区：用户气泡、深度思考折叠区、Markdown 回答、参考笔记芯片。 */
    private void renderCurrentSession() {
        dismissMessageMenu();
        containerChat.removeAllViews();
        boolean empty = current == null || current.messages.isEmpty();
        welcomeBlock.setVisibility(empty ? View.VISIBLE : View.GONE);
        if (empty) {
            return;
        }
        for (Msg msg : current.messages) {
            if ("user".equals(msg.role)) {
                addUserBubble(msg);
            } else {
                addAiCard(msg);
            }
        }
        scrollToBottom();
    }

    /** 读取消息里随发的参考笔记快照（标题 / 类型平行数组）。 */
    private void readAttachedSnapshot(Msg msg, JSONObject obj) {
        JSONArray attachTitles = obj.optJSONArray("attachedTitles");
        JSONArray attachTypes = obj.optJSONArray("attachedTypes");
        JSONArray attachIds = obj.optJSONArray("attachedIds");
        if (attachTitles == null) {
            return;
        }
        for (int j = 0; j < attachTitles.length(); j++) {
            msg.attachedTitles.add(attachTitles.optString(j, ""));
            msg.attachedTypes.add(attachTypes != null ? attachTypes.optString(j, "") : "");
            msg.attachedIds.add(attachIds != null ? attachIds.optLong(j, -1L) : -1L);
        }
    }

    /** 豆包样式：参考笔记卡片在用户问题气泡上方，卡片行与气泡同宽并右对齐。 */
    private void addUserBubble(Msg msg) {
        TextView bubble = new TextView(this);
        bubble.setText(msg.text);
        bubble.setTextSize(14f);
        bubble.setLineSpacing(4f, 1f);
        bubble.setPadding(dp(14), dp(10), dp(14), dp(10));
        bubble.setBackgroundResource(R.drawable.bg_ask_bubble_user);
        bubble.setTextColor(getColor(R.color.white));
        int maxWidth = (int) (getResources().getDisplayMetrics().widthPixels * 0.78f);
        bubble.setMaxWidth(maxWidth);
        bubble.measure(View.MeasureSpec.makeMeasureSpec(maxWidth, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int bubbleWidth = bubble.getMeasuredWidth();

        if (!msg.attachedTitles.isEmpty()) {
            HorizontalScrollView row = new HorizontalScrollView(this);
            row.setHorizontalScrollBarEnabled(false);
            row.setOverScrollMode(View.OVER_SCROLL_NEVER);
            LinearLayout cards = new LinearLayout(this);
            cards.setOrientation(LinearLayout.HORIZONTAL);
            row.addView(cards, new HorizontalScrollView.LayoutParams(
                    HorizontalScrollView.LayoutParams.WRAP_CONTENT,
                    HorizontalScrollView.LayoutParams.WRAP_CONTENT));
            for (int i = 0; i < msg.attachedTitles.size(); i++) {
                final String title = msg.attachedTitles.get(i);
                final String type = i < msg.attachedTypes.size() ? msg.attachedTypes.get(i) : "";
                final long lectureId = i < msg.attachedIds.size() ? msg.attachedIds.get(i) : -1L;
                View card = buildAttachmentCard(title, attachmentTypeText(type), false, null);
                card.setBackgroundResource(R.drawable.bg_attach_card_sent);
                if (lectureId > 0) {
                    android.util.TypedValue ripple = new android.util.TypedValue();
                    if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)) {
                        card.setForeground(ContextCompat.getDrawable(this, ripple.resourceId));
                    }
                    card.setClickable(true);
                    card.setFocusable(true);
                    card.setOnClickListener(v -> {
                        Intent intent = new Intent(XiaolingActivity.this, NoteActivity.class);
                        intent.putExtra(NoteActivity.EXTRA_LECTURE_ID, lectureId);
                        startActivity(intent);
                    });
                }
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(132), dp(60));
                lp.setMarginEnd(dp(8));
                cards.addView(card, lp);
            }
            int rowWidth = Math.max(bubbleWidth, dp(140));
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    rowWidth, LinearLayout.LayoutParams.WRAP_CONTENT);
            rowParams.gravity = Gravity.END;
            rowParams.topMargin = dp(10);
            containerChat.addView(row, rowParams);
        }

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.gravity = Gravity.END;
        params.topMargin = msg.attachedTitles.isEmpty() ? dp(10) : dp(8);
        containerChat.addView(bubble, params);
        bubble.setOnLongClickListener(v -> {
            showMessageMenu(bubble, msg);
            return true;
        });
    }

    /** 统一构造浅灰圆角附件卡片：标题 + 类型小字，可移除时右上角带 ×。 */
    private View buildAttachmentCard(final String title, final String typeText,
                                     boolean removable, final Runnable onRemove) {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundResource(R.drawable.bg_attach_card);
        root.setMinimumHeight(dp(60));

        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setGravity(Gravity.CENTER_VERTICAL);
        inner.setPadding(dp(10), dp(6), dp(removable ? 18 : 10), dp(6));

        TextView tvTitle = new TextView(this);
        tvTitle.setText(title);
        tvTitle.setTextColor(getColor(R.color.text_primary));
        tvTitle.setTextSize(12.5f);
        tvTitle.setMaxLines(1);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        inner.addView(tvTitle, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView tvType = new TextView(this);
        tvType.setText(typeText);
        tvType.setTextColor(getColor(R.color.text_secondary));
        tvType.setTextSize(10f);
        LinearLayout.LayoutParams typeParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        typeParams.topMargin = dp(4);
        inner.addView(tvType, typeParams);

        root.addView(inner, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        if (removable) {
            TextView close = new TextView(this);
            close.setText("×");
            close.setTextColor(Color.WHITE);
            close.setTextSize(11f);
            close.setGravity(Gravity.CENTER);
            close.setIncludeFontPadding(false);
            close.setBackgroundResource(R.drawable.bg_attach_close);
            close.setOnClickListener(v -> {
                if (onRemove != null) {
                    onRemove.run();
                }
            });
            FrameLayout.LayoutParams closeParams = new FrameLayout.LayoutParams(dp(18), dp(18),
                    Gravity.TOP | Gravity.END);
            closeParams.topMargin = dp(4);
            closeParams.setMarginEnd(dp(4));
            root.addView(close, closeParams);
        }
        return root;
    }

    private String attachmentTypeText(String type) {
        if (type == null || type.trim().isEmpty()) {
            return getString(R.string.ai_attach_note_fallback);
        }
        return typeLabel(type);
    }

    /** 缓存笔记标题 / 类型，供卡片渲染和发送快照使用。 */
    private void cacheLectureMeta(List<Lecture> lectures) {
        for (Lecture lecture : lectures) {
            String type = lecture.getType() == null || lecture.getType().trim().isEmpty()
                    ? TYPE_VOICE : lecture.getType().trim();
            String title = lecture.getTitle() == null ? "" : lecture.getTitle().trim();
            if (title.isEmpty()) {
                title = getString(R.string.note_default_title_by_type, typeLabel(type));
            }
            lectureTitleCache.put(lecture.getId(), title);
            lectureTypeCache.put(lecture.getId(), type);
        }
    }

    private void addAiCard(final Msg msg) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_ask_bubble_ai);
        card.setPadding(dp(14), dp(12), dp(14), dp(10));
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cardParams.topMargin = dp(8);
        containerChat.addView(card, cardParams);

        // 深度思考折叠区：始终显示「已思考（用时 N 秒） ›」，点击旋转箭头并展开/收起内容
        if (msg.think != null && !msg.think.isEmpty()) {
            LinearLayout thinkHeader = new LinearLayout(this);
            thinkHeader.setOrientation(LinearLayout.HORIZONTAL);
            thinkHeader.setGravity(Gravity.CENTER_VERTICAL);
            thinkHeader.setClickable(true);
            thinkHeader.setFocusable(true);

            final TextView thinkTitle = new TextView(this);
            thinkTitle.setText(getString(R.string.ai_thought_done, Math.max(1, msg.thinkSeconds)));
            thinkTitle.setTextColor(getColor(R.color.text_secondary));
            thinkTitle.setTextSize(13f);
            thinkHeader.addView(thinkTitle, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            final ImageView arrow = new ImageView(this);
            arrow.setImageResource(R.drawable.ic_chevron_right);
            arrow.setColorFilter(getColor(R.color.text_secondary));
            arrow.setRotation(msg.thinkExpanded ? 90f : 0f);
            LinearLayout.LayoutParams arrowParams = new LinearLayout.LayoutParams(dp(16), dp(16));
            arrowParams.leftMargin = dp(4);
            thinkHeader.addView(arrow, arrowParams);

            final TextView thinkBody = new TextView(this);
            thinkBody.setText(formatThinkBody(msg.think));
            thinkBody.setTextColor(getColor(R.color.text_secondary));
            thinkBody.setTextSize(12f);
            thinkBody.setLineSpacing(dp(2), 1f);
            thinkBody.setPadding(dp(10), dp(8), dp(10), dp(8));
            thinkBody.setBackgroundResource(R.drawable.bg_deep_think);
            thinkBody.setVisibility(msg.thinkExpanded ? View.VISIBLE : View.GONE);

            final boolean[] expanded = {msg.thinkExpanded};
            thinkHeader.setOnClickListener(v -> {
                if (!thinkHeader.isEnabled()) {
                    return;
                }
                boolean show = !expanded[0];
                expanded[0] = show;
                msg.thinkExpanded = show;
                arrow.animate().rotation(show ? 90f : 0f).setDuration(200).start();
                animateThinkBody(thinkBody, show, thinkHeader);
            });
            thinkHeader.setOnLongClickListener(v -> {
                showMessageMenu(card, msg);
                return true;
            });

            LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            hp.bottomMargin = dp(6);
            card.addView(thinkHeader, hp);
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            bp.topMargin = dp(4);
            bp.bottomMargin = dp(8);
            card.addView(thinkBody, bp);
        }

        boolean usableAnswer = "ai".equals(msg.role) && msg.text != null && !msg.text.trim().isEmpty()
                && !msg.text.startsWith(getString(R.string.ai_thinking))
                && !msg.text.startsWith(getString(R.string.ai_not_configured))
                && !msg.text.startsWith(getString(R.string.ai_request_failed_prefix));

        String answerBody = stripReferenceTail(msg.text);
        if (usableAnswer && !answerBody.isEmpty()) {
            LinearLayout md = MarkdownRenderer.renderBare(this, answerBody, false);
            md.setOnLongClickListener(v -> {
                showMessageMenu(card, msg);
                return true;
            });
            card.addView(md, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        } else {
            TextView answer = new TextView(this);
            answer.setText(answerBody);
            answer.setTextColor(getColor("error".equals(msg.role)
                    ? R.color.status_failed_text : R.color.text_primary));
            answer.setTextSize(14f);
            answer.setLineSpacing(5f, 1f);
            answer.setTextIsSelectable(false);
            answer.setOnLongClickListener(v -> {
                showMessageMenu(card, msg);
                return true;
            });
            card.addView(answer);
        }

        if (usableAnswer && !msg.refIds.isEmpty()) {
            TextView sourceLabel = new TextView(this);
            sourceLabel.setText(R.string.ai_source_prefix);
            sourceLabel.setTextColor(getColor(R.color.text_secondary));
            sourceLabel.setTextSize(11f);
            sourceLabel.setPadding(0, dp(8), 0, dp(2));
            card.addView(sourceLabel);
            LinearLayout sources = new LinearLayout(this);
            sources.setOrientation(LinearLayout.VERTICAL);
            for (int i = 0; i < msg.refIds.size(); i++) {
                final long lectureId = msg.refIds.get(i);
                final String title = i < msg.refTitles.size() ? msg.refTitles.get(i) : "笔记";
                TextView chip = new TextView(this);
                chip.setText(getString(R.string.ai_source_chip_fmt, i + 1, title));
                chip.setTextColor(getColor(R.color.primary_dark));
                chip.setTextSize(12f);
                chip.setBackgroundResource(R.drawable.bg_source_chip);
                chip.setPadding(dp(10), dp(6), dp(10), dp(6));
                chip.setMaxLines(1);
                chip.setEllipsize(TextUtils.TruncateAt.END);
                chip.setOnClickListener(v -> {
                    Intent intent = new Intent(XiaolingActivity.this, NoteActivity.class);
                    intent.putExtra(NoteActivity.EXTRA_LECTURE_ID, lectureId);
                    startActivity(intent);
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.topMargin = dp(4);
                sources.addView(chip, lp);
            }
            card.addView(sources);
        }

        //步骤3：可用回答底部放「复制 / 分享」两个圆角图标按钮
        if (usableAnswer) {
            final String actionText = stripReferenceTail(msg.text);
            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams actionsParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            actionsParams.topMargin = dp(10);
            card.addView(actions, actionsParams);

            ImageButton copyBtn = buildAnswerActionButton(R.drawable.ic_copy,
                    getString(R.string.ai_copy), () -> copyMessageText(actionText));
            actions.addView(copyBtn);
            ImageButton shareBtn = buildAnswerActionButton(R.drawable.ic_share,
                    getString(R.string.ai_share), () -> shareMessageText(actionText));
            LinearLayout.LayoutParams shareParams = new LinearLayout.LayoutParams(dp(36), dp(36));
            shareParams.leftMargin = dp(10);
            actions.addView(shareBtn, shareParams);
        }

        card.setOnLongClickListener(v -> {
            showMessageMenu(card, msg);
            return true;
        });
    }

    /** 回答底部的操作图标按钮：浅蓝圆角方块底 + 蓝色图标（复制/分享）。 */
    private ImageButton buildAnswerActionButton(int iconRes, String desc, final Runnable onClick) {
        ImageButton button = new ImageButton(this);
        button.setImageResource(iconRes);
        button.setColorFilter(getColor(R.color.primary_dark));
        button.setContentDescription(desc);
        button.setBackgroundResource(R.drawable.bg_answer_action);
        button.setPadding(dp(8), dp(8), dp(8), dp(8));
        button.setLayoutParams(new LinearLayout.LayoutParams(dp(36), dp(36)));
        button.setOnClickListener(v -> {
            if (onClick != null) {
                onClick.run();
            }
        });
        return button;
    }

    /** 长按消息：背景（其他消息、顶栏、输入区）模糊，仅保留当前消息清晰并弹出操作菜单。 */
    private void showMessageMenu(final View target, final Msg msg) {
        dismissMessageMenu();
        final FrameLayout root = findViewById(R.id.root_ai);
        if (root == null) {
            return;
        }
        if (root.getChildCount() > 0 && root.getChildAt(0) instanceof LinearLayout) {
            LinearLayout main = (LinearLayout) root.getChildAt(0);
            for (int i = 0; i < main.getChildCount(); i++) {
                View child = main.getChildAt(i);
                if (child == scrollChat) {
                    for (int j = 0; j < containerChat.getChildCount(); j++) {
                        View messageView = containerChat.getChildAt(j);
                        if (messageView != target) {
                            applyMenuBlur(messageView);
                        }
                    }
                } else {
                    applyMenuBlur(child);
                }
            }
        }

        FrameLayout overlay = new FrameLayout(this);
        overlay.setClickable(true);
        overlay.setOnClickListener(v -> dismissMessageMenu());
        root.addView(overlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        messageMenuOverlay = overlay;

        final LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        menu.setBackgroundResource(R.drawable.bg_msg_menu);
        menu.setElevation(dp(10));
        menu.setPadding(0, dp(6), 0, dp(6));
        menu.setOnClickListener(v -> {
        });

        String copyText = "user".equals(msg.role) ? msg.text : stripReferenceTail(msg.text);
        menu.addView(buildMessageMenuItem(R.drawable.ic_copy,
                getString(R.string.ai_copy), getColor(R.color.text_primary), false,
                () -> copyMessageText(copyText)));
        menu.addView(buildMessageMenuItem(R.drawable.ic_share,
                getString(R.string.ai_share), getColor(R.color.text_primary), false,
                () -> shareMessageText(copyText)));
        View divider = new View(this);
        divider.setBackgroundColor(getColor(R.color.divider));
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        dividerParams.leftMargin = dp(16);
        dividerParams.rightMargin = dp(16);
        dividerParams.topMargin = dp(4);
        dividerParams.bottomMargin = dp(4);
        menu.addView(divider, dividerParams);
        int danger = Color.parseColor("#E05B5B");
        menu.addView(buildMessageMenuItem(R.drawable.ic_delete,
                getString(R.string.action_delete), danger, true, () -> {
                    current.messages.remove(msg);
                    saveSessions();
                    renderCurrentSession();
                }));

        int rootWidth = root.getWidth() > 0 ? root.getWidth()
                : getResources().getDisplayMetrics().widthPixels;
        int rootHeight = root.getHeight() > 0 ? root.getHeight()
                : getResources().getDisplayMetrics().heightPixels;
        int menuWidth = Math.max(dp(200), rootWidth - dp(72));
        menu.measure(View.MeasureSpec.makeMeasureSpec(menuWidth, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int menuHeight = menu.getMeasuredHeight();

        int[] targetLoc = new int[2];
        int[] rootLoc = new int[2];
        target.getLocationInWindow(targetLoc);
        root.getLocationInWindow(rootLoc);
        int targetLeft = targetLoc[0] - rootLoc[0];
        int targetTop = targetLoc[1] - rootLoc[1];

        //步骤1：菜单固定在该对话气泡的左下角（横向与气泡左缘对齐，纵向贴着气泡底部）
        int left = targetLeft + dp(4);
        int top = targetTop + target.getHeight() - dp(6);
        //步骤2：气泡下方空间不足时向上翻（贴气泡底部往上弹），不让菜单跑出屏幕
        if (top + menuHeight > rootHeight - dp(24)) {
            top = targetTop + target.getHeight() - menuHeight + dp(6);
        }
        if (top < dp(24)) {
            top = dp(24);
        }
        if (left + menuWidth > rootWidth - dp(16)) {
            left = Math.max(dp(16), rootWidth - menuWidth - dp(16));
        }
        FrameLayout.LayoutParams menuParams = new FrameLayout.LayoutParams(
                menuWidth, FrameLayout.LayoutParams.WRAP_CONTENT);
        menuParams.leftMargin = left;
        menuParams.topMargin = top;
        overlay.addView(menu, menuParams);

        overlay.setAlpha(0f);
        menu.setAlpha(0f);
        menu.setScaleX(0.94f);
        menu.setScaleY(0.94f);
        overlay.animate().alpha(1f).setDuration(160).start();
        menu.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).start();
    }

    private void applyMenuBlur(View view) {
        if (view == null) {
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            view.setRenderEffect(RenderEffect.createBlurEffect(18f, 18f, Shader.TileMode.CLAMP));
        }
        blurredMessageViews.add(view);
    }

    private void dismissMessageMenu() {
        if (messageMenuOverlay != null) {
            View overlay = messageMenuOverlay;
            messageMenuOverlay = null;
            overlay.animate().alpha(0f).setDuration(120)
                    .withEndAction(() -> {
                        if (overlay.getParent() instanceof ViewGroup) {
                            ((ViewGroup) overlay.getParent()).removeView(overlay);
                        }
                    }).start();
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            for (View v : blurredMessageViews) {
                v.setRenderEffect(null);
            }
        }
        blurredMessageViews.clear();
        if (restoreDrawerDimOnDismiss) {
            restoreDrawerDimOnDismiss = false;
            if (viewDrawerDim != null && drawerPanel != null
                    && drawerPanel.getVisibility() == View.VISIBLE) {
                viewDrawerDim.setVisibility(View.VISIBLE);
            }
        }
    }

    private View buildMessageMenuItem(int iconRes, String label, int color,
                                      boolean tintIcon, final Runnable onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClickable(true);
        row.setBackgroundResource(android.R.drawable.list_selector_background);
        row.setPadding(dp(18), 0, dp(18), 0);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52)));

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        if (tintIcon) {
            icon.setColorFilter(color);
        }
        TextView text = new TextView(this);
        text.setText(label);
        text.setTextColor(color);
        text.setTextSize(15f);
        row.addView(icon, new LinearLayout.LayoutParams(dp(20), dp(20)));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tp.leftMargin = dp(14);
        row.addView(text, tp);

        row.setOnClickListener(v -> {
            dismissMessageMenu();
            if (onClick != null) {
                onClick.run();
            }
        });
        return row;
    }

    private void copyMessageText(String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("xiaoling_message", text == null ? "" : text));
            Toast.makeText(this, R.string.ai_copy_ok, Toast.LENGTH_SHORT).show();
        }
    }

    private void shareMessageText(String text) {
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("text/plain");
        share.putExtra(Intent.EXTRA_TEXT, text == null ? "" : text);
        startActivity(Intent.createChooser(share, getString(R.string.ai_share)));
    }

    /** 展开/收起深度思考内容：高度与透明度渐变，箭头由行内单独旋转。 */
    private void animateThinkBody(final TextView body, final boolean expand, final View toggle) {
        toggle.setEnabled(false);
        final View parent = (View) body.getParent();
        int parentWidth = parent.getWidth() - parent.getPaddingLeft() - parent.getPaddingRight();
        if (parentWidth <= 0) {
            parentWidth = getResources().getDisplayMetrics().widthPixels - dp(56);
        }
        final LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) body.getLayoutParams();
        if (expand) {
            body.setVisibility(View.VISIBLE);
            body.measure(View.MeasureSpec.makeMeasureSpec(Math.max(0, parentWidth), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            final int targetHeight = body.getMeasuredHeight();
            lp.height = 0;
            body.setLayoutParams(lp);
            body.setAlpha(0f);
            ValueAnimator animator = ValueAnimator.ofInt(0, targetHeight);
            animator.setDuration(220);
            animator.addUpdateListener(a -> {
                lp.height = (int) a.getAnimatedValue();
                body.setLayoutParams(lp);
                body.setAlpha(a.getAnimatedFraction());
            });
            animator.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(android.animation.Animator animation) {
                    lp.height = LinearLayout.LayoutParams.WRAP_CONTENT;
                    body.setLayoutParams(lp);
                    body.setAlpha(1f);
                    toggle.setEnabled(true);
                }
            });
            animator.start();
        } else {
            final int startHeight = body.getHeight();
            lp.height = startHeight;
            body.setLayoutParams(lp);
            ValueAnimator animator = ValueAnimator.ofInt(startHeight, 0);
            animator.setDuration(200);
            animator.addUpdateListener(a -> {
                lp.height = (int) a.getAnimatedValue();
                body.setLayoutParams(lp);
                body.setAlpha(1f - a.getAnimatedFraction());
            });
            animator.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(android.animation.Animator animation) {
                    body.setVisibility(View.GONE);
                    lp.height = LinearLayout.LayoutParams.WRAP_CONTENT;
                    body.setLayoutParams(lp);
                    body.setAlpha(1f);
                    toggle.setEnabled(true);
                }
            });
            animator.start();
        }
    }

    /** 历史回答可能带有「参考笔记：…」来源行，界面不再展示，展示正文前去掉。 */
    private String stripReferenceTail(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (String line : text.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("参考笔记") || trimmed.startsWith("参考来源")) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append("\n");
            }
            sb.append(line);
        }
        return sb.toString().trim();
    }

    private void scrollToBottom() {
        scrollChat.post(() -> scrollChat.fullScroll(ScrollView.FOCUS_DOWN));
    }

    /** 输入内容达到 3 行时，在输入框左上角显示「展开编辑」按钮，避免与左下角语音图标重叠。 */
    private void updateExpandButtonVisibility() {
        if (btnInputExpand == null || etChatInput == null) {
            return;
        }
        boolean voiceMode = cardInputMode.getVisibility() != View.VISIBLE;
        boolean show = !voiceMode && etChatInput.getLineCount() >= 3;
        btnInputExpand.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    /** 打开全屏编辑页：查看并修改全部内容，收起后回填到输入框。 */
    private void openFullscreenEditor() {
        if (fullscreenEditDialog != null && fullscreenEditDialog.isShowing()) {
            return;
        }
        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_fullscreen_edit);
        dialog.setCanceledOnTouchOutside(false);

        final EditText fsEdit = dialog.findViewById(R.id.et_fullscreen_edit);
        ImageButton collapse = dialog.findViewById(R.id.btn_fullscreen_collapse);
        fsEdit.setText(etChatInput.getText());
        fsEdit.setSelection(fsEdit.getText().length());
        collapse.setOnClickListener(v -> dialog.dismiss());

        Window window = dialog.getWindow();
        if (window != null) {
            int cardColor = getColor(R.color.card);
            window.setBackgroundDrawable(new ColorDrawable(cardColor));
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT);
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
            window.setStatusBarColor(cardColor);
            boolean night = (getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            window.getDecorView().setSystemUiVisibility(
                    night ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }

        dialog.setOnDismissListener(d -> {
            fullscreenEditDialog = null;
            String edited = fsEdit.getText().toString();
            if (!edited.equals(etChatInput.getText().toString())) {
                etChatInput.setText(edited);
                etChatInput.setSelection(edited.length());
            }
            updateSendVisibility();
            etChatInput.post(() -> updateExpandButtonVisibility());
        });
        fullscreenEditDialog = dialog;
        dialog.show();
        fsEdit.requestFocus();
        fsEdit.postDelayed(() -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(fsEdit, InputMethodManager.SHOW_IMPLICIT);
            }
            fsEdit.setSelection(fsEdit.getText().length());
        }, 120);
    }

    // ==================== 参考笔记 ====================

    /** 渲染输入区上方的已选参考笔记托盘（旧项目豆包样式卡片 + 末尾添加瓷砖），点击 × 可移除。 */
    private void updateAttachmentPanel() {
        if (scrollAttachments == null || llAttachments == null) {
            return;
        }
        if (selectedRefs.isEmpty()) {
            llAttachments.removeAllViews();
            if (panelAttachments != null) {
                panelAttachments.setVisibility(View.GONE);
            }
            scrollAttachments.setVisibility(View.GONE);
            updateSendVisibility();
            return;
        }
        if (panelAttachments != null) {
            panelAttachments.setVisibility(View.VISIBLE);
        }
        scrollAttachments.setVisibility(View.VISIBLE);
        llAttachments.removeAllViews();
        for (Lecture lecture : selectedRefs) {
            String title = lecture.getTitle() == null ? "" : lecture.getTitle().trim();
            String type = lecture.getType() == null || lecture.getType().trim().isEmpty()
                    ? TYPE_VOICE : lecture.getType().trim();
            if (title.isEmpty()) {
                title = getString(R.string.note_default_title_by_type, typeLabel(type));
            }
            lectureTitleCache.put(lecture.getId(), title);
            lectureTypeCache.put(lecture.getId(), type);
            final Lecture target = lecture;
            View card = buildAttachmentCard(title, attachmentTypeText(type), true,
                    () -> removeAttachment(target));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(132), dp(60));
            lp.setMarginEnd(dp(8));
            llAttachments.addView(card, lp);
        }
        TextView addTile = new TextView(this);
        addTile.setText("+");
        addTile.setTextColor(getColor(R.color.text_secondary));
        addTile.setTextSize(28f);
        addTile.setGravity(Gravity.CENTER);
        addTile.setIncludeFontPadding(false);
        addTile.setBackgroundResource(R.drawable.bg_attach_card);
        addTile.setOnClickListener(v -> showPlusMenu());
        llAttachments.addView(addTile, new LinearLayout.LayoutParams(dp(60), dp(60)));
        updateSendVisibility();
    }

    private void removeAttachment(Lecture lecture) {
        selectedRefs.remove(lecture);
        if (current != null) {
            current.attachedIds.remove(Long.valueOf(lecture.getId()));
            saveSessions();
        }
        updateAttachmentPanel();
    }

    private void restoreAttachmentsForCurrent() {
        selectedRefs.clear();
        if (current == null || current.attachedIds.isEmpty()) {
            updateAttachmentPanel();
            return;
        }
        final String sessionId = current.id;
        final List<Long> ids = new ArrayList<>(current.attachedIds);
        AppExecutors.get().io(() -> {
            List<Lecture> refs = new ArrayList<>();
            for (Long id : ids) {
                Lecture lecture = repository.getLecture(id);
                if (lecture != null) {
                    refs.add(lecture);
                }
            }
            AppExecutors.get().main(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (current == null || !sessionId.equals(current.id)) {
                    return;
                }
                selectedRefs.clear();
                selectedRefs.addAll(refs);
                updateAttachmentPanel();
            });
        });
    }

    private String typeLabel(String type) {
        if (TYPE_IMAGE.equals(type)) {
            return "图片";
        }
        if (TYPE_TEXT.equals(type)) {
            return "文字";
        }
        if (TYPE_DOC.equals(type)) {
            return "文档";
        }
        if (TYPE_MIXED.equals(type)) {
            return getString(R.string.home_type_analysis);
        }
        if (TYPE_CARD.equals(type)) {
            return getString(R.string.home_type_card);
        }
        return "语音";
    }

    private String typeBadge(String type) {
        if (TYPE_IMAGE.equals(type)) {
            return "图";
        }
        if (TYPE_TEXT.equals(type)) {
            return "文";
        }
        if (TYPE_DOC.equals(type)) {
            return "档";
        }
        if (TYPE_MIXED.equals(type)) {
            return "析";
        }
        if (TYPE_CARD.equals(type)) {
            return "卡";
        }
        return "音";
    }

    private void showPlusMenu() {
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_ai_plus_menu, null);
        dialog.setContentView(view);
        view.findViewById(R.id.row_add_note).setOnClickListener(v -> {
            dialog.dismiss();
            openPicker(true);
        });
        view.findViewById(R.id.row_add_course).setOnClickListener(v -> {
            dialog.dismiss();
            openPicker(false);
        });
        dialog.show();
    }

    private interface OnCoursePickListener {
        void onOpen(Collection course);
    }

    /** 选择页界面状态：笔记选择 / 已选文件 / 笔记集列表共用同一个 Dialog 与视图。 */
    private final class PickerState {
        final Dialog dialog;
        final View sheetView;
        final Set<Long> picked;
        final Map<Long, Lecture> lectureById = new HashMap<>();
        final TextView tvTitle;
        final TextView tvAction;
        final TextView tvSelectedCount;
        final TextView tvConfirm;
        final TextView tvEmpty;
        final ImageButton btnClose;
        final EditText etSearch;
        final View searchBox;
        final View typeScroll;
        final LinearLayout typeContainer;
        final View bottomBar;
        final ScrollView listScroll;
        final LinearLayout listContainer;
        final Runnable[] rebuild = new Runnable[1];
        List<Lecture> scope = new ArrayList<>();
        List<Collection> courses = new ArrayList<>();
        Map<Long, Integer> courseCounts = new HashMap<>();
        Map<Long, Long> courseUpdates = new HashMap<>();
        String pageTitle = "";
        String typeFilter = TYPE_ALL;
        boolean inCourse = false;
        boolean showingSelected = false;

        PickerState(Dialog dialog, View sheetView, Set<Long> picked) {
            this.dialog = dialog;
            this.sheetView = sheetView;
            this.picked = picked;
            tvTitle = sheetView.findViewById(R.id.tv_pick_title);
            tvAction = sheetView.findViewById(R.id.tv_pick_action);
            tvSelectedCount = sheetView.findViewById(R.id.tv_pick_selected_count);
            tvConfirm = sheetView.findViewById(R.id.tv_pick_confirm);
            tvEmpty = sheetView.findViewById(R.id.tv_pick_empty);
            btnClose = sheetView.findViewById(R.id.btn_pick_close);
            etSearch = sheetView.findViewById(R.id.et_pick_search);
            searchBox = sheetView.findViewById(R.id.search_pick_box);
            typeScroll = sheetView.findViewById(R.id.scroll_pick_types);
            typeContainer = sheetView.findViewById(R.id.ll_pick_types);
            bottomBar = sheetView.findViewById(R.id.bottom_pick_bar);
            listScroll = sheetView.findViewById(R.id.scroll_pick_list);
            listContainer = sheetView.findViewById(R.id.ll_pick_list);
        }
    }

    /**
     * 参考内容选择页（豆包样式）：
     * noteMode=true 直接列出全部笔记；false 先选笔记集，点进某个笔记集后列出其中的笔记。
     * 底部左侧显示已选数量并可进入「已选文件」页，右侧确认。
     */
    @SuppressLint("InflateParams")
    private void openPicker(final boolean noteMode) {
        final View sheetView = LayoutInflater.from(this).inflate(R.layout.dialog_ai_picker, null);
        final Dialog dialog = new Dialog(this, android.R.style.Theme_Translucent_NoTitleBar);
        dialog.setContentView(sheetView);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setGravity(Gravity.BOTTOM);
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.dimAmount = 0.35f;
            window.setAttributes(lp);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        dialog.setCanceledOnTouchOutside(false);

        final Set<Long> picked = new LinkedHashSet<>(current.attachedIds);
        final PickerState st = new PickerState(dialog, sheetView, picked);

        st.btnClose.setOnClickListener(v -> dialog.dismiss());
        st.tvConfirm.setOnClickListener(v -> {
            List<Lecture> refs = new ArrayList<>();
            List<Long> ids = new ArrayList<>();
            for (Long id : picked) {
                Lecture lecture = st.lectureById.get(id);
                if (lecture != null) {
                    refs.add(lecture);
                    ids.add(id);
                }
            }
            cacheLectureMeta(refs);
            selectedRefs.clear();
            selectedRefs.addAll(refs);
            if (current != null) {
                current.attachedIds.clear();
                current.attachedIds.addAll(ids);
                saveSessions();
            }
            updateAttachmentPanel();
            dialog.dismiss();
        });
        sheetView.findViewById(R.id.btn_pick_selected).setOnClickListener(v -> {
            if (!picked.isEmpty()) {
                showSelectedFilesPage(st);
            }
        });
        st.etSearch.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (st.rebuild[0] != null) {
                    st.rebuild[0].run();
                }
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
            }
        });
        updatePickConfirm(st.tvConfirm, picked.size());
        updatePickSelectedCount(st.tvSelectedCount, picked.size());

        dialog.show();

        AppExecutors.get().io(() -> {
            final List<Lecture> allLectures = repository.listLectures(false);
            allLectures.sort((a, b) -> Long.compare(noteSortTime(b), noteSortTime(a)));
            if (noteMode) {
                AppExecutors.get().main(() -> {
                    if (isFinishing() || isDestroyed() || !dialog.isShowing()) {
                        return;
                    }
                    st.lectureById.clear();
                    for (Lecture lecture : allLectures) {
                        st.lectureById.put(lecture.getId(), lecture);
                    }
                    showNotePage(st, allLectures, getString(R.string.ai_pick_notes_title), false);
                });
            } else {
                final List<Collection> courses = repository.listCollections();
                final Map<Long, Integer> counts = new HashMap<>();
                final Map<Long, Long> updates = new HashMap<>();
                for (Lecture lecture : allLectures) {
                    long cid = lecture.getCollectionId();
                    Integer count = counts.get(cid);
                    counts.put(cid, count == null ? 1 : count + 1);
                    long time = noteSortTime(lecture);
                    Long prev = updates.get(cid);
                    if (prev == null || time > prev) {
                        updates.put(cid, time);
                    }
                }
                AppExecutors.get().main(() -> {
                    if (isFinishing() || isDestroyed() || !dialog.isShowing()) {
                        return;
                    }
                    st.lectureById.clear();
                    for (Lecture lecture : allLectures) {
                        st.lectureById.put(lecture.getId(), lecture);
                    }
                    st.courses = courses;
                    st.courseCounts = counts;
                    st.courseUpdates = updates;
                    showCourseListPage(st);
                });
            }
        });
    }

    private void resetPickerSearch(PickerState st) {
        st.rebuild[0] = null;
        if (st.etSearch.getText().length() > 0) {
            st.etSearch.setText("");
        }
    }

    /** 进入笔记选择页：清空搜索、记录范围与标题。 */
    private void showNotePage(PickerState st, List<Lecture> scope, String title, boolean inCourse) {
        resetPickerSearch(st);
        st.scope = new ArrayList<>(scope);
        st.pageTitle = title;
        st.inCourse = inCourse;
        enterNotePage(st);
    }

    /** 渲染当前笔记选择页（不重置搜索/筛选，从已选文件页返回时复用）。 */
    private void enterNotePage(final PickerState st) {
        st.showingSelected = false;
        st.tvTitle.setText(st.pageTitle);
        st.btnClose.setImageResource(st.inCourse ? R.drawable.ic_back : R.drawable.ic_close);
        st.btnClose.setContentDescription(st.inCourse ? "返回" : getString(R.string.ai_close));
        st.btnClose.setOnClickListener(v -> {
            if (st.inCourse) {
                showCourseListPage(st);
            } else {
                st.dialog.dismiss();
            }
        });
        st.searchBox.setVisibility(View.VISIBLE);
        st.typeScroll.setVisibility(st.inCourse ? View.GONE : View.VISIBLE);
        st.bottomBar.setVisibility(View.VISIBLE);
        st.tvAction.setVisibility(View.VISIBLE);
        st.tvAction.setOnClickListener(v -> toggleSelectAll(st));
        if (!st.inCourse && st.typeContainer.getChildCount() == 0) {
            buildTypeChips(st);
        }
        st.rebuild[0] = () -> renderNoteList(st);
        renderNoteList(st);
    }

    private void buildTypeChips(final PickerState st) {
        final String[] types = {TYPE_ALL, TYPE_VOICE, TYPE_IMAGE, TYPE_TEXT,
                TYPE_DOC, TYPE_MIXED, TYPE_CARD};
        final int[] typeLabels = {R.string.home_type_all, R.string.home_type_voice,
                R.string.home_type_image, R.string.home_type_text, R.string.home_type_doc,
                R.string.home_type_analysis, R.string.home_type_card};
        st.typeFilter = TYPE_ALL;
        st.typeContainer.removeAllViews();
        for (int i = 0; i < types.length; i++) {
            final int index = i;
            final TextView chip = new TextView(this);
            chip.setText(typeLabels[i]);
            chip.setTextSize(12f);
            chip.setBackgroundResource(R.drawable.bg_chip_filter);
            chip.setPadding(dp(14), dp(7), dp(14), dp(7));
            chip.setSelected(i == 0);
            chip.setTextColor(getColor(i == 0 ? R.color.primary_dark : R.color.text_secondary));
            chip.setOnClickListener(v -> {
                st.typeFilter = types[index];
                for (int j = 0; j < st.typeContainer.getChildCount(); j++) {
                    View child = st.typeContainer.getChildAt(j);
                    boolean active = child == chip;
                    child.setSelected(active);
                    if (child instanceof TextView) {
                        ((TextView) child).setTextColor(getColor(active
                                ? R.color.primary_dark : R.color.text_secondary));
                    }
                }
                if (st.rebuild[0] != null) {
                    st.rebuild[0].run();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(dp(8));
            st.typeContainer.addView(chip, lp);
        }
    }

    private List<Lecture> filterNotes(PickerState st, String rawKeyword, boolean skipTypeFilter) {
        String q = rawKeyword == null ? "" : rawKeyword.trim().toLowerCase(Locale.ROOT);
        List<Lecture> filtered = new ArrayList<>();
        for (Lecture lecture : st.scope) {
            String type = lecture.getType();
            if (!skipTypeFilter && !TYPE_ALL.equals(st.typeFilter)
                    && !st.typeFilter.equals(type)) {
                continue;
            }
            if (!q.isEmpty() && !matchesKeyword(lecture, q)) {
                continue;
            }
            filtered.add(lecture);
        }
        return filtered;
    }

    private void renderNoteList(final PickerState st) {
        List<Lecture> filtered = filterNotes(st, st.etSearch.getText().toString(), st.inCourse);
        refreshSelectAllAction(st);
        st.listContainer.removeAllViews();
        if (filtered.isEmpty()) {
            st.tvEmpty.setText(st.scope.isEmpty()
                    ? R.string.ai_pick_notes_empty : R.string.ai_pick_no_result);
            st.tvEmpty.setVisibility(View.VISIBLE);
        } else {
            st.tvEmpty.setVisibility(View.GONE);
            for (final Lecture lecture : filtered) {
                View item = LayoutInflater.from(this).inflate(
                        R.layout.item_ai_pick_note, st.listContainer, false);
                bindNotePickItem(item, lecture, st);
                st.listContainer.addView(item);
            }
        }
        st.listScroll.scrollTo(0, 0);
    }

    private void refreshSelectAllAction(PickerState st) {
        if (st.showingSelected) {
            return;
        }
        List<Lecture> filtered = filterNotes(st, st.etSearch.getText().toString(), st.inCourse);
        boolean allSelected = !filtered.isEmpty();
        for (Lecture lecture : filtered) {
            if (!st.picked.contains(lecture.getId())) {
                allSelected = false;
                break;
            }
        }
        st.tvAction.setText(allSelected
                ? R.string.ai_pick_select_none : R.string.ai_pick_select_all);
    }

    private void toggleSelectAll(PickerState st) {
        List<Lecture> filtered = filterNotes(st, st.etSearch.getText().toString(), st.inCourse);
        boolean allSelected = !filtered.isEmpty();
        for (Lecture lecture : filtered) {
            if (!st.picked.contains(lecture.getId())) {
                allSelected = false;
                break;
            }
        }
        for (Lecture lecture : filtered) {
            if (allSelected) {
                st.picked.remove(lecture.getId());
            } else {
                st.picked.add(lecture.getId());
            }
        }
        updatePickConfirm(st.tvConfirm, st.picked.size());
        updatePickSelectedCount(st.tvSelectedCount, st.picked.size());
        if (st.rebuild[0] != null) {
            st.rebuild[0].run();
        }
    }

    /** 已选文件页：列出当前全部已选笔记，可再次点击取消选择，左上角返回选择页。 */
    private void showSelectedFilesPage(final PickerState st) {
        st.showingSelected = true;
        st.tvTitle.setText(R.string.ai_pick_selected_title);
        st.btnClose.setImageResource(R.drawable.ic_back);
        st.btnClose.setContentDescription("返回");
        st.btnClose.setOnClickListener(v -> enterNotePage(st));
        st.tvAction.setVisibility(View.GONE);
        st.searchBox.setVisibility(View.GONE);
        st.typeScroll.setVisibility(View.GONE);
        st.bottomBar.setVisibility(View.GONE);
        st.rebuild[0] = () -> {
            List<Lecture> selected = new ArrayList<>();
            for (Long id : st.picked) {
                Lecture lecture = st.lectureById.get(id);
                if (lecture != null) {
                    selected.add(lecture);
                }
            }
            st.listContainer.removeAllViews();
            if (selected.isEmpty()) {
                st.tvEmpty.setText(R.string.ai_pick_selected_empty);
                st.tvEmpty.setVisibility(View.VISIBLE);
            } else {
                st.tvEmpty.setVisibility(View.GONE);
                for (final Lecture lecture : selected) {
                    View item = LayoutInflater.from(this).inflate(
                            R.layout.item_ai_pick_note, st.listContainer, false);
                    bindNotePickItem(item, lecture, st);
                    st.listContainer.addView(item);
                }
            }
            st.listScroll.scrollTo(0, 0);
        };
        st.rebuild[0].run();
    }

    /** 笔记集列表页：点击笔记集打开并列出其中的全部笔记。 */
    private void showCourseListPage(final PickerState st) {
        resetPickerSearch(st);
        st.showingSelected = false;
        st.inCourse = false;
        st.tvTitle.setText(R.string.ai_pick_courses_title);
        st.btnClose.setImageResource(R.drawable.ic_close);
        st.btnClose.setContentDescription(getString(R.string.ai_close));
        st.btnClose.setOnClickListener(v -> st.dialog.dismiss());
        st.tvAction.setVisibility(View.GONE);
        st.searchBox.setVisibility(View.VISIBLE);
        st.typeScroll.setVisibility(View.GONE);
        st.bottomBar.setVisibility(View.GONE);
        st.rebuild[0] = () -> {
            String keyword = st.etSearch.getText().toString().trim().toLowerCase(Locale.ROOT);
            List<Collection> filtered = new ArrayList<>();
            for (Collection course : st.courses) {
                if (keyword.isEmpty() || containsText(course.getName(), keyword)) {
                    filtered.add(course);
                }
            }
            st.listContainer.removeAllViews();
            if (filtered.isEmpty()) {
                st.tvEmpty.setText(st.courses.isEmpty()
                        ? R.string.ai_pick_courses_empty : R.string.ai_pick_no_result);
                st.tvEmpty.setVisibility(View.VISIBLE);
            } else {
                st.tvEmpty.setVisibility(View.GONE);
                for (final Collection course : filtered) {
                    View item = LayoutInflater.from(this).inflate(
                            R.layout.item_ai_pick_course, st.listContainer, false);
                    Integer countObj = st.courseCounts.get(course.getId());
                    int count = countObj != null ? countObj : course.getNoteCount();
                    Long latestObj = st.courseUpdates.get(course.getId());
                    long latest = latestObj != null ? latestObj : 0L;
                    bindCoursePickItem(item, course, count, latest, courseItem -> {
                        List<Lecture> notes = new ArrayList<>();
                        for (Lecture lecture : st.lectureById.values()) {
                            if (lecture.getCollectionId() == courseItem.getId()) {
                                notes.add(lecture);
                            }
                        }
                        notes.sort((a, b) -> Long.compare(noteSortTime(b), noteSortTime(a)));
                        String name = courseItem.getName() == null
                                ? "" : courseItem.getName().trim();
                        showNotePage(st, notes,
                                name.isEmpty()
                                        ? getString(R.string.ai_pick_notes_title) : name, true);
                    });
                    st.listContainer.addView(item);
                }
            }
            st.listScroll.scrollTo(0, 0);
        };
        st.rebuild[0].run();
    }

    private boolean matchesKeyword(Lecture lecture, String keyword) {
        return containsText(lecture.getTitle(), keyword)
                || containsText(lecture.getSummary(), keyword)
                || containsText(lecture.getManualNote(), keyword)
                || containsText(lecture.getKeywords(), keyword);
    }

    private static boolean containsText(String value, String keyword) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(keyword);
    }

    /** 绑定豆包样式笔记行：左侧勾选圆圈 + 类型图标 + 标题与「类型 · 更新时间」。 */
    private void bindNotePickItem(final View item, final Lecture lecture, final PickerState st) {
        final TextView tvCheck = item.findViewById(R.id.tv_check);
        TextView tvBadge = item.findViewById(R.id.tv_badge);
        TextView tvTitle = item.findViewById(R.id.tv_title);
        TextView tvSummary = item.findViewById(R.id.tv_summary);

        String type = lecture.getType();
        tvBadge.setText(typeBadge(type));
        String title = lecture.getTitle() == null ? "" : lecture.getTitle().trim();
        if (title.isEmpty()) {
            title = getString(R.string.note_default_title_by_type, typeLabel(type));
        }
        tvTitle.setText(title);
        long time = noteSortTime(lecture);
        String meta = typeLabel(type);
        if (time > 0) {
            meta = meta + " · " + getString(R.string.collection_update_format,
                    formatUpdatedTime(time));
        }
        tvSummary.setText(meta);

        tvCheck.setSelected(st.picked.contains(lecture.getId()));
        item.setOnClickListener(v -> {
            boolean nowSelected = !st.picked.contains(lecture.getId());
            if (nowSelected) {
                st.picked.add(lecture.getId());
            } else {
                st.picked.remove(lecture.getId());
            }
            updatePickConfirm(st.tvConfirm, st.picked.size());
            updatePickSelectedCount(st.tvSelectedCount, st.picked.size());
            if (st.showingSelected) {
                if (st.rebuild[0] != null) {
                    st.rebuild[0].run();
                }
            } else {
                tvCheck.setSelected(nowSelected);
                refreshSelectAllAction(st);
            }
        });
    }

    private void bindCoursePickItem(final View item, final Collection course, int count,
                                    long latestUpdate, final OnCoursePickListener openListener) {
        TextView tvName = item.findViewById(R.id.tv_name);
        TextView tvTag = item.findViewById(R.id.tv_tag);
        TextView tvUpdate = item.findViewById(R.id.tv_update);
        TextView tvCount = item.findViewById(R.id.tv_count);
        ImageView ivCover = item.findViewById(R.id.iv_cover);
        TextView tvBadge = item.findViewById(R.id.tv_badge);

        String name = course.getName() == null ? "" : course.getName().trim();
        if (name.isEmpty()) {
            name = "笔记集";
        }
        tvName.setText(name);
        tvTag.setText(R.string.ui_collection_tag_personal);
        long time = Math.max(course.getCreatedAt(), latestUpdate);
        tvUpdate.setText(time > 0
                ? getString(R.string.collection_update_format, formatUpdatedTime(time)) : "");
        tvCount.setText(count <= 0 ? getString(R.string.lecture_count_zero)
                : getString(R.string.collections_note_count, count));
        CollectionCoverHelper.bind(ivCover, tvBadge, course);

        item.setOnClickListener(v -> {
            if (openListener != null) {
                openListener.onOpen(course);
            }
        });
    }

    private void updatePickConfirm(TextView tvConfirm, int count) {
        tvConfirm.setText(getString(R.string.ai_attach_confirm, count));
        tvConfirm.setAlpha(count > 0 ? 1f : 0.55f);
    }

    private void updatePickSelectedCount(TextView tvCount, int count) {
        tvCount.setText(getString(R.string.ai_pick_selected_count, count));
    }

    private static long noteSortTime(Lecture lecture) {
        return lecture.getUpdatedAt() > 0 ? lecture.getUpdatedAt() : lecture.getCreatedAt();
    }

    private String formatUpdatedTime(long time) {
        long diff = Math.max(0L, System.currentTimeMillis() - time);
        if (diff < 60_000L) {
            return getString(R.string.collection_just_now);
        }
        if (diff < 3_600_000L) {
            return getString(R.string.collection_minutes_ago, diff / 60_000L);
        }
        if (diff < 24 * 3_600_000L) {
            return getString(R.string.collection_hours_ago, diff / 3_600_000L);
        }
        Calendar target = Calendar.getInstance();
        target.setTimeInMillis(time);
        Calendar now = Calendar.getInstance();
        if (target.get(Calendar.YEAR) == now.get(Calendar.YEAR)) {
            return new SimpleDateFormat("M月d日", Locale.CHINA).format(new Date(time));
        }
        return new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date(time));
    }

    // ==================== 历史对话抽屉 ====================

    private void openDrawer() {
        renderHistoryList(etHistorySearch.getText() == null
                ? "" : etHistorySearch.getText().toString());
        viewDrawerDim.setVisibility(View.VISIBLE);
        drawerPanel.setVisibility(View.VISIBLE);
    }

    private void closeDrawer() {
        viewDrawerDim.setVisibility(View.GONE);
        drawerPanel.setVisibility(View.GONE);
    }

    private void startNewChat() {
        if (current != null && current.messages.isEmpty() && sessions.contains(current)) {
            // 空对话直接复用
        } else {
            current = newSession();
            sessions.add(0, current);
        }
        selectedRefs.clear();
        if (current != null) {
            current.attachedIds.clear();
        }
        updateAttachmentPanel();
        closeDrawer();
        renderCurrentSession();
        saveSessions();
    }

    private Session newSession() {
        Session session = new Session();
        session.id = UUID.randomUUID().toString();
        session.title = "新对话";
        session.updatedAt = System.currentTimeMillis();
        return session;
    }

    private void renderHistoryList(String keyword) {
        containerPinned.removeAllViews();
        containerHistory.removeAllViews();
        String query = keyword == null ? "" : keyword.trim().toLowerCase();
        int pinnedCount = 0;
        int historyCount = 0;
        List<Session> ordered = new ArrayList<>(sessions);
        java.util.Collections.sort(ordered, (a, b) -> Long.compare(b.updatedAt, a.updatedAt));
        for (Session session : ordered) {
            String title = TextUtils.isEmpty(session.title) ? "新对话" : session.title;
            if (!query.isEmpty() && !title.toLowerCase().contains(query)
                    && !containsMessage(session, query)) {
                continue;
            }
            TextView item = buildHistoryItem(session, title);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            params.bottomMargin = dp(6);
            if (session.pinned) {
                containerPinned.addView(item, params);
                pinnedCount++;
            } else {
                containerHistory.addView(item, params);
                historyCount++;
            }
        }
        tvPinnedLabel.setVisibility(pinnedCount == 0 ? View.GONE : View.VISIBLE);
        tvHistoryLabel.setVisibility(historyCount == 0 && pinnedCount == 0
                ? View.VISIBLE : View.VISIBLE);
        if (pinnedCount == 0 && historyCount == 0) {
            tvHistoryLabel.setText(R.string.ai_history_empty);
        } else {
            tvHistoryLabel.setText(R.string.ai_section_history);
        }
    }

    private boolean containsMessage(Session session, String query) {
        for (Msg msg : session.messages) {
            if (msg.text != null && msg.text.toLowerCase().contains(query)) {
                return true;
            }
        }
        return false;
    }

    private TextView buildHistoryItem(Session session, String title) {
        TextView item = new TextView(this);
        item.setText(title);
        item.setTextSize(14);
        item.setSingleLine(true);
        item.setEllipsize(TextUtils.TruncateAt.END);
        item.setTextColor(getColor(session == current ? R.color.primary_dark : R.color.text_primary));
        //步骤1：历史记录项不再套圆角边框/底色，纯文字即可（选中态靠文字颜色区分）
        item.setPadding(dp(4), dp(10), dp(4), dp(10));
        item.setLineSpacing(dp(2), 1f);
        item.setOnClickListener(v -> {
            current = session;
            //步骤1：切换后记下当前会话 id，下次进来能恢复这条
            saveSessions();
            closeDrawer();
            renderCurrentSession();
            restoreAttachmentsForCurrent();
        });
        item.setOnLongClickListener(v -> {
            showSessionMenu(session, item);
            return true;
        });
        return item;
    }

    /** 长按历史对话：背景（其他对话、主界面）模糊，当前对话清晰，弹出 置顶/重命名/删除 的圆角浮层菜单。 */
    private void showSessionMenu(final Session session, final View target) {
        dismissMessageMenu();
        final FrameLayout root = rootAi instanceof FrameLayout ? (FrameLayout) rootAi : null;
        if (root == null || target == null || drawerPanel == null) {
            return;
        }
        //步骤1：模糊主界面与抽屉里除当前对话外的内容
        if (root.getChildCount() > 0) {
            applyMenuBlur(root.getChildAt(0));
        }
        if (viewDrawerDim != null) {
            viewDrawerDim.setVisibility(View.INVISIBLE);
            restoreDrawerDimOnDismiss = true;
        }
        if (drawerPanel instanceof ViewGroup) {
            blurAllExcept((ViewGroup) drawerPanel, target);
        }

        //步骤2：白色圆角菜单——文字在左、图标在右
        final LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        menu.setBackgroundResource(R.drawable.bg_msg_menu);
        menu.setElevation(dp(10));
        menu.setPadding(0, dp(6), 0, dp(6));
        menu.setClickable(true);
        menu.setOnClickListener(v -> {
        });
        int primary = getColor(R.color.text_primary);
        menu.addView(buildSessionMenuItem(R.drawable.ic_pin,
                getString(session.pinned ? R.string.ai_unpin : R.string.ai_pin), primary, false,
                () -> togglePin(session)));
        addMenuDivider(menu);
        menu.addView(buildSessionMenuItem(R.drawable.ic_edit,
                getString(R.string.ai_rename), primary, true,
                () -> renameSession(session)));
        addMenuDivider(menu);
        int danger = Color.parseColor("#E05B5B");
        menu.addView(buildSessionMenuItem(R.drawable.ic_delete,
                getString(R.string.ai_delete), danger, true,
                () -> confirmDeleteSession(session)));

        //步骤3：遮罩与菜单加到根布局最上层，锚定在长按项下方（放不下就翻到上方）
        final FrameLayout overlay = new FrameLayout(this);
        overlay.setClickable(true);
        overlay.setOnClickListener(v -> dismissMessageMenu());
        overlay.setElevation(dp(24));

        int panelWidth = drawerPanel.getWidth() > 0 ? drawerPanel.getWidth()
                : (int) (getResources().getDisplayMetrics().density * 290);
        int menuWidth = Math.max(dp(180), panelWidth - dp(32));
        menu.measure(View.MeasureSpec.makeMeasureSpec(menuWidth, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int menuHeight = menu.getMeasuredHeight();

        int[] targetLoc = new int[2];
        int[] rootLoc = new int[2];
        target.getLocationInWindow(targetLoc);
        root.getLocationInWindow(rootLoc);
        int targetTopInRoot = targetLoc[1] - rootLoc[1];
        int targetBottomInRoot = targetTopInRoot + target.getHeight();
        int rootHeight = root.getHeight() > 0 ? root.getHeight()
                : getResources().getDisplayMetrics().heightPixels;
        int top = targetBottomInRoot + dp(8);
        if (top + menuHeight > rootHeight - dp(24)) {
            top = targetTopInRoot - menuHeight - dp(8);
        }
        if (top < dp(24)) {
            top = Math.max(dp(24), (rootHeight - menuHeight) / 2);
        }
        FrameLayout.LayoutParams menuParams = new FrameLayout.LayoutParams(
                menuWidth, FrameLayout.LayoutParams.WRAP_CONTENT);
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int panelLeftOnScreen = Math.max(0, screenW - panelWidth);
        menuParams.leftMargin = panelLeftOnScreen + dp(16);
        menuParams.topMargin = top;
        overlay.addView(menu, menuParams);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
        root.addView(overlay, lp);
        messageMenuOverlay = overlay;
        overlay.setAlpha(1f);
        menu.setAlpha(1f);
        menu.setScaleX(1f);
        menu.setScaleY(1f);
    }

    private void addMenuDivider(LinearLayout menu) {
        View divider = new View(this);
        divider.setBackgroundColor(getColor(R.color.divider));
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        dividerParams.leftMargin = dp(16);
        dividerParams.rightMargin = dp(16);
        dividerParams.topMargin = dp(4);
        dividerParams.bottomMargin = dp(4);
        menu.addView(divider, dividerParams);
    }

    /** 模糊容器内除目标项以外的所有内容，保证当前长按的会话保持清晰。 */
    private void blurAllExcept(ViewGroup group, View target) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child == target) {
                continue;
            }
            if (child instanceof ViewGroup && isDescendantOf(target, child)) {
                blurAllExcept((ViewGroup) child, target);
            } else {
                applyMenuBlur(child);
            }
        }
    }

    private boolean isDescendantOf(View target, View ancestor) {
        android.view.ViewParent parent = target.getParent();
        while (parent != null) {
            if (parent == ancestor) {
                return true;
            }
            parent = parent.getParent();
        }
        return false;
    }

    /** 会话菜单项：文字靠左、图标靠右（与旧版一致）。 */
    private View buildSessionMenuItem(int iconRes, String label, int color,
                                      boolean tintIcon, final Runnable onClick) {
        return buildMenuItem(iconRes, label, color, tintIcon, onClick, true);
    }

    private View buildMenuItem(int iconRes, String label, int color,
                               boolean tintIcon, final Runnable onClick, boolean iconRight) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClickable(true);
        row.setBackgroundResource(android.R.drawable.list_selector_background);
        row.setPadding(dp(18), 0, dp(18), 0);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52)));

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        if (tintIcon) {
            icon.setColorFilter(color);
        }
        TextView text = new TextView(this);
        text.setText(label);
        text.setTextColor(color);
        text.setTextSize(15f);
        if (iconRight) {
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            row.addView(text, tp);
            row.addView(icon, new LinearLayout.LayoutParams(dp(20), dp(20)));
        } else {
            row.addView(icon, new LinearLayout.LayoutParams(dp(20), dp(20)));
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            tp.leftMargin = dp(14);
            row.addView(text, tp);
        }
        row.setOnClickListener(v -> {
            dismissMessageMenu();
            if (onClick != null) {
                onClick.run();
            }
        });
        return row;
    }

    private void togglePin(Session session) {
        session.pinned = !session.pinned;
        saveSessions();
        renderHistoryList(etHistorySearch == null || etHistorySearch.getText() == null
                ? "" : etHistorySearch.getText().toString());
    }

    private void renameSession(Session session) {
        showRenameSessionDialog(session);
    }

    private void showRenameSessionDialog(Session session) {
        EditText input = new EditText(this);
        input.setText(session.title);
        input.setSingleLine(true);
        int padding = dp(20);
        input.setPadding(padding, padding / 2, padding, padding / 2);
        new AlertDialog.Builder(this)
                .setTitle(R.string.ai_rename_title)
                .setView(input)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_confirm, (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) {
                        Toast.makeText(this, R.string.ai_rename_empty, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    session.title = name;
                    saveSessions();
                    renderHistoryList(etHistorySearch.getText().toString());
                })
                .show();
    }

    private void confirmDeleteSession(Session session) {
        String sessionTitle = TextUtils.isEmpty(session.title) ? "新对话" : session.title;
        CharSequence deleteMessage = InlineEntityHelper.highlight(
                getString(R.string.ai_delete_message, sessionTitle),
                sessionTitle, this, false);
        new AlertDialog.Builder(this)
                .setTitle(R.string.ai_delete_title)
                .setMessage(deleteMessage)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.ai_delete_confirm, (dialog, which) -> {
                    sessions.remove(session);
                    if (session == current) {
                        current = sessions.isEmpty() ? newSession() : sessions.get(0);
                        if (current.messages.isEmpty() && !sessions.contains(current)) {
                            sessions.add(0, current);
                        }
                        renderCurrentSession();
                        restoreAttachmentsForCurrent();
                    }
                    saveSessions();
                    renderHistoryList(etHistorySearch.getText().toString());
                })
                .show();
    }

    // ==================== 持久化 ====================

    private void loadSessions() {
        sessions.clear();
        String raw = prefs.getString(KEY_SESSIONS, "");
        if (TextUtils.isEmpty(raw)) {
            return;
        }
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.optJSONObject(i);
                if (obj == null) {
                    continue;
                }
                Session session = new Session();
                session.id = obj.optString("id", UUID.randomUUID().toString());
                session.title = obj.optString("title", "新对话");
                session.pinned = obj.optBoolean("pinned", false);
                session.updatedAt = obj.optLong("updatedAt", System.currentTimeMillis());
                JSONArray attached = obj.optJSONArray("attachedIds");
                if (attached != null) {
                    for (int k = 0; k < attached.length(); k++) {
                        session.attachedIds.add(attached.optLong(k));
                    }
                }
                JSONArray msgs = obj.optJSONArray("messages");
                if (msgs != null) {
                    for (int j = 0; j < msgs.length(); j++) {
                        JSONObject m = msgs.optJSONObject(j);
                        if (m == null) {
                            continue;
                        }
                        Msg msg = new Msg();
                        msg.role = m.optString("role", "ai");
                        if ("loading".equals(msg.role)) {
                            continue;
                        }
                        msg.text = m.optString("text", "");
                        msg.think = m.optString("think", "");
                        msg.thinkSeconds = m.optInt("thinkSeconds", 0);
                        msg.thinkExpanded = m.optBoolean("thinkExpanded", false);
                        JSONArray ids = m.optJSONArray("sourceIds");
                        if (ids == null) {
                            ids = m.optJSONArray("refIds");
                        }
                        JSONArray titles = m.optJSONArray("sourceTitles");
                        if (titles == null) {
                            titles = m.optJSONArray("refTitles");
                        }
                        if (ids != null) {
                            for (int k = 0; k < ids.length(); k++) {
                                msg.refIds.add(ids.optLong(k));
                            }
                        }
                        if (titles != null) {
                            for (int k = 0; k < titles.length(); k++) {
                                msg.refTitles.add(titles.optString(k, "笔记"));
                            }
                        }
                        readAttachedSnapshot(msg, m);
                        session.messages.add(msg);
                    }
                }
                sessions.add(session);
            }
        } catch (Exception ignored) {
        }
    }

    private void saveSessions() {
        try {
            JSONArray array = new JSONArray();
            for (Session session : sessions) {
                JSONObject obj = new JSONObject();
                obj.put("id", session.id);
                obj.put("title", session.title);
                obj.put("pinned", session.pinned);
                obj.put("updatedAt", session.updatedAt);
                JSONArray attached = new JSONArray();
                for (Long id : session.attachedIds) {
                    attached.put(id);
                }
                obj.put("attachedIds", attached);
                JSONArray msgs = new JSONArray();
                for (Msg msg : session.messages) {
                    if ("loading".equals(msg.role)) {
                        continue;
                    }
                    JSONObject m = new JSONObject();
                    m.put("role", msg.role);
                    m.put("text", msg.text);
                    if (msg.think != null && !msg.think.isEmpty()) {
                        m.put("think", msg.think);
                        m.put("thinkSeconds", msg.thinkSeconds);
                        m.put("thinkExpanded", msg.thinkExpanded);
                    }
                    JSONArray ids = new JSONArray();
                    for (Long id : msg.refIds) {
                        ids.put(id);
                    }
                    m.put("sourceIds", ids);
                    JSONArray titles = new JSONArray();
                    for (String title : msg.refTitles) {
                        titles.put(title);
                    }
                    m.put("sourceTitles", titles);
                    if (!msg.attachedTitles.isEmpty()) {
                        JSONArray attachTitles = new JSONArray();
                        for (String title : msg.attachedTitles) {
                            attachTitles.put(title);
                        }
                        m.put("attachedTitles", attachTitles);
                        JSONArray attachTypes = new JSONArray();
                        for (String type : msg.attachedTypes) {
                            attachTypes.put(type);
                        }
                        m.put("attachedTypes", attachTypes);
                        JSONArray attachIds = new JSONArray();
                        for (Long id : msg.attachedIds) {
                            attachIds.put(id);
                        }
                        m.put("attachedIds", attachIds);
                    }
                    msgs.put(m);
                }
                obj.put("messages", msgs);
                array.put(obj);
            }
            SharedPreferences.Editor editor = prefs.edit().putString(KEY_SESSIONS, array.toString());
            if (current != null && current.id != null) {
                editor.putString(KEY_CURRENT_ID, current.id);
            } else {
                editor.remove(KEY_CURRENT_ID);
            }
            editor.apply();
        } catch (Exception ignored) {
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
