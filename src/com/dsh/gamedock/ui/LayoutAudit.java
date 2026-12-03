package com.dsh.gamedock.ui;

import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * 图文自检：找出被容器裁掉的文字与越界的子视图。
 *
 * <p>新增或改动图文后跑一遍（设置 → 数据 → 数据体检 → 检查图文裁切）。
 * 只做保守判断，宁可漏报也不误报：只检查单行、未设省略号的文字横向溢出，
 * 以及文字排版高度超过控件高度、子视图超出父容器且父容器开了裁剪。</p>
 */
public final class LayoutAudit {

    private static final int MAX_ITEMS = 40;

    private LayoutAudit() {
    }

    /** 返回可读的问题列表；空表示没发现裁切。 */
    public static List<String> check(View root) {
        ArrayList<String> out = new ArrayList<>();
        if (root != null) walk(root, out, 0);
        return out;
    }

    private static void walk(View view, List<String> out, int depth) {
        if (out.size() >= MAX_ITEMS || view == null || depth > 48) return;
        if (view.getVisibility() != View.VISIBLE) return;

        if (view instanceof TextView) checkText((TextView) view, out);

        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            boolean clips = group.getClipChildren();
            // 滚动容器的子视图本来就比可视区高；装饰性外溢用负 margin 或关掉 clipChildren，都不算裁切。
            boolean scrollable = view instanceof android.widget.ScrollView
                    || view instanceof android.widget.HorizontalScrollView;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (clips && !scrollable && child.getVisibility() == View.VISIBLE
                        && group.getWidth() > 0 && group.getHeight() > 0
                        && !bleeds(child)) {
                    if (child.getRight() > group.getWidth() + 3
                            || child.getBottom() > group.getHeight() + 3) {
                        add(out, "超出父容器：" + name(child) + " 在 " + name(group));
                    }
                }
                walk(child, out, depth + 1);
            }
        }
    }

    private static void checkText(TextView view, List<String> out) {
        CharSequence text = view.getText();
        if (text == null || text.length() == 0) return;
        Layout layout = view.getLayout();
        if (layout == null || layout.getLineCount() == 0) return;
        int width = view.getWidth() - view.getPaddingLeft() - view.getPaddingRight();
        int height = view.getHeight() - view.getPaddingTop() - view.getPaddingBottom();
        if (width <= 0 || height <= 0) return;

        // 容差 4px：Ui.text 关掉了字体内边距并加了行间距，单行文字会差 1–3px，属正常。
        ViewGroup.LayoutParams lp = view.getLayoutParams();
        boolean fixedHeight = lp != null && lp.height > 0;
        boolean fixedWidth = lp != null && lp.width > 0;
        // 只有“固定尺寸”的文本框才可能真的把文字裁掉；wrap_content 的高度总是按文字算出来。
        if (fixedHeight && layout.getHeight() > height + 1) {
            add(out, "文字上下被裁：" + preview(text) + "（" + name(view) + "）");
            return;
        }
        if (fixedWidth && layout.getLineCount() == 1 && view.getEllipsize() == null
                && layout.getLineWidth(0) > width + 1) {
            add(out, "文字左右被裁：" + preview(text) + "（" + name(view) + "）");
        }
    }

    /** 负 margin 是刻意的外溢（光晕、掠影），不算被裁。 */
    private static boolean bleeds(View child) {
        ViewGroup.LayoutParams lp = child.getLayoutParams();
        if (!(lp instanceof ViewGroup.MarginLayoutParams)) return false;
        ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) lp;
        return mlp.leftMargin < 0 || mlp.topMargin < 0
                || mlp.rightMargin < 0 || mlp.bottomMargin < 0;
    }

    private static void add(List<String> out, String item) {
        if (out.size() < MAX_ITEMS) out.add(item);
    }

    private static String preview(CharSequence text) {
        String value = text.toString().replace('\n', ' ');
        return value.length() <= 16 ? value : value.substring(0, 16) + "…";
    }

    private static String name(View view) {
        String name = view.getClass().getSimpleName();
        if (view.getContentDescription() != null) {
            String desc = view.getContentDescription().toString();
            return name + "(" + (desc.length() <= 10 ? desc : desc.substring(0, 10) + "…") + ")";
        }
        return name;
    }
}
