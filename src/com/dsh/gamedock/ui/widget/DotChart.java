package com.dsh.gamedock.ui.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

import com.dsh.gamedock.ui.Ui;
import com.dsh.gamedock.ui.theme.Theme;

/** 月度时间分布点状图：每个月一个点，高度按时长归一。 */
public final class DotChart extends View {

    private final Theme theme;
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint emptyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float[] values = new float[0];
    private String[] labels = new String[0];

    public DotChart(Context context, Theme theme) {
        super(context);
        this.theme = theme;
        dotPaint.setColor(theme.primary);
        emptyPaint.setColor(Theme.alpha(theme.primary, 0.28f));
        gridPaint.setColor(Theme.alpha(theme.onSurfaceVariant, 0.16f));
        textPaint.setColor(theme.onSurfaceVariant);
        textPaint.setTextSize(Ui.dp(context, 10));
        textPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setColor(theme.primary);
        labelPaint.setTextSize(Ui.dp(context, 11));
        labelPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
    }

    public void setData(long[] values, String[] labels) {
        this.labels = labels == null ? new String[0] : labels;
        this.values = new float[this.labels.length];
        long max = 0;
        if (values != null) {
            for (int i = 0; i < this.values.length && i < values.length; i++) {
                this.values[i] = Math.max(0, values[i]);
                max = Math.max(max, values[i]);
            }
        }
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = Ui.dp(getContext(), 150);
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0 || values.length == 0) return;
        float padLeft = Ui.dp(getContext(), 12);
        float padRight = Ui.dp(getContext(), 12);
        float padTop = Ui.dp(getContext(), 14);
        float padBottom = Ui.dp(getContext(), 24);
        float plotW = width - padLeft - padRight;
        float plotH = height - padTop - padBottom;
        if (plotW <= 0 || plotH <= 0) return;

        // 基线 + 中线。
        canvas.drawLine(padLeft, padTop + plotH, width - padRight, padTop + plotH, gridPaint);
        canvas.drawLine(padLeft, padTop + plotH / 2f, width - padRight,
                padTop + plotH / 2f, gridPaint);

        float max = 0;
        for (float v : values) max = Math.max(max, v);
        float step = plotW / values.length;
        float radius = Ui.dp(getContext(), 4.5f);
        float zeroY = padTop + plotH;
        for (int i = 0; i < values.length; i++) {
            float x = padLeft + step * (i + 0.5f);
            float y = max <= 0 ? zeroY : zeroY - (values[i] / max) * plotH;
            if (values[i] <= 0) {
                canvas.drawCircle(x, zeroY, radius * 0.7f, emptyPaint);
            } else {
                canvas.drawCircle(x, y, radius, dotPaint);
            }
            if (i < labels.length && labels[i] != null && !labels[i].isEmpty()) {
                canvas.drawText(labels[i], x, height - Ui.dp(getContext(), 6),
                        textPaint);
            }
        }
    }
}
