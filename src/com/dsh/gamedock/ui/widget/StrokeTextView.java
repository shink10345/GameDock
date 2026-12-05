package com.dsh.gamedock.ui.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.Layout;
import android.widget.TextView;

import com.dsh.gamedock.ui.Ui;

/**
 * 带描边的文字：在填充文字下面先画一圈深色轮廓。
 *
 * <p>头版封面是游戏宣传图，图上可能有自己的 logo / 标题文字，白色文字直接叠上去
 * 会糊成一片。给文字加描边能保证任何底色上都读得清，又不需要把整张图压暗。</p>
 */
public final class StrokeTextView extends TextView {

    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean strokeReady;

    public StrokeTextView(Context context) {
        super(context);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(Ui.dpF(context, 2.6f));
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        strokePaint.setColor(0xB3000000);
        strokePaint.setTextAlign(Paint.Align.LEFT);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        Layout layout = getLayout();
        if (layout == null) {
            super.onDraw(canvas);
            return;
        }
        if (!strokeReady) {
            strokePaint.setTypeface(getTypeface());
            strokeReady = true;
        }
        strokePaint.setTextSize(getTextSize());
        strokePaint.setTypeface(getTypeface());
        CharSequence text = getText();
        for (int i = 0; i < layout.getLineCount(); i++) {
            int start = layout.getLineStart(i);
            int end = layout.getLineEnd(i);
            if (end <= start) continue;
            canvas.drawText(text, start, end, layout.getLineLeft(i),
                    layout.getLineBaseline(i), strokePaint);
        }
        super.onDraw(canvas);
    }
}
