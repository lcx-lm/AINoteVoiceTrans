package com.classnote.app.ui.note;

import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.AppCompatImageView;
import androidx.core.content.FileProvider;

import com.classnote.app.R;
import com.classnote.app.capability.NotePackageManager;
import com.classnote.app.capability.SummaryAngle;
import com.classnote.app.capability.SummaryFormat;
import com.classnote.app.capability.TranscriptSegments;
import com.classnote.app.data.local.LectureRepository;
import com.classnote.app.data.remote.ApiCallback;
import com.classnote.app.data.remote.ApiClient;
import com.classnote.app.data.remote.ApiException;
import com.classnote.app.data.remote.JobPoller;
import com.classnote.app.data.remote.LectureProcessingManager;
import com.classnote.app.model.ChatResponse;
import com.classnote.app.model.Collection;
import com.classnote.app.model.CreateJobRequest;
import com.classnote.app.model.Highlight;
import com.classnote.app.model.JobData;
import com.classnote.app.model.JobResultData;
import com.classnote.app.model.Lecture;
import com.classnote.app.ui.angle.SummaryAngleActivity;
import com.classnote.app.ui.review.ReviewFlashcardActivity;
import com.classnote.app.ui.search.SearchActivity;
import com.classnote.app.util.AppExecutors;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public class NoteActivity extends AppCompatActivity {

    public static final String EXTRA_LECTURE_ID = "lecture_id";

    private static final int TAB_SUMMARY = 0;
    private static final int TAB_TRANSCRIPT = 1;
    private static final int TAB_ASK = 2;
    private static final int TAB_REVIEW = 3;

    private LectureRepository repository;
    private long lectureId;
    private Lecture lecture;
    private int currentTab = TAB_SUMMARY;

    private TextView tvTitle;
    private TextView btnNoteOps;
    private TextView tabSummary;
    private TextView tabTranscript;
    private TextView tabAsk;
    private TextView tabReview;
    private ScrollView scrollSummary;
    private LinearLayout layoutTranscript;
    private ScrollView scrollTranscript;
    private TextView tabOrigTime;
    private TextView tabOrigProcess;
    /** 原文里的「按时间 / 按过程」子 Tab 行容器：文档笔记不需要它，隐藏掉直接显示原文。 */
    private View rowOrigTabs;
    private LinearLayout panelOrigTime;
    private LinearLayout panelOrigProcess;
    private LinearLayout llProcessList;
    private TextView tvProcessEmpty;
    private int origSubTab = 0;
    private int editingSegmentPosition = -1;
    private int playingSegmentPosition = -1;
    private final List<TranscriptSegments.Segment> transcriptSegments = new ArrayList<>();
    private final List<Highlight> processItems = new ArrayList<>();
    private LinearLayout layoutAsk;
    private TextView tvSummary;
    private LinearLayout llSummaryMarkdown;
    private HorizontalScrollView scrollKeywords;
    private LinearLayout layoutKeywords;
    private TextView tvTranscript;
    private LinearLayout llTranscriptSegments;
    /** 文档原文圆角卡片（文档笔记在「原文」页用卡片框住正文）。 */
    private LinearLayout cardDocText;
    private TextView tvDocText;
    private LinearLayout layoutAngleBar;
    private TextView tvAngleBadge;
    private TextView tvHighlights;
    private MaterialButton btnNoteAsk;
    private MaterialButton btnAddHighlight;
    private ScrollView scrollAsk;
    private LinearLayout llAskMessages;
    private EditText etAskInput;
    private MaterialButton btnAskSend;
    private View layoutDocCard;
    private TextView tvNoteDocument;
    private MaterialButton btnDocSummary;
    private JobPoller jobPoller;
    private boolean summaryGenerating;

    private View containerAnalyzing;
    private TextView tvAnalyzingTitle;
    private TextView tvAnalyzingDesc;
    private boolean noteActivityResumed;
    private boolean lecturePollScheduled;
    private static final long LECTURE_POLL_MS = 1200L;
    private final Runnable lecturePollRunnable = new Runnable() {
        @Override
        public void run() {
            lecturePollScheduled = false;
            if (noteActivityResumed && !isFinishing() && !isDestroyed()) {
                loadLecture();
            }
        }
    };

    private View playerCard;
    private ImageButton btnNotePlay;
    private SeekBar seekNoteBar;
    private TextView tvNoteTime;
    private final List<File> audioFiles = new ArrayList<>();
    private MediaPlayer notePlayer;
    private int noteChunkIndex;
    private boolean notePlaying;
    private long noteTotalMs;
    private long noteCompletedMs;
    private boolean noteSeeking;
    private long segmentStopAtMs = -1L;
    private final android.os.Handler noteHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable noteProgressRunnable = new Runnable() {
        @Override
        public void run() {
            if (!notePlaying || notePlayer == null) {
                return;
            }
            try {
                long current = noteCompletedMs + notePlayer.getCurrentPosition();
                updateNotePlayerUi(current);
                if (segmentStopAtMs > 0L && current >= segmentStopAtMs) {
                    segmentStopAtMs = -1L;
                    pauseNotePlayback();
                    updateNotePlayerUi(noteCompletedMs);
                    return;
                }
            } catch (IllegalStateException ignored) {
            }
            noteHandler.postDelayed(this, 200L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_note);

        repository = LectureRepository.get(this);
        lectureId = getIntent().getLongExtra(EXTRA_LECTURE_ID, -1L);
        if (lectureId <= 0) {
            Toast.makeText(this, R.string.note_not_found, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        ImageButton btnBack = findViewById(R.id.btnNoteBack);
        tvTitle = findViewById(R.id.tvNoteTitle);
        btnNoteOps = findViewById(R.id.btnNoteOps);
        tabSummary = findViewById(R.id.tabSummary);
        tabTranscript = findViewById(R.id.tabTranscript);
        tabAsk = findViewById(R.id.tabAsk);
        tabReview = findViewById(R.id.tabReview);
        scrollSummary = findViewById(R.id.scrollSummary);
        layoutTranscript = findViewById(R.id.layoutTranscript);
        scrollTranscript = findViewById(R.id.scrollTranscript);
        tabOrigTime = findViewById(R.id.tabOrigTime);
        tabOrigProcess = findViewById(R.id.tabOrigProcess);
        rowOrigTabs = findViewById(R.id.rowOrigTabs);
        panelOrigTime = findViewById(R.id.panelOrigTime);
        panelOrigProcess = findViewById(R.id.panelOrigProcess);
        llProcessList = findViewById(R.id.llProcessList);
        tvProcessEmpty = findViewById(R.id.tvProcessEmpty);
        layoutAsk = findViewById(R.id.layoutAsk);
        tvSummary = findViewById(R.id.tvNoteSummary);
        llSummaryMarkdown = findViewById(R.id.llNoteSummaryMarkdown);
        scrollKeywords = findViewById(R.id.scrollNoteKeywords);
        layoutKeywords = findViewById(R.id.layoutNoteKeywords);
        tvTranscript = findViewById(R.id.tvNoteTranscript);
        cardDocText = findViewById(R.id.cardDocText);
        tvDocText = findViewById(R.id.tvDocText);
        llTranscriptSegments = findViewById(R.id.llTranscriptSegments);
        layoutAngleBar = findViewById(R.id.layoutAngleBar);
        tvAngleBadge = findViewById(R.id.tvAngleBadge);
        tvHighlights = findViewById(R.id.tvNoteHighlights);
        btnNoteAsk = findViewById(R.id.btnNoteAsk);
        btnAddHighlight = findViewById(R.id.btnAddHighlight);
        scrollAsk = findViewById(R.id.scrollAsk);
        llAskMessages = findViewById(R.id.llAskMessages);
        etAskInput = findViewById(R.id.etAskInput);
        btnAskSend = findViewById(R.id.btnAskSend);
        layoutDocCard = findViewById(R.id.layoutDocCard);
        tvNoteDocument = findViewById(R.id.tvNoteDocument);
        btnDocSummary = findViewById(R.id.btnDocSummary);
        containerAnalyzing = findViewById(R.id.containerAnalyzing);
        tvAnalyzingTitle = findViewById(R.id.tvAnalyzingTitle);
        tvAnalyzingDesc = findViewById(R.id.tvAnalyzingDesc);
        playerCard = findViewById(R.id.playerCard);
        btnNotePlay = findViewById(R.id.btnNotePlay);
        seekNoteBar = findViewById(R.id.seekNoteBar);
        tvNoteTime = findViewById(R.id.tvNoteTime);
        btnNotePlay.setOnClickListener(v -> toggleNotePlayback());
        seekNoteBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser && noteTotalMs > 0L) {
                    segmentStopAtMs = -1L;
                    playingSegmentPosition = -1;
                    updateTranscriptPlayIcons();
                    long target = noteTotalMs * progress / 1000L;
                    seekNoteTo(target);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                noteSeeking = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                noteSeeking = false;
            }
        });
        jobPoller = new JobPoller(this);

        tvTitle.setOnClickListener(v -> showRenameDialog());
        btnDocSummary.setOnClickListener(v -> generateDocSummary());
        btnBack.setOnClickListener(v -> finish());
        layoutAngleBar.setOnClickListener(v -> openSummaryAnglePage());
        btnNoteOps.setOnClickListener(v -> showMoreDialog());
        tabSummary.setOnClickListener(v -> selectTab(TAB_SUMMARY));
        tabTranscript.setOnClickListener(v -> selectTab(TAB_TRANSCRIPT));
        tabOrigTime.setOnClickListener(v -> selectOrigSubTab(0));
        tabOrigProcess.setOnClickListener(v -> selectOrigSubTab(1));
        tabAsk.setOnClickListener(v -> selectTab(TAB_ASK));
        tabReview.setOnClickListener(v -> selectTab(TAB_REVIEW));
        btnNoteAsk.setOnClickListener(v -> openAskTab());
        btnAddHighlight.setOnClickListener(v -> showAddHighlightDialog());
        btnAskSend.setOnClickListener(v -> sendAsk());

        addAskBubble(getString(R.string.ui_note_ask_welcome), false);
        selectTab(TAB_SUMMARY);
        loadLecture();
    }

    private void loadLecture() {
        AppExecutors.get().io(() -> {
            Lecture loaded = repository.getLecture(lectureId);
            AppExecutors.get().main(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (loaded == null) {
                    Toast.makeText(this, R.string.note_not_found, Toast.LENGTH_SHORT).show();
                    finish();
                    return;
                }
                lecture = loaded;
                bindLecture();
                scheduleLecturePollIfNeeded();
            });
        });
    }

    private void selectTab(int tab) {
        if (tab == TAB_REVIEW) {
            openFlashcards();
            return;
        }
        currentTab = tab;
        boolean processing = lecture != null && lecture.isProcessing();
        scrollSummary.setVisibility(!processing && tab == TAB_SUMMARY ? View.VISIBLE : View.GONE);
        layoutTranscript.setVisibility(!processing && tab == TAB_TRANSCRIPT ? View.VISIBLE : View.GONE);
        //文档正文卡片只在「原文」页显示，「AI 总结」页不重复展示原文
        boolean isDoc = lecture != null && !TextUtils.isEmpty(lecture.getDocumentText());
        if (layoutDocCard != null) {
            layoutDocCard.setVisibility(isDoc && !processing && tab == TAB_TRANSCRIPT
                    ? View.VISIBLE : View.GONE);
        }
        if (tab == TAB_TRANSCRIPT) {
            selectOrigSubTab(origSubTab);
        }
        layoutAsk.setVisibility(!processing && tab == TAB_ASK ? View.VISIBLE : View.GONE);
        containerAnalyzing.setVisibility(processing ? View.VISIBLE : View.GONE);
        applyTabStyle(tabSummary, tab == TAB_SUMMARY);
        applyTabStyle(tabTranscript, tab == TAB_TRANSCRIPT);
        applyTabStyle(tabAsk, tab == TAB_ASK);
        applyTabStyle(tabReview, false);
    }

    private void applyContentVisibility() {
        selectTab(currentTab);
    }

    private void openAskTab() {
        selectTab(TAB_ASK);
        scrollAsk.post(() -> scrollAsk.fullScroll(ScrollView.FOCUS_DOWN));
    }

    private void applyTabStyle(TextView view, boolean selected) {
        view.setSelected(selected);
        view.setTextColor(getColor(selected ? R.color.primary_dark : R.color.text_secondary));
        view.getPaint().setFakeBoldText(selected);
        view.invalidate();
    }

    private void bindLecture() {
        tvTitle.setText(lecture.getTitle());
        bindProcessingState();
        if (tvAngleBadge != null) {
            tvAngleBadge.setText(SummaryAngle.nameOf(lecture.getSummaryAngle()));
        }
        bindKeywordChips();
        bindStyledSummary();
        String transcript = lecture.getTranscript();
        if (TextUtils.isEmpty(transcript)) {
            transcript = lecture.getDocumentText();
        }
        tvTranscript.setText(placeholder(transcript, R.string.ui_note_empty_transcript));
        boolean isDoc = !TextUtils.isEmpty(lecture.getDocumentText());
        //文档正文只在「原文」页展示；「AI 总结」页只保留总结场景 / 关键词 / 总结正文
        layoutDocCard.setVisibility(isDoc && currentTab == TAB_TRANSCRIPT ? View.VISIBLE : View.GONE);
        if (isDoc) {
            tvNoteDocument.setText(lecture.getDocumentText().trim());
            boolean hasSummary = !TextUtils.isEmpty(lecture.getSummary())
                    && !lecture.getSummary().trim().isEmpty();
            btnDocSummary.setText(hasSummary
                    ? R.string.note_doc_ai_summary_retry : R.string.note_doc_ai_summary);
            btnDocSummary.setEnabled(!summaryGenerating);
        }
        bindNoteAudioPlayer();
        bindTranscriptSegments();
        loadHighlights();
        applyContentVisibility();
    }

    private void bindStyledSummary() {
        llSummaryMarkdown.removeAllViews();
        String summary = lecture == null ? null : lecture.getSummary();
        if (summary == null || summary.trim().isEmpty()) {
            llSummaryMarkdown.setVisibility(View.GONE);
            tvSummary.setVisibility(View.VISIBLE);
            tvSummary.setText(R.string.note_section_empty);
            return;
        }
        llSummaryMarkdown.setVisibility(View.VISIBLE);
        tvSummary.setVisibility(View.GONE);
        llSummaryMarkdown.addView(MarkdownRenderer.renderBare(this,
                SummaryFormat.ensureTitleFromJson(summary.trim(), lecture.getResultJson())));
    }

    private boolean isDocumentNote() {
        return lecture != null && !TextUtils.isEmpty(lecture.getDocumentText())
                && !lecture.getDocumentText().trim().isEmpty();
    }

    private void selectOrigSubTab(int tab) {
        //步骤1：文档笔记的原文不需要「按时间 / 按过程」分段，直接显示完整原文
        if (isDocumentNote()) {
            if (rowOrigTabs != null) {
                rowOrigTabs.setVisibility(View.GONE);
            }
            if (panelOrigTime != null) {
                panelOrigTime.setVisibility(View.VISIBLE);
            }
            if (panelOrigProcess != null) {
                panelOrigProcess.setVisibility(View.GONE);
            }
            if (llTranscriptSegments != null) {
                llTranscriptSegments.setVisibility(View.GONE);
            }
            if (tvTranscript != null) {
                tvTranscript.setVisibility(View.GONE);
            }
            //文档原文用圆角卡片框住，和 AI 总结正文卡片保持一致
            if (cardDocText != null) {
                cardDocText.setVisibility(View.VISIBLE);
            }
            if (tvDocText != null) {
                tvDocText.setText(lecture.getDocumentText().trim());
            }
            return;
        }
        if (rowOrigTabs != null) {
            rowOrigTabs.setVisibility(View.VISIBLE);
        }
        origSubTab = tab == 1 ? 1 : 0;
        if (panelOrigTime != null) {
            panelOrigTime.setVisibility(origSubTab == 0 ? View.VISIBLE : View.GONE);
        }
        if (panelOrigProcess != null) {
            panelOrigProcess.setVisibility(origSubTab == 1 ? View.VISIBLE : View.GONE);
        }
        styleOrigSubTab(tabOrigTime, origSubTab == 0);
        styleOrigSubTab(tabOrigProcess, origSubTab == 1);
        if (origSubTab == 1) {
            bindProcess();
        }
    }

    private void styleOrigSubTab(TextView view, boolean selected) {
        if (view == null) {
            return;
        }
        view.setSelected(selected);
        view.setTextColor(getColor(selected ? R.color.primary_dark : R.color.text_secondary));
        view.getPaint().setFakeBoldText(selected);
        view.invalidate();
    }

    private void bindTranscriptSegments() {
        if (llTranscriptSegments == null) {
            return;
        }
        transcriptSegments.clear();
        //步骤1：文档笔记直接把完整原文显示出来，不做时间/过程分段
        if (isDocumentNote()) {
            llTranscriptSegments.setVisibility(View.GONE);
            tvTranscript.setVisibility(View.GONE);
            if (cardDocText != null) {
                cardDocText.setVisibility(View.VISIBLE);
            }
            if (tvDocText != null) {
                tvDocText.setText(lecture.getDocumentText().trim());
            }
            return;
        }
        if (cardDocText != null) {
            cardDocText.setVisibility(View.GONE);
        }
        List<TranscriptSegments.Segment> parsed = TranscriptSegments.parse(lecture);
        if (parsed != null) {
            transcriptSegments.addAll(parsed);
        }
        if (transcriptSegments.isEmpty()) {
            llTranscriptSegments.setVisibility(View.GONE);
            tvTranscript.setVisibility(View.VISIBLE);
            String transcript = lecture == null ? null : lecture.getTranscript();
            if (TextUtils.isEmpty(transcript) && lecture != null) {
                transcript = lecture.getDocumentText();
            }
            tvTranscript.setText(placeholder(transcript, R.string.ui_note_empty_transcript));
            return;
        }
        llTranscriptSegments.setVisibility(View.VISIBLE);
        tvTranscript.setVisibility(View.GONE);
        renderTranscriptCards();
    }

    private void renderTranscriptCards() {
        if (llTranscriptSegments == null) {
            return;
        }
        llTranscriptSegments.removeAllViews();
        if (transcriptSegments.isEmpty()) {
            return;
        }
        boolean hasAudio = !audioFiles.isEmpty();
        LayoutInflater inflater = LayoutInflater.from(this);
        for (int i = 0; i < transcriptSegments.size(); i++) {
            final int position = i;
            final TranscriptSegments.Segment segment = transcriptSegments.get(i);
            View card = inflater.inflate(R.layout.item_transcript, llTranscriptSegments, false);
            ImageView ivPlay = card.findViewById(R.id.iv_seg_play);
            TextView tvTime = card.findViewById(R.id.tv_seg_time);
            TextView tvText = card.findViewById(R.id.tv_seg_text);
            EditText etEdit = card.findViewById(R.id.et_seg_edit);
            View rowActions = card.findViewById(R.id.row_seg_edit_actions);
            TextView btnCancel = card.findViewById(R.id.btn_seg_cancel);
            TextView btnSave = card.findViewById(R.id.btn_seg_save);

            tvTime.setText(formatPlayerClock(segment.startMs));
            tvText.setText(segment.text);
            boolean active = position == playingSegmentPosition && notePlaying;
            ivPlay.setImageResource(active ? R.drawable.ic_pause : R.drawable.ic_play_tri);
            ivPlay.setAlpha(hasAudio ? 1f : 0.25f);
            if (hasAudio) {
                ivPlay.setOnClickListener(v -> playTranscriptSegment(segment, position));
            }

            boolean editing = editingSegmentPosition == position;
            tvText.setVisibility(editing ? View.GONE : View.VISIBLE);
            etEdit.setVisibility(editing ? View.VISIBLE : View.GONE);
            rowActions.setVisibility(editing ? View.VISIBLE : View.GONE);
            if (editing) {
                etEdit.setText(segment.text);
                etEdit.setSelection(etEdit.getText().length());
                etEdit.setOnEditorActionListener((v, actionId, event) -> {
                    if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_SEND) {
                        saveSegmentEdit(position, etEdit.getText().toString());
                        return true;
                    }
                    return false;
                });
                etEdit.setOnKeyListener((v, keyCode, event) -> {
                    if (keyCode == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN
                            && !event.isShiftPressed()) {
                        saveSegmentEdit(position, etEdit.getText().toString());
                        return true;
                    }
                    return false;
                });
                etEdit.requestFocus();
                etEdit.post(() -> {
                    InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                    if (imm != null) {
                        imm.showSoftInput(etEdit, InputMethodManager.SHOW_IMPLICIT);
                    }
                });
            } else {
                tvText.setOnClickListener(v -> {
                    editingSegmentPosition = position;
                    renderTranscriptCards();
                });
                tvText.setOnLongClickListener(v -> {
                    showOriginalEditDialog();
                    return true;
                });
            }

            btnCancel.setOnClickListener(v -> {
                editingSegmentPosition = -1;
                hideKeyboard();
                renderTranscriptCards();
            });
            btnSave.setOnClickListener(v -> saveSegmentEdit(position, etEdit.getText().toString()));
            llTranscriptSegments.addView(card);
        }
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        View focus = getCurrentFocus();
        if (imm != null && focus != null) {
            imm.hideSoftInputFromWindow(focus.getWindowToken(), 0);
        }
    }

    private void saveSegmentEdit(int position, String raw) {
        if (position < 0 || position >= transcriptSegments.size()) {
            return;
        }
        String text = raw == null ? "" : raw.trim();
        if (text.isEmpty()) {
            Toast.makeText(this, R.string.note_seg_empty_toast, Toast.LENGTH_SHORT).show();
            return;
        }
        TranscriptSegments.Segment old = transcriptSegments.get(position);
        if (text.equals(old.text)) {
            editingSegmentPosition = -1;
            hideKeyboard();
            renderTranscriptCards();
            return;
        }
        transcriptSegments.set(position,
                new TranscriptSegments.Segment(old.startMs, old.endMs, text, old.precise));
        editingSegmentPosition = -1;
        hideKeyboard();
        persistTranscriptSegments();
        renderTranscriptCards();
        showResummarizePrompt();
    }

    private void persistTranscriptSegments() {
        if (lecture == null || transcriptSegments.isEmpty()) {
            return;
        }
        JsonArray parts = new JsonArray();
        StringBuilder builder = new StringBuilder();
        for (TranscriptSegments.Segment segment : transcriptSegments) {
            JsonObject part = new JsonObject();
            part.addProperty("text", segment.text);
            part.addProperty("startMs", segment.startMs);
            part.addProperty("durationMs", Math.max(0L, segment.endMs - segment.startMs));
            part.addProperty("precise", segment.precise);
            parts.add(part);
            if (builder.length() > 0) {
                builder.append('\n');
            }
            builder.append(segment.text);
        }
        String transcript = builder.toString();
        JsonObject root = new JsonObject();
        String oldJson = lecture.getResultJson();
        if (!TextUtils.isEmpty(oldJson)) {
            try {
                JsonElement parsed = com.google.gson.JsonParser.parseString(oldJson);
                if (parsed.isJsonObject()) {
                    root = parsed.getAsJsonObject();
                }
            } catch (RuntimeException ignored) {
            }
        }
        root.addProperty("transcript", transcript);
        root.add("transcriptParts", parts);
        final String updatedJson = root.toString();
        final long id = lecture.getId();
        lecture.setTranscript(transcript);
        lecture.setResultJson(updatedJson);
        AppExecutors.get().io(() -> repository.updateTranscriptParts(id, transcript, parts));
    }

    private void showResummarizePrompt() {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.note_seg_resummarize_tip)
                .setPositiveButton(R.string.note_seg_resummarize_ok, (dialog, which) -> {
                    if (lecture != null) {
                        regenerateSummary(lecture.getSummaryAngle(), true);
                    }
                })
                .setNegativeButton(R.string.note_seg_resummarize_ignore, null)
                .show();
    }

    private void showOriginalEditDialog() {
        if (lecture == null || transcriptSegments.isEmpty()) {
            return;
        }
        StringBuilder full = new StringBuilder();
        for (int i = 0; i < transcriptSegments.size(); i++) {
            if (i > 0) {
                full.append('\n');
            }
            full.append(transcriptSegments.get(i).text);
        }
        EditText input = new EditText(this);
        input.setText(full.toString());
        input.setSelection(input.getText().length());
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMinLines(6);
        input.setGravity(Gravity.TOP | Gravity.START);
        int pad = dp(16);
        input.setPadding(pad, pad / 2, pad, pad / 2);
        new AlertDialog.Builder(this)
                .setTitle(R.string.ui_note_transcript)
                .setView(input)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.note_seg_save, (dialog, which) -> {
                    String raw = input.getText().toString().trim();
                    if (raw.isEmpty()) {
                        Toast.makeText(this, R.string.note_seg_empty_toast, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    String[] lines = raw.split("\\r?\\n");
                    int lineIndex = 0;
                    for (int i = 0; i < lines.length; i++) {
                        String line = lines[i].trim();
                        if (line.isEmpty()) {
                            continue;
                        }
                        if (lineIndex < transcriptSegments.size()) {
                            TranscriptSegments.Segment old = transcriptSegments.get(lineIndex);
                            transcriptSegments.set(lineIndex,
                                    new TranscriptSegments.Segment(old.startMs, old.endMs, line,
                                            old.precise));
                        } else {
                            long start = transcriptSegments.isEmpty() ? 0L
                                    : transcriptSegments.get(transcriptSegments.size() - 1).endMs;
                            transcriptSegments.add(new TranscriptSegments.Segment(
                                    start, start + 3000L, line, false));
                        }
                        lineIndex++;
                    }
                    if (lineIndex < transcriptSegments.size()) {
                        // 行数减少时把剩余句子合并到最后一个保留的句子里，避免丢字
                        TranscriptSegments.Segment last = transcriptSegments.get(Math.max(0, lineIndex - 1));
                        StringBuilder rest = new StringBuilder(last.text);
                        for (int i = Math.max(1, lineIndex); i < transcriptSegments.size(); i++) {
                            rest.append('\n').append(transcriptSegments.get(i).text);
                        }
                        transcriptSegments.subList(Math.max(1, lineIndex), transcriptSegments.size()).clear();
                        transcriptSegments.set(Math.max(0, lineIndex - 1),
                                new TranscriptSegments.Segment(last.startMs, last.endMs,
                                        rest.toString(), last.precise));
                    }
                    persistTranscriptSegments();
                    renderTranscriptCards();
                    showResummarizePrompt();
                })
                .show();
    }

    private void bindProcess() {
        if (llProcessList == null) {
            return;
        }
        llProcessList.removeAllViews();
        List<Highlight> sorted = new ArrayList<>(processItems);
        java.util.Collections.sort(sorted, (a, b) -> Long.compare(a.getTimeMs(), b.getTimeMs()));
        String photoLabel = getString(R.string.record_photo_label);
        int index = 0;
        for (Highlight item : sorted) {
            if (item == null) {
                continue;
            }
            String content = item.getContent() == null ? "" : item.getContent().trim();
            String type = item.getType() == null ? "" : item.getType().trim();
            boolean isPhoto = photoLabel.equals(type)
                    || getString(R.string.home_quick_photo).equals(type);
            if (isPhoto && content.isEmpty()) {
                continue;
            }
            llProcessList.addView(buildProcessItem(item, content, isPhoto, index));
            index++;
        }
        boolean empty = index == 0;
        tvProcessEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
        llProcessList.setVisibility(empty ? View.GONE : View.VISIBLE);
    }

    private View buildProcessItem(Highlight item, String content, boolean isPhoto, int index) {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rootLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rootLp.topMargin = index == 0 ? dp(2) : dp(18);
        root.setLayoutParams(rootLp);

        TextView timeChip = new TextView(this);
        timeChip.setText(getString(R.string.note_orig_time_chip_fmt, formatPlayerClock(item.getTimeMs())));
        timeChip.setTextColor(getColor(R.color.text_secondary));
        timeChip.setTextSize(12f);
        timeChip.setGravity(Gravity.CENTER_VERTICAL);
        timeChip.setBackgroundResource(R.drawable.bg_pill);
        timeChip.setPadding(dp(10), dp(5), dp(10), dp(5));
        timeChip.setIncludeFontPadding(false);
        timeChip.setOnClickListener(v -> {
            if (audioFiles.isEmpty()) {
                return;
            }
            segmentStopAtMs = -1L;
            seekNoteTo(Math.max(0L, item.getTimeMs()));
            if (!notePlaying) {
                toggleNotePlayback();
            }
        });
        root.addView(timeChip, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (isPhoto) {
            File photoFile = new File(content);
            if (photoFile.isFile()) {
                ImageView photo = new ImageView(this);
                photo.setAdjustViewBounds(true);
                photo.setScaleType(ImageView.ScaleType.FIT_CENTER);
                photo.setContentDescription(getString(R.string.note_orig_process_photo));
                photo.setBackgroundResource(R.drawable.bg_card_small);
                photo.setClipToOutline(true);
                photo.setTag(content);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.topMargin = dp(8);
                root.addView(photo, lp);
                AppExecutors.get().io(() -> {
                    final Bitmap bitmap = decodeProcessBitmap(content, 1600);
                    AppExecutors.get().main(() -> {
                        if (isFinishing() || isDestroyed() || bitmap == null) {
                            return;
                        }
                        if (!content.equals(photo.getTag())) {
                            return;
                        }
                        applyProcessPhoto(photo, bitmap);
                        photo.setOnClickListener(v -> showPhotoPreview(bitmap));
                    });
                });
            } else {
                TextView missing = new TextView(this);
                missing.setText(R.string.note_orig_process_photo_missing);
                missing.setTextColor(getColor(R.color.text_secondary));
                missing.setTextSize(13f);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.topMargin = dp(8);
                root.addView(missing, lp);
            }
        } else {
            TextView text = new TextView(this);
            text.setText(content.isEmpty() ? "—" : content);
            text.setTextColor(getColor(R.color.text_primary));
            text.setTextSize(15f);
            text.setLineSpacing(dp(3), 1f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(8);
            root.addView(text, lp);
        }
        return root;
    }

    private Bitmap decodeProcessBitmap(String path, int maxDim) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, bounds);
            int width = bounds.outWidth;
            int height = bounds.outHeight;
            if (width <= 0 || height <= 0) {
                return null;
            }
            int sample = 1;
            while (Math.max(width / sample, height / sample) > maxDim) {
                sample *= 2;
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            return BitmapFactory.decodeFile(path, options);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 按原始宽高比等比缩小到列表允许的最大尺寸，避免图片被拉伸或裁切变形。 */
    private void applyProcessPhoto(ImageView photo, Bitmap bitmap) {
        int maxWidth = Math.min(dp(220),
                Math.max(dp(80), getResources().getDisplayMetrics().widthPixels - dp(64)));
        int maxHeight = dp(260);
        int bw = Math.max(1, bitmap.getWidth());
        int bh = Math.max(1, bitmap.getHeight());
        float scale = Math.min((float) maxWidth / bw, (float) maxHeight / bh);
        int width = Math.max(1, Math.round(bw * scale));
        int height = Math.max(1, Math.round(bh * scale));
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) photo.getLayoutParams();
        if (lp == null) {
            lp = new LinearLayout.LayoutParams(width, height);
        } else {
            lp.width = width;
            lp.height = height;
        }
        photo.setLayoutParams(lp);
        photo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        photo.setImageBitmap(bitmap);
    }

    private void showPhotoPreview(Bitmap bitmap) {
        Dialog dialog = new Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        FrameLayout container = new FrameLayout(this);
        container.setBackgroundColor(0xFF000000);
        ZoomImageView zoomView = new ZoomImageView(this);
        zoomView.setImageBitmap(bitmap);
        container.addView(zoomView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        TextView hint = new TextView(this);
        hint.setText("双指缩放 · 单击关闭");
        hint.setTextColor(0xCCFFFFFF);
        hint.setTextSize(13f);
        hint.setPadding(dp(10), dp(5), dp(10), dp(5));
        FrameLayout.LayoutParams hintLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        hintLp.bottomMargin = dp(36);
        container.addView(hint, hintLp);
        dialog.setContentView(container);
        zoomView.setOnClickListener(v -> dialog.dismiss());
        dialog.show();
    }

    /** 大图预览控件：双指缩放、放大后拖动，始终等比显示不拉伸。 */
    private static class ZoomImageView extends AppCompatImageView {

        private final Matrix zoomMatrix = new Matrix();
        private final ScaleGestureDetector scaleDetector;
        private float scale = 1f;
        private float lastX;
        private float lastY;
        private boolean dragging;

        ZoomImageView(Context context) {
            super(context);
            setScaleType(ScaleType.MATRIX);
            scaleDetector = new ScaleGestureDetector(context,
                    new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                        @Override
                        public boolean onScaleBegin(ScaleGestureDetector detector) {
                            dragging = true;
                            return true;
                        }

                        @Override
                        public boolean onScale(ScaleGestureDetector detector) {
                            float factor = detector.getScaleFactor();
                            float next = Math.max(1f, Math.min(4f, scale * factor));
                            factor = next / scale;
                            if (factor == 1f) {
                                return true;
                            }
                            scale = next;
                            zoomMatrix.postScale(factor, factor,
                                    detector.getFocusX(), detector.getFocusY());
                            clampMatrix();
                            setImageMatrix(zoomMatrix);
                            return true;
                        }
                    });
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            fitCenter(w, h);
        }

        private void fitCenter(int viewWidth, int viewHeight) {
            Drawable drawable = getDrawable();
            if (drawable == null || viewWidth <= 0 || viewHeight <= 0) {
                return;
            }
            float bw = drawable.getIntrinsicWidth();
            float bh = drawable.getIntrinsicHeight();
            if (bw <= 0 || bh <= 0) {
                return;
            }
            float fit = Math.min(viewWidth / bw, viewHeight / bh);
            zoomMatrix.reset();
            zoomMatrix.postScale(fit, fit);
            zoomMatrix.postTranslate((viewWidth - bw * fit) / 2f, (viewHeight - bh * fit) / 2f);
            scale = 1f;
            setImageMatrix(zoomMatrix);
        }

        private void clampMatrix() {
            Drawable drawable = getDrawable();
            if (drawable == null) {
                return;
            }
            RectF rect = new RectF(0, 0, drawable.getIntrinsicWidth(),
                    drawable.getIntrinsicHeight());
            zoomMatrix.mapRect(rect);
            int viewWidth = getWidth();
            int viewHeight = getHeight();
            float dx;
            if (rect.width() <= viewWidth) {
                dx = (viewWidth - rect.width()) / 2f - rect.left;
            } else if (rect.left > 0) {
                dx = -rect.left;
            } else if (rect.right < viewWidth) {
                dx = viewWidth - rect.right;
            } else {
                dx = 0;
            }
            float dy;
            if (rect.height() <= viewHeight) {
                dy = (viewHeight - rect.height()) / 2f - rect.top;
            } else if (rect.top > 0) {
                dy = -rect.top;
            } else if (rect.bottom < viewHeight) {
                dy = viewHeight - rect.bottom;
            } else {
                dy = 0;
            }
            zoomMatrix.postTranslate(dx, dy);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            scaleDetector.onTouchEvent(event);
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    lastX = event.getX();
                    lastY = event.getY();
                    dragging = false;
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (!scaleDetector.isInProgress() && event.getPointerCount() == 1) {
                        float dx = event.getX() - lastX;
                        float dy = event.getY() - lastY;
                        if (Math.abs(dx) > 2f || Math.abs(dy) > 2f) {
                            dragging = true;
                        }
                        if (scale > 1f) {
                            zoomMatrix.postTranslate(dx, dy);
                            clampMatrix();
                            setImageMatrix(zoomMatrix);
                        }
                        lastX = event.getX();
                        lastY = event.getY();
                    }
                    break;
                case MotionEvent.ACTION_UP:
                    if (!dragging) {
                        performClick();
                    }
                    break;
                default:
                    break;
            }
            return true;
        }

        @Override
        public boolean performClick() {
            super.performClick();
            return true;
        }
    }

    private void playTranscriptSegment(TranscriptSegments.Segment segment, int position) {
        if (audioFiles.isEmpty()) {
            return;
        }
        if (playingSegmentPosition == position && notePlaying) {
            pauseNotePlayback();
            updateNotePlayerUi(noteCompletedMs);
            return;
        }
        long start = Math.max(0L, Math.min(noteTotalMs, segment.startMs));
        long end = Math.max(start, Math.min(noteTotalMs, segment.endMs));
        if (!segment.precise && end > start) {
            //旧数据或估算句末留一点收音余量，避免尾音被提前掐掉
            end = Math.min(noteTotalMs, end + 250L);
        }
        playingSegmentPosition = position;
        segmentStopAtMs = end > start ? end : -1L;
        notePlaying = true;
        btnNotePlay.setImageResource(R.drawable.ic_pause);
        seekNoteTo(start);
        updateTranscriptPlayIcons();
        noteHandler.removeCallbacks(noteProgressRunnable);
        noteHandler.post(noteProgressRunnable);
    }

    private void updateTranscriptPlayIcons() {
        if (llTranscriptSegments == null) {
            return;
        }
        for (int i = 0; i < llTranscriptSegments.getChildCount(); i++) {
            View child = llTranscriptSegments.getChildAt(i);
            ImageView ivPlay = child.findViewById(R.id.iv_seg_play);
            if (ivPlay != null) {
                boolean active = i == playingSegmentPosition && notePlaying;
                ivPlay.setImageResource(active ? R.drawable.ic_pause : R.drawable.ic_play_tri);
            }
        }
    }

    private void bindProcessingState() {
        if (lecture == null || !lecture.isProcessing()) {
            containerAnalyzing.setVisibility(View.GONE);
            return;
        }
        String status = lecture.getStatus();
        if (LectureRepository.STATUS_UPLOADING.equals(status)) {
            tvAnalyzingTitle.setText(R.string.note_analyzing_uploading_title);
            tvAnalyzingDesc.setText(R.string.note_analyzing_uploading_desc);
        } else if (LectureRepository.STATUS_SUMMARIZING.equals(status)) {
            tvAnalyzingTitle.setText(R.string.note_analyzing_summarizing_title);
            tvAnalyzingDesc.setText(R.string.note_analyzing_summarizing_desc);
        } else {
            tvAnalyzingTitle.setText(R.string.note_analyzing_transcribing_title);
            tvAnalyzingDesc.setText(R.string.note_analyzing_transcribing_desc);
        }
        containerAnalyzing.setVisibility(View.VISIBLE);
    }

    private void scheduleLecturePollIfNeeded() {
        if (lecture != null && lecture.isProcessing() && noteActivityResumed && !lecturePollScheduled) {
            lecturePollScheduled = true;
            noteHandler.postDelayed(lecturePollRunnable, LECTURE_POLL_MS);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        noteActivityResumed = true;
        LectureProcessingManager.getInstance(this).resumePending();
        scheduleLecturePollIfNeeded();
    }

    private void bindNoteAudioPlayer() {
        if (notePlaying) {
            pauseNotePlayback();
        }
        playingSegmentPosition = -1;
        updateTranscriptPlayIcons();
        releaseNotePlayer();
        audioFiles.clear();
        noteTotalMs = 0L;
        noteCompletedMs = 0L;
        noteChunkIndex = 0;
        String dirPath = lecture == null ? null : lecture.getAttachmentPath();
        if (!TextUtils.isEmpty(dirPath)) {
            File dir = new File(dirPath);
            File[] files = dir.isDirectory() ? dir.listFiles() : null;
            if (files != null) {
                java.util.Arrays.sort(files, (a, b) -> a.getName().compareTo(b.getName()));
                for (File file : files) {
                    String name = file.getName().toLowerCase(Locale.ROOT);
                    if (file.isFile() && (name.endsWith(".wav") || name.endsWith(".m4a")
                            || name.endsWith(".mp3"))) {
                        audioFiles.add(file);
                    }
                }
            }
        }
        if (audioFiles.isEmpty()) {
            playerCard.setVisibility(View.GONE);
            return;
        }
        playerCard.setVisibility(View.VISIBLE);
        noteTotalMs = Math.max(1000L, lecture.getDurationMs());
        noteHandler.post(() -> {
            try {
                MediaPlayer probe = new MediaPlayer();
                probe.setDataSource(audioFiles.get(0).getAbsolutePath());
                probe.prepare();
                int firstDuration = probe.getDuration();
                probe.release();
                long total = firstDuration;
                for (int i = 1; i < audioFiles.size(); i++) {
                    MediaPlayer p = new MediaPlayer();
                    p.setDataSource(audioFiles.get(i).getAbsolutePath());
                    p.prepare();
                    total += p.getDuration();
                    p.release();
                }
                noteTotalMs = Math.max(1000L, total);
                updateNotePlayerUi(0L);
            } catch (Exception ignored) {
                updateNotePlayerUi(0L);
            }
        });
    }

    private void toggleNotePlayback() {
        if (audioFiles.isEmpty()) {
            return;
        }
        if (notePlaying) {
            pauseNotePlayback();
        } else {
            segmentStopAtMs = -1L;
            playingSegmentPosition = -1;
            notePlaying = true;
            updateTranscriptPlayIcons();
            btnNotePlay.setImageResource(R.drawable.ic_pause);
            if (notePlayer != null) {
                notePlayer.start();
            } else {
                playNoteChunk(noteChunkIndex);
            }
            noteHandler.removeCallbacks(noteProgressRunnable);
            noteHandler.post(noteProgressRunnable);
        }
    }

    private void pauseNotePlayback() {
        notePlaying = false;
        segmentStopAtMs = -1L;
        playingSegmentPosition = -1;
        noteHandler.removeCallbacks(noteProgressRunnable);
        if (notePlayer != null) {
            try {
                if (notePlayer.isPlaying()) {
                    notePlayer.pause();
                    noteCompletedMs = noteOffsetOfCurrent() + notePlayer.getCurrentPosition();
                }
            } catch (IllegalStateException ignored) {
            }
        }
        btnNotePlay.setImageResource(R.drawable.ic_play);
        updateTranscriptPlayIcons();
    }

    private void playNoteChunk(int index) {
        if (index < 0 || index >= audioFiles.size()) {
            finishNotePlayback();
            return;
        }
        releaseNotePlayer();
        noteChunkIndex = index;
        try {
            MediaPlayer player = new MediaPlayer();
            player.setDataSource(audioFiles.get(index).getAbsolutePath());
            player.prepare();
            player.setOnCompletionListener(mp -> {
                if (noteChunkIndex + 1 < audioFiles.size()) {
                    noteCompletedMs += noteChunkDuration(noteChunkIndex);
                    playNoteChunk(noteChunkIndex + 1);
                } else {
                    finishNotePlayback();
                }
            });
            player.setOnErrorListener((mp, what, extra) -> {
                finishNotePlayback();
                return true;
            });
            notePlayer = player;
            noteCompletedMs = noteOffsetOfChunk(index);
            if (notePlaying) {
                player.start();
            }
        } catch (Exception e) {
            finishNotePlayback();
        }
    }

    private void finishNotePlayback() {
        notePlaying = false;
        segmentStopAtMs = -1L;
        playingSegmentPosition = -1;
        noteHandler.removeCallbacks(noteProgressRunnable);
        releaseNotePlayer();
        noteCompletedMs = noteTotalMs;
        btnNotePlay.setImageResource(R.drawable.ic_play);
        updateTranscriptPlayIcons();
        updateNotePlayerUi(noteTotalMs);
    }

    private void releaseNotePlayer() {
        if (notePlayer != null) {
            try {
                notePlayer.reset();
                notePlayer.release();
            } catch (RuntimeException ignored) {
            }
            notePlayer = null;
        }
    }

    private long noteOffsetOfCurrent() {
        return noteOffsetOfChunk(noteChunkIndex);
    }

    private long noteOffsetOfChunk(int index) {
        long offset = 0L;
        for (int i = 0; i < index && i < audioFiles.size(); i++) {
            offset += noteChunkDuration(i);
        }
        return offset;
    }

    private long noteChunkDuration(int index) {
        try {
            MediaPlayer p = new MediaPlayer();
            p.setDataSource(audioFiles.get(index).getAbsolutePath());
            p.prepare();
            int d = p.getDuration();
            p.release();
            return Math.max(0, d);
        } catch (Exception e) {
            return 0L;
        }
    }

    private void seekNoteTo(long targetMs) {
        long target = Math.max(0L, Math.min(noteTotalMs, targetMs));
        boolean wasPlaying = notePlaying;
        releaseNotePlayer();
        long acc = 0L;
        int index = 0;
        long offset = target;
        for (int i = 0; i < audioFiles.size(); i++) {
            long d = noteChunkDuration(i);
            if (target < acc + d || i == audioFiles.size() - 1) {
                index = i;
                offset = Math.max(0L, target - acc);
                break;
            }
            acc += d;
        }
        noteChunkIndex = index;
        noteCompletedMs = acc;
        try {
            MediaPlayer player = new MediaPlayer();
            player.setDataSource(audioFiles.get(index).getAbsolutePath());
            player.prepare();
            player.seekTo((int) offset);
            player.setOnCompletionListener(mp -> {
                if (noteChunkIndex + 1 < audioFiles.size()) {
                    noteCompletedMs += noteChunkDuration(noteChunkIndex);
                    playNoteChunk(noteChunkIndex + 1);
                } else {
                    finishNotePlayback();
                }
            });
            player.setOnErrorListener((mp, what, extra) -> {
                finishNotePlayback();
                return true;
            });
            notePlayer = player;
            if (wasPlaying) {
                player.start();
            }
        } catch (Exception ignored) {
            finishNotePlayback();
        }
        updateNotePlayerUi(target);
    }

    private void updateNotePlayerUi(long currentMs) {
        long current = Math.max(0L, Math.min(noteTotalMs, currentMs));
        if (seekNoteBar != null && !noteSeeking) {
            seekNoteBar.setProgress(noteTotalMs <= 0L ? 0
                    : (int) (current * 1000L / noteTotalMs));
        }
        if (tvNoteTime != null) {
            tvNoteTime.setText(formatPlayerClock(current) + " / " + formatPlayerClock(noteTotalMs));
        }
    }

    private static String formatPlayerClock(long ms) {
        long totalSeconds = Math.max(0L, ms) / 1000L;
        return String.format(Locale.CHINA, "%02d:%02d", totalSeconds / 60L, totalSeconds % 60L);
    }

    private void showMoreDialog() {
        if (lecture == null) {
            return;
        }
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_note_ops, null);
        dialog.setContentView(view);
        view.findViewById(R.id.btn_ops_close).setOnClickListener(v -> dialog.dismiss());
        view.findViewById(R.id.row_reprocess).setOnClickListener(v -> {
            dialog.dismiss();
            reprocessNote();
        });
        view.findViewById(R.id.row_export).setOnClickListener(v -> {
            dialog.dismiss();
            showExportSheet();
        });
        view.findViewById(R.id.row_angle).setOnClickListener(v -> {
            dialog.dismiss();
            openSummaryAnglePage();
        });
        view.findViewById(R.id.row_rename).setOnClickListener(v -> {
            dialog.dismiss();
            showRenameDialog();
        });
        view.findViewById(R.id.row_collection).setOnClickListener(v -> {
            dialog.dismiss();
            showCollectionDialog();
        });
        view.findViewById(R.id.row_delete).setOnClickListener(v -> {
            dialog.dismiss();
            confirmDelete();
        });
        dialog.show();
    }

    private void reprocessNote() {
        if (lecture == null) {
            return;
        }
        if (summaryGenerating) {
            Toast.makeText(this, "正在处理中，请稍候", Toast.LENGTH_SHORT).show();
            return;
        }
        regenerateSummary(SummaryAngle.byId(lecture.getSummaryAngle()).id, true);
    }

    private static final int REQ_SUMMARY_ANGLE = 4101;

    private void openSummaryAnglePage() {
        if (lecture == null) {
            return;
        }
        Intent intent = new Intent(this, SummaryAngleActivity.class);
        intent.putExtra(SummaryAngleActivity.EXTRA_LECTURE_ID, lecture.getId());
        startActivityForResult(intent, REQ_SUMMARY_ANGLE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SUMMARY_ANGLE && resultCode == RESULT_OK) {
            loadLecture();
        }
    }

    private void showAngleSheetUnused() {
        if (lecture == null) {
            return;
        }
        final String currentAngle = SummaryAngle.byId(lecture.getSummaryAngle()).id;
        float density = getResources().getDisplayMetrics().density;
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundResource(R.drawable.bg_sheet_top);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(Math.round(20 * density), Math.round(20 * density),
                Math.round(20 * density), Math.round(28 * density));

        TextView title = new TextView(this);
        title.setText("选择总结场景");
        title.setTextColor(getColor(R.color.text_primary));
        title.setTextSize(18f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("同一份原文，按不同学习场景重新生成笔记");
        subtitle.setTextColor(getColor(R.color.text_secondary));
        subtitle.setTextSize(13f);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = Math.round(6 * density);
        subLp.bottomMargin = Math.round(14 * density);
        root.addView(subtitle, subLp);

        for (SummaryAngle angle : SummaryAngle.PICKABLE) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.bg_card_small);
            card.setPadding(Math.round(16 * density), Math.round(14 * density),
                    Math.round(16 * density), Math.round(14 * density));
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cardLp.bottomMargin = Math.round(10 * density);
            card.setLayoutParams(cardLp);
            card.setClickable(true);

            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            TextView name = new TextView(this);
            name.setText(angle.name);
            name.setTextColor(getColor(R.color.text_primary));
            name.setTextSize(16f);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            head.addView(name);

            TextView stage = new TextView(this);
            stage.setText(angle.stage);
            stage.setTextColor(getColor(R.color.text_secondary));
            stage.setTextSize(11f);
            stage.setBackgroundResource(R.drawable.bg_pill_gray);
            stage.setPadding(Math.round(8 * density), Math.round(2 * density),
                    Math.round(8 * density), Math.round(2 * density));
            LinearLayout.LayoutParams stageLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            stageLp.leftMargin = Math.round(8 * density);
            head.addView(stage, stageLp);
            if (angle.id.equals(currentAngle)) {
                TextView current = new TextView(this);
                current.setText("当前");
                current.setTextColor(getColor(R.color.primary_dark));
                current.setTextSize(11f);
                current.setTypeface(Typeface.DEFAULT_BOLD);
                LinearLayout.LayoutParams curLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                curLp.leftMargin = Math.round(8 * density);
                head.addView(current, curLp);
            }
            card.addView(head);

            TextView desc = new TextView(this);
            desc.setText(angle.description);
            desc.setTextColor(getColor(R.color.text_secondary));
            desc.setTextSize(13f);
            desc.setLineSpacing(Math.round(3 * density), 1f);
            LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            descLp.topMargin = Math.round(6 * density);
            card.addView(desc, descLp);

            TextView tags = new TextView(this);
            StringBuilder tagText = new StringBuilder();
            for (String tag : angle.tags) {
                if (tagText.length() > 0) {
                    tagText.append("   ");
                }
                tagText.append("#").append(tag);
            }
            tags.setText(tagText.toString());
            tags.setTextColor(getColor(R.color.primary_dark));
            tags.setTextSize(12f);
            LinearLayout.LayoutParams tagsLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tagsLp.topMargin = Math.round(6 * density);
            card.addView(tags, tagsLp);

            card.setOnClickListener(v -> {
                if (angle.id.equals(currentAngle) && !summaryGenerating) {
                    dialog.dismiss();
                    Toast.makeText(this, "当前已是 " + angle.name + " 场景", Toast.LENGTH_SHORT).show();
                    return;
                }
                dialog.dismiss();
                regenerateSummary(angle.id);
            });
            root.addView(card);
        }

        scroll.addView(root);
        dialog.setContentView(scroll);
        dialog.show();
    }

    private void regenerateSummary(String angleId) {
        regenerateSummary(angleId, false);
    }

    private void regenerateSummary(String angleId, boolean reprocess) {
        if (lecture == null) {
            return;
        }
        final SummaryAngle angle = SummaryAngle.byId(angleId);
        String source = TextUtils.isEmpty(lecture.getDocumentText())
                ? lecture.getTranscript() : lecture.getDocumentText();
        if (TextUtils.isEmpty(source) || source.trim().isEmpty()) {
            Toast.makeText(this, reprocess ? "没有可用于重新处理的原文" : "没有可用于重新总结的原文",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        summaryGenerating = true;
        Toast.makeText(this, reprocess ? "正在重新处理笔记…"
                : "正在按 " + angle.name + " 重新生成…", Toast.LENGTH_SHORT).show();
        final long targetId = lecture.getId();
        String random = UUID.randomUUID().toString().replace("-", "");
        String uid = "regen_" + random.substring(0, 22);
        CreateJobRequest request = CreateJobRequest.forText(
                "regen-" + random.substring(0, 22), uid, source, angle.id);
        ApiClient.getInstance(this).createJob(request, new ApiCallback<JobData>() {
            @Override
            public void onSuccess(JobData data) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                jobPoller.start(data.getId(), new JobPoller.Listener() {
                    @Override
                    public void onJobUpdate(JobData job) {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        if ("DONE".equals(job.getStatus()) && job.isResultAvailable()) {
                            ApiClient.getInstance(NoteActivity.this).getJobResult(job.getId(),
                                    new ApiCallback<JobResultData>() {
                                        @Override
                                        public void onSuccess(JobResultData result) {
                                            if (result == null || result.getResult() == null) {
                                                onDocSummaryFailed("没有返回有效结果");
                                                return;
                                            }
                                            AppExecutors.get().io(() -> {
                                                repository.applyJobResultToLecture(result, targetId, angle.id);
                                                AppExecutors.get().main(() -> {
                                                    summaryGenerating = false;
                                                    if (isFinishing() || isDestroyed()) {
                                                        return;
                                                    }
                                                    Toast.makeText(NoteActivity.this,
                                                            reprocess ? "重新处理完成"
                                                                    : "已切换为 " + angle.name + " 场景",
                                                            Toast.LENGTH_SHORT).show();
                                                    loadLecture();
                                                    ApiClient.getInstance(NoteActivity.this).ackJob(
                                                            job.getId(), System.currentTimeMillis(),
                                                            new ApiCallback<JsonElement>() {
                                                                @Override
                                                                public void onSuccess(JsonElement r) {
                                                                }

                                                                @Override
                                                                public void onError(ApiException e) {
                                                                }
                                                            });
                                                });
                                            });
                                        }

                                        @Override
                                        public void onError(ApiException error) {
                                            summaryGenerating = false;
                                            Toast.makeText(NoteActivity.this,
                                                    "获取总结失败：" + error.getMessage(),
                                                    Toast.LENGTH_LONG).show();
                                        }
                                    });
                        } else if ("FAILED".equals(job.getStatus())) {
                            summaryGenerating = false;
                            Toast.makeText(NoteActivity.this,
                                    (reprocess ? "重新处理失败：" : "重新总结失败：")
                                            + (job.getFailMessage() == null
                                            ? "未知错误" : job.getFailMessage()),
                                    Toast.LENGTH_LONG).show();
                        }
                    }

                    @Override
                    public void onPollError(String message, boolean finalFailure) {
                        if (finalFailure) {
                            summaryGenerating = false;
                            Toast.makeText(NoteActivity.this,
                                    (reprocess ? "重新处理失败：" : "重新总结失败：") + message,
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }

            @Override
            public void onError(ApiException error) {
                summaryGenerating = false;
                Toast.makeText(NoteActivity.this,
                        "创建任务失败：" + error.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    private void showRenameDialog() {
        if (lecture == null) {
            return;
        }
        EditText input = new EditText(this);
        input.setText(lecture.getTitle());
        input.setSingleLine(true);
        input.setSelection(input.getText().length());
        int padding = Math.round(20 * getResources().getDisplayMetrics().density);
        input.setPadding(padding, padding / 2, padding, padding / 2);
        new AlertDialog.Builder(this)
                .setTitle(R.string.note_edit_title)
                .setView(input)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) {
                        Toast.makeText(this, R.string.note_title_empty, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    long id = lecture.getId();
                    AppExecutors.get().io(() -> {
                        repository.updateTitle(id, name);
                        AppExecutors.get().main(() -> {
                            if (isFinishing() || isDestroyed()) {
                                return;
                            }
                            if (lecture != null) {
                                lecture.setTitle(name);
                                tvTitle.setText(name);
                            }
                            Toast.makeText(this, R.string.note_title_renamed, Toast.LENGTH_SHORT).show();
                        });
                    });
                })
                .show();
    }

    private void showExportSheet() {
        if (lecture == null) {
            return;
        }
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_export_options, null);
        dialog.setContentView(view);
        view.findViewById(R.id.option_markdown).setOnClickListener(v -> {
            dialog.dismiss();
            exportText(true);
        });
        view.findViewById(R.id.option_plain).setOnClickListener(v -> {
            dialog.dismiss();
            exportText(false);
        });
        view.findViewById(R.id.option_package).setOnClickListener(v -> {
            dialog.dismiss();
            exportPackage();
        });
        dialog.show();
    }

    private void exportText(boolean markdown) {
        final Lecture current = lecture;
        AppExecutors.get().io(() -> {
            try {
                File dir = new File(getExternalFilesDir(null), "exports");
                if (!dir.exists() && !dir.mkdirs()) {
                    throw new java.io.IOException("无法创建导出目录");
                }
                String base = safeFileName(current.getTitle());
                File out = new File(dir, base + (markdown ? ".md" : ".txt"));
                String content = buildExportText(current, markdown);
                try (FileOutputStream fos = new FileOutputStream(out)) {
                    fos.write(content.getBytes(StandardCharsets.UTF_8));
                }
                AppExecutors.get().main(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    showExportSuccess(out, markdown ? "text/markdown" : "text/plain");
                });
            } catch (Exception e) {
                String message = e.getMessage() == null ? "未知错误" : e.getMessage();
                AppExecutors.get().main(() -> Toast.makeText(this,
                        getString(R.string.note_export_failed, message), Toast.LENGTH_LONG).show());
            }
        });
    }

    private void showExportSuccess(File out, String mimeType) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.note_export_success_title)
                .setMessage(getString(R.string.note_export_ok, out.getAbsolutePath()))
                .setPositiveButton(R.string.note_share_now, (dialog, which) -> shareFile(out, mimeType))
                .setNegativeButton(R.string.note_export_save_only, null)
                .show();
    }

    private void shareFile(File file, String mimeType) {
        try {
            Uri uri = FileProvider.getUriForFile(
                    this,
                    getPackageName() + ".fileprovider",
                    file
            );
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType(mimeType);
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.putExtra(Intent.EXTRA_SUBJECT, lecture == null ? "" : safe(lecture.getTitle()));
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent chooser = Intent.createChooser(send, getString(R.string.note_share_chooser));
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(chooser);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, getString(R.string.note_share_failed, "没有可用的分享应用"),
                    Toast.LENGTH_LONG).show();
        } catch (RuntimeException e) {
            String message = e.getMessage() == null ? "未知错误" : e.getMessage();
            Toast.makeText(this, getString(R.string.note_share_failed, message),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void exportPackage() {
        final Lecture current = lecture;
        AppExecutors.get().io(() -> {
            try {
                File out = NotePackageManager.exportPackage(this, current.getId());
                AppExecutors.get().main(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    showExportSuccess(out, "application/octet-stream");
                });
            } catch (Exception e) {
                String message = e.getMessage() == null ? "未知错误" : e.getMessage();
                AppExecutors.get().main(() -> Toast.makeText(this,
                        getString(R.string.note_package_export_failed, message), Toast.LENGTH_LONG).show());
            }
        });
    }

    private String buildExportText(Lecture note, boolean markdown) {
        StringBuilder sb = new StringBuilder();
        if (markdown) {
            sb.append("# ").append(note.getTitle()).append("\n\n");
        } else {
            sb.append(note.getTitle()).append("\n\n");
        }
        appendSection(sb, "摘要", note.getSummary(), markdown);
        appendSection(sb, "关键词", safe(note.getKeywords()).replace('\n', '、'), markdown);
        appendSection(sb, "关键要点", note.getKeyPoints(), markdown);
        appendSection(sb, "待办事项", note.getActionItems(), markdown);
        appendSection(sb, "原文", TextUtils.isEmpty(note.getDocumentText())
                ? note.getTranscript() : note.getDocumentText(), markdown);
        return sb.toString().trim();
    }

    private void appendSection(StringBuilder sb, String title, String body, boolean markdown) {
        if (body == null || body.trim().isEmpty()) {
            return;
        }
        sb.append(markdown ? "## " + title + "\n\n" : "【" + title + "】\n");
        sb.append(body.trim()).append("\n\n");
    }

    private String safeFileName(String title) {
        String base = title == null || title.trim().isEmpty() ? "笔记" : title.trim();
        String cleaned = base.replaceAll("[\\\\/:*?\"<>|]", "_");
        return cleaned.length() > 40 ? cleaned.substring(0, 40) : cleaned;
    }

    private void generateDocSummary() {
        if (lecture == null || summaryGenerating) {
            return;
        }
        String docText = lecture.getDocumentText();
        if (TextUtils.isEmpty(docText) || docText.trim().isEmpty()) {
            return;
        }
        summaryGenerating = true;
        btnDocSummary.setEnabled(false);
        btnDocSummary.setText(R.string.note_summary_generating_hint);
        String random = UUID.randomUUID().toString().replace("-", "");
        String uid = "doc_" + random.substring(0, 24);
        CreateJobRequest request = CreateJobRequest.forText(
                "docsum-" + random.substring(0, 24), uid, docText, "general");
        ApiClient.getInstance(this).createJob(request, new ApiCallback<JobData>() {
            @Override
            public void onSuccess(JobData data) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                pollDocJob(data.getId());
            }

            @Override
            public void onError(ApiException error) {
                onDocSummaryFailed(error == null ? "创建任务失败" : error.getMessage());
            }
        });
    }

    private void pollDocJob(String jobId) {
        jobPoller.start(jobId, new JobPoller.Listener() {
            @Override
            public void onJobUpdate(JobData job) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if ("DONE".equals(job.getStatus())) {
                    if (job.isResultAvailable()) {
                        fetchDocSummary(jobId);
                    } else {
                        onDocSummaryFailed("任务完成但没有返回结果");
                    }
                } else if ("FAILED".equals(job.getStatus())) {
                    onDocSummaryFailed(job.getFailMessage() == null
                            ? "AI 总结失败" : job.getFailMessage());
                } else if ("CANCELED".equals(job.getStatus())) {
                    onDocSummaryFailed("任务已取消");
                }
            }

            @Override
            public void onPollError(String message, boolean finalFailure) {
                if (finalFailure && !isFinishing()) {
                    onDocSummaryFailed(message);
                }
            }
        });
    }

    private void fetchDocSummary(String jobId) {
        ApiClient.getInstance(this).getJobResult(jobId, new ApiCallback<JobResultData>() {
            @Override
            public void onSuccess(JobResultData data) {
                if (data == null || data.getResult() == null) {
                    onDocSummaryFailed("服务端没有返回有效结果");
                    return;
                }
                long id = lectureId;
                AppExecutors.get().io(() -> {
                    repository.applyJobResultToLecture(data, id);
                    AppExecutors.get().main(() -> {
                        summaryGenerating = false;
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        Toast.makeText(NoteActivity.this,
                                R.string.note_summary_done_toast, Toast.LENGTH_SHORT).show();
                        loadLecture();
                        ApiClient.getInstance(NoteActivity.this).ackJob(jobId,
                                System.currentTimeMillis(), new ApiCallback<JsonElement>() {
                                    @Override
                                    public void onSuccess(JsonElement result) {
                                    }

                                    @Override
                                    public void onError(ApiException error) {
                                    }
                                });
                    });
                });
            }

            @Override
            public void onError(ApiException error) {
                onDocSummaryFailed(error == null ? "获取结果失败" : error.getMessage());
            }
        });
    }

    private void onDocSummaryFailed(String message) {
        summaryGenerating = false;
        if (isFinishing() || isDestroyed()) {
            return;
        }
        if (btnDocSummary != null) {
            btnDocSummary.setEnabled(true);
            btnDocSummary.setText(R.string.note_doc_ai_summary);
        }
        Toast.makeText(this, getString(R.string.note_summary_failed_title) + "：" + message,
                Toast.LENGTH_LONG).show();
    }

    private void confirmDelete() {
        if (lecture == null) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.note_delete_title)
                .setMessage(R.string.note_delete_message)
                .setNegativeButton(R.string.note_delete_cancel, null)
                .setPositiveButton(R.string.note_delete_confirm, (dialog, which) -> {
                    long id = lecture.getId();
                    AppExecutors.get().io(() -> {
                        repository.deleteLecture(id);
                        AppExecutors.get().main(() -> {
                            if (isFinishing() || isDestroyed()) {
                                return;
                            }
                            Toast.makeText(this, R.string.note_deleted, Toast.LENGTH_SHORT).show();
                            finish();
                        });
                    });
                })
                .show();
    }

    private void loadHighlights() {
        if (lecture == null) {
            return;
        }
        long id = lecture.getId();
        AppExecutors.get().io(() -> {
            List<Highlight> highlights = repository.listHighlights(id);
            AppExecutors.get().main(() -> {
                if (isFinishing() || isDestroyed() || lecture == null || lecture.getId() != id) {
                    return;
                }
                processItems.clear();
                processItems.addAll(highlights);
                if (origSubTab == 1) {
                    bindProcess();
                }
                if (highlights.isEmpty()) {
                    tvHighlights.setText(R.string.note_highlight_empty);
                    return;
                }
                StringBuilder builder = new StringBuilder();
                for (Highlight highlight : highlights) {
                    if (builder.length() > 0) {
                        builder.append('\n');
                    }
                    builder.append("• ");
                    if (highlight.getTimeMs() > 0) {
                        builder.append(formatDuration(highlight.getTimeMs())).append("  ");
                    }
                    String type = highlight.getType();
                    if (getString(R.string.home_quick_photo).equals(type)) {
                        builder.append(getString(R.string.note_highlight_photo));
                    } else if (getString(R.string.record_highlight_label).equals(type)
                            || type == null || type.isEmpty()) {
                        builder.append(getString(R.string.record_highlight_done));
                    } else {
                        builder.append(highlight.getContent());
                    }
                }
                tvHighlights.setText(builder.toString());
            });
        });
    }

    private void showAddHighlightDialog() {
        if (lecture == null) {
            return;
        }
        EditText input = new EditText(this);
        input.setHint(R.string.note_highlight_hint);
        int padding = Math.round(20 * getResources().getDisplayMetrics().density);
        input.setPadding(padding, padding / 2, padding, padding / 2);
        new AlertDialog.Builder(this)
                .setTitle(R.string.note_add_highlight)
                .setView(input)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    String content = input.getText().toString().trim();
                    if (content.isEmpty()) {
                        Toast.makeText(this, R.string.manual_text_empty, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    long id = lecture.getId();
                    AppExecutors.get().io(() -> {
                        repository.addHighlight(id, 0L, content);
                        AppExecutors.get().main(() -> {
                            if (isFinishing() || isDestroyed()) {
                                return;
                            }
                            Toast.makeText(this, R.string.note_highlight_saved, Toast.LENGTH_SHORT).show();
                            loadHighlights();
                        });
                    });
                })
                .show();
    }

    private void showCollectionDialog() {
        if (lecture == null) {
            return;
        }
        AppExecutors.get().io(() -> {
            List<Collection> collections = repository.listCollections();
            AppExecutors.get().main(() -> {
                if (isFinishing() || isDestroyed() || lecture == null) {
                    return;
                }
                List<String> names = new ArrayList<>();
                for (Collection collection : collections) {
                    names.add(collection.getName());
                }
                new AlertDialog.Builder(this)
                        .setTitle(R.string.note_change_collection)
                        .setItems(names.toArray(new String[0]), (dialog, which) ->
                                moveToCollection(collections.get(which)))
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
            });
        });
    }

    private void moveToCollection(Collection target) {
        if (lecture == null || target == null) {
            return;
        }
        long id = lecture.getId();
        AppExecutors.get().io(() -> {
            repository.setLectureCollection(id, target.getId());
            AppExecutors.get().main(() -> {
                if (isFinishing() || isDestroyed() || lecture == null) {
                    return;
                }
                lecture.setCollectionId(target.getId());
                lecture.setCollectionName(target.getName());
                Toast.makeText(this,
                        getString(R.string.note_collection_changed, target.getName()),
                        Toast.LENGTH_SHORT).show();
            });
        });
    }

    private void bindKeywordChips() {
        layoutKeywords.removeAllViews();
        List<String> keywords = parseKeywords(lecture == null ? "" : lecture.getKeywords());
        scrollKeywords.setVisibility(keywords.isEmpty() ? View.GONE : View.VISIBLE);
        for (String keyword : keywords) {
            TextView tag = new TextView(this);
            tag.setText(keyword);
            tag.setTextColor(getColor(R.color.primary_dark));
            tag.setTextSize(13f);
            tag.setBackgroundResource(R.drawable.bg_pill);
            tag.setPadding(dp(12), dp(6), dp(12), dp(6));
            tag.setClickable(false);
            tag.setFocusable(false);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(dp(8));
            tag.setLayoutParams(lp);
            layoutKeywords.addView(tag);
        }
    }

    private List<String> parseKeywords(String raw) {
        List<String> list = new ArrayList<>();
        if (TextUtils.isEmpty(raw)) {
            return list;
        }
        for (String item : raw.split("[\\n,，、;；]")) {
            String trimmed = item.trim();
            if (!trimmed.isEmpty() && !list.contains(trimmed)) {
                list.add(trimmed);
            }
        }
        return list;
    }

    private void openFlashcards() {
        if (lecture == null) {
            return;
        }
        Intent intent = new Intent(this, ReviewFlashcardActivity.class);
        intent.putExtra(ReviewFlashcardActivity.EXTRA_LECTURE_ID, lecture.getId());
        startActivity(intent);
    }

    private void sendAsk() {
        if (lecture == null) {
            return;
        }
        String question = etAskInput.getText().toString().trim();
        if (question.isEmpty()) {
            return;
        }
        etAskInput.setText("");
        addAskBubble(question, true);
        final Lecture current = lecture;
        TextView thinking = addAskBubble("小聆正在思考…", false);
        StringBuilder refContent = new StringBuilder();
        if (!TextUtils.isEmpty(current.getSummary())) {
            refContent.append("摘要：\n").append(current.getSummary()).append("\n\n");
        }
        if (!TextUtils.isEmpty(current.getKeyPoints())) {
            refContent.append("要点：\n").append(current.getKeyPoints()).append("\n\n");
        }
        String body = TextUtils.isEmpty(current.getDocumentText())
                ? current.getTranscript() : current.getDocumentText();
        if (!TextUtils.isEmpty(body)) {
            refContent.append("原文：\n").append(body);
        }
        List<String[]> refs = new ArrayList<>();
        refs.add(new String[]{current.getTitle(), refContent.toString()});
        ApiClient.getInstance(this).chat(question, refs, new ApiCallback<ChatResponse>() {
            @Override
            public void onSuccess(ChatResponse data) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                String answer = data == null || TextUtils.isEmpty(data.getAnswer())
                        ? "（没有返回内容）" : data.getAnswer();
                thinking.setText(answer);
                scrollAsk.post(() -> scrollAsk.fullScroll(ScrollView.FOCUS_DOWN));
            }

            @Override
            public void onError(ApiException error) {
                String answer = buildAnswer(current, question);
                if (!isFinishing() && !isDestroyed() && thinking != null) {
                    thinking.setText(answer);
                }
            }
        });
    }

    @Override
    protected void onPause() {
        super.onPause();
        noteActivityResumed = false;
        noteHandler.removeCallbacks(lecturePollRunnable);
        lecturePollScheduled = false;
        if (notePlaying) {
            pauseNotePlayback();
        }
    }

    protected void onDestroy() {
        if (jobPoller != null) {
            jobPoller.stop();
        }
        noteHandler.removeCallbacks(lecturePollRunnable);
        noteHandler.removeCallbacks(noteProgressRunnable);
        releaseNotePlayer();
        super.onDestroy();
    }

    private String buildAnswer(Lecture lecture, String question) {
        String transcript = safe(lecture.getTranscript());
        int hit = transcript.indexOf(question);
        if (hit >= 0) {
            int start = Math.max(0, hit - 40);
            int end = Math.min(transcript.length(), hit + question.length() + 100);
            return "原文里提到：\n" + transcript.substring(start, end).replace('\n', ' ').trim();
        }
        String summary = safe(lecture.getSummary());
        if (summary.contains(question) || isGeneralQuestion(question)) {
            StringBuilder builder = new StringBuilder(summary.isEmpty() ? "这篇笔记暂时没有总结。" : summary);
            String keyPoints = safe(lecture.getKeyPoints()).trim();
            if (!keyPoints.isEmpty()) {
                builder.append("\n\n关键要点：\n");
                int shown = 0;
                for (String line : keyPoints.split("\\n")) {
                    if (!line.trim().isEmpty()) {
                        builder.append("· ").append(line.trim()).append('\n');
                        if (++shown >= 3) {
                            break;
                        }
                    }
                }
            }
            return builder.toString().trim();
        }
        String keywords = safe(lecture.getKeywords());
        if (keywords.contains(question)) {
            return summary.isEmpty()
                    ? getString(R.string.xiaoling_no_match)
                    : summary;
        }
        return getString(R.string.xiaoling_no_match);
    }

    private boolean isGeneralQuestion(String question) {
        return question.contains("今天") || question.contains("讲了什么")
                || question.contains("总结") || question.contains("重点")
                || question.contains("内容");
    }

    private TextView addAskBubble(String text, boolean user) {
        TextView bubble = new TextView(this);
        bubble.setText(text);
        bubble.setTextSize(14);
        bubble.setLineSpacing(0f, 1.15f);
        int padH = dp(12);
        int padV = dp(9);
        bubble.setPadding(padH, padV, padH, padV);
        bubble.setBackgroundResource(user ? R.drawable.bg_ask_bubble_user : R.drawable.bg_ask_bubble_ai);
        bubble.setTextColor(getColor(user ? R.color.white : R.color.text_primary));
        bubble.setMaxWidth(Math.round(getResources().getDisplayMetrics().widthPixels * 0.78f));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(8);
        params.gravity = user ? Gravity.END : Gravity.START;
        llAskMessages.addView(bubble, params);
        scrollAsk.post(() -> scrollAsk.fullScroll(ScrollView.FOCUS_DOWN));
        return bubble;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private String placeholder(String value, int emptyRes) {
        return TextUtils.isEmpty(value) || value.trim().isEmpty()
                ? getString(emptyRes) : value.trim();
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private String formatDuration(long durationMs) {
        long totalSeconds = Math.max(0, durationMs / 1000);
        long minutes = totalSeconds / 60;
        long seconds = totalSeconds % 60;
        if (minutes >= 60) {
            return String.format(Locale.CHINA, "%d:%02d:%02d",
                    minutes / 60, minutes % 60, seconds);
        }
        return String.format(Locale.CHINA, "%02d:%02d", minutes, seconds);
    }
}
