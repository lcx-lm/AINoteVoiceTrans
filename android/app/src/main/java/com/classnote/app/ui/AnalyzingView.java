package com.classnote.app.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * AI 分析中的动态图形：外圈旋转弧线 + 轨道圆点 + 中心蓝底白色声波柱。
 */
public class AnalyzingView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcRect = new RectF();
    private ValueAnimator animator;
    private float phase;
    /** 中心圆盘渐变：按尺寸缓存，避免 onDraw 每帧 new（DrawAllocation）。 */
    private LinearGradient centerGradient;
    private float centerGradientRadius;

    public AnalyzingView(Context context) {
        super(context);
        init();
    }

    public AnalyzingView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public AnalyzingView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        setWillNotDraw(false);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startAnimation();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        stopAnimation();
    }

    private void startAnimation() {
        if (animator != null) {
            return;
        }
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(1800L);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(a -> {
            phase = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    private void stopAnimation() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE) {
            startAnimation();
        } else {
            stopAnimation();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) {
            return;
        }
        float cx = w / 2f;
        float cy = h / 2f;
        float r = Math.min(w, h) / 2f;

        //步骤1：浅蓝柔光底环
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFE7F1FC);
        canvas.drawCircle(cx, cy, r * 0.96f, paint);
        paint.setColor(0xFFDEEBFA);
        canvas.drawCircle(cx, cy, r * 0.78f, paint);

        //步骤2：外圈旋转弧线
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(r * 0.055f);
        paint.setColor(0xFFCDE0F6);
        canvas.drawCircle(cx, cy, r * 0.90f, paint);
        paint.setColor(0xFF5F9BDD);
        arcRect.set(cx - r * 0.90f, cy - r * 0.90f, cx + r * 0.90f, cy + r * 0.90f);
        float start = phase * 360f - 90f;
        canvas.drawArc(arcRect, start, 88f, false, paint);

        //步骤3：沿外圈运动的轨道圆点
        double orbit = Math.toRadians(start + 88f);
        float dotX = cx + (float) Math.cos(orbit) * r * 0.90f;
        float dotY = cy + (float) Math.sin(orbit) * r * 0.90f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF5F9BDD);
        canvas.drawCircle(dotX, dotY, r * 0.075f, paint);

        //步骤4：中心蓝色圆盘
        if (centerGradient == null || centerGradientRadius != r) {
            centerGradient = new LinearGradient(cx - r * 0.5f, cy - r * 0.5f,
                    cx + r * 0.5f, cy + r * 0.5f,
                    new int[]{0xFF7FB2E8, 0xFF5F9BDD}, null, Shader.TileMode.CLAMP);
            centerGradientRadius = r;
        }
        paint.setShader(centerGradient);
        canvas.drawCircle(cx, cy, r * 0.56f, paint);
        paint.setShader(null);

        //步骤5：圆盘内跳动的白色声波柱
        paint.setColor(0xFFFFFFFF);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(r * 0.085f);
        float gap = r * 0.22f;
        for (int i = -1; i <= 1; i++) {
            double angle = phase * Math.PI * 2.0 + (i + 1) * 1.1;
            float amplitude = 0.5f + 0.5f * (float) Math.abs(Math.sin(angle));
            float half = r * (0.12f + 0.22f * amplitude);
            float x = cx + i * gap;
            canvas.drawLine(x, cy - half, x, cy + half, paint);
        }
    }
}
