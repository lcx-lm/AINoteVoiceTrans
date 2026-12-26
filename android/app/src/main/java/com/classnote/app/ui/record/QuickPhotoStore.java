package com.classnote.app.ui.record;

import android.content.Context;
import android.net.Uri;
import android.text.TextUtils;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/** 随手拍照片的本地存储工具：统一存到应用私有目录 quick_photos 下。 */
public final class QuickPhotoStore {

    private QuickPhotoStore() {
    }

    public static File newPhotoFile(Context context, String lectureUid) {
        File dir = new File(context.getExternalFilesDir(null), "quick_photos");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        String safeUid = TextUtils.isEmpty(lectureUid) ? "record" : lectureUid.replaceAll("[^a-zA-Z0-9_-]", "_");
        return new File(dir, "quick_" + safeUid + "_" + System.currentTimeMillis() + ".jpg");
    }

    public static Uri uriFor(Context context, File file) {
        return FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", file);
    }

    public static File copyFromUri(Context context, Uri uri, String lectureUid) {
        File dest = newPhotoFile(context, lectureUid);
        try (InputStream in = context.getContentResolver().openInputStream(uri);
             FileOutputStream out = new FileOutputStream(dest)) {
            if (in == null) {
                return null;
            }
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
            return dest;
        } catch (Exception e) {
            if (dest.exists()) {
                dest.delete();
            }
            return null;
        }
    }

    public static void deleteForLecture(Context context, String lectureUid) {
        if (TextUtils.isEmpty(lectureUid)) {
            return;
        }
        File dir = new File(context.getExternalFilesDir(null), "quick_photos");
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        String safeUid = lectureUid.replaceAll("[^a-zA-Z0-9_-]", "_");
        String prefix = "quick_" + safeUid + "_";
        for (File file : files) {
            if (file.getName().startsWith(prefix)) {
                file.delete();
            }
        }
    }
}
