package com.classnote.aiclassnoteasr.common;

import org.springframework.http.HttpStatus;

public enum ErrorCode {

    VALIDATION_ERROR(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "请求参数不合法"),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "用户名或密码错误"),
    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "未登录或登录已过期"),
    REFRESH_TOKEN_INVALID(HttpStatus.UNAUTHORIZED, "REFRESH_TOKEN_INVALID", "refreshToken 无效或已过期"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "FORBIDDEN", "无权访问"),
    ACCOUNT_DISABLED(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "账号已被禁用"),
    LECTURE_NOT_FOUND(HttpStatus.NOT_FOUND, "LECTURE_NOT_FOUND", "笔记不存在"),
    JOB_NOT_FOUND(HttpStatus.NOT_FOUND, "JOB_NOT_FOUND", "任务不存在"),
    NOT_FOUND(HttpStatus.NOT_FOUND, "NOT_FOUND", "资源不存在"),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED", "请求方法不支持"),
    USERNAME_ALREADY_EXISTS(HttpStatus.CONFLICT, "USERNAME_ALREADY_EXISTS", "用户名已存在"),
    SMS_CODE_INVALID(HttpStatus.BAD_REQUEST, "SMS_CODE_INVALID", "验证码错误或已过期"),
    SMS_SEND_TOO_FREQUENT(HttpStatus.TOO_MANY_REQUESTS, "SMS_SEND_TOO_FREQUENT", "验证码发送过于频繁，请稍后再试"),
    AUDIO_PART_CONFLICT(HttpStatus.CONFLICT, "AUDIO_PART_CONFLICT", "同一音频分段已存在且内容不一致"),
    AUDIO_REVISION_CONFLICT(HttpStatus.CONFLICT, "AUDIO_REVISION_CONFLICT", "同一音频版本的 expectedPartCount 不一致"),
    AUDIO_NOT_READY(HttpStatus.CONFLICT, "AUDIO_NOT_READY", "音频分片尚未全部上传完成"),
    JOB_REQUEST_CONFLICT(HttpStatus.CONFLICT, "JOB_REQUEST_CONFLICT", "clientRequestId 已用于不同请求"),
    JOB_NOT_CANCELABLE(HttpStatus.CONFLICT, "JOB_NOT_CANCELABLE", "当前任务状态不能取消"),
    JOB_NOT_RETRYABLE(HttpStatus.CONFLICT, "JOB_NOT_RETRYABLE", "当前任务状态不能重试"),
    JOB_RESULT_NOT_READY(HttpStatus.CONFLICT, "JOB_RESULT_NOT_READY", "任务结果尚未生成或不可用"),
    DAILY_JOB_LIMIT_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, "DAILY_JOB_LIMIT_EXCEEDED", "今日任务创建次数已达上限"),
    DAILY_GENERATE_LIMIT_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, "DAILY_GENERATE_LIMIT_EXCEEDED", "今日 AI 生成次数已达上限"),
    DAILY_TOKEN_LIMIT_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, "DAILY_TOKEN_LIMIT_EXCEEDED", "今日 Token 用量已达上限"),
    AUDIO_HASH_MISMATCH(HttpStatus.BAD_REQUEST, "AUDIO_HASH_MISMATCH", "音频分片 SHA-256 校验失败"),
    AUDIO_PART_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE, "AUDIO_PART_TOO_LARGE", "单分段大小超过上限"),
    UNSUPPORTED_AUDIO_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_AUDIO_TYPE", "不支持的音频格式"),
    PAYLOAD_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE, "PAYLOAD_TOO_LARGE", "请求内容过大"),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE", "不支持的内容类型"),
    AI_NOT_CONFIGURED(HttpStatus.SERVICE_UNAVAILABLE, "AI_NOT_CONFIGURED", "服务端未配置 AI 服务"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "服务器内部错误");

    private final HttpStatus status;
    private final String code;
    private final String defaultMessage;

    ErrorCode(HttpStatus status, String code, String defaultMessage) {
        this.status = status;
        this.code = code;
        this.defaultMessage = defaultMessage;
    }

    public HttpStatus getStatus() { return status; }
    public String getCode() { return code; }
    public String getDefaultMessage() { return defaultMessage; }
}