package com.classnote.app.model;

import java.util.ArrayList;
import java.util.List;

public class StudyMaterialData {

    private List<Card> flashcards;

    public List<Card> getFlashcards() {
        return flashcards == null ? new ArrayList<>() : flashcards;
    }

    public static class Card {
        private String front;
        private String back;
        private String quote;
        private String explain;

        public String getFront() {
            return front == null ? "" : front;
        }

        public String getBack() {
            return back == null ? "" : back;
        }

        public String getQuote() {
            return quote == null ? "" : quote;
        }

        public String getExplain() {
            return explain == null ? "" : explain;
        }
    }
}
