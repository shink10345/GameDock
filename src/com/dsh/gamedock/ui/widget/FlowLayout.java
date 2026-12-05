package com.dsh.gamedock.ui.widget;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

import com.dsh.gamedock.ui.Ui;

/**
 * 自动换行布局：子视图一行放不下就换行。
 *
 * <p>资讯页的游戏筛选用它铺开——游戏再多也不用横向滑动，也不会挤成一排滑动条。</p>
 */
public final class FlowLayout extends ViewGroup {

    private final int hGap;
    private final int vGap;

    public FlowLayout(Context context) {
        super(context);
        hGap = Ui.dp(context, 10);
        vGap = Ui.dp(context, 8);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int avail = Math.max(1, width - getPaddingLeft() - getPaddingRight());
        int lineWidth = 0;
        int lineHeight = 0;
        int total = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            measureChild(child, widthMeasureSpec, heightMeasureSpec);
            int cw = child.getMeasuredWidth();
            if (lineWidth > 0 && lineWidth + hGap + cw > avail) {
                total += lineHeight + vGap;
                lineWidth = 0;
                lineHeight = 0;
            }
            lineWidth += (lineWidth > 0 ? hGap : 0) + cw;
            lineHeight = Math.max(lineHeight, child.getMeasuredHeight());
        }
        total += lineHeight;
        setMeasuredDimension(width,
                total + getPaddingTop() + getPaddingBottom());
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int avail = Math.max(1, getWidth() - getPaddingLeft() - getPaddingRight());
        int x = 0;
        int y = getPaddingTop();
        int lineHeight = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            int cw = child.getMeasuredWidth();
            if (x > 0 && x + hGap + cw > avail) {
                x = 0;
                y += lineHeight + vGap;
                lineHeight = 0;
            }
            int left = getPaddingLeft() + x + (x > 0 ? hGap : 0);
            child.layout(left, y, left + cw, y + child.getMeasuredHeight());
            x = left - getPaddingLeft() + cw;
            lineHeight = Math.max(lineHeight, child.getMeasuredHeight());
        }
    }

    @Override
    protected LayoutParams generateDefaultLayoutParams() {
        return new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
    }
}
