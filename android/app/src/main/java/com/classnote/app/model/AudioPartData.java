package com.classnote.app.model;

public class AudioPartData {

    private String id;
    private String lectureUid;
    private int audioRevision;
    private int partIndex;
    private int expectedPartCount;
    private String sha256;
    private long sizeBytes;
    private String mimeType;
    private long startMs;
    private long durationMs;
    private long overlapBeforeMs;
    private long createdAt;

    public AudioPartData() {
    }

    public String getId() {
        return id;
    }

    public String getLectureUid() {
        return lectureUid;
    }

    public int getAudioRevision() {
        return audioRevision;
    }

    public int getPartIndex() {
        return partIndex;
    }

    public int getExpectedPartCount() {
        return expectedPartCount;
    }

    public String getSha256() {
        return sha256;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public String getMimeType() {
        return mimeType;
    }

    public long getStartMs() {
        return startMs;
    }

    public long getDurationMs() {
        return durationMs;
    }

    public long getOverlapBeforeMs() {
        return overlapBeforeMs;
    }

    public long getCreatedAt() {
        return createdAt;
    }
}
