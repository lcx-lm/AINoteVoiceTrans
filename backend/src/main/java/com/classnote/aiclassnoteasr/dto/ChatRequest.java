package com.classnote.aiclassnoteasr.dto;

import java.util.List;

public record ChatRequest(String question, List<ChatReference> references, List<ChatTurn> history) {
}
