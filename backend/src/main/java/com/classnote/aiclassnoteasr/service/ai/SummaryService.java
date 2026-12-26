package com.classnote.aiclassnoteasr.service.ai;

import com.classnote.aiclassnoteasr.config.AiProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

@Service
public class SummaryService {

    /** 总结提示词/排版版本；客户端据此判断旧缓存是否需要重新生成。 */
    public static final String PROMPT_VERSION = "v4";

    private final LlmClient llmClient;
    private final AiProperties aiProperties;
    private final ObjectMapper objectMapper;

    public SummaryService(LlmClient llmClient, AiProperties aiProperties, ObjectMapper objectMapper) {
        this.llmClient = llmClient;
        this.aiProperties = aiProperties;
        this.objectMapper = objectMapper;
    }

    public SummaryData summarize(
            LlmConfig llmConfig,
            String text,
            String summaryAngle,
            String language,
            Consumer<LlmCallUsage> usageConsumer,
            Runnable beforeLlmCall
    ) {
        String safeText = text == null ? "" : text.strip();
        if (safeText.isEmpty()) {
            throw new AiCallException("SUMMARY_EMPTY_INPUT", "没有可供总结的文本", false);
        }

        int chunkChars = Math.max(1000, aiProperties.getWorker().getChunkChars());
        if (safeText.length() <= chunkChars) {
            return callFinal(llmConfig, safeText, summaryAngle, language, false,
                    usageConsumer, beforeLlmCall);
        }

        List<String> chunks = splitText(safeText, chunkChars);
        List<String> chunkSummaries = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            ChunkSummary chunk = callChunk(
                    llmConfig,
                    chunks.get(i),
                    language,
                    i + 1,
                    chunks.size(),
                    usageConsumer,
                    beforeLlmCall
            );
            StringBuilder combined = new StringBuilder();
            combined.append("第 ").append(i + 1).append(" 段：").append(chunk.summary());
            if (!chunk.keyPoints().isEmpty()) {
                combined.append("\n要点：").append(String.join("；", chunk.keyPoints()));
            }
            chunkSummaries.add(combined.toString());
        }
        return callFinal(
                llmConfig,
                String.join("\n\n", chunkSummaries),
                summaryAngle,
                language,
                true,
                usageConsumer,
                beforeLlmCall
        );
    }

    private ChunkSummary callChunk(
            LlmConfig llmConfig,
            String chunkText,
            String language,
            int index,
            int total,
            Consumer<LlmCallUsage> usageConsumer,
            Runnable beforeLlmCall
    ) {
        String systemPrompt = """
                你是一个严谨的课堂笔记整理助手。请总结这段课堂转写内容。
                只输出一个合法 JSON 对象，不要 Markdown 代码块，不要额外解释。
                JSON 结构：
                {"summary":"这一段的详细摘要","keyPoints":["关键点1","关键点2"]}
                使用语言：%s
                """.formatted(language);

        String userPrompt = "这是第 " + index + " / " + total + " 段课堂转写，请总结：\n\n" + chunkText;
        LlmResult result = callLlm(
                llmConfig,
                systemPrompt, userPrompt, "LLM_CHUNK_SUMMARY", "summary.chunk." + PROMPT_VERSION,
                chunkText.length(), usageConsumer, beforeLlmCall
        );
        JsonNode root = parseJsonObject(result.content(), "AI 分段总结结果不是合法 JSON");
        String summary = root.path("summary").asText("").strip();
        if (summary.isEmpty()) {
            throw new AiCallException("AI_OUTPUT_INVALID", "AI 分段总结缺少 summary 字段", true);
        }
        return new ChunkSummary(summary, stringList(root.get("keyPoints")));
    }

    private SummaryData callFinal(
            LlmConfig llmConfig,
            String source,
            String summaryAngle,
            String language,
            boolean merged,
            Consumer<LlmCallUsage> usageConsumer,
            Runnable beforeLlmCall
    ) {
        String angleGuide = buildAngleGuide(summaryAngle);
        String systemPrompt = """
                你是一位擅长把大学课程内容整理成高质量中文学习笔记的助教。
                你的目标不是套固定模板，而是根据这段材料的主题、长度和内容类型，整理出一份结构清楚、可直接复习的笔记。
                只输出一个合法 JSON 对象，不要使用 Markdown 代码块，不要输出任何额外解释。

                JSON 结构必须为：
                {
                  "title": "8~22 字的具体标题，点明本节/本材料的主题，不要用「课堂笔记」「学习笔记」这类泛称，不要带 # 号",
                  "summary": "Markdown 正文，只写正文，第一行不要再写标题，也不要以 # 标题开头；先给 1~2 句自然的总览（不要写「一句话概览：」这类标签），然后必须换行写 ## 板块；无论材料多短，都必须至少写 2 个 ## 板块，禁止只写总览不写板块",
                  "keyPoints": ["3~6 个关键知识点，每条一句完整的话"],
                  "actionItems": ["至多 4 条真实可执行的复习/待办；没有就返回空数组"],
                  "keywords": ["3~6 个关键词"]
                }

                通用写作要求：
                1. 内容驱动结构：按原文实际内容选择板块，短材料（几十秒录音、三五句话）合并为 2~4 个板块即可，禁止把所有板块都列一遍凑模板；原文没有的板块直接省略，不要写「无」「原文未涉及」。硬性要求：summary 在总览之后必须包含至少 2 个 `## 板块名`（极短材料也不能只写一段总览），否则视为不合格。
                2. 标题只写简洁的板块名（2~10 个字），只保留一个最准确的名称；严禁在标题里用「/」「／」「|」「｜」并列近义词、同义备选词（例如不要写「实验/操作/实践流程」「术语/公式速查」），按本节内容选最贴切的一个词即可；不要把写作要求、括号说明写进标题；同级标题风格统一。
                3. 用规范 Markdown：一级板块用 ##，小节用 ###；并列要点用 - 列表，步骤用 1. 2. 3. 编号；关键结论用 **加粗**（每段最多 1~2 处）；老师原话用 > 引用块；不要写 ``` 代码块。公式和符号用纯文本/Unicode（如 a² + b² = c²、x₁、≤、√），不要使用 LaTeX 的 $...$、\\(...\\)、\\frac 等标记，客户端不渲染 LaTeX。
                4. 每条要点 1~3 句写完整，先结论后解释；直接写知识本身，不要反复写「老师讲了……」「本段介绍了……」这类空话；只有老师明确强调时才写「老师强调」。
                5. 不得编造原文没有的事实、数据、公式、人名或结论；ASR 口语中的明显同音错字可结合上下文修正，但要保留原意和关键术语。
                6. 同一信息只写一次，不重复、不注水；篇幅由内容决定，短材料精炼，长材料展开。
                7. 不要开场白，不要复述我的要求，不要写「以上」「希望对你有帮助」等结尾。
                8. 标题与板块之间、段落/列表/引用块之间空一行，排版整洁。

                本次只使用下面的整理视角：
                %s

                使用语言：%s
                """.formatted(angleGuide, language);

        String userPrompt;
        if (merged) {
            userPrompt = "以下是同一堂课各分段的摘要，请合并去重、补充逻辑，生成最终笔记：\n\n" + source;
        } else {
            userPrompt = "以下是课堂内容，请生成最终学习笔记：\n\n" + source;
        }

        LlmResult result = callLlm(
                llmConfig,
                systemPrompt, userPrompt, "LLM_FINAL_SUMMARY", "summary.final." + PROMPT_VERSION,
                source.length(), usageConsumer, beforeLlmCall
        );
        JsonNode root = parseJsonObject(result.content(), "AI 总结结果不是合法 JSON");
        String rawTitle = root.path("title").asText("").strip();
        String rawSummary = root.path("summary").asText("").strip();
        if (rawSummary.isEmpty()) {
            throw new AiCallException("AI_OUTPUT_INVALID", "AI 总结缺少 summary 字段", true);
        }
        String body = sanitizeSummary(rawSummary);
        if (!hasSectionHeading(body)) {
            // 模型偶尔只写总览不写板块：补一次更明确的提醒重新生成
            LlmResult retry = callLlm(
                    llmConfig,
                    systemPrompt,
                    userPrompt + "\n\n上一次输出缺少 Markdown 板块标题。请重新输出完整 JSON："
                            + "summary 必须先写 1~2 句总览，再至少写 2 个 `## 板块名`（短材料也要有 2 个板块），"
                            + "并把本节具体知识点写进板块，不能只写总览。",
                    "LLM_FINAL_SUMMARY", "summary.final." + PROMPT_VERSION + ".retry",
                    source.length(), usageConsumer, beforeLlmCall
            );
            JsonNode retryRoot = parseJsonObject(retry.content(), "AI 总结重试结果不是合法 JSON");
            String retrySummary = retryRoot.path("summary").asText("").strip();
            if (!retrySummary.isEmpty()) {
                root = retryRoot;
                rawTitle = retryRoot.path("title").asText("").strip();
                body = sanitizeSummary(retrySummary);
            }
        }
        if (!hasSectionHeading(body)) {
            body = "## 本节要点\n\n" + body;
        }
        String title = resolveTitle(rawTitle, body);
        String summary = composeSummary(title, body);
        if (summary.isEmpty()) {
            throw new AiCallException("AI_OUTPUT_INVALID", "AI 总结缺少有效正文", true);
        }
        return new SummaryData(
                title,
                summary,
                stringList(root.get("keyPoints")),
                stringList(root.get("actionItems")),
                stringList(root.get("keywords"))
        );
    }

    /**
     * 把标题作为正文第一行，客户端 Markdown 渲染器会把它显示成居中大标题；
     * 同时兜底清理模型偶尔仍带出的正文标题、代码块围栏和「一句话概览：」标签。
     */
    private String composeSummary(String title, String body) {
        String cleaned = body == null ? "" : body.strip();
        if (title == null || title.isBlank()) {
            return cleaned;
        }
        String[] lines = cleaned.split("\n", -1);
        int first = 0;
        while (first < lines.length && lines[first].trim().isEmpty()) {
            first++;
        }
        if (first < lines.length && sameTitle(lines[first], title)) {
            StringBuilder rest = new StringBuilder();
            for (int i = first + 1; i < lines.length; i++) {
                if (rest.length() == 0 && lines[i].trim().isEmpty()) {
                    continue;
                }
                if (rest.length() > 0) {
                    rest.append('\n');
                }
                rest.append(lines[i]);
            }
            cleaned = rest.toString().trim();
        }
        if (cleaned.isEmpty()) {
            return title;
        }
        return title + "\n\n" + cleaned;
    }

    private String sanitizeSummary(String raw) {
        String text = raw == null ? "" : raw.replace("\r\n", "\n").replace("\r", "\n").strip();
        if (text.startsWith("```")) {
            int newline = text.indexOf('\n');
            text = newline >= 0 ? text.substring(newline + 1).strip() : "";
            if (text.endsWith("```")) {
                text = text.substring(0, text.length() - 3).strip();
            }
        }
        // 去掉旧模板常见的前缀标签，让总览更像正常段落
        text = text.replaceFirst(
                "^\\s*(?:\\*\\*)?(?:一句话(?:课程)?(?:概览|主题|总结|结论|总览)(?:\\*\\*)?[：:]\\s*)+",
                "");
        text = normalizeHeadingAlternatives(text);
        return text.strip();
    }

    /**
     * 模型偶尔会在 Markdown 标题里用斜杠并列近义词（如「实验/操作/实践流程」），
     * 这里统一只保留最具体、最贴切的一个词，避免标题显得杂乱。
     */
    private String normalizeHeadingAlternatives(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            int idx = 0;
            while (idx < line.length() && line.charAt(idx) == ' ') {
                idx++;
            }
            int hashes = 0;
            while (idx + hashes < line.length() && hashes < 6 && line.charAt(idx + hashes) == '#') {
                hashes++;
            }
            if (hashes > 0 && idx + hashes < line.length() && line.charAt(idx + hashes) == ' ') {
                String prefix = line.substring(0, idx + hashes + 1);
                String heading = line.substring(idx + hashes + 1).strip();
                heading = heading.replaceAll("\\s+#+\\s*$", "").strip();
                lines[i] = prefix + pickSingleTerm(heading);
            }
        }
        return String.join("\n", lines);
    }

    private String pickSingleTerm(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String[] parts = text.split("\\s*[/／|｜]\\s*");
        if (parts.length <= 1) {
            return text.strip();
        }
        boolean allAsciiToken = true;
        for (String part : parts) {
            if (!part.strip().matches("[A-Za-z0-9.+#_-]+")) {
                allAsciiToken = false;
                break;
            }
        }
        if (allAsciiToken) {
            return text.strip();
        }
        String best = "";
        for (String part : parts) {
            String candidate = part == null ? "" : part.strip();
            if (candidate.length() > best.length()) {
                best = candidate;
            }
        }
        return best.isEmpty() ? text.strip() : best;
    }

    private String resolveTitle(String rawTitle, String summary) {
        String title = rawTitle == null ? "" : rawTitle.strip();
        title = title.replaceAll("^[#>*\\s]+", "")
                .replaceAll("[*`]+", "")
                .replaceAll("\\s+", " ")
                .replaceAll("^[「『\"“]|[」』\"”]$", "")
                .strip();
        title = pickSingleTerm(title);
        if (title.length() > 30) {
            title = title.substring(0, 30).strip();
        }
        if (!title.isEmpty() && !isGenericTitle(title)) {
            return title;
        }
        // 模型标题缺失或过于泛化时，从正文第一句提炼一个具体标题
        String fallback = "";
        if (summary != null) {
            for (String line : summary.split("\n")) {
                if (line.strip().startsWith("#")) {
                    continue;
                }
                String candidate = line.strip()
                        .replaceFirst("^[#>*\\s]+", "")
                        .replaceAll("[*`]+", "")
                        .replaceFirst("^[一二三四五六七八九十]+[、.．]\\s*", "")
                        .strip();
                if (candidate.isEmpty() || candidate.startsWith("|")) {
                    continue;
                }
                int cut = firstPunct(candidate);
                fallback = (cut > 0 ? candidate.substring(0, cut) : candidate).strip();
                if (fallback.length() > 24) {
                    fallback = fallback.substring(0, 24).strip();
                }
                if (!fallback.isEmpty()) {
                    break;
                }
            }
        }
        if (!fallback.isEmpty() && !isGenericTitle(fallback)) {
            return fallback;
        }
        return "学习笔记";
    }

    private int firstPunct(String text) {
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '。' || ch == '！' || ch == '？' || ch == '；' || ch == '，' || ch == ','
                    || ch == '.' || ch == ';' || ch == '：' || ch == ':') {
                return i;
            }
        }
        return -1;
    }

    private boolean isGenericTitle(String title) {
        String t = title.replaceAll("[\\s，。！？、：:；;]+", "");
        return t.isEmpty() || "课堂笔记".equals(t) || "学习笔记".equals(t)
                || "总结".equals(t) || "课程总结".equals(t) || "AI总结".equals(t) || "笔记".equals(t);
    }

    private boolean hasSectionHeading(String body) {
        if (body == null || body.isEmpty()) {
            return false;
        }
        for (String line : body.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("## ") && trimmed.length() > 3) {
                return true;
            }
        }
        return false;
    }

    private boolean sameTitle(String line, String title) {
        String normalizedLine = pickSingleTerm(line.replaceFirst("^[#>*\\s]+", "")
                .replaceAll("[*`]+", "")
                .strip())
                .replaceAll("[\\s，。！？、：:；;\"“”]+", "");
        String normalizedTitle = pickSingleTerm(title).replaceAll("[\\s，。！？、：:；;\"“”]+", "");
        return !normalizedTitle.isEmpty() && normalizedLine.equals(normalizedTitle);
    }

    private String buildAngleGuide(String summaryAngle) {
        String raw = summaryAngle == null ? "" : summaryAngle.trim();
        String id = raw.toLowerCase();
        if (id.contains("课堂笔记") || id.equals("class_notes")) {
            return """
                    整理视角：课堂笔记（按老师讲课顺序还原课堂，方便课后复盘）
                    目标：像坐在第一排记下的高质量笔记，保留老师讲课的推进顺序、重点强调、板书推导、例题与课后安排，并用康奈尔式线索帮助自测。
                    根据内容自适应选择 2~5 个板块（短材料 3~4 个即可，禁止把下面所有板块都列一遍）；板块名可以按内容起得更贴切，但要简洁：
                    - 本节主题与目标：2~3 句说明本节讲什么、要掌握什么、在整门课中的位置。
                    - 知识脉络：按讲课顺序用 ### 分小节，每个写「要点/定义 + 解释 + 例子」；每个 ### 小节末尾附 1 个「自测线索：……？」。
                    - 板书推导与例题：完整记录关键条件、推导步骤、例题解法和结论；原文没有推导/例题就不写，不要硬编。
                    - 老师强调与易错点：只记老师明确强调、提醒易混易错或会考的内容；用「易错点：…… | 正确理解：……」对比写清。
                    - 课堂例子与补充：保留帮助理解知识点的例子、对比和口头提醒。
                    - 作业与下节预告：只写真实布置的作业、预习复习要求和下节课内容。
                    - 课后自测：2~5 道题（题量随内容多少），先列题再附简要答案与提示。
                    短材料处理：如果只是一段引入或概念介绍，保留「本节主题与目标」「知识脉络」「老师强调与易错点」「课后自测」即可，不要硬写不存在的推导、例题、作业。
                    注意：这是按课堂顺序整理的笔记，不是通用摘要；不要照搬其他视角的板块名。
                    """;
        }
        if (id.contains("费曼") || id.equals("feynman")) {
            return """
                    整理视角：费曼五步学习法（诊 → 理 → 练 → 析 → 导）
                    目标：用大白话把本节真正讲懂，再配分层自测和误区纠正。
                    必须依次使用以下 5 个一级标题，标题文字原样保留，不要在标题里加括号说明，也不要合并或省略：
                    ## 【诊】诊断
                    列出本节最容易卡住的知识点（2~5 个，短材料 2~3 个），每个写清「卡在哪 + 为什么难 + 常见表现 + 需要的前置概念」。
                    ## 【理】梳理
                    用零基础能懂的大白话讲清核心概念，必须配一个生活化类比并标明对应关系；按「一句话定义 → 类比 → 分步讲解 → 回到课程例子」展开。禁止直接照抄原文长句充当【理】，但概念、公式和结论要讲准确；类比不能替代准确结论。
                    ## 【练】练习
                    出 2~5 道分层自测题，覆盖概念理解、计算/应用、综合迁移，题量随本节内容调整；先集中列题，再统一给「答案与解析」，解析写清思路和关键步骤，不要只给答案。
                    ## 【析】分析
                    列出 2~5 个常见误区，每个写「错误理解 → 正确理解 → 如何避免」，并说明为什么会产生这个误区。
                    ## 【导】引导
                    给出下一步学习路径、要补的基础、复习重点，以及当天、3 天后、7 天后三个复习节点各自要完成的复述或自测任务。
                    短材料处理：五步标题仍要齐全，但每步只基于本节实际内容展开；不要编造原文没有的背景、例题或公式，自测题可以直接围绕本节概念出题。
                    表达要求：口语化、短句化，把抽象术语翻译成日常语言；每段 1~4 句，避免大段文字。
                    """;
        }
        if (id.contains("学霸") || id.equals("top_student")) {
            return """
                    整理视角：学霸笔记（按学科特点沉淀可直接复习的笔记）
                    第一步：先判断这段内容属于哪一类学科，并在正文第一行写唯一一行（类型只写理科类、文科类或技能类中的一个，不要用斜杠并列）：
                    类型判断：理科类，理由：……
                    （理科类：高数、线代、概率、物理、化学、计算机、工程等重推导和题型的课程；文科类：思政、历史、文学、语言、法学、经管、社科等重脉络和观点的课程；技能类：实验、编程、软件操作、课程设计等重步骤的课程。）
                    第二步：只按所选类别选出 2~5 个有内容的板块（短材料 2~3 个即可，板块名可按内容微调但要简洁；不要把三个类别的板块全写出来）：
                    【理科类】可选：核心概念与公式（结论/公式 + 适用条件 + 符号含义）；推导与解题（关键步骤、典型题/例题 + 解法 + 如何识别题型）；变式与易错（易错点：…… | 正确做法：……）；与其他章节的联系（仅原文提到或确有必要时）；主动回忆（2~5 道自测题，先题后答案）。
                    【文科类】可选：内容脉络（按时间或逻辑展开）；核心概念与观点对比（观点 + 提出者/背景 + 针对的问题）；论据与案例（写清支撑哪个观点）；答题表达与采分点；易混点与答题思路；主动回忆（2~5 道自测题，先题后答案）。
                    【技能类】可选：适用场景；操作步骤（输入/动作/输出/关键判断点）；关键参数与注意事项；常见错误与排查（现象 → 原因 → 排查 → 修复）；完整示例流程；检查清单；主动回忆（2~5 道自测题，先题后答案）。
                    短材料处理：原文没有推导、题型、跨章节联系、参数或排查内容时直接省略对应板块，不要为了填结构而编造；最后用「主动回忆」收尾，题量 2~3 道即可。
                    注意：每个板块先给结论/规则，再展开步骤或例证；不要重复同一信息。
                    """;
        }
        if (id.isEmpty() || id.equals("general") || id.contains("智能总结")) {
            return """
                    整理视角：智能总结（课程全景，适合课后快速复习）
                    目标：把材料整理成一份能直接复习的课程总结，先总览后分点，按知识模块组织，而不是按口语顺序照抄。
                    根据原文实际内容自适应选择 2~5 个板块（短材料合并为 2~3 个即可，禁止把所有板块都列一遍凑模板）；板块名可以按内容起得更贴切，但必须只写一个最准确的名称，禁止用「/」并列近义词，也不要照抄下面的示例名：
                    - 本节知识框架：先用 1~2 句说清本节核心逻辑，再列知识模块以及它们之间的关系（先讲什么、后讲什么、为什么）。
                    - 核心知识点详解：按老师讲解或文档顺序用 ### 分小节，每个知识点写清「定义/结论 + 白话解释 + 例子/应用场景」。
                    - 公式与推导：涉及公式/定理/算法时写清适用条件、关键步骤和例题思路；原文只提公式名称、没有推导时，不要自行补写推导。
                    - 实践流程：涉及实验、编程或软件操作时按顺序写清每一步做什么、输入输出、参数和注意事项。
                    - 重点与易错点：老师反复强调、常考、容易混淆的内容，写清原因；易混概念用对比列出。
                    - 课堂案例与数据：只保留用于理解知识点的例子、数据和补充说明。
                    - 作业与课后安排：只写老师真实布置的作业、预习复习范围和下节课内容。
                    - 公式速查：涉及公式、符号或专有名词时列出「名称 + 一句话解释/适用条件」。
                    短材料处理：几十秒录音或只讲了一两个概念时，合并成「本节要点」「核心概念」「易错提醒」这样的 2~3 个板块即可；不要硬凑推导、案例、作业、术语表，也不要为了显得完整而重复内容。
                    """;
        }
        return raw;
    }

    private LlmResult callLlm(
            LlmConfig llmConfig,
            String systemPrompt,
            String userPrompt,
            String taskType,
            String promptVersion,
            int charCount,
            Consumer<LlmCallUsage> usageConsumer,
            Runnable beforeLlmCall
    ) {
        if (beforeLlmCall != null) {
            beforeLlmCall.run();
        }
        long start = System.currentTimeMillis();
        try {
            LlmResult result = llmClient.complete(llmConfig, systemPrompt, userPrompt);
            if (usageConsumer != null) {
                usageConsumer.accept(new LlmCallUsage(
                        taskType,
                        promptVersion,
                        result.inputTokens(),
                        result.outputTokens(),
                        result.totalTokens(),
                        (int) (System.currentTimeMillis() - start),
                        charCount,
                        null
                ));
            }
            return result;
        } catch (AiCallException e) {
            if (usageConsumer != null) {
                usageConsumer.accept(new LlmCallUsage(
                        taskType,
                        promptVersion,
                        null,
                        null,
                        null,
                        (int) (System.currentTimeMillis() - start),
                        charCount,
                        e.getCode()
                ));
            }
            throw e;
        }
    }

    private JsonNode parseJsonObject(String content, String errorMessage) {
        if (content == null || content.isBlank()) {
            throw new AiCallException("AI_OUTPUT_INVALID", errorMessage, true);
        }
        String cleaned = content.strip();
        if (cleaned.startsWith("```")) {
            int firstNewline = cleaned.indexOf('\n');
            if (firstNewline > 0) {
                cleaned = cleaned.substring(firstNewline + 1);
            }
            if (cleaned.endsWith("```")) {
                cleaned = cleaned.substring(0, cleaned.length() - 3);
            }
            cleaned = cleaned.strip();
        }
        int start = cleaned.indexOf('{');
        int end = cleaned.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new AiCallException("AI_OUTPUT_INVALID", errorMessage, true);
        }
        try {
            return objectMapper.readTree(cleaned.substring(start, end + 1));
        } catch (Exception e) {
            throw new AiCallException("AI_OUTPUT_INVALID", errorMessage, true);
        }
    }

    private List<String> stringList(JsonNode node) {
        List<String> result = new ArrayList<>();
        if (node == null || !node.isArray()) {
            return result;
        }
        for (JsonNode item : node) {
            if (item == null || item.isNull()) {
                continue;
            }
            String value = item.asText("").strip();
            if (!value.isEmpty()) {
                result.add(value);
            }
        }
        return result;
    }

    private List<String> splitText(String text, int maxChars) {
        List<String> chunks = new ArrayList<>();
        int length = text.length();
        int offset = 0;
        while (offset < length) {
            int hardEnd = Math.min(length, offset + maxChars);
            int end = hardEnd;
            if (hardEnd < length) {
                int boundary = -1;
                int lowerBound = offset + maxChars / 2;
                for (int i = hardEnd; i > lowerBound; i--) {
                    char ch = text.charAt(i - 1);
                    if (ch == '\n' || ch == '。' || ch == '.' || ch == '；' || ch == ';') {
                        boundary = i;
                        break;
                    }
                }
                if (boundary > offset) {
                    end = boundary;
                }
            }
            String chunk = text.substring(offset, end).strip();
            if (!chunk.isEmpty()) {
                chunks.add(chunk);
            }
            offset = end;
        }
        return chunks;
    }

    private record ChunkSummary(String summary, List<String> keyPoints) {
    }
}
