package com.classnote.app.ui.angle;

import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.classnote.app.R;
import com.classnote.app.capability.SummaryAngle;
import com.classnote.app.capability.SummaryFormat;
import com.classnote.app.data.local.LectureRepository;
import com.classnote.app.data.remote.ApiCallback;
import com.classnote.app.data.remote.ApiClient;
import com.classnote.app.data.remote.ApiException;
import com.classnote.app.data.remote.JobPoller;
import com.classnote.app.model.CreateJobRequest;
import com.classnote.app.model.JobData;
import com.classnote.app.model.JobResultData;
import com.classnote.app.model.Lecture;
import com.classnote.app.ui.note.MarkdownRenderer;
import com.classnote.app.util.AppExecutors;
import com.classnote.app.util.InlineEntityHelper;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.UUID;

public class SummaryAngleActivity extends AppCompatActivity {

    public static final String EXTRA_LECTURE_ID = "lecture_id";

    private LectureRepository repository;
    private long lectureId;
    private Lecture lecture;
    private LinearLayout listContainer;

    private BottomSheetDialog sheetDialog;
    private SummaryAngle sheetAngle;
    private LinearLayout previewContainer;
    private ScrollView previewScroll;
    private LinearLayout loadingBox;
    private TextView tvLoading;
    private TextView btnRegenerate;
    private TextView btnApply;
    private LectureRepository.SummaryVersion previewVersion;
    private JobPoller previewPoller;
    private int previewSeq;
    private boolean previewLoading;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        repository = LectureRepository.get(this);
        lectureId = getIntent().getLongExtra(EXTRA_LECTURE_ID, -1L);
        if (lectureId <= 0L) {
            finish();
            return;
        }
        getWindow().setStatusBarColor(getColor(R.color.background));
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        setContentView(buildPage());
        reloadLecture();
    }

    private void reloadLecture() {
        AppExecutors.get().io(() -> {
            Lecture loaded = repository.getLecture(lectureId);
            AppExecutors.get().main(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (loaded == null) {
                    Toast.makeText(this, "笔记不存在或已删除", Toast.LENGTH_SHORT).show();
                    finish();
                    return;
                }
                lecture = loaded;
                renderAngleList();
            });
        });
    }

    private View buildPage() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.background));
        root.setPadding(dp(16), 0, dp(16), dp(16));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(0, dp(11), 0, dp(6));

        TextView back = new TextView(this);
        back.setText("←");
        back.setTextSize(22);
        back.setTextColor(getColor(R.color.text_primary));
        back.setPadding(0, 0, dp(12), 0);
        back.setOnClickListener(v -> finish());
        top.addView(back);

        TextView title = new TextView(this);
        title.setText(R.string.note_angle_sheet_title);
        title.setTextSize(20);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(getColor(R.color.text_primary));
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(title);
        root.addView(top);

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listContainer);
        root.addView(scroll);
        return root;
    }

    private void renderAngleList() {
        listContainer.removeAllViews();
        String currentId = SummaryAngle.byId(lecture == null ? null : lecture.getSummaryAngle()).id;
        for (String stage : SummaryAngle.STAGE_ORDER) {
            boolean hasAny = false;
            for (SummaryAngle angle : SummaryAngle.PICKABLE) {
                if (stage.equals(angle.stage)) {
                    hasAny = true;
                    break;
                }
            }
            if (!hasAny) {
                continue;
            }
            listContainer.addView(buildStageHeader(stage, listContainer.getChildCount() == 0));
            for (SummaryAngle angle : SummaryAngle.PICKABLE) {
                if (stage.equals(angle.stage)) {
                    listContainer.addView(buildAngleCard(angle, angle.id.equals(currentId)));
                }
            }
        }
    }

    private View buildStageHeader(String stage, boolean first) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = first ? dp(4) : dp(14);
        lp.bottomMargin = dp(8);
        row.setLayoutParams(lp);

        View bar = new View(this);
        bar.setBackgroundResource(R.drawable.bg_stage_bar);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(3), dp(15));
        blp.rightMargin = dp(8);
        row.addView(bar, blp);

        TextView title = new TextView(this);
        title.setText(stage);
        title.setTextSize(15.5f);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(getColor(R.color.angle_stage_text));
        row.addView(title);

        View line = new View(this);
        line.setBackgroundColor(getColor(R.color.divider));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, dp(1), 1f);
        llp.leftMargin = dp(10);
        row.addView(line, llp);
        return row;
    }

    private View buildAngleCard(SummaryAngle angle, boolean isCurrent) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(isCurrent
                ? R.drawable.bg_angle_card_active : R.drawable.bg_card);
        card.setPadding(dp(16), dp(13), dp(16), dp(13));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        card.setLayoutParams(lp);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        ImageView icon = new ImageView(this);
        icon.setImageResource(angleIcon(angle.id));
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        icon.setPadding(dp(8), dp(8), dp(8), dp(8));
        icon.setBackgroundResource(R.drawable.bg_icon_round_blue);
        head.addView(icon, new LinearLayout.LayoutParams(dp(36), dp(36)));

        TextView name = new TextView(this);
        name.setText(angle.name);
        name.setTextSize(19.5f);
        name.setTypeface(null, Typeface.BOLD);
        name.setTextColor(getColor(R.color.text_primary));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nlp.leftMargin = dp(10);
        head.addView(name, nlp);

        if (isCurrent) {
            TextView now = new TextView(this);
            now.setText(R.string.note_angle_current);
            now.setTextSize(11.5f);
            now.setTypeface(null, Typeface.BOLD);
            now.setTextColor(getColor(R.color.angle_badge_text));
            now.setBackgroundResource(R.drawable.bg_pill);
            now.setPadding(dp(9), dp(4), dp(9), dp(4));
            head.addView(now, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            TextView preview = new TextView(this);
            preview.setText("预览 ›");
            preview.setTextSize(12.5f);
            preview.setTextColor(getColor(R.color.angle_body_text));
            head.addView(preview, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        card.addView(head);

        TextView desc = new TextView(this);
        desc.setText(angle.description);
        desc.setTextSize(14.5f);
        desc.setTextColor(getColor(R.color.angle_body_text));
        desc.setLineSpacing(dp(3), 1f);
        desc.setMaxLines(2);
        desc.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = dp(8);
        card.addView(desc, dlp);

        if (angle.tags != null && angle.tags.length > 0) {
            LinearLayout tagRow = new LinearLayout(this);
            tagRow.setOrientation(LinearLayout.HORIZONTAL);
            tagRow.setGravity(Gravity.CENTER_VERTICAL);
            for (String tag : angle.tags) {
                TextView chip = new TextView(this);
                chip.setText(tag);
                chip.setTextSize(12);
                chip.setTextColor(getColor(R.color.angle_body_text));
                chip.setBackgroundResource(R.drawable.bg_pill_gray);
                chip.setPadding(dp(7), dp(3), dp(7), dp(3));
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tlp.rightMargin = dp(6);
                tagRow.addView(chip, tlp);
            }
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = dp(9);
            card.addView(tagRow, rlp);
        }

        card.setOnClickListener(v -> openPreviewSheet(angle));
        return card;
    }

    private int angleIcon(String id) {
        if (SummaryAngle.CLASS_NOTES.equals(id)) {
            return R.drawable.ic_angle_notes;
        }
        if (SummaryAngle.FEYNMAN.equals(id)) {
            return R.drawable.ic_angle_feynman;
        }
        if (SummaryAngle.TOP_STUDENT.equals(id)) {
            return R.drawable.ic_angle_star;
        }
        return R.drawable.ic_angle_summary;
    }

    private void openPreviewSheet(SummaryAngle angle) {
        cancelPreviewJob();
        sheetAngle = angle;
        previewVersion = null;
        previewLoading = false;

        sheetDialog = new BottomSheetDialog(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_sheet_top);
        root.setPadding(dp(20), dp(16), dp(20), dp(18));
        int sheetHeight = (int) (getResources().getDisplayMetrics().heightPixels * 0.84f);
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, sheetHeight));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText(InlineEntityHelper.highlight(angle.name + " 预览", angle.name, this, false));
        title.setTextColor(getColor(R.color.text_primary));
        title.setTextSize(18f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageButton close = new ImageButton(this);
        close.setImageResource(R.drawable.ic_close);
        close.setBackgroundResource(R.drawable.bg_circle_soft);
        close.setColorFilter(getColor(R.color.text_secondary));
        close.setPadding(dp(8), dp(8), dp(8), dp(8));
        close.setOnClickListener(v -> sheetDialog.dismiss());
        header.addView(close, new LinearLayout.LayoutParams(dp(34), dp(34)));
        root.addView(header);

        TextView subtitle = new TextView(this);
        subtitle.setText("生成完成后可重新生成，或直接替换当前总结");
        subtitle.setTextColor(getColor(R.color.text_secondary));
        subtitle.setTextSize(12f);
        LinearLayout.LayoutParams subtitleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subtitleLp.topMargin = dp(6);
        subtitleLp.bottomMargin = dp(10);
        root.addView(subtitle, subtitleLp);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(body, bodyLp);

        loadingBox = new LinearLayout(this);
        loadingBox.setOrientation(LinearLayout.VERTICAL);
        loadingBox.setGravity(Gravity.CENTER);
        loadingBox.setPadding(dp(12), dp(30), dp(12), dp(30));

        ProgressBar progress = new ProgressBar(this);
        progress.setIndeterminate(true);
        loadingBox.addView(progress, new LinearLayout.LayoutParams(dp(36), dp(36)));

        tvLoading = new TextView(this);
        tvLoading.setText(InlineEntityHelper.highlight(
                "正在生成 " + angle.name + " 预览…", angle.name, this, false));
        tvLoading.setTextColor(getColor(R.color.text_secondary));
        tvLoading.setTextSize(13f);
        tvLoading.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams loadingTextLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        loadingTextLp.topMargin = dp(12);
        loadingBox.addView(tvLoading, loadingTextLp);
        body.addView(loadingBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        previewScroll = new ScrollView(this);
        previewScroll.setVerticalScrollBarEnabled(false);
        previewScroll.setVisibility(View.GONE);
        previewContainer = new LinearLayout(this);
        previewContainer.setOrientation(LinearLayout.VERTICAL);
        previewContainer.setPadding(0, dp(2), 0, dp(16));
        previewScroll.addView(previewContainer);
        body.addView(previewScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        actionsLp.topMargin = dp(10);
        root.addView(actions, actionsLp);

        btnRegenerate = new TextView(this);
        btnRegenerate.setText("重新生成总结");
        btnRegenerate.setTextColor(getColor(R.color.primary_dark));
        btnRegenerate.setTextSize(14f);
        btnRegenerate.setTypeface(Typeface.DEFAULT_BOLD);
        btnRegenerate.setGravity(Gravity.CENTER);
        btnRegenerate.setPadding(dp(12), dp(13), dp(12), dp(13));
        btnRegenerate.setBackgroundResource(R.drawable.bg_btn_outline_pill);
        btnRegenerate.setOnClickListener(v -> loadPreview(angle, true));
        LinearLayout.LayoutParams regenLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        regenLp.rightMargin = dp(8);
        actions.addView(btnRegenerate, regenLp);

        btnApply = new TextView(this);
        btnApply.setText("替换当前总结");
        btnApply.setTextColor(getColor(R.color.white));
        btnApply.setTextSize(14f);
        btnApply.setTypeface(Typeface.DEFAULT_BOLD);
        btnApply.setGravity(Gravity.CENTER);
        btnApply.setPadding(dp(12), dp(13), dp(12), dp(13));
        btnApply.setBackgroundResource(R.drawable.bg_btn_primary);
        btnApply.setOnClickListener(v -> applyPreview());
        actions.addView(btnApply, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        sheetDialog.setContentView(root);
        sheetDialog.setOnDismissListener(dialog -> {
            cancelPreviewJob();
            if (sheetDialog == dialog) {
                sheetDialog = null;
            }
        });
        sheetDialog.show();
        View bottomSheet = sheetDialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (bottomSheet != null) {
            ViewGroup.LayoutParams lp = bottomSheet.getLayoutParams();
            lp.height = sheetHeight;
            bottomSheet.setLayoutParams(lp);
            com.google.android.material.bottomsheet.BottomSheetBehavior<View> behavior =
                    com.google.android.material.bottomsheet.BottomSheetBehavior.from(bottomSheet);
            behavior.setSkipCollapsed(true);
            behavior.setPeekHeight(sheetHeight);
            behavior.setState(com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED);
        }
        loadPreview(angle, false);
    }

    private void setPreviewLoading(boolean loading, CharSequence message) {
        previewLoading = loading;
        if (loading) {
            loadingBox.setVisibility(View.VISIBLE);
            previewScroll.setVisibility(View.GONE);
            if (message != null) {
                tvLoading.setText(message);
            }
            if (btnRegenerate != null) {
                btnRegenerate.setEnabled(false);
                btnRegenerate.setAlpha(0.5f);
            }
            if (btnApply != null) {
                btnApply.setEnabled(false);
                btnApply.setAlpha(0.5f);
            }
        } else {
            loadingBox.setVisibility(View.GONE);
        }
    }

    private void loadPreview(SummaryAngle angle, boolean forceRegenerate) {
        if (sheetDialog == null || sheetAngle == null) {
            return;
        }
        cancelPreviewJob();
        int seq = ++previewSeq;
        previewVersion = null;
        setPreviewLoading(true, InlineEntityHelper.highlight(
                "正在生成 " + angle.name + " 预览…", angle.name, this, false));
        if (forceRegenerate) {
            requestPreviewGeneration(angle, seq);
            return;
        }
        AppExecutors.get().io(() -> {
            LectureRepository.SummaryVersion version = repository.getSummaryVersion(lectureId, angle.id);
            // 旧提示词生成的缓存没有标题且结构偏模板，自动重新生成，避免换场景仍显示旧内容
            if (version != null && !SummaryFormat.isCurrentPrompt(version.resultJson)) {
                version = null;
            }
            final LectureRepository.SummaryVersion loaded = version;
            AppExecutors.get().main(() -> {
                if (seq != previewSeq || isFinishing() || isDestroyed() || sheetDialog == null) {
                    return;
                }
                if (loaded != null && !TextUtils.isEmpty(loaded.summary)) {
                    showPreview(loaded);
                } else {
                    requestPreviewGeneration(angle, seq);
                }
            });
        });
    }

    private void requestPreviewGeneration(SummaryAngle angle, int seq) {
        if (lecture == null) {
            showPreviewError("笔记不存在");
            return;
        }
        String source = TextUtils.isEmpty(lecture.getDocumentText())
                ? lecture.getTranscript() : lecture.getDocumentText();
        if (TextUtils.isEmpty(source) || source.trim().isEmpty()) {
            showPreviewError("没有可用于重新总结的原文");
            return;
        }
        setPreviewLoading(true, InlineEntityHelper.highlight(
                "正在生成 " + angle.name + " 预览…", angle.name, this, false));
        String random = UUID.randomUUID().toString().replace("-", "");
        String uid = "preview_" + random.substring(0, 22);
        CreateJobRequest request = CreateJobRequest.forText(
                "preview-" + random.substring(0, 22), uid, source, angle.id);
        ApiClient.getInstance(this).createJob(request, new ApiCallback<JobData>() {
            @Override
            public void onSuccess(JobData data) {
                if (seq != previewSeq || isFinishing() || isDestroyed()) {
                    return;
                }
                if (data == null || TextUtils.isEmpty(data.getId())) {
                    showPreviewError("创建生成任务失败");
                    return;
                }
                previewPoller = new JobPoller(SummaryAngleActivity.this);
                previewPoller.start(data.getId(), new JobPoller.Listener() {
                    @Override
                    public void onJobUpdate(JobData job) {
                        if (seq != previewSeq || isFinishing() || isDestroyed()) {
                            return;
                        }
                        if ("DONE".equals(job.getStatus()) && job.isResultAvailable()) {
                            ApiClient.getInstance(SummaryAngleActivity.this).getJobResult(job.getId(),
                                    new ApiCallback<JobResultData>() {
                                        @Override
                                        public void onSuccess(JobResultData result) {
                                            if (seq != previewSeq || isFinishing() || isDestroyed()) {
                                                return;
                                            }
                                            if (result == null || result.getResult() == null) {
                                                showPreviewError("没有返回有效结果");
                                                return;
                                            }
                                            AppExecutors.get().io(() -> {
                                                repository.saveSummaryVersion(lectureId, angle.id, result);
                                                final LectureRepository.SummaryVersion version =
                                                        repository.getSummaryVersion(lectureId, angle.id);
                                                AppExecutors.get().main(() -> {
                                                    if (seq != previewSeq || isFinishing()
                                                            || isDestroyed() || sheetDialog == null) {
                                                        return;
                                                    }
                                                    if (version == null || TextUtils.isEmpty(version.summary)) {
                                                        showPreviewError("没有返回有效结果");
                                                        return;
                                                    }
                                                    showPreview(version);
                                                    ApiClient.getInstance(SummaryAngleActivity.this)
                                                            .ackJob(job.getId(), System.currentTimeMillis(),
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
                                            if (seq == previewSeq) {
                                                showPreviewError("获取总结失败：" + error.getMessage());
                                            }
                                        }
                                    });
                        } else if ("FAILED".equals(job.getStatus())) {
                            showPreviewError("生成失败：" + (job.getFailMessage() == null
                                    ? "未知错误" : job.getFailMessage()));
                        } else if ("CANCELED".equals(job.getStatus())) {
                            showPreviewError("生成已取消");
                        }
                    }

                    @Override
                    public void onPollError(String message, boolean finalFailure) {
                        if (seq == previewSeq && finalFailure) {
                            showPreviewError("生成失败：" + message);
                        }
                    }
                });
            }

            @Override
            public void onError(ApiException error) {
                if (seq == previewSeq) {
                    showPreviewError("创建任务失败：" + error.getMessage());
                }
            }
        });
    }

    private void showPreview(LectureRepository.SummaryVersion version) {
        if (isFinishing() || isDestroyed() || sheetDialog == null) {
            return;
        }
        previewVersion = version;
        previewLoading = false;
        loadingBox.setVisibility(View.GONE);
        previewScroll.setVisibility(View.VISIBLE);
        previewContainer.removeAllViews();
        String previewText = TextUtils.isEmpty(version.summary)
                ? "暂无内容" : SummaryFormat.ensureTitleFromJson(version.summary, version.resultJson);
        previewContainer.addView(MarkdownRenderer.renderBare(this, previewText));
        previewScroll.scrollTo(0, 0);
        btnRegenerate.setEnabled(true);
        btnRegenerate.setAlpha(1f);
        btnApply.setEnabled(true);
        btnApply.setAlpha(1f);
    }

    private void showPreviewError(String message) {
        if (isFinishing() || isDestroyed() || sheetDialog == null) {
            return;
        }
        previewVersion = null;
        previewLoading = false;
        loadingBox.setVisibility(View.VISIBLE);
        previewScroll.setVisibility(View.GONE);
        tvLoading.setText(message + "\n可点击下方的重新生成总结重试");
        btnRegenerate.setEnabled(true);
        btnRegenerate.setAlpha(1f);
        btnApply.setEnabled(false);
        btnApply.setAlpha(0.5f);
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private void applyPreview() {
        if (sheetAngle == null || previewVersion == null || previewLoading) {
            return;
        }
        final String angleId = sheetAngle.id;
        final String angleName = sheetAngle.name;
        AppExecutors.get().io(() -> {
            boolean ok = repository.applySummaryVersionToLecture(lectureId, angleId);
            AppExecutors.get().main(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (!ok) {
                    Toast.makeText(this, "替换失败：没有可用的总结内容", Toast.LENGTH_SHORT).show();
                    return;
                }
                Toast.makeText(this, "已替换为 " + angleName, Toast.LENGTH_SHORT).show();
                if (sheetDialog != null) {
                    sheetDialog.dismiss();
                }
                setResult(RESULT_OK);
                finish();
            });
        });
    }

    private void cancelPreviewJob() {
        previewSeq++;
        if (previewPoller != null) {
            previewPoller.stop();
            previewPoller = null;
        }
    }

    @Override
    protected void onDestroy() {
        cancelPreviewJob();
        if (sheetDialog != null) {
            sheetDialog.dismiss();
            sheetDialog = null;
        }
        super.onDestroy();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
