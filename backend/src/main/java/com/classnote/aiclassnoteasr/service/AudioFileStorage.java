package com.classnote.aiclassnoteasr.service;

import com.classnote.aiclassnoteasr.common.ApiException;
import com.classnote.aiclassnoteasr.common.ErrorCode;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;

@Service
public class AudioFileStorage {

    private final Path root;
    private final Path tempDir;
    private final long maxPartBytes;
    private final long maxPartDurationMs;
    private final int maxParts;

    public AudioFileStorage(
            @Value("${app.audio.storage-root:./data/audio}") String storageRoot,
            @Value("${app.audio.max-part-bytes:52428800}") long maxPartBytes,
            @Value("${app.audio.max-part-duration-ms:1800000}") long maxPartDurationMs,
            @Value("${app.audio.max-parts:96}") int maxParts
    ) {
        this.root = Paths.get(storageRoot).toAbsolutePath().normalize();
        this.tempDir = root.resolve(".tmp");
        this.maxPartBytes = maxPartBytes;
        this.maxPartDurationMs = maxPartDurationMs;
        this.maxParts = maxParts;
    }

    @PostConstruct
    public void init() {
        try {
            Files.createDirectories(tempDir);
        } catch (IOException e) {
            throw new IllegalStateException("无法创建音频存储目录", e);
        }
    }

    public long maxPartBytes() {
        return maxPartBytes;
    }

    public long maxPartDurationMs() {
        return maxPartDurationMs;
    }

    public int maxParts() {
        return maxParts;
    }

    public TempFile storeTemp(MultipartFile file, String expectedSha256) {
        if (file == null || file.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "音频文件不能为空", Map.of("field", "file"));
        }
        if (file.getSize() > maxPartBytes) {
            throw new ApiException(ErrorCode.AUDIO_PART_TOO_LARGE,
                    "单分段大小超过上限", Map.of("maxBytes", maxPartBytes));
        }

        Path temp = null;
        try {
            temp = Files.createTempFile(tempDir, "upload-", ".part");
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            long total = 0;

            try (InputStream in = file.getInputStream();
                 OutputStream out = Files.newOutputStream(
                         temp, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                int read;
                while ((read = in.read(buffer)) != -1) {
                    total += read;
                    if (total > maxPartBytes) {
                        throw new ApiException(ErrorCode.AUDIO_PART_TOO_LARGE,
                                "单分段大小超过上限", Map.of("maxBytes", maxPartBytes));
                    }
                    out.write(buffer, 0, read);
                    digest.update(buffer, 0, read);
                }
            }

            if (total == 0) {
                throw new ApiException(ErrorCode.VALIDATION_ERROR, "音频文件不能为空", Map.of("field", "file"));
            }

            String actualSha256 = HexFormat.of().formatHex(digest.digest());
            if (!actualSha256.equalsIgnoreCase(expectedSha256)) {
                throw new ApiException(ErrorCode.AUDIO_HASH_MISMATCH,
                        "音频分片 SHA-256 校验失败",
                        Map.of("expected", expectedSha256, "actual", actualSha256));
            }

            DetectedType detected = detect(temp);
            if (detected == null) {
                throw new ApiException(ErrorCode.UNSUPPORTED_AUDIO_TYPE);
            }

            return new TempFile(temp, actualSha256, total, detected.extension(), detected.mimeType());
        } catch (ApiException e) {
            deleteQuietly(temp);
            throw e;
        } catch (IOException | NoSuchAlgorithmException e) {
            deleteQuietly(temp);
            throw new ApiException(ErrorCode.INTERNAL_ERROR, "音频文件保存失败");
        }
    }

    public String relativePath(String userId, String lectureUid, int audioRevision,
                               int partIndex, String extension) {
        return String.join("/", userId, lectureUid, "r" + audioRevision,
                "part-" + partIndex + extension);
    }

    public Path resolve(String relativePath) {
        Path target = root.resolve(relativePath).normalize();
        if (!target.startsWith(root)) {
            throw new IllegalStateException("音频存储路径非法");
        }
        return target;
    }

    public void moveTemp(TempFile temp, String relativePath) {
        Path target = root.resolve(relativePath).normalize();
        if (!target.startsWith(root)) {
            throw new ApiException(ErrorCode.INTERNAL_ERROR, "音频存储路径非法");
        }
        try {
            Files.createDirectories(target.getParent());
            Files.move(temp.path(), target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new ApiException(ErrorCode.INTERNAL_ERROR, "音频文件保存失败");
        }
    }

    public void cleanup(TempFile temp) {
        if (temp != null) {
            deleteQuietly(temp.path());
        }
    }

    private DetectedType detect(Path path) throws IOException {
        byte[] head = new byte[16];
        int len;
        try (InputStream in = Files.newInputStream(path)) {
            len = in.readNBytes(head, 0, head.length);
        }

        if (len >= 12 && head[4] == 'f' && head[5] == 't' && head[6] == 'y' && head[7] == 'p') {
            return new DetectedType(".m4a", "audio/mp4");
        }
        if (len >= 12 && head[0] == 'R' && head[1] == 'I' && head[2] == 'F' && head[3] == 'F'
                && head[8] == 'W' && head[9] == 'A' && head[10] == 'V' && head[11] == 'E') {
            return new DetectedType(".wav", "audio/wav");
        }
        if (len >= 4 && head[0] == 'O' && head[1] == 'g' && head[2] == 'g' && head[3] == 'S') {
            return new DetectedType(".ogg", "audio/ogg");
        }
        if (len >= 4 && (head[0] & 0xFF) == 0x1A && (head[1] & 0xFF) == 0x45
                && (head[2] & 0xFF) == 0xDF && (head[3] & 0xFF) == 0xA3) {
            return new DetectedType(".webm", "audio/webm");
        }
        if (len >= 5 && head[0] == '#' && head[1] == '!' && head[2] == 'A'
                && head[3] == 'M' && head[4] == 'R') {
            return new DetectedType(".amr", "audio/amr");
        }
        if (len >= 2) {
            int b0 = head[0] & 0xFF;
            int b1 = head[1] & 0xFF;
            if (b0 == 0xFF && (b1 & 0xF6) == 0xF0) {
                return new DetectedType(".aac", "audio/aac");
            }
            if (b0 == 0xFF && (b1 & 0xE0) == 0xE0) {
                return new DetectedType(".mp3", "audio/mpeg");
            }
        }
        if (len >= 3 && head[0] == 'I' && head[1] == 'D' && head[2] == '3') {
            return new DetectedType(".mp3", "audio/mpeg");
        }
        return null;
    }

    private void deleteQuietly(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
        }
    }

    public record TempFile(
            Path path,
            String sha256,
            long sizeBytes,
            String extension,
            String mimeType
    ) {
    }

    private record DetectedType(String extension, String mimeType) {
    }
}