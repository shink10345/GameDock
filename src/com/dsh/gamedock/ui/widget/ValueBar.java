package com.dsh.gamedock.ui.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

import com.dsh.gamedock.ui.Motion;
import com.dsh.gamedock.ui.Ui;
import com.dsh.gamedock.ui.theme.Theme;

/**
 * 通用数值滑杆：任意区间/步进的细滑杆（动画速率、底栏高度、底栏圆角等）。
 *
 * <p>拖动时跟手；{@link #setValue(float)} 由代码设置时走 220ms 无过冲滑动。
 * 数值格式由调用方负责（右侧数值文字自己维护）。</p>
 */
public final class ValueBar extends View {

    public interface OnValue {
        void onValue(float value);
    }

    /** 数值格式化：读屏念的和右侧数值文字保持一致。 */
    public interface Format {
        String text(float value);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Theme theme;
    private final float density;
    private final float min;
    private final float max;
    private final float step;
    private float value;
    private OnValue listener;
    private ValueAnimator animator;
    private String label;
    private Format format;

    public ValueBar(Context context, Theme theme, float min, float max, float step, float value) {
        super(context);
        this.theme = theme;
        this.min = min;
        this.max = max;
        this.step = step > 0 ? step : 1f;
        this.value = snap(value);
        density = getResources().getDisplayMetrics().density;
        setClickable(true);
        setFocusable(true);
        refreshDescription(this.value);
    }

    public void setOnValue(OnValue listener) {
        this.listener = listener;
    }

    /** 行标题：读屏会念成“标题，当前值”。 */
    public void setLabel(String label) {
        this.label = label;
        refreshDescription(value);
    }

    /** 数值格式化：与右侧数值文字共用同一个格式化函数。 */
    public void setFormat(Format format) {
        this.format = format;
        refreshDescription(value);
    }

    public float value() {
        return value;
    }

    /** 读屏描述：标题 + 当前值。 */
    private void refreshDescription(float shown) {
        StringBuilder builder = new StringBuilder();
        if (label != null && !label.isEmpty()) builder.append(label).append("，");
        if (format != null) builder.append(format.text(shown));
        else builder.append(Math.round(shown));
        setContentDescription(builder);
    }

    /** 代码设置：播放滑动动画。 */
    public void setValue(float next) {
        refreshDescription(snap(next));
        animateTo(snap(next));
    }

    /** animate=false 时直接落位（首帧、主题重建用）。 */
    public void setValue(float next, boolean animate) {
        if (!animate) {
            stopAnimation();
            value = snap(next);
            refreshDescription(value);
            invalidate();
            return;
        }
        setValue(next);
    }

    private float snap(float v) {
        float clamped = Math.max(min, Math.min(max, v));
        if (step <= 0) return clamped;
        return Math.round((clamped - min) / step) * step + min;
    }

    private void animateTo(float target) {
        stopAnimation();
        if (Math.abs(target - value) < 0.0005f) {
            value = target;
            invalidate();
            return;
        }
        animator = ValueAnimator.ofFloat(value, target);
        animator.setDuration(Motion.duration(220));
        animator.setInterpolator(Motion.SLIDE);
        animator.addUpdateListener(a -> {
            value = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    private void stopAnimation() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        stopAnimation();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        setMeasuredDimension(width, Ui.dp(getContext(), 34));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float cy = h / 2f;
        float fraction = (value - min) / (max - min);

        if (theme.liquidGlass) {
            // 澎湃控制中心风格 14dp 通透柔光粗胶囊滑条
            float pad = 4f * density;
            float trackH = 14f * density;
            float r = trackH / 2f;
            rect.set(pad, cy - r, w - pad, cy + r);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(theme.dark
                    ? Theme.alpha(android.graphics.Color.BLACK, 0.32f)
                    : Theme.alpha(0xFF7B90B4, 0.18f));
            canvas.drawRoundRect(rect, r, r, paint);

            // 填充柔光胶囊进度（最小宽一个正圆，滑到最左依然圆润）
            float avail = Math.max(trackH, w - 2f * pad);
            float fillRight = pad + trackH + (avail - trackH) * fraction;
            rect.set(pad, cy - r, fillRight, cy + r);
            paint.setColor(theme.primary);
            canvas.drawRoundRect(rect, r, r, paint);

            // 顶半边柔光漫射
            paint.setColor(Theme.alpha(android.graphics.Color.WHITE, theme.dark ? 0.16f : 0.24f));
            rect.set(pad + 1f * density, cy - r + 0.8f * density,
                    fillRight - 1f * density, cy - 0.5f * density);
            canvas.drawRoundRect(rect, r * 0.6f, r * 0.6f, paint);

            // 末端珠光竖指示粒
            float handleW = 2.6f * density;
            float handleH = 6.5f * density;
            float hx = fillRight - r;
            paint.setColor(Theme.alpha(android.graphics.Color.WHITE, 0.92f));
            rect.set(hx - handleW / 2f, cy - handleH / 2f, hx + handleW / 2f, cy + handleH / 2f);
            canvas.drawRoundRect(rect, handleW / 2f, handleW / 2f, paint);

            // 外槽极细底缘反光
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, 0.65f * density));
            paint.setColor(Theme.alpha(android.graphics.Color.WHITE, theme.dark ? 0.10f : 0.55f));
            rect.set(pad, cy - r, w - pad, cy + r);
            canvas.drawRoundRect(rect, r, r, paint);
            paint.setStyle(Paint.Style.FILL);
            return;
        }

        float pad = 10f * density;
        float trackH = 4f * density;
        float thumbR = 8f * density;

        rect.set(pad, cy - trackH / 2f, w - pad, cy + trackH / 2f);
        paint.setColor(Theme.alpha(theme.outlineVariant, 0.9f));
        canvas.drawRoundRect(rect, trackH / 2f, trackH / 2f, paint);

        float thumbX = pad + (w - 2 * pad) * fraction;
        rect.set(pad, cy - trackH / 2f, thumbX, cy + trackH / 2f);
        paint.setColor(theme.primary);
        canvas.drawRoundRect(rect, trackH / 2f, trackH / 2f, paint);

        paint.setColor(theme.primary);
        canvas.drawCircle(thumbX, cy, thumbR, paint);
        paint.setColor(theme.surface);
        canvas.drawCircle(thumbX, cy, thumbR * 0.55f, paint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                update(event.getX());
                return true;
            case MotionEvent.ACTION_MOVE:
                update(event.getX());
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                getParent().requestDisallowInterceptTouchEvent(false);
                update(event.getX());
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    private void update(float x) {
        stopAnimation();
        float pad = (theme.liquidGlass ? 11f : 10f) * density;
        float w = Math.max(1, getWidth() - 2 * pad);
        float fraction = Math.max(0f, Math.min(1f, (x - pad) / w));
        float next = snap(min + fraction * (max - min));
        if (next == value) return;
        value = next;
        refreshDescription(value);
        invalidate();
        if (listener != null) listener.onValue(value);
    }

    /** 读屏增减：每次一个步进，读完立即播报新值。 */
    private boolean accessibilityStep(float delta) {
        float next = snap(value + delta);
        if (next == value) return false;
        stopAnimation();
        value = next;
        refreshDescription(value);
        invalidate();
        A11y.announce(this, getContentDescription());
        if (listener != null) listener.onValue(value);
        return true;
    }

    @Override
    public CharSequence getAccessibilityClassName() {
        return "android.widget.SeekBar";
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.widget.SeekBar");
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS);
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
        info.setRangeInfo(AccessibilityNodeInfo.RangeInfo.obtain(
                AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_FLOAT, min, max, value));
    }

    @Override
    public boolean performAccessibilityAction(int action, Bundle arguments) {
        if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) return accessibilityStep(step);
        if (action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) return accessibilityStep(-step);
        if (action == AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId()
                && arguments != null) {
            float next = arguments.getFloat(
                    AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, value);
            if (next == value) return false;
            return accessibilityStep(next - value);
        }
        return super.performAccessibilityAction(action, arguments);
    }
}
