package com.classnote.app.ui.search;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.LinearLayout;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.classnote.app.R;
import com.classnote.app.data.local.LectureRepository;
import com.classnote.app.model.Lecture;
import com.classnote.app.ui.note.NoteActivity;
import com.classnote.app.ui.note.NoteAdapter;
import com.classnote.app.util.AppExecutors;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

@SuppressLint("NotifyDataSetChanged")
public class SearchActivity extends AppCompatActivity {

    public static final String EXTRA_QUERY = "query";

    private static final String PREFS = "search_history_prefs";
    private static final String KEY_HISTORY = "history";
    private static final int MAX_HISTORY = 20;

    private LectureRepository repository;
    private NoteAdapter adapter;
    private TextView tvEmpty;
    private TextView tvCount;
    private EditText etSearch;
    private int searchToken;
    private final List<String> history = new ArrayList<>();
    private HistoryAdapter historyAdapter;
    private View panelHistory;
    private View rowHistoryHeader;
    private View btnClearHistory;
    private TextView tvHistoryEmpty;
    private String currentQuery = "";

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

        panelHistory = findViewById(R.id.panelSearchHistory);
        rowHistoryHeader = findViewById(R.id.rowSearchHistoryHeader);
        btnClearHistory = findViewById(R.id.btnSearchClearHistory);
        tvHistoryEmpty = findViewById(R.id.tvSearchHistoryEmpty);
        RecyclerView historyRecycler = findViewById(R.id.rvSearchHistory);

        loadHistory();
        historyAdapter = new HistoryAdapter(history, this::applyHistoryKeyword, this::deleteHistoryAt);
        historyRecycler.setLayoutManager(new LinearLayoutManager(this));
        historyRecycler.setAdapter(historyAdapter);
        renderHistory();

        btnBack.setOnClickListener(v -> finish());
        btnClearHistory.setOnClickListener(v -> {
            if (history.isEmpty()) {
                return;
            }
            history.clear();
            saveHistory();
            renderHistory();
        });
        btnClear.setOnClickListener(v -> etSearch.setText(""));
        adapter = new NoteAdapter(lecture -> {
            //步骤1：点开搜索结果时把当前关键字记入历史
            recordHistory(currentQuery);
            Intent intent = new Intent(this, NoteActivity.class);
            intent.putExtra(NoteActivity.EXTRA_LECTURE_ID, lecture.getId());
            startActivity(intent);
        });
        adapter.setShowCollection(true);
        recyclerView.setLayoutManager(new LinearLayoutManager(this));
        recyclerView.setAdapter(adapter);

        etSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                recordHistory(currentQuery);
                return true;
            }
            return false;
        });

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
        currentQuery = query == null ? "" : query.trim();
        //步骤1：关键字为空时显示「搜索历史」面板，不查库、不显示笔记
        if (currentQuery.isEmpty()) {
            adapter.submit(new ArrayList<Lecture>());
            tvCount.setVisibility(View.GONE);
            tvEmpty.setVisibility(View.GONE);
            if (panelHistory != null) {
                panelHistory.setVisibility(View.VISIBLE);
            }
            renderHistory();
            return;
        }
        if (panelHistory != null) {
            panelHistory.setVisibility(View.GONE);
        }
        AppExecutors.get().io(() -> {
            List<Lecture> lectures = repository.searchLectures(query);
            AppExecutors.get().main(() -> {
                if (isFinishing() || isDestroyed() || token != searchToken) {
                    return;
                }
                adapter.submit(lectures);
                tvCount.setVisibility(View.VISIBLE);
                tvCount.setText(getString(R.string.ui_search_result_count, lectures.size()));
                tvEmpty.setVisibility(lectures.isEmpty() ? View.VISIBLE : View.GONE);
            });
        });
    }

    // ==================== 搜索历史 ====================

    private void loadHistory() {
        history.clear();
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String json = prefs.getString(KEY_HISTORY, "");
        if (json == null || json.isEmpty()) {
            return;
        }
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                String item = array.optString(i, "").trim();
                if (!item.isEmpty() && !history.contains(item)) {
                    history.add(item);
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void saveHistory() {
        JSONArray array = new JSONArray();
        for (String item : history) {
            array.put(item);
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY_HISTORY, array.toString()).apply();
    }

    /** 记录一次搜索：去重后插到最前，超出上限丢弃最旧的。 */
    private void recordHistory(String keyword) {
        String text = keyword == null ? "" : keyword.trim();
        if (text.isEmpty()) {
            return;
        }
        history.remove(text);
        history.add(0, text);
        while (history.size() > MAX_HISTORY) {
            history.remove(history.size() - 1);
        }
        saveHistory();
        renderHistory();
    }

    /** 刷新搜索历史区域的显隐：没有历史时显示「暂无搜索结果」。 */
    private void renderHistory() {
        if (historyAdapter == null || panelHistory == null) {
            return;
        }
        historyAdapter.notifyDataSetChanged();
        boolean empty = history.isEmpty();
        rowHistoryHeader.setVisibility(empty ? View.GONE : View.VISIBLE);
        RecyclerView recycler = findViewById(R.id.rvSearchHistory);
        recycler.setVisibility(empty ? View.GONE : View.VISIBLE);
        tvHistoryEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
    }

    private void applyHistoryKeyword(String keyword) {
        etSearch.setText(keyword);
        etSearch.setSelection(etSearch.getText().length());
    }

    private void deleteHistoryAt(int index) {
        if (index < 0 || index >= history.size()) {
            return;
        }
        history.remove(index);
        saveHistory();
        renderHistory();
    }

    private interface HistoryClickListener {
        void onKeywordClick(String keyword);
    }

    private interface HistoryDeleteListener {
        void onDelete(int index);
    }

    private static final class HistoryAdapter extends RecyclerView.Adapter<HistoryAdapter.Holder> {
        private final List<String> items;
        private final HistoryClickListener clickListener;
        private final HistoryDeleteListener deleteListener;

        HistoryAdapter(List<String> items, HistoryClickListener clickListener,
                       HistoryDeleteListener deleteListener) {
            this.items = items;
            this.clickListener = clickListener;
            this.deleteListener = deleteListener;
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_search_history, parent, false);
            return new Holder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            String keyword = items.get(position);
            holder.tvKeyword.setText(keyword);
            holder.itemView.setOnClickListener(v -> clickListener.onKeywordClick(keyword));
            holder.btnDelete.setOnClickListener(v -> {
                int pos = holder.getBindingAdapterPosition();
                if (pos != RecyclerView.NO_POSITION) {
                    deleteListener.onDelete(pos);
                }
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        static final class Holder extends RecyclerView.ViewHolder {
            final TextView tvKeyword;
            final ImageButton btnDelete;

            Holder(View itemView) {
                super(itemView);
                tvKeyword = itemView.findViewById(R.id.tvHistoryKeyword);
                btnDelete = itemView.findViewById(R.id.btnHistoryDelete);
            }
        }
    }
}