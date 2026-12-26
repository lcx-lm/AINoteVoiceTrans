package com.classnote.app.data.local;

import android.text.TextUtils;

import com.classnote.app.model.Flashcard;
import com.classnote.app.model.StudyMaterialData;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 知识卡数据判定与转换：只保留真正由课堂内容生成的知识点问答卡，
 * 旧的“第 N 条关键要点/待办”等模板卡会自动重新生成。
 */
public final class StudyMaterialService {

    private static final int MAX_CARDS = 10;
    private static final Pattern TEMPLATE_CARD = Pattern.compile(
            "^(第\\s*\\d+\\s*条关键要点是什么|课后待办第\\s*\\d+\\s*项是什么"
                    + "|用一句话概括.*主要内容|关键词「[^」]+」在本次课堂中是如何讲解的"
                    + "|「[^」]+」的)");

    public static final String STATUS_PENDING = "pending";
    public static final String STATUS_GENERATING = "generating";
    public static final String STATUS_GENERATED = "generated";
    public static final String STATUS_FAILED = "failed";
    public static final String GENERATION_VERSION = "v2";

    private StudyMaterialService() {
    }

    public static boolean needsGeneration(com.classnote.app.model.Lecture lecture, List<Flashcard> cards,
                                          LectureRepository.FlashcardGeneration meta) {
        if (needsGeneration(cards)) {
            return true;
        }
        if (lecture == null) {
            return false;
        }
        String angleKey = generationAngleKey(lecture.getSummaryAngle());
        String savedAngle = meta == null ? "" : meta.angle;
        if (!STATUS_GENERATED.equals(meta == null ? "" : meta.status)) {
            return true;
        }
        return !angleKey.equals(savedAngle);
    }

    public static String generationAngleKey(String angle) {
        return normalizeAngle(angle) + "|" + GENERATION_VERSION;
    }

    public static String normalizeAngle(String angle) {
        if (TextUtils.isEmpty(angle)) {
            return "general";
        }
        String trimmed = angle.trim();
        return trimmed.isEmpty() ? "general" : trimmed;
    }

    public static String studySource(com.classnote.app.model.Lecture lecture) {
        if (lecture == null) {
            return "";
        }
        String source = lecture.getTranscript();
        if (TextUtils.isEmpty(source)) {
            source = lecture.getDocumentText();
        }
        if (TextUtils.isEmpty(source)) {
            source = lecture.getSummary();
        }
        return source == null ? "" : source.trim();
    }

    public static boolean needsGeneration(List<Flashcard> cards) {
        if (cards == null || cards.isEmpty()) {
            return true;
        }
        for (Flashcard card : cards) {
            if (isOutdated(card)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isOutdated(Flashcard card) {
        if (card == null || TextUtils.isEmpty(card.getQuestion()) || TextUtils.isEmpty(card.getAnswer())) {
            return true;
        }
        if (TEMPLATE_CARD.matcher(card.getQuestion().trim()).find()) {
            return true;
        }
        return TextUtils.isEmpty(card.getQuote()) && TextUtils.isEmpty(card.getExplain());
    }

    public static List<Flashcard> fromRemote(StudyMaterialData data) {
        List<Flashcard> cards = new ArrayList<>();
        if (data == null) {
            return cards;
        }
        for (StudyMaterialData.Card item : data.getFlashcards()) {
            if (item == null || TextUtils.isEmpty(item.getFront()) || TextUtils.isEmpty(item.getBack())) {
                continue;
            }
            Flashcard card = new Flashcard();
            card.setQuestion(item.getFront().trim());
            card.setAnswer(item.getBack().trim());
            card.setQuote(item.getQuote().trim());
            card.setExplain(item.getExplain().trim());
            cards.add(card);
            if (cards.size() >= MAX_CARDS) {
                break;
            }
        }
        return cards;
    }
}
