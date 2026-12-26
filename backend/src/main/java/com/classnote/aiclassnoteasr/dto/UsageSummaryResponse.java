package com.classnote.aiclassnoteasr.dto;

public record UsageSummaryResponse(
        String date,
        long dayStartMs,
        long dayEndMs,
        int dailyJobLimit,
        int dailyGenerateLimit,
        long dailyTokenLimit,
        long jobsUsed,
        Long jobsRemaining,
        long generateUsed,
        Long generateRemaining,
        long inputTokensUsed,
        long outputTokensUsed,
        long totalTokensUsed,
        Long totalTokensRemaining,
        long asrCalls,
        long asrCharCount,
        long errorCount
) {
}
