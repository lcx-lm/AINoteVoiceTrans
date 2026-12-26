package com.classnote.app.ui.record;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import com.classnote.app.model.Highlight;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 当前录音过程中的随手记录（标重点 / 随手拍 / 随手记）临时存储。
 * 录音尚未上传生成笔记前还没有 lectureId，因此先按录音 lectureUid 保存在本地偏好中，
 * 录音保存成功后由结果页统一写入 highlights 表。
 */
public final class QuickRecordStore {

    private static final String PREFS = "quick_record_store";
    private static final String KEY_PREFIX = "records_";
    private static final Gson GSON = new Gson();
    private static final Map<String, List<Highlight>> CACHE = new HashMap<>();

    public interface TimeProvider {
        long currentMs();
    }

    private static volatile TimeProvider timeProvider;

    private QuickRecordStore() {
    }

    public static void setTimeProvider(TimeProvider provider) {
        timeProvider = provider;
    }

    public static long currentTimeMs() {
        TimeProvider provider = timeProvider;
        return provider == null ? 0L : Math.max(0L, provider.currentMs());
    }

    public static synchronized List<Highlight> getRecords(Context context, String lectureUid) {
        if (TextUtils.isEmpty(lectureUid)) {
            return new ArrayList<>();
        }
        return new ArrayList<>(getInternal(context, lectureUid));
    }

    public static synchronized int count(Context context, String lectureUid) {
        if (TextUtils.isEmpty(lectureUid)) {
            return 0;
        }
        return getInternal(context, lectureUid).size();
    }

    public static synchronized void add(Context context, String lectureUid,
                                        long timeMs, String type, String content) {
        if (TextUtils.isEmpty(lectureUid)) {
            return;
        }
        List<Highlight> list = getInternal(context, lectureUid);
        Highlight highlight = new Highlight();
        highlight.setTimeMs(Math.max(0L, timeMs));
        highlight.setType(TextUtils.isEmpty(type) ? "重点" : type);
        highlight.setContent(content == null ? "" : content);
        highlight.setCreatedAt(System.currentTimeMillis());
        list.add(highlight);
        saveToPrefs(context, lectureUid, list);
    }

    public static synchronized void clear(Context context, String lectureUid) {
        if (TextUtils.isEmpty(lectureUid)) {
            return;
        }
        CACHE.remove(lectureUid);
        context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().remove(KEY_PREFIX + lectureUid).apply();
    }

    private static List<Highlight> getInternal(Context context, String lectureUid) {
        List<Highlight> cached = CACHE.get(lectureUid);
        if (cached == null) {
            cached = loadFromPrefs(context, lectureUid);
            CACHE.put(lectureUid, cached);
        }
        return cached;
    }

    private static List<Highlight> loadFromPrefs(Context context, String lectureUid) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String json = prefs.getString(KEY_PREFIX + lectureUid, null);
        if (TextUtils.isEmpty(json)) {
            return new ArrayList<>();
        }
        try {
            Type type = new TypeToken<List<Highlight>>() {
            }.getType();
            List<Highlight> loaded = GSON.fromJson(json, type);
            return loaded == null ? new ArrayList<>() : new ArrayList<>(loaded);
        } catch (RuntimeException e) {
            return new ArrayList<>();
        }
    }

    private static void saveToPrefs(Context context, String lectureUid, List<Highlight> list) {
        context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_PREFIX + lectureUid, GSON.toJson(list)).apply();
    }
}
