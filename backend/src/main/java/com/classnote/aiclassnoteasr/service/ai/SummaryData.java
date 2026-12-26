package com.classnote.aiclassnoteasr.service.ai;

import java.util.List;

public record SummaryData(
        String title,
        String summary,
        List<String> keyPoints,
        List<String> actionItems,
        List<String> keywords
) {
}
