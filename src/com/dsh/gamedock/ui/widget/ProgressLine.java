package com.dsh.gamedock.ui.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import android.animation.ValueAnimator;

import com.dsh.gamedock.ui.Motion;
import com.dsh.gamedock.ui.Ui;
import com.dsh.gamedock.ui.theme.Theme;

/** 3dp 高的占比条，带进入动画。 */
public final class ProgressLine extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Theme theme;
    private float target;
    private float fraction;
    private ValueAnimator animator;

    public ProgressLine(Context context, Theme theme) {
        super(context);
        this.theme = theme;
        setClickable(false);
    }

    public void setFraction(float value, boolean animate) {
        target = Math.max(0f, Math.min(1f, value));
        // 读屏只看目标值：动画中途不连续播报。
        setContentDescription("占比 " + Math.round(target * 100) + "%");
        if (!animate) {
            fraction = target;
            invalidate();
            return;
        }
        if (animator != null) animator.cancel();
        animator = ValueAnimator.ofFloat(0f, target);
        animator.setDuration(Motion.duration(520));
        animator.setInterpolator(Motion.EMPHASIZED);
        animator.addUpdateListener(a -> {
            fraction = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float h = getHeight();
        float r = h / 2f;
        paint.setColor(Theme.alpha(theme.surfaceVariant, 0.75f));
        rect.set(0, 0, getWidth(), h);
        canvas.drawRoundRect(rect, r, r, paint);
        if (fraction > 0f) {
            paint.setColor(theme.primary);
            rect.set(0, 0, Math.max(h, getWidth() * fraction), h);
            canvas.drawRoundRect(rect, r, r, paint);
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        setMeasuredDimension(width, Ui.dp(getContext(), 3));
    }

    @Override
    public CharSequence getAccessibilityClassName() {
        return "android.widget.ProgressBar";
    }
}
