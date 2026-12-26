package com.classnote.aiclassnoteasr.service;

import com.classnote.aiclassnoteasr.common.ApiException;
import com.classnote.aiclassnoteasr.common.ErrorCode;
import com.classnote.aiclassnoteasr.dto.SmsCodeResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 短信验证码服务（演示模式）：
 * 验证码保存在内存中，5 分钟有效、60 秒内不可重复发送；
 * 未接入真实短信通道时，在响应中返回 demoCode 供演示使用。
 */
@Service
public class SmsCodeService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final Map<String, CodeEntry> codes = new ConcurrentHashMap<>();

    @Value("${app.sms.demo:true}")
    private boolean demoMode;

    @Value("${app.sms.expire-seconds:300}")
    private long expireSeconds;

    @Value("${app.sms.cooldown-seconds:60}")
    private long cooldownSeconds;

    public SmsCodeResponse send(String phone) {
        long now = System.currentTimeMillis();
        CodeEntry existing = codes.get(phone);
        if (existing != null && now - existing.sentAt < cooldownSeconds * 1000L) {
            throw new ApiException(ErrorCode.SMS_SEND_TOO_FREQUENT);
        }
        String code = String.format("%06d", RANDOM.nextInt(1_000_000));
        codes.put(phone, new CodeEntry(code, now, now + expireSeconds * 1000L));
        return new SmsCodeResponse((int) expireSeconds, demoMode ? code : null);
    }

    public void verifyAndConsume(String phone, String code) {
        long now = System.currentTimeMillis();
        CodeEntry entry = codes.get(phone);
        if (entry == null || entry.expiresAt < now || !entry.code.equals(code)) {
            throw new ApiException(ErrorCode.SMS_CODE_INVALID);
        }
        codes.remove(phone);
    }

    private record CodeEntry(String code, long sentAt, long expiresAt) {
    }
}
