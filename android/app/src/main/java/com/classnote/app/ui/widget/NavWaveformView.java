package com.classnote.app.ui.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

/**
 * 首页底部录音入口的录音中图标：5 根白色线条，高度跟随最近几次真实录音响度变化。
 */
public class NavWaveformView extends View {

    private static final int BAR_COUNT = 5;
    private static final float MIN_SCALE = 0.18f;

    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] history = new float[BAR_COUNT];
    private final float[] current = new float[BAR_COUNT];
    private final float[] target = new float[BAR_COUNT];

    public NavWaveformView(Context context) {
        super(context);
        init();
    }

    public NavWaveformView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public NavWaveformView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        barPaint.setColor(0xFFFFFFFF);
        barPaint.setStrokeCap(Paint.Cap.ROUND);
        barPaint.setStrokeWidth(dp(2.2f));
    }

    /** 推入一帧真实响度（0~1），最近 5 帧分别作为 5 根线条的高度来源。 */
    public void pushLevel(float level) {
        float value = Math.max(0f, Math.min(1f, level));
        System.arraycopy(history, 1, history, 0, BAR_COUNT - 1);
        history[BAR_COUNT - 1] = value;
        for (int i = 0; i < BAR_COUNT; i++) {
            target[i] = MIN_SCALE + (1f - MIN_SCALE) * history[i];
        }
        invalidate();
    }

    /** 清空历史，回到最短线条。 */
    public void reset() {
        for (int i = 0; i < BAR_COUNT; i++) {
            history[i] = 0f;
            current[i] = 0f;
            target[i] = MIN_SCALE;
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) {
            return;
        }
        float gap = dp(2.2f);
        float totalWidth = BAR_COUNT * barPaint.getStrokeWidth() + (BAR_COUNT - 1) * gap;
        float startX = (w - totalWidth) / 2f + barPaint.getStrokeWidth() / 2f;
        float step = barPaint.getStrokeWidth() + gap;
        float maxHalf = dp(10f);
        float minHalf = dp(2f);
        float centerY = h / 2f;
        boolean animating = false;
        for (int i = 0; i < BAR_COUNT; i++) {
            current[i] += (target[i] - current[i]) * 0.5f;
            if (Math.abs(target[i] - current[i]) > 0.01f) {
                animating = true;
            }
            float half = minHalf + (maxHalf - minHalf) * Math.max(0f, Math.min(1f, current[i]));
            float x = startX + step * i;
            canvas.drawLine(x, centerY - half, x, centerY + half, barPaint);
        }
        if (animating) {
            postInvalidateOnAnimation();
        }
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
