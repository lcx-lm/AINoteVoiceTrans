package com.classnote.app.ui.note;

import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.classnote.app.R;
import com.classnote.app.model.Lecture;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class NoteAdapter extends RecyclerView.Adapter<NoteAdapter.NoteViewHolder> {

    public interface OnNoteClickListener {
        void onNoteClick(Lecture lecture);
    }

    public interface OnNoteLongClickListener {
        void onNoteLongClick(Lecture lecture);
    }

    public interface OnFavoriteClickListener {
        void onFavoriteClick(Lecture lecture);
    }

    private final List<Lecture> items = new ArrayList<>();
    private final Set<Long> selectedIds = new HashSet<>();
    private final OnNoteClickListener listener;
    private OnNoteLongClickListener longClickListener;
    private OnFavoriteClickListener favoriteListener;
    private boolean selectionMode;
    private boolean showSummary = true;
    private boolean showTypeIcon = true;
    private boolean showCollection;

    public NoteAdapter(OnNoteClickListener listener) {
        this.listener = listener;
    }

    public void setOnFavoriteClickListener(OnFavoriteClickListener favoriteListener) {
        this.favoriteListener = favoriteListener;
    }

    public void setOnNoteLongClickListener(OnNoteLongClickListener longClickListener) {
        this.longClickListener = longClickListener;
    }

    public void setShowSummary(boolean showSummary) {
        this.showSummary = showSummary;
    }

    public void setShowTypeIcon(boolean showTypeIcon) {
        this.showTypeIcon = showTypeIcon;
    }

    public void setShowCollection(boolean showCollection) {
        this.showCollection = showCollection;
    }

    public void setSelectionMode(boolean enabled) {
        this.selectionMode = enabled;
        if (!enabled) {
            selectedIds.clear();
        }
        notifyDataSetChanged();
    }

    public boolean isSelectionMode() {
        return selectionMode;
    }

    public boolean toggleSelection(long lectureId) {
        if (selectedIds.contains(lectureId)) {
            selectedIds.remove(lectureId);
        } else {
            selectedIds.add(lectureId);
        }
        notifyDataSetChanged();
        return selectedIds.contains(lectureId);
    }

    public void selectAll(List<Lecture> lectures) {
        selectedIds.clear();
        if (lectures != null) {
            for (Lecture lecture : lectures) {
                selectedIds.add(lecture.getId());
            }
        }
        notifyDataSetChanged();
    }

    public Set<Long> getSelectedIds() {
        return new HashSet<>(selectedIds);
    }

    public int getSelectedCount() {
        return selectedIds.size();
    }

    public void submit(List<Lecture> lectures) {
        items.clear();
        if (lectures != null) {
            items.addAll(lectures);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public NoteViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_note, parent, false);
        return new NoteViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull NoteViewHolder holder, int position) {
        holder.bind(items.get(position));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    @Override
    public void onViewRecycled(@NonNull NoteViewHolder holder) {
        super.onViewRecycled(holder);
        holder.stopStatusAnimator();
    }

    class NoteViewHolder extends RecyclerView.ViewHolder {

        private final TextView tvBadge;
        private final TextView tvTitle;
        private final TextView tvStatus;
        private final ImageButton ivStar;
        private final TextView tvSummary;
        private final TextView tvCollection;
        private final TextView tvMeta;
        private final HorizontalScrollView scrollKeywords;
        private final LinearLayout containerKeywords;
        private ValueAnimator statusAnimator;
        private String statusBaseText = "";

        NoteViewHolder(@NonNull View itemView) {
            super(itemView);
            tvBadge = itemView.findViewById(R.id.tvItemBadge);
            tvTitle = itemView.findViewById(R.id.tvItemTitle);
            tvStatus = itemView.findViewById(R.id.tvItemStatus);
            ivStar = itemView.findViewById(R.id.ivItemStar);
            tvSummary = itemView.findViewById(R.id.tvItemSummary);
            tvCollection = itemView.findViewById(R.id.tvItemCollection);
            tvMeta = itemView.findViewById(R.id.tvItemMeta);
            scrollKeywords = itemView.findViewById(R.id.scrollItemKeywords);
            containerKeywords = itemView.findViewById(R.id.containerItemKeywords);
        }

        void bind(Lecture lecture) {
            boolean selected = selectionMode && selectedIds.contains(lecture.getId());
            tvBadge.setVisibility(showTypeIcon || selectionMode ? View.VISIBLE : View.GONE);
            if (selectionMode) {
                tvBadge.setText(selected ? "✓" : "");
                tvBadge.setBackgroundResource(selected
                        ? R.drawable.bg_circle_primary : R.drawable.bg_icon_box);
                tvBadge.setTextColor(itemView.getContext().getColor(
                        selected ? R.color.white : R.color.primary));
            } else {
                tvBadge.setBackgroundResource(R.drawable.bg_icon_box);
                tvBadge.setTextColor(itemView.getContext().getColor(R.color.primary));
                tvBadge.setText(typeBadge(lecture.getType()));
            }
            tvTitle.setText(lecture.getTitle());
            bindStatus(lecture);
            tvSummary.setVisibility(showSummary ? View.VISIBLE : View.GONE);
            if (lecture.isProcessing() || lecture.isFailed()) {
                scrollKeywords.setVisibility(View.GONE);
                tvSummary.setText(lecture.isFailed()
                        ? (lecture.getFailMessage() == null || lecture.getFailMessage().trim().isEmpty()
                        ? itemView.getContext().getString(R.string.note_analyzing_failed_title)
                        : lecture.getFailMessage().trim())
                        : itemView.getContext().getString(R.string.home_processing_hint));
                tvSummary.setMaxLines(2);
            } else {
                scrollKeywords.setVisibility(View.VISIBLE);
                String summaryText = lecture.getSummary();
                if ((summaryText == null || summaryText.trim().isEmpty())
                        && lecture.getDocumentText() != null && !lecture.getDocumentText().trim().isEmpty()) {
                    summaryText = lecture.getDocumentText().trim();
                }
                if ((summaryText == null || summaryText.trim().isEmpty())
                        && lecture.getTranscript() != null && !lecture.getTranscript().trim().isEmpty()) {
                    summaryText = lecture.getTranscript().trim();
                }
                if (summaryText == null || summaryText.trim().isEmpty()) {
                    tvSummary.setText(R.string.note_section_empty);
                } else {
                    String plainSummary = summaryText.trim()
                            .replace("**", "")
                            .replace("__", "")
                            .replace("`", "")
                            .replaceAll("(?m)^#{1,6}\\s*", "")
                            .replaceAll("(?m)^>\\s*", "")
                            .replaceAll("\\s+", " ");
                    SpannableStringBuilder builder = new SpannableStringBuilder();
                    String prefix = itemView.getContext().getString(R.string.home_summary_prefix);
                    builder.append(prefix);
                    builder.setSpan(new ForegroundColorSpan(
                                    itemView.getContext().getColor(R.color.primary)),
                            0, prefix.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    builder.append(plainSummary);
                    tvSummary.setText(builder);
                }
                tvSummary.setMaxLines(2);
            }

            SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA);
            long timeMillis = lecture.getUpdatedAt() > 0 ? lecture.getUpdatedAt() : lecture.getCreatedAt();
            tvMeta.setText(format.format(new Date(timeMillis)));
            bindCollection(lecture);

            ivStar.setVisibility(selectionMode ? View.GONE : View.VISIBLE);
            ivStar.setImageResource(lecture.isFavorite()
                    ? R.drawable.ic_star_filled : R.drawable.ic_star);
            ivStar.setAlpha(lecture.isFavorite() ? 1f : 0.45f);
            ivStar.setOnClickListener(v -> {
                if (favoriteListener != null) {
                    favoriteListener.onFavoriteClick(lecture);
                } else if (listener != null) {
                    listener.onNoteClick(lecture);
                }
            });

            bindKeywords(lecture.getKeywords());
            if (lecture.isProcessing() || lecture.isFailed()) {
                scrollKeywords.setVisibility(View.GONE);
            }

            itemView.setAlpha(selected ? 0.72f : 1f);
            itemView.setOnClickListener(v -> {
                if (selectionMode) {
                    toggleSelection(lecture.getId());
                    if (selectionChangeListener != null) {
                        selectionChangeListener.onSelectionChanged();
                    }
                } else if (listener != null) {
                    listener.onNoteClick(lecture);
                }
            });
            itemView.setOnLongClickListener(v -> {
                if (longClickListener != null && !selectionMode) {
                    longClickListener.onNoteLongClick(lecture);
                    return true;
                }
                return false;
            });
        }

        private void bindCollection(Lecture lecture) {
            String collectionName = lecture.getCollectionName();
            boolean visible = showCollection && !selectionMode && collectionName != null
                    && !collectionName.trim().isEmpty();
            if (!visible) {
                tvCollection.setVisibility(View.GONE);
                return;
            }
            tvCollection.setVisibility(View.VISIBLE);
            tvCollection.setText(collectionName.trim());
        }

        private void bindStatus(Lecture lecture) {
            stopStatusAnimator();
            if (lecture.isProcessing()) {
                String status = lecture.getStatus();
                String base;
                if ("UPLOADING".equals(status)) {
                    base = itemView.getContext().getString(R.string.status_lecture_uploading);
                } else if ("SUMMARIZING".equals(status)) {
                    base = itemView.getContext().getString(R.string.status_lecture_summarizing);
                } else {
                    base = itemView.getContext().getString(R.string.status_lecture_transcribing);
                }
                tvStatus.setVisibility(View.VISIBLE);
                tvStatus.setText(base);
                tvStatus.setTextColor(Color.parseColor("#2F6FC3"));
                tvStatus.setBackgroundTintList(ColorStateList.valueOf(Color.parseColor("#E8F2FF")));
                startStatusAnimator(base);
            } else if (lecture.isFailed()) {
                tvStatus.setVisibility(View.VISIBLE);
                String stage = lecture.getFailStage() == null ? "" : lecture.getFailStage();
                String text;
                if ("summary".equals(stage)) {
                    text = itemView.getContext().getString(R.string.status_lecture_failed_summary);
                } else if ("upload".equals(stage)) {
                    text = itemView.getContext().getString(R.string.status_lecture_failed_upload);
                } else {
                    text = itemView.getContext().getString(R.string.status_lecture_failed_transcribe);
                }
                tvStatus.setText(text);
                tvStatus.setTextColor(Color.parseColor("#C94040"));
                tvStatus.setBackgroundTintList(ColorStateList.valueOf(Color.parseColor("#FDECEC")));
            } else {
                tvStatus.setVisibility(View.GONE);
            }
        }

        private void startStatusAnimator(String base) {
            stopStatusAnimator();
            statusBaseText = base;
            statusAnimator = ValueAnimator.ofInt(0, 24);
            statusAnimator.setDuration(1500L);
            statusAnimator.setRepeatCount(ValueAnimator.INFINITE);
            statusAnimator.addUpdateListener(animation -> {
                int value = (Integer) animation.getAnimatedValue();
                int dots = (value / 4) % 4;
                StringBuilder builder = new StringBuilder(statusBaseText);
                for (int i = 0; i < dots; i++) {
                    builder.append("·");
                }
                tvStatus.setText(builder.toString());
                tvStatus.setAlpha(0.68f + 0.32f * (1f - Math.abs((value % 24) / 24f - 0.5f) * 2f));
            });
            statusAnimator.start();
        }

        private void stopStatusAnimator() {
            if (statusAnimator != null) {
                statusAnimator.cancel();
                statusAnimator = null;
            }
            if (tvStatus != null) {
                tvStatus.setAlpha(1f);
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

        private void bindKeywords(String keywords) {
            containerKeywords.removeAllViews();
            if (keywords == null || keywords.trim().isEmpty()) {
                scrollKeywords.setVisibility(View.GONE);
                return;
            }
            String[] parts = keywords.split("[\\n,，、;；]");
            int added = 0;
            float density = itemView.getResources().getDisplayMetrics().density;
            for (String part : parts) {
                String keyword = part.trim();
                if (keyword.isEmpty()) {
                    continue;
                }
                TextView chip = new TextView(itemView.getContext());
                chip.setText(keyword);
                chip.setTextSize(11);
                chip.setTextColor(itemView.getContext().getColor(R.color.primary_dark));
                chip.setBackgroundResource(R.drawable.bg_keyword_chip);
                chip.setIncludeFontPadding(false);
                chip.setSingleLine(true);
                int padH = Math.round(10 * density);
                int padV = Math.round(4 * density);
                chip.setPadding(padH, padV, padH, padV);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                params.setMarginEnd(Math.round(6 * density));
                containerKeywords.addView(chip, params);
                added++;
            }
            scrollKeywords.setVisibility(added == 0 ? View.GONE : View.VISIBLE);
        }

        private String formatDuration(long durationMs) {
            long totalSeconds = Math.max(0, durationMs / 1000);
            long minutes = totalSeconds / 60;
            long seconds = totalSeconds % 60;
            if (minutes >= 60) {
                return String.format(Locale.CHINA, "%d:%02d:%02d",
                        minutes / 60, minutes % 60, seconds);
            }
            return String.format(Locale.CHINA, "%02d:%02d", minutes, seconds);
        }
    }

    public interface OnSelectionChangedListener {
        void onSelectionChanged();
    }

    private OnSelectionChangedListener selectionChangeListener;

    public void setOnSelectionChangedListener(OnSelectionChangedListener listener) {
        this.selectionChangeListener = listener;
    }
}
