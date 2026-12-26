package com.classnote.app.util;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Build;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import com.classnote.app.R;
import com.classnote.app.model.Collection;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Random;

/** 笔记集封面：相册图片压缩保存到应用私有目录，并在列表中异步加载。 */
public final class CollectionCoverHelper {

    private static final int MAX_SAVE_SIZE = 512;
    private static final int MAX_LOAD_SIZE = 256;
    private static final LruCache<String, Bitmap> CACHE = new LruCache<>(24);

    private CollectionCoverHelper() {
    }

    public static String importCover(Context context, Uri uri) {
        if (context == null || uri == null) {
            return "";
        }
        Bitmap source = null;
        Bitmap square = null;
        try {
            source = decodeUriSampled(context, uri, MAX_SAVE_SIZE);
            if (source == null) {
                return "";
            }
            square = centerCropSquare(source);
            File dir = new File(context.getFilesDir(), "collection_covers");
            if (!dir.exists() && !dir.mkdirs()) {
                return "";
            }
            File out = new File(dir, "cover_" + System.currentTimeMillis()
                    + "_" + Math.abs(new Random().nextInt(9999)) + ".jpg");
            try (FileOutputStream fos = new FileOutputStream(out)) {
                if (!square.compress(Bitmap.CompressFormat.JPEG, 88, fos)) {
                    return "";
                }
            }
            return out.getAbsolutePath();
        } catch (Exception ignored) {
            return "";
        } finally {
            if (square != null && square != source) {
                square.recycle();
            }
            if (source != null) {
                source.recycle();
            }
        }
    }

    public static void deleteCover(String path) {
        if (TextUtils.isEmpty(path)) {
            return;
        }
        CACHE.remove(path);
        File file = new File(path);
        if (file.exists()) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    public static void bind(ImageView coverView, TextView badgeView, Collection collection) {
        String path = collection == null ? "" : collection.getCoverPath();
        String fallback = defaultBadge(collection == null ? "" : collection.getName());
        bindPath(coverView, badgeView, path, fallback);
    }

    public static void bindPath(ImageView coverView, TextView badgeView, String path, String fallback) {
        if (coverView == null || badgeView == null) {
            return;
        }
        if (TextUtils.isEmpty(path) || !new File(path).exists()) {
            coverView.setTag(null);
            coverView.setImageDrawable(null);
            coverView.setVisibility(View.GONE);
            badgeView.setVisibility(View.VISIBLE);
            badgeView.setText(TextUtils.isEmpty(fallback) ? "集" : fallback);
            return;
        }
        badgeView.setVisibility(View.GONE);
        coverView.setVisibility(View.VISIBLE);
        coverView.setTag(path);
        Bitmap cached = CACHE.get(path);
        if (cached != null && !cached.isRecycled()) {
            coverView.setImageBitmap(cached);
            return;
        }
        coverView.setImageDrawable(null);
        AppExecutors.get().io(() -> {
            Bitmap bitmap = decodeFileSampled(path, MAX_LOAD_SIZE);
            if (bitmap != null) {
                CACHE.put(path, bitmap);
            }
            AppExecutors.get().main(() -> {
                if (path.equals(coverView.getTag())) {
                    if (bitmap != null && !bitmap.isRecycled()) {
                        coverView.setImageBitmap(bitmap);
                    } else {
                        coverView.setVisibility(View.GONE);
                        badgeView.setVisibility(View.VISIBLE);
                        badgeView.setText(TextUtils.isEmpty(fallback) ? "集" : fallback);
                    }
                }
            });
        });
    }

    public static String defaultBadge(String name) {
        if (name == null) {
            return "集";
        }
        String trimmed = name.trim();
        if (trimmed.isEmpty()) {
            return "集";
        }
        return trimmed.substring(0, trimmed.offsetByCodePoints(0, 1));
    }

    private static Bitmap decodeUriSampled(Context context, Uri uri, int maxSize) throws Exception {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ImageDecoder.Source source = ImageDecoder.createSource(context.getContentResolver(), uri);
            return ImageDecoder.decodeBitmap(source, (decoder, info, s) -> {
                int width = info.getSize().getWidth();
                int height = info.getSize().getHeight();
                int sample = 1;
                while (width / sample > maxSize || height / sample > maxSize) {
                    sample *= 2;
                }
                decoder.setTargetSampleSize(sample);
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            });
        }
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            BitmapFactory.decodeStream(in, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return null;
        }
        int sample = 1;
        while (bounds.outWidth / sample > maxSize || bounds.outHeight / sample > maxSize) {
            sample *= 2;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            return BitmapFactory.decodeStream(in, null, options);
        }
    }

    private static Bitmap centerCropSquare(Bitmap source) {
        int width = source.getWidth();
        int height = source.getHeight();
        int size = Math.min(width, height);
        int x = Math.max(0, (width - size) / 2);
        int y = Math.max(0, (height - size) / 2);
        return Bitmap.createBitmap(source, x, y, size, size);
    }

    private static Bitmap decodeFileSampled(String path, int maxSize) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null;
            }
            int sample = 1;
            while (bounds.outWidth / sample > maxSize || bounds.outHeight / sample > maxSize) {
                sample *= 2;
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            return BitmapFactory.decodeFile(path, options);
        } catch (Exception ignored) {
            return null;
        }
    }
}
