package com.dsh.gamedock.ui.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeProvider;
import android.animation.ValueAnimator;

import com.dsh.gamedock.core.TimeText;
import com.dsh.gamedock.ui.Motion;
import com.dsh.gamedock.ui.theme.Theme;

/** 自绘柱状图：圆角柱、网格线、点按选择、进入时生长动画。 */
public final class BarChart extends View {

    public interface OnSelect {
        void onSelect(int index);
    }

    private static final android.graphics.Typeface SANS =
            android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL);
    private static final android.graphics.Typeface SANS_BOLD =
            android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD);

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 密度只取一次：onDraw 每帧都会用到，避免反复访问 DisplayMetrics。 */
    private float density = 1f;
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private Theme theme;
    private long[] values = new long[0];
    private String[] labels = new String[0];
    private int selected = -1;
    private float anim = 1f;
    private ValueAnimator animator;
    private OnSelect listener;

    /** 每根柱子一个虚拟节点：读屏逐项朗读，点按即选中同一根。 */
    private final A11y.VirtualNodes nodes = new A11y.VirtualNodes(this) {
        @Override
        public int count() {
            return values.length;
        }

        @Override
        protected CharSequence text(int index) {
            String label = index < labels.length && labels[index] != null
                    ? labels[index] : ("第 " + (index + 1) + " 项");
            return label + "，" + (values[index] <= 0 ? "无记录" : TimeText.duration(values[index]));
        }

        @Override
        protected void bounds(int index, Rect out) {
            float slot = getWidth() / (float) Math.max(1, values.length);
            out.set(Math.round(slot * index), 0, Math.round(slot * (index + 1)), getHeight());
        }

        @Override
        protected boolean clickable(int index) {
            return true;
        }

        @Override
        protected boolean selected(int index) {
            return index == selected;
        }

        @Override
        protected boolean onClick(int index) {
            return selectBar(index);
        }

        @Override
        protected String className(int index) {
            return "android.widget.Button";
        }
    };

    public BarChart(Context context, Theme theme) {
        super(context);
        this.theme = theme;
        density = context.getResources().getDisplayMetrics().density;
        setClickable(true);
        setFocusable(true);
        textPaint.setTypeface(SANS);
        textPaint.setTextAlign(Paint.Align.CENTER);
    }

    public void setOnSelect(OnSelect listener) {
        this.listener = listener;
    }

    public void setData(long[] values, String[] labels) {
        long[] nextValues = values == null ? new long[0] : values;
        String[] nextLabels = labels == null ? new String[0] : labels;
        boolean same = java.util.Arrays.equals(nextValues, this.values)
                && java.util.Arrays.equals(nextLabels, this.labels);
        this.values = nextValues;
        this.labels = nextLabels;
        this.selected = -1;
        if (same) {
            anim = 1f;
            invalidate();
            return;
        }
        if (animator != null) animator.cancel();
        anim = 0f;
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(Motion.duration(520));
        animator.setInterpolator(Motion.EMPHASIZED);
        animator.addUpdateListener(a -> {
            anim = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
        setContentDescription(describe());
        invalidate();
    }

    /** 图表整体描述：读屏先念总量，再逐根柱子念单项。 */
    private CharSequence describe() {
        long total = 0;
        int peak = 0;
        for (int i = 0; i < values.length; i++) {
            total += Math.max(0, values[i]);
            if (values[i] > values[peak]) peak = i;
        }
        if (values.length == 0 || total <= 0) return "时长分布，暂无记录";
        String peakLabel = peak < labels.length && labels[peak] != null
                ? labels[peak] : ("第 " + (peak + 1) + " 项");
        return "时长分布，共 " + values.length + " 项，合计 " + TimeText.duration(total)
                + "，最多的是 " + peakLabel + " " + TimeText.duration(values[peak]);
    }

    /** 选中第 index 项：点按与读屏点按共用，返回是否切换了选中项。 */
    private boolean selectBar(int index) {
        if (index < 0 || index >= values.length) return false;
        selected = index;
        invalidate();
        nodes.announceSelection(index);
        if (listener != null) listener.onSelect(index);
        return true;
    }

    private float dp(float value) {
        return value * density;
    }

    public int selected() {
        return selected;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (values.length == 0) return;
        float w = getWidth();
        float h = getHeight();
        float bottomPad = dp(23);
        float topPad = dp(18);
        float plotTop = topPad;
        float plotBottom = h - bottomPad;
        float plotH = Math.max(1f, plotBottom - plotTop);

        paint.setStrokeWidth(Math.max(1f, dp(0.7f)));
        paint.setColor(Theme.alpha(theme.outlineVariant, 0.55f));
        for (int i = 1; i <= 3; i++) {
            float y = plotTop + plotH * (i / 4f);
            canvas.drawLine(0, y, w, y, paint);
        }

        long max = 0;
        for (long v : values) max = Math.max(max, v);

        float slot = w / values.length;
        float barWidth = Math.min(slot * 0.56f, dp(26));
        float radius = Math.min(barWidth / 2f, dp(7));

        textPaint.setTextSize(dp(values.length > 8 ? 9.5f : 10.5f));
        textPaint.setTypeface(values.length > 8 ? SANS : SANS_BOLD);

        for (int i = 0; i < values.length; i++) {
            float cx = slot * i + slot / 2f;
            float valueH = max <= 0 ? 0 : (float) values[i] / max * plotH * anim;
            float barTop = plotBottom - valueH;
            boolean isSelected = i == selected;
            // 淡色满高底轨：只有一两天有数据时，其余天也能看出“有一格、是空的”。
            int barColor = paint.getColor();
            paint.setColor(Theme.alpha(theme.onSurface, theme.dark ? 0.05f : 0.045f));
            rect.set(cx - barWidth / 2f, plotTop, cx + barWidth / 2f, plotBottom);
            canvas.drawRoundRect(rect, radius, radius, paint);
            paint.setColor(barColor);
            // 热力对比：数值越高越接近主色，最高柱实心；低值用半透明主色，
            // 颜色全部取自当前主题（浅色/深色/莫奈取色都会跟着变）。
            float ratio = max <= 0 ? 0f : (float) values[i] / max;
            paint.setColor(isSelected || (max > 0 && values[i] >= max)
                    ? theme.primary
                    : Theme.alpha(theme.primary, 0.34f + 0.5f * ratio));

            if (valueH > 0.5f) {
                rect.set(cx - barWidth / 2f, barTop, cx + barWidth / 2f, plotBottom);
                path.reset();
                path.addRoundRect(rect, radius, radius, Path.Direction.CW);
                canvas.drawPath(path, paint);
            } else {
                paint.setColor(Theme.alpha(theme.outlineVariant, 0.8f));
                canvas.drawRoundRect(cx - barWidth / 2f, plotBottom - dp(2),
                        cx + barWidth / 2f, plotBottom, 2, 2, paint);
            }

            if (i < labels.length && labels[i] != null) {
                textPaint.setColor(isSelected ? theme.primary : theme.onSurfaceVariant);
                textPaint.setTypeface(isSelected ? SANS_BOLD : SANS);
                canvas.drawText(labels[i], cx, h - dp(6), textPaint);
            }

            if (isSelected && values[i] > 0) {
                // 柱顶数值只在放得下时画；长文本（如「4 小时 42 分 50 秒」）留给底部文案显示，
                // 避免被柱间距裁成半截。
                String compact = TimeText.compact(values[i]);
                textPaint.setColor(theme.onSurface);
                textPaint.setTypeface(SANS_BOLD);
                textPaint.setTextSize(dp(10f));
                if (textPaint.measureText(compact) < slot * 0.92f) {
                    canvas.drawText(compact, cx, Math.max(dp(11), barTop - dp(6)), textPaint);
                }
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
            float slot = getWidth() / (float) Math.max(1, values.length);
            int index = Math.min(values.length - 1, (int) (event.getX() / slot));
            if (selectBar(index)) performClick();
            return true;
        }
        return event.getActionMasked() == MotionEvent.ACTION_DOWN || super.onTouchEvent(event);
    }

    @Override
    public boolean dispatchHoverEvent(MotionEvent event) {
        return nodes.dispatchHover(event) || super.dispatchHoverEvent(event);
    }

    @Override
    public AccessibilityNodeProvider getAccessibilityNodeProvider() {
        return nodes;
    }

    @Override
    public CharSequence getAccessibilityClassName() {
        return "android.view.ViewGroup";
    }
}
