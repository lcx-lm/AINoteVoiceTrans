package com.classnote.app.ui.collection;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.classnote.app.R;
import com.classnote.app.data.local.LectureRepository;
import com.classnote.app.model.Collection;
import com.classnote.app.util.AppExecutors;
import com.classnote.app.util.CollectionCoverHelper;
import com.classnote.app.util.InlineEntityHelper;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/** 新建 / 编辑笔记集底部面板：名称 + 相册封面，创建与编辑共用。 */
public class CollectionSheet {

    public interface Listener {
        void onCollectionsChanged();
    }

    private final AppCompatActivity activity;
    private final LectureRepository repository;
    private final Runnable onPickCover;
    private final Listener listener;

    private BottomSheetDialog dialog;
    private Collection editing;
    private String originalCoverPath = "";
    private String draftCoverPath = "";
    private boolean saved;

    private ImageView ivCover;
    private TextView tvBadge;
    private EditText etName;
    private TextView btnResetCover;
    private TextView btnDelete;

    public CollectionSheet(AppCompatActivity activity, LectureRepository repository,
                           Runnable onPickCover, Listener listener) {
        this.activity = activity;
        this.repository = repository;
        this.onPickCover = onPickCover;
        this.listener = listener;
    }

    public void showCreate() {
        open(null);
    }

    public void showEdit(Collection collection) {
        open(collection);
    }

    private void open(Collection collection) {
        editing = collection;
        originalCoverPath = collection == null || collection.getCoverPath() == null
                ? "" : collection.getCoverPath();
        draftCoverPath = originalCoverPath;
        saved = false;

        dialog = new BottomSheetDialog(activity);
        View view = LayoutInflater.from(activity).inflate(R.layout.dialog_collection_edit, null);
        dialog.setContentView(view);

        ivCover = view.findViewById(R.id.ivCollectionCover);
        tvBadge = view.findViewById(R.id.tvCollectionCoverBadge);
        etName = view.findViewById(R.id.etCollectionName);
        btnResetCover = view.findViewById(R.id.btnCollectionResetCover);
        btnDelete = view.findViewById(R.id.btnCollectionDelete);
        TextView tvTitle = view.findViewById(R.id.tvCollectionDialogTitle);

        tvTitle.setText(collection == null
                ? R.string.collections_create : R.string.collection_edit_title);
        etName.setText(collection == null ? "" : collection.getName());
        if (collection != null) {
            etName.setSelection(etName.getText().length());
        }
        boolean canDelete = collection != null && collection.getId() != 1L;
        btnDelete.setVisibility(canDelete ? View.VISIBLE : View.GONE);
        updateResetVisibility();
        bindPreview();

        etName.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (TextUtils.isEmpty(draftCoverPath)) {
                    bindPreview();
                }
            }
        });

        view.findViewById(R.id.btnCollectionPickCover).setOnClickListener(v -> {
            if (onPickCover != null) {
                onPickCover.run();
            }
        });
        btnResetCover.setOnClickListener(v -> {
            removeNewDraftCover();
            draftCoverPath = "";
            updateResetVisibility();
            bindPreview();
        });
        view.findViewById(R.id.btnCollectionCancel).setOnClickListener(v -> dialog.dismiss());
        view.findViewById(R.id.btnCollectionDialogClose).setOnClickListener(v -> dialog.dismiss());
        view.findViewById(R.id.btnCollectionConfirm).setOnClickListener(v -> save());
        btnDelete.setOnClickListener(v -> confirmDelete());

        dialog.setOnDismissListener(d -> {
            if (!saved) {
                removeNewDraftCover();
            }
            dialog = null;
            ivCover = null;
            tvBadge = null;
            etName = null;
            btnResetCover = null;
            btnDelete = null;
        });
        dialog.show();
    }

    public void onCoverPicked(Uri uri) {
        if (uri == null || dialog == null || !dialog.isShowing()) {
            return;
        }
        AppExecutors.get().io(() -> {
            String path = CollectionCoverHelper.importCover(activity, uri);
            AppExecutors.get().main(() -> {
                if (dialog == null || !dialog.isShowing() || activity.isFinishing()
                        || activity.isDestroyed()) {
                    if (!TextUtils.isEmpty(path)) {
                        CollectionCoverHelper.deleteCover(path);
                    }
                    return;
                }
                if (TextUtils.isEmpty(path)) {
                    Toast.makeText(activity, R.string.collection_cover_import_failed,
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                removeNewDraftCover();
                draftCoverPath = path;
                updateResetVisibility();
                bindPreview();
            });
        });
    }

    private void save() {
        if (etName == null) {
            return;
        }
        String name = etName.getText().toString().trim();
        if (name.isEmpty()) {
            Toast.makeText(activity, R.string.collections_name_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        final Collection target = editing;
        final String cover = draftCoverPath;
        final String oldCover = originalCoverPath;
        saved = true;
        originalCoverPath = cover;
        if (dialog != null) {
            dialog.dismiss();
        }
        AppExecutors.get().io(() -> {
            if (target == null) {
                repository.createCollection(name, cover);
            } else {
                repository.renameCollection(target.getId(), name);
                if (!cover.equals(oldCover)) {
                    repository.updateCollectionCover(target.getId(), cover);
                    if (!TextUtils.isEmpty(oldCover)) {
                        CollectionCoverHelper.deleteCover(oldCover);
                    }
                }
            }
            AppExecutors.get().main(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) {
                    return;
                }
                Toast.makeText(activity, target == null
                        ? R.string.collections_created : R.string.collection_saved,
                        Toast.LENGTH_SHORT).show();
                if (listener != null) {
                    listener.onCollectionsChanged();
                }
            });
        });
    }

    private void confirmDelete() {
        if (editing == null) {
            return;
        }
        final Collection target = editing;
        final int noteCount = target.getNoteCount();
        View dialogView = LayoutInflater.from(activity)
                .inflate(R.layout.dialog_delete_collection, null);
        TextView tvTitle = dialogView.findViewById(R.id.tvDeleteCollectionTitle);
        TextView tvMessage = dialogView.findViewById(R.id.tvDeleteCollectionMessage);
        TextView btnCancel = dialogView.findViewById(R.id.btnDeleteCollectionCancel);
        TextView btnConfirm = dialogView.findViewById(R.id.btnDeleteCollectionConfirm);

        String title = activity.getString(R.string.collection_delete_title, target.getName());
        tvTitle.setText(InlineEntityHelper.highlight(title, target.getName(), activity, false));
        CharSequence message = noteCount > 0
                ? activity.getString(R.string.collection_delete_message_with_notes, noteCount)
                : activity.getString(R.string.collection_delete_message_empty);
        if (noteCount > 0) {
            message = InlineEntityHelper.highlight(message, "默认课程", activity, false);
        }
        tvMessage.setText(message);

        final Dialog deleteDialog = new Dialog(activity);
        deleteDialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        deleteDialog.setContentView(dialogView);
        deleteDialog.setCanceledOnTouchOutside(true);
        btnCancel.setOnClickListener(v -> deleteDialog.dismiss());
        btnConfirm.setOnClickListener(v -> {
            deleteDialog.dismiss();
            performDelete(target, noteCount);
        });
        deleteDialog.show();

        Window window = deleteDialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
            window.setLayout((int) (metrics.widthPixels * 0.86f),
                    WindowManager.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.CENTER);
        }
    }

    private void performDelete(Collection target, int noteCount) {
        final String draftCover = draftCoverPath;
        saved = true;
        if (dialog != null) {
            dialog.dismiss();
        }
        AppExecutors.get().io(() -> {
            repository.deleteCollection(target.getId());
            if (!TextUtils.isEmpty(target.getCoverPath())) {
                CollectionCoverHelper.deleteCover(target.getCoverPath());
            }
            if (!TextUtils.isEmpty(draftCover)
                    && !draftCover.equals(target.getCoverPath())) {
                CollectionCoverHelper.deleteCover(draftCover);
            }
            AppExecutors.get().main(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) {
                    return;
                }
                Toast.makeText(activity, noteCount > 0
                                ? R.string.collection_deleted_with_notes
                                : R.string.collection_deleted_empty,
                        Toast.LENGTH_LONG).show();
                if (listener != null) {
                    listener.onCollectionsChanged();
                }
            });
        });
    }

    private void bindPreview() {
        if (ivCover == null || tvBadge == null) {
            return;
        }
        String fallback = CollectionCoverHelper.defaultBadge(
                etName == null ? "" : etName.getText().toString());
        CollectionCoverHelper.bindPath(ivCover, tvBadge, draftCoverPath, fallback);
    }

    private void updateResetVisibility() {
        if (btnResetCover != null) {
            btnResetCover.setVisibility(TextUtils.isEmpty(draftCoverPath)
                    ? View.GONE : View.VISIBLE);
        }
    }

    private void removeNewDraftCover() {
        if (!TextUtils.isEmpty(draftCoverPath) && !draftCoverPath.equals(originalCoverPath)) {
            CollectionCoverHelper.deleteCover(draftCoverPath);
        }
    }
}
