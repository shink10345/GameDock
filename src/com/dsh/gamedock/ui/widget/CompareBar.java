package com.dsh.gamedock.ui.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import com.dsh.gamedock.ui.Motion;
import com.dsh.gamedock.ui.theme.Theme;

/**
 * 一条对比用的横条：自绘轨道 + 进度条，长度按比例走，切换数据时平滑过渡。
 *
 * <p>统计页「较上期」用它对比本期/上期。宽度用比例动画（不是直接改 LayoutParams），
 * 周期切换时两条会一起滑到新比例，而不是“啪”地跳到新位置。</p>
 */
public final class CompareBar extends View {

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float inset;

    private float fraction;
    private ValueAnimator animator;

    public CompareBar(Context context, Theme theme) {
        super(context);
        trackPaint.setColor(Theme.alpha(theme.surfaceVariant, 0.22f));
        inset = Math.max(0f, getResources().getDisplayMetrics().density);
        setWillNotDraw(false);
    }

    /** 设置条的颜色（本期用主题色，上期用中性灰）。 */
    public void setBarColor(int color) {
        if (barPaint.getColor() == color) return;
        barPaint.setColor(color);
        invalidate();
    }

    /**
     * @param value   0–1 的比例
     * @param animate 是否播放宽度过渡（切换周期时 true，首次展示 false）
     */
    public void setFraction(float value, boolean animate) {
        float target = Math.max(0f, Math.min(1f, value));
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        if (!animate) {
            fraction = target;
            invalidate();
            return;
        }
        ValueAnimator anim = ValueAnimator.ofFloat(fraction, target);
        anim.setDuration(Motion.duration(320));
        anim.setInterpolator(Motion.EMPHASIZED);
        anim.addUpdateListener(a -> {
            fraction = (float) a.getAnimatedValue();
            invalidate();
        });
        animator = anim;
        anim.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;
        float radius = h / 2f;
        rect.set(0f, 0f, w, h);
        canvas.drawRoundRect(rect, radius, radius, trackPaint);
        if (fraction <= 0f) return;
        float left = inset;
        float avail = Math.max(0f, w - inset * 2f);
        float right = left + Math.max(h, avail * fraction);
        if (right > w - inset) right = w - inset;
        if (right <= left) return;
        float top = inset * 0.5f;
        rect.set(left, top, right, h - top);
        canvas.drawRoundRect(rect, radius, radius, barPaint);
    }
}
