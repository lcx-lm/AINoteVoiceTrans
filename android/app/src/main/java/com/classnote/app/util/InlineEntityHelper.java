package com.classnote.app.util;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.ReplacementSpan;
import android.text.style.StyleSpan;

import com.classnote.app.R;

/** 用蓝色加粗或浅蓝胶囊替代「」引号来突出笔记集、场景等实体名称。 */
public final class InlineEntityHelper {

    private InlineEntityHelper() {
    }

    public static CharSequence highlight(CharSequence text, String entity,
                                         Context context, boolean chip) {
        if (TextUtils.isEmpty(text) || TextUtils.isEmpty(entity)) {
            return text;
        }
        return highlightAll(text, context, chip, entity);
    }

    public static CharSequence highlightAll(CharSequence text, Context context,
                                            boolean chip, String... entities) {
        if (TextUtils.isEmpty(text) || context == null || entities == null) {
            return text;
        }
        String source = text.toString();
        SpannableStringBuilder builder = new SpannableStringBuilder(text);
        boolean applied = false;
        for (String entity : entities) {
            if (TextUtils.isEmpty(entity)) {
                continue;
            }
            int index = source.indexOf(entity);
            while (index >= 0) {
                applySpan(builder, index, index + entity.length(), context, chip);
                applied = true;
                index = source.indexOf(entity, index + entity.length());
            }
        }
        return applied ? builder : text;
    }

    private static void applySpan(SpannableStringBuilder builder, int start, int end,
                                  Context context, boolean chip) {
        int textColor = context.getColor(R.color.primary_dark);
        if (chip) {
            int bgColor = context.getColor(R.color.primary_soft);
            float density = context.getResources().getDisplayMetrics().density;
            builder.setSpan(new PillSpan(bgColor, textColor,
                            Math.round(8 * density), Math.round(2 * density)),
                    start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        } else {
            builder.setSpan(new ForegroundColorSpan(textColor),
                    start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            builder.setSpan(new StyleSpan(Typeface.BOLD),
                    start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    private static final class PillSpan extends ReplacementSpan {
        private final int bgColor;
        private final int textColor;
        private final int paddingH;
        private final int paddingV;

        PillSpan(int bgColor, int textColor, int paddingH, int paddingV) {
            this.bgColor = bgColor;
            this.textColor = textColor;
            this.paddingH = paddingH;
            this.paddingV = paddingV;
        }

        @Override
        public int getSize(Paint paint, CharSequence text, int start, int end,
                           Paint.FontMetricsInt fm) {
            if (fm != null) {
                fm.ascent -= paddingV;
                fm.descent += paddingV;
            }
            return Math.round(paint.measureText(text, start, end)) + paddingH * 2;
        }

        @Override
        public void draw(Canvas canvas, CharSequence text, int start, int end,
                         float x, int top, int y, int bottom, Paint paint) {
            float textWidth = paint.measureText(text, start, end);
            Paint.FontMetricsInt fm = paint.getFontMetricsInt();
            float bgLeft = x;
            float bgRight = x + textWidth + paddingH * 2;
            float bgTop = y + fm.ascent - paddingV;
            float bgBottom = y + fm.descent + paddingV;
            float radius = (bgBottom - bgTop) / 2f;

            Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            bgPaint.setColor(bgColor);
            bgPaint.setStyle(Paint.Style.FILL);
            canvas.drawRoundRect(bgLeft, bgTop, bgRight, bgBottom, radius, radius, bgPaint);

            Paint textPaint = new Paint(paint);
            textPaint.setColor(textColor);
            textPaint.setFakeBoldText(true);
            canvas.drawText(text, start, end, x + paddingH, y, textPaint);
        }
    }
}
