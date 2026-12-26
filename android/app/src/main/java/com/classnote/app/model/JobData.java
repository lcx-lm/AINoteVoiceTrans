package com.classnote.app.model;

public class JobData {

    private String id;
    private String lectureUid;
    private String jobType;
    private Integer audioRevision;
    private String status;
    private String stage;
    private int progress;
    private int attempts;
    private int maxAttempts;
    private int manualRetryCount;
    private String clientRequestId;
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

    public JobData() {
    }

    public String getId() {
        return id;
    }

    public String getLectureUid() {
        return lectureUid;
    }

    public String getJobType() {
        return jobType;
    }

    public Integer getAudioRevision() {
        return audioRevision;
    }

    public String getStatus() {
        return status;
    }

    public String getStage() {
        return stage;
    }

    public int getProgress() {
        return progress;
    }

    public int getAttempts() {
        return attempts;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public int getManualRetryCount() {
        return manualRetryCount;
    }

    public String getClientRequestId() {
        return clientRequestId;
    }

    public boolean isCancelRequested() {
        return cancelRequested;
    }

    public Long getCancelRequestedAt() {
        return cancelRequestedAt;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getFailMessage() {
        return failMessage;
    }

    public boolean isResultAvailable() {
        return resultAvailable;
    }

    public String getResultHash() {
        return resultHash;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }

    public Long getStartedAt() {
        return startedAt;
    }

    public Long getFinishedAt() {
        return finishedAt;
    }

    public Long getAckedAt() {
        return ackedAt;
    }

    public boolean isTerminal() {
        return "DONE".equals(status) || "FAILED".equals(status) || "CANCELED".equals(status);
    }
}
