package com.classnote.aiclassnoteasr.entity;

public class UsageTotals {

    private long jobCount;
    private long generateCount;
    private long asrCount;
    private long inputTokens;
    private long outputTokens;
    private long totalTokens;
    private long asrCharCount;
    private long errorCount;

    public long getJobCount() { return jobCount; }
    public void setJobCount(long jobCount) { this.jobCount = jobCount; }
    public long getGenerateCount() { return generateCount; }
    public void setGenerateCount(long generateCount) { this.generateCount = generateCount; }
    public long getAsrCount() { return asrCount; }
    public void setAsrCount(long asrCount) { this.asrCount = asrCount; }
    public long getInputTokens() { return inputTokens; }
    public void setInputTokens(long inputTokens) { this.inputTokens = inputTokens; }
    public long getOutputTokens() { return outputTokens; }
    public void setOutputTokens(long outputTokens) { this.outputTokens = outputTokens; }
    public long getTotalTokens() { return totalTokens; }
    public void setTotalTokens(long totalTokens) { this.totalTokens = totalTokens; }
    public long getAsrCharCount() { return asrCharCount; }
    public void setAsrCharCount(long asrCharCount) { this.asrCharCount = asrCharCount; }
    public long getErrorCount() { return errorCount; }
    public void setErrorCount(long errorCount) { this.errorCount = errorCount; }
}
