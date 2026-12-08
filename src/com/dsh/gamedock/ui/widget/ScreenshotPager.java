package com.dsh.gamedock.ui.widget;

import android.content.Context;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;

/**
 * 横向翻页容器：用系统滚动手感（含甩动/fling），每页是 {@link ZoomPage}。
 * 缩放为 1 时由父容器接管水平拖动，放大后由当前页自己平移。
 */
public final class ScreenshotPager extends HorizontalScrollView {

    public interface Listener {
        void onPageChanged(int index);
    }

    private final LinearLayout row;
    private Listener listener;
    private int pageWidth;
    private int current = -1;

    public ScreenshotPager(Context context) {
        super(context);
        setHorizontalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        addView(row, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void setPageWidth(int width) {
        pageWidth = width;
        for (int i = 0; i < row.getChildCount(); i++) {
            LinearLayout.LayoutParams lp =
                    (LinearLayout.LayoutParams) row.getChildAt(i).getLayoutParams();
            lp.width = width;
            lp.height = LayoutParams.MATCH_PARENT;
            row.getChildAt(i).setLayoutParams(lp);
        }
    }

    public void addPage(ZoomPage page) {
        row.addView(page, new LinearLayout.LayoutParams(
                pageWidth > 0 ? pageWidth : LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT));
    }

    public void clearPages() {
        row.removeAllViews();
        current = -1;
    }

    public int pageCount() {
        return row.getChildCount();
    }

    /** 无动画定位到某一页（进入时用）。 */
    public void jumpTo(int index) {
        if (pageWidth <= 0 || row.getChildCount() == 0) return;
        int page = Math.max(0, Math.min(row.getChildCount() - 1, index));
        scrollTo(page * pageWidth, 0);
        if (current != page) {
            current = page;
            dispatch(page);
        }
    }

    public int currentPage() {
        if (pageWidth <= 0) return 0;
        int page = Math.round((float) getScrollX() / pageWidth);
        return Math.max(0, Math.min(pageCount() - 1, page));
    }

    @Override
    protected void onScrollChanged(int l, int t, int oldl, int oldt) {
        super.onScrollChanged(l, t, oldl, oldt);
        if (pageWidth <= 0 || row.getChildCount() == 0) return;
        int page = Math.round((float) l / pageWidth);
        page = Math.max(0, Math.min(row.getChildCount() - 1, page));
        if (page != current) {
            current = page;
            dispatch(page);
        }
    }

    private void dispatch(int page) {
        if (listener != null) listener.onPageChanged(page);
    }
}
