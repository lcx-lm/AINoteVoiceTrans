package com.classnote.app.capability;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * 总结正文的标题与版本兜底：
 * 1. 后端已把标题放到 summary 第一行；旧数据没有标题时从 result_json.title 补上，保证每个场景都有居中大标题；
 * 2. 通过 summaryPromptVersion 判断缓存是否为当前提示词版本，旧版本自动重新生成。
 */
public final class SummaryFormat {

    /** 与后端 SummaryService.PROMPT_VERSION 保持一致。 */
    public static final String PROMPT_VERSION = "v4";

    private static final String OVERVIEW_LABEL =
            "^\\s*(?:\\*\\*)?(?:一句话(?:课程)?(?:概览|主题|总结|结论|总览)(?:\\*\\*)?[：:]\\s*)+";

    private SummaryFormat() {
    }

    public static String extractTitle(String resultJson) {
        JsonObject result = parseObject(resultJson);
        if (result == null) {
            return "";
        }
        JsonElement title = result.get("title");
        if (title == null || title.isJsonNull() || !title.isJsonPrimitive()) {
            return "";
        }
        return title.getAsString().trim();
    }

    public static boolean isCurrentPrompt(String resultJson) {
        JsonObject result = parseObject(resultJson);
        if (result == null) {
            return false;
        }
        JsonElement version = result.get("summaryPromptVersion");
        return version != null && version.isJsonPrimitive()
                && PROMPT_VERSION.equals(version.getAsString().trim());
    }

    public static String ensureTitleFromJson(String summary, String resultJson) {
        return ensureTitle(summary, extractTitle(resultJson));
    }

    public static String ensureTitle(String summary, String title) {
        if (summary == null) {
            return null;
        }
        String body = summary.replace("\r\n", "\n").replace("\r", "\n").trim();
        if (body.isEmpty()) {
            return body;
        }
        body = body.replaceFirst(OVERVIEW_LABEL, "").trim();
        body = normalizeHeadingAlternatives(body);
        String cleanTitle = cleanTitle(title);
        if (cleanTitle.isEmpty()) {
            return body;
        }
        String[] lines = body.split("\n", -1);
        int first = 0;
        while (first < lines.length && lines[first].trim().isEmpty()) {
            first++;
        }
        if (first < lines.length && sameTitle(lines[first], cleanTitle)) {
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
            String restText = rest.toString().trim();
            return restText.isEmpty() ? cleanTitle : cleanTitle + "\n\n" + restText;
        }
        return cleanTitle + "\n\n" + body;
    }

    private static JsonObject parseObject(String json) {
        if (json == null || json.trim().isEmpty()) {
            return null;
        }
        try {
            JsonElement element = JsonParser.parseString(json);
            return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static String cleanTitle(String title) {
        if (title == null) {
            return "";
        }
        String clean = title.trim()
                .replaceAll("^[#>*\\s]+", "")
                .replaceAll("[*`]+", "")
                .replaceAll("\\s+", " ")
                .trim();
        clean = pickSingleTerm(clean);
        if (clean.length() > 36) {
            clean = clean.substring(0, 36).trim();
        }
        return clean;
    }

    private static String normalizeHeadingAlternatives(String text) {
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
                String heading = line.substring(idx + hashes + 1).trim();
                heading = heading.replaceAll("\\s+#+\\s*$", "").trim();
                lines[i] = prefix + pickSingleTerm(heading);
            }
        }
        return joinLines(lines);
    }

    private static String joinLines(String[] lines) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                out.append('\n');
            }
            out.append(lines[i]);
        }
        return out.toString();
    }

    private static String pickSingleTerm(String text) {
        if (text == null || text.trim().isEmpty()) {
            return "";
        }
        String[] parts = text.split("\\s*[/／|｜]\\s*");
        if (parts.length <= 1) {
            return text.trim();
        }
        boolean allAsciiToken = true;
        for (String part : parts) {
            if (!part.trim().matches("[A-Za-z0-9.+#_-]+")) {
                allAsciiToken = false;
                break;
            }
        }
        if (allAsciiToken) {
            return text.trim();
        }
        String best = "";
        for (String part : parts) {
            String candidate = part == null ? "" : part.trim();
            if (candidate.length() > best.length()) {
                best = candidate;
            }
        }
        return best.isEmpty() ? text.trim() : best;
    }

    private static boolean sameTitle(String line, String title) {
        String normalizedLine = pickSingleTerm(line.trim().replaceFirst("^[#>*\\s]+", "")
                .replaceAll("[*`]+", ""))
                .replaceAll("[\\s，。！？、：:；;\"“”]+", "");
        String normalizedTitle = pickSingleTerm(title)
                .replaceAll("[\\s，。！？、：:；;\"“”]+", "");
        return !normalizedTitle.isEmpty() && normalizedLine.equals(normalizedTitle);
    }
}
