package com.classnote.aiclassnoteasr.entity;

public class User {
    private String id;
    private String username;
    private String passwordHash;
    private Boolean disabled;
    private Integer dailyJobLimit;
    private Integer dailyGenerateLimit;
    private Long dailyTokenLimit;
    private Long createdAt;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }

    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }

    public Boolean getDisabled() { return disabled; }
    public void setDisabled(Boolean disabled) { this.disabled = disabled; }

    public Integer getDailyJobLimit() { return dailyJobLimit; }
    public void setDailyJobLimit(Integer dailyJobLimit) { this.dailyJobLimit = dailyJobLimit; }

    public Integer getDailyGenerateLimit() { return dailyGenerateLimit; }
    public void setDailyGenerateLimit(Integer dailyGenerateLimit) { this.dailyGenerateLimit = dailyGenerateLimit; }

    public Long getDailyTokenLimit() { return dailyTokenLimit; }
    public void setDailyTokenLimit(Long dailyTokenLimit) { this.dailyTokenLimit = dailyTokenLimit; }

    public Long getCreatedAt() { return createdAt; }
    public void setCreatedAt(Long createdAt) { this.createdAt = createdAt; }
}