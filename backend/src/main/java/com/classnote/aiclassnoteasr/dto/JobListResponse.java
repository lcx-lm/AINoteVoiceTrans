package com.classnote.aiclassnoteasr.dto;

import java.util.List;

public record JobListResponse(
        List<JobResponse> items,
        boolean hasMore,
        Long nextBefore
) {
}