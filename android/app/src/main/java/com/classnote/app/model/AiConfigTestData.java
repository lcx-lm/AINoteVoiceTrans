package com.classnote.app.model;

import java.util.ArrayList;
import java.util.List;

public class AiConfigTestData {

    private boolean success;
    private String message;
    private List<String> models = new ArrayList<>();
    private long latencyMs;

    public boolean isSuccess() { return success; }
    public void setSuccess(boolean success) { this.success = success; }

    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }

    public List<String> getModels() { return models; }
    public void setModels(List<String> models) { this.models = models; }

    public long getLatencyMs() { return latencyMs; }
    public void setLatencyMs(long latencyMs) { this.latencyMs = latencyMs; }
}
