package com.classnote.aiclassnoteasr.dto;

import java.util.List;

public record StudyMaterialResponse(List<Card> flashcards) {

    public record Card(
            String front,
            String back,
            String quote,
            String explain
    ) {
    }
}
