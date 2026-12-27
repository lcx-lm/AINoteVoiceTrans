package com.classnote.app.capability;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;

import com.classnote.app.BuildConfig;
import com.classnote.app.data.local.ClassNoteDbHelper;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * 全量备份与恢复：把数据库快照、导入音频、文档附件、笔记集封面、随手拍与常用偏好打成一个 zip，
 * 换机或重装后可一键恢复。登录会话与云端密钥不进入备份。
 *
 * zip 结构：
 *   manifest.json          备份说明（时间、版本、条目数）
 *   classnote_local.db     数据库快照（VACUUM INTO 生成，包含 WAL 中的数据）
 *   files/...              应用内部文件（audio_imports、documents、collection_covers 等）
 *   external/...           应用外部私有文件（随手拍）
 *   shared_prefs/*.xml     主题、搜索历史、小聆历史等白名单偏好
 */
public final class BackupManager {

    private static final String DB_NAME = "classnote_local.db";
    private static final String MANIFEST = "manifest.json";
    private static final int MAX_RESTORE_ENTRIES = 5000;
    private static final long MAX_RESTORE_BYTES = 1024L * 1024 * 1024;
    /** 备份目录最多保留的份数（含本次），避免旧备份无限累积占用存储。 */
    private static final int MAX_BACKUP_FILES = 5;
    /** 白名单偏好：只备份学习相关的本地偏好；登录会话、服务器地址不恢复。 */
    private static final String[] SHARED_PREFS_WHITELIST = {
            "classnote_prefs", "search_history_prefs", "xiaoling_prefs",
            "xiaozhi_prefs", "record_prefs"};
    private static final String[] INTERNAL_DIRS = {
            "audio_imports", "documents", "collection_covers", "profile"};
    private static final String[] EXTERNAL_DIRS = {"quick_photos"};
    /** 恢复前必须存在的业务表，缺表说明备份损坏或来自别的应用。 */
    private static final String[] REQUIRED_TABLES = {
            "collections", "lectures", "highlights", "flashcards"};

    private BackupManager() {
    }

    /** 导出备份到应用外部私有目录 backup/，返回生成的 zip 文件。 */
    public static File exportBackup(Context context) throws IOException {
        Context app = context.getApplicationContext();
        File outDir = new File(app.getExternalFilesDir(null), "backup");
        if (!outDir.exists() && !outDir.mkdirs()) {
            throw new IOException("无法创建备份目录");
        }
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(new Date());
        File outFile = new File(outDir, "classnote_backup_" + stamp + ".zip");
        File dbSnapshot = new File(app.getCacheDir(), "backup_db_snapshot.db");
        if (dbSnapshot.exists()) {
            dbSnapshot.delete();
        }
        int[] count = {0};
        try (ZipOutputStream zos = new ZipOutputStream(
                new BufferedOutputStream(new FileOutputStream(outFile)))) {
            //步骤1：数据库快照。优先 VACUUM INTO 得到一致快照；失败则直接拷贝数据库文件
            boolean snapshotReady = snapshotDatabase(app, dbSnapshot);
            if (!snapshotReady) {
                closeDatabase(app);
                File dbFile = app.getDatabasePath(DB_NAME);
                if (!dbFile.isFile()) {
                    throw new IOException("数据库不存在，无法备份");
                }
                addFile(zos, dbFile, DB_NAME, count);
                addFileIfExists(zos, new File(dbFile.getAbsolutePath() + "-wal"),
                        DB_NAME + "-wal", count);
                addFileIfExists(zos, new File(dbFile.getAbsolutePath() + "-shm"),
                        DB_NAME + "-shm", count);
            } else {
                addFile(zos, dbSnapshot, DB_NAME, count);
            }

            //步骤2：应用内部目录（导入音频、文档附件、笔记集封面等）
            for (String name : INTERNAL_DIRS) {
                addDir(zos, new File(app.getFilesDir(), name), "files/" + name, count);
            }
            //步骤3：外部私有目录（随手拍）
            File extRoot = app.getExternalFilesDir(null);
            if (extRoot != null) {
                for (String name : EXTERNAL_DIRS) {
                    addDir(zos, new File(extRoot, name), "external/" + name, count);
                }
            }
            //步骤4：白名单 SharedPreferences
            File prefsDir = new File(app.getFilesDir().getParentFile(), "shared_prefs");
            for (String name : SHARED_PREFS_WHITELIST) {
                addFileIfExists(zos, new File(prefsDir, name + ".xml"),
                        "shared_prefs/" + name + ".xml", count);
            }

            //步骤5：写入备份说明，便于恢复时校验
            JSONObject manifest = new JSONObject();
            try {
                manifest.put("app", "ClassNote");
                manifest.put("versionName", BuildConfig.VERSION_NAME);
                manifest.put("versionCode", BuildConfig.VERSION_CODE);
                manifest.put("createdAt", System.currentTimeMillis());
                manifest.put("fileCount", count[0]);
            } catch (Exception ignored) {
            }
            putEntry(zos, MANIFEST, manifest.toString().getBytes(StandardCharsets.UTF_8));
            count[0]++;
            zos.finish();
        } catch (IOException e) {
            outFile.delete();
            throw e;
        } finally {
            if (dbSnapshot.exists()) {
                dbSnapshot.delete();
            }
        }
        pruneOldBackups(outDir, outFile);
        return outFile;
    }

    /** 只保留最近 MAX_BACKUP_FILES 份备份（本次导出必留），清理失败不影响导出结果。 */
    private static void pruneOldBackups(File outDir, File keep) {
        if (outDir == null || keep == null) {
            return;
        }
        File[] files = outDir.listFiles((dir, name) -> name != null
                && name.startsWith("classnote_backup_") && name.endsWith(".zip"));
        if (files == null || files.length <= MAX_BACKUP_FILES) {
            return;
        }
        List<File> backups = new ArrayList<>();
        for (File file : files) {
            if (file != null && file.isFile()) {
                backups.add(file);
            }
        }
        backups.sort((a, b) -> {
            int byTime = Long.compare(b.lastModified(), a.lastModified());
            return byTime != 0 ? byTime : b.getName().compareTo(a.getName());
        });
        Set<File> kept = new HashSet<>();
        kept.add(keep);
        for (File file : backups) {
            if (kept.size() >= MAX_BACKUP_FILES) {
                break;
            }
            kept.add(file);
        }
        for (File file : backups) {
            if (!kept.contains(file)) {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }
        }
    }

    /** 用 VACUUM INTO 导出干净快照；失败返回 false 由调用方走文件拷贝兜底。 */
    private static boolean snapshotDatabase(Context app, File target) {
        try {
            SQLiteDatabase db = ClassNoteDbHelper.get(app).getReadableDatabase();
            String escaped = target.getAbsolutePath().replace("'", "''");
            db.execSQL("VACUUM INTO '" + escaped + "'");
            return target.isFile() && target.length() > 0L;
        } catch (Exception e) {
            if (target.exists()) {
                target.delete();
            }
            return false;
        }
    }

    /** 把备份 zip 恢复到本机：覆盖数据库、媒体目录与白名单偏好。调用方应随后重启应用。 */
    public static void restoreBackup(Context context, Uri uri) throws IOException {
        Context app = context.getApplicationContext();
        if (uri == null) {
            throw new IOException("未选择备份文件");
        }
        File stage = new File(app.getCacheDir(), "backup_restore_stage");
        deleteRecursively(stage);
        if (!stage.mkdirs()) {
            throw new IOException("无法准备恢复临时目录");
        }
        try {
            //步骤1：解压到临时目录并校验路径，防止 zip 路径穿越与 zip 炸弹
            int entries = 0;
            long totalBytes = 0L;
            try (InputStream raw = app.getContentResolver().openInputStream(uri)) {
                if (raw == null) {
                    throw new IOException("无法读取备份文件");
                }
                try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(raw))) {
                    ZipEntry entry;
                    String stagePath = stage.getCanonicalPath() + File.separator;
                    while ((entry = zis.getNextEntry()) != null) {
                        if (++entries > MAX_RESTORE_ENTRIES) {
                            throw new IOException("备份文件条目过多");
                        }
                        String name = entry.getName().replace('\\', '/');
                        if (name.isEmpty() || name.startsWith("/") || name.contains("..")) {
                            throw new IOException("备份文件包含非法路径：" + name);
                        }
                        File target = new File(stage, name);
                        if (!target.getCanonicalPath().startsWith(stagePath)) {
                            throw new IOException("备份文件包含非法路径：" + name);
                        }
                        if (entry.isDirectory()) {
                            target.mkdirs();
                            continue;
                        }
                        File parent = target.getParentFile();
                        if (parent != null && !parent.exists()) {
                            parent.mkdirs();
                        }
                        try (FileOutputStream out = new FileOutputStream(target)) {
                            totalBytes += copyLimited(zis, out, MAX_RESTORE_BYTES - totalBytes);
                        }
                    }
                }
            }
            if (entries == 0) {
                throw new IOException("备份文件为空");
            }
            //步骤2：校验 manifest 与数据库快照（核心表齐全且版本不高于当前应用），避免恢复后打不开
            File manifestFile = new File(stage, MANIFEST);
            if (!manifestFile.isFile()) {
                throw new IOException("备份文件无效：缺少 manifest.json");
            }
            try {
                JSONObject manifest = new JSONObject(readText(manifestFile));
                if (!"ClassNote".equals(manifest.optString("app"))) {
                    throw new IOException("备份文件无效：不是聆简的备份");
                }
                if (manifest.optInt("versionCode", 0) > BuildConfig.VERSION_CODE) {
                    throw new IOException("备份来自更高版本的应用，请先升级后再恢复");
                }
            } catch (IOException e) {
                throw e;
            } catch (Exception e) {
                throw new IOException("备份文件无效：manifest.json 解析失败", e);
            }
            File stagedDb = new File(stage, DB_NAME);
            if (!stagedDb.isFile() || stagedDb.length() <= 0L || !isValidDatabase(stagedDb)) {
                throw new IOException("备份文件无效：缺少可用的笔记数据库");
            }

            //步骤3：替换前先把当前数据快照到回滚目录，任何一步失败都能恢复原状
            closeDatabase(app);
            File rollback = new File(app.getCacheDir(), "backup_restore_rollback");
            deleteRecursively(rollback);
            if (!rollback.mkdirs()) {
                throw new IOException("无法准备恢复回滚目录");
            }
            try {
                backupCurrentState(app, rollback);
                try {
                    applyRestore(app, stage, stagedDb);
                } catch (IOException | RuntimeException e) {
                    try {
                        restoreFromRollback(app, rollback);
                    } catch (Exception rollbackError) {
                        throw new IOException("恢复失败且回滚失败：" + rollbackError.getMessage(), e);
                    }
                    if (e instanceof IOException) {
                        throw e;
                    }
                    throw new IOException("恢复失败，已回滚原有数据：" + e.getMessage(), e);
                }
            } finally {
                deleteRecursively(rollback);
            }
            closeDatabase(app);
        } finally {
            deleteRecursively(stage);
        }
    }

    /** 执行真正的数据替换：数据库、媒体目录、白名单偏好。 */
    private static void applyRestore(Context app, File stage, File stagedDb) throws IOException {
        //步骤1：替换数据库（先关闭现有连接）
        File dbFile = app.getDatabasePath(DB_NAME);
        File dbDir = dbFile.getParentFile();
        if (dbDir != null && !dbDir.exists()) {
            dbDir.mkdirs();
        }
        deleteQuietly(new File(dbFile.getAbsolutePath() + "-wal"));
        deleteQuietly(new File(dbFile.getAbsolutePath() + "-shm"));
        deleteQuietly(new File(dbFile.getAbsolutePath() + "-journal"));
        copyFile(stagedDb, dbFile);
        copyIfExists(new File(stage, DB_NAME + "-wal"),
                new File(dbFile.getAbsolutePath() + "-wal"));
        copyIfExists(new File(stage, DB_NAME + "-shm"),
                new File(dbFile.getAbsolutePath() + "-shm"));

        //步骤2：替换媒体目录（先清空再拷贝，保证与数据库一致）
        for (String name : INTERNAL_DIRS) {
            replaceDir(new File(stage, "files/" + name), new File(app.getFilesDir(), name));
        }
        File extRoot = app.getExternalFilesDir(null);
        if (extRoot != null) {
            for (String name : EXTERNAL_DIRS) {
                replaceDir(new File(stage, "external/" + name), new File(extRoot, name));
            }
        }

        //步骤3：恢复白名单偏好文件；先删旧的再拷贝，避免残留未包含在备份里的偏好
        File prefsDir = new File(app.getFilesDir().getParentFile(), "shared_prefs");
        if (!prefsDir.exists()) {
            prefsDir.mkdirs();
        }
        for (String name : SHARED_PREFS_WHITELIST) {
            File dst = new File(prefsDir, name + ".xml");
            deleteQuietly(dst);
            File src = new File(stage, "shared_prefs/" + name + ".xml");
            if (src.isFile()) {
                copyFile(src, dst);
            }
        }
    }

    /** 恢复前把当前数据库、媒体目录与白名单偏好备份到 rollback 目录。 */
    private static void backupCurrentState(Context app, File rollback) throws IOException {
        File dbFile = app.getDatabasePath(DB_NAME);
        copyIfExists(dbFile, new File(rollback, DB_NAME));
        copyIfExists(new File(dbFile.getAbsolutePath() + "-wal"), new File(rollback, DB_NAME + "-wal"));
        copyIfExists(new File(dbFile.getAbsolutePath() + "-shm"), new File(rollback, DB_NAME + "-shm"));

        File rollbackFiles = new File(rollback, "files");
        for (String name : INTERNAL_DIRS) {
            File dst = new File(rollbackFiles, name);
            if (!dst.exists()) {
                dst.mkdirs();
            }
            File src = new File(app.getFilesDir(), name);
            if (src.isDirectory()) {
                copyDir(src, dst);
            }
        }
        File extRoot = app.getExternalFilesDir(null);
        if (extRoot != null) {
            File rollbackExt = new File(rollback, "external");
            for (String name : EXTERNAL_DIRS) {
                File dst = new File(rollbackExt, name);
                if (!dst.exists()) {
                    dst.mkdirs();
                }
                File src = new File(extRoot, name);
                if (src.isDirectory()) {
                    copyDir(src, dst);
                }
            }
        }
        File prefsDir = new File(app.getFilesDir().getParentFile(), "shared_prefs");
        File rollbackPrefs = new File(rollback, "shared_prefs");
        if (!rollbackPrefs.exists()) {
            rollbackPrefs.mkdirs();
        }
        for (String name : SHARED_PREFS_WHITELIST) {
            copyIfExists(new File(prefsDir, name + ".xml"), new File(rollbackPrefs, name + ".xml"));
        }
    }

    /** 恢复失败时把备份阶段保存的原数据写回。 */
    private static void restoreFromRollback(Context app, File rollback) throws IOException {
        closeDatabase(app);
        File dbFile = app.getDatabasePath(DB_NAME);
        deleteQuietly(new File(dbFile.getAbsolutePath() + "-wal"));
        deleteQuietly(new File(dbFile.getAbsolutePath() + "-shm"));
        deleteQuietly(new File(dbFile.getAbsolutePath() + "-journal"));
        copyIfExists(new File(rollback, DB_NAME), dbFile);
        copyIfExists(new File(rollback, DB_NAME + "-wal"),
                new File(dbFile.getAbsolutePath() + "-wal"));
        copyIfExists(new File(rollback, DB_NAME + "-shm"),
                new File(dbFile.getAbsolutePath() + "-shm"));

        for (String name : INTERNAL_DIRS) {
            replaceDir(new File(new File(rollback, "files"), name), new File(app.getFilesDir(), name));
        }
        File extRoot = app.getExternalFilesDir(null);
        if (extRoot != null) {
            for (String name : EXTERNAL_DIRS) {
                replaceDir(new File(new File(rollback, "external"), name),
                        new File(extRoot, name));
            }
        }
        File prefsDir = new File(app.getFilesDir().getParentFile(), "shared_prefs");
        if (!prefsDir.exists()) {
            prefsDir.mkdirs();
        }
        File rollbackPrefs = new File(rollback, "shared_prefs");
        for (String name : SHARED_PREFS_WHITELIST) {
            File dst = new File(prefsDir, name + ".xml");
            deleteQuietly(dst);
            copyIfExists(new File(rollbackPrefs, name + ".xml"), dst);
        }
        closeDatabase(app);
    }

    /** 关闭当前数据库连接，下次打开会重新读取磁盘上的备份文件。 */
    private static void closeDatabase(Context app) {
        try {
            ClassNoteDbHelper.get(app).close();
        } catch (RuntimeException ignored) {
            // 尚未打开或已关闭时忽略
        }
    }

    private static boolean isValidDatabase(File file) {
        SQLiteDatabase db = null;
        try {
            db = SQLiteDatabase.openDatabase(file.getAbsolutePath(), null,
                    SQLiteDatabase.OPEN_READONLY);
            //步骤1：数据库版本不能高于当前应用
            if (db.getVersion() > ClassNoteDbHelper.DB_VERSION) {
                return false;
            }
            //步骤2：全部核心业务表必须存在，缺表会在恢复后运行时崩溃
            for (String table : REQUIRED_TABLES) {
                try (Cursor cursor = db.rawQuery(
                        "SELECT name FROM sqlite_master WHERE type = 'table' AND name = ?",
                        new String[]{table})) {
                    if (!cursor.moveToFirst()) {
                        return false;
                    }
                }
            }
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            if (db != null) {
                try {
                    db.close();
                } catch (RuntimeException ignored) {
                }
            }
        }
    }

    private static void addDir(ZipOutputStream zos, File dir, String prefix, int[] count)
            throws IOException {
        if (dir == null || !dir.isDirectory()) {
            return;
        }
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                addDir(zos, child, prefix + "/" + child.getName(), count);
            } else if (child.isFile() && child.length() > 0L) {
                addFile(zos, child, prefix + "/" + child.getName(), count);
            }
        }
    }

    private static void addFileIfExists(ZipOutputStream zos, File file, String entry, int[] count)
            throws IOException {
        if (file != null && file.isFile()) {
            addFile(zos, file, entry, count);
        }
    }

    private static void addFile(ZipOutputStream zos, File file, String entry, int[] count)
            throws IOException {
        ZipEntry zipEntry = new ZipEntry(entry);
        zipEntry.setTime(file.lastModified());
        zos.putNextEntry(zipEntry);
        try (InputStream in = new BufferedInputStream(new FileInputStream(file))) {
            copy(in, zos);
        }
        zos.closeEntry();
        count[0]++;
    }

    private static void putEntry(ZipOutputStream zos, String name, byte[] data) throws IOException {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(data);
        zos.closeEntry();
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[16 * 1024];
        int read;
        while ((read = in.read(buffer)) > 0) {
            out.write(buffer, 0, read);
        }
    }

    /** 限量拷贝，超过剩余配额立即中止，避免 zip 炸弹撑爆磁盘。 */
    private static long copyLimited(InputStream in, OutputStream out, long remaining)
            throws IOException {
        if (remaining < 0) {
            throw new IOException("备份文件内容过大");
        }
        byte[] buffer = new byte[16 * 1024];
        long total = 0L;
        int read;
        while ((read = in.read(buffer)) > 0) {
            total += read;
            if (total > remaining) {
                throw new IOException("备份文件内容过大");
            }
            out.write(buffer, 0, read);
        }
        return total;
    }

    private static String readText(File file) throws IOException {
        if (file.length() > 1024L * 1024) {
            throw new IOException("manifest.json 过大");
        }
        try (InputStream in = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            copy(in, out);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static void copyFile(File src, File dst) throws IOException {
        File parent = dst.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        try (InputStream in = new BufferedInputStream(new FileInputStream(src));
             OutputStream out = new BufferedOutputStream(new FileOutputStream(dst))) {
            copy(in, out);
        }
    }

    private static void copyIfExists(File src, File dst) throws IOException {
        if (src != null && src.isFile()) {
            copyFile(src, dst);
        }
    }

    private static void replaceDir(File srcDir, File dstDir) throws IOException {
        deleteRecursively(dstDir);
        if (srcDir == null || !srcDir.isDirectory()) {
            return;
        }
        copyDir(srcDir, dstDir);
    }

    private static void copyDir(File src, File dst) throws IOException {
        if (!dst.exists() && !dst.mkdirs()) {
            throw new IOException("无法创建目录：" + dst.getAbsolutePath());
        }
        File[] children = src.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                copyDir(child, new File(dst, child.getName()));
            } else if (child.isFile()) {
                copyFile(child, new File(dst, child.getName()));
            }
        }
    }

    private static void deleteQuietly(File file) {
        if (file != null && file.exists()) {
            file.delete();
        }
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) {
            return;
        }
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteRecursively(child);
            }
        }
        file.delete();
    }
}
