package com.dsh.gamedock.ui.widget;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Color;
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
 * Material 3 分段按钮（segmented button）。指示块随选择平滑移动（纯减速、无过冲），
 * 文本颜色即时切换（与原生一致）。
 *
 * <p>只要选中值发生变化——无论是用户点按还是 {@link #setSelected(int)} 外部同步——
 * 都必须播放滑动动画；同值时直接返回，避免上一帧启动的动画被状态刷新取消成“跳变”。</p>
 */
public final class SegmentedControl extends FrameLayout {

    public interface OnSelect {
        void onSelect(int index);
    }

    private final String[] labels;
    private final Theme theme;
    private final TextView[] texts;
    private final LinearLayout row;
    private final View indicator;
    private int selected;
    private OnSelect listener;
    private boolean animating;
    private float animTarget = -1f;
    private int laidOutWidth;
    private ValueAnimator indicatorAnimator;

    public SegmentedControl(Context context, Theme theme, String[] labels, int initial, OnSelect listener) {
        super(context);
        this.labels = labels;
        this.theme = theme;
        this.selected = Math.max(0, Math.min(labels.length - 1, initial));
        this.listener = listener;

        // 轨道与描边按实际高度画半圆胶囊：999dp 的 GradientDrawable 圆角在部分 HWUI
        // 上会偶发不绘制，导致统计页时间滑条“边框消失”。
        setBackground(new Pill(theme.surfaceContainerHigh,
                Theme.alpha(theme.outlineVariant, theme.dark ? 0.65f : 0.8f), Ui.dpF(context, 1)));
        int pad = Ui.dp(context, 4);
        setPadding(pad, pad, pad, pad);

        indicator = new View(context);
        indicator.setBackground(new Pill(fillColor(theme), Color.TRANSPARENT, 0f));
        A11y.decorative(indicator);
        addView(indicator, new LayoutParams(0, Ui.dp(context, 36)));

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
        post(() -> positionIndicator(false));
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
            texts[i].setTextColor(i == selected ? selectedTextColor(theme) : theme.onSurfaceVariant);
            texts[i].setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            texts[i].setBackgroundColor(Color.TRANSPARENT);
            // 选中态进无障碍树：读屏会念“已选择”，而不只是一个可点的文字。
            texts[i].setSelected(i == selected);
        }
        positionIndicator(animate);
    }

    private void positionIndicator(boolean animate) {
        int width = getWidth();
        if (width <= 0) return;
        int pad = Ui.dp(getContext(), 4);
        int total = Math.max(texts.length, width - pad * 2);
        float segment = (float) total / texts.length;
        int segmentWidth = Math.max(1, Math.round(segment));
        int height = Ui.dp(getContext(), 36);
        LayoutParams lp = (LayoutParams) indicator.getLayoutParams();
        if (lp.width != segmentWidth || lp.height != height) {
            lp.width = segmentWidth;
            lp.height = height;
            lp.leftMargin = 0;
            lp.topMargin = 0;
            indicator.setLayoutParams(lp);
            // 直接把指示器铺到目标尺寸：只依赖 LayoutParams 往返时，
            // 重建场景/合并布局可能等不到下一次 layout，出现 0 宽不可见的“滑块缺失”。
            // 注意必须按控件 4dp 内边距落位，否则滑块会上移 4dp、顶部被容器裁掉。
            indicator.layout(pad, pad, pad + segmentWidth, pad + height);
        }
        float target = pad + selected * segment;
        // 首/尾位置仍做夹取：去掉过冲后理论上不会越界，但布局抖动时兜底。
        final float minX = pad;
        final float maxX = Math.max(minX, width - pad - segmentWidth);
        target = Math.max(minX, Math.min(maxX, target));
        if (animating && Math.abs(target - animTarget) < 0.5f) return;
        boolean moving = Math.abs(target - indicator.getX()) >= 0.5f;
        if (!animate || indicator.getWidth() == 0 || !moving) {
            cancelIndicatorAnimation();
            animating = false;
            indicator.setX(target);
            animTarget = target;
            return;
        }
        animating = true;
        animTarget = target;
        cancelIndicatorAnimation();
        final float start = indicator.getX();
        final float end = target;
        ValueAnimator animator = ValueAnimator.ofFloat(start, end);
        animator.setDuration(Motion.duration(300));
        animator.setInterpolator(Motion.SLIDE);
        animator.addUpdateListener(a -> {
            float value = (float) a.getAnimatedValue();
            indicator.setX(Math.max(minX, Math.min(maxX, value)));
            // 形状变换：滑行中段轻微压扁，落位复原（M3E 的"形变"观感，不改布局）。
            float travel = end == start ? 0f : Math.abs(value - start) / Math.abs(end - start);
            float bump = (float) Math.sin(Math.PI * travel);
            indicator.setScaleY(1f - 0.10f * bump);
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                animating = false;
                indicator.setX(end);
                indicator.setScaleY(1f);
            }
        });
        indicatorAnimator = animator;
        animator.start();
    }

    /**
     * 指示器与轨道背景的对比度：原先深色用 secondaryContainer（L* 30）压在
     * surfaceContainerHigh（L* 17）上只有约 1.5:1，深色下几乎看不出滑块。
     * 统一改用主色（深色 L* 80 / 浅色 L* 40），两端都超过 3:1。
     */
    private static int fillColor(Theme theme) {
        return theme.primary;
    }

    private static int selectedTextColor(Theme theme) {
        return theme.onPrimary;
    }

    private void cancelIndicatorAnimation() {
        if (indicatorAnimator != null) {
            indicatorAnimator.removeAllListeners();
            indicatorAnimator.cancel();
            indicatorAnimator = null;
        }
        // 监听器已移除，onAnimationEnd 不会执行：这里手动复原形变，避免滑块卡在压扁状态。
        indicator.setScaleY(1f);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        int width = getWidth();
        // 布局变化时重新落位；但动画进行中且宽度没变时不要打断它，
        // 否则父容器一次 relayout 就会把滑块瞬间跳到终点。
        if (indicator.getWidth() == 0 || width != laidOutWidth) {
            laidOutWidth = width;
            cancelIndicatorAnimation();
            animating = false;
            positionIndicator(false);
        }
    }

    /** 按自身高度取半径的胶囊背景，可选描边。 */
    private static final class Pill extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint fill = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint stroke = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF rect = new android.graphics.RectF();
        private final float strokeWidth;

        Pill(int fillColor, int strokeColor, float strokeWidth) {
            this.strokeWidth = strokeWidth;
            fill.setColor(fillColor);
            stroke.setStyle(android.graphics.Paint.Style.STROKE);
            stroke.setStrokeWidth(strokeWidth);
            stroke.setColor(strokeColor);
        }

        @Override
        public void draw(android.graphics.Canvas canvas) {
            android.graphics.Rect b = getBounds();
            if (b.width() <= 0 || b.height() <= 0) return;
            float half = strokeWidth / 2f;
            rect.set(b.left + half, b.top + half, b.right - half, b.bottom - half);
            float r = rect.height() / 2f;
            canvas.drawRoundRect(rect, r, r, fill);
            if (strokeWidth > 0f && Color.alpha(stroke.getColor()) > 0) {
                canvas.drawRoundRect(rect, r, r, stroke);
            }
        }

        @Override
        public void getOutline(android.graphics.Outline outline) {
            android.graphics.Rect b = getBounds();
            outline.setRoundRect(b, b.height() / 2f);
        }

        @Override public void setAlpha(int alpha) { fill.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { fill.setColorFilter(cf); invalidateSelf(); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }
}
