package com.dsh.gamedock.ui.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityNodeProvider;

import com.dsh.gamedock.core.TimeText;
import com.dsh.gamedock.ui.theme.Theme;

/** 24 小时时段分布：细柱状图，最高时段高亮，支持点按查看任意小时详情。 */
public final class HourBars extends View {

    public interface OnSelect {
        /** hour == -1 表示取消选中、恢复默认最常玩时段。 */
        void onSelect(int hour, long ms);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Theme theme;
    private final float dp2;
    private final float dp3;
    private final float dp4;
    private final float touchSlop;
    private long[] data = new long[24];
    private int selected = -1;
    private float downX;
    private float downY;
    private OnSelect listener;

    /** 每小时一个虚拟节点：读屏能念出“几点、多少时长”，点按即可选中。 */
    private final A11y.VirtualNodes nodes = new A11y.VirtualNodes(this) {
        @Override
        public int count() {
            return 24;
        }

        @Override
        protected CharSequence text(int index) {
            return index + " 时，" + (data[index] <= 0 ? "无记录" : TimeText.duration(data[index]));
        }

        @Override
        protected void bounds(int index, Rect out) {
            float step = getWidth() / 24f;
            out.set(Math.round(step * index), 0, Math.round(step * (index + 1)), getHeight());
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
            return selectHour(index);
        }

        @Override
        protected String className(int index) {
            return "android.widget.Button";
        }
    };

    public HourBars(Context context, Theme theme) {
        super(context);
        this.theme = theme;
        // 密度换算一次即可，onDraw 里不再反复取 DisplayMetrics。
        float density = getResources().getDisplayMetrics().density;
        dp2 = 2f * density;
        dp3 = 3f * density;
        dp4 = 4f * density;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setClickable(true);
        setFocusable(true);
    }

    public void setOnSelect(OnSelect listener) {
        this.listener = listener;
    }

    public void setData(long[] values) {
        data = values == null || values.length != 24 ? new long[24] : values;
        selected = -1;
        setContentDescription(describe());
        invalidate();
    }

    private boolean selectHour(int index) {
        if (index < 0 || index >= 24) return false;
        selected = (selected == index) ? -1 : index;
        invalidate();
        if (selected >= 0) nodes.announceSelection(selected);
        if (listener != null) {
            listener.onSelect(selected, selected >= 0 ? data[selected] : 0L);
        }
        return true;
    }

    /** 整体描述：合计时长 + 最集中的时段，再逐小时念。 */
    private CharSequence describe() {
        long total = 0;
        int peak = 0;
        for (int i = 0; i < data.length; i++) {
            total += Math.max(0, data[i]);
            if (data[i] > data[peak]) peak = i;
        }
        if (total <= 0) return "24 小时时段分布，暂无记录";
        return "24 小时时段分布，合计 " + TimeText.duration(total) + "，最集中在 " + peak + " 时";
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                return true;
            case MotionEvent.ACTION_UP: {
                float dx = event.getX() - downX;
                float dy = event.getY() - downY;
                if (dx * dx + dy * dy <= touchSlop * touchSlop && getWidth() > 0) {
                    int index = Math.max(0, Math.min(23, (int) (event.getX() / (getWidth() / 24f))));
                    if (selectHour(index)) performClick();
                }
                return true;
            }
            default:
                return super.onTouchEvent(event);
        }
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

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;
        long max = 0;
        for (long v : data) max = Math.max(max, v);
        if (max <= 0) return;
        float gap = dp2;
        float bar = Math.max(1f, (w - gap * 23) / 24f);
        float radius = Math.min(bar / 2f, dp3);
        // 底部留出 22dp 给刻度：基线之上留白，刻度文字不再压在虚线/柱子上。
        float labelH = dp2 * 11f;
        float bottom = h - labelH;
        // 柱高必须按「基线以上可用高度」算：底部给刻度留了 labelH，顶部再留 dp4。
        // 原来用整个 h 当比例尺，最高柱的顶会跑到视图外面被裁掉。
        float plotTop = dp4;
        float plotH = Math.max(1f, bottom - plotTop);
        for (int i = 0; i < 24; i++) {
            float left = i * (bar + gap);
            if (i == selected) {
                rect.set(left - gap * 0.5f, plotTop, left + bar + gap * 0.5f, bottom);
                paint.setColor(Theme.alpha(theme.primary, 0.16f));
                canvas.drawRoundRect(rect, radius, radius, paint);
            }
            float bh = (float) data[i] / max * plotH;
            bh = Math.max(bh, dp2);
            float top = Math.max(plotTop, bottom - bh);
            rect.set(left, top, left + bar, bottom);
            // 颜色对比：选中柱实心高亮，其余轻压淡；未选中时最高柱实心高亮。
            float t = (float) data[i] / max;
            int color;
            if (selected >= 0) {
                color = i == selected
                        ? theme.primary
                        : Theme.alpha(Theme.blend(theme.primaryContainer, theme.primary, 0.15f + 0.55f * t), 0.55f);
            } else {
                color = data[i] == max
                        ? theme.primary
                        : Theme.blend(theme.primaryContainer, theme.primary, 0.15f + 0.65f * t);
            }
            paint.setColor(color);
            canvas.drawRoundRect(rect, radius, radius, paint);
        }

        // 坐标轴刻度：0 / 6 / 12 / 18 / 24，独立占底部一行，不与柱子/虚线重叠。
        paint.setColor(theme.onSurfaceVariant);
        paint.setTextSize(dp2 * 5.2f);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(android.graphics.Typeface.DEFAULT);
        String[] ticks = {"0", "6", "12", "18", "24"};
        float textBaseline = h - dp2 * 2.5f;
        for (int i = 0; i < ticks.length; i++) {
            // 首尾两个刻度向内收，避免贴边被裁。
            float x = i == 0 ? dp2 * 3f
                    : (i == ticks.length - 1 ? w - dp2 * 5f : i * (w / 4f));
            canvas.drawText(ticks[i], x, textBaseline, paint);
        }
    }
}
