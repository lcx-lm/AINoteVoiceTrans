package com.classnote.aiclassnoteasr.service;

import com.classnote.aiclassnoteasr.common.ApiException;
import com.classnote.aiclassnoteasr.common.ErrorCode;
import com.classnote.aiclassnoteasr.dto.StudyMaterialRequest;
import com.classnote.aiclassnoteasr.dto.StudyMaterialResponse;
import com.classnote.aiclassnoteasr.dto.StudyMaterialResponse.Card;
import com.classnote.aiclassnoteasr.service.ai.AiCallException;
import com.classnote.aiclassnoteasr.service.ai.LlmClient;
import com.classnote.aiclassnoteasr.service.ai.LlmConfig;
import com.classnote.aiclassnoteasr.service.ai.LlmResult;
import com.classnote.aiclassnoteasr.service.ai.UserAiConfigService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Pattern;

/**
 * 知识卡生成：
 * 1) 先从逐字稿提炼互不重复的知识点（长逐字稿按段并行提炼）；
 * 2) 再按知识点并发生成卡片，严格校验问题/答案/五段式解释并做相似去重；
 * 3) 数量不足时自动定向补题；结果按内容哈希缓存，避免重复调用模型。
 */
@Service
public class StudyMaterialService {

    private static final int MAX_SUMMARY_CHARS = 3000;
    private static final int MAX_CARDS = 10;
    private static final int MAX_TRANSCRIPT_CHARS = 30000;
    private static final int LONG_TRANSCRIPT_THRESHOLD = 6000;
    private static final int CHUNK_CHARS = 3500;
    private static final int MAX_CHUNKS = 5;
    private static final double SIMILARITY_THRESHOLD = 0.72;
    private static final int CACHE_LIMIT = 64;
    private static final Pattern TEMPLATE_CARD = Pattern.compile(
            "第\\s*\\d+\\s*条关键要点|课后待办第\\s*\\d+\\s*项|用一句话概括.*主要内容|录音标题");

    private final LlmClient llmClient;
    private final UserAiConfigService userAiConfigService;
    private final ObjectMapper objectMapper;
    private final ExecutorService executor = Executors.newFixedThreadPool(3, r -> {
        Thread thread = new Thread(r, "study-material-llm");
        thread.setDaemon(true);
        return thread;
    });
    private final Map<String, List<Card>> cache = Collections.synchronizedMap(
            new LinkedHashMap<String, List<Card>>(CACHE_LIMIT + 1, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, List<Card>> eldest) {
                    return size() > CACHE_LIMIT;
                }
            });

    public StudyMaterialService(LlmClient llmClient, UserAiConfigService userAiConfigService,
                                ObjectMapper objectMapper) {
        this.llmClient = llmClient;
        this.userAiConfigService = userAiConfigService;
        this.objectMapper = objectMapper;
    }

    public StudyMaterialResponse generate(String userId, StudyMaterialRequest request) {
        String transcript = request == null || request.transcript() == null
                ? "" : request.transcript().strip();
        if (transcript.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "原文内容为空，无法生成知识卡");
        }
        if (transcript.length() > MAX_TRANSCRIPT_CHARS) {
            transcript = transcript.substring(0, MAX_TRANSCRIPT_CHARS);
        }
        String summary = request.summary() == null ? "" : request.summary().strip();
        if (summary.length() > MAX_SUMMARY_CHARS) {
            summary = summary.substring(0, MAX_SUMMARY_CHARS);
        }
        String angleId = request.summaryAngle() == null ? "" : request.summaryAngle().strip();

        LlmConfig llmConfig = userAiConfigService.resolve(userId);
        String cacheKey = sha256(angleId + "\n" + llmConfig.provider() + ":" + llmConfig.model()
                + "\n" + transcript + "\n" + summary);
        List<Card> cached = cache.get(cacheKey);
        if (cached != null && !cached.isEmpty()) {
            return new StudyMaterialResponse(cached);
        }

        List<Card> cards = new ArrayList<>();
        try {
            List<KnowledgePoint> points = extractKnowledgePoints(
                    llmConfig, transcript, summary, angleId);
            if (points.isEmpty()) {
                throw new AiCallException("AI_OUTPUT_INVALID", "没有提炼出有效知识点", true);
            }
            if (points.size() > MAX_CARDS) {
                points = points.subList(0, MAX_CARDS);
            }
            cards.addAll(generateCardsForPoints(llmConfig, points, summary, angleId));
            if (cards.size() < Math.min(points.size(), 8)) {
                refillCards(llmConfig, cards, points, summary, angleId);
            }
        } catch (AiCallException e) {
            throw mapAiError(e);
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiException(ErrorCode.INTERNAL_ERROR, "知识卡生成失败：" + e.getMessage());
        }

        if (cards.isEmpty()) {
            throw new ApiException(ErrorCode.INTERNAL_ERROR, "知识卡生成失败：没有合格的卡片");
        }
        if (cards.size() > MAX_CARDS) {
            cards = new ArrayList<>(cards.subList(0, MAX_CARDS));
        }
        cache.put(cacheKey, cards);
        return new StudyMaterialResponse(cards);
    }

    // ---------------- 第一步：提炼知识点 ----------------

    private List<KnowledgePoint> extractKnowledgePoints(LlmConfig llmConfig, String transcript,
                                                        String summary, String angleId)
            throws Exception {
        List<String> chunks = splitTranscript(transcript);
        if (chunks.size() == 1) {
            return extractPointsFromChunk(llmConfig, chunks.get(0), summary, angleId,
                    desiredPointCount(transcript));
        }
        int perChunk = Math.max(2, (int) Math.ceil((double) MAX_CARDS / chunks.size()));
        List<Callable<List<KnowledgePoint>>> tasks = new ArrayList<>();
        for (String chunk : chunks) {
            tasks.add(() -> extractPointsFromChunk(llmConfig, chunk, summary, angleId, perChunk));
        }
        List<Future<List<KnowledgePoint>>> futures = executor.invokeAll(tasks);
        List<KnowledgePoint> merged = new ArrayList<>();
        AiCallException firstError = null;
        for (Future<List<KnowledgePoint>> future : futures) {
            try {
                List<KnowledgePoint> part = future.get();
                for (KnowledgePoint point : part) {
                    if (!isPointDuplicate(point, merged)) {
                        merged.add(point);
                    }
                }
            } catch (Exception e) {
                if (e.getCause() instanceof AiCallException aiError && firstError == null) {
                    firstError = aiError;
                }
            }
        }
        if (merged.isEmpty() && firstError != null) {
            throw firstError;
        }
        return merged;
    }

    private List<KnowledgePoint> extractPointsFromChunk(LlmConfig llmConfig, String chunk,
                                                        String summary, String angleId,
                                                        int maxPoints) {
        String systemPrompt = "你是课程知识点提炼助手，只输出合法 JSON，不要输出解释文字或 Markdown 代码块。";
        StringBuilder user = new StringBuilder();
        user.append("请从下面的课堂逐字稿中提炼最多 ").append(maxPoints).append(" 个独立知识点。\n")
                .append("总结角度：").append(angleName(angleId)).append("（").append(angleHint(angleId)).append("）\n")
                .append("要求：\n")
                .append("1) 优先选择概念定义、公式结论、原因原理、步骤方法、典型例题、易错点等有完整复习价值的独立知识点；\n")
                .append("2) 宁可少而精：内容不足以支撑这么多知识点时可以少于 ").append(maxPoints).append(" 个，不要硬凑；\n")
                .append("3) 不要把同一个公式、同一句话或同一个事实拆成多个零碎知识点（例如分别问某个字母、等号或半句话）；\n")
                .append("4) 不要选“课后待办”“课程安排”这类非知识内容；\n")
                .append("5) 每个知识点一句话核心事实，并尽量摘录逐字稿中的原句作为 quote；quote 找不到可留空；\n")
                .append("6) 知识点之间不要重复或同义，不得编造逐字稿里没有的内容；\n")
                .append("7) 只输出 JSON：{\"points\":[{\"topic\":\"知识点名称\",\"fact\":\"一句话核心结论\",\"quote\":\"逐字稿原句\"}]}\n\n")
                .append("课堂摘要（仅作参考）：\n").append(summary).append("\n\n")
                .append("逐字稿片段：\n").append(chunk);
        LlmResult result = llmClient.complete(llmConfig, systemPrompt, user.toString());
        return parsePoints(result.content(), maxPoints);
    }

    private List<KnowledgePoint> parsePoints(String content, int maxPoints) {
        String body = extractJson(content);
        JsonNode root;
        try {
            root = objectMapper.readTree(body);
        } catch (Exception e) {
            throw new AiCallException("AI_OUTPUT_INVALID", "知识点提炼结果不是合法 JSON", true);
        }
        JsonNode array = root.path("points");
        List<KnowledgePoint> points = new ArrayList<>();
        if (!array.isArray()) {
            return points;
        }
        for (JsonNode item : array) {
            if (points.size() >= maxPoints) {
                break;
            }
            String topic = trimTo(item.path("topic").asText(""), 60);
            String fact = trimTo(item.path("fact").asText(""), 200);
            String quote = trimTo(item.path("quote").asText(""), 400);
            if (fact.isEmpty()) {
                continue;
            }
            if (topic.isEmpty()) {
                topic = trimTo(fact, 20);
            }
            KnowledgePoint point = new KnowledgePoint(topic, fact, quote);
            if (!isPointDuplicate(point, points)) {
                points.add(point);
            }
        }
        return points;
    }

    private boolean isPointDuplicate(KnowledgePoint point, List<KnowledgePoint> existing) {
        String key = normalizeKey(point.topic + point.fact);
        for (KnowledgePoint other : existing) {
            String otherKey = normalizeKey(other.topic + other.fact);
            if (key.equals(otherKey) || similarity(key, otherKey) >= SIMILARITY_THRESHOLD
                    || similarity(normalizeKey(point.fact), normalizeKey(other.fact)) >= SIMILARITY_THRESHOLD) {
                return true;
            }
        }
        return false;
    }

    private List<String> splitTranscript(String transcript) {
        List<String> chunks = new ArrayList<>();
        if (transcript.length() <= LONG_TRANSCRIPT_THRESHOLD) {
            chunks.add(transcript);
            return chunks;
        }
        int target = Math.max(CHUNK_CHARS, (int) Math.ceil((double) transcript.length() / MAX_CHUNKS));
        int cursor = 0;
        while (cursor < transcript.length() && chunks.size() < MAX_CHUNKS) {
            int end = Math.min(transcript.length(), cursor + target);
            if (end < transcript.length()) {
                int selfEnd = end;
                while (selfEnd > cursor + target / 2 && transcript.charAt(selfEnd - 1) != '。'
                        && transcript.charAt(selfEnd - 1) != '！' && transcript.charAt(selfEnd - 1) != '？'
                        && transcript.charAt(selfEnd - 1) != '\n') {
                    selfEnd--;
                }
                if (selfEnd > cursor + target / 2) {
                    end = selfEnd;
                }
            }
            chunks.add(transcript.substring(cursor, end).trim());
            cursor = end;
        }
        return chunks;
    }

    // ---------------- 第二步：按知识点生成卡片 ----------------

    private List<Card> generateCardsForPoints(LlmConfig llmConfig, List<KnowledgePoint> points,
                                              String summary, String angleId)
            throws Exception {
        List<List<KnowledgePoint>> batches = new ArrayList<>();
        for (int i = 0; i < points.size(); i += 5) {
            batches.add(new ArrayList<>(points.subList(i, Math.min(points.size(), i + 5))));
        }
        List<Callable<List<Card>>> tasks = new ArrayList<>();
        for (List<KnowledgePoint> batch : batches) {
            tasks.add(() -> callCardsForPoints(
                    llmConfig, batch, summary, angleId, Collections.emptyList()));
        }
        List<Future<List<Card>>> futures = executor.invokeAll(tasks);
        List<Card> accepted = new ArrayList<>();
        AiCallException firstError = null;
        for (Future<List<Card>> future : futures) {
            try {
                List<Card> batchCards = future.get();
                addValidCards(accepted, batchCards, MAX_CARDS);
            } catch (Exception e) {
                if (e.getCause() instanceof AiCallException aiError && firstError == null) {
                    firstError = aiError;
                }
            }
        }
        if (accepted.isEmpty() && firstError != null) {
            throw firstError;
        }
        return accepted;
    }

    private void refillCards(LlmConfig llmConfig, List<Card> cards, List<KnowledgePoint> points,
                             String summary, String angleId) {
        int target = Math.min(points.size(), MAX_CARDS);
        if (cards.size() >= target) {
            return;
        }
        List<String> covered = new ArrayList<>();
        for (Card card : cards) {
            covered.add(card.front());
        }
        List<KnowledgePoint> uncovered = new ArrayList<>(points);
        try {
            List<Card> extra = callCardsForPoints(
                    llmConfig, uncovered, summary, angleId, covered);
            addValidCards(cards, extra, target);
        } catch (AiCallException ignored) {
            // 补题失败时保留已经合格的卡片
        }
    }

    private List<Card> callCardsForPoints(LlmConfig llmConfig, List<KnowledgePoint> points,
                                          String summary, String angleId,
                                          List<String> coveredFronts) {
        if (points.isEmpty()) {
            return new ArrayList<>();
        }
        String systemPrompt = "你是课程复习助教，只输出合法 JSON，不要输出解释文字或 Markdown 代码块。";
        StringBuilder user = new StringBuilder();
        user.append("请为下面列出的每个知识点各生成 1 张知识卡，共 ").append(points.size()).append(" 张，")
                .append("不要遗漏、不要合并、不要额外增加其他知识点。\n")
                .append("总结角度：").append(angleName(angleId)).append("（").append(angleHint(angleId)).append("）\n")
                .append("课堂摘要（可作参考）：\n").append(summary).append("\n\n")
                .append("知识点列表：\n");
        for (int i = 0; i < points.size(); i++) {
            KnowledgePoint point = points.get(i);
            user.append(i + 1).append(". 主题：").append(point.topic)
                    .append("｜核心事实：").append(point.fact);
            if (!point.quote.isEmpty()) {
                user.append("｜原文：").append(point.quote);
            }
            user.append("\n");
        }
        user.append("\n要求：\n")
                .append("1) front：真正考查具体知识点的问题，问法直接明确、各不相同；不要“是否”这类能猜对的问法；")
                .append("不要把同一个公式或同一句话拆成多个只问某个字母、符号、半句话的碎片题；")
                .append("不要出现“第几条关键要点”“待办是什么”“录音标题”等模板内容；\n")
                .append("2) back：完整准确的答案（一到两句话，能独立回答问题，不要只写两三个字）；\n")
                .append("3) quote：逐字稿原句依据，优先使用知识点里的原文；\n")
                .append("4) explain：严格按五段结构输出（每段必须以【】开头，整张 explain 约 180~260 字）：\n")
                .append("   【核心结论】一句话结论\n")
                .append("   【原文依据】引用逐字稿原话\n")
                .append("   【深度解析】为什么、相关上下文\n")
                .append("   【类比理解】生活化类比\n")
                .append("   【注意事项】容易混淆的点\n")
                .append("5) 所有内容必须来自上述知识点/逐字稿，不得编造；\n");
        if (!coveredFronts.isEmpty()) {
            user.append("6) 下面这些问题已经出过，不要重复或换个说法再出：\n");
            for (String front : coveredFronts) {
                user.append("- ").append(front).append("\n");
            }
        }
        user.append("只输出 JSON：{\"flashcards\":[{\"front\":\"...\",\"back\":\"...\","
                + "\"quote\":\"...\",\"explain\":\"【核心结论】...\"}]}");

        LlmResult result = llmClient.complete(llmConfig, systemPrompt, user.toString());
        List<Card> parsed = parseCards(result.content());
        // 尽量把模型输出与知识点数量对齐，避免少给
        return parsed;
    }

    private List<Card> parseCards(String content) {
        String body = extractJson(content);
        JsonNode root;
        try {
            root = objectMapper.readTree(body);
        } catch (Exception e) {
            throw new AiCallException("AI_OUTPUT_INVALID", "知识卡生成结果不是合法 JSON", true);
        }
        JsonNode array = root.path("flashcards");
        List<Card> cards = new ArrayList<>();
        if (!array.isArray()) {
            return cards;
        }
        for (JsonNode item : array) {
            String front = trimTo(item.path("front").asText(""), 180);
            String back = trimTo(item.path("back").asText(""), 400);
            String quote = trimTo(item.path("quote").asText(""), 600);
            String explain = trimTo(item.path("explain").asText(""), 1600);
            if (isValidCard(front, back, explain)) {
                cards.add(new Card(front, back, quote, explain));
            }
        }
        return cards;
    }

    private boolean isValidCard(String front, String back, String explain) {
        if (front.isEmpty() || back.isEmpty() || explain.isEmpty()) {
            return false;
        }
        if (TEMPLATE_CARD.matcher(front).find()) {
            return false;
        }
        String backKey = normalizeKey(back);
        if (backKey.length() < 4) {
            return false;
        }
        return explain.contains("【") && explain.contains("】");
    }

    private void addValidCards(List<Card> target, List<Card> candidates, int limit) {
        for (Card card : candidates) {
            if (target.size() >= limit) {
                return;
            }
            if (!isValidCard(card.front(), card.back(), card.explain())) {
                continue;
            }
            if (isCardDuplicate(card, target)) {
                continue;
            }
            target.add(card);
        }
    }

    private boolean isCardDuplicate(Card card, List<Card> existing) {
        String frontKey = normalizeKey(card.front());
        String backKey = normalizeKey(card.back());
        if (frontKey.isEmpty() || backKey.isEmpty()) {
            return true;
        }
        for (Card other : existing) {
            String otherFront = normalizeKey(other.front());
            String otherBack = normalizeKey(other.back());
            if (frontKey.equals(otherFront) || backKey.equals(otherBack)) {
                return true;
            }
            if (similarity(frontKey, otherFront) >= SIMILARITY_THRESHOLD
                    || similarity(backKey, otherBack) >= SIMILARITY_THRESHOLD) {
                return true;
            }
        }
        return false;
    }

    // ---------------- 工具方法 ----------------

    private int desiredPointCount(String transcript) {
        int length = transcript == null ? 0 : transcript.trim().length();
        if (length < 80) {
            return 4;
        }
        if (length < 150) {
            return 6;
        }
        if (length < 250) {
            return 8;
        }
        return MAX_CARDS;
    }

    private String extractJson(String content) {
        String body = content == null ? "" : content.trim();
        int start = body.indexOf('{');
        int end = body.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return body.substring(start, end + 1);
        }
        return body;
    }

    private String trimTo(String value, int maxLength) {
        String trimmed = value == null ? "" : value.strip();
        if (trimmed.length() <= maxLength) {
            return trimmed;
        }
        return trimmed.substring(0, maxLength);
    }

    private String normalizeKey(String text) {
        if (text == null) {
            return "";
        }
        String trimmed = text.trim().toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private double similarity(String a, String b) {
        if (a.isEmpty() || b.isEmpty()) {
            return 0.0;
        }
        if (a.equals(b)) {
            return 1.0;
        }
        if (a.length() < 2 || b.length() < 2) {
            return 0.0;
        }
        Set<String> gramsA = bigrams(a);
        Set<String> gramsB = bigrams(b);
        if (gramsA.isEmpty() || gramsB.isEmpty()) {
            return 0.0;
        }
        int intersection = 0;
        for (String gram : gramsA) {
            if (gramsB.contains(gram)) {
                intersection++;
            }
        }
        int union = gramsA.size() + gramsB.size() - intersection;
        return union == 0 ? 0.0 : (double) intersection / union;
    }

    private Set<String> bigrams(String text) {
        Set<String> grams = new HashSet<>();
        for (int i = 0; i + 1 < text.length(); i++) {
            grams.add(text.substring(i, i + 2));
        }
        return grams;
    }

    private String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(value.hashCode());
        }
    }

    private String angleName(String angleId) {
        return switch (angleId == null ? "" : angleId) {
            case "class_notes" -> "课堂笔记";
            case "feynman" -> "费曼五步学习法";
            case "top_student" -> "学霸笔记";
            default -> "智能总结";
        };
    }

    private String angleHint(String angleId) {
        return switch (angleId == null ? "" : angleId) {
            case "class_notes" -> "按老师讲课顺序还原知识脉络，围绕板书推导与例题提问";
            case "feynman" -> "用浅显追问检验理解，引导用大白话和生活化类比解释概念";
            case "top_student" -> "按理科、文科或技能类抓核心考点、题型方法与易错点";
            default -> "提炼课程结论、事实、公式推导、实验流程与易错点";
        };
    }

    private ApiException mapAiError(AiCallException e) {
        if ("AI_NOT_CONFIGURED".equals(e.getCode())) {
            return new ApiException(ErrorCode.AI_NOT_CONFIGURED, "服务端未配置 AI 服务，请在后端填写 LLM 密钥与端点");
        }
        return new ApiException(ErrorCode.INTERNAL_ERROR, "知识卡生成失败：" + e.getMessage());
    }

    private record KnowledgePoint(String topic, String fact, String quote) {
    }
}
