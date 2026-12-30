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
import com.dsh.gamedock.ui.Ui;
import com.dsh.gamedock.ui.theme.Theme;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/** GitHub 贡献图样式的年度热力图：一年每天一个方块，支持星期刻度、今日高亮与点按查看。 */
public final class HeatmapChart extends View {

    public interface OnSelect {
        void onSelect(LocalDate date, long ms);
    }

    private static final int WEEKS = 52;
    /** 活跃四档透明度；0 时长改用 surfaceContainerHighest 与底色拉开层次。 */
    private static final float[] ACTIVE_ALPHAS = {0.26f, 0.46f, 0.68f, 0.90f};

    private final Theme theme;
    private final Paint cellPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float pad;
    private final float gap;
    private final float cell;
    private final float leftAxis;
    private final float gridTop;
    private final float cellRadius;
    private final float touchSlop;
    private long[] values = new long[0];
    private LocalDate firstDay;
    private int todayIndex = -1;
    private int selectedIndex = -1;
    private float downX;
    private float downY;
    private OnSelect listener;

    private final A11y.VirtualNodes nodes = new A11y.VirtualNodes(this) {
        @Override
        public int count() {
            return firstDay == null ? 0 : values.length;
        }

        @Override
        protected CharSequence text(int index) {
            LocalDate d = firstDay.plusDays(index);
            long ms = values[index];
            return d.getMonthValue() + " 月 " + d.getDayOfMonth() + " 日，"
                    + (ms <= 0 ? "无记录" : TimeText.duration(ms));
        }

        @Override
        protected void bounds(int index, Rect out) {
            int c = index / 7;
            int r = index % 7;
            float x = leftAxis + pad + c * (cell + gap);
            float y = gridTop + r * (cell + gap);
            out.set(Math.round(x), Math.round(y), Math.round(x + cell), Math.round(y + cell));
        }

        @Override
        protected boolean clickable(int index) {
            return true;
        }

        @Override
        protected boolean selected(int index) {
            return index == selectedIndex;
        }

        @Override
        protected boolean onClick(int index) {
            return selectIndex(index);
        }

        @Override
        protected String className(int index) {
            return "android.widget.Button";
        }
    };

    public HeatmapChart(Context context, Theme theme) {
        super(context);
        this.theme = theme;
        pad = Ui.dpF(context, 2f);
        gap = Ui.dpF(context, 2.5f);
        cell = Ui.dpF(context, 12f);
        leftAxis = Ui.dpF(context, 16f);
        gridTop = Ui.dpF(context, 18f);
        cellRadius = Ui.dpF(context, 2.5f);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();

        textPaint.setColor(theme.onSurfaceVariant);
        textPaint.setTextSize(Ui.dpF(context, 9.5f));
        strokePaint.setStyle(Paint.Style.STROKE);
        setClickable(true);
        setFocusable(true);
    }

    public void setOnSelect(OnSelect listener) {
        this.listener = listener;
    }

    /** 供图例与热力格共用的 5 档颜色（0=无记录，1..4=轻到重）。 */
    public static int levelColor(Theme theme, int level) {
        if (level <= 0) {
            return Theme.blend(theme.surfaceContainerHighest, theme.outlineVariant,
                    theme.dark ? 0.25f : 0.32f);
        }
        int idx = Math.max(0, Math.min(ACTIVE_ALPHAS.length - 1, level - 1));
        return Theme.alpha(theme.primary, ACTIVE_ALPHAS[idx]);
    }

    public void setData(long[] values, LocalDate firstDay) {
        this.values = values == null ? new long[0] : values;
        this.firstDay = firstDay;
        this.selectedIndex = -1;
        this.todayIndex = -1;
        if (firstDay != null) {
            long days = ChronoUnit.DAYS.between(firstDay, LocalDate.now());
            if (days >= 0 && days < this.values.length) todayIndex = (int) days;
        }
        setContentDescription("最近一年每日游玩热力图，点按方块查看当天时长");
        requestLayout();
        invalidate();
    }

    private int columns() {
        return WEEKS;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = (int) Math.ceil(leftAxis + pad * 2 + columns() * (cell + gap));
        int height = (int) Math.ceil(gridTop + 7 * (cell + gap) + Ui.dpF(getContext(), 4f));
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (getWidth() <= 0 || values.length == 0 || firstDay == null) return;
        int cols = columns();

        // 左侧星期刻度：一 / 三 / 五，避免 7 行全标造成拥挤。
        String[] dayLabels = {"一", "", "三", "", "五", "", ""};
        float baselineShift = (textPaint.descent() + textPaint.ascent()) / 2f;
        for (int r = 0; r < 7; r++) {
            if (dayLabels[r].isEmpty()) continue;
            float cy = gridTop + r * (cell + gap) + cell / 2f - baselineShift;
            canvas.drawText(dayLabels[r], Ui.dpF(getContext(), 2f), cy, textPaint);
        }

        // 月份标签：跨月的那一列上方标注一次。
        int lastMonth = -1;
        for (int c = 0; c < cols; c++) {
            LocalDate first = firstDay.plusDays((long) c * 7);
            if (first.getMonthValue() == lastMonth) continue;
            lastMonth = first.getMonthValue();
            float x = leftAxis + pad + c * (cell + gap);
            canvas.drawText(first.getMonthValue() + "月", x, Ui.dpF(getContext(), 12f), textPaint);
        }

        for (int c = 0; c < cols; c++) {
            for (int r = 0; r < 7; r++) {
                int index = c * 7 + r;
                if (index >= values.length) continue;
                float x = leftAxis + pad + c * (cell + gap);
                float y = gridTop + r * (cell + gap);
                rect.set(x, y, x + cell, y + cell);
                cellPaint.setColor(levelColor(theme, levelFor(values[index])));
                canvas.drawRoundRect(rect, cellRadius, cellRadius, cellPaint);

                if (index == selectedIndex) {
                    strokePaint.setStrokeWidth(Ui.dpF(getContext(), 1.5f));
                    strokePaint.setColor(theme.onSurface);
                    canvas.drawRoundRect(rect, cellRadius, cellRadius, strokePaint);
                } else if (index == todayIndex) {
                    strokePaint.setStrokeWidth(Ui.dpF(getContext(), 1.1f));
                    strokePaint.setColor(theme.primary);
                    canvas.drawRoundRect(rect, cellRadius, cellRadius, strokePaint);
                }
            }
        }
    }

    private static int levelFor(long value) {
        if (value <= 0) return 0;
        long minutes = value / 60_000L;
        if (minutes < 15) return 1;
        if (minutes < 45) return 2;
        if (minutes < 120) return 3;
        return 4;
    }

    private boolean selectIndex(int index) {
        if (firstDay == null || index < 0 || index >= values.length) return false;
        LocalDate date = firstDay.plusDays(index);
        if (date.isAfter(LocalDate.now())) return false;
        selectedIndex = index;
        invalidate();
        nodes.announceSelection(index);
        if (listener != null) listener.onSelect(date, values[index]);
        return true;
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
                if (dx * dx + dy * dy <= touchSlop * touchSlop) {
                    float gx = event.getX() - leftAxis - pad;
                    float gy = event.getY() - gridTop;
                    float step = cell + gap;
                    int col = (int) Math.floor(gx / step);
                    int row = (int) Math.floor(gy / step);
                    if (col >= 0 && col < columns() && row >= 0 && row < 7) {
                        int index = col * 7 + row;
                        if (selectIndex(index)) performClick();
                    }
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
}
