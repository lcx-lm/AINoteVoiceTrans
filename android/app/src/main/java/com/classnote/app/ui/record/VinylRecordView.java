package com.classnote.app.ui.record;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/**
 * 黑胶唱片 + 唱针组件：中心深灰黑胶唱片、外圈银灰托盘、浅蓝圆形标签；
 * 右上方白色唱臂。播放时唱片旋转、唱针摆动；暂停/结束时停止。
 */
public class VinylRecordView extends View {

    private static final float SPIN_DEGREE_PER_SECOND = 36f;
    private static final float ARM_REST_SWING = 50f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path armPath = new Path();
    private Bitmap glossBitmap;

    private float cx;
    private float cy;
    private float trayRadius;
    private float vinylRadius;
    private float labelRadius;
    private float pivotX;
    private float pivotY;
    private float armReachX;
    private float armReachY;

    private float discAngle;
    private boolean playing;
    private long lastFrameNanos;
    private float armAngle = ARM_REST_SWING;
    private ValueAnimator armAnimator;

    private final Runnable spinRunnable = new Runnable() {
        @Override
        public void run() {
            if (!playing) {
                return;
            }
            long now = System.nanoTime();
            if (lastFrameNanos != 0L) {
                float dt = (now - lastFrameNanos) / 1_000_000_000f;
                discAngle = (discAngle + dt * SPIN_DEGREE_PER_SECOND) % 360f;
            }
            lastFrameNanos = now;
            invalidate();
            postOnAnimation(this);
        }
    };

    public VinylRecordView(Context context) {
        super(context);
        init();
    }

    public VinylRecordView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public VinylRecordView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        setWillNotDraw(false);
    }

    public void setPlaying(boolean value) {
        if (playing == value) {
            return;
        }
        playing = value;
        lastFrameNanos = 0L;
        removeCallbacks(spinRunnable);
        if (playing) {
            postOnAnimation(spinRunnable);
        }
        animateArm(playing ? 0f : ARM_REST_SWING);
    }

    private void animateArm(float target) {
        if (armAnimator != null) {
            armAnimator.cancel();
        }
        armAnimator = ValueAnimator.ofFloat(armAngle, target);
        armAnimator.setDuration(360L);
        armAnimator.setInterpolator(new DecelerateInterpolator());
        armAnimator.addUpdateListener(animator -> {
            armAngle = (float) animator.getAnimatedValue();
            invalidate();
        });
        armAnimator.start();
    }

    public boolean isPlaying() {
        return playing;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        cx = w * 0.50f + dp(1.2f);
        trayRadius = Math.min(w * 0.44f, h * 0.38f);
        cy = h - trayRadius - dp(10f);
        vinylRadius = trayRadius * 0.922f;
        labelRadius = vinylRadius * 0.4264f;
        pivotX = cx;
        pivotY = cy - vinylRadius * 1.34f;
        armReachX = vinylRadius * 0.15f;
        armReachY = vinylRadius * 0.80f;
        armAngle = playing ? 0f : ARM_REST_SWING;
        buildGlossBitmap(w, h);
    }

    private void buildGlossBitmap(int w, int h) {
        if (w <= 0 || h <= 0 || glossBitmap != null) {
            return;
        }
        float d = vinylRadius;
        if (d <= 0f) {
            return;
        }
        float[] hPos = {0f, 0.06f, 0.10f, 0.14f, 0.20f, 0.26f, 0.32f, 0.40f, 0.50f,
                0.60f, 0.68f, 0.74f, 0.80f, 0.86f, 0.90f, 0.94f, 1f};
        float[] hVal = {10, 17, 29, 41, 57, 72, 79, 85, 88, 85, 80, 69, 53, 37, 27, 16, 10};
        float[] vPos = {-1f, -0.9f, 0.36f, 0.6f, 0.8f, 0.9f, 0.98f, 1f};
        float[] vVal = {0.882f, 1f, 1f, 1.053f, 1.211f, 1.277f, 1.352f, 1.36f};
        float holeR = (labelRadius + dp(2.4f)) / d;
        glossBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        int[] pixels = new int[w * h];
        for (int y = 0; y < h; y++) {
            float t = (y - cy) / d;
            if (t < -1f || t > 1f) {
                continue;
            }
            float f = interp(vPos, vVal, t);
            for (int x = 0; x < w; x++) {
                float dx = (x - cx) / d;
                float rr = (float) Math.sqrt(dx * dx + t * t);
                if (rr >= 1.005f || rr < holeR) {
                    continue;
                }
                float hp = interp(hPos, hVal, (dx + 1f) * 0.5f) / 255f;
                float cover = rr <= 0.99f ? 1f : (1.005f - rr) / 0.015f;
                float a = hp * f * cover;
                if (a <= 0.002f) {
                    continue;
                }
                if (a > 1f) {
                    a = 1f;
                }
                int A = Math.round(255f * a);
                pixels[y * w + x] = (A << 24) | 0x00F6EBFF;
            }
        }
        glossBitmap.setPixels(pixels, 0, w, 0, 0, w, h);
    }

    private static float interp(float[] xs, float[] ys, float v) {
        if (v <= xs[0]) {
            return ys[0];
        }
        for (int i = 1; i < xs.length; i++) {
            if (v <= xs[i]) {
                float k = (v - xs[i - 1]) / (xs[i] - xs[i - 1]);
                return ys[i - 1] + (ys[i] - ys[i - 1]) * k;
            }
        }
        return ys[ys.length - 1];
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (vinylRadius <= 0f) {
            return;
        }
        drawShadow(canvas);
        drawTray(canvas);
        canvas.save();
        canvas.rotate(discAngle, cx, cy);
        drawVinyl(canvas);
        drawGloss(canvas);
        canvas.restore();
        drawTonearm(canvas);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(spinRunnable);
        if (armAnimator != null) {
            armAnimator.cancel();
            armAnimator = null;
        }
    }

    private void drawShadow(Canvas canvas) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x14000000);
        canvas.drawCircle(cx, cy + dp(5f), trayRadius, paint);
        paint.setColor(0x0D000000);
        canvas.drawCircle(cx, cy + dp(9f), trayRadius + dp(1f), paint);
    }

    private void drawTray(Canvas canvas) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF);
        paint.setShader(new LinearGradient(cx - trayRadius, 0f, cx + trayRadius, 0f,
                new int[]{0xFFDCE8F6, 0xFFE5EFFA, 0xFFDCE8F6},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, trayRadius, paint);
        paint.setShader(null);
    }

    private void drawVinyl(Canvas canvas) {
        float r = vinylRadius;
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        paint.setColor(0xFF1A1A1D);
        canvas.drawCircle(cx, cy, r, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2.2f));
        paint.setColor(0xFF23282F);
        canvas.drawCircle(cx, cy, labelRadius + dp(1.1f), paint);

        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new LinearGradient(0f, cy - labelRadius, 0f, cy + labelRadius,
                new int[]{0xFFB3D3FB, 0xFFB8D7FC},
                new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, labelRadius, paint);
        paint.setShader(null);

        paint.setStyle(Paint.Style.STROKE);
        float glowRegion = labelRadius * 0.13f;
        int glowRings = 8;
        for (int i = 0; i < glowRings; i++) {
            float t = (i + 0.5f) / glowRings;
            float rr = labelRadius - glowRegion + glowRegion * t;
            int alpha = Math.round(0xD8 * (float) Math.pow(t, 2.6f));
            paint.setStrokeWidth(glowRegion / glowRings * 1.6f);
            paint.setColor((alpha << 24) | 0x00E4F4FF);
            canvas.drawCircle(cx, cy, rr, paint);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawGloss(Canvas canvas) {
        float d = vinylRadius;
        if (glossBitmap != null) {
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFFFFFFF);
            canvas.drawBitmap(glossBitmap, 0f, 0f, paint);
        }
        paint.setStyle(Paint.Style.STROKE);
        float region = d * 0.05f;
        int rings = 10;
        float sideSplit = d * 0.42f;
        for (int side = 0; side < 2; side++) {
            canvas.save();
            if (side == 0) {
                canvas.clipRect(0f, 0f, cx - sideSplit, getHeight());
            } else {
                canvas.clipRect(cx + sideSplit, 0f, getWidth(), getHeight());
            }
            for (int i = 0; i < rings; i++) {
                float t = (i + 0.5f) / rings;
                float rr = d - region + region * t;
                int alpha = Math.round(0x48 * (float) Math.pow(t, 2.2f));
                paint.setStrokeWidth(region / rings * 1.6f);
                paint.setColor((alpha << 24));
                canvas.drawCircle(cx, cy, rr, paint);
            }
            canvas.restore();
        }
    }

    private void drawTonearm(Canvas canvas) {
        float hx = armReachX;
        float hy = armReachY;
        buildArmPath(hx, hy);

        canvas.save();
        canvas.rotate(-armAngle, pivotX, pivotY);

        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        float[] haloRadii = {12.4f, 11.6f, 10.8f, 10.0f, 9.2f, 8.4f, 7.6f};
        int[] haloAlphas = {0x02, 0x02, 0x02, 0x03, 0x03, 0x03, 0x04};
        for (int i = 0; i < haloRadii.length; i++) {
            paint.setColor((haloAlphas[i] << 24) | 0x002F6591);
            canvas.drawCircle(pivotX, pivotY, dp(haloRadii[i]), paint);
        }

        canvas.save();
        canvas.translate(pivotX, pivotY);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setShader(null);
        paint.setStrokeWidth(dp(5.8f));
        paint.setColor(0x12111214);
        canvas.save();
        canvas.translate(dp(0.3f), dp(1.6f));
        canvas.drawPath(armPath, paint);
        canvas.restore();

        paint.setStrokeWidth(dp(4.6f));
        paint.setColor(0xFFFFFFFF);
        canvas.drawPath(armPath, paint);

        canvas.save();
        canvas.translate(hx, hy);
        canvas.rotate(30f);
        float headW = dp(10.6f);
        float headH = dp(10.0f);
        float headR = dp(3.2f);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF);
        rect.set(-headW / 2f - dp(4.2f), -dp(2.55f), -headW / 2f + dp(1.5f), dp(2.55f));
        canvas.drawRoundRect(rect, dp(2.4f), dp(2.4f), paint);
        rect.set(-headW / 2f, -headH / 2f, headW / 2f, headH / 2f);
        paint.setColor(0x12111214);
        rect.offset(dp(0.3f), dp(1.4f));
        canvas.drawRoundRect(rect, headR, headR, paint);
        rect.offset(-dp(0.3f), -dp(1.4f));
        paint.setColor(0xFFFFFFFF);
        canvas.drawRoundRect(rect, headR, headR, paint);
        paint.setColor(0xFFDCE8F5);
        for (int i = 0; i < 2; i++) {
            float ly = -dp(2.5f) + i * dp(3.8f);
            rect.set(-dp(3.9f), ly, dp(3.9f), ly + dp(1.2f));
            canvas.drawRoundRect(rect, dp(0.6f), dp(0.6f), paint);
        }
        canvas.restore();

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF);
        canvas.drawCircle(0f, 0f, dp(5.5f), paint);
        paint.setColor(0xFFE8F1FC);
        canvas.drawCircle(0f, 0f, dp(2.75f), paint);
        canvas.restore();
        canvas.restore();
    }

    private void buildArmPath(float hx, float hy) {
        armPath.reset();
        armPath.moveTo(0f, 0f);
        armPath.cubicTo(hx * 0.10f, hy * 0.42f, hx * 0.45f, hy * 0.86f, hx * 0.70f, hy * 0.90f);
        armPath.lineTo(hx, hy);
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
