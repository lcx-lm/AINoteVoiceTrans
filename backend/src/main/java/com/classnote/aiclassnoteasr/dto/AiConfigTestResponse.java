package com.classnote.aiclassnoteasr.dto;

import java.util.List;

public record AiConfigTestResponse(
        boolean success,
        String message,
        List<String> models,
        long latencyMs
) {
}
