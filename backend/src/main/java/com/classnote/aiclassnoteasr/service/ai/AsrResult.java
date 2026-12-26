package com.classnote.aiclassnoteasr.service.ai;

import java.util.List;

public record AsrResult(String text, List<AsrSegment> segments) {
}
