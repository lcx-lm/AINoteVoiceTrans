package com.classnote.app.ui.collection;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.classnote.app.R;
import com.classnote.app.data.local.LectureRepository;
import com.classnote.app.model.Collection;
import com.classnote.app.model.Lecture;
import com.classnote.app.ui.note.NoteActivity;
import com.classnote.app.ui.note.NoteAdapter;
import com.classnote.app.util.AppExecutors;

import java.util.List;

public class LectureListActivity extends AppCompatActivity {

    public static final String EXTRA_COLLECTION_ID = "collection_id";

    private LectureRepository repository;
    private NoteAdapter adapter;
    private TextView tvTitle;
    private TextView tvCount;
    private TextView tvEmpty;
    private long collectionId;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_lecture_list);

        repository = LectureRepository.get(this);
        collectionId = getIntent().getLongExtra(EXTRA_COLLECTION_ID, -1L);
        ImageButton btnBack = findViewById(R.id.btnLectureListBack);
        tvTitle = findViewById(R.id.tvLectureListTitle);
        tvCount = findViewById(R.id.tvLectureListCount);
        tvEmpty = findViewById(R.id.tvLectureListEmpty);
        RecyclerView recyclerView = findViewById(R.id.rvCollectionLectures);

        btnBack.setOnClickListener(v -> finish());
        adapter = new NoteAdapter(lecture -> {
            Intent intent = new Intent(this, NoteActivity.class);
            intent.putExtra(NoteActivity.EXTRA_LECTURE_ID, lecture.getId());
            startActivity(intent);
        });
        adapter.setOnNoteLongClickListener(this::showNoteMenu);
        findViewById(R.id.tvLectureListImport).setOnClickListener(v -> showImportNotesDialog());
        recyclerView.setLayoutManager(new LinearLayoutManager(this));
        recyclerView.setAdapter(adapter);
    }

    private void showNoteMenu(Lecture lecture) {
        String[] items = {"移出当前笔记集", "删除笔记"};
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(lecture.getTitle())
                .setItems(items, (dialog, which) -> {
                    if (which == 0) {
                        AppExecutors.get().io(() -> {
                            repository.setLectureCollection(lecture.getId(),
                                    repository.getDefaultCollectionId());
                            AppExecutors.get().main(() -> {
                                if (isFinishing() || isDestroyed()) {
                                    return;
                                }
                                load();
                            });
                        });
                    } else {
                        AppExecutors.get().io(() -> {
                            repository.deleteLecture(lecture.getId());
                            AppExecutors.get().main(() -> {
                                if (isFinishing() || isDestroyed()) {
                                    return;
                                }
                                load();
                            });
                        });
                    }
                })
                .show();
    }

    /** 导入笔记：底部圆角弹层（标题 + 副标题；笔记卡片带圆圈可多选；底部 取消 / 移入(N)）。 */
    private void showImportNotesDialog() {
        AppExecutors.get().io(() -> {
            List<Lecture> all = repository.listLectures(false);
            List<Lecture> candidates = new java.util.ArrayList<>();
            for (Lecture lecture : all) {
                if (lecture.getCollectionId() != collectionId) {
                    candidates.add(lecture);
                }
            }
            AppExecutors.get().main(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (candidates.isEmpty()) {
                    android.widget.Toast.makeText(this,
                            R.string.collection_import_empty, android.widget.Toast.LENGTH_SHORT).show();
                    return;
                }
                showImportSheet(candidates);
            });
        });
    }

    @SuppressLint("InflateParams")
    private void showImportSheet(final List<Lecture> candidates) {
        android.app.Dialog dialog = new android.app.Dialog(this, android.R.style.Theme_Translucent_NoTitleBar);
        View sheetView = LayoutInflater.from(this).inflate(R.layout.dialog_import_notes, null);
        dialog.setContentView(sheetView);
        //步骤1：show 之前不要再 setLayout(WRAP_CONTENT)，否则窗口会先按默认尺寸绘制一帧再重排，看起来抖动
        android.view.Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
            window.setGravity(android.view.Gravity.BOTTOM);
            android.view.WindowManager.LayoutParams lp = window.getAttributes();
            lp.dimAmount = 0.35f;
            window.setAttributes(lp);
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        dialog.setCanceledOnTouchOutside(true);

        final LinearLayout listContainer = sheetView.findViewById(R.id.ll_import_list);
        final TextView btnCancel = sheetView.findViewById(R.id.btn_import_cancel);
        final TextView btnConfirm = sheetView.findViewById(R.id.btn_import_confirm);
        final java.util.Set<Long> picked = new java.util.LinkedHashSet<>();

        for (int i = 0; i < candidates.size(); i++) {
            final Lecture lecture = candidates.get(i);
            View card = LayoutInflater.from(this).inflate(R.layout.item_import_note, listContainer, false);
            TextView tvBadge = card.findViewById(R.id.tvImportBadge);
            TextView tvTitle = card.findViewById(R.id.tvImportTitle);
            TextView tvDate = card.findViewById(R.id.tvImportDate);
            TextView tvCheck = card.findViewById(R.id.tvImportCheck);
            HorizontalScrollView scrollKeywords = card.findViewById(R.id.scrollImportKeywords);
            LinearLayout containerKeywords = card.findViewById(R.id.containerImportKeywords);

            tvBadge.setText(typeBadge(lecture.getType()));
            tvTitle.setText(lecture.getTitle());
            java.text.SimpleDateFormat format = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.CHINA);
            long timeMillis = lecture.getUpdatedAt() > 0 ? lecture.getUpdatedAt() : lecture.getCreatedAt();
            tvDate.setText(format.format(new java.util.Date(timeMillis)));

            //关键词胶囊
            containerKeywords.removeAllViews();
            String keywords = lecture.getKeywords();
            int added = 0;
            if (keywords != null && !keywords.trim().isEmpty()) {
                String[] parts = keywords.split("[\\n,，、;；]");
                for (String part : parts) {
                    String keyword = part.trim();
                    if (keyword.isEmpty()) {
                        continue;
                    }
                    TextView chip = new TextView(this);
                    chip.setText(keyword);
                    chip.setTextSize(11);
                    chip.setTextColor(getColor(R.color.primary_dark));
                    chip.setBackgroundResource(R.drawable.bg_keyword_chip);
                    chip.setIncludeFontPadding(false);
                    chip.setSingleLine(true);
                    int padH = dp(10);
                    int padV = dp(4);
                    chip.setPadding(padH, padV, padH, padV);
                    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    params.setMarginEnd(dp(6));
                    containerKeywords.addView(chip, params);
                    added++;
                }
            }
            scrollKeywords.setVisibility(added == 0 ? View.GONE : View.VISIBLE);

            final TextView checkView = tvCheck;
            card.setOnClickListener(v -> {
                if (picked.contains(lecture.getId())) {
                    picked.remove(lecture.getId());
                } else {
                    picked.add(lecture.getId());
                }
                boolean on = picked.contains(lecture.getId());
                checkView.setBackgroundResource(on
                        ? R.drawable.bg_import_check_circle_on : R.drawable.bg_import_check_circle);
                checkView.setText(on ? "✓" : "");
                btnConfirm.setEnabled(!picked.isEmpty());
                btnConfirm.setAlpha(picked.isEmpty() ? 0.6f : 1f);
                btnConfirm.setText(getString(R.string.collection_import_confirm, picked.size()));
            });
            listContainer.addView(card);
        }

        btnConfirm.setEnabled(false);
        btnConfirm.setAlpha(0.6f);
        btnConfirm.setText(getString(R.string.collection_import_confirm, 0));
        btnCancel.setOnClickListener(v -> dialog.dismiss());
        btnConfirm.setOnClickListener(v -> {
            if (picked.isEmpty()) {
                return;
            }
            final int moved = picked.size();
            AppExecutors.get().io(() -> {
                for (Lecture lecture : candidates) {
                    if (picked.contains(lecture.getId())) {
                        repository.setLectureCollection(lecture.getId(), collectionId);
                    }
                }
                AppExecutors.get().main(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    android.widget.Toast.makeText(this,
                            getString(R.string.collection_import_done, moved),
                            android.widget.Toast.LENGTH_SHORT).show();
                    load();
                });
            });
            dialog.dismiss();
        });
        dialog.show();
        //步骤2：等窗口真正显示后再定宽高，一次到位不抖动
        android.view.Window shownWindow = dialog.getWindow();
        if (shownWindow != null) {
            shownWindow.setLayout(android.view.WindowManager.LayoutParams.MATCH_PARENT,
                    android.view.WindowManager.LayoutParams.WRAP_CONTENT);
        }
    }

    private String typeBadge(String type) {
        if ("doc".equals(type)) {
            return "档";
        }
        if ("text".equals(type)) {
            return "文";
        }
        if ("image".equals(type)) {
            return "图";
        }
        return "音";
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onResume() {
        super.onResume();
        load();
    }

    private void load() {
        AppExecutors.get().io(() -> {
            Collection collection = repository.getCollection(collectionId);
            List<Lecture> lectures = collection == null
                    ? repository.listLectures(false)
                    : repository.listLecturesByCollection(collectionId);
            AppExecutors.get().main(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (collection != null) {
                    tvTitle.setText(collection.getName());
                }
                adapter.submit(lectures);
                tvCount.setText(getString(R.string.collections_note_count, lectures.size()));
                tvEmpty.setVisibility(lectures.isEmpty() ? View.VISIBLE : View.GONE);
            });
        });
    }
}

