package com.classnote.app;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.classnote.app.capability.ImportHelper;
import com.classnote.app.data.local.AppPreferences;
import com.classnote.app.data.local.LectureRepository;
import com.classnote.app.data.local.StudyMaterialPrefetcher;
import com.classnote.app.data.remote.LectureProcessingManager;
import com.classnote.app.model.Collection;
import com.classnote.app.model.Lecture;
import com.classnote.app.ui.auth.LoginActivity;
import com.classnote.app.ui.collection.CollectionAdapter;
import com.classnote.app.ui.collection.CollectionSheet;
import com.classnote.app.ui.collection.LectureListActivity;
import com.classnote.app.ui.message.MessageActivity;
import com.classnote.app.ui.note.NoteActivity;
import com.classnote.app.ui.note.NoteAdapter;
import com.classnote.app.ui.record.RecordActivity;
import com.classnote.app.ui.record.RecordingRecovery;
import com.classnote.app.ui.search.SearchActivity;
import com.classnote.app.ui.settings.SettingsActivity;
import com.classnote.app.ui.widget.NavWaveformView;
import com.classnote.app.ui.xiaoling.XiaolingActivity;
import com.classnote.app.util.AppExecutors;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.switchmaterial.SwitchMaterial;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class MainActivity extends AppCompatActivity {

    private static final int TAB_ALL = 0;
    private static final int TAB_FAV = 1;
    private static final int TAB_COLLECTION = 2;

    private static final String TYPE_ALL = "all";
    private static final String TYPE_VOICE = "voice";
    private static final String TYPE_IMAGE = "image";
    private static final String TYPE_TEXT = "text";
    private static final String TYPE_DOC = "doc";
    private static final String TYPE_MIXED = "mixed";
    private static final String TYPE_CARD = "card";

    private AppPreferences preferences;
    private LectureRepository repository;
    private NoteAdapter noteAdapter;
    private CollectionAdapter collectionAdapter;
    private RecyclerView recyclerView;
    private View layoutTabAll;
    private ImageButton btnFilter;
    private TextView tvTabAll;
    private TextView tvTabFav;
    private TextView tvTabCollection;
    private TextView tvRecentHeader;
    private View layoutEmpty;
    private TextView btnCreateCollection;
    private LinearLayout llSelectionBar;
    private TextView tvSelectionCount;

    private final List<Lecture> currentLectures = new ArrayList<>();
    private int currentTab = TAB_ALL;
    private int sortMode = 0; // 0 更新时间，1 创建时间
    private final Set<String> selectedTypes = new HashSet<>();
    private boolean showSummary = true;
    private boolean showTypeIcon = true;
    private boolean multiSelectMode;
    private boolean initialized;

    private ActivityResultLauncher<String[]> audioPicker;
    private ActivityResultLauncher<String[]> docPicker;
    private ActivityResultLauncher<String[]> packagePicker;
    private ActivityResultLauncher<String> collectionCoverPicker;
    private CollectionSheet collectionSheet;

    private static final long NAV_WAVE_POLL_MS = 100L;
    private final Handler navWaveHandler = new Handler(Looper.getMainLooper());
    private ImageView navRecordMic;
    private NavWaveformView navRecordWave;
    private boolean navWavePolling;
    private boolean recoveryDialogShown;
    private int recoveryRetryCount;
    private boolean activityResumed;
    private boolean notesPollScheduled;
    private static final long NOTES_POLL_MS = 1000L;
    private final Runnable notesPollRunnable = () -> {
        notesPollScheduled = false;
        if (activityResumed && preferences.isLoggedIn()) {
            loadData();
        }
    };

    private final Runnable navWaveRunnable = new Runnable() {
        @Override
        public void run() {
            updateNavRecordingIndicator();
            if (navWavePolling && RecordActivity.isRecordingActive()) {
                navWaveHandler.postDelayed(this, NAV_WAVE_POLL_MS);
            } else {
                navWavePolling = false;
            }
        }
    };

    private final Runnable recoveryCheckRunnable = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed() || !initialized || !preferences.isLoggedIn()) {
                return;
            }
            if (recoveryDialogShown) {
                return;
            }
            if (RecordActivity.isRecordingActive()) {
                // 从录音页返回时，RecordActivity 的 onDestroy 可能稍晚于首页 onResume
                if (recoveryRetryCount < 6) {
                    recoveryRetryCount++;
                    navWaveHandler.postDelayed(this, 250L);
                }
                return;
            }
            recoveryDialogShown = RecordingRecovery.showIfAvailable(MainActivity.this, null);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        preferences = new AppPreferences(this);
        registerImportLaunchers();
        if (!preferences.isLoggedIn()) {
            openLogin();
            return;
        }

        setContentView(R.layout.activity_main);
        repository = LectureRepository.get(this);
        collectionSheet = new CollectionSheet(this, repository,
                () -> collectionCoverPicker.launch("image/*"), () -> {
            loadCollections();
            loadData();
        });
        StudyMaterialPrefetcher.start(this);
        initialized = true;

        recyclerView = findViewById(R.id.rvLectures);
        layoutTabAll = findViewById(R.id.layoutTabAll);
        btnFilter = findViewById(R.id.btnFilter);
        tvTabAll = findViewById(R.id.tvTabAll);
        tvTabFav = findViewById(R.id.tvTabFav);
        tvTabCollection = findViewById(R.id.tvTabCollection);
        tvRecentHeader = findViewById(R.id.tvRecentHeader);
        layoutEmpty = findViewById(R.id.layoutEmpty);
        btnCreateCollection = findViewById(R.id.btnCreateCollection);
        llSelectionBar = findViewById(R.id.llSelectionBar);
        tvSelectionCount = findViewById(R.id.tvSelectionCount);

        recyclerView.setLayoutManager(new LinearLayoutManager(this));
        noteAdapter = new NoteAdapter(lecture -> {
            Intent intent = new Intent(this, NoteActivity.class);
            intent.putExtra(NoteActivity.EXTRA_LECTURE_ID, lecture.getId());
            startActivity(intent);
        });
        noteAdapter.setShowCollection(true);
        noteAdapter.setOnFavoriteClickListener(this::toggleFavorite);
        noteAdapter.setOnNoteLongClickListener(this::showNoteActionsSheet);
        noteAdapter.setOnSelectionChangedListener(this::updateSelectionBar);
        collectionAdapter = new CollectionAdapter(collection -> {
            Intent intent = new Intent(this, LectureListActivity.class);
            intent.putExtra(LectureListActivity.EXTRA_COLLECTION_ID, collection.getId());
            startActivity(intent);
        });
        collectionAdapter.setOnCollectionLongClickListener(this::showCollectionActions);

        findViewById(R.id.btnSearch).setOnClickListener(v ->
                startActivity(new Intent(this, SearchActivity.class)));
        findViewById(R.id.btnMessages).setOnClickListener(v ->
                startActivity(new Intent(this, MessageActivity.class)));
        layoutTabAll.setOnClickListener(v -> switchTab(TAB_ALL));
        tvTabFav.setOnClickListener(v -> switchTab(TAB_FAV));
        tvTabCollection.setOnClickListener(v -> switchTab(TAB_COLLECTION));
        findViewById(R.id.btnFilter).setOnClickListener(v -> showFilterSheet());
        btnCreateCollection.setOnClickListener(v -> showCreateCollectionDialog());

        findViewById(R.id.tvSelectionCancel).setOnClickListener(v -> exitMultiSelect());
        findViewById(R.id.tvSelectionDelete).setOnClickListener(v -> confirmDeleteSelected());

        findViewById(R.id.navNotes).setOnClickListener(v -> switchTab(TAB_ALL));
        findViewById(R.id.navAi).setOnClickListener(v ->
                startActivity(new Intent(this, XiaolingActivity.class)));
        navRecordMic = findViewById(R.id.navRecordMic);
        navRecordWave = findViewById(R.id.navRecordWave);
        findViewById(R.id.navRecord).setOnClickListener(v -> {
            Intent intent = new Intent(this, RecordActivity.class);
            if (RecordActivity.isRecordingActive()) {
                intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            }
            startActivity(intent);
        });
        findViewById(R.id.navMore).setOnClickListener(v -> showMoreSheet());
        findViewById(R.id.navMine).setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class)));

        updateTabStyle();
        loadData();
    }

    private void registerImportLaunchers() {
        audioPicker = registerForActivityResult(
                new ActivityResultContracts.OpenDocument(), this::handleAudioPicked);
        docPicker = registerForActivityResult(
                new ActivityResultContracts.OpenDocument(), this::handleDocumentPicked);
        packagePicker = registerForActivityResult(
                new ActivityResultContracts.OpenDocument(), this::handlePackagePicked);
        collectionCoverPicker = registerForActivityResult(
                new ActivityResultContracts.GetContent(),
                uri -> {
                    if (collectionSheet != null) {
                        collectionSheet.onCoverPicked(uri);
                    }
                });
    }

    @Override
    protected void onResume() {
        super.onResume();
        activityResumed = true;
        if (initialized && preferences.isLoggedIn()) {
            LectureProcessingManager.getInstance(this).resumePending();
            loadData();
        }
        startNavWavePolling();
        navWaveHandler.removeCallbacks(recoveryCheckRunnable);
        recoveryRetryCount = 0;
        navWaveHandler.postDelayed(recoveryCheckRunnable, 350L);
    }

    @Override
    protected void onPause() {
        super.onPause();
        activityResumed = false;
        navWavePolling = false;
        recoveryDialogShown = false;
        recoveryRetryCount = 0;
        navWaveHandler.removeCallbacks(navWaveRunnable);
        navWaveHandler.removeCallbacks(recoveryCheckRunnable);
        navWaveHandler.removeCallbacks(notesPollRunnable);
        notesPollScheduled = false;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        navWaveHandler.removeCallbacks(navWaveRunnable);
        navWaveHandler.removeCallbacks(recoveryCheckRunnable);
        navWaveHandler.removeCallbacks(notesPollRunnable);
    }

    private void scheduleNotesPollIfNeeded(List<Lecture> lectures) {
        boolean hasProcessing = false;
        if (lectures != null) {
            for (Lecture lecture : lectures) {
                if (lecture.isProcessing()) {
                    hasProcessing = true;
                    break;
                }
            }
        }
        if (hasProcessing && activityResumed && !notesPollScheduled) {
            notesPollScheduled = true;
            navWaveHandler.postDelayed(notesPollRunnable, NOTES_POLL_MS);
        }
    }

    /** 首页底部录音入口：未录音显示麦克风，后台录音中显示跟随声音起伏的 5 根线条。 */
    private void startNavWavePolling() {
        navWaveHandler.removeCallbacks(navWaveRunnable);
        navWavePolling = RecordActivity.isRecordingActive();
        updateNavRecordingIndicator();
        if (navWavePolling) {
            navWaveHandler.postDelayed(navWaveRunnable, NAV_WAVE_POLL_MS);
        }
    }

    private void updateNavRecordingIndicator() {
        if (navRecordMic == null || navRecordWave == null) {
            return;
        }
        if (RecordActivity.isRecordingActive()) {
            navRecordMic.setVisibility(View.GONE);
            navRecordWave.setVisibility(View.VISIBLE);
            navRecordWave.pushLevel(RecordActivity.getLiveWaveLevel());
        } else {
            navRecordMic.setVisibility(View.VISIBLE);
            navRecordWave.setVisibility(View.GONE);
            navRecordWave.reset();
        }
    }

    private void switchTab(int tab) {
        if (currentTab == tab) {
            recyclerView.smoothScrollToPosition(0);
            return;
        }
        exitMultiSelect();
        currentTab = tab;
        updateTabStyle();
        loadData();
    }

    private void updateTabStyle() {
        boolean allSelected = currentTab == TAB_ALL;
        layoutTabAll.setSelected(allSelected);
        applyTabStyle(tvTabAll, allSelected);
        applyTabStyle(tvTabFav, currentTab == TAB_FAV);
        applyTabStyle(tvTabCollection, currentTab == TAB_COLLECTION);
        btnFilter.setImageTintList(ColorStateList.valueOf(ContextCompat.getColor(this,
                allSelected ? R.color.primary_dark : R.color.text_secondary)));
        if (currentTab == TAB_ALL) {
            tvRecentHeader.setText(R.string.ui_home_recent);
        } else if (currentTab == TAB_FAV) {
            tvRecentHeader.setText(R.string.home_tab_fav);
        } else {
            tvRecentHeader.setText(R.string.ui_home_tab_collection);
        }
        btnCreateCollection.setVisibility(
                currentTab == TAB_COLLECTION ? View.VISIBLE : View.GONE);
    }

    private void applyTabStyle(TextView tab, boolean selected) {
        tab.setSelected(selected);
        tab.setTextColor(ContextCompat.getColor(this,
                selected ? R.color.primary_dark : R.color.text_secondary));
        tab.getPaint().setFakeBoldText(selected);
        tab.invalidate();
    }

    private void loadData() {
        if (currentTab == TAB_COLLECTION) {
            loadCollections();
        } else {
            loadLectures();
        }
    }

    private void loadLectures() {
        boolean favoritesOnly = currentTab == TAB_FAV;
        AppExecutors.get().io(() -> {
            List<Lecture> lectures = repository.listLectures(favoritesOnly);
            List<Lecture> filtered = filterLectures(lectures);
            sortLectures(filtered);
            AppExecutors.get().main(() -> {
                if (isFinishing() || isDestroyed() || currentTab == TAB_COLLECTION) {
                    return;
                }
                currentLectures.clear();
                currentLectures.addAll(filtered);
                noteAdapter.setShowSummary(showSummary);
                noteAdapter.setShowTypeIcon(showTypeIcon);
                recyclerView.setAdapter(noteAdapter);
                noteAdapter.submit(filtered);
                //步骤1：收藏 tab 的空态提示与全部笔记不同
                if (layoutEmpty instanceof TextView) {
                    ((TextView) layoutEmpty).setText(favoritesOnly
                            ? R.string.home_empty_favorites : R.string.home_empty_notes);
                }
                layoutEmpty.setVisibility(filtered.isEmpty() ? View.VISIBLE : View.GONE);
                updateSelectionBar();
                scheduleNotesPollIfNeeded(filtered);
            });
        });
    }

    private List<Lecture> filterLectures(List<Lecture> lectures) {
        if (selectedTypes.isEmpty()) {
            return new ArrayList<>(lectures);
        }
        List<Lecture> result = new ArrayList<>();
        for (Lecture lecture : lectures) {
            String type = lecture.getType();
            if (selectedTypes.contains(TYPE_VOICE) && "voice".equals(type)) {
                result.add(lecture);
            } else if (selectedTypes.contains(TYPE_DOC) && "doc".equals(type)) {
                result.add(lecture);
            } else if (selectedTypes.contains(TYPE_TEXT) && "text".equals(type)) {
                result.add(lecture);
            } else if (selectedTypes.contains(TYPE_IMAGE) && "image".equals(type)) {
                result.add(lecture);
            } else if (selectedTypes.contains(TYPE_MIXED) && "mixed".equals(type)) {
                result.add(lecture);
            } else if (selectedTypes.contains(TYPE_CARD) && "card".equals(type)) {
                result.add(lecture);
            }
        }
        return result;
    }

    private void sortLectures(List<Lecture> lectures) {
        if (sortMode == 0) {
            Collections.sort(lectures, (a, b) -> Long.compare(b.getUpdatedAt(), a.getUpdatedAt()));
        } else {
            Collections.sort(lectures, (a, b) -> Long.compare(b.getCreatedAt(), a.getCreatedAt()));
        }
    }

    private void loadCollections() {
        AppExecutors.get().io(() -> {
            List<Collection> collections = repository.listCollections();
            AppExecutors.get().main(() -> {
                if (isFinishing() || isDestroyed() || currentTab != TAB_COLLECTION) {
                    return;
                }
                recyclerView.setAdapter(collectionAdapter);
                collectionAdapter.submit(collections);
                if (layoutEmpty instanceof TextView) {
                    ((TextView) layoutEmpty).setText(R.string.home_empty_notes);
                }
                layoutEmpty.setVisibility(collections.isEmpty() ? View.VISIBLE : View.GONE);
            });
        });
    }

    private void toggleFavorite(Lecture lecture) {
        boolean target = !lecture.isFavorite();
        AppExecutors.get().io(() -> {
            repository.setFavorite(lecture.getId(), target);
            AppExecutors.get().main(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                loadData();
            });
        });
    }

    // ==================== 筛选与排序 ====================

    private void showFilterSheet() {
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_filter, null);
        dialog.setContentView(view);

        LinearLayout containerTypes = view.findViewById(R.id.container_types);
        RadioButton rbUpdate = view.findViewById(R.id.rb_sort_update);
        RadioButton rbCreate = view.findViewById(R.id.rb_sort_create);
        SwitchMaterial swSummary = view.findViewById(R.id.sw_summary);
        SwitchMaterial swTypeIcon = view.findViewById(R.id.sw_type_icon);

        final String[][] typeOptions = {
                {TYPE_ALL, "全部"},
                {TYPE_VOICE, "语音"},
                {TYPE_DOC, "文档"}
        };
        final Set<String> draftTypes = new HashSet<>(selectedTypes);
        final TextView[] chips = new TextView[typeOptions.length];
        final boolean[] allSelected = {selectedTypes.isEmpty()};

        LinearLayout row1 = null;
        float density = getResources().getDisplayMetrics().density;

        for (int i = 0; i < typeOptions.length; i++) {
            final int index = i;
            if (i == 0 || i == 3) {
                LinearLayout newRow = new LinearLayout(this);
                newRow.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rowParams.topMargin = dp(4);
                containerTypes.addView(newRow, rowParams);
                row1 = newRow;
            }
            TextView chip = new TextView(this);
            chip.setText(typeOptions[i][1]);
            chip.setTextSize(13);
            chip.setGravity(android.view.Gravity.CENTER);
            chip.setSingleLine(true);
            chip.setBackgroundResource(R.drawable.bg_filter_chip);
            chip.setPadding(dp(4), 0, dp(4), 0);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(38), 1f);
            params.setMarginStart(dp(4));
            params.setMarginEnd(dp(4));
            params.topMargin = dp(4);
            chips[i] = chip;
            row1.addView(chip, params);
            chip.setOnClickListener(v -> {
                String key = typeOptions[index][0];
                if (TYPE_ALL.equals(key)) {
                    draftTypes.clear();
                    allSelected[0] = true;
                } else {
                    allSelected[0] = false;
                    if (draftTypes.contains(key)) {
                        draftTypes.remove(key);
                    } else {
                        draftTypes.add(key);
                    }
                }
                refreshTypeChips(chips, typeOptions, draftTypes, allSelected[0]);
            });
        }
        int remaining = (3 - typeOptions.length % 3) % 3;
        if (row1 != null) {
            for (int s = 0; s < remaining; s++) {
                View spacer = new View(this);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(38), 1f);
                params.setMarginStart(dp(4));
                params.setMarginEnd(dp(4));
                params.topMargin = dp(4);
                row1.addView(spacer, params);
            }
        }
        refreshTypeChips(chips, typeOptions, draftTypes, allSelected[0]);

        rbUpdate.setChecked(sortMode == 0);
        rbCreate.setChecked(sortMode == 1);
        swSummary.setChecked(showSummary);
        swTypeIcon.setChecked(showTypeIcon);

        view.findViewById(R.id.btn_filter_close).setOnClickListener(v -> dialog.dismiss());
        view.findViewById(R.id.btn_reset).setOnClickListener(v -> {
            draftTypes.clear();
            allSelected[0] = true;
            refreshTypeChips(chips, typeOptions, draftTypes, true);
            rbUpdate.setChecked(true);
            swSummary.setChecked(true);
            swTypeIcon.setChecked(true);
        });
        view.findViewById(R.id.btn_confirm).setOnClickListener(v -> {
            selectedTypes.clear();
            selectedTypes.addAll(draftTypes);
            sortMode = rbCreate.isChecked() ? 1 : 0;
            showSummary = swSummary.isChecked();
            showTypeIcon = swTypeIcon.isChecked();
            dialog.dismiss();
            loadData();
        });
        dialog.show();
    }

    private void refreshTypeChips(TextView[] chips, String[][] options,
                                  Set<String> draftTypes, boolean allSelected) {
        for (int i = 0; i < chips.length; i++) {
            TextView chip = chips[i];
            if (chip == null) {
                continue;
            }
            boolean active;
            if (TYPE_ALL.equals(options[i][0])) {
                active = allSelected;
            } else {
                active = !allSelected && draftTypes.contains(options[i][0]);
            }
            chip.setSelected(active);
            chip.setTextColor(getColor(active ? R.color.primary_dark : R.color.text_secondary));
            chip.getPaint().setFakeBoldText(active);
            chip.invalidate();
        }
    }

    // ==================== 长按菜单与多选 ====================

    private void showNoteActionsSheet(Lecture lecture) {
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_note_actions, null);
        dialog.setContentView(view);

        TextView tvTitle = view.findViewById(R.id.tv_sheet_title);
        TextView tvDate = view.findViewById(R.id.tv_sheet_date);
        TextView tvType = view.findViewById(R.id.tv_sheet_type);
        tvTitle.setText(lecture.getTitle());
        java.text.SimpleDateFormat format = new java.text.SimpleDateFormat(
                "yyyy-MM-dd HH:mm", java.util.Locale.CHINA);
        tvDate.setText(format.format(new java.util.Date(lecture.getCreatedAt())));
        tvType.setText(typeLabel(lecture.getType()));

        view.findViewById(R.id.row_rename).setOnClickListener(v -> {
            dialog.dismiss();
            showRenameDialog(lecture);
        });
        view.findViewById(R.id.row_add_collection).setOnClickListener(v -> {
            dialog.dismiss();
            showPickCollectionSheet(lecture);
        });
        view.findViewById(R.id.row_multi_select).setOnClickListener(v -> {
            dialog.dismiss();
            enterMultiSelect(lecture);
        });
        view.findViewById(R.id.row_delete).setOnClickListener(v -> {
            dialog.dismiss();
            confirmDeleteLecture(lecture);
        });
        view.findViewById(R.id.btn_sheet_close).setOnClickListener(v -> dialog.dismiss());
        dialog.show();
    }

    private String typeLabel(String type) {
        if ("doc".equals(type)) {
            return "文档笔记";
        }
        if ("text".equals(type)) {
            return "文字笔记";
        }
        if ("image".equals(type)) {
            return "图片笔记";
        }
        return "语音笔记";
    }

    private void showRenameDialog(Lecture lecture) {
        EditText input = new EditText(this);
        input.setText(lecture.getTitle());
        input.setSingleLine(true);
        input.setSelection(input.getText().length());
        int padding = dp(20);
        input.setPadding(padding, padding / 2, padding, padding / 2);
        new AlertDialog.Builder(this)
                .setTitle(R.string.note_action_rename)
                .setView(input)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) {
                        Toast.makeText(this, R.string.collections_name_empty, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    AppExecutors.get().io(() -> {
                        repository.updateTitle(lecture.getId(), name);
                        AppExecutors.get().main(() -> {
                            if (isFinishing() || isDestroyed()) {
                                return;
                            }
                            loadData();
                        });
                    });
                })
                .show();
    }

    private void showPickCollectionSheet(Lecture lecture) {
        AppExecutors.get().io(() -> {
            List<Collection> collections = repository.listCollections();
            AppExecutors.get().main(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                BottomSheetDialog dialog = new BottomSheetDialog(this);
                View view = LayoutInflater.from(this)
                        .inflate(R.layout.dialog_pick_collection, null);
                dialog.setContentView(view);
                TextView tvTitle = view.findViewById(R.id.tv_pick_title);
                tvTitle.setText(R.string.note_action_add_collection);
                LinearLayout list = view.findViewById(R.id.ll_pick_list);
                TextView tvEmpty = view.findViewById(R.id.tv_pick_empty);
                EditText etSearch = view.findViewById(R.id.et_pick_search);
                TextView tvSearch = view.findViewById(R.id.tv_pick_search);
                showPickCollectionList(list, tvEmpty, collections);
                Runnable applySearch = () -> {
                    String keyword = etSearch.getText().toString().trim().toLowerCase();
                    List<Collection> filtered = new ArrayList<>();
                    for (Collection collection : collections) {
                        if (keyword.isEmpty()
                                || collection.getName().toLowerCase().contains(keyword)) {
                            filtered.add(collection);
                        }
                    }
                    showPickCollectionList(list, tvEmpty, filtered);
                };
                tvSearch.setOnClickListener(v -> applySearch.run());
                view.findViewById(R.id.btn_pick_close).setOnClickListener(v -> dialog.dismiss());
                view.findViewById(R.id.btn_pick_confirm).setOnClickListener(v -> {
                    if (pendingPickCollectionId > 0) {
                        long targetId = pendingPickCollectionId;
                        pendingPickCollectionId = -1L;
                        Collection target = null;
                        for (Collection collection : collections) {
                            if (collection.getId() == targetId) {
                                target = collection;
                                break;
                            }
                        }
                        dialog.dismiss();
                        if (target != null) {
                            moveLectureToCollection(lecture, target);
                        }
                    } else {
                        Toast.makeText(this, "请先选择一个笔记集", Toast.LENGTH_SHORT).show();
                    }
                });
                dialog.show();
            });
        });
    }

    private long pendingPickCollectionId = -1L;

    private void showPickCollectionList(LinearLayout list, TextView tvEmpty,
                                        List<Collection> collections) {
        list.removeAllViews();
        pendingPickCollectionId = -1L;
        if (collections.isEmpty()) {
            tvEmpty.setVisibility(View.VISIBLE);
            return;
        }
        tvEmpty.setVisibility(View.GONE);
        for (Collection collection : collections) {
            TextView item = new TextView(this);
            item.setText(collection.getName());
            item.setTextSize(15);
            item.setTextColor(getColor(R.color.text_primary));
            item.setPadding(dp(12), dp(13), dp(12), dp(13));
            item.setBackgroundResource(R.drawable.bg_menu_card);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            params.bottomMargin = dp(6);
            item.setOnClickListener(v -> {
                pendingPickCollectionId = collection.getId();
                for (int i = 0; i < list.getChildCount(); i++) {
                    View child = list.getChildAt(i);
                    child.setSelected(child == item);
                    if (child instanceof TextView) {
                        ((TextView) child).setTextColor(getColor(
                                child == item ? R.color.primary_dark : R.color.text_primary));
                        child.setBackgroundResource(child == item
                                ? R.drawable.bg_tab_pill : R.drawable.bg_menu_card);
                    }
                }
            });
            list.addView(item, params);
        }
    }

    private void moveLectureToCollection(Lecture lecture, Collection target) {
        AppExecutors.get().io(() -> {
            repository.setLectureCollection(lecture.getId(), target.getId());
            AppExecutors.get().main(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                Toast.makeText(this,
                        getString(R.string.note_collection_changed, target.getName()),
                        Toast.LENGTH_SHORT).show();
                loadData();
            });
        });
    }

    private void enterMultiSelect(Lecture lecture) {
        multiSelectMode = true;
        noteAdapter.setSelectionMode(true);
        noteAdapter.toggleSelection(lecture.getId());
        updateSelectionBar();
    }

    private void exitMultiSelect() {
        multiSelectMode = false;
        noteAdapter.setSelectionMode(false);
        updateSelectionBar();
    }

    private void updateSelectionBar() {
        if (llSelectionBar == null) {
            return;
        }
        if (!multiSelectMode || currentTab == TAB_COLLECTION) {
            llSelectionBar.setVisibility(View.GONE);
            return;
        }
        llSelectionBar.setVisibility(View.VISIBLE);
        tvSelectionCount.setText("已选 " + noteAdapter.getSelectedCount() + " 项");
    }

    private void confirmDeleteSelected() {
        Set<Long> ids = noteAdapter.getSelectedIds();
        if (ids.isEmpty()) {
            Toast.makeText(this, "请先选择要删除的笔记", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.note_delete_title)
                .setMessage(getString(R.string.note_delete_message) + "（共 " + ids.size() + " 篇）")
                .setNegativeButton(R.string.note_delete_cancel, null)
                .setPositiveButton(R.string.note_delete_confirm, (dialog, which) -> {
                    List<Long> idList = new ArrayList<>(ids);
                    AppExecutors.get().io(() -> {
                        repository.deleteLectures(idList);
                        AppExecutors.get().main(() -> {
                            if (isFinishing() || isDestroyed()) {
                                return;
                            }
                            exitMultiSelect();
                            Toast.makeText(this, R.string.note_deleted, Toast.LENGTH_SHORT).show();
                            loadData();
                        });
                    });
                })
                .show();
    }

    private void confirmDeleteLecture(Lecture lecture) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.note_delete_title)
                .setMessage(R.string.note_delete_message)
                .setNegativeButton(R.string.note_delete_cancel, null)
                .setPositiveButton(R.string.note_delete_confirm, (dialog, which) -> {
                    AppExecutors.get().io(() -> {
                        repository.deleteLecture(lecture.getId());
                        AppExecutors.get().main(() -> {
                            if (isFinishing() || isDestroyed()) {
                                return;
                            }
                            Toast.makeText(this, R.string.note_deleted, Toast.LENGTH_SHORT).show();
                            loadData();
                        });
                    });
                })
                .show();
    }

    // ==================== 笔记集 ====================

    private void showCollectionActions(Collection collection) {
        if (collectionSheet != null) {
            collectionSheet.showEdit(collection);
        }
    }

    private void showRenameCollectionDialog(Collection collection) {
        EditText input = new EditText(this);
        input.setText(collection.getName());
        input.setSingleLine(true);
        int padding = dp(20);
        input.setPadding(padding, padding / 2, padding, padding / 2);
        new AlertDialog.Builder(this)
                .setTitle("重命名笔记集")
                .setView(input)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) {
                        Toast.makeText(this, R.string.collections_name_empty, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    AppExecutors.get().io(() -> {
                        repository.renameCollection(collection.getId(), name);
                        AppExecutors.get().main(() -> {
                            if (isFinishing() || isDestroyed()) {
                                return;
                            }
                            loadCollections();
                        });
                    });
                })
                .show();
    }

    private void confirmDeleteCollection(Collection collection) {
        new AlertDialog.Builder(this)
                .setTitle("删除笔记集")
                .setMessage("删除 " + collection.getName() + " 后，其中的笔记会移到默认课程，不会丢失。")
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.note_delete_confirm, (dialog, which) -> {
                    AppExecutors.get().io(() -> {
                        repository.deleteCollection(collection.getId());
                        AppExecutors.get().main(() -> {
                            if (isFinishing() || isDestroyed()) {
                                return;
                            }
                            Toast.makeText(this, R.string.collection_deleted, Toast.LENGTH_LONG).show();
                            loadCollections();
                        });
                    });
                })
                .show();
    }

    // ==================== 记更多 ====================

    private void showMoreSheet() {
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_more, null);
        dialog.setContentView(view);
        view.findViewById(R.id.btn_more_close).setOnClickListener(v -> dialog.dismiss());
        view.findViewById(R.id.row_import_audio).setOnClickListener(v -> {
            dialog.dismiss();
            audioPicker.launch(new String[]{"audio/*"});
        });
        view.findViewById(R.id.row_doc).setOnClickListener(v -> {
            dialog.dismiss();
            docPicker.launch(new String[]{
                    "application/pdf", "text/*", "application/msword",
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            });
        });
        view.findViewById(R.id.row_import_note_package).setOnClickListener(v -> {
            dialog.dismiss();
            packagePicker.launch(new String[]{"*/*"});
        });
        dialog.show();
    }

    private void handleAudioPicked(Uri uri) {
        if (uri == null) {
            return;
        }
        Toast.makeText(this, R.string.audio_import_uploading, Toast.LENGTH_SHORT).show();
        ImportHelper.importAudio(this, uri, new ImportHelper.ProgressCallback() {
            @Override
            public void onProgress(String message) {
                Toast.makeText(MainActivity.this, message, Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onSuccess(String message) {
                Toast.makeText(MainActivity.this, "导入完成：" + message, Toast.LENGTH_LONG).show();
                loadData();
            }

            @Override
            public void onError(String message) {
                Toast.makeText(MainActivity.this,
                        getString(R.string.audio_import_failed, message), Toast.LENGTH_LONG).show();
            }
        });
    }

    private void handleDocumentPicked(Uri uri) {
        if (uri == null) {
            return;
        }
        Toast.makeText(this, "正在解析文档…", Toast.LENGTH_SHORT).show();
        ImportHelper.importDocument(this, uri, new ImportHelper.Callback() {
            @Override
            public void onSuccess(String message) {
                Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                loadData();
            }

            @Override
            public void onError(String message) {
                Toast.makeText(MainActivity.this,
                        getString(R.string.doc_import_failed, message), Toast.LENGTH_LONG).show();
            }
        });
    }

    private void handlePackagePicked(Uri uri) {
        if (uri == null) {
            return;
        }
        Toast.makeText(this, "正在导入笔记包…", Toast.LENGTH_SHORT).show();
        ImportHelper.importNotePackage(this, uri, new ImportHelper.Callback() {
            @Override
            public void onSuccess(String message) {
                Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                loadData();
            }

            @Override
            public void onError(String message) {
                Toast.makeText(MainActivity.this,
                        getString(R.string.note_package_import_failed, message), Toast.LENGTH_LONG).show();
            }
        });
    }

    private void showCreateCollectionDialog() {
        if (collectionSheet != null) {
            collectionSheet.showCreate();
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void openLogin() {
        Intent intent = new Intent(this, LoginActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }
}
