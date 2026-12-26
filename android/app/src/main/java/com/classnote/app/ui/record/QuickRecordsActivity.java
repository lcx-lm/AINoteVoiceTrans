package com.classnote.app.ui.record;

import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.classnote.app.R;
import com.classnote.app.model.Highlight;

import java.io.File;
import java.util.List;
import java.util.Locale;

/**
 * 随手记录底部弹窗：展示本次录音的标重点、随手拍、随手记，并支持继续拍照/选图、随手记和标重点。
 */
public class QuickRecordsActivity extends AppCompatActivity {

    private static final String EXTRA_LECTURE_UID = "lectureUid";
    private static final String EXTRA_TITLE = "title";

    private String lectureUid;
    private LinearLayout containerRecords;
    private TextView tvCount;
    private TextView tvTitle;

    private File pendingPhotoFile;
    private long pendingPhotoAtMs;

    private final ActivityResultLauncher<Uri> takePictureLauncher =
            registerForActivityResult(new ActivityResultContracts.TakePicture(), this::onPhotoTaken);

    private final ActivityResultLauncher<String> imagePickerLauncher =
            registerForActivityResult(new ActivityResultContracts.GetContent(), this::onPhotoPicked);

    public static Intent newIntent(Context context, String lectureUid, String title) {
        Intent intent = new Intent(context, QuickRecordsActivity.class);
        intent.putExtra(EXTRA_LECTURE_UID, lectureUid);
        intent.putExtra(EXTRA_TITLE, title);
        return intent;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_quick_records);

        lectureUid = getIntent().getStringExtra(EXTRA_LECTURE_UID);
        String lectureTitle = getIntent().getStringExtra(EXTRA_TITLE);

        containerRecords = findViewById(R.id.container_records);
        tvCount = findViewById(R.id.tv_count);
        tvTitle = findViewById(R.id.tv_title);
        ImageButton btnBack = findViewById(R.id.btn_back);
        btnBack.setOnClickListener(v -> finish());
        View root = findViewById(R.id.root_quick_records);
        if (root != null) {
            root.setOnClickListener(v -> finish());
        }
        if (lectureTitle != null && !lectureTitle.isEmpty()) {
            tvTitle.setText(lectureTitle);
        }

        findViewById(R.id.btn_quick_photo).setOnClickListener(v -> onQuickPhotoClicked());
        findViewById(R.id.btn_quick_note).setOnClickListener(v -> showQuickNoteDialog());
        findViewById(R.id.btn_quick_mark).setOnClickListener(v ->
                addQuickRecord(getString(R.string.record_highlight_label),
                        getString(R.string.record_highlight), currentAtMs()));

        reloadRecords();
    }

    private long currentAtMs() {
        return QuickRecordStore.currentTimeMs();
    }

    @Override
    protected void onResume() {
        super.onResume();
        reloadRecords();
    }

    private void reloadRecords() {
        renderRecords(QuickRecordStore.getRecords(this, lectureUid));
    }

    private void renderRecords(List<Highlight> records) {
        containerRecords.removeAllViews();
        tvCount.setText(getString(R.string.quick_records_count, records.size()));
        if (records.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(R.string.quick_records_empty);
            empty.setTextColor(getColor(R.color.text_secondary));
            empty.setTextSize(13f);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(16), dp(42), dp(16), dp(42));
            containerRecords.addView(empty);
            return;
        }
        for (Highlight highlight : records) {
            containerRecords.addView(buildRecordCard(highlight));
        }
    }

    private View buildRecordCard(Highlight highlight) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_card);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardParams.bottomMargin = dp(10);
        card.setLayoutParams(cardParams);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView timeView = new TextView(this);
        timeView.setText(formatClock(highlight.getTimeMs()));
        timeView.setTextSize(11f);
        timeView.setTextColor(getColor(R.color.primary_dark));
        timeView.setBackgroundResource(R.drawable.bg_pill);
        timeView.setPadding(dp(10), dp(3), dp(10), dp(3));
        header.addView(timeView);

        String type = highlight.getType();
        if (type == null || type.isEmpty()) {
            type = getString(R.string.record_highlight_label);
        }
        TextView typeView = new TextView(this);
        typeView.setText(type);
        typeView.setTextSize(11f);
        typeView.setTextColor(getColor(R.color.text_secondary));
        LinearLayout.LayoutParams typeParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        typeParams.leftMargin = dp(8);
        typeView.setLayoutParams(typeParams);
        header.addView(typeView);
        card.addView(header);

        if (getString(R.string.home_quick_photo).equals(type)) {
            Bitmap bitmap = decodeSampled(highlight.getContent(), 480);
            if (bitmap != null) {
                ImageView image = new ImageView(this);
                image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                // 所有随手拍缩略图统一为相同正方形尺寸，居中裁剪，避免横竖图变形或大小不一致
                int thumbPx = dp(116);
                LinearLayout.LayoutParams imageParams = new LinearLayout.LayoutParams(thumbPx, thumbPx);
                imageParams.topMargin = dp(10);
                image.setLayoutParams(imageParams);
                image.setContentDescription(getString(R.string.photo_preview_desc));
                image.setImageBitmap(bitmap);
                final String photoPath = highlight.getContent();
                image.setOnClickListener(v -> showPhotoPreview(photoPath));
                card.addView(image);
            } else {
                TextView missing = new TextView(this);
                missing.setText(R.string.quick_records_photo_missing);
                missing.setTextSize(13f);
                missing.setTextColor(getColor(R.color.text_secondary));
                LinearLayout.LayoutParams missingParams = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                missingParams.topMargin = dp(10);
                missing.setLayoutParams(missingParams);
                card.addView(missing);
            }
        } else {
            TextView content = new TextView(this);
            if (getString(R.string.record_highlight_label).equals(type)) {
                content.setText(R.string.record_highlight_done);
            } else {
                content.setText(highlight.getContent() == null ? "" : highlight.getContent());
            }
            content.setTextSize(14f);
            content.setTextColor(getColor(R.color.text_primary));
            content.setLineSpacing(dp(2), 1f);
            LinearLayout.LayoutParams contentParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            contentParams.topMargin = dp(9);
            content.setLayoutParams(contentParams);
            card.addView(content);
        }
        return card;
    }

    private void addQuickRecord(String type, String content, long atMs) {
        QuickRecordStore.add(this, lectureUid, atMs, type, content);
        Toast.makeText(this, getString(R.string.quick_records_added, type), Toast.LENGTH_SHORT).show();
        reloadRecords();
    }

    private void showQuickNoteDialog() {
        QuickNoteSheet.show(this, "note_" + lectureUid, this::currentAtMs, text -> {
            addQuickRecord(getString(R.string.record_quick_note_label), text, currentAtMs());
            return true;
        });
    }

    private void onQuickPhotoClicked() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.record_photo_chooser_title)
                .setItems(new CharSequence[]{
                        getString(R.string.record_photo_take),
                        getString(R.string.record_photo_pick)
                }, (dialog, which) -> {
                    if (which == 0) {
                        takeQuickPhoto();
                    } else {
                        pickQuickPhoto();
                    }
                })
                .show();
    }

    private void takeQuickPhoto() {
        pendingPhotoAtMs = currentAtMs();
        pendingPhotoFile = QuickPhotoStore.newPhotoFile(this, lectureUid);
        try {
            takePictureLauncher.launch(QuickPhotoStore.uriFor(this, pendingPhotoFile));
        } catch (ActivityNotFoundException | IllegalArgumentException e) {
            if (pendingPhotoFile != null) {
                pendingPhotoFile.delete();
                pendingPhotoFile = null;
            }
            Toast.makeText(this, R.string.quick_records_add_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void pickQuickPhoto() {
        pendingPhotoAtMs = currentAtMs();
        try {
            imagePickerLauncher.launch("image/*");
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.quick_records_add_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void onPhotoTaken(Boolean success) {
        File file = pendingPhotoFile;
        pendingPhotoFile = null;
        if (!Boolean.TRUE.equals(success) || file == null || !file.exists() || file.length() == 0L) {
            if (file != null) {
                file.delete();
            }
            return;
        }
        addQuickRecord(getString(R.string.home_quick_photo), file.getAbsolutePath(), currentAtMs());
    }

    private void onPhotoPicked(Uri uri) {
        if (uri == null) {
            return;
        }
        final long atMs = currentAtMs();
        new Thread(() -> {
            File copied = QuickPhotoStore.copyFromUri(getApplicationContext(), uri, lectureUid);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (copied == null) {
                    Toast.makeText(this, R.string.quick_records_add_failed, Toast.LENGTH_SHORT).show();
                    return;
                }
                addQuickRecord(getString(R.string.home_quick_photo), copied.getAbsolutePath(), atMs);
            });
        }).start();
    }

    private void showPhotoPreview(String path) {
        Bitmap bitmap = decodeSampled(path, 1600);
        if (bitmap == null) {
            return;
        }
        Dialog dialog = new Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        ImageView preview = new ImageView(this);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        preview.setContentDescription(getString(R.string.photo_preview_desc));
        preview.setImageBitmap(bitmap);
        preview.setOnClickListener(v -> dialog.dismiss());
        dialog.setContentView(preview);
        dialog.show();
    }

    private Bitmap decodeSampled(String path, int maxSize) {
        if (path == null || path.isEmpty()) {
            return null;
        }
        File file = new File(path);
        if (!file.exists()) {
            return null;
        }
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, bounds);
        int sample = 1;
        int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
        while (maxDim / sample > maxSize) {
            sample *= 2;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        return BitmapFactory.decodeFile(path, opts);
    }

    private String formatClock(long ms) {
        long totalSeconds = Math.max(0L, ms) / 1000L;
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;
        return String.format(Locale.CHINA, "%02d:%02d:%02d", hours, minutes, seconds);
    }

    private int dp(int value) {
        return Math.round(getResources().getDisplayMetrics().density * value);
    }
}
