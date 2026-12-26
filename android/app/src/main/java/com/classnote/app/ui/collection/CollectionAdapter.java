package com.classnote.app.ui.collection;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.classnote.app.R;
import com.classnote.app.model.Collection;
import com.classnote.app.util.CollectionCoverHelper;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class CollectionAdapter extends RecyclerView.Adapter<CollectionAdapter.CollectionViewHolder> {

    public interface OnCollectionClickListener {
        void onCollectionClick(Collection collection);
    }

    public interface OnCollectionLongClickListener {
        void onCollectionLongClick(Collection collection);
    }

    private final List<Collection> items = new ArrayList<>();
    private final OnCollectionClickListener listener;
    private OnCollectionLongClickListener longClickListener;

    public CollectionAdapter(OnCollectionClickListener listener) {
        this.listener = listener;
    }

    public void setOnCollectionLongClickListener(OnCollectionLongClickListener longClickListener) {
        this.longClickListener = longClickListener;
    }

    public void submit(List<Collection> collections) {
        items.clear();
        if (collections != null) {
            items.addAll(collections);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public CollectionViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_collection, parent, false);
        return new CollectionViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull CollectionViewHolder holder, int position) {
        holder.bind(items.get(position));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    class CollectionViewHolder extends RecyclerView.ViewHolder {

        private final TextView tvBadge;
        private final ImageView ivCover;
        private final TextView tvName;
        private final TextView tvUpdate;
        private final TextView tvCount;

        CollectionViewHolder(@NonNull View itemView) {
            super(itemView);
            tvBadge = itemView.findViewById(R.id.tv_badge);
            ivCover = itemView.findViewById(R.id.iv_cover);
            tvName = itemView.findViewById(R.id.tv_name);
            tvUpdate = itemView.findViewById(R.id.tv_update);
            tvCount = itemView.findViewById(R.id.tv_count);
        }

        void bind(Collection collection) {
            CollectionCoverHelper.bind(ivCover, tvBadge, collection);
            tvName.setText(collection.getName());
            SimpleDateFormat format = new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA);
            tvUpdate.setText(format.format(new Date(collection.getCreatedAt())));
            tvCount.setText(itemView.getContext()
                    .getString(R.string.collections_note_count, collection.getNoteCount()));
            itemView.setOnClickListener(v -> {
                if (listener != null) {
                    listener.onCollectionClick(collection);
                }
            });
            itemView.setOnLongClickListener(v -> {
                if (longClickListener != null) {
                    longClickListener.onCollectionLongClick(collection);
                    return true;
                }
                return false;
            });
        }
    }
}
