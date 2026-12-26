package com.classnote.app.ui.record;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 录音中实时滚动的波形条：左侧为已录音频的主色蓝竖条，右侧为浅蓝占位短线；
 * 手动“标重点”的时间点会在对应竖条下方绘制一个小三角。
 */
public class RecordingWaveView extends View {

    /** 一屏展示 12 秒波形（每 100ms 一根，约 120 根），超过后波形向左滚动。 */
    private static final long WINDOW_MS = 12_000L;
    private static final long SAMPLE_INTERVAL_MS = 100L;
    private static final int MAX_SAMPLES = 2000;

    private final List<float[]> samples = new ArrayList<>();
    private final List<Long> marks = new ArrayList<>();
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint markPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path markPath = new Path();

    private long elapsedMs;
    private float barWidth;
    private float usableWidth;

    public RecordingWaveView(Context context) {
        this(context, null);
    }

    public RecordingWaveView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        barPaint.setColor(0xFF5F9BDD);
        barPaint.setStyle(Paint.Style.STROKE);
        barPaint.setStrokeCap(Paint.Cap.ROUND);
        trackPaint.setColor(0xFFD6E5F4);
        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);
        markPaint.setColor(0xFF2F6591);
        markPaint.setStyle(Paint.Style.FILL);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        usableWidth = Math.max(1f, w - dp(4f) * 2f);
        float step = usableWidth / (WINDOW_MS / (float) SAMPLE_INTERVAL_MS);
        barWidth = Math.max(dp(1.3f), Math.min(dp(2.2f), step * 0.48f));
        barPaint.setStrokeWidth(barWidth);
        trackPaint.setStrokeWidth(Math.max(dp(1f), barWidth * 0.75f));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (usableWidth <= 0f) {
            return;
        }
        float left = dp(4f);
        float h = getHeight();
        float markArea = dp(14f);
        float centerY = (h - markArea) / 2f + dp(2f);
        float maxHalf = (h - markArea) / 2f - dp(5f);
        float minHalf = dp(1.4f);

        long windowStart = elapsedMs > WINDOW_MS ? elapsedMs - WINDOW_MS : 0L;
        long windowEnd = windowStart + WINDOW_MS;

        long tickAt = ((Math.max(windowStart, elapsedMs) / SAMPLE_INTERVAL_MS) + 1L) * SAMPLE_INTERVAL_MS;
        float placeholderHalf = dp(1.3f);
        for (; tickAt < windowEnd; tickAt += SAMPLE_INTERVAL_MS) {
            float x = left + (tickAt - windowStart) / (float) WINDOW_MS * usableWidth;
            if (x > left + usableWidth) {
                break;
            }
            canvas.drawLine(x, centerY - placeholderHalf, x, centerY + placeholderHalf, trackPaint);
        }

        for (int i = 0; i < samples.size(); i++) {
            float[] sample = samples.get(i);
            long time = (long) sample[0];
            if (time < windowStart || time > windowEnd) {
                continue;
            }
            float x = left + (time - windowStart) / (float) WINDOW_MS * usableWidth;
            float level = Math.max(0f, Math.min(1f, sample[1]));
            float half = minHalf + maxHalf * level;
            canvas.drawLine(x, centerY - half, x, centerY + half, barPaint);
        }

        float triHalfW = dp(4.2f);
        float triH = dp(6.2f);
        float triBottom = h - dp(1.5f);
        for (int i = 0; i < marks.size(); i++) {
            long time = marks.get(i);
            if (time < windowStart || time > windowEnd) {
                continue;
            }
            float x = left + (time - windowStart) / (float) WINDOW_MS * usableWidth;
            markPath.reset();
            markPath.moveTo(x, triBottom - triH);
            markPath.lineTo(x + triHalfW, triBottom);
            markPath.lineTo(x - triHalfW, triBottom);
            markPath.close();
            canvas.drawPath(markPath, markPaint);
        }
    }

    public void setSamples(List<float[]> data) {
        samples.clear();
        if (data != null) {
            List<float[]> valid = new ArrayList<>();
            for (float[] item : data) {
                if (item != null && item.length >= 2) {
                    valid.add(new float[]{item[0], item[1]});
                }
            }
            int from = Math.max(0, valid.size() - MAX_SAMPLES);
            for (int i = from; i < valid.size(); i++) {
                samples.add(valid.get(i));
            }
        }
        invalidate();
    }

    public void addSample(long timeMs, float ratio) {
        if (!samples.isEmpty() && timeMs <= (long) samples.get(samples.size() - 1)[0]) {
            return;
        }
        samples.add(new float[]{timeMs, Math.max(0f, Math.min(1f, ratio))});
        if (samples.size() > MAX_SAMPLES) {
            samples.remove(0);
        }
        invalidate();
    }

    public long getLastSampleMs() {
        if (samples.isEmpty()) {
            return 0L;
        }
        return (long) samples.get(samples.size() - 1)[0];
    }

    public void setElapsedMs(long ms) {
        if (elapsedMs == ms) {
            return;
        }
        elapsedMs = Math.max(0L, ms);
        invalidate();
    }

    public void addMark(long timeMs) {
        marks.add(timeMs);
        invalidate();
    }

    public void setMarks(List<Long> data) {
        marks.clear();
        if (data != null) {
            marks.addAll(data);
        }
        invalidate();
    }

    public void clear() {
        samples.clear();
        marks.clear();
        elapsedMs = 0L;
        invalidate();
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
