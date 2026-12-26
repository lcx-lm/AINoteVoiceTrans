package com.classnote.app.ui.review;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * 知识卡翻转容器：
 * - 竖直居中放置正面（问题）与背面（答案 + 详细解释）两层视图；
 * - 点击正面/背面沿 Y 轴做 3D 翻转动画：
 *   0°~90° 显示正面（逐渐压扁），90° 时切换成背面，90°~180° 背面展开，形成「翻卡片」的感觉；
 * - 翻转结束后再次点击可翻回正面。
 */
public class FlashcardFlipView extends FrameLayout {

    /** 翻转总时长：280ms，既能看到翻转过程又不拖沓。 */
    private static final long FLIP_DURATION_MS = 280L;

    private View frontView;
    private View backView;
    /** 当前是否显示背面。 */
    private boolean showingBack;
    /** 正在翻转动画中，忽略中途重复点击。 */
    private boolean flipping;
    /** 翻转进度 0~180（角度），用于绘制中间态的缩放。 */
    private float flipAngle = 0f;

    private final Runnable flipRunnable = new Runnable() {
        @Override
        public void run() {
            applyFlipAngle();
        }
    };

    public FlashcardFlipView(@NonNull Context context) {
        this(context, null);
    }

    public FlashcardFlipView(@NonNull Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public FlashcardFlipView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        setWillNotDraw(false);
        //裁剪到圆角内：翻转时内容不会溢出卡片圆角
        setClipToOutline(true);
        setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View view, android.graphics.Outline outline) {
                float radius = getResources().getDisplayMetrics().density * 22f;
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });
    }

    /** 绑定正反面视图并设置初始状态（正面可见）。 */
    public void bindViews(@NonNull View front, @NonNull View back) {
        this.frontView = front;
        this.backView = back;
        showingBack = false;
        flipping = false;
        flipAngle = 0f;
        applyVisibility();
    }

    public boolean isShowingBack() {
        return showingBack;
    }

    public void resetToFront() {
        if (flipping) {
            return;
        }
        showingBack = false;
        flipAngle = 0f;
        applyVisibility();
    }

    /**
     * 翻到另一面：先压扁当前面（0→90°），到 90° 时切换可见面，再展开（90°→180°）。
     * 动画期间锁住重复点击。
     */
    public void flip() {
        if (flipping || frontView == null || backView == null) {
            return;
        }
        flipping = true;
        final boolean flipToBack = !showingBack;
        //步骤1：正面压扁（0→90）
        final android.animation.ValueAnimator collapse = android.animation.ValueAnimator.ofFloat(0f, 90f);
        collapse.setDuration(FLIP_DURATION_MS / 2);
        collapse.addUpdateListener(a -> {
            flipAngle = (float) a.getAnimatedValue();
            applyFlipAngle();
        });
        collapse.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                //步骤2：到 90° 时切换正反面
                showingBack = flipToBack;
                applyVisibility();
                //步骤3：背面展开（90→180）
                android.animation.ValueAnimator expand = android.animation.ValueAnimator.ofFloat(90f, 180f);
                expand.setDuration(FLIP_DURATION_MS / 2);
                expand.addUpdateListener(a -> {
                    flipAngle = (float) a.getAnimatedValue();
                    applyFlipAngle();
                });
                expand.addListener(new android.animation.AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(android.animation.Animator animation) {
                        flipping = false;
                        flipAngle = showingBack ? 180f : 0f;
                        applyFlipAngle();
                    }
                });
                expand.start();
            }
        });
        collapse.start();
    }

    /** 按当前角度把正/反面压扁：角度越接近 90° 横向越窄，模拟卡片绕竖轴旋转。 */
    private void applyFlipAngle() {
        float rad = (float) Math.toRadians(flipAngle);
        //cos 值：0°=1（完整），90°=0（压成一条线）
        float scaleX = (float) Math.abs(Math.cos(rad));
        //限制最小宽度，避免 90° 时完全消失导致闪烁
        scaleX = Math.max(0.02f, scaleX);
        if (frontView != null) {
            frontView.setScaleX(scaleX);
            frontView.setAlpha(Math.min(1f, 0.35f + scaleX));
        }
        if (backView != null) {
            backView.setScaleX(scaleX);
            backView.setAlpha(Math.min(1f, 0.35f + scaleX));
        }
    }

    private void applyVisibility() {
        if (frontView != null) {
            frontView.setVisibility(showingBack ? GONE : VISIBLE);
            frontView.setScaleX(1f);
            frontView.setAlpha(1f);
        }
        if (backView != null) {
            backView.setVisibility(showingBack ? VISIBLE : GONE);
            backView.setScaleX(1f);
            backView.setAlpha(1f);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(flipRunnable);
    }
}
