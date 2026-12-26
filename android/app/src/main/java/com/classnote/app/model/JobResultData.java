package com.classnote.app.model;

import com.google.gson.JsonObject;

public class JobResultData {

    private String jobId;
    private int resultSchemaVersion;
    private String resultHash;
    private JsonObject result;
    private long createdAt;
    private Long ackClientTime;

    public JobResultData() {
    }

    public String getJobId() {
        return jobId;
    }

    public int getResultSchemaVersion() {
        return resultSchemaVersion;
    }

    public String getResultHash() {
        return resultHash;
    }

    public JsonObject getResult() {
        return result;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public Long getAckClientTime() {
        return ackClientTime;
    }
}
