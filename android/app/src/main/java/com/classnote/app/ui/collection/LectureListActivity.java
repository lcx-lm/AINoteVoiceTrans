package com.classnote.app.ui.collection;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageButton;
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
                String[] titles = new String[candidates.size()];
                final boolean[] checked = new boolean[candidates.size()];
                for (int i = 0; i < candidates.size(); i++) {
                    titles[i] = candidates.get(i).getTitle();
                }
                new androidx.appcompat.app.AlertDialog.Builder(this)
                        .setTitle(R.string.collection_import_notes)
                        .setMultiChoiceItems(titles, checked,
                                (dialog, which, isChecked) -> checked[which] = isChecked)
                        .setNegativeButton(R.string.collection_import_cancel, null)
                        .setPositiveButton(R.string.collection_import_confirm, (dialog, which) -> {
                            int count = 0;
                            for (int i = 0; i < checked.length; i++) {
                                if (checked[i]) {
                                    count++;
                                }
                            }
                            if (count == 0) {
                                return;
                            }
                            final int moved = count;
                            AppExecutors.get().io(() -> {
                                for (int i = 0; i < checked.length; i++) {
                                    if (checked[i]) {
                                        repository.setLectureCollection(
                                                candidates.get(i).getId(), collectionId);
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
                        })
                        .show();
            });
        });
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

