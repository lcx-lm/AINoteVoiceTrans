package com.classnote.app.ui.record;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.classnote.app.R;

public class RecordPagerAdapter extends RecyclerView.Adapter<RecordPagerAdapter.PageHolder> {

    public static final int PAGE_RECORD = 0;
    public static final int PAGE_LIVE = 1;
    private static final int PAGE_COUNT = 2;

    public interface PageCallback {
        void onRecordPageReady(View root);

        void onLivePageReady(View root);
    }

    private final LayoutInflater inflater;
    private final PageCallback callback;

    public RecordPagerAdapter(LayoutInflater inflater, PageCallback callback) {
        this.inflater = inflater;
        this.callback = callback;
    }

    @NonNull
    @Override
    public PageHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        int layout = viewType == PAGE_LIVE
                ? R.layout.page_live_transcript : R.layout.page_record_main;
        return new PageHolder(inflater.inflate(layout, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull PageHolder holder, int position) {
        if (position == PAGE_LIVE) {
            callback.onLivePageReady(holder.itemView);
        } else {
            callback.onRecordPageReady(holder.itemView);
        }
    }

    @Override
    public int getItemViewType(int position) {
        return position;
    }

    @Override
    public int getItemCount() {
        return PAGE_COUNT;
    }

    static class PageHolder extends RecyclerView.ViewHolder {
        PageHolder(@NonNull View itemView) {
            super(itemView);
        }
    }
}
