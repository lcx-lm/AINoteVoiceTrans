package com.classnote.app.ui.xiaoling;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TableLayout;
import android.widget.TableRow;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.classnote.app.R;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 笔记正文与角度预览共用的 Markdown 渲染器。
 * 样式参考 Word 阅读排版：H1/H2/H3 清晰分级、1.5 倍左右行距、段前段后留白、真实表格。
 */
public final class MarkdownRenderer {

    private static final Pattern ORDERED_LIST =
            Pattern.compile("^(\\d{1,2})(?:[.)](?:\\s+|(?=[\\u4e00-\\u9fa5]))|、\\s*)(.+)$");
    private static final Pattern WHOLE_BOLD =
            Pattern.compile("^\\*\\*([^*]+)\\*\\*$");
    private static final Pattern BRACKET_HEADING =
            Pattern.compile("^【[^】]{1,30}】$");
    private static final Pattern RULE =
            Pattern.compile("^(?:-{3,}|\\*{3,}|_{3,})$");

    private MarkdownRenderer() {
    }

    /** 笔记正文卡片：白底圆角卡片，内部留白 18/16dp。 */
    public static LinearLayout renderCard(Context context, String markdown) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_card);
        card.setPadding(dp(context, 18), dp(context, 16), dp(context, 18), dp(context, 16));
        appendBlocks(context, card, markdown, true);
        return card;
    }

    /** 角度预览：透明底竖向容器，不额外加卡片。 */
    public static LinearLayout renderBare(Context context, String markdown) {
        return renderBare(context, markdown, true);
    }

    /**
     * 透明底渲染；allowBigTitle=false 时不把首行短句渲染成居中大标题，
     * 用于问小聆这类对话回答，避免第一句和后面的分点样式不连贯。
     */
    public static LinearLayout renderBare(Context context, String markdown, boolean allowBigTitle) {
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        appendBlocks(context, root, markdown, allowBigTitle);
        return root;
    }

    private static void appendBlocks(Context ctx, LinearLayout root, String markdown, boolean allowBigTitle) {
        if (markdown == null) {
            return;
        }
        String[] lines = markdown.replace("\r\n", "\n").replace("\r", "\n").split("\n", -1);
        boolean firstBlock = true;
        int i = 0;
        while (i < lines.length) {
            String rawLine = lines[i];
            String line = rawLine.trim();
            if (line.isEmpty()) {
                i++;
                continue;
            }

            // 1. 表格优先识别，避免表头/行被拆成普通段落
            MarkdownTable table = MarkdownTable.parse(lines, i);
            if (table != null) {
                addTable(ctx, root, table);
                firstBlock = false;
                i = table.endIndex;
                continue;
            }

            // 2. 分隔线
            if (RULE.matcher(line).matches()) {
                addRule(ctx, root);
                firstBlock = false;
                i++;
                continue;
            }

            // 3. 首行短标题：居中大标题 + 短蓝色下划线（仅在允许时启用）
            if (allowBigTitle && firstBlock && isBigTitleLine(line)) {
                addBigTitle(ctx, root, line);
                firstBlock = false;
                i++;
                continue;
            }

            // 4. Markdown # 标题：一/二级 -> H1，三级 -> H2，四级及以下 -> H3
            int hashes = countLeadingHashes(line);
            if (hashes > 0 && hashes < line.length() && line.charAt(hashes) == ' ') {
                String title = line.substring(hashes + 1).trim().replaceAll("\\s+#+\\s*$", "");
                if (!title.isEmpty()) {
                    int level = hashes <= 2 ? 1 : (hashes == 3 ? 2 : 3);
                    addHeading(ctx, root, title, level, firstBlock);
                    firstBlock = false;
                    i++;
                    continue;
                }
            }

            // 5. 【章节标题】按一级标题处理
            if (BRACKET_HEADING.matcher(line).matches()) {
                addHeading(ctx, root, line, 1, firstBlock);
                firstBlock = false;
                i++;
                continue;
            }

            // 6. 整行加粗的短标题（兼容旧模板输出）按二级标题处理
            Matcher bold = WHOLE_BOLD.matcher(line);
            if (bold.matches()) {
                String inner = bold.group(1).trim();
                if (inner.length() <= 30 && !inner.endsWith("。") && !inner.endsWith("，")
                        && !inner.endsWith("；") && !inner.endsWith(";")) {
                    int level = inner.matches("^[一二三四五六七八九十]+、.*") ? 1 : 2;
                    addHeading(ctx, root, line, level, firstBlock);
                    firstBlock = false;
                    i++;
                    continue;
                }
            }

            // 7. 引用块
            if (line.startsWith(">")) {
                addQuote(ctx, root, line.substring(1).trim(), firstBlock);
                firstBlock = false;
                i++;
                continue;
            }

            // 8. 无序列表（按原始缩进支持二级/三级）
            if (isUnorderedList(line)) {
                String content = line.substring(2).trim();
                if (!content.isEmpty()) {
                    int depth = indentDepth(rawLine);
                    addBullet(ctx, root, bulletMarker(depth), content, depth, firstBlock);
                    firstBlock = false;
                    i++;
                    continue;
                }
            }

            // 9. 有序列表
            Matcher ordered = ORDERED_LIST.matcher(line);
            if (ordered.matches()) {
                int depth = indentDepth(rawLine);
                addBullet(ctx, root, ordered.group(1) + ".", ordered.group(2).trim(), depth, firstBlock);
                firstBlock = false;
                i++;
                continue;
            }

            // 10. 普通段落
            addParagraph(ctx, root, line, firstBlock);
            firstBlock = false;
            i++;
        }
    }

    private static boolean isBigTitleLine(String line) {
        if (line.length() > 40) {
            return false;
        }
        if (line.startsWith("#") || line.startsWith(">") || line.startsWith("|")
                || line.startsWith("```")) {
            return false;
        }
        if (isUnorderedList(line) || ORDERED_LIST.matcher(line).matches()) {
            return false;
        }
        return true;
    }

    private static boolean isUnorderedList(String line) {
        return line.startsWith("- ") || line.startsWith("* ") || line.startsWith("+ ")
                || line.startsWith("· ") || line.startsWith("• ");
    }

    private static int countLeadingHashes(String line) {
        int count = 0;
        while (count < line.length() && line.charAt(count) == '#') {
            count++;
        }
        return count;
    }

    private static int indentDepth(String rawLine) {
        int spaces = 0;
        for (int i = 0; i < rawLine.length(); i++) {
            char ch = rawLine.charAt(i);
            if (ch == ' ') {
                spaces++;
            } else if (ch == '\t') {
                spaces += 2;
            } else {
                break;
            }
        }
        if (spaces >= 4) {
            return 2;
        }
        return spaces >= 2 ? 1 : 0;
    }

    private static String bulletMarker(int depth) {
        if (depth == 1) {
            return "◦";
        }
        if (depth >= 2) {
            return "▪";
        }
        return "•";
    }

    private static void addBigTitle(Context ctx, LinearLayout root, String title) {
        TextView tv = new TextView(ctx);
        tv.setText(applyInline(title));
        tv.setTextSize(21f);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary));
        tv.setGravity(Gravity.CENTER);
        tv.setLineSpacing(dp(ctx, 4), 1.15f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(ctx, 2);
        lp.bottomMargin = dp(ctx, 8);
        root.addView(tv, lp);

        View underline = new View(ctx);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(ContextCompat.getColor(ctx, R.color.primary));
        shape.setCornerRadius(dp(ctx, 2));
        underline.setBackground(shape);
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(dp(ctx, 48), dp(ctx, 3));
        ulp.gravity = Gravity.CENTER_HORIZONTAL;
        ulp.bottomMargin = dp(ctx, 18);
        root.addView(underline, ulp);
    }

    private static void addHeading(Context ctx, LinearLayout root, String rawTitle,
                                   int level, boolean firstBlock) {
        TextView tv = new TextView(ctx);
        tv.setText(applyInline(rawTitle));
        tv.setTypeface(null, Typeface.BOLD);
        tv.setLineSpacing(dp(ctx, 3), 1.15f);

        int top;
        int bottom;
        if (level == 1) {
            tv.setTextSize(18f);
            tv.setTextColor(ContextCompat.getColor(ctx, R.color.primary_dark));
            top = firstBlock ? dp(ctx, 2) : dp(ctx, 22);
            bottom = dp(ctx, 7);
        } else if (level == 2) {
            tv.setTextSize(16f);
            tv.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary));
            top = firstBlock ? dp(ctx, 2) : dp(ctx, 17);
            bottom = dp(ctx, 6);
        } else {
            tv.setTextSize(15f);
            tv.setTextColor(ContextCompat.getColor(ctx, R.color.md_h3));
            top = firstBlock ? dp(ctx, 2) : dp(ctx, 13);
            bottom = dp(ctx, 4);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = top;
        lp.bottomMargin = bottom;
        root.addView(tv, lp);

        // Word 式一级标题下方细分隔线，增强章节板块感
        if (level == 1) {
            View rule = new View(ctx);
            rule.setBackgroundColor(ContextCompat.getColor(ctx, R.color.md_heading_rule));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 1));
            rlp.bottomMargin = dp(ctx, 12);
            root.addView(rule, rlp);
        }
    }

    private static void addRule(Context ctx, LinearLayout root) {
        View rule = new View(ctx);
        rule.setBackgroundColor(ContextCompat.getColor(ctx, R.color.divider));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 1));
        lp.topMargin = dp(ctx, 12);
        lp.bottomMargin = dp(ctx, 12);
        root.addView(rule, lp);
    }

    private static void addQuote(Context ctx, LinearLayout root, String text, boolean firstBlock) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setBackgroundResource(R.drawable.bg_ask_hint);
        box.setPadding(dp(ctx, 10), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10));

        View bar = new View(ctx);
        GradientDrawable barShape = new GradientDrawable();
        barShape.setColor(ContextCompat.getColor(ctx, R.color.primary));
        barShape.setCornerRadius(dp(ctx, 2));
        bar.setBackground(barShape);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(dp(ctx, 3),
                ViewGroup.LayoutParams.MATCH_PARENT);
        barLp.rightMargin = dp(ctx, 10);
        box.addView(bar, barLp);

        TextView tv = new TextView(ctx);
        tv.setText(applyInline(text));
        tv.setTextSize(14.5f);
        tv.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary));
        tv.setLineSpacing(dp(ctx, 4), 1.25f);
        box.addView(tv, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = firstBlock ? dp(ctx, 6) : dp(ctx, 10);
        lp.bottomMargin = dp(ctx, 10);
        root.addView(box, lp);
    }

    private static void addBullet(Context ctx, LinearLayout root, String marker, String text,
                                  int depth, boolean firstBlock) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.TOP);

        TextView markerView = new TextView(ctx);
        markerView.setText(marker);
        markerView.setTextSize(15f);
        markerView.setTypeface(null, Typeface.BOLD);
        markerView.setTextColor(ContextCompat.getColor(ctx,
                depth == 0 ? R.color.primary : R.color.text_secondary));
        markerView.setLineSpacing(dp(ctx, 4), 1.25f);
        markerView.setGravity(Gravity.TOP);
        LinearLayout.LayoutParams markerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        markerLp.rightMargin = dp(ctx, 7);
        row.addView(markerView, markerLp);

        TextView body = new TextView(ctx);
        body.setText(applyInline(text));
        body.setTextSize(15f);
        body.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary));
        body.setLineSpacing(dp(ctx, 4), 1.25f);
        row.addView(body, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(ctx, 2 + depth * 16);
        lp.topMargin = firstBlock ? dp(ctx, 4) : dp(ctx, 7);
        root.addView(row, lp);
    }

    private static void addParagraph(Context ctx, LinearLayout root, String text, boolean firstBlock) {
        TextView tv = new TextView(ctx);
        tv.setText(applyInline(text));
        tv.setTextSize(15f);
        tv.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary));
        tv.setLineSpacing(dp(ctx, 4), 1.25f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = firstBlock ? dp(ctx, 4) : dp(ctx, 9);
        lp.bottomMargin = dp(ctx, 1);
        root.addView(tv, lp);
    }

    private static void addTable(Context ctx, LinearLayout root, MarkdownTable data) {
        int cols = data.columns;
        int padH = dp(ctx, 16);
        float scaledDensity = ctx.getResources().getDisplayMetrics().scaledDensity;
        // 一个"显示单位"约 6.8sp：中文按 2 个单位、英文数字按 1 个单位估算
        int unitPx = Math.round(6.8f * scaledDensity);
        int[] minWidths = new int[cols];
        int[] demands = new int[cols];
        for (int c = 0; c < cols; c++) {
            int headerUnits = Math.max(1, displayWidth(data.header[c]));
            int maxDataUnits = headerUnits;
            for (String[] row : data.rows) {
                maxDataUnits = Math.max(maxDataUnits, displayWidth(row[c]));
            }
            // 至少保证表头单行显示不折字
            minWidths[c] = headerUnits * unitPx + padH + dp(ctx, 2);
            demands[c] = Math.max(0, maxDataUnits - headerUnits) * unitPx;
        }

        TableLayout table = new TableLayout(ctx);
        table.setOrientation(LinearLayout.VERTICAL);
        table.setShrinkAllColumns(false);
        table.setStretchAllColumns(false);

        int[] fixedWidths = null;
        if (cols > 4) {
            fixedWidths = new int[cols];
            for (int c = 0; c < cols; c++) {
                fixedWidths[c] = Math.max(minWidths[c],
                        Math.min(dp(ctx, 180), minWidths[c] + demands[c] / 2));
            }
        }

        addTableRow(ctx, table, data.header, data.alignments, fixedWidths, true, 0);
        for (int r = 0; r < data.rows.size(); r++) {
            addTableRow(ctx, table, data.rows.get(r), data.alignments, fixedWidths, false, r);
        }

        View tableOut;
        if (cols > 4) {
            HorizontalScrollView scroll = new HorizontalScrollView(ctx);
            scroll.setHorizontalScrollBarEnabled(false);
            scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
            scroll.addView(table, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            tableOut = scroll;
        } else {
            // 等表格拿到实际宽度后，按内容分配列宽：短列不折字，长文本列占剩余空间
            table.setVisibility(View.INVISIBLE);
            final int[] mins = minWidths;
            final int[] dem = demands;
            table.getViewTreeObserver().addOnGlobalLayoutListener(
                    new ViewTreeObserver.OnGlobalLayoutListener() {
                        @Override
                        public void onGlobalLayout() {
                            int width = table.getWidth();
                            if (width <= 0) {
                                return;
                            }
                            table.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                            applyFitWidths(ctx, table, computeFitWidths(ctx, mins, dem, width));
                            table.requestLayout();
                            table.post(new Runnable() {
                                @Override
                                public void run() {
                                    table.setVisibility(View.VISIBLE);
                                }
                            });
                        }
                    });
            tableOut = table;
        }

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(ctx, 10);
        lp.bottomMargin = dp(ctx, 12);
        root.addView(tableOut, lp);
    }

    private static int[] computeFitWidths(Context ctx, int[] mins, int[] demands, int available) {
        int cols = mins.length;
        int[] widths = new int[cols];
        int sumMin = 0;
        int sumDemand = 0;
        for (int c = 0; c < cols; c++) {
            sumMin += mins[c];
            sumDemand += demands[c];
        }
        if (sumMin >= available) {
            // 屏幕太窄时按最小宽度等比收缩，必要时表头允许换行
            int used = 0;
            for (int c = 0; c < cols; c++) {
                widths[c] = Math.max(dp(ctx, 36),
                        (int) Math.floor((long) available * mins[c] / sumMin));
                used += widths[c];
            }
            widths[cols - 1] = Math.max(dp(ctx, 36), widths[cols - 1] + (available - used));
            return widths;
        }
        for (int c = 0; c < cols; c++) {
            widths[c] = mins[c];
        }
        int extra = available - sumMin;
        if (sumDemand > 0) {
            int given = 0;
            int biggest = 0;
            for (int c = 0; c < cols; c++) {
                if (demands[c] > 0) {
                    int add = (int) ((long) extra * demands[c] / sumDemand);
                    widths[c] += add;
                    given += add;
                    if (demands[c] > demands[biggest]) {
                        biggest = c;
                    }
                }
            }
            widths[biggest] += extra - given;
        } else {
            for (int c = 0; c < cols; c++) {
                widths[c] += extra / cols;
            }
            widths[cols - 1] += extra % cols;
        }
        return widths;
    }

    private static void applyFitWidths(Context ctx, TableLayout table, int[] widths) {
        for (int r = 0; r < table.getChildCount(); r++) {
            View child = table.getChildAt(r);
            if (!(child instanceof TableRow)) {
                continue;
            }
            TableRow row = (TableRow) child;
            for (int c = 0; c < row.getChildCount() && c < widths.length; c++) {
                View cell = row.getChildAt(c);
                ViewGroup.LayoutParams lp = cell.getLayoutParams();
                lp.width = widths[c];
                lp.height = TableRow.LayoutParams.MATCH_PARENT;
                cell.setLayoutParams(lp);
            }
        }
        table.requestLayout();
    }

    private static void addTableRow(Context ctx, TableLayout table, String[] cells,
                                    int[] alignments, int[] fixedWidths, boolean header, int rowIndex) {
        TableRow row = new TableRow(ctx);
        row.setBaselineAligned(false);
        row.setPadding(0, 0, 0, 0);

        for (int c = 0; c < cells.length; c++) {
            TextView cell = new TextView(ctx);
            cell.setText(applyInline(cells[c]));
            cell.setTextSize(13f);
            cell.setLineSpacing(dp(ctx, 2), 1.22f);
            cell.setPadding(dp(ctx, 8), dp(ctx, 7), dp(ctx, 8), dp(ctx, 8));
            if (header) {
                cell.setTypeface(null, Typeface.BOLD);
                cell.setTextColor(ContextCompat.getColor(ctx, R.color.primary_dark));
                cell.setGravity(Gravity.CENTER);
                cell.setBackgroundResource(R.drawable.bg_table_header_cell);
            } else {
                cell.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary));
                int gravity = Gravity.START;
                if (alignments[c] == MarkdownTable.ALIGN_CENTER) {
                    gravity = Gravity.CENTER;
                } else if (alignments[c] == MarkdownTable.ALIGN_RIGHT) {
                    gravity = Gravity.END;
                }
                cell.setGravity(gravity);
                cell.setBackgroundResource(rowIndex % 2 == 0
                        ? R.drawable.bg_table_cell : R.drawable.bg_table_cell_alt);
            }

            int width = fixedWidths != null ? fixedWidths[c] : 0;
            TableRow.LayoutParams lp =
                    new TableRow.LayoutParams(width, TableRow.LayoutParams.MATCH_PARENT);
            row.addView(cell, lp);
        }

        TableLayout.LayoutParams rowLp = new TableLayout.LayoutParams(
                TableLayout.LayoutParams.MATCH_PARENT, TableLayout.LayoutParams.WRAP_CONTENT);
        table.addView(row, rowLp);
    }

    private static int displayWidth(String text) {
        if (text == null) {
            return 0;
        }
        String plain = text.replace("<br>", "").replace("<br/>", "")
                .replace("**", "").replace("`", "");
        int width = 0;
        for (int i = 0; i < plain.length(); i++) {
            char ch = plain.charAt(i);
            width += ch >= 0x2E80 ? 2 : 1;
        }
        return width;
    }

    /** 处理行内 **加粗** 与 `代码`。 */
    public static CharSequence applyInline(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.replace("<br>", "\n").replace("<br/>", "\n")
                .replace("<br />", "\n");
        SpannableStringBuilder out = new SpannableStringBuilder();
        int i = 0;
        while (i < s.length()) {
            if (s.startsWith("**", i)) {
                int end = s.indexOf("**", i + 2);
                if (end > i + 2) {
                    int start = out.length();
                    out.append(s, i + 2, end);
                    out.setSpan(new StyleSpan(Typeface.BOLD), start, out.length(),
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    i = end + 2;
                    continue;
                }
            }
            if (s.charAt(i) == '`') {
                int end = s.indexOf('`', i + 1);
                if (end > i + 1) {
                    int start = out.length();
                    out.append(s, i + 1, end);
                    out.setSpan(new BackgroundColorSpan(0xFFE8F2FD), start, out.length(),
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    i = end + 1;
                    continue;
                }
            }
            out.append(s.charAt(i));
            i++;
        }
        return out;
    }

    private static int dp(Context ctx, float value) {
        return Math.round(value * ctx.getResources().getDisplayMetrics().density);
    }
}
