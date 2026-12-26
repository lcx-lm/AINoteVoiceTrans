package com.classnote.aiclassnoteasr.dto;

import com.fasterxml.jackson.databind.JsonNode;

public record JobResultResponse(
        String jobId,
        int resultSchemaVersion,
        String resultHash,
        JsonNode result,
        long createdAt,
        Long ackClientTime
) {
}
