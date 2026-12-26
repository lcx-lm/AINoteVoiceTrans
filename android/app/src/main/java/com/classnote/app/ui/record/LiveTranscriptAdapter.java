package com.classnote.app.ui.record;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.classnote.app.R;

import java.util.ArrayList;
import java.util.List;

/** 实时转写列表：主行显示译文（未翻译时显示原文），副行显示原文。 */
public class LiveTranscriptAdapter extends RecyclerView.Adapter<LiveTranscriptAdapter.Holder> {

    public static class Entry {
        public final long startMs;
        public final String text;
        public final String translation;
        public final boolean partial;

        public Entry(long startMs, String text, String translation, boolean partial) {
            this.startMs = startMs;
            this.text = text == null ? "" : text;
            this.translation = translation == null ? "" : translation;
            this.partial = partial;
        }

        public String primaryText(boolean showBilingual) {
            if (showBilingual && !translation.trim().isEmpty()) {
                return translation;
            }
            return text;
        }

        public boolean shouldShowTranslation(boolean showBilingual) {
            if (!showBilingual || partial) {
                return false;
            }
            return !translation.trim().isEmpty() && !translation.trim().equals(text.trim());
        }
    }

    private final List<Entry> items = new ArrayList<>();
    private boolean showBilingual;

    public void setEntries(List<Entry> entries) {
        items.clear();
        if (entries != null) {
            items.addAll(entries);
        }
        notifyDataSetChanged();
    }

    public void setShowBilingual(boolean show) {
        if (showBilingual == show) {
            return;
        }
        showBilingual = show;
        notifyDataSetChanged();
    }

    public boolean isShowBilingual() {
        return showBilingual;
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_live_transcript, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        Entry entry = items.get(position);
        holder.tvTime.setText(formatClock(entry.startMs));
        holder.tvText.setText(entry.primaryText(showBilingual));
        boolean showTranslation = entry.shouldShowTranslation(showBilingual);
        holder.tvOriginal.setVisibility(showTranslation ? View.VISIBLE : View.GONE);
        if (showTranslation) {
            holder.tvOriginal.setText(entry.text);
        }
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    public static String formatClock(long ms) {
        long totalSeconds = Math.max(0L, ms) / 1000L;
        return String.format(java.util.Locale.CHINA, "%02d:%02d",
                totalSeconds / 60L, totalSeconds % 60L);
    }

    static class Holder extends RecyclerView.ViewHolder {
        final TextView tvTime;
        final TextView tvText;
        final TextView tvOriginal;

        Holder(@NonNull View itemView) {
            super(itemView);
            tvTime = itemView.findViewById(R.id.tv_live_time);
            tvText = itemView.findViewById(R.id.tv_live_text);
            tvOriginal = itemView.findViewById(R.id.tv_live_original);
        }
    }
}
