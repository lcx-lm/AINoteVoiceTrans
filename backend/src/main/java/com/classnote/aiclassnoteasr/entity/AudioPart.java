package com.classnote.aiclassnoteasr.entity;

public class AudioPart {

    private String id;
    private String userId;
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
    private String storagePath;
    private long createdAt;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }

    public String getLectureUid() { return lectureUid; }
    public void setLectureUid(String lectureUid) { this.lectureUid = lectureUid; }

    public int getAudioRevision() { return audioRevision; }
    public void setAudioRevision(int audioRevision) { this.audioRevision = audioRevision; }

    public int getPartIndex() { return partIndex; }
    public void setPartIndex(int partIndex) { this.partIndex = partIndex; }

    public int getExpectedPartCount() { return expectedPartCount; }
    public void setExpectedPartCount(int expectedPartCount) { this.expectedPartCount = expectedPartCount; }

    public String getSha256() { return sha256; }
    public void setSha256(String sha256) { this.sha256 = sha256; }

    public long getSizeBytes() { return sizeBytes; }
    public void setSizeBytes(long sizeBytes) { this.sizeBytes = sizeBytes; }

    public String getMimeType() { return mimeType; }
    public void setMimeType(String mimeType) { this.mimeType = mimeType; }

    public long getStartMs() { return startMs; }
    public void setStartMs(long startMs) { this.startMs = startMs; }

    public long getDurationMs() { return durationMs; }
    public void setDurationMs(long durationMs) { this.durationMs = durationMs; }

    public long getOverlapBeforeMs() { return overlapBeforeMs; }
    public void setOverlapBeforeMs(long overlapBeforeMs) { this.overlapBeforeMs = overlapBeforeMs; }

    public String getStoragePath() { return storagePath; }
    public void setStoragePath(String storagePath) { this.storagePath = storagePath; }

    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
}