package com.dsh.gamedock.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.dsh.gamedock.core.NewsItem;
import com.dsh.gamedock.data.Db;
import com.dsh.gamedock.data.Prefs;
import com.dsh.gamedock.track.NewsFetcher;
import com.dsh.gamedock.track.NewsNotifier;
import com.dsh.gamedock.ui.theme.Theme;

import java.util.List;

/** 游戏资讯页：官网公告 + 官方账号动态，点开用内置 WebView 看详情。 */
public final class NewsActivity extends Activity {

    private Theme theme;
    private LinearLayout content;
    private TextView subtitle;

    public static void open(Context context) {
        Intent intent = new Intent(context, NewsActivity.class);
        if (!(context instanceof Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        theme = Theme.get(this);
        build();
        content.post(this::render);
        // 打开页面只在超过节流时间时联网；手动刷新按钮才强制拉取。
        content.postDelayed(() -> com.dsh.gamedock.track.NewsFetcher.maybeRefresh(this), 400);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (content != null) render();
    }

    private void build() {
        FrameLayout window = new FrameLayout(this);
        window.setBackgroundColor(theme.surface);
        setContentView(window);
        Ui.edgeToEdge(this, theme);

        LinearLayout root = Ui.column(this);
        window.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout bar = new FrameLayout(this);
        bar.setBackgroundColor(theme.surface);
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 56)));

        View back = Ui.iconButton(this, theme, Icons.of("back"), 22, theme.onSurface, v -> finish());
        FrameLayout.LayoutParams backLp = new FrameLayout.LayoutParams(
                Ui.dp(this, 44), Ui.dp(this, 44), Gravity.START | Gravity.CENTER_VERTICAL);
        backLp.leftMargin = Ui.dp(this, 8);
        bar.addView(back, backLp);

        TextView title = Ui.text(this, "资讯", 18f, theme.onSurface, Typeface.BOLD);
        FrameLayout.LayoutParams titleLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.START | Gravity.CENTER_VERTICAL);
        titleLp.leftMargin = Ui.dp(this, 60);
        bar.addView(title, titleLp);

        View readAll = Ui.iconButton(this, theme, Icons.of("check"), 20,
                theme.onSurfaceVariant, v -> {
                    Db.get(this).markAllNewsRead();
                    render();
                    snackbar("已全部标记为已读");
                });
        FrameLayout.LayoutParams readLp = new FrameLayout.LayoutParams(
                Ui.dp(this, 44), Ui.dp(this, 44), Gravity.END | Gravity.CENTER_VERTICAL);
        readLp.rightMargin = Ui.dp(this, 52);
        bar.addView(readAll, readLp);
        readAll.setContentDescription("全部已读");

        View refresh = Ui.iconButton(this, theme, Icons.of("refresh"), 20,
                theme.onSurfaceVariant, v -> {
                    snackbar("正在刷新资讯…");
                    refreshOnline();
                });
        FrameLayout.LayoutParams refreshLp = new FrameLayout.LayoutParams(
                Ui.dp(this, 44), Ui.dp(this, 44), Gravity.END | Gravity.CENTER_VERTICAL);
        refreshLp.rightMargin = Ui.dp(this, 8);
        bar.addView(refresh, refreshLp);
        refresh.setContentDescription("刷新资讯");

        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        content = Ui.column(this);
        content.setPadding(Ui.dp(this, 20), Ui.dp(this, 4), Ui.dp(this, 20), Ui.dp(this, 28));
        scroll.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Ui.listenInsets(root, (top, bottom) -> {
            bar.setPadding(0, top, 0, 0);
            bar.getLayoutParams().height = Ui.dp(this, 56) + top;
            content.setPadding(Ui.dp(this, 20), Ui.dp(this, 4), Ui.dp(this, 20),
                    bottom + Ui.dp(this, 28));
        });
    }

    private void render() {
        content.removeAllViews();
        List<NewsItem> items = Db.get(this).latestNews(60);
        int unread = Db.get(this).unreadNews();
        subtitle = Ui.text(this, items.isEmpty() ? "正在收集官方公告与账号动态"
                        : (unread > 0 ? unread + " 条未读 · 共 " + items.size() + " 条"
                        : "共 " + items.size() + " 条 · 已全部已读"),
                11f, theme.onSurfaceVariant, Typeface.NORMAL);
        content.addView(subtitle);

        TextView notifyChip = Ui.text(this,
                Prefs.get().newsNotify() ? "通知：开" : "通知：关",
                11f, Prefs.get().newsNotify() ? theme.primary : theme.onSurfaceVariant,
                Typeface.BOLD);
        notifyChip.setPadding(Ui.dp(this, 10), Ui.dp(this, 5),
                Ui.dp(this, 10), Ui.dp(this, 5));
        notifyChip.setBackground(Ui.rounded(this, theme.secondaryContainer, com.dsh.gamedock.ui.M3E.SHAPE_FULL));
        notifyChip.setClickable(true);
        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipLp.topMargin = Ui.dp(this, 8);
        content.addView(notifyChip, chipLp);
        notifyChip.setOnClickListener(v -> {
            Prefs.get().setNewsNotify(!Prefs.get().newsNotify());
            render();
        });

        TextView detailChip = Ui.text(this,
                Prefs.get().detailNews() ? "详情页资讯：开" : "详情页资讯：关",
                11f, Prefs.get().detailNews() ? theme.primary : theme.onSurfaceVariant,
                Typeface.BOLD);
        detailChip.setPadding(Ui.dp(this, 10), Ui.dp(this, 5),
                Ui.dp(this, 10), Ui.dp(this, 5));
        detailChip.setBackground(Ui.rounded(this, theme.secondaryContainer,
                com.dsh.gamedock.ui.M3E.SHAPE_FULL));
        detailChip.setClickable(true);
        LinearLayout.LayoutParams detailLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        detailLp.topMargin = Ui.dp(this, 8);
        content.addView(detailChip, detailLp);
        detailChip.setOnClickListener(v -> {
            Prefs.get().setDetailNews(!Prefs.get().detailNews());
            render();
        });

        if (items.isEmpty()) {
            TextView empty = Ui.text(this, "还没有资讯\n联网后会自动收集官网公告与官方账号动态。",
                    12f, theme.onSurfaceVariant, Typeface.NORMAL);
            empty.setGravity(Gravity.CENTER);
            empty.setLineSpacing(Ui.dp(this, 3), 1f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(this, 40);
            content.addView(empty, lp);
            return;
        }

        for (NewsItem item : items) {
            LinearLayout card = Ui.column(this);
            card.setBackground(Ui.card(this, theme));
            card.setPadding(Ui.dp(this, 16), Ui.dp(this, 12),
                    Ui.dp(this, 16), Ui.dp(this, 12));
            card.setClickable(true);
            card.setFocusable(true);
            Ui.setRipple(card, theme, com.dsh.gamedock.ui.M3E.SHAPE_L);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(this, 10);
            content.addView(card, lp);

            LinearLayout meta = Ui.row(this);
            meta.setGravity(Gravity.CENTER_VERTICAL);
            TextView game = Ui.text(this, item.game, 11f, theme.primary, Typeface.BOLD);
            meta.addView(game);
            TextView source = Ui.text(this, " · " + item.source + " · "
                            + NewsFetcher.timeText(item.publishedAt),
                    10.5f, theme.onSurfaceVariant, Typeface.NORMAL);
            meta.addView(source);
            View spacer = new View(this);
            meta.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
            if (!item.read) {
                TextView dot = Ui.text(this, "未读", 10f, theme.onPrimary,
                        Typeface.BOLD);
                dot.setPadding(Ui.dp(this, 6), Ui.dp(this, 2), Ui.dp(this, 6), Ui.dp(this, 2));
                dot.setBackground(Ui.rounded(this, theme.primary, com.dsh.gamedock.ui.M3E.SHAPE_FULL));
                meta.addView(dot);
            }
            card.addView(meta);

            TextView title = Ui.text(this, item.title, 14.5f, theme.onSurface, Typeface.BOLD);
            title.setLineSpacing(Ui.dp(this, 2), 1f);
            title.setMaxLines(3);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = Ui.dp(this, 6);
            card.addView(title, tlp);

            card.setOnClickListener(v -> {
                Db.get(this).markNewsRead(item.id);
                NewsLinker.open(this, item.game, item.title, item.url);
            });
        }
    }

    private void refreshOnline() {
        new Thread(() -> {
            int added = NewsFetcher.fetchAll(getApplicationContext(), false);
            runOnUiThread(() -> {
                render();
                if (added > 0) snackbar("新增 " + added + " 条资讯");
            });
        }, "news-refresh").start();
    }

    private void snackbar(String message) {
        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show();
    }
}
