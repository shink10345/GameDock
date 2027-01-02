package com.dsh.gamedock.ui.widget;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.gamedock.ui.Motion;
import com.dsh.gamedock.ui.Ui;
import com.dsh.gamedock.ui.theme.Theme;

/**
 * Material 3 分段按钮（segmented button）。
 *
 * <p>轨道、边框与选中滑块全部在 {@link #onDraw(Canvas)} 中按实时宽高自绘，
 * 彻底消除子 View 测量/二次布局竞态导致的「滑块偶发消失」与 HWUI 999dp 圆角边框丢失问题。</p>
 */
public final class SegmentedControl extends FrameLayout {

    public interface OnSelect {
        void onSelect(int index);
    }

    private final String[] labels;
    private final Theme theme;
    private final TextView[] texts;
    private final LinearLayout row;
    private final int padPx;
    private final float strokeWidthPx;

    private final Paint trackFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final android.graphics.drawable.Drawable glassTrack;
    private final android.graphics.drawable.Drawable glassThumb;
    private final RectF trackRect = new RectF();
    private final RectF thumbRect = new RectF();

    private int selected;
    private float indicatorPos;
    private float indicatorScaleY = 1f;
    private OnSelect listener;
    private boolean animating;
    private float animTarget = -1f;
    private ValueAnimator indicatorAnimator;

    public SegmentedControl(Context context, Theme theme, String[] labels, int initial, OnSelect listener) {
        super(context);
        this.labels = labels;
        this.theme = theme;
        this.selected = Math.max(0, Math.min(labels.length - 1, initial));
        this.indicatorPos = this.selected;
        this.listener = listener;
        this.padPx = Ui.dp(context, 4);
        this.strokeWidthPx = Ui.dpF(context, 1);

        setWillNotDraw(false);
        setPadding(padPx, padPx, padPx, padPx);

        if (theme.liquidGlass) {
            glassTrack = com.dsh.gamedock.ui.theme.LiquidGlass.trackDrawable(context, theme,
                    com.dsh.gamedock.ui.M3E.SHAPE_FULL);
            glassThumb = com.dsh.gamedock.ui.theme.LiquidGlass.dropletDrawable(context, theme,
                    com.dsh.gamedock.ui.M3E.SHAPE_FULL);
        } else {
            glassTrack = null;
            glassThumb = null;
        }
        trackFillPaint.setColor(theme.surfaceContainerHigh);
        trackStrokePaint.setStyle(Paint.Style.STROKE);
        trackStrokePaint.setStrokeWidth(strokeWidthPx);
        trackStrokePaint.setColor(Theme.alpha(theme.outlineVariant, theme.dark ? 0.65f : 0.8f));
        thumbPaint.setColor(fillColor(theme));
        thumbRimPaint.setStyle(Paint.Style.STROKE);
        thumbRimPaint.setStrokeWidth(Math.max(1f, Ui.dpF(context, 1f)));
        thumbRimPaint.setColor(Theme.alpha(Color.WHITE, theme.dark ? 0.32f : 0.72f));

        row = Ui.row(context);
        row.setGravity(Gravity.CENTER);
        texts = new TextView[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            TextView tv = Ui.text(context, labels[i], 13f, theme.onSurfaceVariant, Typeface.BOLD);
            tv.setGravity(Gravity.CENTER);
            tv.setSingleLine(true);
            tv.setClickable(true);
            tv.setFocusable(true);
            Ui.setRipple(tv, theme.onSurface, com.dsh.gamedock.ui.M3E.SHAPE_FULL);
            tv.setOnClickListener(v -> select(index, true));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(context, 36), 1f);
            row.addView(tv, lp);
            texts[i] = tv;
        }
        LayoutParams rlp = new LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(context, 36));
        addView(row, rlp);

        setMinimumHeight(Ui.dp(context, 44));
        updateTextColors(false);
    }

    public void setOnSelect(OnSelect listener) {
        this.listener = listener;
    }

    public int selected() {
        return selected;
    }

    /** 外部同步选中值：值变化时同样播放滑块动画，但不回调 listener（避免刷新循环）。 */
    public void setSelected(int index) {
        if (index == selected) return;
        select(index, true, false);
    }

    private void select(int index, boolean notify) {
        select(index, true, notify);
    }

    private void select(int index, boolean animate, boolean notify) {
        if (index < 0 || index >= labels.length) return;
        if (index == selected && !notify) return;
        selected = index;
        updateTextColors(animate);
        if (notify && listener != null) listener.onSelect(index);
    }

    private void updateTextColors(boolean animate) {
        for (int i = 0; i < texts.length; i++) {
            boolean on = i == selected;
            texts[i].setTextColor(on ? selectedTextColor(theme) : theme.onSurfaceVariant);
            texts[i].setTypeface(Typeface.create("sans-serif",
                    (theme.liquidGlass && !on) ? Typeface.NORMAL : Typeface.BOLD));
            texts[i].setBackgroundColor(Color.TRANSPARENT);
            texts[i].setSelected(on);
        }
        moveIndicator(animate);
    }

    private void moveIndicator(boolean animate) {
        final float target = selected;
        if (animating && Math.abs(target - animTarget) < 0.001f) return;
        long ms = Motion.duration(300);
        if (!animate || getWidth() <= 0 || ms <= 0 || Math.abs(target - indicatorPos) < 0.001f) {
            cancelIndicatorAnimation();
            animating = false;
            indicatorPos = target;
            indicatorScaleY = 1f;
            animTarget = target;
            invalidate();
            return;
        }
        animating = true;
        animTarget = target;
        cancelIndicatorAnimation();
        final float start = indicatorPos;
        ValueAnimator animator = ValueAnimator.ofFloat(start, target);
        animator.setDuration(ms);
        animator.setInterpolator(Motion.SLIDE);
        animator.addUpdateListener(a -> {
            float value = (float) a.getAnimatedValue();
            indicatorPos = Math.max(0f, Math.min(labels.length - 1, value));
            float travel = target == start ? 0f : Math.abs(value - start) / Math.abs(target - start);
            float bump = (float) Math.sin(Math.PI * travel);
            indicatorScaleY = 1f - 0.10f * bump;
            invalidate();
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                animating = false;
                indicatorPos = target;
                indicatorScaleY = 1f;
                invalidate();
            }
        });
        indicatorAnimator = animator;
        animator.start();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        // 1. 外层胶囊轨道与描边
        if (glassTrack != null) {
            glassTrack.setBounds(0, 0, w, h);
            glassTrack.draw(canvas);
        } else {
            float half = strokeWidthPx / 2f;
            trackRect.set(half, half, w - half, h - half);
            float trackRadius = trackRect.height() / 2f;
            canvas.drawRoundRect(trackRect, trackRadius, trackRadius, trackFillPaint);
            if (strokeWidthPx > 0f && Color.alpha(trackStrokePaint.getColor()) > 0) {
                canvas.drawRoundRect(trackRect, trackRadius, trackRadius, trackStrokePaint);
            }
        }

        // 2. 选中滑块（始终按当前真实宽高计算，绝不会出现 0 宽消失）
        int count = Math.max(1, labels.length);
        float innerW = Math.max(count, w - padPx * 2f);
        float segW = innerW / count;
        float innerH = Math.max(1f, h - padPx * 2f);
        float clampedPos = Math.max(0f, Math.min(count - 1, indicatorPos));
        float left = padPx + clampedPos * segW;
        float right = Math.min(w - padPx, left + segW);
        float cy = h / 2f;
        float halfH = (innerH * indicatorScaleY) / 2f;
        thumbRect.set(left, cy - halfH, right, cy + halfH);
        if (glassThumb != null) {
            glassThumb.setBounds(Math.round(thumbRect.left), Math.round(thumbRect.top),
                    Math.round(thumbRect.right), Math.round(thumbRect.bottom));
            glassThumb.draw(canvas);
        } else {
            float thumbRadius = thumbRect.height() / 2f;
            canvas.drawRoundRect(thumbRect, thumbRadius, thumbRadius, thumbPaint);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelIndicatorAnimation();
        super.onDetachedFromWindow();
    }

    private static int fillColor(Theme theme) {
        return theme.primary;
    }

    private static int selectedTextColor(Theme theme) {
        return theme.liquidGlass ? theme.onSurface : theme.onPrimary;
    }

    private void cancelIndicatorAnimation() {
        if (indicatorAnimator != null) {
            indicatorAnimator.removeAllListeners();
            indicatorAnimator.cancel();
            indicatorAnimator = null;
        }
        indicatorScaleY = 1f;
    }
}
