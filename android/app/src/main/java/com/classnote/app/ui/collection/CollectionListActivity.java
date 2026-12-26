package com.classnote.app.ui.collection;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.classnote.app.R;
import com.classnote.app.data.local.LectureRepository;
import com.classnote.app.model.Collection;
import com.classnote.app.util.AppExecutors;
import com.classnote.app.util.CollectionCoverHelper;
import com.google.android.material.button.MaterialButton;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class CollectionListActivity extends AppCompatActivity {

    private LectureRepository repository;
    private LinearLayout llCollections;
    private TextView tvEmpty;
    private CollectionSheet collectionSheet;
    private ActivityResultLauncher<String> coverPicker;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_collections);

        repository = LectureRepository.get(this);
        coverPicker = registerForActivityResult(
                new ActivityResultContracts.GetContent(),
                uri -> {
                    if (collectionSheet != null) {
                        collectionSheet.onCoverPicked(uri);
                    }
                });
        collectionSheet = new CollectionSheet(this, repository,
                () -> coverPicker.launch("image/*"), this::loadCollections);
        ImageButton btnBack = findViewById(R.id.btnCollectionsBack);
        llCollections = findViewById(R.id.llCollections);
        tvEmpty = findViewById(R.id.tvCollectionsEmpty);
        MaterialButton btnCreate = findViewById(R.id.btnCreateCollection);

        btnBack.setOnClickListener(v -> finish());
        btnCreate.setOnClickListener(v -> collectionSheet.showCreate());
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadCollections();
    }

    private void loadCollections() {
        AppExecutors.get().io(() -> {
            List<Collection> collections = repository.listCollections();
            AppExecutors.get().main(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                render(collections);
            });
        });
    }

    private void render(List<Collection> collections) {
        llCollections.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(this);
        SimpleDateFormat format = new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA);
        for (Collection collection : collections) {
            View item = inflater.inflate(R.layout.item_collection, llCollections, false);
            TextView tvBadge = item.findViewById(R.id.tv_badge);
            ImageView ivCover = item.findViewById(R.id.iv_cover);
            TextView tvName = item.findViewById(R.id.tv_name);
            TextView tvUpdate = item.findViewById(R.id.tv_update);
            TextView tvCount = item.findViewById(R.id.tv_count);
            CollectionCoverHelper.bind(ivCover, tvBadge, collection);
            tvName.setText(collection.getName());
            tvUpdate.setText(format.format(new Date(collection.getCreatedAt())));
            tvCount.setText(getString(R.string.collections_note_count, collection.getNoteCount()));
            item.setOnClickListener(v -> {
                Intent intent = new Intent(this, LectureListActivity.class);
                intent.putExtra(LectureListActivity.EXTRA_COLLECTION_ID, collection.getId());
                startActivity(intent);
            });
            item.setOnLongClickListener(v -> {
                collectionSheet.showEdit(collection);
                return true;
            });
            llCollections.addView(item);
        }
        tvEmpty.setVisibility(collections.isEmpty() ? View.VISIBLE : View.GONE);
    }
}

