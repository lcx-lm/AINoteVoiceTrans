package com.classnote.app.ui.record;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.Nullable;

/**
 * 录音结果页波形条：白色圆角卡片内浅天蓝竖条，已播放部分颜色更深，支持点击查看进度。
 */
public class ResultAudioWaveView extends View {

    public interface OnSeekListener {
        void onSeekPreview(float ratio);

        void onSeekCommit(float ratio);
    }

    private static final int PLACEHOLDER_BARS = 93;
    private static final float PAD_H_DP = 2.6f;
    private static final float BOTTOM_EXTRA_DP = 4f;
    private static final int COLOR_BAR = 0xFFBEDBFA;
    private static final int COLOR_BAR_ACCENT = 0xFFBAD8FA;
    private static final int COLOR_BAR_PLAYED = 0xFF7FB3E6;
    private static final int COLOR_TRACK = 0xFFD3DFEC;
    private static final int COLOR_DOT = 0xFFFFFFFF;
    private static final int COLOR_SHADOW = 0xFF1E2A40;

    private final Paint cardPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint playheadPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF cardRect = new RectF();
    private final RectF tmpRect = new RectF();
    private LinearGradient shadowGradient;
    private float shadowGradientHeight;

    private float[] levels = new float[0];
    private long durationMs = 1L;
    private long progressMs;
    private boolean dragging;
    private float previewRatio;
    private OnSeekListener seekListener;

    public ResultAudioWaveView(Context context) {
        this(context, null);
    }

    public ResultAudioWaveView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        cardPaint.setColor(0xFFFFFFFF);
        cardPaint.setStyle(Paint.Style.FILL);
        shadowPaint.setColor(COLOR_SHADOW);
        shadowPaint.setStyle(Paint.Style.FILL);
        trackPaint.setColor(COLOR_TRACK);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);
        dotFillPaint.setColor(COLOR_DOT);
        dotFillPaint.setStyle(Paint.Style.FILL);
        dotShadowPaint.setColor(COLOR_SHADOW);
        dotShadowPaint.setStyle(Paint.Style.FILL);
        playheadPaint.setStyle(Paint.Style.STROKE);
        playheadPaint.setStrokeCap(Paint.Cap.ROUND);
    }

    public void setOnSeekListener(OnSeekListener listener) {
        this.seekListener = listener;
    }

    public void setDurationMs(long durationMs) {
        this.durationMs = Math.max(1L, durationMs);
        this.progressMs = Math.max(0L, Math.min(this.durationMs, this.progressMs));
        if (!dragging) {
            previewRatio = progressMs / (float) this.durationMs;
        }
        invalidate();
    }

    public void setProgressMs(long ms) {
        progressMs = Math.max(0L, Math.min(durationMs, ms));
        if (!dragging) {
            previewRatio = progressMs / (float) durationMs;
        }
        invalidate();
    }

    public boolean isDragging() {
        return dragging;
    }

    public void setLevels(float[] data) {
        if (data == null || data.length == 0) {
            levels = new float[0];
        } else {
            levels = new float[data.length];
            for (int i = 0; i < data.length; i++) {
                levels[i] = Math.max(0f, Math.min(1f, data[i]));
            }
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        float cardBottom = h - dp(BOTTOM_EXTRA_DP);
        float cardRadius = dp(3.5f);

        cardRect.set(0f, 0f, w, cardBottom);
        tmpRect.set(0f, cardBottom, w, h);
        if (shadowGradient == null || shadowGradientHeight != h) {
            shadowGradient = new LinearGradient(0f, cardBottom, 0f, h,
                    new int[]{
                            0x001E2A40, 0x071E2A40, 0x0A1E2A40, 0x051E2A40, 0x001E2A40
                    },
                    new float[]{0f, 0.25f, 0.62f, 0.85f, 1f}, Shader.TileMode.CLAMP);
            shadowGradientHeight = h;
        }
        shadowPaint.setShader(shadowGradient);
        canvas.drawRoundRect(tmpRect, cardRadius, cardRadius, shadowPaint);
        shadowPaint.setShader(null);
        canvas.drawRoundRect(cardRect, cardRadius, cardRadius, cardPaint);

        float padH = dp(PAD_H_DP);
        float usableW = w - padH * 2f;
        float waveTop = dp(1.9f);
        float waveBottom = cardBottom - dp(3.9f);
        float centerY = (waveTop + waveBottom) / 2f;
        float maxHalf = (waveBottom - waveTop) / 2f;
        float progressRatio = dragging
                ? previewRatio
                : (durationMs <= 0 ? 0f : progressMs / (float) durationMs);
        progressRatio = Math.max(0f, Math.min(1f, progressRatio));
        float headX = padH + usableW * progressRatio;

        boolean hasLevels = levels.length > 0;
        int count = hasLevels ? levels.length : PLACEHOLDER_BARS;
        float step = usableW / count;
        float barW = Math.max(dp(2f), step * 0.58f);
        float radius = barW / 2f;
        for (int i = 0; i < count; i++) {
            float cx = padH + step * i + step / 2f;
            if (i == 0) {
                float accentW = Math.min(step * 0.93f, dp(4.2f));
                float accentR = accentW / 2f;
                barPaint.setColor(cx <= headX ? COLOR_BAR_PLAYED : COLOR_BAR_ACCENT);
                canvas.drawRoundRect(cx - accentW / 2f, dp(0.2f), cx + accentW / 2f,
                        cardBottom - dp(4.4f), accentR, accentR, barPaint);
                continue;
            }
            float value = hasLevels ? levels[i] : placeholder(i);
            float half = Math.max(dp(1.6f), maxHalf * value);
            boolean played = cx <= headX;
            barPaint.setColor(played ? COLOR_BAR_PLAYED : COLOR_BAR);
            canvas.drawRoundRect(cx - radius, centerY - half, cx + radius, centerY + half,
                    radius, radius, barPaint);
        }

        //进度光标：随播放进度在波形上滑动的竖线，清楚显示当前播放位置
        playheadPaint.setStrokeWidth(dp(3.2f));
        playheadPaint.setColor(0xE6FFFFFF);
        canvas.drawLine(headX, waveTop + dp(0.4f), headX, waveBottom - dp(0.4f), playheadPaint);
        playheadPaint.setStrokeWidth(dp(1.6f));
        playheadPaint.setColor(0xFF4C8FDD);
        canvas.drawLine(headX, waveTop + dp(0.4f), headX, waveBottom - dp(0.4f), playheadPaint);

        float trackY = cardBottom - dp(1.2f);
        float dotInset = dp(3.6f);
        float dotR = dp(3.2f);
        trackPaint.setStrokeWidth(dp(1.6f));
        canvas.drawLine(dotInset, trackY, w - dotInset, trackY, trackPaint);

        float[] dotCenters = {dotInset, w / 2f, w - dotInset};
        float[] dotRatios = {0f, 0.5f, 1f};
        for (int i = 0; i < dotCenters.length; i++) {
            dotShadowPaint.setColor((0x16 << 24) | (COLOR_SHADOW & 0x00FFFFFF));
            canvas.drawCircle(dotCenters[i], trackY + dp(1.0f), dotR + dp(0.5f), dotShadowPaint);
            dotFillPaint.setColor(progressRatio > 0f && dotRatios[i] <= progressRatio ? COLOR_BAR_PLAYED : COLOR_DOT);
            canvas.drawCircle(dotCenters[i], trackY, dotR, dotFillPaint);
        }

        //底部轨道上的移动滑块：像播放进度一样从左滑到右
        float thumbX = dotInset + (w - dotInset * 2f) * progressRatio;
        dotShadowPaint.setColor((0x26 << 24) | (COLOR_SHADOW & 0x00FFFFFF));
        canvas.drawCircle(thumbX, trackY + dp(1.0f), dotR + dp(1.5f), dotShadowPaint);
        dotFillPaint.setColor(COLOR_DOT);
        canvas.drawCircle(thumbX, trackY, dotR + dp(1.1f), dotFillPaint);
        dotFillPaint.setColor(COLOR_BAR_PLAYED);
        canvas.drawCircle(thumbX, trackY, dotR * 0.78f, dotFillPaint);
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                if (getWidth() <= 0) {
                    return false;
                }
                dragging = true;
                previewRatio = ratioForX(event.getX());
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                invalidate();
                if (seekListener != null) {
                    seekListener.onSeekPreview(previewRatio);
                }
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (!dragging) {
                    return true;
                }
                float ratio = ratioForX(event.getX());
                if (ratio != previewRatio) {
                    previewRatio = ratio;
                    invalidate();
                    if (seekListener != null) {
                        seekListener.onSeekPreview(previewRatio);
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                if (!dragging) {
                    return true;
                }
                float ratio = ratioForX(event.getX());
                previewRatio = ratio;
                dragging = false;
                progressMs = Math.max(0L, Math.min(durationMs, Math.round(durationMs * ratio)));
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(false);
                }
                performClick();
                invalidate();
                if (seekListener != null) {
                    seekListener.onSeekCommit(ratio);
                }
                return true;
            }
            case MotionEvent.ACTION_CANCEL: {
                if (!dragging) {
                    return true;
                }
                dragging = false;
                previewRatio = durationMs <= 0 ? 0f : progressMs / (float) durationMs;
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(false);
                }
                invalidate();
                if (seekListener != null) {
                    seekListener.onSeekPreview(previewRatio);
                }
                return true;
            }
            default:
                return super.onTouchEvent(event);
        }
    }

    private float ratioForX(float x) {
        float usableW = getWidth() - dp(PAD_H_DP) * 2f;
        if (usableW <= 0f) {
            return 0f;
        }
        float ratio = (x - dp(PAD_H_DP)) / usableW;
        return Math.max(0f, Math.min(1f, ratio));
    }

    private float placeholder(int index) {
        if (index < 0 || index >= PLACEHOLDER_HEIGHTS.length) {
            return 0.1f;
        }
        return PLACEHOLDER_HEIGHTS[index];
    }

    private static final float[] PLACEHOLDER_HEIGHTS = {
            1.00f, 0.08f, 0.27f, 0.26f, 0.17f, 0.07f, 0.10f, 0.37f, 0.81f, 0.32f, 0.48f, 1.00f,
            0.68f, 0.66f, 0.93f, 0.57f, 0.31f, 0.53f, 0.52f, 0.31f, 0.10f, 0.24f, 0.36f, 0.30f,
            0.32f, 0.19f, 0.02f, 0.07f, 0.04f, 0.02f, 0.47f, 0.02f, 0.90f, 0.58f, 0.02f, 0.02f,
            0.02f, 0.02f, 0.06f, 0.02f, 0.02f, 0.10f, 0.02f, 0.02f, 0.25f, 0.02f, 0.02f, 0.46f,
            0.02f, 0.02f, 0.02f, 0.02f, 0.02f, 0.02f, 0.02f, 0.02f, 0.02f, 0.06f, 0.02f, 0.02f,
            0.02f, 0.12f, 0.46f, 0.43f, 0.44f, 0.02f, 0.61f, 0.06f, 0.38f, 0.06f, 0.75f, 0.75f,
            0.06f, 0.37f, 0.25f, 0.14f, 0.18f, 0.34f, 0.27f, 0.22f, 0.15f, 0.09f, 0.17f, 0.20f,
            0.79f, 0.86f, 1.00f, 0.34f, 0.49f, 0.84f, 0.08f, 0.61f, 0.62f
    };

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
