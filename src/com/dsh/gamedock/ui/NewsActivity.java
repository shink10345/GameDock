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
import com.dsh.gamedock.track.NewsDigest;
import com.dsh.gamedock.track.NewsFetcher;
import com.dsh.gamedock.track.NewsNotifier;
import com.dsh.gamedock.ui.theme.Theme;

import java.util.List;

/** 游戏资讯页：官网公告 + 官方账号动态，点开用内置 WebView 看详情。 */
public final class NewsActivity extends Activity {

    private static final String EXTRA_PKG = "pkg";
    private static final String EXTRA_GAME = "game";

    private Theme theme;
    private LinearLayout content;
    private TextView subtitle;
    private String filterPkg = "";
    private String filterGame = "";
    private String selectedGame = "";

    public static void open(Context context) {
        Intent intent = new Intent(context, NewsActivity.class);
        if (!(context instanceof Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        context.startActivity(intent);
    }

    /** 从游戏详情页进入：只看这款游戏的资讯。 */
    public static void openForGame(Context context, String pkg, String game) {
        Intent intent = new Intent(context, NewsActivity.class)
                .putExtra(EXTRA_PKG, pkg)
                .putExtra(EXTRA_GAME, game);
        if (!(context instanceof Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        theme = Theme.get(this);
        filterPkg = getIntent().getStringExtra(EXTRA_PKG);
        if (filterPkg == null) filterPkg = "";
        filterGame = getIntent().getStringExtra(EXTRA_GAME);
        if (filterGame == null) filterGame = "";
        selectedGame = filterGame;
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

        TextView title = Ui.text(this, selectedGame.isEmpty() ? "资讯" : selectedGame,
                18f, theme.onSurface, Typeface.BOLD);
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

        // 信息流上下边缘做渐隐，滚动时内容不是被硬生生切断。
        FrameLayout listHost = new FrameLayout(this);
        root.addView(listHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        listHost.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View topFade = edgeFade(true);
        FrameLayout.LayoutParams topFadeLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 18),
                Gravity.TOP);
        listHost.addView(topFade, topFadeLp);

        View bottomFade = edgeFade(false);
        FrameLayout.LayoutParams bottomFadeLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 22),
                Gravity.BOTTOM);
        listHost.addView(bottomFade, bottomFadeLp);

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
        List<NewsItem> all = Db.get(this).latestNews(300);
        java.util.LinkedHashSet<String> gameSet = new java.util.LinkedHashSet<>();
        for (NewsItem item : all) {
            if (item.game != null && !item.game.isEmpty()) gameSet.add(item.game);
        }
        List<NewsItem> items = new java.util.ArrayList<>();
        for (NewsItem item : all) {
            if (selectedGame.isEmpty() || selectedGame.equals(item.game)) items.add(item);
        }
        List<NewsDigest.Group> groups = NewsDigest.group(items);
        int unread = groupUnreadCount(groups);
        subtitle = Ui.text(this, items.isEmpty() ? "正在收集官方公告与账号动态"
                        : (unread > 0 ? unread + " 条未读 · 共 " + items.size() + " 条"
                        : "共 " + items.size() + " 条 · 已全部已读"),
                11f, theme.onSurfaceVariant, Typeface.NORMAL);
        content.addView(subtitle);

        // 资讯设置：两个开关 + 默认打开渠道，一条卡片内排好，不再堆两个胶囊。
        LinearLayout settings = Ui.column(this);
        settings.setBackground(Ui.card(this, theme));
        settings.setPadding(Ui.dp(this, 16), Ui.dp(this, 4),
                Ui.dp(this, 16), Ui.dp(this, 14));
        LinearLayout.LayoutParams setLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        setLp.topMargin = Ui.dp(this, 10);
        content.addView(settings, setLp);

        settings.addView(toggleRow("新资讯通知", Prefs.get().newsNotify(), checked -> {
            Prefs.get().setNewsNotify(checked);
        }));
        settings.addView(Ui.divider(this, theme));
        settings.addView(toggleRow("详情页显示资讯", Prefs.get().detailNews(), checked -> {
            Prefs.get().setDetailNews(checked);
        }));
        settings.addView(Ui.divider(this, theme));

        LinearLayout openRow = Ui.row(this);
        openRow.setGravity(Gravity.CENTER_VERTICAL);
        openRow.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        openRow.addView(Ui.text(this, "默认打开", 13f, theme.onSurface, Typeface.NORMAL),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        com.dsh.gamedock.ui.widget.SegmentedControl openSeg =
                new com.dsh.gamedock.ui.widget.SegmentedControl(this, theme,
                        new String[]{"官网", "B站"}, Prefs.get().newsOpenBili() ? 1 : 0,
                        index -> Prefs.get().setNewsOpenBili(index == 1));
        LinearLayout.LayoutParams segLp = new LinearLayout.LayoutParams(
                Ui.dp(this, 150), Ui.dp(this, 44));
        openRow.addView(openSeg, segLp);
        settings.addView(openRow);

        FrameLayout chipsHost = new FrameLayout(this);
        android.widget.HorizontalScrollView chipsScroll = new android.widget.HorizontalScrollView(this);
        chipsScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = Ui.row(this);
        chips.setPadding(0, Ui.dp(this, 10), Ui.dp(this, 16), 0);
        chipsScroll.addView(chips, new android.widget.HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        chipsHost.addView(chipsScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // 横向滚动的两端也做渐隐，避免标签被屏幕边缘硬切。
        View chipLeftFade = horizontalFade(true);
        chipsHost.addView(chipLeftFade, new FrameLayout.LayoutParams(
                Ui.dp(this, 14), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START));
        View chipRightFade = horizontalFade(false);
        chipsHost.addView(chipRightFade, new FrameLayout.LayoutParams(
                Ui.dp(this, 18), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END));
        LinearLayout.LayoutParams chipsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        content.addView(chipsHost, chipsLp);

        chips.addView(gameChip("全部", selectedGame.isEmpty(), () -> {
            selectedGame = "";
            render();
        }));
        for (String game : gameSet) {
            chips.addView(gameChip(game, game.equals(selectedGame), () -> {
                selectedGame = game;
                render();
            }));
        }

        if (items.isEmpty()) {
            TextView empty = Ui.text(this, filterGame.isEmpty()
                            ? "还没有资讯\n联网后会自动收集官网公告与官方账号动态。"
                            : "「" + selectedGame + "」还没有资讯\n换一个游戏或稍后再试。",
                    12f, theme.onSurfaceVariant, Typeface.NORMAL);
            empty.setGravity(Gravity.CENTER);
            empty.setLineSpacing(Ui.dp(this, 3), 1f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(this, 40);
            content.addView(empty, lp);
            return;
        }

        for (NewsDigest.Group group : groups) {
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
            TextView game = Ui.text(this, group.game, 11f, theme.primary, Typeface.BOLD);
            meta.addView(game);
            TextView source = Ui.text(this, " · " + group.sources + " · "
                            + NewsFetcher.timeText(group.publishedAt),
                    10.5f, theme.onSurfaceVariant, Typeface.NORMAL);
            meta.addView(source);
            View spacer = new View(this);
            meta.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
            if (groupUnread(group)) {
                TextView dot = Ui.text(this, "未读", 10f, theme.onPrimary,
                        Typeface.BOLD);
                dot.setPadding(Ui.dp(this, 6), Ui.dp(this, 2), Ui.dp(this, 6), Ui.dp(this, 2));
                dot.setBackground(Ui.rounded(this, theme.primary, com.dsh.gamedock.ui.M3E.SHAPE_FULL));
                meta.addView(dot);
            }
            card.addView(meta);

            TextView title = Ui.text(this, group.title, 14.5f, theme.onSurface, Typeface.BOLD);
            title.setLineSpacing(Ui.dp(this, 2), 1f);
            title.setMaxLines(3);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = Ui.dp(this, 6);
            card.addView(title, tlp);

            card.setOnClickListener(v -> {
                for (NewsItem item : group.items) Db.get(this).markNewsRead(item.id);
                NewsItem primary = group.primary(Prefs.get().newsOpenBili());
                if (primary != null) {
                    NewsLinker.open(this, primary.game, primary.title, primary.url);
                }
            });
        }
    }

    /** 横向列表两端渐隐：left=true 时左边实、右边透明。 */
    private View horizontalFade(boolean left) {
        View view = new View(this);
        android.graphics.drawable.GradientDrawable gradient =
                new android.graphics.drawable.GradientDrawable(
                        left ? android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT
                                : android.graphics.drawable.GradientDrawable.Orientation.RIGHT_LEFT,
                        new int[]{theme.surface, theme.surface & 0x00FFFFFF});
        view.setBackground(gradient);
        view.setClickable(false);
        view.setFocusable(false);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return view;
    }

    /** 信息流边缘渐隐：top=true 时从页面底色渐隐到透明，否则反过来。 */
    private View edgeFade(boolean top) {
        View view = new View(this);
        android.graphics.drawable.GradientDrawable gradient =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{theme.surface,
                                theme.surface & 0x00FFFFFF});
        if (!top) {
            gradient = new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP,
                    new int[]{theme.surface, theme.surface & 0x00FFFFFF});
        }
        view.setBackground(gradient);
        view.setClickable(false);
        view.setFocusable(false);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return view;
    }

    private View gameChip(String label, boolean selected, Runnable onClick) {
        TextView chip = Ui.text(this, label, 11f,
                selected ? theme.onPrimary : theme.onSurfaceVariant, Typeface.BOLD);
        chip.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6));
        chip.setBackground(Ui.rounded(this, selected ? theme.primary : theme.secondaryContainer,
                com.dsh.gamedock.ui.M3E.SHAPE_FULL));
        chip.setClickable(true);
        chip.setOnClickListener(v -> onClick.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = Ui.dp(this, 8);
        chip.setLayoutParams(lp);
        return chip;
    }

    private View toggleRow(String label, boolean checked,
                           com.dsh.gamedock.ui.widget.M3Switch.OnCheckedChange onChange) {
        LinearLayout row = Ui.row(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        row.addView(Ui.text(this, label, 13f, theme.onSurface, Typeface.NORMAL),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        com.dsh.gamedock.ui.widget.M3Switch sw =
                new com.dsh.gamedock.ui.widget.M3Switch(this, theme, checked);
        sw.setOnCheckedChange(onChange);
        row.addView(sw, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 26)));
        return row;
    }

    private boolean groupUnread(NewsDigest.Group group) {
        for (NewsItem item : group.items) {
            if (!item.read) return true;
        }
        return false;
    }

    private int groupUnreadCount(List<NewsDigest.Group> groups) {
        int count = 0;
        for (NewsDigest.Group group : groups) {
            if (groupUnread(group)) count++;
        }
        return count;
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
