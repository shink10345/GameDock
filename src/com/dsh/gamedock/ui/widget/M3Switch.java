package com.dsh.gamedock.ui.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.animation.ValueAnimator;

import com.dsh.gamedock.ui.Motion;
import com.dsh.gamedock.ui.Ui;
import com.dsh.gamedock.ui.theme.Theme;

/** Material 3 风格开关。52×32dp，选中时轨道过渡到 primary。 */
public final class M3Switch extends View {

    public interface OnCheckedChange {
        void onChecked(boolean checked);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Theme theme;
    private boolean checked;
    private float progress;
    private OnCheckedChange listener;
    private ValueAnimator animator;

    public M3Switch(Context context, Theme theme, boolean checked) {
        super(context);
        this.theme = theme;
        this.checked = checked;
        this.progress = checked ? 1f : 0f;
        setClickable(true);
        setFocusable(true);
    }

    public void setOnCheckedChange(OnCheckedChange listener) {
        this.listener = listener;
    }

    public boolean isChecked() {
        return checked;
    }

    public void setChecked(boolean value, boolean animate) {
        checked = value;
        if (animator != null) animator.cancel();
        if (!animate) {
            progress = value ? 1f : 0f;
            invalidate();
            return;
        }
        animator = ValueAnimator.ofFloat(progress, value ? 1f : 0f);
        animator.setDuration(Motion.duration(220));
        animator.setInterpolator(Motion.STANDARD);
        animator.addUpdateListener(a -> {
            progress = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    private boolean pressed;

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = Ui.dp(getContext(), theme.liquidGlass ? 49 : 52);
        int h = Ui.dp(getContext(), theme.liquidGlass ? 28 : 32);
        setMeasuredDimension(resolveSize(w, widthMeasureSpec), resolveSize(h, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float radius = h / 2f;
        if (theme.liquidGlass) {
            // 官方 compose-miuix-ui/miuix Switch.kt 规格：49×28dp，20dp 纯白圆球，4dp 内边距，21dp 行程
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Theme.blend(theme.secondary, theme.primary, progress));
            rect.set(0, 0, w, h);
            canvas.drawRoundRect(rect, radius, radius, paint);

            float inset = Ui.dpF(getContext(), 4f);
            float baseR = Math.min(Ui.dpF(getContext(), 10f), (h - inset * 2f) * 0.5f);
            float thumbR = baseR * (pressed ? 1.127f : 1f);
            float travel = Math.max(0f, w - 2f * (inset + baseR));
            float cx = inset + baseR + progress * travel;
            float cy = h * 0.5f;
            paint.setColor(theme.onPrimary);
            canvas.drawCircle(cx, cy, thumbR, paint);
            return;
        }
        int trackColor = Theme.blend(theme.surfaceContainerHighest, theme.primary, progress);
        paint.setColor(trackColor);
        rect.set(0, 0, w, h);
        canvas.drawRoundRect(rect, radius, radius, paint);

        int thumbColor = Theme.blend(theme.outline, theme.onPrimary, progress);
        paint.setColor(thumbColor);
        paint.setShadowLayer(0, 0, 0, Color.TRANSPARENT);
        float thumbRadius = h * 0.375f;
        float cx = thumbRadius + Ui.dpF(getContext(), 2) + progress * (w - 2 * thumbRadius - Ui.dpF(getContext(), 4));
        canvas.drawCircle(cx, h / 2f, thumbRadius, paint);

        if (progress > 0.5f) {
            paint.setColor(Theme.alpha(theme.primary, (progress - 0.5f) * 2f));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Ui.dpF(getContext(), 1.8f));
            paint.setStrokeCap(Paint.Cap.ROUND);
            float s = thumbRadius * 0.75f;
            canvas.drawLine(cx - s * 0.35f, h / 2f, cx - s * 0.05f, h / 2f + s * 0.3f, paint);
            canvas.drawLine(cx - s * 0.05f, h / 2f + s * 0.3f, cx + s * 0.4f, h / 2f - s * 0.3f, paint);
            paint.setStyle(Paint.Style.FILL);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled()) return false;
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            pressed = true;
            if (theme.liquidGlass) invalidate();
        } else if (action == MotionEvent.ACTION_CANCEL) {
            pressed = false;
            if (theme.liquidGlass) invalidate();
        } else if (action == MotionEvent.ACTION_UP) {
            pressed = false;
            if (theme.liquidGlass) invalidate();
            if (event.getX() >= 0 && event.getX() <= getWidth()) {
                performClick();
            }
        }
        return true;
    }

    @Override
    public boolean performClick() {
        super.performClick();
        checked = !checked;
        setChecked(checked, true);
        if (listener != null) listener.onChecked(checked);
        return true;
    }

    @Override
    public CharSequence getAccessibilityClassName() {
        return "android.widget.Switch";
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(android.view.accessibility.AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setCheckable(true);
        info.setChecked(checked);
        info.setClickable(true);
    }
}
