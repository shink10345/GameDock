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
 * Material 3 Expressive 形状加载指示器：圆角方块在"方形 ↔ 圆形"之间连续变形，
 * 同时缓慢旋转。自绘、无依赖，用于扫描/汇总等等待状态。
 */
public final class ShapeLoader extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Theme theme;
    private final float size;
    private ValueAnimator animator;
    private float morph;
    private float rotation;

    public ShapeLoader(Context context, Theme theme, int sizeDp) {
        super(context);
        this.theme = theme;
        this.size = sizeDp * getResources().getDisplayMetrics().density;
        paint.setColor(theme.primary);
    }

    public void start() {
        if (animator != null) return;
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(Motion.duration(1400L));
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setRepeatMode(ValueAnimator.RESTART);
        animator.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            // 三角波：0→1→0，形状在圆与方之间来回 morph。
            morph = t < 0.5f ? t * 2f : (1f - t) * 2f;
            rotation = t * 360f;
            invalidate();
        });
        animator.start();
    }

    public void stop() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        morph = 0f;
        rotation = 0f;
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int s = Math.round(size);
        setMeasuredDimension(s, s);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float inset = w * 0.16f;
        float left = (w - (w - inset * 2)) / 2f;
        rect.set(inset, inset, w - inset, h - inset);
        // 永不变成真正的方形：圆角最小保留 35%，视觉上始终是"圆角方块↔圆"。
        float radius = (w - inset * 2) / 2f * (0.35f + 0.65f * morph);
        int save = canvas.save();
        canvas.rotate(rotation, w / 2f, h / 2f);
        canvas.drawRoundRect(rect, radius, radius, paint);
        canvas.restoreToCount(save);
    }
}
