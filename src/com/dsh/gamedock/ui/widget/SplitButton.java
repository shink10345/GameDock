package com.dsh.gamedock.ui.widget;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.gamedock.ui.Icons;
import com.dsh.gamedock.ui.M3E;
import com.dsh.gamedock.ui.Ui;
import com.dsh.gamedock.ui.theme.Theme;

/**
 * Material 3 Expressive 分裂按钮：左侧主操作 + 右侧下拉箭头，共用一枚胶囊背景。
 * 两段各自有独立的点击区域与涟漪。
 */
public final class SplitButton extends FrameLayout {

    public SplitButton(Context context, Theme theme, String text, boolean enabled) {
        super(context);
        int h = Ui.dp(context, 54);
        setBackground(Ui.rounded(context, theme.primary, h / 2));
        setMinimumHeight(h);
        setClickable(false);

        LinearLayout row = Ui.row(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        LinearLayout main = Ui.row(context);
        main.setGravity(Gravity.CENTER);
        ImageView icon = Ui.icon(context, Icons.of("play"), 20, theme.onPrimary);
        main.addView(icon);
        View gap = new View(context);
        gap.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(context, 8), 1));
        main.addView(gap);
        TextView label = Ui.text(context, text, M3E.LABEL_LARGE, theme.onPrimary, Typeface.BOLD);
        label.setSingleLine(true);
        main.addView(label);
        row.addView(main, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));

        View divider = new View(context);
        divider.setBackgroundColor(Theme.alpha(theme.onPrimary, 0.28f));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                Math.max(1, Ui.dp(context, 0.5f)), Ui.dp(context, 24));
        dlp.rightMargin = 0;
        row.addView(divider, dlp);

        FrameLayout menu = new FrameLayout(context);
        ImageView chevron = new ImageView(context);
        chevron.setImageResource(Icons.of("expand"));
        chevron.setColorFilter(theme.onPrimary);
        menu.addView(chevron, new LayoutParams(Ui.dp(context, 22), Ui.dp(context, 22), Gravity.CENTER));
        menu.setContentDescription("更多操作");
        row.addView(menu, new LinearLayout.LayoutParams(Ui.dp(context, 56), LayoutParams.MATCH_PARENT));

        setEnabled(enabled);
        if (!enabled) {
            setAlpha(0.45f);
        }
    }

    public void setOnPrimary(View.OnClickListener listener) {
        View child = ((LinearLayout) getChildAt(0)).getChildAt(0);
        child.setOnClickListener(listener);
        Ui.setRipple(child, Theme.get(getContext()), 999);
    }

    public void setOnMenu(View.OnClickListener listener) {
        LinearLayout row = (LinearLayout) getChildAt(0);
        View menu = row.getChildAt(2);
        menu.setClickable(true);
        menu.setOnClickListener(listener);
        Ui.setRipple(menu, Theme.get(getContext()), 999);
    }
}
