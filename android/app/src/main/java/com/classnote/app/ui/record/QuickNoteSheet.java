package com.classnote.app.ui.record;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.classnote.app.R;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.Locale;

/**
 * 随手记编辑弹窗：底部浅灰面板，顶部拖拽条与同一行的时间胶囊/蓝色保存按钮，
 * 下方为可滚动的无边框多行输入区；录音页与记录弹窗共用。
 */
public final class QuickNoteSheet {

    private static final String DRAFT_PREFS = "quick_note_drafts";

    public interface TimeProvider {
        long currentMs();
    }

    public interface OnSaveListener {
        boolean onSave(String text);
    }

    private QuickNoteSheet() {
    }

    @SuppressLint("InflateParams")
    public static void show(AppCompatActivity activity, String draftKey,
                            TimeProvider timeProvider, OnSaveListener listener) {
        View content = LayoutInflater.from(activity).inflate(R.layout.dialog_quick_note, null);
        TextView tvTime = content.findViewById(R.id.tv_quick_time);
        EditText input = content.findViewById(R.id.et_quick_note);
        TextView btnSave = content.findViewById(R.id.btn_quick_note_save);
        tvTime.setText(formatClock(timeProvider.currentMs()));

        SharedPreferences prefs = activity.getSharedPreferences(DRAFT_PREFS, Context.MODE_PRIVATE);
        String draft = prefs.getString(draftKey, "");
        if (draft != null && !draft.isEmpty()) {
            input.setText(draft);
            input.setSelection(input.length());
        }

        int defaultHeight = (int) (activity.getResources().getDisplayMetrics().heightPixels * 0.58f);
        FrameLayout.LayoutParams contentParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, defaultHeight);
        content.setLayoutParams(contentParams);

        BottomSheetDialog dialog = new BottomSheetDialog(activity);
        dialog.setContentView(content, contentParams);
        Window window = dialog.getWindow();
        if (window != null) {
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.dimAmount = 0.5f;
            window.setAttributes(lp);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
        Handler handler = new Handler(Looper.getMainLooper());
        final Runnable tick = new Runnable() {
            @Override
            public void run() {
                tvTime.setText(formatClock(timeProvider.currentMs()));
                handler.postDelayed(this, 500L);
            }
        };
        final boolean[] saved = {false};
        final boolean[] heightLocked = {false};
        dialog.setOnShowListener(d -> {
            handler.removeCallbacks(tick);
            handler.post(tick);
            input.requestFocus();
            input.setSelection(input.length());
            View sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (sheet != null) {
                BottomSheetBehavior<View> behavior = BottomSheetBehavior.from(sheet);
                behavior.setSkipCollapsed(true);
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
                sheet.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                    if (heightLocked[0]) {
                        return;
                    }
                    WindowInsets insets = v.getRootWindowInsets();
                    boolean imeVisible = insets != null
                            && (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                            ? insets.isVisible(WindowInsets.Type.ime())
                            : insets.getSystemWindowInsetBottom() > 0);
                    if (!imeVisible) {
                        return;
                    }
                    int height = b - t;
                    if (height <= 0) {
                        return;
                    }
                    heightLocked[0] = true;
                    contentParams.height = height;
                    content.setLayoutParams(contentParams);
                });
            }
        });
        dialog.setOnDismissListener(d -> {
            handler.removeCallbacks(tick);
            if (saved[0]) {
                prefs.edit().remove(draftKey).apply();
            } else {
                String text = input.getText().toString();
                if (text.trim().isEmpty()) {
                    prefs.edit().remove(draftKey).apply();
                } else {
                    prefs.edit().putString(draftKey, text).apply();
                }
            }
        });
        btnSave.setOnClickListener(v -> {
            String text = input.getText().toString().trim();
            if (text.isEmpty()) {
                Toast.makeText(activity, R.string.more_input_required, Toast.LENGTH_SHORT).show();
                return;
            }
            if (listener.onSave(text)) {
                saved[0] = true;
                dialog.dismiss();
            }
        });
        dialog.show();
    }

    static String formatClock(long ms) {
        long totalSeconds = Math.max(0L, ms) / 1000L;
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;
        return String.format(Locale.CHINA, "%02d:%02d:%02d", hours, minutes, seconds);
    }
}
