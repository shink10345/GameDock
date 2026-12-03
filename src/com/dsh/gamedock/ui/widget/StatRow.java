package com.dsh.gamedock.ui.widget;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.gamedock.core.GameStat;
import com.dsh.gamedock.core.TimeText;
import com.dsh.gamedock.ui.Ui;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.util.AppIcons;

/** 统计页“按游戏”列表行。 */
public final class StatRow extends LinearLayout {

    public StatRow(Context context, Theme theme, GameStat stat, long totalMs, int rank, Runnable onClick) {
        super(context);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(Ui.dp(context, 12), Ui.dp(context, 9), Ui.dp(context, 12), Ui.dp(context, 9));
        setMinimumHeight(Ui.dp(context, 62));
        Ui.setRipple(this, theme, 16);
        setClickable(true);
        setFocusable(true);
        if (onClick != null) setOnClickListener(v -> onClick.run());
        Ui.pressScale(this);
        setContentDescription(stat.game.title + "，时长 " + TimeText.duration(stat.totalMs)
                + "，启动 " + stat.launches + " 次");

        TextView rankView = Ui.text(context, String.valueOf(rank), 11f, theme.onSurfaceVariant, Typeface.BOLD);
        rankView.setGravity(Gravity.CENTER);
        addView(rankView, new LinearLayout.LayoutParams(Ui.dp(context, 18), Ui.dp(context, 24)));

        int iconSize = Ui.dp(context, 38);
        FrameLayout iconBox = new FrameLayout(context);
        iconBox.setBackground(Ui.rounded(context, theme.surfaceContainerLowest,12));
        iconBox.setClipToOutline(true);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(iconSize, iconSize);
        iconLp.leftMargin = Ui.dp(context, 6);
        iconLp.rightMargin = Ui.dp(context, 12);
        addView(iconBox, iconLp);
        android.graphics.Bitmap bitmap = AppIcons.load(context, stat.game.pkg, iconSize);
        if (bitmap != null) {
            ImageView icon = new ImageView(context);
            icon.setImageBitmap(bitmap);
            icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iconBox.addView(icon, new FrameLayout.LayoutParams(iconSize, iconSize));
        } else {
            TextView letter = Ui.text(context, stat.game.title.isEmpty() ? "?"
                    : stat.game.title.substring(0, 1), 16f, theme.onSurfaceVariant, Typeface.BOLD);
            letter.setGravity(Gravity.CENTER);
            iconBox.addView(letter, new FrameLayout.LayoutParams(iconSize, iconSize));
        }

        LinearLayout middle = Ui.column(context);
        TextView name = Ui.text(context, stat.game.title, 14f, theme.onSurface, Typeface.BOLD);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        middle.addView(name);
        ProgressLine line = new ProgressLine(context, theme);
        LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 3));
        lineLp.topMargin = Ui.dp(context, 7);
        middle.addView(line, lineLp);
        float share = totalMs <= 0 ? 0f : (float) stat.totalMs / totalMs;
        line.setFraction(share, true);
        addView(middle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout right = Ui.column(context);
        right.setGravity(Gravity.END);
        TextView time = Ui.text(context, TimeText.steam(stat.totalMs), 14f, theme.onSurface, Typeface.BOLD);
        time.setGravity(Gravity.END);
        time.setSingleLine(true);
        right.addView(time);
        TextView count = Ui.text(context, stat.launches + " 次", 11f, theme.onSurfaceVariant, Typeface.NORMAL);
        count.setGravity(Gravity.END);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = Ui.dp(context, 3);
        right.addView(count, clp);
        java.text.DecimalFormat nf = new java.text.DecimalFormat("0");
        // 固定 82dp 在大字体（1.3×）下会把「123.5 小时」这类数值裁掉，改成下限 82dp、可随内容变宽。
        right.setMinimumWidth(Ui.dp(context, 82));
        LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rightLp.leftMargin = Ui.dp(context, 8);
        addView(right, rightLp);
    }
}
