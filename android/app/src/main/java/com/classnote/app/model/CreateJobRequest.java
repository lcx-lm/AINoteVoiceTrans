package com.classnote.app.model;

public class CreateJobRequest {

    private String clientRequestId;
    private String jobType;
    private String lectureUid;
    private Integer audioRevision;
    private String summaryAngle;
    private String language;
    private String text;

    public CreateJobRequest() {
    }

    public static CreateJobRequest forLecture(String clientRequestId, String lectureUid, int audioRevision) {
        CreateJobRequest request = new CreateJobRequest();
        request.clientRequestId = clientRequestId;
        request.jobType = "LECTURE_PROCESS";
        request.lectureUid = lectureUid;
        request.audioRevision = audioRevision;
        request.summaryAngle = "general";
        request.language = "zh";
        return request;
    }

    public String getClientRequestId() {
        return clientRequestId;
    }

    public String getJobType() {
        return jobType;
    }

    public String getLectureUid() {
        return lectureUid;
    }

    public Integer getAudioRevision() {
        return audioRevision;
    }

    public static CreateJobRequest forText(String clientRequestId, String lectureUid,
                                           String text, String summaryAngle) {
        CreateJobRequest request = new CreateJobRequest();
        request.clientRequestId = clientRequestId;
        request.jobType = "TEXT_SUMMARY";
        request.lectureUid = lectureUid;
        request.summaryAngle = summaryAngle;
        request.language = "zh";
        request.text = text;
        return request;
    }

    public String getSummaryAngle() {
        return summaryAngle;
    }

    public String getLanguage() {
        return language;
    }

    public String getText() {
        return text;
    }
}
