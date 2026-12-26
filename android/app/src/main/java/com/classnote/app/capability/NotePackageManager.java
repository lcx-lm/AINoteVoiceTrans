package com.classnote.app.capability;

import android.content.Context;
import android.net.Uri;

import com.classnote.app.data.local.LectureRepository;
import com.classnote.app.model.Highlight;
import com.classnote.app.model.Lecture;

import org.json.JSONArray;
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
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * 笔记包（.note）导入导出，兼容旧版聆简的 zip 结构：
 * note.json + audio/partN + attachment/ + photos/。
 */
public final class NotePackageManager {

    private static final int FORMAT_VERSION = 1;
    private static final int MAX_ZIP_ENTRIES = 200;
    private static final long MAX_UNZIPPED_BYTES = 512L * 1024 * 1024;
    private static final long MAX_JSON_BYTES = 4L * 1024 * 1024;

    private NotePackageManager() {
    }

    public static File exportPackage(Context context, long lectureId) throws Exception {
        Context app = context.getApplicationContext();
        LectureRepository repository = LectureRepository.get(app);
        Lecture lecture = repository.getLecture(lectureId);
        if (lecture == null) {
            throw new IOException("笔记不存在");
        }
        List<Highlight> highlights = repository.listHighlights(lectureId);

        File dir = new File(app.getExternalFilesDir(null), "note_packages");
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("无法创建笔记包目录");
        }
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(new Date());
        File out = new File(dir, safeFileName(lecture.getTitle()) + "_" + stamp + ".note");
        boolean success = false;
        try (ZipOutputStream zos = new ZipOutputStream(
                new BufferedOutputStream(new FileOutputStream(out)))) {
            JSONObject root = new JSONObject();
            root.put("format", FORMAT_VERSION);
            root.put("title", nullToEmpty(lecture.getTitle()));
            root.put("type", nullToEmpty(lecture.getType()));
            root.put("durationMs", lecture.getDurationMs());
            root.put("summary", nullToEmpty(lecture.getSummary()));
            root.put("keyPoints", nullToEmpty(lecture.getKeyPoints()));
            root.put("actionItems", nullToEmpty(lecture.getActionItems()));
            root.put("outline", nullToEmpty(lecture.getOutline()));
            root.put("keywords", nullToEmpty(lecture.getKeywords()));
            root.put("manualNote", nullToEmpty(lecture.getManualNote()));
            root.put("documentText", nullToEmpty(lecture.getDocumentText()));
            root.put("transcript", nullToEmpty(lecture.getTranscript()));
            root.put("createdAt", lecture.getCreatedAt());
            root.put("updatedAt", lecture.getUpdatedAt());

            JSONArray highlightArray = new JSONArray();
            for (Highlight highlight : highlights) {
                JSONObject item = new JSONObject();
                item.put("content", nullToEmpty(highlight.getContent()));
                item.put("startMs", highlight.getTimeMs());
                highlightArray.put(item);
            }
            root.put("highlights", highlightArray);

            JSONObject attachment = null;
            if (lecture.getAttachmentPath() != null && !lecture.getAttachmentPath().trim().isEmpty()) {
                File file = new File(lecture.getAttachmentPath());
                if (file.isFile() && file.length() > 0L) {
                    String ext = extensionOf(file.getName());
                    String entry = "attachment/file" + ext;
                    addFile(zos, file, entry);
                    attachment = new JSONObject();
                    attachment.put("entry", entry);
                    attachment.put("ext", ext);
                    attachment.put("name", nullToEmpty(lecture.getAttachmentName()));
                    root.put("attachment", attachment);
                }
            }

            zos.putNextEntry(new ZipEntry("note.json"));
            zos.write(root.toString().getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.finish();
            success = true;
            return out;
        } finally {
            if (!success) {
                out.delete();
            }
        }
    }

    public static long importPackage(Context context, Uri uri) throws Exception {
        Context app = context.getApplicationContext();
        if (uri == null) {
            throw new IOException("未选择笔记包");
        }
        File stage = new File(app.getCacheDir(), "note_package_" + System.currentTimeMillis());
        if (!stage.mkdirs()) {
            throw new IOException("无法准备临时目录");
        }
        try {
            try (InputStream raw = app.getContentResolver().openInputStream(uri)) {
                if (raw == null) {
                    throw new IOException("无法读取笔记包");
                }
                try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(raw))) {
                    ZipEntry entry;
                    String stagePath = stage.getCanonicalPath() + File.separator;
                    int entryCount = 0;
                    long totalBytes = 0L;
                    while ((entry = zis.getNextEntry()) != null) {
                        if (++entryCount > MAX_ZIP_ENTRIES) {
                            throw new IOException("笔记包条目过多");
                        }
                        String name = entry.getName().replace('\\', '/');
                        if (name.isEmpty() || name.startsWith("/") || name.contains("..")) {
                            throw new IOException("笔记包包含非法路径");
                        }
                        File target = new File(stage, name);
                        if (!target.getCanonicalPath().startsWith(stagePath)) {
                            throw new IOException("笔记包包含非法路径");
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
                            totalBytes += copyLimited(zis, out, MAX_UNZIPPED_BYTES - totalBytes);
                        }
                    }
                }
            }
            File jsonFile = new File(stage, "note.json");
            if (!jsonFile.isFile()) {
                throw new IOException("笔记包格式无效：缺少 note.json");
            }
            if (jsonFile.length() > MAX_JSON_BYTES) {
                throw new IOException("笔记包格式无效：note.json 过大");
            }
            JSONObject root = new JSONObject(new String(readAll(jsonFile), StandardCharsets.UTF_8));
            String title = root.optString("title", "").trim();
            if (title.isEmpty()) {
                title = "导入的笔记";
            }
            String type = root.optString("type", "voice");
            if (!"voice".equals(type) && !"doc".equals(type) && !"text".equals(type)
                    && !"image".equals(type)) {
                type = "voice";
            }
            long durationMs = Math.max(0L, root.optLong("durationMs", 0L));
            String summary = root.optString("summary", "");
            String keyPoints = root.optString("keyPoints", "");
            if (keyPoints.isEmpty()) {
                keyPoints = joinStringArray(root.optJSONArray("keyPoints"));
            }
            String actionItems = root.optString("actionItems", "");
            String outline = root.optString("outline", "");
            String keywords = root.optString("keywords", "");
            String manualNote = root.optString("manualNote", "");
            String documentText = root.optString("documentText", "");
            String transcript = root.optString("transcript", "");
            if (transcript.isEmpty()) {
                JSONArray segmentArray = root.optJSONArray("segments");
                if (segmentArray != null) {
                    StringBuilder builder = new StringBuilder();
                    for (int i = 0; i < segmentArray.length(); i++) {
                        JSONObject item = segmentArray.optJSONObject(i);
                        if (item == null) {
                            continue;
                        }
                        String text = item.optString("text", "").trim();
                        if (text.isEmpty()) {
                            continue;
                        }
                        if (builder.length() > 0) {
                            builder.append('\n');
                        }
                        builder.append(text);
                    }
                    transcript = builder.toString();
                }
            }

            String attachmentPath = null;
            String attachmentName = null;
            JSONObject attachment = root.optJSONObject("attachment");
            if (attachment != null) {
                String entryName = attachment.optString("entry", "");
                String ext = safeExt(attachment.optString("ext", ""), ".bin");
                File src = resolveSafeFile(stage, "attachment", entryName);
                if (src != null && src.isFile() && src.length() > 0L) {
                    File dir = new File(app.getFilesDir(), "documents");
                    if (!dir.exists()) {
                        dir.mkdirs();
                    }
                    File dest = new File(dir, "note_" + System.currentTimeMillis() + ext);
                    copyFile(src, dest);
                    attachmentPath = dest.getAbsolutePath();
                    attachmentName = attachment.optString("name", dest.getName());
                }
            }

            List<Highlight> highlights = new ArrayList<>();
            JSONArray highlightArray = root.optJSONArray("highlights");
            if (highlightArray != null) {
                for (int i = 0; i < highlightArray.length(); i++) {
                    JSONObject item = highlightArray.optJSONObject(i);
                    if (item == null) {
                        continue;
                    }
                    String content = item.optString("content", "").trim();
                    if (content.isEmpty()) {
                        continue;
                    }
                    Highlight highlight = new Highlight();
                    highlight.setTimeMs(Math.max(0L, item.optLong("startMs", 0L)));
                    highlight.setContent(content);
                    highlights.add(highlight);
                }
            }
            if (documentText.isEmpty() && "doc".equals(type)) {
                documentText = transcript;
            }
            return LectureRepository.get(app).insertImportedLecture(title, type, summary, keyPoints,
                    actionItems, keywords, transcript, outline, manualNote, documentText,
                    attachmentName, attachmentPath, highlights, durationMs);
        } finally {
            deleteRecursively(stage);
        }
    }

    private static String joinStringArray(JSONArray array) {
        if (array == null) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < array.length(); i++) {
            String item = array.optString(i, "");
            if (item.trim().isEmpty()) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append('\n');
            }
            builder.append(item.trim());
        }
        return builder.toString();
    }

    private static String extensionOf(String name) {
        if (name == null) {
            return "";
        }
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return "";
        }
        String ext = name.substring(dot).toLowerCase(Locale.ROOT);
        return ext.matches("\\.[a-z0-9]{1,5}") ? ext : "";
    }

    private static File resolveSafeFile(File stageDir, String requiredDir, String entryName)
            throws IOException {
        if (entryName == null) {
            return null;
        }
        String name = entryName.replace('\\', '/').trim();
        if (name.isEmpty() || name.startsWith("/") || name.contains("..")
                || !name.startsWith(requiredDir + "/")) {
            return null;
        }
        File target = new File(stageDir, name);
        if (!target.getCanonicalPath().startsWith(stageDir.getCanonicalPath() + File.separator)) {
            return null;
        }
        return target;
    }

    private static String safeExt(String raw, String fallback) {
        if (raw != null) {
            String ext = raw.trim().toLowerCase(Locale.ROOT);
            if (!ext.startsWith(".")) {
                ext = "." + ext;
            }
            if (ext.matches("\\.[a-z0-9]{1,5}")) {
                return ext;
            }
        }
        return fallback;
    }

    private static String safeFileName(String title) {
        String base = title == null || title.trim().isEmpty() ? "笔记" : title.trim();
        String cleaned = base.replaceAll("[\\\\/:*?\"<>|]", "_");
        return cleaned.length() > 40 ? cleaned.substring(0, 40) : cleaned;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static void addFile(ZipOutputStream zos, File file, String entry) throws IOException {
        ZipEntry zipEntry = new ZipEntry(entry);
        zipEntry.setTime(file.lastModified());
        zos.putNextEntry(zipEntry);
        try (InputStream in = new BufferedInputStream(new FileInputStream(file))) {
            copy(in, zos);
        }
        zos.closeEntry();
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[16 * 1024];
        int read;
        while ((read = in.read(buffer)) > 0) {
            out.write(buffer, 0, read);
        }
    }

    private static long copyLimited(InputStream in, OutputStream out, long remaining)
            throws IOException {
        if (remaining < 0) {
            throw new IOException("笔记包内容过大");
        }
        byte[] buffer = new byte[16 * 1024];
        long total = 0L;
        int read;
        while ((read = in.read(buffer)) > 0) {
            total += read;
            if (total > remaining) {
                throw new IOException("笔记包内容过大");
            }
            out.write(buffer, 0, read);
        }
        return total;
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

    private static byte[] readAll(File file) throws IOException {
        try (InputStream in = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            copy(in, out);
            return out.toByteArray();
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
