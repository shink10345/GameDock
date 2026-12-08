package com.dsh.gamedock.ui.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import com.dsh.gamedock.ui.Ui;
import com.dsh.gamedock.ui.theme.Theme;

import java.time.LocalDate;

/** GitHub 贡献图样式的年度热力图：一年每天一个方块，颜色深浅表示当天游玩时长。 */
public final class HeatmapChart extends View {

    private static final int WEEKS = 52;
    /** 五档颜色透明度：0 / 浅 / 中 / 深 / 更深。 */
    private static final float[] ALPHAS = {0.10f, 0.24f, 0.40f, 0.60f, 0.82f};

    private final Theme theme;
    private final Paint cellPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint legendPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private long[] values = new long[0];
    private LocalDate firstDay;
    private int measuredHeight;

    public HeatmapChart(Context context, Theme theme) {
        super(context);
        this.theme = theme;
        textPaint.setColor(theme.onSurfaceVariant);
        textPaint.setTextSize(Ui.dp(context, 10));
        legendPaint.setColor(theme.onSurfaceVariant);
        legendPaint.setTextSize(Ui.dp(context, 10));
    }

    public void setData(long[] values, LocalDate firstDay) {
        this.values = values == null ? new long[0] : values;
        this.firstDay = firstDay;
        requestLayout();
        invalidate();
    }

    private int columns() {
        return WEEKS;
    }

    private float cellSize(int width) {
        float pad = Ui.dp(getContext(), 2);
        float gap = Ui.dp(getContext(), 2);
        int cols = columns();
        return Math.max(Ui.dp(getContext(), 4),
                (width - pad * 2 - gap * (cols - 1)) / cols);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        float cell = cellSize(width);
        float gap = Ui.dp(getContext(), 2);
        int height = (int) (Ui.dp(getContext(), 22) + 7 * (cell + gap)
                + Ui.dp(getContext(), 8) + Ui.dp(getContext(), 20));
        measuredHeight = height;
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        if (width <= 0 || values.length == 0 || firstDay == null) return;
        float pad = Ui.dp(getContext(), 2);
        float gap = Ui.dp(getContext(), 2);
        float cell = cellSize(width);
        float gridTop = Ui.dp(getContext(), 22);
        int cols = columns();

        // 月份标签：跨月的那一列上方标注一次。
        int lastMonth = -1;
        for (int c = 0; c < cols; c++) {
            LocalDate first = firstDay.plusDays((long) c * 7);
            if (first.getMonthValue() == lastMonth) continue;
            lastMonth = first.getMonthValue();
            float x = pad + c * (cell + gap);
            canvas.drawText(first.getMonthValue() + "月", x, Ui.dp(getContext(), 13),
                    textPaint);
        }

        long max = 0;
        for (long v : values) max = Math.max(max, v);
        for (int c = 0; c < cols; c++) {
            for (int r = 0; r < 7; r++) {
                int index = c * 7 + r;
                if (index >= values.length) continue;
                float x = pad + c * (cell + gap);
                float y = gridTop + r * (cell + gap);
                rect.set(x, y, x + cell, y + cell);
                float alpha = levelAlpha(values[index], max);
                cellPaint.setColor(Theme.alpha(theme.primary, alpha));
                float radius = Ui.dp(getContext(), 2);
                canvas.drawRoundRect(rect, radius, radius, cellPaint);
            }
        }

        // 图例：更少 [][][][][] 更多。
        float legendY = gridTop + 7 * (cell + gap) + Ui.dp(getContext(), 8);
        String less = "更少";
        String more = "更多";
        float legendTextY = legendY + Ui.dp(getContext(), 12);
        canvas.drawText(less, pad, legendTextY, legendPaint);
        float lessWidth = legendPaint.measureText(less);
        float box = Ui.dp(getContext(), 10);
        float bx = pad + lessWidth + Ui.dp(getContext(), 8);
        float by = legendY + Ui.dp(getContext(), 3);
        for (int i = 0; i < ALPHAS.length; i++) {
            rect.set(bx + i * (box + Ui.dp(getContext(), 3)), by,
                    bx + i * (box + Ui.dp(getContext(), 3)) + box, by + box);
            cellPaint.setColor(Theme.alpha(theme.primary, ALPHAS[i]));
            float radius = Ui.dp(getContext(), 2);
            canvas.drawRoundRect(rect, radius, radius, cellPaint);
        }
        float boxesEnd = bx + ALPHAS.length * (box + Ui.dp(getContext(), 3));
        canvas.drawText(more, boxesEnd + Ui.dp(getContext(), 4), legendTextY, legendPaint);
    }

    private float levelAlpha(long value, long max) {
        if (value <= 0) return ALPHAS[0];
        long minutes = value / 60_000L;
        if (minutes < 15) return ALPHAS[1];
        if (minutes < 45) return ALPHAS[2];
        if (minutes < 120) return ALPHAS[3];
        return ALPHAS[4];
    }
}
