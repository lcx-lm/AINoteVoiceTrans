package com.classnote.aiclassnoteasr.entity;

public class WorkerJob {

    private String id;
    private String userId;
    private String lectureUid;
    private String jobType;
    private Integer audioRevision;
    private String configSnapshot;
    private int attempts;
    private int maxAttempts;
    private String leaseToken;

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
    public String getConfigSnapshot() { return configSnapshot; }
    public void setConfigSnapshot(String configSnapshot) { this.configSnapshot = configSnapshot; }
    public int getAttempts() { return attempts; }
    public void setAttempts(int attempts) { this.attempts = attempts; }
    public int getMaxAttempts() { return maxAttempts; }
    public void setMaxAttempts(int maxAttempts) { this.maxAttempts = maxAttempts; }
    public String getLeaseToken() { return leaseToken; }
    public void setLeaseToken(String leaseToken) { this.leaseToken = leaseToken; }
}
