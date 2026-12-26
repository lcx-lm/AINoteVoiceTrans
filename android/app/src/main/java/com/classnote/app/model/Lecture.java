package com.classnote.app.model;

public class Lecture {

    private long id;
    private long collectionId;
    private String collectionName;
    private String cloudJobId;
    private String lectureUid;
    private String title;
    private String summary;
    private String keyPoints;
    private String actionItems;
    private String keywords;
    private String transcript;
    private String resultJson;
    private String summaryAngle;
    private String type = "voice";
    private String documentText;
    private String attachmentName;
    private String attachmentPath;
    private String outline;
    private String manualNote;
    private long durationMs;
    private String status = "DONE";
    private String failStage;
    private String failMessage;
    private int audioRevision = 1;
    private boolean favorite;
    private long createdAt;
    private long updatedAt;

    public long getId() {
        return id;
    }

    public void setId(long id) {
        this.id = id;
    }

    public long getCollectionId() {
        return collectionId;
    }

    public void setCollectionId(long collectionId) {
        this.collectionId = collectionId;
    }

    public String getCollectionName() {
        return collectionName;
    }

    public void setCollectionName(String collectionName) {
        this.collectionName = collectionName;
    }

    public String getCloudJobId() {
        return cloudJobId;
    }

    public void setCloudJobId(String cloudJobId) {
        this.cloudJobId = cloudJobId;
    }

    public String getLectureUid() {
        return lectureUid;
    }

    public void setLectureUid(String lectureUid) {
        this.lectureUid = lectureUid;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public String getKeyPoints() {
        return keyPoints;
    }

    public void setKeyPoints(String keyPoints) {
        this.keyPoints = keyPoints;
    }

    public String getActionItems() {
        return actionItems;
    }

    public void setActionItems(String actionItems) {
        this.actionItems = actionItems;
    }

    public String getKeywords() {
        return keywords;
    }

    public void setKeywords(String keywords) {
        this.keywords = keywords;
    }

    public String getTranscript() {
        return transcript;
    }

    public void setTranscript(String transcript) {
        this.transcript = transcript;
    }

    public String getResultJson() {
        return resultJson;
    }

    public void setResultJson(String resultJson) {
        this.resultJson = resultJson;
    }

    public String getSummaryAngle() {
        return summaryAngle;
    }

    public void setSummaryAngle(String summaryAngle) {
        this.summaryAngle = summaryAngle;
    }

    public String getType() {
        return type == null || type.isEmpty() ? "voice" : type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getDocumentText() {
        return documentText;
    }

    public void setDocumentText(String documentText) {
        this.documentText = documentText;
    }

    public String getAttachmentName() {
        return attachmentName;
    }

    public void setAttachmentName(String attachmentName) {
        this.attachmentName = attachmentName;
    }

    public String getAttachmentPath() {
        return attachmentPath;
    }

    public void setAttachmentPath(String attachmentPath) {
        this.attachmentPath = attachmentPath;
    }

    public String getOutline() {
        return outline;
    }

    public void setOutline(String outline) {
        this.outline = outline;
    }

    public String getManualNote() {
        return manualNote;
    }

    public void setManualNote(String manualNote) {
        this.manualNote = manualNote;
    }

    public long getDurationMs() {
        return durationMs;
    }

    public void setDurationMs(long durationMs) {
        this.durationMs = durationMs;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public boolean isProcessing() {
        return "UPLOADING".equals(status) || "TRANSCRIBING".equals(status)
                || "SUMMARIZING".equals(status);
    }

    public boolean isFailed() {
        return "FAILED".equals(status);
    }

    public String getFailStage() {
        return failStage;
    }

    public void setFailStage(String failStage) {
        this.failStage = failStage;
    }

    public String getFailMessage() {
        return failMessage;
    }

    public void setFailMessage(String failMessage) {
        this.failMessage = failMessage;
    }

    public int getAudioRevision() {
        return audioRevision;
    }

    public void setAudioRevision(int audioRevision) {
        this.audioRevision = audioRevision;
    }

    public boolean isFavorite() {
        return favorite;
    }

    public void setFavorite(boolean favorite) {
        this.favorite = favorite;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(long updatedAt) {
        this.updatedAt = updatedAt;
    }
}
