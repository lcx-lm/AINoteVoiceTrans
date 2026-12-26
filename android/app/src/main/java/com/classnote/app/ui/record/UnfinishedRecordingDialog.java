package com.classnote.app.ui.record;

import android.annotation.SuppressLint;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.util.DisplayMetrics;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.classnote.app.R;
import com.classnote.app.recorder.AudioChunkRecorder;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 未完成录音列表弹窗（样式与旧版一致）：支持多条遗留录音滚动选择，提供「继续录音」「完成录音」操作，
 * 右上角关闭按钮仅关闭弹窗。
 */
public final class UnfinishedRecordingDialog {

    public static class Item {
        public AudioChunkRecorder.RecoverableSession session;
        public String title;
        public long createdAt;
        public long durationMs;
    }

    public interface Listener {
        void onContinue(Item item);

        void onFinish(Item item);

        default void onDismiss() {
        }
    }

    private UnfinishedRecordingDialog() {
    }

    @SuppressLint("InflateParams")
    public static void show(AppCompatActivity activity, List<Item> items, Listener listener) {
        if (activity == null || activity.isFinishing() || items == null || items.isEmpty()) {
            return;
        }
        View content = LayoutInflater.from(activity)
                .inflate(R.layout.dialog_unfinished_recordings, null);
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(content);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.width = (int) (metrics.widthPixels * 0.90f);
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            window.setAttributes(lp);
        }

        LinearLayout container = content.findViewById(R.id.container_unfinished);
        ScrollView scroll = content.findViewById(R.id.sv_unfinished);
        SimpleDateFormat timeFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault());
        final int[] selected = {0};
        final View[] rows = new View[items.size()];
        final Runnable applySelection = () -> {
            for (int i = 0; i < rows.length; i++) {
                View row = rows[i];
                View radio = row instanceof ViewGroup ? ((ViewGroup) row).getChildAt(0) : null;
                if (radio != null) {
                    radio.setSelected(i == selected[0]);
                }
            }
        };

        for (int i = 0; i < items.size(); i++) {
            final int index = i;
            Item item = items.get(i);
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(0, 0, 0, 0);
            row.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 54)));

            View radio = new View(activity);
            radio.setBackgroundResource(R.drawable.bg_radio_primary);
            row.addView(radio, new LinearLayout.LayoutParams(dp(activity, 21), dp(activity, 21)));

            LinearLayout textArea = new LinearLayout(activity);
            textArea.setOrientation(LinearLayout.VERTICAL);
            textArea.setPadding(dp(activity, 10), 0, 0, 0);

            TextView tvTime = new TextView(activity);
            tvTime.setText(timeFormat.format(new Date(item.createdAt > 0L
                    ? item.createdAt : System.currentTimeMillis())));
            tvTime.setTextColor(activity.getColor(R.color.text_primary));
            tvTime.setTextSize(14f);
            tvTime.setSingleLine(true);
            textArea.addView(tvTime, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            TextView tvDuration = new TextView(activity);
            long totalSeconds = Math.max(0L, item.durationMs) / 1000L;
            tvDuration.setText(activity.getString(R.string.unfinished_duration_format,
                    totalSeconds / 60L, totalSeconds % 60L));
            tvDuration.setTextColor(activity.getColor(R.color.text_hint));
            tvDuration.setTextSize(13f);
            tvDuration.setSingleLine(true);
            tvDuration.setPadding(dp(activity, 0), dp(activity, 2), 0, 0);
            textArea.addView(tvDuration, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            row.addView(textArea, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            row.setOnClickListener(v -> {
                selected[0] = index;
                applySelection.run();
            });
            rows[i] = row;
            container.addView(row);
        }
        if (items.size() > 4) {
            ViewGroup.LayoutParams lp = scroll.getLayoutParams();
            lp.height = dp(activity, 54 * 4);
            scroll.setLayoutParams(lp);
        }

        applySelection.run();

        final boolean[] handled = {false};
        content.findViewById(R.id.btn_unfinished_close).setOnClickListener(v -> dialog.dismiss());
        content.findViewById(R.id.btn_unfinished_continue).setOnClickListener(v -> {
            Item item = items.get(selected[0]);
            handled[0] = true;
            dialog.dismiss();
            if (listener != null) {
                listener.onContinue(item);
            }
        });
        content.findViewById(R.id.btn_unfinished_finish).setOnClickListener(v -> {
            Item item = items.get(selected[0]);
            handled[0] = true;
            dialog.dismiss();
            if (listener != null) {
                listener.onFinish(item);
            }
        });
        dialog.setOnDismissListener(d -> {
            if (!handled[0] && listener != null) {
                listener.onDismiss();
            }
        });
        dialog.show();
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
