package com.classnote.aiclassnoteasr.service.ai;

public record LlmResult(
        String content,
        Integer inputTokens,
        Integer outputTokens,
        Integer totalTokens
) {
}
