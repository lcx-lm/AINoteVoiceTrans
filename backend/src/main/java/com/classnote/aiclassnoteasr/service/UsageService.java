package com.classnote.aiclassnoteasr.service;

import com.classnote.aiclassnoteasr.common.ApiException;
import com.classnote.aiclassnoteasr.common.ErrorCode;
import com.classnote.aiclassnoteasr.dto.UsageSummaryResponse;
import com.classnote.aiclassnoteasr.entity.UsageTotals;
import com.classnote.aiclassnoteasr.entity.User;
import com.classnote.aiclassnoteasr.mapper.UsageMapper;
import com.classnote.aiclassnoteasr.mapper.UserMapper;
import com.classnote.aiclassnoteasr.service.ai.AiCallException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class UsageService {

    private final UsageMapper usageMapper;
    private final UserMapper userMapper;
    private final ZoneId zoneId;

    public UsageService(
            UsageMapper usageMapper,
            UserMapper userMapper,
            @Value("${app.quota.zone-id:Asia/Shanghai}") String zoneId
    ) {
        this.usageMapper = usageMapper;
        this.userMapper = userMapper;
        this.zoneId = ZoneId.of(zoneId);
    }

    public UsageSummaryResponse getSummary(String userId) {
        User user = userMapper.findById(userId);
        if (user == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "用户不存在");
        }

        DayRange day = currentDayRange();
        UsageTotals totals = loadTotals(userId, day);

        int jobLimit = safeInt(user.getDailyJobLimit());
        int generateLimit = safeInt(user.getDailyGenerateLimit());
        long tokenLimit = safeLong(user.getDailyTokenLimit());

        return new UsageSummaryResponse(
                day.date().toString(),
                day.startMs(),
                day.endMs(),
                jobLimit,
                generateLimit,
                tokenLimit,
                totals.getJobCount(),
                remaining(totals.getJobCount(), jobLimit),
                totals.getGenerateCount(),
                remaining(totals.getGenerateCount(), generateLimit),
                totals.getInputTokens(),
                totals.getOutputTokens(),
                totals.getTotalTokens(),
                remaining(totals.getTotalTokens(), tokenLimit),
                totals.getAsrCount(),
                totals.getAsrCharCount(),
                totals.getErrorCount()
        );
    }

    public void assertCanCreateJob(User lockedUser) {
        DayRange day = currentDayRange();
        UsageTotals totals = loadTotals(lockedUser.getId(), day);

        checkOrThrow(
                ErrorCode.DAILY_JOB_LIMIT_EXCEEDED,
                "dailyJobLimit",
                totals.getJobCount(),
                safeLong(lockedUser.getDailyJobLimit()),
                day
        );
        checkOrThrow(
                ErrorCode.DAILY_GENERATE_LIMIT_EXCEEDED,
                "dailyGenerateLimit",
                totals.getGenerateCount(),
                safeLong(lockedUser.getDailyGenerateLimit()),
                day
        );
        checkOrThrow(
                ErrorCode.DAILY_TOKEN_LIMIT_EXCEEDED,
                "dailyTokenLimit",
                totals.getTotalTokens(),
                safeLong(lockedUser.getDailyTokenLimit()),
                day
        );
    }

    public void assertCanRunJob(String userId) {
        User user = requireActiveUser(userId);
        DayRange day = currentDayRange();
        UsageTotals totals = loadTotals(userId, day);
        assertAiQuota(user, totals, day);
    }

    public void assertCanCallLlm(String userId) {
        User user = requireActiveUser(userId);
        DayRange day = currentDayRange();
        UsageTotals totals = loadTotals(userId, day);
        assertAiQuota(user, totals, day);
    }

    private void assertAiQuota(User user, UsageTotals totals, DayRange day) {
        checkAiQuotaOrThrow(
                "DAILY_GENERATE_LIMIT_EXCEEDED",
                "dailyGenerateLimit",
                totals.getGenerateCount(),
                safeLong(user.getDailyGenerateLimit()),
                day
        );
        checkAiQuotaOrThrow(
                "DAILY_TOKEN_LIMIT_EXCEEDED",
                "dailyTokenLimit",
                totals.getTotalTokens(),
                safeLong(user.getDailyTokenLimit()),
                day
        );
    }

    private User requireActiveUser(String userId) {
        User user = userMapper.findById(userId);
        if (user == null) {
            throw new AiCallException("USER_NOT_FOUND", "用户不存在", false);
        }
        if (Boolean.TRUE.equals(user.getDisabled())) {
            throw new AiCallException("ACCOUNT_DISABLED", "账号已被禁用", false);
        }
        return user;
    }

    private void checkOrThrow(
            ErrorCode errorCode,
            String limitType,
            long used,
            long limit,
            DayRange day
    ) {
        if (!exceeded(used, limit)) {
            return;
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("limitType", limitType);
        details.put("limit", limit);
        details.put("used", used);
        details.put("date", day.date().toString());
        details.put("resetAt", day.endMs());
        throw new ApiException(errorCode, errorCode.getDefaultMessage(), details);
    }

    private void checkAiQuotaOrThrow(
            String code,
            String limitType,
            long used,
            long limit,
            DayRange day
    ) {
        if (!exceeded(used, limit)) {
            return;
        }
        String message = "DAILY_GENERATE_LIMIT_EXCEEDED".equals(code)
                ? ErrorCode.DAILY_GENERATE_LIMIT_EXCEEDED.getDefaultMessage()
                : ErrorCode.DAILY_TOKEN_LIMIT_EXCEEDED.getDefaultMessage();
        throw new AiCallException(code, message, false);
    }

    private boolean exceeded(long used, long limit) {
        return limit > 0 && used >= limit;
    }

    private Long remaining(long used, long limit) {
        if (limit <= 0) {
            return null;
        }
        return Math.max(0, limit - used);
    }

    private UsageTotals loadTotals(String userId, DayRange day) {
        UsageTotals totals = usageMapper.findTotals(userId, day.startMs(), day.endMs());
        return totals == null ? new UsageTotals() : totals;
    }

    private DayRange currentDayRange() {
        LocalDate today = LocalDate.now(zoneId);
        long start = today.atStartOfDay(zoneId).toInstant().toEpochMilli();
        long end = today.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli();
        return new DayRange(today, start, end);
    }

    private int safeInt(Integer value) {
        return value == null ? 0 : value;
    }

    private long safeLong(Number value) {
        return value == null ? 0L : value.longValue();
    }

    public record DayRange(LocalDate date, long startMs, long endMs) {
    }
}
