package com.dsh.gamedock.ui;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.dsh.gamedock.data.Prefs;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.ui.widget.M3Switch;
import com.dsh.gamedock.ui.widget.SegmentedControl;

/** 资讯设置：独立页展示，不再以底部弹层出现。 */
public final class NewsSettingsActivity extends Activity {

    private Theme theme;
    private LinearLayout bar;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        theme = Theme.get(this);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(theme.surface);
        setContentView(root);

        LinearLayout column = Ui.column(this);
        column.setBackgroundColor(theme.surface);
        root.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        bar = Ui.row(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 16), 0);
        View back = Ui.iconButton(this, theme, Icons.of("back"), 22, theme.onSurface,
                v -> closePage());
        back.setContentDescription("返回");
        bar.addView(back, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));
        TextView title = Ui.text(this, "资讯设置", 20f, theme.onSurface, Typeface.BOLD);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = Ui.dp(this, 12);
        bar.addView(title, titleLp);
        column.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 56)));

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        LinearLayout content = Ui.column(this);
        content.setPadding(Ui.dp(this, 20), Ui.dp(this, 8),
                Ui.dp(this, 20), Ui.dp(this, 24));

        LinearLayout card = Ui.column(this);
        card.setBackground(Ui.card(this, theme));
        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 4));

        card.addView(toggleRow("新资讯通知", Prefs.get().newsNotify(),
                checked -> Prefs.get().setNewsNotify(checked)));
        card.addView(Ui.divider(this, theme));
        card.addView(toggleRow("详情页显示资讯", Prefs.get().detailNews(),
                checked -> Prefs.get().setDetailNews(checked)));
        card.addView(Ui.divider(this, theme));

        LinearLayout openRow = Ui.row(this);
        openRow.setGravity(Gravity.CENTER_VERTICAL);
        openRow.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        openRow.addView(Ui.text(this, "默认打开", 13f, theme.onSurface, Typeface.NORMAL),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        SegmentedControl openSeg = new SegmentedControl(this, theme,
                new String[]{"官网", "B站"}, Prefs.get().newsOpenBili() ? 1 : 0,
                index -> Prefs.get().setNewsOpenBili(index == 1));
        openRow.addView(openSeg, new LinearLayout.LayoutParams(
                Ui.dp(this, 150), Ui.dp(this, 44)));
        card.addView(openRow);

        content.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        Ui.listenInsets(root, (top, bottom) -> {
            bar.setPadding(Ui.dp(this, 12), top, Ui.dp(this, 16), 0);
            // 顶栏高度要加上状态栏 inset，否则标题会被状态栏压住裁掉。
            bar.getLayoutParams().height = Ui.dp(this, 56) + top;
            content.setPadding(Ui.dp(this, 20), Ui.dp(this, 8),
                    Ui.dp(this, 20), bottom + Ui.dp(this, 24));
        });

        View enter = column;
        enter.setAlpha(0f);
        enter.setTranslationY(Ui.dpF(this, 14));
        enter.animate().alpha(1f).translationY(0f)
                .setDuration(Motion.duration(220))
                .setInterpolator(Motion.STANDARD).start();
    }

    private View toggleRow(String label, boolean checked, M3Switch.OnCheckedChange onChange) {
        LinearLayout row = Ui.row(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        row.addView(Ui.text(this, label, 13f, theme.onSurface, Typeface.NORMAL),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        M3Switch sw = new M3Switch(this, theme, checked);
        sw.setOnCheckedChange(onChange);
        row.addView(sw, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 26)));
        return row;
    }

    private void closePage() {
        finish();
        overridePendingTransition(0, 0);
    }

    @Override
    public void onBackPressed() {
        closePage();
    }
}
