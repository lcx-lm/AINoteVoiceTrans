package com.classnote.aiclassnoteasr.entity;

public class Job {
    private String id;
    private String userId;
    private String lectureUid;
    private String jobType;
    private Integer audioRevision;
    private String audioManifestHash;
    private String textInputHash;
    private String processingConfigHash;
    private String configSnapshot;
    private String status;
    private String stage;
    private int progress;
    private int attempts;
    private int maxAttempts;
    private int manualRetryCount;
    private String clientRequestId;
    private String requestHash;
    private boolean cancelRequested;
    private Long cancelRequestedAt;
    private String errorCode;
    private String failMessage;
    private boolean resultAvailable;
    private String resultHash;
    private long createdAt;
    private long updatedAt;
    private Long startedAt;
    private Long finishedAt;
    private Long ackedAt;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }
    public String getLectureUid() { return lectureUid; }
    public void setLectureUid(String lectureUid) { this.lectureUid = lectureUid; }
    public String getJobType() { return jobType; }
    public void setJobType(String jobType) { this.jobType = jobType; }
    public Integer getAudioRevision() { return audioRevision; }
    public void setAudioRevision(Integer audioRevision) { this.audioRevision = audioRevision; }
    public String getAudioManifestHash() { return audioManifestHash; }
    public void setAudioManifestHash(String audioManifestHash) { this.audioManifestHash = audioManifestHash; }
    public String getTextInputHash() { return textInputHash; }
    public void setTextInputHash(String textInputHash) { this.textInputHash = textInputHash; }
    public String getProcessingConfigHash() { return processingConfigHash; }
    public void setProcessingConfigHash(String processingConfigHash) { this.processingConfigHash = processingConfigHash; }
    public String getConfigSnapshot() { return configSnapshot; }
    public void setConfigSnapshot(String configSnapshot) { this.configSnapshot = configSnapshot; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getStage() { return stage; }
    public void setStage(String stage) { this.stage = stage; }
    public int getProgress() { return progress; }
    public void setProgress(int progress) { this.progress = progress; }
    public int getAttempts() { return attempts; }
    public void setAttempts(int attempts) { this.attempts = attempts; }
    public int getMaxAttempts() { return maxAttempts; }
    public void setMaxAttempts(int maxAttempts) { this.maxAttempts = maxAttempts; }
    public int getManualRetryCount() { return manualRetryCount; }
    public void setManualRetryCount(int manualRetryCount) { this.manualRetryCount = manualRetryCount; }
    public String getClientRequestId() { return clientRequestId; }
    public void setClientRequestId(String clientRequestId) { this.clientRequestId = clientRequestId; }
    public String getRequestHash() { return requestHash; }
    public void setRequestHash(String requestHash) { this.requestHash = requestHash; }
    public boolean isCancelRequested() { return cancelRequested; }
    public void setCancelRequested(boolean cancelRequested) { this.cancelRequested = cancelRequested; }
    public Long getCancelRequestedAt() { return cancelRequestedAt; }
    public void setCancelRequestedAt(Long cancelRequestedAt) { this.cancelRequestedAt = cancelRequestedAt; }
    public String getErrorCode() { return errorCode; }
    public void setErrorCode(String errorCode) { this.errorCode = errorCode; }
    public String getFailMessage() { return failMessage; }
    public void setFailMessage(String failMessage) { this.failMessage = failMessage; }
    public boolean isResultAvailable() { return resultAvailable; }
    public void setResultAvailable(boolean resultAvailable) { this.resultAvailable = resultAvailable; }
    public String getResultHash() { return resultHash; }
    public void setResultHash(String resultHash) { this.resultHash = resultHash; }
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
    public long getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(long updatedAt) { this.updatedAt = updatedAt; }
    public Long getStartedAt() { return startedAt; }
    public void setStartedAt(Long startedAt) { this.startedAt = startedAt; }
    public Long getFinishedAt() { return finishedAt; }
    public void setFinishedAt(Long finishedAt) { this.finishedAt = finishedAt; }
    public Long getAckedAt() { return ackedAt; }
    public void setAckedAt(Long ackedAt) { this.ackedAt = ackedAt; }
}