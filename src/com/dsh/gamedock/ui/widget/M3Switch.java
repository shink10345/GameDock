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

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = Ui.dp(getContext(), theme.liquidGlass ? 50 : 52);
        int h = Ui.dp(getContext(), theme.liquidGlass ? 30 : 32);
        setMeasuredDimension(resolveSize(w, widthMeasureSpec), resolveSize(h, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float radius = h / 2f;
        if (theme.liquidGlass) {
            int offTrack = theme.dark
                    ? Theme.alpha(Color.WHITE, 0.16f)
                    : Theme.alpha(0xFF7B90B4, 0.24f);
            int onTrack = theme.primary;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Theme.blend(offTrack, onTrack, progress));
            rect.set(0, 0, w, h);
            canvas.drawRoundRect(rect, radius, radius, paint);

            // 顶缘丝光与底缘极细柔光描边
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, Ui.dpF(getContext(), 0.7f)));
            paint.setColor(Theme.alpha(Color.WHITE,
                    progress > 0.5f ? 0.28f : (theme.dark ? 0.14f : 0.65f)));
            float half = paint.getStrokeWidth() * 0.5f;
            rect.set(half, half, w - half, h - half);
            canvas.drawRoundRect(rect, radius - half, radius - half, paint);

            // 澎湃柔光大珠光白球（无 M3 对勾，带极轻底部投影）
            paint.setStyle(Paint.Style.FILL);
            float inset = Ui.dpF(getContext(), 3f);
            float thumbR = (h - inset * 2f) * 0.5f;
            float cx = inset + thumbR + progress * (w - 2f * (inset + thumbR));
            float cy = h * 0.5f;
            paint.setColor(Theme.alpha(0xFF142038, theme.dark ? 0.34f : 0.16f));
            canvas.drawCircle(cx, cy + Ui.dpF(getContext(), 1.1f), thumbR, paint);
            paint.setColor(0xFFFDFEFF);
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
        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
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
