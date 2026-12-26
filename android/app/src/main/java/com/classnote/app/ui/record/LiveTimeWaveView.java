package com.classnote.app.ui.record;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

/**
 * 实时转写底部时间行两侧的波形分隔线：固定高度的低矮声波，录音中轻微起伏。
 */
public class LiveTimeWaveView extends View {

    private static final float[] PATTERN = {
            0.35f, 0.35f, 0.55f, 0.35f, 0.2f, 0.35f, 0.65f, 0.55f,
            0.35f, 0.25f, 0.35f, 0.5f, 0.35f, 0.75f, 0.55f, 0.35f,
            0.45f, 0.35f, 0.65f, 0.35f, 0.55f, 0.25f, 0.35f, 0.5f
    };
    private static final float WAVE_SPEED = 2.4f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float phase = 0f;
    private boolean animating = false;
    private boolean running = false;

    public LiveTimeWaveView(Context context) {
        super(context);
        init();
    }

    public LiveTimeWaveView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public LiveTimeWaveView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        paint.setColor(0xFFC9DCEC);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(dp(1.6f));
    }

    public void setRunning(boolean running) {
        if (this.running == running) {
            return;
        }
        this.running = running;
        if (running) {
            startAnimating();
        } else {
            stopAnimating();
        }
        invalidate();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startAnimating();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopAnimating();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE) {
            startAnimating();
        } else {
            stopAnimating();
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE) {
            startAnimating();
        } else {
            stopAnimating();
        }
    }

    private void startAnimating() {
        if (animating || !running || !isAttachedToWindow()) {
            return;
        }
        animating = true;
        postInvalidateOnAnimation();
    }

    private void stopAnimating() {
        animating = false;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) {
            return;
        }
        float centerY = h / 2f;
        float maxHalf = Math.max(dp(1.2f), h / 2f - dp(1f));
        float gap = dp(2f);
        float step = paint.getStrokeWidth() + gap;
        int count = Math.max(1, (int) Math.floor(w / step));
        float startX = (w - (count - 1) * step - paint.getStrokeWidth()) / 2f
                + paint.getStrokeWidth() / 2f;
        for (int i = 0; i < count; i++) {
            float base = PATTERN[i % PATTERN.length];
            float sway = 0.18f * (float) Math.sin(phase + i * 0.72f)
                    + 0.10f * (float) Math.sin(phase * 0.6f + i * 1.31f + 1.7f);
            float ratio = Math.max(0.06f, Math.min(1f, base + sway));
            float half = maxHalf * ratio;
            float x = startX + i * step;
            canvas.drawLine(x, centerY - half, x, centerY + half, paint);
        }
        if (animating && running) {
            phase += 0.12f * WAVE_SPEED;
            if (phase > 6.2831855f) {
                phase -= 6.2831855f;
            }
            postInvalidateOnAnimation();
        }
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
