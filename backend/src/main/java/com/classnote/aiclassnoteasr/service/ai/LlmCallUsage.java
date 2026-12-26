package com.classnote.aiclassnoteasr.service.ai;

public record LlmCallUsage(
        String taskType,
        String promptVersion,
        Integer inputTokens,
        Integer outputTokens,
        Integer totalTokens,
        int latencyMs,
        int charCount,
        String errorCode
) {
}
