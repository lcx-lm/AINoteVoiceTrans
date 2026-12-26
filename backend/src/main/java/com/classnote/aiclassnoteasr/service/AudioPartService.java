package com.classnote.aiclassnoteasr.service;

import com.classnote.aiclassnoteasr.common.ApiException;
import com.classnote.aiclassnoteasr.common.ErrorCode;
import com.classnote.aiclassnoteasr.dto.AudioPartListResponse;
import com.classnote.aiclassnoteasr.dto.AudioPartResponse;
import com.classnote.aiclassnoteasr.entity.AudioPart;
import com.classnote.aiclassnoteasr.mapper.AudioPartMapper;
import com.classnote.aiclassnoteasr.mapper.LectureRefMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class AudioPartService {

    private static final Pattern LECTURE_UID_PATTERN =
            Pattern.compile("^[A-Za-z0-9_-]{1,36}$");
    private static final Pattern SHA256_PATTERN =
            Pattern.compile("^[0-9a-fA-F]{64}$");

    private final AudioPartMapper audioPartMapper;
    private final LectureRefMapper lectureRefMapper;
    private final AudioFileStorage storage;

    public AudioPartService(
            AudioPartMapper audioPartMapper,
            LectureRefMapper lectureRefMapper,
            AudioFileStorage storage
    ) {
        this.audioPartMapper = audioPartMapper;
        this.lectureRefMapper = lectureRefMapper;
        this.storage = storage;
    }

    @Transactional
    public UploadOutcome upload(
            String userId,
            String rawLectureUid,
            int audioRevision,
            int partIndex,
            int expectedPartCount,
            long startMs,
            long durationMs,
            long overlapBeforeMs,
            String rawSha256,
            MultipartFile file
    ) {
        String lectureUid = normalizeLectureUid(rawLectureUid);
        validateUploadParams(audioRevision, partIndex, expectedPartCount,
                startMs, durationMs, overlapBeforeMs, rawSha256);

        String sha256 = rawSha256.trim().toLowerCase();
        AudioFileStorage.TempFile temp = storage.storeTemp(file, sha256);

        try {
            AudioPart existing = audioPartMapper.findByIndex(
                    userId, lectureUid, audioRevision, partIndex);

            if (existing != null) {
                if (matches(existing, temp, expectedPartCount,
                        startMs, durationMs, overlapBeforeMs)) {
                    return new UploadOutcome(AudioPartResponse.from(existing), false);
                }
                throw new ApiException(ErrorCode.AUDIO_PART_CONFLICT);
            }

            Integer revisionExpected = audioPartMapper.findExpectedPartCount(
                    userId, lectureUid, audioRevision);
            if (revisionExpected != null && revisionExpected != expectedPartCount) {
                throw new ApiException(
                        ErrorCode.AUDIO_REVISION_CONFLICT,
                        ErrorCode.AUDIO_REVISION_CONFLICT.getDefaultMessage(),
                        Map.of("expectedPartCount", revisionExpected,
                                "requestedExpectedPartCount", expectedPartCount)
                );
            }

            long now = System.currentTimeMillis();
            lectureRefMapper.upsert(userId, lectureUid, now);

            String relativePath = storage.relativePath(
                    userId, lectureUid, audioRevision, partIndex, temp.extension());

            AudioPart part = new AudioPart();
            part.setId(UUID.randomUUID().toString());
            part.setUserId(userId);
            part.setLectureUid(lectureUid);
            part.setAudioRevision(audioRevision);
            part.setPartIndex(partIndex);
            part.setExpectedPartCount(expectedPartCount);
            part.setSha256(temp.sha256());
            part.setSizeBytes(temp.sizeBytes());
            part.setMimeType(temp.mimeType());
            part.setStartMs(startMs);
            part.setDurationMs(durationMs);
            part.setOverlapBeforeMs(overlapBeforeMs);
            part.setStoragePath(relativePath);
            part.setCreatedAt(now);

            try {
                audioPartMapper.insert(part);
            } catch (DuplicateKeyException e) {
                AudioPart concurrent = audioPartMapper.findByIndex(
                        userId, lectureUid, audioRevision, partIndex);
                if (concurrent != null && matches(concurrent, temp, expectedPartCount,
                        startMs, durationMs, overlapBeforeMs)) {
                    return new UploadOutcome(AudioPartResponse.from(concurrent), false);
                }
                throw new ApiException(ErrorCode.AUDIO_PART_CONFLICT);
            }

            storage.moveTemp(temp, relativePath);
            return new UploadOutcome(AudioPartResponse.from(part), true);
        } finally {
            storage.cleanup(temp);
        }
    }

    public AudioPartListResponse list(
            String userId,
            String rawLectureUid,
            int audioRevision
    ) {
        String lectureUid = normalizeLectureUid(rawLectureUid);
        if (audioRevision < 1) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR,
                    "audioRevision 必须 >= 1", Map.of("field", "audioRevision"));
        }

        if (lectureRefMapper.countByUserAndLecture(userId, lectureUid) == 0) {
            throw new ApiException(ErrorCode.LECTURE_NOT_FOUND);
        }

        List<AudioPart> entities = audioPartMapper.findByRevision(
                userId, lectureUid, audioRevision);

        int expectedPartCount = entities.isEmpty()
                ? 0
                : entities.get(0).getExpectedPartCount();
        int uploadedCount = entities.size();
        boolean complete = expectedPartCount > 0 && uploadedCount == expectedPartCount;

        List<AudioPartResponse> parts = entities.stream()
                .map(AudioPartResponse::from)
                .toList();

        return new AudioPartListResponse(
                lectureUid,
                audioRevision,
                expectedPartCount,
                uploadedCount,
                complete,
                parts
        );
    }

    private void validateUploadParams(
            int audioRevision,
            int partIndex,
            int expectedPartCount,
            long startMs,
            long durationMs,
            long overlapBeforeMs,
            String rawSha256
    ) {
        if (audioRevision < 1) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR,
                    "audioRevision 必须 >= 1", Map.of("field", "audioRevision"));
        }
        if (expectedPartCount < 1 || expectedPartCount > storage.maxParts()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR,
                    "expectedPartCount 超出范围",
                    Map.of("field", "expectedPartCount", "maxParts", storage.maxParts()));
        }
        if (partIndex < 0 || partIndex >= expectedPartCount || partIndex >= storage.maxParts()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR,
                    "partIndex 超出范围", Map.of("field", "partIndex"));
        }
        if (startMs < 0) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR,
                    "startMs 不能小于 0", Map.of("field", "startMs"));
        }
        if (durationMs < 1 || durationMs > storage.maxPartDurationMs()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR,
                    "durationMs 超出范围",
                    Map.of("field", "durationMs", "maxDurationMs", storage.maxPartDurationMs()));
        }
        if (overlapBeforeMs < 0) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR,
                    "overlapBeforeMs 不能小于 0", Map.of("field", "overlapBeforeMs"));
        }
        if (rawSha256 == null || !SHA256_PATTERN.matcher(rawSha256.trim()).matches()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR,
                    "sha256 必须是 64 位十六进制字符串", Map.of("field", "sha256"));
        }
    }

    private String normalizeLectureUid(String rawLectureUid) {
        if (rawLectureUid == null || !LECTURE_UID_PATTERN.matcher(rawLectureUid).matches()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR,
                    "lectureUid 只允许字母、数字、下划线和短横线，长度 1-36",
                    Map.of("field", "lectureUid"));
        }
        return rawLectureUid;
    }

    private boolean matches(
            AudioPart existing,
            AudioFileStorage.TempFile temp,
            int expectedPartCount,
            long startMs,
            long durationMs,
            long overlapBeforeMs
    ) {
        return existing.getExpectedPartCount() == expectedPartCount
                && existing.getSha256().equalsIgnoreCase(temp.sha256())
                && existing.getSizeBytes() == temp.sizeBytes()
                && Objects.equals(existing.getMimeType(), temp.mimeType())
                && existing.getStartMs() == startMs
                && existing.getDurationMs() == durationMs
                && existing.getOverlapBeforeMs() == overlapBeforeMs;
    }

    public record UploadOutcome(AudioPartResponse part, boolean created) {
    }
}