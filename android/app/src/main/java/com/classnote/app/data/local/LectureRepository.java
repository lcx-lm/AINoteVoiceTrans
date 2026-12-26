package com.classnote.app.data.local;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.text.TextUtils;

import com.classnote.app.capability.SummaryFormat;
import com.classnote.app.model.Collection;
import com.classnote.app.model.Flashcard;
import com.classnote.app.model.Highlight;
import com.classnote.app.model.JobResultData;
import com.classnote.app.model.Lecture;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class LectureRepository {

    private static volatile LectureRepository instance;

    private final ClassNoteDbHelper dbHelper;

    private LectureRepository(Context context) {
        dbHelper = ClassNoteDbHelper.get(context);
    }

    public static LectureRepository get(Context context) {
        if (instance == null) {
            synchronized (LectureRepository.class) {
                if (instance == null) {
                    instance = new LectureRepository(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    public static final String STATUS_UPLOADING = "UPLOADING";
    public static final String STATUS_TRANSCRIBING = "TRANSCRIBING";
    public static final String STATUS_SUMMARIZING = "SUMMARIZING";
    public static final String STATUS_DONE = "DONE";
    public static final String STATUS_FAILED = "FAILED";

    /** 点击 AI 总结后先插入一条处理中占位记录，首页立即显示并可持续刷新状态。 */
    public long insertProcessingLecture(String title, String lectureUid, int audioRevision,
                                        long durationMs, String attachmentPath) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        long now = System.currentTimeMillis();
        ContentValues values = new ContentValues();
        values.put("collection_id", getDefaultCollectionId(db));
        values.put("lecture_uid", lectureUid == null ? "" : lectureUid);
        values.put("title", TextUtils.isEmpty(title) ? "新录音" : title);
        values.put("summary", "");
        values.put("key_points", "");
        values.put("action_items", "");
        values.put("keywords", "");
        values.put("transcript", "");
        values.put("type", "voice");
        values.put("attachment_path", attachmentPath == null ? "" : attachmentPath);
        values.put("summary_angle", "general");
        values.put("duration_ms", Math.max(0L, durationMs));
        values.put("status", STATUS_UPLOADING);
        values.put("audio_revision", Math.max(1, audioRevision));
        values.put("is_favorite", 0);
        values.put("created_at", now);
        values.put("updated_at", now);
        return db.insertOrThrow("lectures", null, values);
    }

    public void updateLectureStatus(long lectureId, String status, String failStage, String failMessage) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put("status", TextUtils.isEmpty(status) ? STATUS_DONE : status);
        values.put("fail_stage", failStage == null ? "" : failStage);
        values.put("fail_message", failMessage == null ? "" : failMessage);
        values.put("updated_at", System.currentTimeMillis());
        db.update("lectures", values, "id = ?", new String[]{String.valueOf(lectureId)});
    }

    public void updateLectureJob(long lectureId, String jobId, String status) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put("cloud_job_id", jobId);
        values.put("status", TextUtils.isEmpty(status) ? STATUS_TRANSCRIBING : status);
        values.put("fail_stage", "");
        values.put("fail_message", "");
        values.put("updated_at", System.currentTimeMillis());
        db.update("lectures", values, "id = ?", new String[]{String.valueOf(lectureId)});
    }

    public List<Lecture> listProcessingLectures() {
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        String sql = "SELECT l.*, c.name AS collection_name FROM lectures l "
                + "JOIN collections c ON c.id = l.collection_id "
                + "WHERE l.status IN ('UPLOADING','TRANSCRIBING','SUMMARIZING') "
                + "ORDER BY l.updated_at DESC";
        return queryLectures(db, sql, null);
    }

    public long saveJobResult(JobResultData data, String fallbackLectureUid, long durationMs) {
        JsonObject result = data.getResult() == null ? new JsonObject() : data.getResult();
        String title = optString(result, "title", "");
        if (TextUtils.isEmpty(title)) {
            title = "课堂笔记 " + new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date());
        }
        String lectureUid = optString(result, "lectureUid", fallbackLectureUid);
        String summary = optString(result, "summary", "");
        String keyPoints = joinArray(result.get("keyPoints"));
        String actionItems = joinArray(result.get("actionItems"));
        String keywords = joinArray(result.get("keywords"));
        String transcript = optString(result, "transcript", "");
        String resultJson = result.toString();

        SQLiteDatabase db = dbHelper.getWritableDatabase();
        long now = System.currentTimeMillis();

        Long existingId = findIdByJobId(db, data.getJobId());
        if (existingId != null) {
            ContentValues values = new ContentValues();
            values.put("lecture_uid", lectureUid);
            values.put("title", title);
            values.put("summary", summary);
            values.put("key_points", keyPoints);
            values.put("action_items", actionItems);
            values.put("keywords", keywords);
            values.put("transcript", transcript);
            values.put("result_json", resultJson);
            values.put("summary_angle", "general");
            if (durationMs > 0) {
                values.put("duration_ms", durationMs);
            }
            values.put("status", STATUS_DONE);
            values.put("fail_stage", "");
            values.put("fail_message", "");
            values.put("updated_at", now);
            db.update("lectures", values, "id = ?", new String[]{String.valueOf(existingId)});
            return existingId;
        }

        long collectionId = getDefaultCollectionId(db);
        ContentValues values = new ContentValues();
        values.put("collection_id", collectionId);
        values.put("cloud_job_id", data.getJobId());
        values.put("lecture_uid", lectureUid);
        values.put("title", title);
        values.put("summary", summary);
        values.put("key_points", keyPoints);
        values.put("action_items", actionItems);
        values.put("keywords", keywords);
        values.put("transcript", transcript);
        values.put("result_json", resultJson);
        values.put("summary_angle", "general");
        values.put("duration_ms", Math.max(0L, durationMs));
        values.put("status", STATUS_DONE);
        values.put("is_favorite", 0);
        values.put("created_at", now);
        values.put("updated_at", now);
        return db.insertOrThrow("lectures", null, values);
    }

    public List<Lecture> listLectures(boolean favoritesOnly) {
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        String sql = "SELECT l.*, c.name AS collection_name FROM lectures l "
                + "JOIN collections c ON c.id = l.collection_id "
                + (favoritesOnly ? "WHERE l.is_favorite = 1 " : "")
                + "ORDER BY l.updated_at DESC";
        return queryLectures(db, sql, null);
    }

    public List<Lecture> listLecturesByCollection(long collectionId) {
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        String sql = "SELECT l.*, c.name AS collection_name FROM lectures l "
                + "JOIN collections c ON c.id = l.collection_id "
                + "WHERE l.collection_id = ? ORDER BY l.updated_at DESC";
        return queryLectures(db, sql, new String[]{String.valueOf(collectionId)});
    }

    public List<Lecture> searchLectures(String query) {
        if (TextUtils.isEmpty(query)) {
            return listLectures(false);
        }
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        String like = "%" + query.trim() + "%";
        String sql = "SELECT l.*, c.name AS collection_name FROM lectures l "
                + "JOIN collections c ON c.id = l.collection_id "
                + "WHERE l.title LIKE ? OR l.summary LIKE ? OR l.transcript LIKE ? OR l.keywords LIKE ? "
                + "ORDER BY l.updated_at DESC";
        return queryLectures(db, sql, new String[]{like, like, like, like});
    }

    public Lecture getLecture(long id) {
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        String sql = "SELECT l.*, c.name AS collection_name FROM lectures l "
                + "JOIN collections c ON c.id = l.collection_id WHERE l.id = ?";
        List<Lecture> list = queryLectures(db, sql, new String[]{String.valueOf(id)});
        return list.isEmpty() ? null : list.get(0);
    }

    public void setFavorite(long lectureId, boolean favorite) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put("is_favorite", favorite ? 1 : 0);
        values.put("updated_at", System.currentTimeMillis());
        db.update("lectures", values, "id = ?", new String[]{String.valueOf(lectureId)});
    }

    public void deleteLecture(long lectureId) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        db.delete("lectures", "id = ?", new String[]{String.valueOf(lectureId)});
    }

    public void deleteLectures(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        db.beginTransaction();
        try {
            for (Long id : ids) {
                if (id != null) {
                    db.delete("lectures", "id = ?", new String[]{String.valueOf(id)});
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public void updateTitle(long lectureId, String title) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put("title", title.trim());
        values.put("updated_at", System.currentTimeMillis());
        db.update("lectures", values, "id = ?", new String[]{String.valueOf(lectureId)});
    }

    public void updateAttachmentPath(long lectureId, String path) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put("attachment_path", path);
        values.put("updated_at", System.currentTimeMillis());
        db.update("lectures", values, "id = ?", new String[]{String.valueOf(lectureId)});
    }

    public void renameCollection(long collectionId, String name) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put("name", name.trim());
        db.update("collections", values, "id = ?", new String[]{String.valueOf(collectionId)});
    }

    public void deleteCollection(long collectionId) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        long fallbackId = getDefaultCollectionId(db);
        if (fallbackId == collectionId) {
            return;
        }
        ContentValues values = new ContentValues();
        values.put("collection_id", fallbackId);
        db.update("lectures", values, "collection_id = ?", new String[]{String.valueOf(collectionId)});
        db.delete("collections", "id = ?", new String[]{String.valueOf(collectionId)});
    }

    public long insertDocumentLecture(String title, String documentText, String attachmentName,
                                      String attachmentPath) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        long now = System.currentTimeMillis();
        ContentValues values = new ContentValues();
        values.put("collection_id", getDefaultCollectionId(db));
        values.put("title", title);
        values.put("type", "doc");
        values.put("document_text", documentText);
        values.put("transcript", documentText);
        values.put("attachment_name", attachmentName);
        values.put("attachment_path", attachmentPath);
        values.put("summary_angle", "general");
        values.put("created_at", now);
        values.put("updated_at", now);
        return db.insertOrThrow("lectures", null, values);
    }

    public long insertImportedLecture(String title, String type, String summary, String keyPoints,
                                      String actionItems, String keywords, String transcript,
                                      String outline, String manualNote, String documentText,
                                      String attachmentName, String attachmentPath,
                                      List<Highlight> highlights, long durationMs) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        long now = System.currentTimeMillis();
        ContentValues values = new ContentValues();
        values.put("collection_id", getDefaultCollectionId(db));
        values.put("title", TextUtils.isEmpty(title) ? "导入的笔记" : title);
        values.put("type", TextUtils.isEmpty(type) ? "voice" : type);
        values.put("summary", summary == null ? "" : summary);
        values.put("key_points", keyPoints == null ? "" : keyPoints);
        values.put("action_items", actionItems == null ? "" : actionItems);
        values.put("keywords", keywords == null ? "" : keywords);
        values.put("transcript", transcript == null ? "" : transcript);
        values.put("outline", outline == null ? "" : outline);
        values.put("manual_note", manualNote == null ? "" : manualNote);
        values.put("document_text", documentText == null ? "" : documentText);
        values.put("attachment_name", attachmentName);
        values.put("attachment_path", attachmentPath);
        values.put("summary_angle", "general");
        values.put("duration_ms", Math.max(0L, durationMs));
        values.put("is_favorite", 0);
        values.put("created_at", now);
        values.put("updated_at", now);
        long id = db.insertOrThrow("lectures", null, values);
        if (highlights != null) {
            for (Highlight highlight : highlights) {
                ContentValues hv = new ContentValues();
                hv.put("lecture_id", id);
                hv.put("time_ms", Math.max(0L, highlight.getTimeMs()));
                hv.put("type", TextUtils.isEmpty(highlight.getType()) ? "重点" : highlight.getType());
                hv.put("content", highlight.getContent());
                hv.put("created_at", now);
                db.insert("highlights", null, hv);
            }
        }
        return id;
    }

    public static class SummaryVersion {
        public String summary;
        public String keyPoints;
        public String actionItems;
        public String keywords;
        public String resultJson;
        public String angle;
    }

    public void applyJobResultToLecture(JobResultData data, long lectureId) {
        JsonObject result = data.getResult() == null ? new JsonObject() : data.getResult();
        applyResultJsonToLecture(lectureId, result, null);
    }

    public void applyJobResultToLecture(JobResultData data, long lectureId, String summaryAngle) {
        JsonObject result = data.getResult() == null ? new JsonObject() : data.getResult();
        applyResultJsonToLecture(lectureId, result, summaryAngle);
    }

    private void applyResultJsonToLecture(long lectureId, JsonObject result, String summaryAngle) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        String oldJson = null;
        try (Cursor cursor = db.rawQuery("SELECT result_json FROM lectures WHERE id = ?",
                new String[]{String.valueOf(lectureId)})) {
            if (cursor.moveToFirst()) {
                oldJson = cursor.getString(0);
            }
        } catch (RuntimeException ignored) {
        }
        if (!TextUtils.isEmpty(oldJson)) {
            try {
                JsonObject old = com.google.gson.JsonParser.parseString(oldJson).getAsJsonObject();
                JsonElement oldParts = old.get("transcriptParts");
                JsonElement newParts = result.get("transcriptParts");
                boolean newPartsEmpty = newParts == null || !newParts.isJsonArray()
                        || newParts.getAsJsonArray().size() == 0;
                if (oldParts != null && oldParts.isJsonArray() && newPartsEmpty) {
                    result.add("transcriptParts", oldParts);
                }
                String oldTranscript = old.has("transcript") && !old.get("transcript").isJsonNull()
                        ? old.get("transcript").getAsString() : "";
                String newTranscript = result.has("transcript") && !result.get("transcript").isJsonNull()
                        ? result.get("transcript").getAsString() : "";
                if (!TextUtils.isEmpty(oldTranscript) && TextUtils.isEmpty(newTranscript)) {
                    result.addProperty("transcript", oldTranscript);
                }
            } catch (RuntimeException ignored) {
            }
        }
        String rawSummary = optString(result, "summary", "");
        String normalizedSummary = SummaryFormat.ensureTitle(rawSummary, optString(result, "title", ""));
        if (!normalizedSummary.equals(rawSummary)) {
            result.addProperty("summary", normalizedSummary);
        }
        ContentValues values = new ContentValues();
        values.put("summary", normalizedSummary);
        values.put("key_points", joinArray(result.get("keyPoints")));
        values.put("action_items", joinArray(result.get("actionItems")));
        values.put("keywords", joinArray(result.get("keywords")));
        values.put("result_json", result.toString());
        if (!TextUtils.isEmpty(summaryAngle)) {
            values.put("summary_angle", summaryAngle);
        }
        values.put("updated_at", System.currentTimeMillis());
        db.update("lectures", values, "id = ?", new String[]{String.valueOf(lectureId)});
        if (!TextUtils.isEmpty(summaryAngle)) {
            ContentValues versionValues = new ContentValues();
            versionValues.put("lecture_id", lectureId);
            versionValues.put("angle", summaryAngle);
            versionValues.put("summary", optString(result, "summary", ""));
            versionValues.put("key_points", joinArray(result.get("keyPoints")));
            versionValues.put("action_items", joinArray(result.get("actionItems")));
            versionValues.put("keywords", joinArray(result.get("keywords")));
            versionValues.put("result_json", result.toString());
            versionValues.put("updated_at", System.currentTimeMillis());
            db.insertWithOnConflict("summary_versions", null, versionValues,
                    SQLiteDatabase.CONFLICT_REPLACE);
        }
    }

    public void saveSummaryVersion(long lectureId, String angle, JobResultData data) {
        if (TextUtils.isEmpty(angle)) {
            return;
        }
        JsonObject result = data.getResult() == null ? new JsonObject() : data.getResult();
        String rawSummary = optString(result, "summary", "");
        String normalizedSummary = SummaryFormat.ensureTitle(rawSummary, optString(result, "title", ""));
        if (!normalizedSummary.equals(rawSummary)) {
            result.addProperty("summary", normalizedSummary);
        }
        ContentValues values = new ContentValues();
        values.put("lecture_id", lectureId);
        values.put("angle", angle);
        values.put("summary", normalizedSummary);
        values.put("key_points", joinArray(result.get("keyPoints")));
        values.put("action_items", joinArray(result.get("actionItems")));
        values.put("keywords", joinArray(result.get("keywords")));
        values.put("result_json", result.toString());
        values.put("updated_at", System.currentTimeMillis());
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        db.insertWithOnConflict("summary_versions", null, values, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public void saveSummaryVersion(long lectureId, String angle, String summary, String keyPoints,
                                   String actionItems, String keywords, JsonObject resultJson) {
        if (TextUtils.isEmpty(angle)) {
            return;
        }
        ContentValues values = new ContentValues();
        values.put("lecture_id", lectureId);
        values.put("angle", angle);
        values.put("summary", summary == null ? "" : summary);
        values.put("key_points", keyPoints == null ? "" : keyPoints);
        values.put("action_items", actionItems == null ? "" : actionItems);
        values.put("keywords", keywords == null ? "" : keywords);
        values.put("result_json", resultJson == null ? "{}" : resultJson.toString());
        values.put("updated_at", System.currentTimeMillis());
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        db.insertWithOnConflict("summary_versions", null, values, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public SummaryVersion getSummaryVersion(long lectureId, String angle) {
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        try (Cursor cursor = db.query("summary_versions", null, "lecture_id = ? AND angle = ?",
                new String[]{String.valueOf(lectureId), angle}, null, null, null)) {
            if (cursor.moveToFirst()) {
                SummaryVersion version = new SummaryVersion();
                version.angle = angle;
                version.summary = cursor.getString(cursor.getColumnIndexOrThrow("summary"));
                version.keyPoints = cursor.getString(cursor.getColumnIndexOrThrow("key_points"));
                version.actionItems = cursor.getString(cursor.getColumnIndexOrThrow("action_items"));
                version.keywords = cursor.getString(cursor.getColumnIndexOrThrow("keywords"));
                version.resultJson = cursor.getString(cursor.getColumnIndexOrThrow("result_json"));
                return version;
            }
        }
        return null;
    }

    public boolean applySummaryVersionToLecture(long lectureId, String angle) {
        SummaryVersion version = getSummaryVersion(lectureId, angle);
        if (version == null) {
            return false;
        }
        JsonObject result = new JsonObject();
        if (!TextUtils.isEmpty(version.resultJson)) {
            try {
                result = com.google.gson.JsonParser.parseString(version.resultJson).getAsJsonObject();
            } catch (RuntimeException ignored) {
            }
        }
        if (!result.has("summary")) {
            result.addProperty("summary", version.summary == null ? "" : version.summary);
        }
        if (!result.has("keyPoints") && !TextUtils.isEmpty(version.keyPoints)) {
            result.addProperty("keyPoints", version.keyPoints);
        }
        if (!result.has("actionItems") && !TextUtils.isEmpty(version.actionItems)) {
            result.addProperty("actionItems", version.actionItems);
        }
        if (!result.has("keywords") && !TextUtils.isEmpty(version.keywords)) {
            result.addProperty("keywords", version.keywords);
        }
        applyResultJsonToLecture(lectureId, result, angle);
        return true;
    }

    public void updateSummaryFields(long lectureId, String summary, String keyPoints,
                                    String actionItems, String keywords) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put("summary", summary);
        values.put("key_points", keyPoints);
        values.put("action_items", actionItems);
        values.put("keywords", keywords);
        values.put("updated_at", System.currentTimeMillis());
        db.update("lectures", values, "id = ?", new String[]{String.valueOf(lectureId)});
    }

    public void updateTranscriptParts(long lectureId, String transcript, JsonArray parts) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        String oldJson = null;
        try (Cursor cursor = db.rawQuery("SELECT result_json FROM lectures WHERE id = ?",
                new String[]{String.valueOf(lectureId)})) {
            if (cursor.moveToFirst()) {
                oldJson = cursor.getString(0);
            }
        } catch (RuntimeException ignored) {
        }
        JsonObject root = new JsonObject();
        if (!TextUtils.isEmpty(oldJson)) {
            try {
                JsonElement parsed = com.google.gson.JsonParser.parseString(oldJson);
                if (parsed.isJsonObject()) {
                    root = parsed.getAsJsonObject();
                }
            } catch (RuntimeException ignored) {
            }
        }
        root.addProperty("transcript", transcript == null ? "" : transcript);
        if (parts != null) {
            root.add("transcriptParts", parts);
        }
        ContentValues values = new ContentValues();
        values.put("transcript", transcript == null ? "" : transcript);
        values.put("result_json", root.toString());
        values.put("updated_at", System.currentTimeMillis());
        db.update("lectures", values, "id = ?", new String[]{String.valueOf(lectureId)});
    }

    public long insertFlashcard(long lectureId, String question, String answer) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put("lecture_id", lectureId);
        values.put("question", question);
        values.put("answer", answer);
        values.put("mastered", 0);
        values.put("created_at", System.currentTimeMillis());
        return db.insertOrThrow("flashcards", null, values);
    }

    public void replaceFlashcards(long lectureId, List<Flashcard> cards) {
        replaceFlashcards(lectureId, cards, "");
    }

    public void replaceFlashcards(long lectureId, List<Flashcard> cards, String angle) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("flashcards", "lecture_id = ?", new String[]{String.valueOf(lectureId)});
            long now = System.currentTimeMillis();
            for (Flashcard card : cards) {
                ContentValues values = new ContentValues();
                values.put("lecture_id", lectureId);
                values.put("question", card.getQuestion());
                values.put("answer", card.getAnswer());
                values.put("quote", card.getQuote() == null ? "" : card.getQuote());
                values.put("explain", card.getExplain() == null ? "" : card.getExplain());
                values.put("mastered", card.isMastered() ? 1 : 0);
                values.put("created_at", now);
                db.insertOrThrow("flashcards", null, values);
            }
            saveFlashcardGeneration(db, lectureId, "generated",
                    angle == null ? "" : angle, "", now);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public void setFlashcardGenerationStatus(long lectureId, String status, String angle, String error) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        saveFlashcardGeneration(db, lectureId, status,
                angle == null ? "" : angle, error == null ? "" : error, System.currentTimeMillis());
    }

    public FlashcardGeneration getFlashcardGeneration(long lectureId) {
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        try (Cursor cursor = db.query("flashcard_generation", null, "lecture_id = ?",
                new String[]{String.valueOf(lectureId)}, null, null, null)) {
            if (cursor.moveToFirst()) {
                FlashcardGeneration meta = new FlashcardGeneration();
                meta.status = cursor.getString(cursor.getColumnIndexOrThrow("status"));
                meta.angle = cursor.getString(cursor.getColumnIndexOrThrow("angle"));
                meta.error = cursor.getString(cursor.getColumnIndexOrThrow("error"));
                meta.updatedAt = cursor.getLong(cursor.getColumnIndexOrThrow("updated_at"));
                return meta;
            }
        }
        return null;
    }

    private void saveFlashcardGeneration(SQLiteDatabase db, long lectureId, String status,
                                         String angle, String error, long updatedAt) {
        ContentValues values = new ContentValues();
        values.put("lecture_id", lectureId);
        values.put("status", status);
        values.put("angle", angle);
        values.put("error", error);
        values.put("updated_at", updatedAt);
        db.insertWithOnConflict("flashcard_generation", null, values, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public static class FlashcardGeneration {
        public String status;
        public String angle;
        public String error;
        public long updatedAt;
    }

    public List<Flashcard> listFlashcards(long lectureId) {
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        List<Flashcard> list = new ArrayList<>();
        try (Cursor cursor = db.query("flashcards", null, "lecture_id = ?",
                new String[]{String.valueOf(lectureId)}, null, null, "id ASC")) {
            while (cursor.moveToNext()) {
                Flashcard card = new Flashcard();
                card.setId(cursor.getLong(cursor.getColumnIndexOrThrow("id")));
                card.setLectureId(cursor.getLong(cursor.getColumnIndexOrThrow("lecture_id")));
                card.setQuestion(cursor.getString(cursor.getColumnIndexOrThrow("question")));
                card.setAnswer(cursor.getString(cursor.getColumnIndexOrThrow("answer")));
                card.setQuote(cursor.getString(cursor.getColumnIndexOrThrow("quote")));
                card.setExplain(cursor.getString(cursor.getColumnIndexOrThrow("explain")));
                card.setMastered(cursor.getInt(cursor.getColumnIndexOrThrow("mastered")) == 1);
                card.setCreatedAt(cursor.getLong(cursor.getColumnIndexOrThrow("created_at")));
                list.add(card);
            }
        }
        return list;
    }

    public void markFlashcardMastered(long cardId, boolean mastered) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put("mastered", mastered ? 1 : 0);
        db.update("flashcards", values, "id = ?", new String[]{String.valueOf(cardId)});
    }

    public List<Collection> listCollections() {
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        List<Collection> list = new ArrayList<>();
        String sql = "SELECT c.id, c.name, c.cover_path, c.created_at, "
                + "(SELECT COUNT(*) FROM lectures l WHERE l.collection_id = c.id) AS note_count "
                + "FROM collections c ORDER BY c.id ASC";
        try (Cursor cursor = db.rawQuery(sql, null)) {
            while (cursor.moveToNext()) {
                Collection collection = new Collection();
                collection.setId(cursor.getLong(0));
                collection.setName(cursor.getString(1));
                collection.setCoverPath(cursor.getString(2) == null ? "" : cursor.getString(2));
                collection.setCreatedAt(cursor.getLong(3));
                collection.setNoteCount(cursor.getInt(4));
                list.add(collection);
            }
        }
        return list;
    }

    public long createCollection(String name) {
        return createCollection(name, "");
    }

    public long createCollection(String name, String coverPath) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put("name", name.trim());
        values.put("cover_path", coverPath == null ? "" : coverPath);
        values.put("created_at", System.currentTimeMillis());
        return db.insertOrThrow("collections", null, values);
    }

    public void updateCollectionCover(long collectionId, String coverPath) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put("cover_path", coverPath == null ? "" : coverPath);
        db.update("collections", values, "id = ?", new String[]{String.valueOf(collectionId)});
    }

    public Collection getCollection(long id) {
        for (Collection collection : listCollections()) {
            if (collection.getId() == id) {
                return collection;
            }
        }
        return null;
    }

    public void setLectureCollection(long lectureId, long collectionId) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put("collection_id", collectionId);
        values.put("updated_at", System.currentTimeMillis());
        db.update("lectures", values, "id = ?", new String[]{String.valueOf(lectureId)});
    }

    public void addHighlight(long lectureId, long timeMs, String content) {
        addHighlight(lectureId, timeMs, "重点", content);
    }

    public void addHighlight(long lectureId, long timeMs, String type, String content) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put("lecture_id", lectureId);
        values.put("time_ms", Math.max(0L, timeMs));
        values.put("type", TextUtils.isEmpty(type) ? "重点" : type);
        values.put("content", content == null ? "" : content.trim());
        values.put("created_at", System.currentTimeMillis());
        db.insertOrThrow("highlights", null, values);
    }

    public void insertHighlightsIfEmpty(long lectureId, List<Highlight> highlights) {
        if (highlights == null || highlights.isEmpty()) {
            return;
        }
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        try (Cursor cursor = db.rawQuery("SELECT COUNT(*) FROM highlights WHERE lecture_id = ?",
                new String[]{String.valueOf(lectureId)})) {
            if (cursor.moveToFirst() && cursor.getInt(0) > 0) {
                return;
            }
        }
        long now = System.currentTimeMillis();
        db.beginTransaction();
        try {
            for (Highlight highlight : highlights) {
                if (highlight == null) {
                    continue;
                }
                ContentValues values = new ContentValues();
                values.put("lecture_id", lectureId);
                values.put("time_ms", Math.max(0L, highlight.getTimeMs()));
                values.put("type", TextUtils.isEmpty(highlight.getType()) ? "重点" : highlight.getType());
                values.put("content", highlight.getContent() == null ? "" : highlight.getContent());
                values.put("created_at", now);
                db.insertOrThrow("highlights", null, values);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public List<Highlight> listHighlights(long lectureId) {
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        List<Highlight> list = new ArrayList<>();
        try (Cursor cursor = db.query("highlights", null, "lecture_id = ?",
                new String[]{String.valueOf(lectureId)}, null, null, "time_ms ASC, id ASC")) {
            while (cursor.moveToNext()) {
                Highlight highlight = new Highlight();
                highlight.setId(cursor.getLong(cursor.getColumnIndexOrThrow("id")));
                highlight.setLectureId(cursor.getLong(cursor.getColumnIndexOrThrow("lecture_id")));
                highlight.setTimeMs(cursor.getLong(cursor.getColumnIndexOrThrow("time_ms")));
                highlight.setType(valueOr(cursor, "type", "重点"));
                highlight.setContent(cursor.getString(cursor.getColumnIndexOrThrow("content")));
                highlight.setCreatedAt(cursor.getLong(cursor.getColumnIndexOrThrow("created_at")));
                list.add(highlight);
            }
        }
        return list;
    }

    public void deleteHighlight(long highlightId) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        db.delete("highlights", "id = ?", new String[]{String.valueOf(highlightId)});
    }

    public List<Flashcard> listAllFlashcards() {
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        List<Flashcard> list = new ArrayList<>();
        String sql = "SELECT f.id, f.lecture_id, f.question, f.answer, f.quote, f.explain, "
                + "f.mastered, f.created_at, l.title AS lecture_title FROM flashcards f "
                + "JOIN lectures l ON l.id = f.lecture_id "
                + "ORDER BY f.mastered ASC, f.id DESC";
        try (Cursor cursor = db.rawQuery(sql, null)) {
            while (cursor.moveToNext()) {
                Flashcard card = new Flashcard();
                card.setId(cursor.getLong(0));
                card.setLectureId(cursor.getLong(1));
                card.setQuestion(cursor.getString(2));
                card.setAnswer(cursor.getString(3));
                card.setQuote(cursor.getString(4));
                card.setExplain(cursor.getString(5));
                card.setMastered(cursor.getInt(6) == 1);
                card.setCreatedAt(cursor.getLong(7));
                card.setLectureTitle(cursor.getString(8));
                list.add(card);
            }
        }
        return list;
    }

    private List<Lecture> queryLectures(SQLiteDatabase db, String sql, String[] args) {
        List<Lecture> list = new ArrayList<>();
        try (Cursor cursor = db.rawQuery(sql, args)) {
            while (cursor.moveToNext()) {
                Lecture lecture = new Lecture();
                lecture.setId(cursor.getLong(cursor.getColumnIndexOrThrow("id")));
                lecture.setCollectionId(cursor.getLong(cursor.getColumnIndexOrThrow("collection_id")));
                lecture.setCollectionName(cursor.getString(cursor.getColumnIndexOrThrow("collection_name")));
                lecture.setCloudJobId(cursor.getString(cursor.getColumnIndexOrThrow("cloud_job_id")));
                lecture.setLectureUid(cursor.getString(cursor.getColumnIndexOrThrow("lecture_uid")));
                lecture.setTitle(cursor.getString(cursor.getColumnIndexOrThrow("title")));
                lecture.setSummary(cursor.getString(cursor.getColumnIndexOrThrow("summary")));
                lecture.setKeyPoints(cursor.getString(cursor.getColumnIndexOrThrow("key_points")));
                lecture.setActionItems(cursor.getString(cursor.getColumnIndexOrThrow("action_items")));
                lecture.setKeywords(cursor.getString(cursor.getColumnIndexOrThrow("keywords")));
                lecture.setTranscript(cursor.getString(cursor.getColumnIndexOrThrow("transcript")));
                lecture.setResultJson(cursor.getString(cursor.getColumnIndexOrThrow("result_json")));
                lecture.setSummaryAngle(cursor.getString(cursor.getColumnIndexOrThrow("summary_angle")));
                lecture.setType(valueOr(cursor, "type", "voice"));
                lecture.setDocumentText(valueOr(cursor, "document_text", null));
                lecture.setAttachmentName(valueOr(cursor, "attachment_name", null));
                lecture.setAttachmentPath(valueOr(cursor, "attachment_path", null));
                lecture.setOutline(valueOr(cursor, "outline", null));
                lecture.setManualNote(valueOr(cursor, "manual_note", null));
                lecture.setDurationMs(cursor.getLong(cursor.getColumnIndexOrThrow("duration_ms")));
                lecture.setStatus(valueOr(cursor, "status", STATUS_DONE));
                lecture.setFailStage(valueOr(cursor, "fail_stage", ""));
                lecture.setFailMessage(valueOr(cursor, "fail_message", ""));
                lecture.setAudioRevision(cursor.getInt(cursor.getColumnIndexOrThrow("audio_revision")));
                lecture.setFavorite(cursor.getInt(cursor.getColumnIndexOrThrow("is_favorite")) == 1);
                lecture.setCreatedAt(cursor.getLong(cursor.getColumnIndexOrThrow("created_at")));
                lecture.setUpdatedAt(cursor.getLong(cursor.getColumnIndexOrThrow("updated_at")));
                list.add(lecture);
            }
        }
        return list;
    }

    public long getDefaultCollectionId() {
        return getDefaultCollectionId(dbHelper.getWritableDatabase());
    }

    private String valueOr(Cursor cursor, String column, String fallback) {
        int index = cursor.getColumnIndex(column);
        if (index < 0) {
            return fallback;
        }
        String value = cursor.getString(index);
        return value == null ? fallback : value;
    }

    private long getDefaultCollectionId(SQLiteDatabase db) {
        try (Cursor cursor = db.rawQuery("SELECT id FROM collections ORDER BY id ASC LIMIT 1", null)) {
            if (cursor.moveToFirst()) {
                return cursor.getLong(0);
            }
        }
        ContentValues values = new ContentValues();
        values.put("name", "默认课程");
        values.put("created_at", System.currentTimeMillis());
        return db.insertOrThrow("collections", null, values);
    }

    private Long findIdByJobId(SQLiteDatabase db, String jobId) {
        if (TextUtils.isEmpty(jobId)) {
            return null;
        }
        try (Cursor cursor = db.query("lectures", new String[]{"id"}, "cloud_job_id = ?",
                new String[]{jobId}, null, null, null)) {
            if (cursor.moveToFirst()) {
                return cursor.getLong(0);
            }
        }
        return null;
    }

    private String optString(JsonObject object, String key, String fallback) {
        JsonElement element = object.get(key);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
            return fallback;
        }
        String value = element.getAsString();
        return TextUtils.isEmpty(value) ? fallback : value;
    }

    private String joinArray(JsonElement element) {
        if (element == null || !element.isJsonArray()) {
            return "";
        }
        JsonArray array = element.getAsJsonArray();
        StringBuilder builder = new StringBuilder();
        for (JsonElement item : array) {
            if (item == null || item.isJsonNull()) {
                continue;
            }
            String text = item.isJsonPrimitive() ? item.getAsString() : item.toString();
            if (TextUtils.isEmpty(text)) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append('\n');
            }
            builder.append(text);
        }
        return builder.toString();
    }
}
