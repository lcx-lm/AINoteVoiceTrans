package com.classnote.app.ui.search;

import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.classnote.app.R;
import com.classnote.app.data.local.LectureRepository;
import com.classnote.app.model.Lecture;
import com.classnote.app.ui.note.NoteActivity;
import com.classnote.app.ui.note.NoteAdapter;
import com.classnote.app.util.AppExecutors;

import java.util.List;

public class SearchActivity extends AppCompatActivity {

    public static final String EXTRA_QUERY = "query";

    private LectureRepository repository;
    private NoteAdapter adapter;
    private TextView tvEmpty;
    private TextView tvCount;
    private EditText etSearch;
    private int searchToken;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_search);

        repository = LectureRepository.get(this);
        ImageButton btnBack = findViewById(R.id.btnSearchBack);
        ImageButton btnClear = findViewById(R.id.btnClearSearch);
        etSearch = findViewById(R.id.etSearch);
        tvEmpty = findViewById(R.id.tvSearchEmpty);
        tvCount = findViewById(R.id.tvSearchResultCount);
        RecyclerView recyclerView = findViewById(R.id.rvSearchResults);

        btnBack.setOnClickListener(v -> finish());
        btnClear.setOnClickListener(v -> etSearch.setText(""));
        adapter = new NoteAdapter(lecture -> {
            Intent intent = new Intent(this, NoteActivity.class);
            intent.putExtra(NoteActivity.EXTRA_LECTURE_ID, lecture.getId());
            startActivity(intent);
        });
        adapter.setShowCollection(true);
        recyclerView.setLayoutManager(new LinearLayoutManager(this));
        recyclerView.setAdapter(adapter);

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                search(s == null ? "" : s.toString().trim());
            }
        });
        String initialQuery = getIntent().getStringExtra(EXTRA_QUERY);
        if (initialQuery != null && !initialQuery.trim().isEmpty()) {
            etSearch.setText(initialQuery.trim());
            etSearch.setSelection(etSearch.getText().length());
        } else {
            search("");
        }
    }

    private void search(String query) {
        int token = ++searchToken;
        AppExecutors.get().io(() -> {
            List<Lecture> lectures = repository.searchLectures(query);
            AppExecutors.get().main(() -> {
                if (isFinishing() || isDestroyed() || token != searchToken) {
                    return;
                }
                adapter.submit(lectures);
                tvCount.setText(getString(R.string.ui_search_result_count, lectures.size()));
                boolean empty = lectures.isEmpty() && !query.isEmpty();
                tvEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
            });
        });
    }
}
