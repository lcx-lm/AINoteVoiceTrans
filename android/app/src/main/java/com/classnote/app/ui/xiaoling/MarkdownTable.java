package com.classnote.app.ui.xiaoling;

import java.util.ArrayList;
import java.util.List;

/** 纯文本解析 Markdown 管道表格，供正文渲染和单元测试使用。 */
public final class MarkdownTable {

    public static final int ALIGN_LEFT = 0;
    public static final int ALIGN_CENTER = 1;
    public static final int ALIGN_RIGHT = 2;

    public final String[] header;
    public final List<String[]> rows;
    public final int[] alignments;
    public final int columns;
    /** 表格块结束后的下一行下标（不包含）。 */
    public final int endIndex;

    private MarkdownTable(String[] header, List<String[]> rows, int[] alignments,
                          int columns, int endIndex) {
        this.header = header;
        this.rows = rows;
        this.alignments = alignments;
        this.columns = columns;
        this.endIndex = endIndex;
    }

    public static boolean isTableLine(String raw) {
        if (raw == null) {
            return false;
        }
        String line = raw.trim();
        if (line.length() < 3 || line.startsWith(">")) {
            return false;
        }
        return countPipes(line) >= 2;
    }

    /** 从 start 行开始解析一个连续表格块；不是有效表格时返回 null。 */
    public static MarkdownTable parse(String[] lines, int start) {
        if (lines == null || start < 0 || start >= lines.length) {
            return null;
        }
        List<String> block = new ArrayList<>();
        int i = start;
        while (i < lines.length) {
            String line = lines[i] == null ? "" : lines[i];
            if (isTableLine(line)) {
                block.add(line);
                i++;
                continue;
            }
            // 容错：表格行之间偶尔夹了空行
            if (line.trim().isEmpty() && i + 1 < lines.length && isTableLine(lines[i + 1])) {
                i++;
                continue;
            }
            break;
        }
        if (block.size() < 2) {
            return null;
        }

        List<String[]> parsed = new ArrayList<>();
        for (String line : block) {
            parsed.add(splitRow(line));
        }
        int columns = 0;
        for (String[] row : parsed) {
            columns = Math.max(columns, row.length);
        }
        if (columns < 2) {
            return null;
        }

        int[] alignments = new int[columns];
        int dataStart = 1;
        boolean hasSeparator = false;
        if (parsed.size() >= 2 && isSeparatorRow(parsed.get(1))) {
            hasSeparator = true;
            for (int c = 0; c < columns; c++) {
                String token = c < parsed.get(1).length ? parsed.get(1)[c].trim() : "";
                if (token.startsWith(":") && token.endsWith(":")) {
                    alignments[c] = ALIGN_CENTER;
                } else if (token.endsWith(":")) {
                    alignments[c] = ALIGN_RIGHT;
                } else {
                    alignments[c] = ALIGN_LEFT;
                }
            }
            dataStart = 2;
        }
        //普通文本里偶然出现两个竖线（无表头分隔行、也无外侧竖线）时不当作表格
        if (!hasSeparator && !hasOuterPipes(block)) {
            return null;
        }

        String[] header = padRow(parsed.get(0), columns);
        List<String[]> rows = new ArrayList<>();
        for (int r = dataStart; r < parsed.size(); r++) {
            rows.add(padRow(parsed.get(r), columns));
        }
        return new MarkdownTable(header, rows, alignments, columns, i);
    }

    private static boolean hasOuterPipes(List<String> block) {
        for (String line : block) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("|") && !trimmed.endsWith("|")) {
                return false;
            }
        }
        return true;
    }

    private static String[] padRow(String[] row, int columns) {
        String[] out = new String[columns];
        for (int c = 0; c < columns; c++) {
            out[c] = c < row.length ? row[c] : "";
        }
        return out;
    }

    private static boolean isSeparatorRow(String[] cells) {
        if (cells == null || cells.length < 2) {
            return false;
        }
        for (String cell : cells) {
            String token = cell.trim();
            if (token.isEmpty()) {
                return false;
            }
            boolean left = token.startsWith(":");
            boolean right = token.endsWith(":");
            int from = left ? 1 : 0;
            int to = right ? token.length() - 1 : token.length();
            if (to - from < 2) {
                return false;
            }
            for (int i = from; i < to; i++) {
                if (token.charAt(i) != '-') {
                    return false;
                }
            }
        }
        return true;
    }

    private static String[] splitRow(String line) {
        String s = line.trim();
        if (s.startsWith("|")) {
            s = s.substring(1);
        }
        int lastPipe = -1;
        for (int i = s.length() - 1; i >= 0; i--) {
            if (s.charAt(i) == '|' && !isEscaped(s, i)) {
                lastPipe = i;
                break;
            }
        }
        if (lastPipe >= 0 && lastPipe == s.length() - 1) {
            s = s.substring(0, lastPipe);
        }
        List<String> cells = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '\\' && i + 1 < s.length() && s.charAt(i + 1) == '|') {
                cur.append('|');
                i++;
            } else if (ch == '|') {
                cells.add(cur.toString().trim());
                cur.setLength(0);
            } else {
                cur.append(ch);
            }
        }
        cells.add(cur.toString().trim());
        return cells.toArray(new String[0]);
    }

    private static int countPipes(String s) {
        int count = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == '|' && !isEscaped(s, i)) {
                count++;
            }
        }
        return count;
    }

    private static boolean isEscaped(String s, int index) {
        int backslashes = 0;
        for (int i = index - 1; i >= 0 && s.charAt(i) == '\\'; i--) {
            backslashes++;
        }
        return backslashes % 2 == 1;
    }
}
