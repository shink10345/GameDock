package com.dsh.gamedock.ui;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.dsh.gamedock.core.NewsItem;
import com.dsh.gamedock.data.Db;
import com.dsh.gamedock.data.Prefs;
import com.dsh.gamedock.track.NewsDigest;
import com.dsh.gamedock.track.NewsFetcher;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.ui.widget.A11y;
import com.dsh.gamedock.ui.widget.M3Button;
import com.dsh.gamedock.ui.widget.Skeleton;
import com.dsh.gamedock.util.NewsImages;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * 游戏资讯页：官网公告 + 官方账号动态。
 *
 * <p>信息流结构：顶栏（标题/未读统计/刷新/已读/更多）→ 筛选芯片 → 按日期分组的 16:9 大图动态流卡片。
 * 仅使用当前资讯自身符合横幅规范的头图（16:9 封面 + 来源徽标 + 未读红点 + 元信息 + 标题 + 摘要）；
 * 无头图、图片比例不符或加载失败时退回紧凑文字卡，不硬凑封面。</p>
 */
public final class NewsActivity extends Activity {

    private static final String EXTRA_PKG = "pkg";
    private static final String EXTRA_GAME = "game";
    private static final int PAGE_LIMIT = 300;
    /** 手动刷新的冷却时间：连点不会重复抓取。 */
    private static final long REFRESH_COOLDOWN_MS = 8000L;
    /** 封面叠加层配色：深色半透明底 + 白色徽标字 + 鲜红未读点（白边），亮/暗封面下均清晰。 */
    private static final int OVERLAY_BADGE_BG = 0xB312141A;
    private static final int OVERLAY_BADGE_STROKE = 0x24FFFFFF;
    private static final int DARK_CARD_STROKE = 0x14FFFFFF;
    private static final int UNREAD_DOT_COLOR = 0xFFE5484D;
    /** 16:9 封面垂直裁切焦点：原生 16:9 封面完整展示，略高图（如 4:3）轻微偏上避免切头。 */
    private static final float COVER_FOCUS_Y = 0.42f;
    private static final Typeface TYPEFACE_MEDIUM =
            Typeface.create("sans-serif-medium", Typeface.NORMAL);

    private Theme theme;
    private FrameLayout windowRoot;
    private View snackView;
    private int bottomInset;
    private LinearLayout list;
    private com.dsh.gamedock.ui.widget.FlowLayout chipsRow;
    private TextView subtitle;
    private ImageView refreshIcon;
    private FrameLayout refreshBox;
    private View readAllBox;
    private long lastRefreshAt;
    private ScrollView scroll;
    private final List<View> cardViews = new ArrayList<>();
    private final List<CardHolder> cardHolders = new ArrayList<>();
    private final List<String> cardGames = new ArrayList<>();
    private final List<Boolean> cardUnreadList = new ArrayList<>();
    private final List<Integer> cardHeaderIdx = new ArrayList<>();
    private final List<View> headerViews = new ArrayList<>();
    private final List<TextView> chipViews = new ArrayList<>();
    private final List<String> chipKeys = new ArrayList<>();
    private final LinkedHashSet<String> lastGameSet = new LinkedHashSet<>();
    private TextView emptyFilterMain;
    private boolean animateFilter;
    private boolean filterDirtyOnResume;
    private TextView emptyFilterSub;
    private int lastUnreadTotal;
    private int lastUnreadCount;
    private String lastSubtitle = "";
    private final Runnable restoreSubtitle = () -> {
        if (subtitle != null) subtitle.setText(lastSubtitle);
    };
    private boolean visibleCheckPosted;
    private final Runnable visibleCheckTask = this::updateVisibleCovers;

    private String filterGame = "";
    private String selectedGame = "";
    private boolean unreadOnly;
    private boolean refreshing;
    private boolean loadedOnce;
    private boolean firstRender = true;
    private ValueAnimator skeletonAnim;
    /** 等窗口真正可见再播的入场卡片。 */
    private final List<View> enterQueue = new ArrayList<>();
    private boolean enterPending;
    private final java.util.concurrent.ExecutorService io =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private volatile boolean destroyed;
    private int renderToken;
    private int renderGen;
    private final SimpleDateFormat fmtMonthDay = new SimpleDateFormat("M 月 d 日", Locale.CHINA);
    private final SimpleDateFormat fmtHourMin = new SimpleDateFormat("HH:mm", Locale.CHINA);
    private final SimpleDateFormat fmtShortDate = new SimpleDateFormat("MM-dd", Locale.CHINA);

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
        filterGame = nz(getIntent().getStringExtra(EXTRA_GAME));
        selectedGame = filterGame;
        build();
        list.post(this::render);
        // 首次自动抓取没有回调：2.5 秒后若仍空，从骨架切到空态，避免一直转圈。
        list.postDelayed(() -> {
            if (!destroyed && !loadedOnce) {
                loadedOnce = true;
                render();
            }
        }, 2500);
        // 打开页面只在超过节流时间时联网；手动刷新按钮才强制拉取。
        list.postDelayed(() -> {
            if (!destroyed) NewsFetcher.maybeRefresh(this);
        }, 400);
        list.postDelayed(() -> {
            if (!destroyed && !isFinishing()) maybePromptBiliLogin();
        }, 600);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (filterDirtyOnResume) {
            filterDirtyOnResume = false;
            if (unreadOnly && lastUnreadTotal <= 0) {
                unreadOnly = false;
            }
            updateChips();
            updateReadAllState();
            applyFilter();
        }
        // 首次进入由 onCreate 的 post(render) 负责播放入场动画；
        // 之后从详情返回时，放后台检查未读数，有变化再重建列表。
        if (list != null && !firstRender) {
            final int expected = lastUnreadCount;
            io.execute(() -> {
                int current = Db.get(this).unreadNewsCount();
                if (current != expected) {
                    runOnUiThread(() -> {
                        if (!destroyed && !isFinishing()) render();
                    });
                }
            });
        }
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        if (skeletonAnim != null) {
            skeletonAnim.cancel();
            skeletonAnim = null;
        }
        if (scroll != null) scroll.removeCallbacks(visibleCheckTask);
        cleanupHolders();
        if (subtitle != null) subtitle.removeCallbacks(restoreSubtitle);
        io.shutdownNow();
        super.onDestroy();
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    /** 首次进资讯页提醒登录 B 站（不强制，只提醒一次）。 */
    private void maybePromptBiliLogin() {
        Prefs prefs = Prefs.get();
        if (!prefs.biliCookie().isEmpty() || prefs.biliPrompted()) return;
        prefs.setBiliPrompted(true);
        new com.dsh.gamedock.ui.widget.M3Dialog(this, theme, "登录 B 站账号？",
                "登录后资讯抓取不会被匿名风控限制，部分游戏的内容和封面也能正常加载。不登录也能正常使用。",
                "以后再说", "去登录", () -> BiliLoginActivity.open(this)).show();
    }

    // ------------------------------------------------------------------
    // 骨架
    // ------------------------------------------------------------------

    private void build() {
        windowRoot = new FrameLayout(this);
        windowRoot.setBackgroundColor(theme.surface);
        setContentView(windowRoot);
        Ui.edgeToEdge(this, theme);

        LinearLayout root = Ui.column(this);
        windowRoot.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout bar = Ui.row(this);
        bar.setBackgroundColor(theme.surface);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), 0);
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 56)));

        View back = Ui.iconButton(this, theme, Icons.of("back"), 22, theme.onSurface, v -> finish());
        back.setContentDescription("返回");
        bar.addView(back, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));

        // 标题 + 副标题自适应剩余宽度，右侧三个按钮顺序排列，不再用硬编码 margin 防挤撞。
        LinearLayout titleBlock = Ui.column(this);
        titleBlock.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = Ui.text(this, "资讯", 21f, theme.onSurface, Typeface.BOLD);
        title.setSingleLine(true);
        titleBlock.addView(title);
        subtitle = Ui.text(this, "", 12f, theme.onSurfaceVariant, Typeface.NORMAL);
        subtitle.setSingleLine(true);
        titleBlock.addView(subtitle);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = Ui.dp(this, 8);
        titleLp.rightMargin = Ui.dp(this, 4);
        bar.addView(titleBlock, titleLp);

        refreshBox = Ui.iconButton(this, theme, Icons.of("refresh"), 20,
                theme.onSurfaceVariant, v -> refreshOnline());
        refreshBox.setContentDescription("刷新资讯");
        refreshIcon = (ImageView) ((ViewGroup) refreshBox).getChildAt(0);
        bar.addView(refreshBox, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));

        readAllBox = Ui.iconButton(this, theme, Icons.of("check"), 20,
                theme.onSurfaceVariant, v -> confirmMarkAllRead());
        readAllBox.setContentDescription("全部标为已读");
        readAllBox.setOnLongClickListener(v -> {
            showSnack("全部标为已读", null, null);
            return true;
        });
        bar.addView(readAllBox, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));

        FrameLayout moreBox = Ui.iconButton(this, theme, Icons.of("more"), 20,
                theme.onSurfaceVariant, v -> openMoreMenu());
        moreBox.setContentDescription("更多选项");
        bar.addView(moreBox, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));

        // 筛选行固定在顶栏下，不随列表滚走。
        // 游戏筛选铺开成多行（自动换行），游戏再多也不用横向滑动。
        chipsRow = new com.dsh.gamedock.ui.widget.FlowLayout(this);
        chipsRow.setPadding(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 6));
        root.addView(chipsRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOnScrollChangeListener((v, sx, sy, osx, osy) -> scheduleVisibleLoad());
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        list = Ui.column(this);
        list.setPadding(Ui.dp(this, 16), Ui.dp(this, 0), Ui.dp(this, 16), Ui.dp(this, 28));
        scroll.addView(list, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Ui.listenInsets(root, (top, bottom) -> {
            bottomInset = bottom;
            bar.setPadding(Ui.dp(this, 8), top, Ui.dp(this, 8), 0);
            bar.getLayoutParams().height = Ui.dp(this, 56) + top;
            bar.requestLayout();
            list.setPadding(Ui.dp(this, 16), Ui.dp(this, 0), Ui.dp(this, 16),
                    bottom + Ui.dp(this, 28));
        });
    }

    /** 溢出菜单：同时提供文字版「全部标为已读」与「资讯设置」，避免顶栏 ✓ 图标语义不直观。 */
    private void openMoreMenu() {
        com.dsh.gamedock.ui.widget.Sheet sheet =
                new com.dsh.gamedock.ui.widget.Sheet(this, theme, "资讯");
        LinearLayout content = sheet.content();

        String readSub = lastUnreadTotal > 0
                ? "将 " + lastUnreadTotal + " 条未读标为已读"
                : "当前没有未读资讯";
        com.dsh.gamedock.ui.widget.ListRow readRow = new com.dsh.gamedock.ui.widget.ListRow(this, theme)
                .icon(Icons.of("check"), lastUnreadTotal > 0 ? theme.onSurface : theme.onSurfaceVariant)
                .title("全部标为已读")
                .subtitle(readSub)
                .clickable(() -> {
                    sheet.dismiss();
                    confirmMarkAllRead();
                });
        if (lastUnreadTotal <= 0) readRow.setAlpha(0.5f);
        content.addView(readRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        content.addView(Ui.divider(this, theme));

        com.dsh.gamedock.ui.widget.ListRow settingsRow = new com.dsh.gamedock.ui.widget.ListRow(this, theme)
                .icon(Icons.of("settings"), theme.onSurface)
                .title("资讯设置")
                .subtitle("抓取来源、刷新频率与 B 站登录")
                .chevron()
                .clickable(() -> {
                    sheet.dismiss();
                    openSettings();
                });
        content.addView(settingsRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        sheet.show();
    }

    /** 游戏筛选：底部弹出面板，专管按游戏筛选（与顶部「未读」开关正交组合）。 */
    private void openFilterSheet() {
        com.dsh.gamedock.ui.widget.Sheet sheet =
                new com.dsh.gamedock.ui.widget.Sheet(this, theme, "按游戏筛选");
        LinearLayout content = sheet.content();
        addFilterRow(content, "全部游戏", selectedGame.isEmpty(), sheet);
        for (String game : lastGameSet) {
            addFilterRow(content, game, game.equals(selectedGame), sheet);
        }
        sheet.show();
    }

    private void addFilterRow(LinearLayout content, String label, boolean current,
                              com.dsh.gamedock.ui.widget.Sheet sheet) {
        com.dsh.gamedock.ui.widget.ListRow row =
                new com.dsh.gamedock.ui.widget.ListRow(this, theme)
                        .title(label)
                        .clickable(() -> {
                            selectedGame = "全部游戏".equals(label) ? "" : label;
                            animateFilter = true;
                            applyFilter();
                            updateChips();
                            sheet.dismiss();
                        });
        if (current) row.status("当前", theme.primary);
        content.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    // ------------------------------------------------------------------
    // 渲染
    // ------------------------------------------------------------------

    private void render() {
        final int token = ++renderToken;
        io.execute(() -> {
            Db db = Db.get(this);
            List<NewsItem> all = db.latestNews(PAGE_LIMIT);
            int rawUnread = db.unreadNewsCount();
            List<NewsDigest.Group> groups = NewsDigest.group(all);
            LinkedHashSet<String> pkgs = new LinkedHashSet<>();
            for (NewsDigest.Group g : groups) {
                if (!g.items.isEmpty()) {
                    String p = g.items.get(0).pkg;
                    if (p != null && !p.isEmpty()) pkgs.add(p);
                }
            }
            com.dsh.gamedock.util.AppIcons.prefetch(this, pkgs, Ui.dp(this, 18));
            runOnUiThread(() -> {
                if (destroyed || isFinishing() || token != renderToken) return;
                applyRender(all, groups, rawUnread);
            });
        });
    }

    private void applyRender(List<NewsItem> all, List<NewsDigest.Group> groups, int rawUnread) {
        renderGen++;
        if (skeletonAnim != null) {
            skeletonAnim.cancel();
            skeletonAnim = null;
        }
        cleanupHolders();
        boolean enter = firstRender;
        firstRender = false;
        enterQueue.clear();
        enterPending = false;

        // 离屏构建新列表再整体替换：原地 removeAllViews + 重建会让 ScrollView
        // 中间闪出一帧空白，刷新完成时看起来就是「闪一下」。
        LinearLayout old = list;
        LinearLayout fresh = Ui.column(this);
        fresh.setPadding(old.getPaddingLeft(), old.getPaddingTop(),
                old.getPaddingRight(), old.getPaddingBottom());
        if (old.getLayoutParams() != null) fresh.setLayoutParams(old.getLayoutParams());
        list = fresh;
        try {
            renderContent(enter, all, groups, rawUnread);
        } finally {
            swapList(old, fresh);
        }
    }

    private void swapList(LinearLayout old, LinearLayout fresh) {
        ViewGroup parent = old.getParent() instanceof ViewGroup
                ? (ViewGroup) old.getParent() : null;
        if (parent == null) return;
        int scrollY = scroll == null ? 0 : scroll.getScrollY();
        parent.removeView(old);
        parent.addView(fresh);
        // 布局完成或筛选/回退改变高度时重算可视区间，确保首屏只加载可见附近封面。
        fresh.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (b - t != ob - ot || r - l != or - ol) scheduleVisibleLoad();
        });
        // 同步滚动：post 到下一帧会让内容先回顶部再跳回来，看起来又是一次闪。
        if (scroll != null) scroll.scrollTo(0, scrollY);
        scheduleVisibleLoad();
    }

    private void renderContent(boolean enter, List<NewsItem> all,
                               List<NewsDigest.Group> groups, int rawUnread) {
        LinkedHashSet<String> gameSet = new LinkedHashSet<>();
        for (NewsItem item : all) {
            if (item.game != null && !item.game.isEmpty()) gameSet.add(item.game);
        }
        // 已配置来源的游戏即使暂时没抓到内容，也出现在筛选里（如蓝色星原）。
        for (String configured : NewsFetcher.configuredGames()) {
            if (configured != null && !configured.isEmpty()) gameSet.add(configured);
        }

        int unreadTotal = 0;
        for (NewsDigest.Group g : groups) {
            if (groupUnread(g)) unreadTotal++;
        }
        lastUnreadCount = rawUnread;
        if (unreadOnly && unreadTotal == 0) {
            // 未读清空后自动退出未读筛选，避免停在空列表里。
            unreadOnly = false;
        }
        buildChips(gameSet, unreadTotal);

        cardViews.clear();
        cardHolders.clear();
        cardGames.clear();
        cardUnreadList.clear();
        cardHeaderIdx.clear();
        headerViews.clear();

        // 数据整体为空：骨架 / 空态，不建卡片。
        if (groups.isEmpty()) {
            lastSubtitle = !loadedOnce ? "正在收集官方公告与账号动态" : "暂无资讯";
            subtitle.setText(lastSubtitle);
            if (!loadedOnce && all.isEmpty()) {
                renderSkeleton();
            } else {
                renderEmpty(true, false);
            }
            return;
        }

        // 一次性建好全部卡片，之后筛选只切可见性——不重建列表，标签切换才不会闪。
        String lastDay = null;
        int entered = 0;
        for (NewsDigest.Group group : groups) {
            String day = dayLabel(group.publishedAt);
            boolean newDay = !day.equals(lastDay);
            if (newDay) {
                View header = dayHeader(day);
                list.addView(header);
                headerViews.add(header);
                lastDay = day;
            }
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            // 日期分组头下方首张卡不叠加 topMargin；同组后续卡间距 14dp。
            cardLp.topMargin = newDay ? 0 : Ui.dp(this, 14);
            int cardIndex = cardHolders.size();
            CardHolder holder = newsCard(group, cardIndex);
            View card = holder.wrap;
            list.addView(card, cardLp);
            cardViews.add(card);
            cardHolders.add(holder);
            cardGames.add(group.game);
            cardUnreadList.add(holder.unread);
            cardHeaderIdx.add(headerViews.size() - 1);
            // 首屏只给前 8 张做淡入，不做纵向位移（避免打开页面时上跳）。
            if (enter && entered < 8) {
                card.setAlpha(0f);
                card.setTranslationY(0f);
                enterQueue.add(card);
                entered++;
            }
        }
        list.addView(buildFilterEmpty());
        applyFilter();
        scheduleEnter();
    }

    /**
     * 等窗口拿到焦点再播：onCreate 里 post 的渲染常早于首帧可见，
     * 直接 animate 会在窗口还没画出来时跑完，看起来就是「闪现」。
     */
    private void scheduleEnter() {
        if (enterQueue.isEmpty()) return;
        enterPending = true;
        list.post(() -> {
            if (enterPending && hasWindowFocus()) startEnter();
        });
        // 兜底：焦点回调没来时也不让卡片一直透明。
        list.postDelayed(this::startEnter, 900);
    }

    private void startEnter() {
        if (!enterPending) return;
        enterPending = false;
        int i = 0;
        for (View card : enterQueue) {
            card.animate().alpha(1f).translationY(0f)
                    .setStartDelay(Motion.delay(i * 26L))
                    .setDuration(Motion.duration(260))
                    .setInterpolator(Motion.STANDARD)
                    .start();
            i++;
        }
        enterQueue.clear();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && enterPending) startEnter();
    }

    /** 筛选后无内容时的占位（常驻列表末尾，平时隐藏）。 */
    private View buildFilterEmpty() {
        LinearLayout box = Ui.column(this);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(0, Ui.dp(this, 48), 0, Ui.dp(this, 24));
        emptyFilterMain = Ui.text(this, "", 15f, theme.onSurface, Typeface.BOLD);
        emptyFilterMain.setGravity(Gravity.CENTER);
        box.addView(emptyFilterMain);
        emptyFilterSub = Ui.text(this, "", 12f, theme.onSurfaceVariant, Typeface.NORMAL);
        emptyFilterSub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(this, 6);
        box.addView(emptyFilterSub, slp);
        box.setVisibility(View.GONE);
        return box;
    }

    /** 按当前筛选切换卡片可见性，并更新副标题 / 空态与懒加载窗口。 */
    private void applyFilter() {
        // 只有用户点标签才播淡入；数据重建后的首次应用直接显示（首屏另有入场动画）。
        boolean animate = animateFilter;
        animateFilter = false;
        int animIndex = 0;
        int[] visible = new int[headerViews.size()];
        int visibleCount = 0;
        int unreadVisible = 0;
        int cardGap = Ui.dp(this, 14);
        for (int i = 0; i < cardViews.size(); i++) {
            View card = cardViews.get(i);
            boolean wasVisible = card.getVisibility() == View.VISIBLE;
            boolean show = (selectedGame.isEmpty() || selectedGame.equals(cardGames.get(i)))
                    && (!unreadOnly || cardUnreadList.get(i));
            if (show) {
                int headerIdx = cardHeaderIdx.get(i);
                // 动态对齐组内首张可见卡的顶部间距，避免筛选隐藏原首卡后在日期头下留出双倍空隙。
                LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) card.getLayoutParams();
                int wantTop = visible[headerIdx] == 0 ? 0 : cardGap;
                if (lp != null && lp.topMargin != wantTop) {
                    lp.topMargin = wantTop;
                    card.setLayoutParams(lp);
                }
                card.setVisibility(View.VISIBLE);
                if (animate && !wasVisible && animIndex < 10) {
                    // 只对新出现的前 10 张做淡入，不做纵向位移：整体都是新内容时全量动画会掉帧。
                    card.animate().cancel();
                    card.setAlpha(0f);
                    card.setTranslationY(0f);
                    card.animate().alpha(1f)
                            .setStartDelay(Motion.delay(animIndex * 18L))
                            .setDuration(Motion.duration(200))
                            .setInterpolator(Motion.STANDARD)
                            .start();
                    animIndex++;
                } else if (!wasVisible) {
                    card.animate().cancel();
                    card.setAlpha(1f);
                    card.setTranslationY(0f);
                }
                visible[headerIdx]++;
                visibleCount++;
                if (cardUnreadList.get(i)) unreadVisible++;
            } else {
                card.animate().cancel();
                card.setVisibility(View.GONE);
                if (i < cardHolders.size()) cardHolders.get(i).cancelPendingLoad();
            }
        }
        for (int i = 0; i < headerViews.size(); i++) {
            headerViews.get(i).setVisibility(visible[i] > 0 ? View.VISIBLE : View.GONE);
        }
        boolean none = visibleCount == 0;
        if (emptyFilterMain != null) {
            emptyFilterMain.setText(unreadOnly ? "没有未读资讯" : "这个筛选下没有资讯");
            emptyFilterSub.setText(unreadOnly ? "切回「全部」看看历史资讯" : "");
            View box = (View) emptyFilterMain.getParent();
            if (box != null) box.setVisibility(none ? View.VISIBLE : View.GONE);
        }
        updateSubtitleText(none, visibleCount, unreadVisible);
        scheduleVisibleLoad();
    }

    private void updateSubtitleFromCurrentState() {
        int visibleCount = 0;
        int unreadVisible = 0;
        for (int i = 0; i < cardViews.size(); i++) {
            if (cardViews.get(i).getVisibility() == View.VISIBLE) {
                visibleCount++;
                if (cardUnreadList.get(i)) unreadVisible++;
            }
        }
        updateSubtitleText(visibleCount == 0, visibleCount, unreadVisible);
    }

    private void updateSubtitleText(boolean none, int visibleCount, int unreadVisible) {
        String scope = selectedGame.isEmpty() ? "全部" : selectedGame;
        String sub;
        if (none) {
            sub = unreadOnly ? "没有未读资讯" : "暂无资讯";
        } else if (unreadVisible > 0) {
            sub = scope + " · " + unreadVisible + " 条未读 · 共 " + visibleCount + " 条";
        } else {
            sub = scope + " · 共 " + visibleCount + " 条";
        }
        lastSubtitle = sub;
        if (subtitle != null) subtitle.setText(sub);
    }

    /** 顶部 ✓ 按钮随未读数启用或置灰，避免 0 未读时产生无效点击。 */
    private void updateReadAllState() {
        if (readAllBox == null) return;
        boolean hasUnread = lastUnreadTotal > 0;
        readAllBox.setEnabled(hasUnread);
        readAllBox.setAlpha(hasUnread ? 1f : 0.35f);
    }

    private void confirmMarkAllRead() {
        if (lastUnreadTotal <= 0) {
            showSnack("当前没有未读资讯", null, null);
            return;
        }
        new com.dsh.gamedock.ui.widget.M3Dialog(this, theme,
                "将 " + lastUnreadTotal + " 条标为已读？",
                "之后仍可在「全部」里翻看，也可以在下方提示中撤销。",
                "取消", "标为已读", this::executeMarkAllRead).show();
    }

    /** 全部标已读：先记录未读 ID 快照供撤销，再原地平滑过渡并弹带「撤销」的 Snackbar。 */
    private void executeMarkAllRead() {
        final int expectedGen = renderGen;
        final int prevUnreadTotal = lastUnreadTotal;
        final int prevUnreadCount = lastUnreadCount;
        final boolean prevUnreadOnly = unreadOnly;
        final List<Integer> affectedCards = new ArrayList<>();
        final List<List<String>> affectedItemIds = new ArrayList<>();
        for (int i = 0; i < cardHolders.size(); i++) {
            CardHolder h = cardHolders.get(i);
            if (!h.unread) continue;
            affectedCards.add(i);
            List<String> ids = new ArrayList<>();
            for (NewsItem item : h.group.items) {
                if (!item.read) ids.add(item.id);
            }
            affectedItemIds.add(ids);
        }
        io.execute(() -> {
            Db db = Db.get(this);
            final List<String> dbUnreadIds = db.unreadNewsIds();
            db.markAllNewsRead();
            runOnUiThread(() -> {
                if (destroyed || isFinishing()) return;
                if (renderGen != expectedGen) {
                    render();
                    showSnack("已将 " + prevUnreadTotal + " 条标为已读", "撤销",
                            () -> undoMarkAllRead(dbUnreadIds, expectedGen, affectedCards,
                                    affectedItemIds, prevUnreadTotal, prevUnreadCount, prevUnreadOnly));
                    return;
                }
                for (int idx : affectedCards) {
                    if (idx < 0 || idx >= cardHolders.size()) continue;
                    CardHolder h = cardHolders.get(idx);
                    for (NewsItem item : h.group.items) item.read = true;
                    cardUnreadList.set(idx, false);
                    h.animateMarkRead();
                }
                lastUnreadTotal = 0;
                lastUnreadCount = 0;
                filterDirtyOnResume = false;
                if (unreadOnly) {
                    unreadOnly = false;
                    animateFilter = true;
                }
                updateChips();
                updateReadAllState();
                applyFilter();
                showSnack("已将 " + prevUnreadTotal + " 条标为已读", "撤销",
                        () -> undoMarkAllRead(dbUnreadIds, expectedGen, affectedCards,
                                affectedItemIds, prevUnreadTotal, prevUnreadCount, prevUnreadOnly));
            });
        });
    }

    private void undoMarkAllRead(List<String> dbUnreadIds, int expectedGen,
                                 List<Integer> affectedCards, List<List<String>> affectedItemIds,
                                 int prevUnreadTotal, int prevUnreadCount, boolean prevUnreadOnly) {
        io.execute(() -> {
            Db.get(this).markNewsUnread(dbUnreadIds);
            runOnUiThread(() -> {
                if (destroyed || isFinishing()) return;
                if (renderGen != expectedGen) {
                    render();
                    showSnack("已撤销", null, null);
                    return;
                }
                for (int k = 0; k < affectedCards.size(); k++) {
                    int idx = affectedCards.get(k);
                    if (idx < 0 || idx >= cardHolders.size()) continue;
                    CardHolder h = cardHolders.get(idx);
                    List<String> ids = affectedItemIds.get(k);
                    for (NewsItem item : h.group.items) {
                        if (ids.contains(item.id)) item.read = false;
                    }
                    cardUnreadList.set(idx, true);
                    h.animateMarkUnread();
                }
                lastUnreadTotal = prevUnreadTotal;
                lastUnreadCount = prevUnreadCount;
                if (prevUnreadOnly) {
                    unreadOnly = true;
                    animateFilter = true;
                }
                updateChips();
                updateReadAllState();
                applyFilter();
                showSnack("已撤销", null, null);
            });
        });
    }

    /** 应用内 M3 Snackbar：支持可选操作按钮（如「撤销」），动效与主界面一致。 */
    private void showSnack(String message, String actionLabel, Runnable onAction) {
        if (destroyed || windowRoot == null) return;
        dismissSnackImmediate();

        LinearLayout bar = Ui.row(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(Ui.rounded(this, theme.inverseSurface, M3E.SHAPE_S));
        bar.setPadding(Ui.dp(this, 16), Ui.dp(this, 10),
                Ui.dp(this, actionLabel != null ? 10 : 16), Ui.dp(this, 10));
        bar.setElevation(Ui.dp(this, 6));
        bar.setAlpha(0f);
        bar.setTranslationY(Ui.dp(this, 16));

        TextView msg = Ui.text(this, message, 13f, theme.inverseOnSurface, Typeface.NORMAL);
        bar.addView(msg, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (actionLabel != null && onAction != null) {
            TextView act = Ui.text(this, actionLabel, 13f, theme.primaryContainer, Typeface.BOLD);
            act.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6));
            act.setClickable(true);
            act.setFocusable(true);
            Ui.setRipple(act, theme.primaryContainer, M3E.SHAPE_FULL);
            act.setOnClickListener(v -> {
                dismissSnackImmediate();
                onAction.run();
            });
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            alp.leftMargin = Ui.dp(this, 8);
            bar.addView(act, alp);
        }

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        lp.leftMargin = Ui.dp(this, 16);
        lp.rightMargin = Ui.dp(this, 16);
        lp.bottomMargin = bottomInset + Ui.dp(this, 16);
        snackView = bar;
        windowRoot.addView(bar, lp);

        bar.animate().alpha(1f).translationY(0f)
                .setDuration(Motion.duration(200))
                .setInterpolator(Motion.EMPHASIZED)
                .start();
        long holdMs = actionLabel != null ? 4500L : 2600L;
        bar.postDelayed(() -> {
            if (snackView == bar) {
                bar.animate().alpha(0f).translationY(Ui.dp(this, 10))
                        .setDuration(Motion.duration(180))
                        .withEndAction(() -> {
                            if (snackView == bar) dismissSnackImmediate();
                        }).start();
            }
        }, holdMs);
    }

    private void dismissSnackImmediate() {
        if (snackView != null && windowRoot != null) {
            snackView.animate().cancel();
            windowRoot.removeView(snackView);
            snackView = null;
        }
    }

    private void buildChips(LinkedHashSet<String> gameSet, int unreadTotal) {
        lastGameSet.clear();
        lastGameSet.addAll(gameSet);
        // 固定「全部 / 未读 / 筛选」三枚芯片：未读为 0 时置灰不消失，避免行内跳动。
        List<String> keys = new ArrayList<>();
        keys.add("ALL");
        keys.add("UNREAD");
        keys.add("PICK");
        lastUnreadTotal = unreadTotal;
        if (!keys.equals(chipKeys)) {
            chipKeys.clear();
            chipKeys.addAll(keys);
            chipViews.clear();
            chipsRow.removeAllViews();
            for (String key : keys) {
                TextView chip = makeChip(key);
                chipsRow.addView(chip, chipParams());
                chipViews.add(chip);
            }
        }
        updateChips();
        updateReadAllState();
    }

    private void updateChips() {
        for (int i = 0; i < chipViews.size(); i++) {
            String key = chipKeys.get(i);
            boolean selected;
            boolean enabled = true;
            String label;
            if ("ALL".equals(key)) {
                label = "全部";
                // 未读筛选或按游戏筛选开着时「全部」不同时高亮。
                selected = selectedGame.isEmpty() && !unreadOnly;
            } else if ("UNREAD".equals(key)) {
                // 未读数只保留在副标题一处，避免与 chip 重复计数。
                label = "未读";
                selected = unreadOnly;
                enabled = lastUnreadTotal > 0 || unreadOnly;
            } else {
                label = selectedGame.isEmpty() ? "筛选" : "筛选 · " + selectedGame;
                selected = !selectedGame.isEmpty();
            }
            TextView chip = chipViews.get(i);
            chip.setText(label);
            chip.setEnabled(enabled);
            chip.setAlpha(enabled ? 1f : 0.42f);
            chip.setTextColor(selected ? theme.onPrimary : theme.onSurface);
            chip.setBackground(selected
                    ? Ui.rounded(this, theme.primary, M3E.SHAPE_FULL)
                    : Ui.rounded(this, theme.surfaceContainerHigh, M3E.SHAPE_FULL));
            chip.setSelected(selected);
        }
    }

    private TextView makeChip(String key) {
        // 更大的点击区域：13sp、左右 16dp、上下 9dp，最小高度 36dp。
        TextView chip = Ui.text(this, "", 13f, theme.onSurface, Typeface.BOLD);
        chip.setPadding(Ui.dp(this, 16), Ui.dp(this, 9), Ui.dp(this, 16), Ui.dp(this, 9));
        chip.setMinimumHeight(Ui.dp(this, 36));
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setClickable(true);
        chip.setOnClickListener(v -> {
            if ("ALL".equals(key)) {
                // 点「全部」同时退出未读筛选和游戏筛选。
                selectedGame = "";
                unreadOnly = false;
            } else if ("UNREAD".equals(key)) {
                if (!unreadOnly && lastUnreadTotal <= 0) return;
                unreadOnly = !unreadOnly;
            } else {
                openFilterSheet();
                return;
            }
            // 只在已有卡片上切可见性：不重建列表，也就不会闪；
            // 新出现的卡片做一次轻淡入。
            animateFilter = true;
            applyFilter();
            updateChips();
        });
        Ui.pressScale(chip);
        return chip;
    }

    private LinearLayout.LayoutParams chipParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        return lp;
    }

    private View dayHeader(String label) {
        TextView tv = Ui.text(this, label, 12f, theme.onSurfaceVariant, Typeface.NORMAL);
        tv.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 6));
        tv.setIncludeFontPadding(false);
        return tv;
    }

    /** 资讯卡片底色：20dp（M3E large）圆角 + 轻描边，浅色白卡/深色高对比表面。 */
    private Drawable newsCardBackground() {
        if (theme.dark) {
            return Ui.roundedStroke(this, theme.surfaceContainerHigh,
                    M3E.SHAPE_L, DARK_CARD_STROKE, 1f);
        }
        return Ui.roundedStroke(this, theme.surfaceContainerLowest,
                M3E.SHAPE_L, Theme.alpha(theme.outlineVariant, 0.75f), 1f);
    }

    /** 标题色：未读用主文字色；已读降灰（深色 62% / 浅色 56% 兼顾层次与可读性）。 */
    private int titleColor(boolean unread) {
        return unread ? theme.onSurface : Theme.alpha(theme.onSurface, theme.dark ? 0.62f : 0.56f);
    }

    /** 元信息与摘要色：已读再淡一档，与标题拉开层次。 */
    private int metaColor(boolean unread) {
        return unread ? theme.onSurfaceVariant
                : Theme.alpha(theme.onSurfaceVariant, theme.dark ? 0.68f : 0.65f);
    }

    /** 紧凑文字卡游戏名色：未读用主色，已读同幅度降灰。 */
    private int compactGameColor(boolean unread) {
        return unread ? theme.primary : Theme.alpha(theme.primary, theme.dark ? 0.68f : 0.65f);
    }

    private CardHolder newsCard(NewsDigest.Group group, final int cardIndex) {
        final boolean unread = groupUnread(group);
        final String coverUrl = coverUrlOf(group);
        final boolean initialCover = !coverUrl.isEmpty() && !NewsImages.isRecentlyFailed(coverUrl);
        final List<String> sources = sourcesOf(group);
        final String timeText = cardTime(group.publishedAt);
        final String summaryText = summaryOf(group);

        FrameLayout wrap = new FrameLayout(this);
        wrap.setBackground(newsCardBackground());
        wrap.setClipToOutline(true);
        Ui.setRipple(wrap, theme, M3E.SHAPE_L);
        wrap.setClickable(true);
        wrap.setFocusable(true);
        Ui.pressScale(wrap);

        LinearLayout column = Ui.column(this);
        wrap.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final CardHolder holder = new CardHolder(wrap, group, coverUrl, unread, !initialCover, timeText);

        if (initialCover) {
            Skeleton.AspectFrame coverBox = new Skeleton.AspectFrame(this, 16, 9);
            View placeholder = Skeleton.block(this, theme, 0);
            coverBox.addView(placeholder, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            ImageView coverImage = new TopFocusCoverView(this, COVER_FOCUS_Y);
            coverImage.setAlpha(0f);
            A11y.decorative(coverImage);
            coverBox.addView(coverImage, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            if (!sources.isEmpty()) {
                LinearLayout badgeRow = Ui.row(this);
                badgeRow.setGravity(Gravity.CENTER_VERTICAL);
                for (int i = 0; i < sources.size(); i++) {
                    LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    if (i > 0) blp.leftMargin = Ui.dp(this, 6);
                    badgeRow.addView(overlaySourceBadge(sources.get(i)), blp);
                }
                FrameLayout.LayoutParams overlayLp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP | Gravity.START);
                overlayLp.leftMargin = Ui.dp(this, 10);
                overlayLp.topMargin = Ui.dp(this, 10);
                coverBox.addView(badgeRow, overlayLp);
            }

            // 未读红点：8dp 核心红点 + 1.5dp 白色描边（总外径 11dp），任意封面下醒目清晰。
            View redDot = new View(this);
            redDot.setBackground(Ui.roundedStroke(this, UNREAD_DOT_COLOR,
                    M3E.SHAPE_FULL, 0xFFFFFFFF, 1.5f));
            redDot.setContentDescription("未读");
            redDot.setVisibility(unread ? View.VISIBLE : View.GONE);
            FrameLayout.LayoutParams dotLp = new FrameLayout.LayoutParams(
                    Ui.dp(this, 11), Ui.dp(this, 11), Gravity.TOP | Gravity.END);
            dotLp.topMargin = Ui.dp(this, 12);
            dotLp.rightMargin = Ui.dp(this, 12);
            coverBox.addView(redDot, dotLp);

            column.addView(coverBox, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            holder.coverBox = coverBox;
            holder.coverPlaceholder = placeholder;
            holder.coverImage = coverImage;
            holder.coverUnreadDot = redDot;
        }

        LinearLayout body = Ui.column(this);
        column.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        holder.body = body;

        LinearLayout meta = Ui.row(this);
        meta.setGravity(Gravity.CENTER_VERTICAL);
        String pkg = group.items.isEmpty() ? "" : group.items.get(0).pkg;
        if (pkg != null && !pkg.isEmpty()) {
            Bitmap icon = com.dsh.gamedock.util.AppIcons.load(this, pkg, Ui.dp(this, 18));
            if (icon != null) {
                ImageView iconView = new ImageView(this);
                iconView.setImageBitmap(icon);
                iconView.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iconView.setBackground(Ui.rounded(this, 0x00000000, M3E.SHAPE_FULL));
                iconView.setClipToOutline(true);
                A11y.decorative(iconView);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                        Ui.dp(this, 18), Ui.dp(this, 18));
                ilp.rightMargin = Ui.dp(this, 6);
                meta.addView(iconView, ilp);
            }
        }

        TextView gameView = Ui.text(this, group.game, 12f, metaColor(unread), Typeface.NORMAL);
        gameView.setSingleLine(true);
        gameView.setIncludeFontPadding(false);
        gameView.setEllipsize(TextUtils.TruncateAt.END);
        meta.addView(gameView);
        holder.gameView = gameView;

        LinearLayout inlineBadges = Ui.row(this);
        inlineBadges.setGravity(Gravity.CENTER_VERTICAL);
        for (String source : sources) {
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.leftMargin = Ui.dp(this, 6);
            inlineBadges.addView(sourceBadge(source), slp);
        }
        meta.addView(inlineBadges);
        holder.inlineBadges = inlineBadges;

        TextView timeView = Ui.text(this, "", 12f, metaColor(unread), Typeface.NORMAL);
        timeView.setSingleLine(true);
        timeView.setIncludeFontPadding(false);
        meta.addView(timeView);
        holder.metaTime = timeView;

        TextView metaUnread = Ui.text(this, " · 未读", 12f, metaColor(unread), Typeface.NORMAL);
        metaUnread.setSingleLine(true);
        metaUnread.setIncludeFontPadding(false);
        meta.addView(metaUnread);
        holder.metaUnreadText = metaUnread;

        View spacer = new View(this);
        meta.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        // 紧凑文字卡（无封面或回退时）行尾红点，与大图卡保持一致的未读信号。
        View inlineDot = new View(this);
        inlineDot.setBackground(Ui.rounded(this, UNREAD_DOT_COLOR, M3E.SHAPE_FULL));
        inlineDot.setContentDescription("未读");
        meta.addView(inlineDot, new LinearLayout.LayoutParams(Ui.dp(this, 8), Ui.dp(this, 8)));
        holder.inlineUnreadDot = inlineDot;

        body.addView(meta, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 标题：16sp 粗体最多 2 行，与参考图层级一致。
        TextView title = Ui.text(this, group.title, 16f, titleColor(unread), Typeface.BOLD);
        title.setLineSpacing(0f, 1.3f);
        title.setIncludeFontPadding(false);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(this, 7);
        body.addView(title, tlp);
        holder.titleView = title;

        // 摘要：13sp 灰字最多 2 行，仅有真实摘要时展示，无摘要不留空白。
        TextView summaryView = Ui.text(this, summaryText, 13f, metaColor(unread), Typeface.NORMAL);
        summaryView.setLineSpacing(0f, 1.35f);
        summaryView.setIncludeFontPadding(false);
        summaryView.setMaxLines(2);
        summaryView.setEllipsize(TextUtils.TruncateAt.END);
        summaryView.setVisibility(summaryText.isEmpty() ? View.GONE : View.VISIBLE);
        LinearLayout.LayoutParams sumLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sumLp.topMargin = Ui.dp(this, 5);
        body.addView(summaryView, sumLp);
        holder.summaryView = summaryView;

        holder.applyModeStyle();

        wrap.setOnClickListener(v -> {
            if (holder.unread) {
                int newlyRead = 0;
                for (NewsItem item : group.items) {
                    if (!item.read) {
                        item.read = true;
                        newlyRead++;
                    }
                }
                if (cardIndex >= 0 && cardIndex < cardUnreadList.size()) {
                    cardUnreadList.set(cardIndex, false);
                }
                lastUnreadTotal = Math.max(0, lastUnreadTotal - 1);
                lastUnreadCount = Math.max(0, lastUnreadCount - newlyRead);
                holder.animateMarkRead();
                updateChips();
                updateReadAllState();
                updateSubtitleFromCurrentState();
                if (unreadOnly) filterDirtyOnResume = true;
            }
            final List<NewsItem> toMark = new ArrayList<>(group.items);
            io.execute(() -> {
                for (NewsItem item : toMark) Db.get(this).markNewsRead(item.id);
            });
            NewsItem primary = group.primary(Prefs.get().newsOpenBili());
            if (primary != null) {
                NewsLinker.open(this, primary.game, primary.title, primary.url);
            }
        });
        return holder;
    }

    /** 封面左上角叠加来源徽标：深色半透明胶囊 + 白字 11sp，亮封面下清晰可读。 */
    private TextView overlaySourceBadge(String source) {
        TextView tv = Ui.text(this, source, 11f, 0xFFFFFFFF, Typeface.BOLD);
        tv.setIncludeFontPadding(false);
        tv.setPadding(Ui.dp(this, 8), Ui.dp(this, 3), Ui.dp(this, 8), Ui.dp(this, 3));
        tv.setBackground(Ui.roundedStroke(this, OVERLAY_BADGE_BG,
                M3E.SHAPE_FULL, OVERLAY_BADGE_STROKE, 0.5f));
        return tv;
    }

    /** 紧凑文字卡来源徽标：官网用 secondaryContainer，B 站用 tertiaryContainer，一眼分开。 */
    private TextView sourceBadge(String source) {
        boolean official = "官网".equals(source);
        int bg = official ? theme.secondaryContainer : theme.tertiaryContainer;
        int fg = official ? theme.onSecondaryContainer : theme.onTertiaryContainer;
        TextView tv = Ui.text(this, source, 9.5f, fg, Typeface.BOLD);
        tv.setPadding(Ui.dp(this, 6), Ui.dp(this, 2), Ui.dp(this, 6), Ui.dp(this, 2));
        tv.setBackground(Ui.rounded(this, bg, M3E.SHAPE_FULL));
        return tv;
    }

    private List<String> sourcesOf(NewsDigest.Group group) {
        List<String> out = new ArrayList<>();
        for (NewsItem item : group.items) {
            if (item.source != null && !item.source.isEmpty() && !out.contains(item.source)) {
                out.add(item.source);
            }
        }
        return out;
    }

    /** 仅取当前资讯（或同事件聚合条目）自身头图，不硬凑无关图片。 */
    private String coverUrlOf(NewsDigest.Group group) {
        NewsItem preferred = group.primary(Prefs.get().newsOpenBili());
        if (preferred != null) {
            String u = NewsImages.normalizeUrl(preferred.imageUrl);
            if (!u.isEmpty()) return u;
        }
        for (NewsItem item : group.items) {
            String u = NewsImages.normalizeUrl(item.imageUrl);
            if (!u.isEmpty()) return u;
        }
        return "";
    }

    /** 优先取当前主条目的摘要，无摘要时顺延同组条目。 */
    private String summaryOf(NewsDigest.Group group) {
        NewsItem preferred = group.primary(Prefs.get().newsOpenBili());
        if (preferred != null && preferred.summary != null && !preferred.summary.trim().isEmpty()) {
            return preferred.summary.trim();
        }
        for (NewsItem item : group.items) {
            if (item.summary != null && !item.summary.trim().isEmpty()) {
                return item.summary.trim();
            }
        }
        return "";
    }

    // ------------------------------------------------------------------
    // 封面懒加载调度（可视区优先 + 上下各约一屏预取 + 超出范围取消与释放）
    // ------------------------------------------------------------------

    private void scheduleVisibleLoad() {
        if (destroyed || scroll == null || visibleCheckPosted) return;
        visibleCheckPosted = true;
        scroll.post(visibleCheckTask);
    }

    private int coverWidthPx() {
        int w = list != null ? list.getWidth() - list.getPaddingLeft() - list.getPaddingRight() : 0;
        if (w <= 0) {
            w = getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 32);
        }
        return Math.max(Ui.dp(this, 240), w);
    }

    private void updateVisibleCovers() {
        visibleCheckPosted = false;
        if (destroyed || scroll == null || list == null || cardHolders.isEmpty()) return;
        int viewportH = scroll.getHeight();
        if (viewportH <= 0) return;

        int scrollY = scroll.getScrollY();
        int visTop = scrollY;
        int visBottom = scrollY + viewportH;
        // 懒加载窗口：可视区 + 上下各预取 1 屏；滚出 2.5 屏释放 ImageView 的 Bitmap 引用，
        // 防止 300 条长滑把已从 LruCache 淘汰的位图钉死在堆里。
        int loadTop = scrollY - viewportH;
        int loadBottom = scrollY + viewportH * 2;
        int releaseTop = scrollY - (viewportH * 5) / 2;
        int releaseBottom = scrollY + (viewportH * 7) / 2;
        int targetW = coverWidthPx();

        List<CardHolder> preloadQueue = null;
        for (int i = 0; i < cardHolders.size(); i++) {
            CardHolder h = cardHolders.get(i);
            if (!h.hasCover()) continue;
            if (h.wrap.getVisibility() != View.VISIBLE) {
                h.cancelPendingLoad();
                continue;
            }
            int top = h.wrap.getTop();
            int bottom = h.wrap.getBottom();
            if (bottom <= top) continue;

            if (bottom >= visTop && top <= visBottom) {
                // 可视区先发请求，保证首屏封面最先到达。
                h.ensureCoverLoaded(targetW);
            } else if (bottom >= loadTop && top <= loadBottom) {
                if (preloadQueue == null) preloadQueue = new ArrayList<>();
                preloadQueue.add(h);
            } else {
                h.cancelPendingLoad();
                if (bottom < releaseTop || top > releaseBottom) {
                    h.releaseLoadedCover();
                }
            }
        }
        if (preloadQueue != null) {
            for (CardHolder h : preloadQueue) {
                h.ensureCoverLoaded(targetW);
            }
        }
    }

    private void cleanupHolders() {
        for (CardHolder h : cardHolders) {
            h.dispose();
        }
        cardHolders.clear();
    }

    /**
     * 偏上焦点的等比铺满封面图：
     * 横向居中、纵向以原图上部约 42% 为中心裁切，原生 16:9 完整展示，偏高图轻微贴顶避免切头。
     */
    private static final class TopFocusCoverView extends ImageView {
        private final float focusY;
        private final Matrix drawMatrix = new Matrix();

        TopFocusCoverView(Context context, float focusY) {
            super(context);
            this.focusY = focusY;
            setScaleType(ScaleType.MATRIX);
        }

        @Override
        public void setImageDrawable(Drawable drawable) {
            super.setImageDrawable(drawable);
            updateCropMatrix();
        }

        @Override
        public void setImageBitmap(Bitmap bm) {
            super.setImageBitmap(bm);
            updateCropMatrix();
        }

        @Override
        protected boolean setFrame(int l, int t, int r, int b) {
            boolean changed = super.setFrame(l, t, r, b);
            updateCropMatrix();
            return changed;
        }

        private void updateCropMatrix() {
            Drawable d = getDrawable();
            if (d == null) return;
            int vw = getWidth() - getPaddingLeft() - getPaddingRight();
            int vh = getHeight() - getPaddingTop() - getPaddingBottom();
            int dw = d.getIntrinsicWidth();
            int dh = d.getIntrinsicHeight();
            if (vw <= 0 || vh <= 0 || dw <= 0 || dh <= 0) return;

            float scale = Math.max((float) vw / dw, (float) vh / dh);
            float scaledW = dw * scale;
            float scaledH = dh * scale;
            float dx = (vw - scaledW) * 0.5f;
            float rawDy = vh * 0.5f - scaledH * focusY;
            float dy = Math.max(vh - scaledH, Math.min(0f, rawDy));

            drawMatrix.reset();
            drawMatrix.setScale(scale, scale);
            drawMatrix.postTranslate(dx, dy);
            setImageMatrix(drawMatrix);
        }
    }

    private final class CardHolder {
        private static final int LOAD_IDLE = 0;
        private static final int LOAD_LOADING = 1;
        private static final int LOAD_LOADED = 2;
        private static final int LOAD_FAILED = 3;

        final View wrap;
        final NewsDigest.Group group;
        final String coverUrl;
        final String timeText;
        boolean unread;
        boolean compactMode;

        FrameLayout coverBox;
        View coverPlaceholder;
        ValueAnimator placeholderPulse;
        ImageView coverImage;
        View coverUnreadDot;

        LinearLayout body;
        TextView gameView;
        LinearLayout inlineBadges;
        TextView metaTime;
        TextView metaUnreadText;
        View inlineUnreadDot;
        TextView titleView;
        TextView summaryView;
        ValueAnimator readTitleAnim;
        ValueAnimator readMetaAnim;

        int loadState = LOAD_IDLE;
        NewsImages.Request activeRequest;

        CardHolder(View wrap, NewsDigest.Group group, String coverUrl, boolean unread,
                   boolean compactMode, String timeText) {
            this.wrap = wrap;
            this.group = group;
            this.coverUrl = coverUrl;
            this.unread = unread;
            this.compactMode = compactMode;
            this.timeText = timeText;
        }

        boolean hasCover() {
            return !compactMode && coverBox != null && !coverUrl.isEmpty();
        }

        void applyModeStyle() {
            if (compactMode) {
                body.setPadding(Ui.dp(NewsActivity.this, 14), Ui.dp(NewsActivity.this, 12),
                        Ui.dp(NewsActivity.this, 14), Ui.dp(NewsActivity.this, 13));
                gameView.setTextSize(12.5f);
                gameView.setTypeface(TYPEFACE_MEDIUM);
                gameView.setTextColor(compactGameColor(unread));
                inlineBadges.setVisibility(View.VISIBLE);
                metaTime.setTextSize(11f);
                metaTime.setTextColor(metaColor(unread));
                metaTime.setText(timeText.isEmpty() ? "" : "  " + timeText);
                if (metaUnreadText != null) metaUnreadText.setVisibility(View.GONE);
                inlineUnreadDot.setVisibility(unread ? View.VISIBLE : View.GONE);
                inlineUnreadDot.setAlpha(1f);
                inlineUnreadDot.setScaleX(1f);
                inlineUnreadDot.setScaleY(1f);
            } else {
                body.setPadding(Ui.dp(NewsActivity.this, 14), Ui.dp(NewsActivity.this, 12),
                        Ui.dp(NewsActivity.this, 14), Ui.dp(NewsActivity.this, 14));
                gameView.setTextSize(12f);
                gameView.setTypeface(Typeface.DEFAULT);
                gameView.setTextColor(metaColor(unread));
                inlineBadges.setVisibility(View.GONE);
                metaTime.setTextSize(12f);
                metaTime.setTextColor(metaColor(unread));
                metaTime.setText(timeText.isEmpty() ? "" : " · " + timeText);
                if (metaUnreadText != null) {
                    metaUnreadText.setTextColor(metaColor(unread));
                    metaUnreadText.setAlpha(1f);
                    metaUnreadText.setVisibility(unread ? View.VISIBLE : View.GONE);
                }
                inlineUnreadDot.setVisibility(View.GONE);
            }
            titleView.setTextColor(titleColor(unread));
            if (summaryView != null) summaryView.setTextColor(metaColor(unread));
        }

        void ensureCoverLoaded(int targetWidthPx) {
            if (!hasCover() || loadState == LOAD_LOADING || loadState == LOAD_LOADED
                    || loadState == LOAD_FAILED) {
                return;
            }
            loadState = LOAD_LOADING;
            NewsImages.Request req = NewsImages.load(NewsActivity.this, coverUrl, targetWidthPx,
                    new NewsImages.Callback() {
                        @Override
                        public void onLoaded(Bitmap bitmap, boolean fromMemory) {
                            activeRequest = null;
                            if (destroyed || compactMode) return;
                            loadState = LOAD_LOADED;
                            stopPlaceholderPulse();
                            coverImage.setImageBitmap(bitmap);
                            if (fromMemory) {
                                coverImage.animate().cancel();
                                coverImage.setAlpha(1f);
                                coverPlaceholder.setVisibility(View.GONE);
                            } else {
                                coverImage.animate().cancel();
                                coverImage.setAlpha(0f);
                                long fadeMs = Motion.duration(220);
                                if (fadeMs <= 0) {
                                    coverImage.setAlpha(1f);
                                    coverPlaceholder.setVisibility(View.GONE);
                                } else {
                                    coverImage.animate().alpha(1f)
                                            .setDuration(fadeMs)
                                            .setInterpolator(Motion.STANDARD)
                                            .withEndAction(() -> {
                                                if (loadState == LOAD_LOADED
                                                        && coverPlaceholder != null) {
                                                    coverPlaceholder.setVisibility(View.GONE);
                                                }
                                            }).start();
                                }
                            }
                        }

                        @Override
                        public void onFailed() {
                            activeRequest = null;
                            if (destroyed) return;
                            loadState = LOAD_FAILED;
                            fallbackToCompact();
                        }
                    });
            // 仅当进入异步加载（未同步命中内存/冷却）时才保留句柄与骨架脉冲。
            if (loadState == LOAD_LOADING) {
                activeRequest = req;
                startPlaceholderPulse();
            } else {
                activeRequest = null;
            }
        }

        void cancelPendingLoad() {
            if (activeRequest != null) {
                activeRequest.cancel();
                activeRequest = null;
            }
            stopPlaceholderPulse();
            if (loadState == LOAD_LOADING) {
                loadState = LOAD_IDLE;
            }
        }

        void releaseLoadedCover() {
            if (loadState != LOAD_LOADED || coverImage == null) return;
            coverImage.animate().cancel();
            coverImage.setImageDrawable(null);
            coverImage.setAlpha(0f);
            if (coverPlaceholder != null) {
                coverPlaceholder.setAlpha(1f);
                coverPlaceholder.setVisibility(View.VISIBLE);
            }
            loadState = LOAD_IDLE;
        }

        void fallbackToCompact() {
            stopPlaceholderPulse();
            compactMode = true;
            if (coverImage != null) {
                coverImage.animate().cancel();
                coverImage.setImageDrawable(null);
            }
            if (coverBox != null) coverBox.setVisibility(View.GONE);
            applyModeStyle();
            scheduleVisibleLoad();
        }

        /** 标记已读：红点与未读标签淡出，标题、元信息与摘要平滑降灰，跟随全局动画速率。 */
        void animateMarkRead() {
            if (!unread) return;
            unread = false;
            long fadeMs = Motion.duration(220);
            shrinkOutDot(coverUnreadDot, fadeMs);
            shrinkOutDot(inlineUnreadDot, fadeMs);
            fadeOutUnreadText(fadeMs);
            animateReadTextColors(false);
        }

        /** 撤销全部已读：平滑恢复未读红点、未读标签与标题/元信息/摘要亮度。 */
        void animateMarkUnread() {
            if (unread) return;
            unread = true;
            long fadeMs = Motion.duration(220);
            View dot = compactMode ? inlineUnreadDot : coverUnreadDot;
            if (dot != null) {
                dot.animate().cancel();
                dot.setVisibility(View.VISIBLE);
                if (fadeMs <= 0) {
                    dot.setAlpha(1f);
                    dot.setScaleX(1f);
                    dot.setScaleY(1f);
                } else {
                    dot.setAlpha(0f);
                    dot.setScaleX(0.4f);
                    dot.setScaleY(0.4f);
                    dot.animate().alpha(1f).scaleX(1f).scaleY(1f)
                            .setDuration(fadeMs)
                            .setInterpolator(Motion.STANDARD)
                            .start();
                }
            }
            if (!compactMode && metaUnreadText != null) {
                metaUnreadText.animate().cancel();
                metaUnreadText.setVisibility(View.VISIBLE);
                if (fadeMs <= 0) {
                    metaUnreadText.setAlpha(1f);
                } else {
                    metaUnreadText.setAlpha(0f);
                    metaUnreadText.animate().alpha(1f)
                            .setDuration(fadeMs)
                            .setInterpolator(Motion.STANDARD)
                            .start();
                }
            }
            animateReadTextColors(true);
        }

        private void shrinkOutDot(View dot, long ms) {
            if (dot == null || dot.getVisibility() != View.VISIBLE) return;
            dot.animate().cancel();
            if (ms <= 0) {
                dot.setVisibility(View.GONE);
                return;
            }
            dot.animate().alpha(0f).scaleX(0.4f).scaleY(0.4f)
                    .setDuration(ms)
                    .setInterpolator(Motion.STANDARD)
                    .withEndAction(() -> {
                        if (!unread) dot.setVisibility(View.GONE);
                    })
                    .start();
        }

        private void fadeOutUnreadText(long ms) {
            if (metaUnreadText == null || metaUnreadText.getVisibility() != View.VISIBLE) return;
            metaUnreadText.animate().cancel();
            if (ms <= 0) {
                metaUnreadText.setVisibility(View.GONE);
                return;
            }
            metaUnreadText.animate().alpha(0f)
                    .setDuration(ms)
                    .setInterpolator(Motion.STANDARD)
                    .withEndAction(() -> {
                        if (!unread) metaUnreadText.setVisibility(View.GONE);
                    })
                    .start();
        }

        private void animateReadTextColors(boolean toUnread) {
            if (readTitleAnim != null) {
                readTitleAnim.cancel();
                readTitleAnim = null;
            }
            if (readMetaAnim != null) {
                readMetaAnim.cancel();
                readMetaAnim = null;
            }
            int targetTitle = titleColor(toUnread);
            int targetMeta = metaColor(toUnread);
            int targetGame = compactMode ? compactGameColor(toUnread) : targetMeta;
            long colorMs = Motion.duration(240);
            if (colorMs <= 0) {
                titleView.setTextColor(targetTitle);
                metaTime.setTextColor(targetMeta);
                gameView.setTextColor(targetGame);
                if (metaUnreadText != null) metaUnreadText.setTextColor(targetMeta);
                if (summaryView != null) summaryView.setTextColor(targetMeta);
                return;
            }
            ValueAnimator titleAnim = ValueAnimator.ofArgb(titleView.getCurrentTextColor(), targetTitle);
            titleAnim.setDuration(colorMs);
            titleAnim.setInterpolator(Motion.STANDARD);
            titleAnim.addUpdateListener(a -> titleView.setTextColor((int) a.getAnimatedValue()));
            titleAnim.start();
            readTitleAnim = titleAnim;

            ValueAnimator metaAnim = ValueAnimator.ofArgb(metaTime.getCurrentTextColor(), targetMeta);
            metaAnim.setDuration(colorMs);
            metaAnim.setInterpolator(Motion.STANDARD);
            metaAnim.addUpdateListener(a -> {
                int c = (int) a.getAnimatedValue();
                metaTime.setTextColor(c);
                if (!compactMode) gameView.setTextColor(c);
                if (metaUnreadText != null) metaUnreadText.setTextColor(c);
                if (summaryView != null) summaryView.setTextColor(c);
            });
            metaAnim.start();
            readMetaAnim = metaAnim;
            if (compactMode) gameView.setTextColor(targetGame);
        }

        private void startPlaceholderPulse() {
            if (coverPlaceholder == null || placeholderPulse != null) return;
            coverPlaceholder.setVisibility(View.VISIBLE);
            placeholderPulse = Skeleton.pulse(coverPlaceholder);
        }

        private void stopPlaceholderPulse() {
            if (placeholderPulse != null) {
                placeholderPulse.cancel();
                placeholderPulse = null;
            }
            if (coverPlaceholder != null) coverPlaceholder.setAlpha(1f);
        }

        void dispose() {
            cancelPendingLoad();
            if (readTitleAnim != null) {
                readTitleAnim.cancel();
                readTitleAnim = null;
            }
            if (readMetaAnim != null) {
                readMetaAnim.cancel();
                readMetaAnim = null;
            }
            if (coverUnreadDot != null) coverUnreadDot.animate().cancel();
            if (inlineUnreadDot != null) inlineUnreadDot.animate().cancel();
            if (metaUnreadText != null) metaUnreadText.animate().cancel();
            if (coverImage != null) {
                coverImage.animate().cancel();
                coverImage.setImageDrawable(null);
            }
        }
    }

    // ------------------------------------------------------------------
    // 空态 / 加载态
    // ------------------------------------------------------------------

    /** 资讯骨架屏：16:9 封面图位 + 圆形图标与元信息 + 标题 + 摘要占位，与真实卡同构同高。 */
    private void renderSkeleton() {
        LinearLayout container = Ui.column(this);
        for (int i = 0; i < 3; i++) {
            LinearLayout card = Ui.column(this);
            card.setBackground(newsCardBackground());
            card.setClipToOutline(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(this, i == 0 ? 12 : 14);
            container.addView(card, lp);

            card.addView(Skeleton.cover16x9(this, theme), new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            LinearLayout body = Ui.column(this);
            body.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 14));
            card.addView(body, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            LinearLayout metaRow = Ui.row(this);
            metaRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(
                    Ui.dp(this, 18), Ui.dp(this, 18));
            iconLp.rightMargin = Ui.dp(this, 6);
            metaRow.addView(Skeleton.block(this, theme, M3E.SHAPE_FULL), iconLp);
            metaRow.addView(metaLine(0.42f, 11), new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            body.addView(metaRow, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            body.addView(fullLine(16, 7));
            body.addView(fullLine(12, 6));
            LinearLayout sum2 = Ui.row(this);
            LinearLayout.LayoutParams s2Lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            s2Lp.topMargin = Ui.dp(this, 5);
            sum2.addView(Skeleton.block(this, theme, 6), new LinearLayout.LayoutParams(
                    0, Ui.dp(this, 12), 0.72f));
            sum2.addView(new View(this), new LinearLayout.LayoutParams(
                    0, Ui.dp(this, 12), 0.28f));
            body.addView(sum2, s2Lp);
        }
        list.addView(container, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView hint = Ui.text(this, "正在收集官方公告与账号动态…", 11f,
                theme.onSurfaceVariant, Typeface.NORMAL);
        hint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = Ui.dp(this, 18);
        list.addView(hint, hlp);

        skeletonAnim = Skeleton.pulse(container);
    }

    /** 占位条里「内容占 x% + 空白」的一行，用横向 weight 分配宽度。 */
    private View metaLine(float fraction, float heightDp) {
        LinearLayout row = Ui.row(this);
        row.addView(Skeleton.block(this, theme, 6), new LinearLayout.LayoutParams(
                0, Ui.dp(this, heightDp), fraction));
        row.addView(new View(this), new LinearLayout.LayoutParams(
                0, Ui.dp(this, heightDp), 1f - fraction));
        return row;
    }

    private View fullLine(float heightDp, float topMarginDp) {
        View block = Skeleton.block(this, theme, 6);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, heightDp));
        lp.topMargin = Ui.dp(this, topMarginDp);
        block.setLayoutParams(lp);
        return block;
    }

    private void renderEmpty(boolean noItems, boolean onlyUnread) {
        LinearLayout box = Ui.column(this);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(0, Ui.dp(this, 56), 0, Ui.dp(this, 24));

        ImageView icon = new ImageView(this);
        icon.setImageResource(Icons.of("bell"));
        icon.setColorFilter(com.dsh.gamedock.ui.theme.Theme.alpha(theme.onSurfaceVariant, 0.55f));
        box.addView(icon, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));

        String title = onlyUnread ? "没有未读资讯" : (noItems ? "还没有资讯" : "暂无资讯");
        TextView main = Ui.text(this, title, 15f, theme.onSurface, Typeface.BOLD);
        main.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = Ui.dp(this, 14);
        box.addView(main, mlp);

        String sub = onlyUnread ? "切回「全部」看看历史资讯。"
                : (noItems ? "联网后会自动收集官网公告与官方账号动态。" : "");
        if (!sub.isEmpty()) {
            TextView subText = Ui.text(this, sub, 12f, theme.onSurfaceVariant, Typeface.NORMAL);
            subText.setGravity(Gravity.CENTER);
            subText.setLineSpacing(Ui.dp(this, 3), 1f);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = Ui.dp(this, 6);
            box.addView(subText, slp);
        }

        if (!onlyUnread) {
            M3Button button = new M3Button(this, theme, "立即刷新",
                    Icons.of("refresh"), M3Button.TONAL);
            button.setOnClickListener(v -> refreshOnline());
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.topMargin = Ui.dp(this, 18);
            blp.gravity = Gravity.CENTER_HORIZONTAL;
            box.addView(button, blp);
        }
        list.addView(box);
    }

    // ------------------------------------------------------------------
    // 设置面板 / 刷新
    // ------------------------------------------------------------------

    private void openSettings() {
        startActivity(new android.content.Intent(this, NewsSettingsActivity.class));
        overridePendingTransition(0, 0);
    }

    private void refreshOnline() {
        if (refreshing) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - lastRefreshAt < REFRESH_COOLDOWN_MS) {
            flashSubtitle("刚刷新过，稍等几秒");
            return;
        }
        lastRefreshAt = now;
        refreshing = true;
        // 手动刷新时解除封面失败冷却，让断网后恢复网络的用户立即重试加载封面。
        NewsImages.clearFailures();
        setRefreshEnabled(false);
        spinRefresh();
        // 不用 Toast 做刷新反馈：部分系统弹 Toast 会触发窗口 insets 变化，
        // 整页重排一次，看起来就是「点一次闪一次」。
        flashSubtitle("正在刷新资讯…");
        new Thread(() -> {
            int added;
            try {
                added = NewsFetcher.fetchAll(getApplicationContext(), false);
            } catch (Throwable t) {
                added = -1;
            }
            final int result = added;
            runOnUiThread(() -> {
                if (destroyed || isFinishing()) return;
                refreshing = false;
                setRefreshEnabled(true);
                loadedOnce = true;
                render();
                if (result < 0) flashSubtitle("刷新失败，稍后再试");
            });
        }, "news-refresh").start();
    }

    /** 副标题临时显示一条状态，2 秒后恢复统计文案（只改文本，不重绘列表）。 */
    private void flashSubtitle(String text) {
        if (subtitle == null) return;
        subtitle.setText(text);
        subtitle.removeCallbacks(restoreSubtitle);
        subtitle.postDelayed(restoreSubtitle, 2000);
    }

    /** 刷新进行中把按钮置灰并禁用，避免连点。 */
    private void setRefreshEnabled(boolean enabled) {
        if (refreshBox == null) return;
        refreshBox.setEnabled(enabled);
        refreshBox.animate().cancel();
        refreshBox.animate().alpha(enabled ? 1f : 0.45f)
                .setDuration(Motion.duration(120)).start();
    }

    /** 刷新图标转一圈；仍在刷新就再转一圈，结束后自然停在 0°。 */
    private void spinRefresh() {
        if (refreshIcon == null) return;
        refreshIcon.animate().cancel();
        refreshIcon.setRotation(0f);
        refreshIcon.animate()
                .rotation(360f)
                .setDuration(Motion.duration(650))
                .setInterpolator(Motion.STANDARD)
                .withEndAction(() -> {
                    if (refreshIcon == null || destroyed) return;
                    refreshIcon.setRotation(0f);
                    if (refreshing) spinRefresh();
                })
                .start();
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private boolean groupUnread(NewsDigest.Group group) {
        for (NewsItem item : group.items) {
            if (!item.read) return true;
        }
        return false;
    }

    private String dayLabel(long ts) {
        Calendar now = Calendar.getInstance();
        Calendar t = Calendar.getInstance();
        t.setTimeInMillis(ts);
        if (sameDay(now, t)) return "今天";
        now.add(Calendar.DAY_OF_YEAR, -1);
        if (sameDay(now, t)) return "昨天";
        return fmtMonthDay.format(new Date(ts));
    }

    private String cardTime(long ts) {
        if (ts <= 0) return "";
        Calendar now = Calendar.getInstance();
        Calendar t = Calendar.getInstance();
        t.setTimeInMillis(ts);
        if (sameDay(now, t)) {
            return fmtHourMin.format(new Date(ts));
        }
        return fmtShortDate.format(new Date(ts));
    }

    private static boolean sameDay(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
                && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }
}
