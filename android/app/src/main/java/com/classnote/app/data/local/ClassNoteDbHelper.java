package com.classnote.app.data.local;

import android.content.ContentValues;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

public class ClassNoteDbHelper extends SQLiteOpenHelper {

    private static final String DB_NAME = "classnote_local.db";
    /** 备份校验需要比较版本号。 */
    public static final int DB_VERSION = 8;

    private static volatile ClassNoteDbHelper instance;

    private ClassNoteDbHelper(Context context) {
        super(context.getApplicationContext(), DB_NAME, null, DB_VERSION);
    }

    public static ClassNoteDbHelper get(Context context) {
        if (instance == null) {
            synchronized (ClassNoteDbHelper.class) {
                if (instance == null) {
                    instance = new ClassNoteDbHelper(context);
                }
            }
        }
        return instance;
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        super.onConfigure(db);
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE collections ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "name TEXT NOT NULL, "
                + "cover_path TEXT NOT NULL DEFAULT '', "
                + "created_at INTEGER NOT NULL)");

        db.execSQL("CREATE TABLE lectures ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "collection_id INTEGER NOT NULL, "
                + "cloud_job_id TEXT UNIQUE, "
                + "lecture_uid TEXT, "
                + "title TEXT NOT NULL, "
                + "summary TEXT, "
                + "key_points TEXT, "
                + "action_items TEXT, "
                + "keywords TEXT, "
                + "transcript TEXT, "
                + "result_json TEXT, "
                + "summary_angle TEXT, "
                + "type TEXT NOT NULL DEFAULT 'voice', "
                + "document_text TEXT, "
                + "attachment_name TEXT, "
                + "attachment_path TEXT, "
                + "outline TEXT, "
                + "manual_note TEXT, "
                + "duration_ms INTEGER NOT NULL DEFAULT 0, "
                + "status TEXT NOT NULL DEFAULT 'DONE', "
                + "fail_stage TEXT, "
                + "fail_message TEXT, "
                + "audio_revision INTEGER NOT NULL DEFAULT 1, "
                + "is_favorite INTEGER NOT NULL DEFAULT 0, "
                + "created_at INTEGER NOT NULL, "
                + "updated_at INTEGER NOT NULL, "
                + "FOREIGN KEY(collection_id) REFERENCES collections(id))");

        db.execSQL("CREATE INDEX idx_lectures_updated ON lectures(updated_at DESC)");
        db.execSQL("CREATE INDEX idx_lectures_collection ON lectures(collection_id)");

        db.execSQL("CREATE TABLE highlights ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "lecture_id INTEGER NOT NULL, "
                + "time_ms INTEGER NOT NULL DEFAULT 0, "
                + "type TEXT NOT NULL DEFAULT '重点', "
                + "content TEXT NOT NULL, "
                + "created_at INTEGER NOT NULL, "
                + "FOREIGN KEY(lecture_id) REFERENCES lectures(id) ON DELETE CASCADE)");

        db.execSQL("CREATE TABLE flashcards ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "lecture_id INTEGER NOT NULL, "
                + "question TEXT NOT NULL, "
                + "answer TEXT NOT NULL, "
                + "quote TEXT NOT NULL DEFAULT '', "
                + "explain TEXT NOT NULL DEFAULT '', "
                + "mastered INTEGER NOT NULL DEFAULT 0, "
                + "created_at INTEGER NOT NULL, "
                + "FOREIGN KEY(lecture_id) REFERENCES lectures(id) ON DELETE CASCADE)");

        createSummaryVersionsTable(db);
        createFlashcardGenerationTable(db);

        ContentValues values = new ContentValues();
        values.put("name", "默认课程");
        values.put("created_at", System.currentTimeMillis());
        db.insert("collections", null, values);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            addColumn(db, "lectures", "type", "TEXT NOT NULL DEFAULT 'voice'");
            addColumn(db, "lectures", "document_text", "TEXT");
            addColumn(db, "lectures", "attachment_name", "TEXT");
            addColumn(db, "lectures", "attachment_path", "TEXT");
            addColumn(db, "lectures", "outline", "TEXT");
            addColumn(db, "lectures", "manual_note", "TEXT");
        }
        if (oldVersion < 3) {
            addColumn(db, "highlights", "type", "TEXT NOT NULL DEFAULT '重点'");
        }
        if (oldVersion < 4) {
            addColumn(db, "lectures", "status", "TEXT NOT NULL DEFAULT 'DONE'");
            addColumn(db, "lectures", "fail_stage", "TEXT");
            addColumn(db, "lectures", "fail_message", "TEXT");
            addColumn(db, "lectures", "audio_revision", "INTEGER NOT NULL DEFAULT 1");
        }
        if (oldVersion < 5) {
            createSummaryVersionsTable(db);
        }
        if (oldVersion < 6) {
            addColumn(db, "flashcards", "quote", "TEXT NOT NULL DEFAULT ''");
            addColumn(db, "flashcards", "explain", "TEXT NOT NULL DEFAULT ''");
        }
        if (oldVersion < 7) {
            createFlashcardGenerationTable(db);
        }
        if (oldVersion < 8) {
            addColumn(db, "collections", "cover_path", "TEXT NOT NULL DEFAULT ''");
        }
    }

    private void createFlashcardGenerationTable(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS flashcard_generation ("
                + "lecture_id INTEGER PRIMARY KEY, "
                + "status TEXT NOT NULL DEFAULT 'pending', "
                + "angle TEXT NOT NULL DEFAULT '', "
                + "error TEXT NOT NULL DEFAULT '', "
                + "updated_at INTEGER NOT NULL DEFAULT 0)");
    }

    private void createSummaryVersionsTable(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS summary_versions ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "lecture_id INTEGER NOT NULL, "
                + "angle TEXT NOT NULL, "
                + "summary TEXT, "
                + "key_points TEXT, "
                + "action_items TEXT, "
                + "keywords TEXT, "
                + "result_json TEXT, "
                + "updated_at INTEGER NOT NULL, "
                + "UNIQUE(lecture_id, angle), "
                + "FOREIGN KEY(lecture_id) REFERENCES lectures(id) ON DELETE CASCADE)");
    }

    private void addColumn(SQLiteDatabase db, String table, String column, String definition) {
        try (android.database.Cursor cursor = db.rawQuery("PRAGMA table_info(" + table + ")", null)) {
            int nameIndex = cursor.getColumnIndex("name");
            while (cursor.moveToNext()) {
                if (nameIndex >= 0 && column.equals(cursor.getString(nameIndex))) {
                    return;
                }
            }
        }
        db.execSQL("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
    }
}
