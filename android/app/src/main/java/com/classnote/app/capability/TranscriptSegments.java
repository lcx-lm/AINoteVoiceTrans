package com.classnote.app.capability;

import android.text.TextUtils;

import com.classnote.app.model.Lecture;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;

public final class TranscriptSegments {

    public static class Segment {
        public final long startMs;
        public final long endMs;
        public final String text;
        public final boolean precise;

        public Segment(long startMs, long endMs, String text) {
            this(startMs, endMs, text, false);
        }

        public Segment(long startMs, long endMs, String text, boolean precise) {
            this.startMs = startMs;
            this.endMs = endMs;
            this.text = text;
            this.precise = precise;
        }
    }

    private TranscriptSegments() {
    }

    public static List<Segment> parse(Lecture lecture) {
        List<Segment> result = new ArrayList<>();
        if (lecture == null) {
            return result;
        }
        String resultJson = lecture.getResultJson();
        if (!TextUtils.isEmpty(resultJson)) {
            try {
                JsonObject root = JsonParser.parseString(resultJson).getAsJsonObject();
                JsonArray parts = root.getAsJsonArray("transcriptParts");
                if (parts != null) {
                    for (JsonElement element : parts) {
                        if (!element.isJsonObject()) {
                            continue;
                        }
                        JsonObject part = element.getAsJsonObject();
                        String text = optString(part, "text");
                        if (TextUtils.isEmpty(text) || text.trim().isEmpty()) {
                            continue;
                        }
                        long startMs = optLong(part, "startMs");
                        long durationMs = optLong(part, "durationMs");
                        boolean precise = optBoolean(part, "precise");
                        appendPart(result, text.trim(), startMs, durationMs, precise);
                    }
                }
            } catch (RuntimeException ignored) {
            }
        }
        if (result.isEmpty()) {
            String transcript = lecture.getTranscript();
            if (!TextUtils.isEmpty(transcript) && !transcript.trim().isEmpty()) {
                appendPart(result, transcript.trim(), 0L, lecture.getDurationMs(), false);
            }
        }
        return result;
    }

    private static void appendPart(List<Segment> out, String text, long startMs,
                                   long durationMs, boolean precise) {
        List<String> sentences = splitSentences(text);
        if (sentences.isEmpty()) {
            return;
        }
        double[] weights = new double[sentences.size()];
        double totalWeight = 0d;
        for (int i = 0; i < sentences.size(); i++) {
            weights[i] = sentenceWeight(sentences.get(i));
            totalWeight += weights[i];
        }
        if (totalWeight <= 0d) {
            totalWeight = sentences.size();
            for (int i = 0; i < weights.length; i++) {
                weights[i] = 1d;
            }
        }
        long safeStart = Math.max(0L, startMs);
        long safeDuration = durationMs > 0
                ? durationMs : Math.max(1000L, Math.round(totalWeight * 180d));
        long cursor = safeStart;
        double consumed = 0d;
        for (int i = 0; i < sentences.size(); i++) {
            String sentence = sentences.get(i);
            long segStart = cursor;
            long segEnd;
            if (i == sentences.size() - 1) {
                segEnd = Math.max(cursor, safeStart + safeDuration);
            } else {
                consumed += weights[i];
                segEnd = safeStart + Math.round(safeDuration * consumed / totalWeight);
            }
            if (segEnd <= segStart) {
                segEnd = segStart + 500L;
            }
            out.add(new Segment(segStart, segEnd, sentence, precise));
            cursor = segEnd;
        }
    }

    /** 按实际口语耗时粗略加权：中文/数字按字计，英文和标点停顿折合成相应权重。 */
    private static double sentenceWeight(String sentence) {
        if (sentence == null || sentence.isEmpty()) {
            return 1d;
        }
        double weight = 0d;
        for (int i = 0; i < sentence.length(); i++) {
            char c = sentence.charAt(i);
            if (Character.isWhitespace(c)) {
                continue;
            }
            if (isHan(c)) {
                weight += 1d;
            } else if (c >= '0' && c <= '9') {
                weight += 1d;
            } else if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')) {
                weight += 0.55d;
            } else if (c == '，' || c == ',' || c == '、' || c == '；' || c == ';'
                    || c == '：' || c == ':') {
                weight += 0.55d;
            } else if (c == '。' || c == '！' || c == '？' || c == '!' || c == '?'
                    || c == '.' || c == '\n') {
                weight += 1.2d;
            } else if (c == '…' || c == '—') {
                weight += 0.8d;
            } else {
                weight += 0.5d;
            }
        }
        return Math.max(1d, weight);
    }

    private static boolean isHan(char c) {
        return Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN;
    }

    private static List<String> splitSentences(String text) {
        List<String> sentences = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\r') {
                continue;
            }
            current.append(c);
            boolean strongEnd = c == '。' || c == '！' || c == '？' || c == '!' || c == '?'
                    || c == '；' || c == ';' || c == '\n';
            boolean commaEnd = (c == '，' || c == ',') && current.length() >= 36;
            if (strongEnd || commaEnd) {
                addSentence(sentences, current);
            }
        }
        addSentence(sentences, current);
        return sentences;
    }

    private static void addSentence(List<String> out, StringBuilder builder) {
        String sentence = builder.toString().trim();
        builder.setLength(0);
        if (!sentence.isEmpty()) {
            out.add(sentence);
        }
    }

    private static String optString(JsonObject obj, String key) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) {
            return "";
        }
        try {
            return obj.get(key).getAsString();
        } catch (RuntimeException e) {
            return "";
        }
    }

    private static long optLong(JsonObject obj, String key) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) {
            return 0L;
        }
        try {
            return obj.get(key).getAsLong();
        } catch (RuntimeException e) {
            return 0L;
        }
    }

    private static boolean optBoolean(JsonObject obj, String key) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) {
            return false;
        }
        try {
            return obj.get(key).getAsBoolean();
        } catch (RuntimeException e) {
            return false;
        }
    }
}
