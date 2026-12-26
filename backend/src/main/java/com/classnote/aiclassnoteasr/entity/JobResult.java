package com.classnote.aiclassnoteasr.entity;

public class JobResult {

    private String jobId;
    private int resultSchemaVersion;
    private String resultJson;
    private String resultHash;
    private long createdAt;
    private Long ackClientTime;
    private Long purgedAt;

    public String getJobId() { return jobId; }
    public void setJobId(String jobId) { this.jobId = jobId; }
    public int getResultSchemaVersion() { return resultSchemaVersion; }
    public void setResultSchemaVersion(int resultSchemaVersion) { this.resultSchemaVersion = resultSchemaVersion; }
    public String getResultJson() { return resultJson; }
    public void setResultJson(String resultJson) { this.resultJson = resultJson; }
    public String getResultHash() { return resultHash; }
    public void setResultHash(String resultHash) { this.resultHash = resultHash; }
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
    public Long getAckClientTime() { return ackClientTime; }
    public void setAckClientTime(Long ackClientTime) { this.ackClientTime = ackClientTime; }
    public Long getPurgedAt() { return purgedAt; }
    public void setPurgedAt(Long purgedAt) { this.purgedAt = purgedAt; }
}
