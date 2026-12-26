package com.classnote.app.ui.review;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.StyleSpan;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.PagerSnapHelper;
import androidx.recyclerview.widget.RecyclerView;

import com.classnote.app.R;
import com.classnote.app.data.local.LectureRepository;
import com.classnote.app.data.local.StudyMaterialPrefetcher;
import com.classnote.app.data.local.StudyMaterialService;
import com.classnote.app.data.remote.ApiCallback;
import com.classnote.app.data.remote.ApiClient;
import com.classnote.app.data.remote.ApiException;
import com.classnote.app.model.Flashcard;
import com.classnote.app.model.Lecture;
import com.classnote.app.model.StudyMaterialData;
import com.classnote.app.util.AppExecutors;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 知识卡（闪卡）页：
 * - 一屏一张卡，向右滑看下一张，两侧露出相邻卡边；
 * - 正面淡蓝色（问题），点击「查看答案」翻到白色背面（答案）；
 * - 背面「详细解释」弹出底部面板；
 * - 卡片数量最多 10 张，首次进入没有卡片时自动生成。
 */
@SuppressLint("NotifyDataSetChanged")
public class ReviewFlashcardActivity extends AppCompatActivity {

    public static final String EXTRA_LECTURE_ID = "lecture_id";
    public static final String EXTRA_FOCUS_KEYWORD = "focus_keyword";
    /** 卡片高宽比：参考图卡片比 4:5 再高一点（约 5:7），宽 300dp → 高约 450dp，底部与滑动条留出空档。 */
    private static final float CARD_HEIGHT_RATIO = 1.5f;

    private final List<Flashcard> cards = new ArrayList<>();

    private LectureRepository repository;
    private Lecture lecture;

    private RecyclerView rvCards;
    private LinearLayout llDots;
    private View layoutLoading;
    private View pbLoading;
    private TextView tvLoading;
    private TextView tvTitle;
    private TextView tvSubtitle;
    private TextView tvTime;
    private CardAdapter adapter;
    private int currentPos;
    private long currentLectureId;
    private boolean requestInFlight;
    private boolean pollingBackground;
    private boolean claimedForGeneration;
    private final Handler progressHandler = new Handler(Looper.getMainLooper());
    private Runnable progressRunnable;
    private Runnable pollRunnable;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_flashcard);

        long lectureId = getIntent().getLongExtra(EXTRA_LECTURE_ID, 0L);
        repository = LectureRepository.get(this);

        tvTitle = findViewById(R.id.tv_fc_title);
        tvSubtitle = findViewById(R.id.tv_fc_subtitle);
        tvTime = findViewById(R.id.tv_fc_time);
        rvCards = findViewById(R.id.rv_flashcards);
        llDots = findViewById(R.id.ll_fc_dots);
        layoutLoading = findViewById(R.id.layout_fc_loading);
        pbLoading = findViewById(R.id.pb_fc_loading);
        tvLoading = findViewById(R.id.tv_fc_loading);
        tvLoading.setOnClickListener(v -> {
            if (!requestInFlight && !pollingBackground
                    && currentLectureId > 0 && !isFinishing() && !isDestroyed()) {
                requestOrJoinGeneration();
            }
        });

        findViewById(R.id.btn_fc_back).setOnClickListener(v -> finish());

        rvCards.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        new PagerSnapHelper().attachToRecyclerView(rvCards);
        adapter = new CardAdapter();
        rvCards.setAdapter(adapter);

        rvCards.addItemDecoration(new RecyclerView.ItemDecoration() {
            @Override
            public void getItemOffsets(@NonNull android.graphics.Rect outRect, @NonNull View view,
                                       @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
                //卡片整体偏下一点：上方留白多、下方留白少，卡片与底部滑动条之间留出空档
                int parentH = parent.getHeight();
                int cardH = Math.round(dp(300) * CARD_HEIGHT_RATIO);
                int free = Math.max(0, parentH - cardH);
                outRect.top = Math.round(free * 0.62f);
                outRect.bottom = free - outRect.top;
            }
        });

        rvCards.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                    updateCurrentPosition();
                }
            }
        });

        loadCardMaterial(lectureId);
    }

    @Override
    protected void onDestroy() {
        stopStagedProgress();
        if (pollRunnable != null) {
            progressHandler.removeCallbacks(pollRunnable);
            pollRunnable = null;
        }
        pollingBackground = false;
        super.onDestroy();
    }

    // ---------------- 数据：读取已有或首次生成 ----------------

    private void loadCardMaterial(long lectureId) {
        currentLectureId = lectureId;
        showLoading(getString(R.string.review_generating_points));
        startStagedProgress();
        AppExecutors.get().io(() -> {
            final Lecture loadedLecture;
            final List<Flashcard> loaded;
            final LectureRepository.FlashcardGeneration meta;
            try {
                if (lectureId > 0) {
                    loadedLecture = repository.getLecture(lectureId);
                    loaded = loadedLecture == null
                            ? new ArrayList<>() : repository.listFlashcards(lectureId);
                    meta = loadedLecture == null ? null : repository.getFlashcardGeneration(lectureId);
                } else {
                    loadedLecture = null;
                    loaded = repository.listAllFlashcards();
                    meta = null;
                }
            } catch (RuntimeException e) {
                AppExecutors.get().main(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    stopStagedProgress();
                    hideLoading();
                    Toast.makeText(ReviewFlashcardActivity.this,
                            R.string.review_load_failed, Toast.LENGTH_LONG).show();
                    finish();
                });
                return;
            }
            AppExecutors.get().main(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                stopStagedProgress();
                lecture = loadedLecture;
                setTitleAndTime(loadedLecture);
                if (loadedLecture != null
                        && StudyMaterialService.needsGeneration(loadedLecture, loaded, meta)) {
                    requestOrJoinGeneration();
                } else {
                    hideLoading();
                    bindCards(loaded);
                }
            });
        });
    }

    private void requestOrJoinGeneration() {
        if (requestInFlight || pollingBackground || lecture == null || lecture.getId() <= 0) {
            return;
        }
        long lectureId = lecture.getId();
        if (StudyMaterialPrefetcher.tryClaim(lectureId)) {
            claimedForGeneration = true;
            requestGenerationWithClaim(lecture);
        } else {
            waitForBackgroundGeneration(lecture);
        }
    }

    private void requestGenerationWithClaim(final Lecture target) {
        final String source = StudyMaterialService.studySource(target);
        if (source.isEmpty()) {
            releaseGenerationClaim();
            showGenerationError(getString(R.string.review_cards_empty));
            return;
        }
        requestInFlight = true;
        pollingBackground = false;
        showLoading(getString(R.string.review_generating_points));
        startStagedProgress();
        final long targetId = target.getId();
        final String apiAngle = StudyMaterialService.normalizeAngle(target.getSummaryAngle());
        final String angleKey = StudyMaterialService.generationAngleKey(target.getSummaryAngle());
        final String summary = target.getSummary() == null ? "" : target.getSummary();
        final android.content.Context appContext = getApplicationContext();
        AppExecutors.get().io(() -> {
            try {
                repository.setFlashcardGenerationStatus(
                        targetId, StudyMaterialService.STATUS_GENERATING, angleKey, "");
            } catch (RuntimeException ignored) {
                // 状态写入失败不阻塞生成
            }
            AppExecutors.get().main(() -> ApiClient.getInstance(appContext).generateStudyMaterial(
                    source, summary, apiAngle, new ApiCallback<StudyMaterialData>() {
                        @Override
                        public void onSuccess(StudyMaterialData data) {
                            final List<Flashcard> generated = StudyMaterialService.fromRemote(data);
                            AppExecutors.get().io(() -> {
                                final List<Flashcard> saved = new ArrayList<>();
                                boolean failed = generated.isEmpty();
                                try {
                                    if (generated.isEmpty()) {
                                        repository.setFlashcardGenerationStatus(targetId,
                                                StudyMaterialService.STATUS_FAILED, angleKey, "没有合格的卡片");
                                    } else {
                                        repository.replaceFlashcards(targetId, generated, angleKey);
                                        saved.addAll(repository.listFlashcards(targetId));
                                        if (saved.isEmpty()) {
                                            failed = true;
                                        }
                                    }
                                } catch (RuntimeException e) {
                                    failed = true;
                                    try {
                                        repository.setFlashcardGenerationStatus(targetId,
                                                StudyMaterialService.STATUS_FAILED, angleKey,
                                                e.getMessage() == null ? "" : e.getMessage());
                                    } catch (RuntimeException ignored) {
                                        // 忽略状态写入失败
                                    }
                                }
                                final boolean failedFinal = failed;
                                AppExecutors.get().main(() -> {
                                    requestInFlight = false;
                                    releaseGenerationClaim();
                                    stopStagedProgress();
                                    if (isFinishing() || isDestroyed()) {
                                        return;
                                    }
                                    if (failedFinal || saved.isEmpty()) {
                                        showGenerationError(getString(R.string.review_cards_generate_retry));
                                    } else {
                                        hideLoading();
                                        bindCards(saved);
                                    }
                                });
                            });
                        }

                        @Override
                        public void onError(ApiException error) {
                            final String message = error == null ? "" : error.getMessage();
                            AppExecutors.get().io(() -> {
                                try {
                                    repository.setFlashcardGenerationStatus(targetId,
                                            StudyMaterialService.STATUS_FAILED, angleKey, message);
                                } catch (RuntimeException ignored) {
                                    // 忽略状态写入失败
                                }
                                AppExecutors.get().main(() -> {
                                    requestInFlight = false;
                                    releaseGenerationClaim();
                                    stopStagedProgress();
                                    if (isFinishing() || isDestroyed()) {
                                        return;
                                    }
                                    if (!TextUtils.isEmpty(message)) {
                                        Toast.makeText(ReviewFlashcardActivity.this,
                                                message, Toast.LENGTH_SHORT).show();
                                    }
                                    showGenerationError(getString(R.string.review_cards_generate_retry));
                                });
                            });
                        }
                    }));
        });
    }

    private void waitForBackgroundGeneration(final Lecture target) {
        pollingBackground = true;
        showLoading(getString(R.string.review_waiting_background));
        startStagedProgress();
        final long targetId = target.getId();
        final int[] attempts = {0};
        pollRunnable = new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || isDestroyed()) {
                    pollingBackground = false;
                    return;
                }
                if (attempts[0]++ > 80) {
                    pollingBackground = false;
                    stopStagedProgress();
                    showGenerationError(getString(R.string.review_cards_generate_retry));
                    return;
                }
                AppExecutors.get().io(() -> {
                    List<Flashcard> snapshot = new ArrayList<>();
                    boolean stillNeed = true;
                    boolean failed = false;
                    try {
                        snapshot.addAll(repository.listFlashcards(targetId));
                        LectureRepository.FlashcardGeneration meta =
                                repository.getFlashcardGeneration(targetId);
                        stillNeed = StudyMaterialService.needsGeneration(target, snapshot, meta);
                        failed = meta != null
                                && StudyMaterialService.STATUS_FAILED.equals(meta.status);
                    } catch (RuntimeException ignored) {
                        // 读取失败按未完成继续轮询
                    }
                    final List<Flashcard> cardsSnapshot = snapshot;
                    final boolean ready = !stillNeed && !cardsSnapshot.isEmpty();
                    final boolean failedFinal = failed;
                    AppExecutors.get().main(() -> {
                        if (isFinishing() || isDestroyed()) {
                            pollingBackground = false;
                            return;
                        }
                        if (ready) {
                            pollingBackground = false;
                            stopStagedProgress();
                            hideLoading();
                            bindCards(cardsSnapshot);
                        } else if (failedFinal) {
                            pollingBackground = false;
                            stopStagedProgress();
                            showGenerationError(getString(R.string.review_cards_generate_retry));
                        } else {
                            progressHandler.postDelayed(pollRunnable, 1500L);
                        }
                    });
                });
            }
        };
        progressHandler.postDelayed(pollRunnable, 1200L);
    }

    private void releaseGenerationClaim() {
        if (claimedForGeneration) {
            StudyMaterialPrefetcher.release(currentLectureId);
            claimedForGeneration = false;
        }
    }

    private void startStagedProgress() {
        stopStagedProgress();
        final int[] step = {0};
        progressRunnable = new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (step[0] == 0) {
                    step[0] = 1;
                    tvLoading.setText(pollingBackground
                            ? R.string.review_waiting_background
                            : R.string.review_generating_cards);
                    progressHandler.postDelayed(this, 9000L);
                } else if (step[0] == 1) {
                    step[0] = 2;
                    tvLoading.setText(pollingBackground
                            ? R.string.review_waiting_background
                            : R.string.review_generating_cards_long);
                }
            }
        };
        progressHandler.postDelayed(progressRunnable, 5000L);
    }

    private void stopStagedProgress() {
        if (progressRunnable != null) {
            progressHandler.removeCallbacks(progressRunnable);
            progressRunnable = null;
        }
    }

    private void showGenerationError(String message) {
        stopStagedProgress();
        layoutLoading.setVisibility(View.VISIBLE);
        pbLoading.setVisibility(View.GONE);
        tvLoading.setText(message);
        rvCards.setVisibility(View.INVISIBLE);
    }

    private void setTitleAndTime(Lecture lecture) {
        String noteTitle = lecture == null || lecture.getTitle() == null ? "" : lecture.getTitle().trim();
        tvTitle.setText(noteTitle.isEmpty() ? getString(R.string.review_cards_title) : noteTitle);
        tvSubtitle.setText(R.string.review_cards_title);
        long ts = 0L;
        if (lecture != null && lecture.getUpdatedAt() > 0L) {
            ts = lecture.getUpdatedAt();
        }
        tvTime.setText(formatTime(ts > 0L ? ts : System.currentTimeMillis()));
    }

    private void showLoading(String text) {
        layoutLoading.setVisibility(View.VISIBLE);
        pbLoading.setVisibility(View.VISIBLE);
        tvLoading.setText(text);
        rvCards.setVisibility(View.INVISIBLE);
    }

    private void hideLoading() {
        layoutLoading.setVisibility(View.GONE);
        rvCards.setVisibility(View.VISIBLE);
    }

    private void bindCards(List<Flashcard> list) {
        cards.clear();
        if (list != null) {
            for (int i = 0; i < list.size() && i < 10; i++) {
                cards.add(list.get(i));
            }
        }
        if (cards.isEmpty()) {
            Toast.makeText(this, R.string.review_cards_empty, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        adapter.notifyDataSetChanged();
        currentPos = 0;
        rvCards.scrollToPosition(0);
        buildDots();
        rvCards.post(this::updateCurrentPosition);
    }

    private String formatTime(long ts) {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA);
        return sdf.format(new Date(ts));
    }

    /** 底部一排短横线进度，当前卡加亮。 */
    private void buildDots() {
        llDots.removeAllViews();
        for (int i = 0; i < cards.size(); i++) {
            View dot = new View(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(22), dp(4));
            lp.setMarginEnd(dp(5));
            dot.setLayoutParams(lp);
            dot.setBackgroundResource(R.drawable.bg_pager_dot);
            llDots.addView(dot);
        }
        refreshDots();
    }

    private void refreshDots() {
        for (int i = 0; i < llDots.getChildCount(); i++) {
            View dot = llDots.getChildAt(i);
            dot.setBackgroundResource(i == currentPos ? R.drawable.bg_pager_dot_active : R.drawable.bg_pager_dot);
        }
    }

    private void updateCurrentPosition() {
        LinearLayoutManager lm = (LinearLayoutManager) rvCards.getLayoutManager();
        if (lm == null) {
            return;
        }
        int first = lm.findFirstVisibleItemPosition();
        int last = lm.findLastVisibleItemPosition();
        if (first < 0) {
            return;
        }
        //以卡片中心最近的项作为当前卡
        int best = first;
        int bestDist = Integer.MAX_VALUE;
        for (int i = first; i <= last; i++) {
            View child = lm.findViewByPosition(i);
            if (child == null) {
                continue;
            }
            int dist = Math.abs((child.getLeft() + child.getRight()) / 2 - rvCards.getWidth() / 2);
            if (dist < bestDist) {
                bestDist = dist;
                best = i;
            }
        }
        currentPos = best;
        refreshDots();
    }

    // ---------------- 适配器 ----------------

    private class CardAdapter extends RecyclerView.Adapter<CardHolder> {
        @NonNull
        @Override
        public CardHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_flashcard, parent, false);
            ViewGroup.LayoutParams lp = v.getLayoutParams();
            lp.width = dp(300);
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            v.setLayoutParams(lp);
            return new CardHolder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull CardHolder holder, int position) {
            Flashcard card = cards.get(position);
            String indexText = getString(R.string.review_cards_count_fmt, position + 1, cards.size());
            holder.tvIndex.setText(indexText);
            holder.tvIndexBack.setText(indexText);
            holder.tvFront.setText(card.getQuestion());
            holder.tvBack.setText(card.getAnswer());
            holder.tvQuote.setText("");
            holder.tvQuote.setVisibility(View.GONE);
            int minH = Math.round(dp(300) * CARD_HEIGHT_RATIO);
            if (holder.cardFront.getMinimumHeight() != minH) {
                holder.cardFront.setMinimumHeight(minH);
                holder.cardBack.setMinimumHeight(minH);
            }
            holder.flipView.bindViews(holder.cardFront, holder.cardBack);
            holder.tvXray.setOnClickListener(v -> holder.flipView.flip());
            holder.tvFront.setOnClickListener(v -> holder.flipView.flip());
            holder.tvBack.setOnClickListener(v -> holder.flipView.flip());
            holder.tvExplain.setOnClickListener(v -> showExplainDialog(position));
        }

        @Override
        public int getItemCount() {
            return cards.size();
        }
    }

    static class CardHolder extends RecyclerView.ViewHolder {
        final FlashcardFlipView flipView;
        final View cardFront;
        final View cardBack;
        final TextView tvIndex;
        final TextView tvIndexBack;
        final TextView tvFront;
        final TextView tvBack;
        final TextView tvQuote;
        final TextView tvXray;
        final TextView tvExplain;

        CardHolder(@NonNull View itemView) {
            super(itemView);
            flipView = (FlashcardFlipView) itemView.findViewById(R.id.card_root);
            cardFront = itemView.findViewById(R.id.card_front);
            cardBack = itemView.findViewById(R.id.card_back);
            tvIndex = itemView.findViewById(R.id.tv_card_index);
            tvIndexBack = itemView.findViewById(R.id.tv_card_index_back);
            tvFront = itemView.findViewById(R.id.tv_card_front);
            tvBack = itemView.findViewById(R.id.tv_card_back);
            tvQuote = itemView.findViewById(R.id.tv_card_quote);
            tvXray = itemView.findViewById(R.id.tv_card_xray);
            tvExplain = itemView.findViewById(R.id.tv_card_explain);
        }
    }

    // ---------------- 详细解释弹窗 ----------------

    /**
     * 详细解释：底部面板，标题「详细解释」/ 核心结论 / 原文依据 / 深度解析。
     */
    private void showExplainDialog(int position) {
        Flashcard card = cards.get(position);
        View content = LayoutInflater.from(this).inflate(R.layout.dialog_explain, null);
        TextView tvContent = content.findViewById(R.id.tv_explain_content);
        String explain = card.getExplain() == null ? "" : card.getExplain().trim();
        tvContent.setText(formatExplain(explain.isEmpty() ? buildFallbackExplain(card) : explain));
        AlertDialog dialog = new AlertDialog.Builder(this).setView(content).create();
        content.findViewById(R.id.btn_explain_close).setOnClickListener(v -> dialog.dismiss());
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            //弹窗尺寸固定（屏幕高度约 60%），内容再多也不撑高，改为面板内上下滚动查看
            int screenHeight = getResources().getDisplayMetrics().heightPixels;
            int sheetHeight = Math.round(screenHeight * 0.60f);
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, sheetHeight);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.gravity = Gravity.BOTTOM;
            lp.height = sheetHeight;
            lp.width = WindowManager.LayoutParams.MATCH_PARENT;
            window.setAttributes(lp);
        }
    }

    /**
     * 把五段式详细解释排成可读的富文本：
     * 1) 把字面量 \\n 转成真实换行；
     * 2) 即使模型把【核心结论】【原文依据】…挤在同一行里，也在每个【标题】前强制拆段；
     * 3) 每段之间留一个空行、段标题加粗，避免挤成一整块。
     */
    private CharSequence formatExplain(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.replace("\r\n", "\n").replace("\\n", "\n").trim();
        text = text.replaceAll("\\s*【", "\n【");
        String[] lines = text.split("\n");
        SpannableStringBuilder sb = new SpannableStringBuilder();
        boolean first = true;
        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty()) {
                continue;
            }
            if (!first) {
                sb.append("\n\n");
            }
            first = false;
            int start = sb.length();
            sb.append(line);
            if (line.startsWith("【") && line.contains("】")) {
                int end = line.indexOf("】") + 1;
                sb.setSpan(new StyleSpan(Typeface.BOLD),
                        start, start + end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        return sb;
    }

    /** 没有现成的详细解释时，用答案 + 课堂上下文拼一个五段式说明，保证弹窗内容完整且可滚动。 */
    private String buildFallbackExplain(Flashcard card) {
        String answer = card.getAnswer() == null ? "" : card.getAnswer().trim();
        String context = pickContext(card);
        String detail = pickDetail(card, answer);
        StringBuilder sb = new StringBuilder();
        sb.append("【核心结论】")
                .append(answer.isEmpty() ? "请结合课堂内容回顾这道知识卡。" : answer)
                .append("\n\n");
        if (!context.isEmpty()) {
            sb.append("【原文依据】").append(context).append("\n\n");
        }
        sb.append("【深度解析】");
        if (!detail.isEmpty()) {
            sb.append(detail);
        } else {
            sb.append("这道知识卡对应本次课堂的核心知识点，建议先把结论用自己的话复述一遍，"
                    + "再结合课堂中的原文依据理解它的来龙去脉。");
        }
        String keywords = readableKeywords();
        if (!keywords.isEmpty()) {
            sb.append(" 可以从 ").append(keywords).append(" 等关键词入手串联记忆。");
        }
        sb.append("\n\n【类比理解】把这道题当成一次“先抓主干、再补细节”的复习："
                + "先用自己的话讲清结论，再把关键词和课堂里的例子接起来，比死记硬背更牢。\n\n");
        sb.append("【注意事项】复习时注意区分核心结论与举例说明，不要遗漏前提条件；"
                + "建议对照原文依据再复述一遍，检查有没有漏掉关键细节。");
        return sb.toString();
    }

    private String pickContext(Flashcard card) {
        if (lecture == null) {
            return "";
        }
        String query = cardText(card);
        String transcript = lecture.getTranscript() == null ? "" : lecture.getTranscript().trim();
        String best = bestMatchingSentence(transcript, query);
        if (!best.isEmpty()) {
            return trimTo(best, 160);
        }
        String summary = readableSummary();
        best = bestMatchingSentence(summary, query);
        if (!best.isEmpty()) {
            return trimTo(best, 160);
        }
        if (!summary.isEmpty()) {
            return trimTo(firstMeaningfulLine(summary), 160);
        }
        return trimTo(transcript, 160);
    }

    private String pickDetail(Flashcard card, String answer) {
        String query = cardText(card);
        String summary = readableSummary();
        String best = bestMatchingSentence(summary, query);
        if (!best.isEmpty() && !best.equals(answer)) {
            return trimTo(best, 220);
        }
        if (lecture != null && lecture.getKeyPoints() != null) {
            for (String line : lecture.getKeyPoints().split("\\n")) {
                String trimmed = line.trim();
                if (!trimmed.isEmpty() && !trimmed.equals(answer)) {
                    return trimTo(trimmed, 180);
                }
            }
        }
        return "";
    }

    private String cardText(Flashcard card) {
        String question = card.getQuestion() == null ? "" : card.getQuestion();
        String answer = card.getAnswer() == null ? "" : card.getAnswer();
        return question + answer;
    }

    private String readableSummary() {
        if (lecture == null || lecture.getSummary() == null) {
            return "";
        }
        String text = lecture.getSummary().replace("**", "").replace("`", "");
        text = text.replaceAll("(?m)^#{1,6}\\s*", "")
                .replaceAll("(?m)^\\s*>\\s?", "")
                .replaceAll("(?m)^\\s*[-*]\\s+", "");
        return text.trim();
    }

    private String readableKeywords() {
        if (lecture == null || lecture.getKeywords() == null) {
            return "";
        }
        List<String> list = new ArrayList<>();
        for (String item : lecture.getKeywords().split("[\\n,，、;；]")) {
            String trimmed = item.trim();
            if (!trimmed.isEmpty() && !list.contains(trimmed)) {
                list.add(trimmed);
            }
            if (list.size() >= 3) {
                break;
            }
        }
        return TextUtils.join("、", list);
    }

    private String firstMeaningfulLine(String text) {
        for (String line : text.split("\\n")) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) {
                return trimmed;
            }
        }
        return "";
    }

    private String bestMatchingSentence(String source, String query) {
        if (source == null || source.isEmpty()) {
            return "";
        }
        Set<String> queryGrams = bigrams(query);
        if (queryGrams.isEmpty()) {
            return "";
        }
        String best = "";
        int bestScore = 0;
        for (String raw : source.split("[。！？!?\\n]+")) {
            String sentence = raw.trim();
            if (sentence.length() < 6) {
                continue;
            }
            Set<String> grams = bigrams(sentence);
            int score = 0;
            for (String gram : grams) {
                if (queryGrams.contains(gram)) {
                    score++;
                }
            }
            if (score > bestScore) {
                bestScore = score;
                best = sentence;
            }
        }
        return best;
    }

    private Set<String> bigrams(String text) {
        Set<String> grams = new HashSet<>();
        if (text == null) {
            return grams;
        }
        String compact = text.replaceAll("[\\s\\p{Punct}，。！？、；：“”‘’（）《》【】]", "");
        for (int i = 0; i + 1 < compact.length(); i++) {
            grams.add(compact.substring(i, i + 2));
        }
        return grams;
    }

    private String trimTo(String text, int maxLength) {
        if (text == null) {
            return "";
        }
        String trimmed = text.trim();
        if (trimmed.length() <= maxLength) {
            return trimmed;
        }
        return trimmed.substring(0, maxLength) + "…";
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
