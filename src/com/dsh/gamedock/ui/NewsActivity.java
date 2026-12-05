package com.dsh.gamedock.ui;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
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
import com.dsh.gamedock.ui.widget.M3Button;
import com.dsh.gamedock.ui.widget.M3Switch;
import com.dsh.gamedock.ui.widget.SegmentedControl;
import com.dsh.gamedock.ui.widget.Sheet;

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
 * <p>信息流结构：顶栏（标题/未读统计/刷新/设置）→ 游戏与未读筛选 → 按日期分组的卡片。
 * 设置项收进底部面板，不再占据列表顶部。
 */
public final class NewsActivity extends Activity {

    private static final String EXTRA_PKG = "pkg";
    private static final String EXTRA_GAME = "game";
    private static final int PAGE_LIMIT = 300;
    /** 手动刷新的冷却时间：连点不会重复抓取。 */
    private static final long REFRESH_COOLDOWN_MS = 8000L;

    private Theme theme;
    private LinearLayout list;
    private com.dsh.gamedock.ui.widget.FlowLayout chipsRow;
    private TextView subtitle;
    private ImageView refreshIcon;
    private FrameLayout refreshBox;
    private long lastRefreshAt;
    private ScrollView scroll;
    private final List<View> cardViews = new ArrayList<>();
    private final List<String> cardGames = new ArrayList<>();
    private final List<Boolean> cardUnreadList = new ArrayList<>();
    private final List<Integer> cardHeaderIdx = new ArrayList<>();
    private final List<View> headerViews = new ArrayList<>();
    private final List<TextView> chipViews = new ArrayList<>();
    private final List<String> chipKeys = new ArrayList<>();
    private final LinkedHashSet<String> lastGameSet = new LinkedHashSet<>();
    private TextView emptyFilterMain;
    private boolean animateFilter;
    private TextView emptyFilterSub;
    private int lastUnreadTotal;
    private int lastUnreadCount;
    private String lastSubtitle = "";
    private final Runnable restoreSubtitle = () -> {
        if (subtitle != null) subtitle.setText(lastSubtitle);
    };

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
            if (!loadedOnce) {
                loadedOnce = true;
                render();
            }
        }, 2500);
        // 打开页面只在超过节流时间时联网；手动刷新按钮才强制拉取。
        list.postDelayed(() -> NewsFetcher.maybeRefresh(this), 400);
        list.postDelayed(this::maybePromptBiliLogin, 600);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 首次进入由 onCreate 的 post(render) 负责播放入场动画；
        // 之后从详情返回时，只有未读状态真变了才重建列表（上百张卡片重建有开销）。
        if (list != null && !firstRender && Db.get(this).unreadNewsCount() != lastUnreadCount) {
            render();
        }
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

        // 标题 + 副标题（未读/总数），右侧给两个 44dp 按钮留位。
        LinearLayout titleBlock = Ui.column(this);
        titleBlock.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = Ui.text(this, "资讯", 21f, theme.onSurface, Typeface.BOLD);
        titleBlock.addView(title);
        subtitle = Ui.text(this, "", 12f, theme.onSurfaceVariant, Typeface.NORMAL);
        titleBlock.addView(subtitle);
        FrameLayout.LayoutParams titleLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.START | Gravity.CENTER_VERTICAL);
        titleLp.leftMargin = Ui.dp(this, 60);
        titleLp.rightMargin = Ui.dp(this, 104);
        bar.addView(titleBlock, titleLp);

        refreshBox = Ui.iconButton(this, theme, Icons.of("refresh"), 20,
                theme.onSurfaceVariant, v -> refreshOnline());
        FrameLayout.LayoutParams refreshLp = new FrameLayout.LayoutParams(
                Ui.dp(this, 44), Ui.dp(this, 44), Gravity.END | Gravity.CENTER_VERTICAL);
        refreshLp.rightMargin = Ui.dp(this, 52);
        bar.addView(refreshBox, refreshLp);
        refreshBox.setContentDescription("刷新资讯");
        refreshIcon = (ImageView) ((ViewGroup) refreshBox).getChildAt(0);

        FrameLayout moreBox = Ui.iconButton(this, theme, Icons.of("more"), 20,
                theme.onSurfaceVariant, v -> openSettings());
        FrameLayout.LayoutParams moreLp = new FrameLayout.LayoutParams(
                Ui.dp(this, 44), Ui.dp(this, 44), Gravity.END | Gravity.CENTER_VERTICAL);
        moreLp.rightMargin = Ui.dp(this, 8);
        bar.addView(moreBox, moreLp);
        moreBox.setContentDescription("资讯设置");

        // 筛选行固定在顶栏下，不随列表滚走。
        // 游戏筛选铺开成多行（自动换行），游戏再多也不用横向滑动。
        chipsRow = new com.dsh.gamedock.ui.widget.FlowLayout(this);
        chipsRow.setPadding(Ui.dp(this, 20), Ui.dp(this, 4), Ui.dp(this, 20), Ui.dp(this, 8));
        root.addView(chipsRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        list = Ui.column(this);
        list.setPadding(Ui.dp(this, 20), Ui.dp(this, 2), Ui.dp(this, 20), Ui.dp(this, 32));
        scroll.addView(list, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Ui.listenInsets(root, (top, bottom) -> {
            bar.setPadding(0, top, 0, 0);
            bar.getLayoutParams().height = Ui.dp(this, 56) + top;
            list.setPadding(Ui.dp(this, 20), Ui.dp(this, 2), Ui.dp(this, 20),
                    bottom + Ui.dp(this, 32));
        });
    }

    /** 游戏筛选：底部弹出面板，选完即收起。 */
    private void openFilterSheet() {
        com.dsh.gamedock.ui.widget.Sheet sheet =
                new com.dsh.gamedock.ui.widget.Sheet(this, theme, "筛选");
        LinearLayout content = sheet.content();
        addFilterRow(content, "全部游戏", -1, selectedGame.isEmpty() && !unreadOnly, sheet);
        if (lastUnreadTotal > 0 || unreadOnly) {
            addFilterRow(content, "未读", lastUnreadTotal, unreadOnly, sheet);
        }
        for (String game : lastGameSet) {
            addFilterRow(content, game, -1, game.equals(selectedGame), sheet);
        }
        sheet.show();
    }

    private void addFilterRow(LinearLayout content, String label, int count, boolean current,
                              com.dsh.gamedock.ui.widget.Sheet sheet) {
        boolean all = "全部游戏".equals(label);
        boolean unread = "未读".equals(label);
        com.dsh.gamedock.ui.widget.ListRow row =
                new com.dsh.gamedock.ui.widget.ListRow(this, theme)
                        .title(label)
                        .subtitle(count >= 0 ? count + " 条" : "")
                        .clickable(() -> {
                            selectedGame = all ? "" : label;
                            unreadOnly = unread;
                            animateFilter = true;
                            applyFilter();
                            updateChips();
                            sheet.dismiss();
                        });
        if (current) row.status("当前", theme.primary);
        if (!all && !unread) {
            // 星标：钉到筛选外（最多 3 个），再点一次取消。
            boolean quick = Prefs.get().newsQuickGames().contains(label);
            android.widget.ImageView star = new android.widget.ImageView(this);
            star.setImageResource(Icons.of("star"));
            star.setColorFilter(quick ? theme.primary : Theme.alpha(theme.onSurfaceVariant, 0.5f));
            int pad = Ui.dp(this, 8);
            star.setPadding(pad, pad, pad, pad);
            star.setContentDescription(quick ? "取消快捷" : "设为快捷");
            star.setOnClickListener(v -> {
                java.util.LinkedHashSet<String> next =
                        new java.util.LinkedHashSet<>(Prefs.get().newsQuickGames());
                if (next.contains(label)) {
                    next.remove(label);
                } else if (next.size() < 3) {
                    next.add(label);
                } else {
                    android.widget.Toast.makeText(this, "最多选 3 个快捷游戏",
                            android.widget.Toast.LENGTH_SHORT).show();
                    return;
                }
                Prefs.get().setNewsQuickGames(next);
                buildChips(lastGameSet, lastUnreadTotal);
                sheet.dismiss();
                openFilterSheet();
            });
            row.trailing(star);
        }
        content.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    // ------------------------------------------------------------------
    // 渲染
    // ------------------------------------------------------------------

    private void render() {
        if (skeletonAnim != null) {
            skeletonAnim.cancel();
            skeletonAnim = null;
        }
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
            renderContent(enter);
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
        // 同步滚动：post 到下一帧会让内容先回顶部再跳回来，看起来又是一次闪。
        if (scroll != null) scroll.scrollTo(0, scrollY);
    }

    private void renderContent(boolean enter) {
        List<NewsItem> all = Db.get(this).latestNews(PAGE_LIMIT);

        LinkedHashSet<String> gameSet = new LinkedHashSet<>();
        for (NewsItem item : all) {
            if (item.game != null && !item.game.isEmpty()) gameSet.add(item.game);
        }
        // 已配置来源的游戏即使暂时没抓到内容，也出现在筛选里（如蓝色星原）。
        for (String configured : NewsFetcher.configuredGames()) {
            if (configured != null && !configured.isEmpty()) gameSet.add(configured);
        }

        List<NewsDigest.Group> groups = NewsDigest.group(all);
        int unreadTotal = 0;
        for (NewsDigest.Group g : groups) {
            if (groupUnread(g)) unreadTotal++;
        }
        lastUnreadCount = unreadTotal;
        if (unreadOnly && unreadTotal == 0) {
            // 未读清空后自动退出未读筛选，避免停在空列表里。
            unreadOnly = false;
        }
        buildChips(gameSet, unreadTotal);

        cardViews.clear();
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
            if (!day.equals(lastDay)) {
                View header = dayHeader(day);
                list.addView(header);
                headerViews.add(header);
                lastDay = day;
            }
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cardLp.topMargin = Ui.dp(this, 10);
            View card = newsCard(group);
            list.addView(card, cardLp);
            cardViews.add(card);
            cardGames.add(group.game);
            cardUnreadList.add(groupUnread(group));
            cardHeaderIdx.add(headerViews.size() - 1);
            // 首屏只给前 12 张做入场，后面的直接出现：上百张一起动画会掉帧。
            if (enter && entered < 12) {
                card.setAlpha(0f);
                card.setTranslationY(Ui.dp(this, 14));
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
                    .setDuration(Motion.duration(320))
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

    /** 按当前筛选切换卡片可见性，并更新副标题 / 空态。 */
    private void applyFilter() {
        // 只有用户点标签才播淡入；数据重建后的首次应用直接显示（首屏另有入场动画）。
        boolean animate = animateFilter;
        animateFilter = false;
        int animIndex = 0;
        int[] visible = new int[headerViews.size()];
        int visibleCount = 0;
        int unreadVisible = 0;
        for (int i = 0; i < cardViews.size(); i++) {
            View card = cardViews.get(i);
            boolean wasVisible = card.getVisibility() == View.VISIBLE;
            boolean show = (selectedGame.isEmpty() || selectedGame.equals(cardGames.get(i)))
                    && (!unreadOnly || cardUnreadList.get(i));
            if (show) {
                card.setVisibility(View.VISIBLE);
                if (animate && !wasVisible && animIndex < 10) {
                    // 只对新出现的前 10 张淡入：整体都是新内容时全量动画会掉帧。
                    card.setAlpha(0f);
                    card.setTranslationY(Ui.dp(this, 8));
                    card.animate().alpha(1f).translationY(0f)
                            .setStartDelay(Motion.delay(animIndex * 18L))
                            .setDuration(Motion.duration(200))
                            .setInterpolator(Motion.STANDARD)
                            .start();
                    animIndex++;
                } else if (!wasVisible) {
                    card.setAlpha(1f);
                    card.setTranslationY(0f);
                }
                visible[cardHeaderIdx.get(i)]++;
                visibleCount++;
                if (cardUnreadList.get(i)) unreadVisible++;
            } else {
                card.setVisibility(View.GONE);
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

    private void buildChips(LinkedHashSet<String> gameSet, int unreadTotal) {
        lastGameSet.clear();
        lastGameSet.addAll(gameSet);
        List<String> keys = new ArrayList<>();
        keys.add("ALL");
        if (unreadTotal > 0) keys.add("UNREAD");
        // 快捷游戏（用户自选，最多 3 个）直接露在筛选外；没选就补前三个。
        java.util.Set<String> quickSet = Prefs.get().newsQuickGames();
        int quick = 0;
        for (String game : gameSet) {
            if (quick >= 3) break;
            if (quickSet.contains(game)) {
                keys.add(game);
                quick++;
            }
        }
        for (String game : gameSet) {
            if (quick >= 3) break;
            if (keys.contains(game)) continue;
            keys.add(game);
            quick++;
        }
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
    }

    private void updateChips() {
        for (int i = 0; i < chipViews.size(); i++) {
            String key = chipKeys.get(i);
            boolean selected;
            String label;
            if ("ALL".equals(key)) {
                label = "全部";
                // 未读筛选开着时「全部」不能同时高亮。
                selected = selectedGame.isEmpty() && !unreadOnly;
            } else if ("UNREAD".equals(key)) {
                label = "未读 " + lastUnreadTotal;
                selected = unreadOnly;
            } else if ("PICK".equals(key)) {
                label = "筛选";
                selected = false;
            } else {
                label = key;
                selected = key.equals(selectedGame);
            }
            TextView chip = chipViews.get(i);
            chip.setText(label);
            chip.setTextColor(selected ? theme.onPrimary : theme.onSurface);
            chip.setBackground(selected
                    ? Ui.rounded(this, theme.primary, com.dsh.gamedock.ui.M3E.SHAPE_FULL)
                    : Ui.rounded(this, theme.surfaceContainerHigh,
                            com.dsh.gamedock.ui.M3E.SHAPE_FULL));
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
                // 点「全部」同时退出未读筛选，否则只点了未读就切不回全部。
                selectedGame = "";
                unreadOnly = false;
            } else if ("UNREAD".equals(key)) {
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
        TextView tv = Ui.text(this, label, 12f, theme.primary, Typeface.BOLD);
        tv.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 6));
        return tv;
    }

    private View newsCard(NewsDigest.Group group) {
        boolean unread = groupUnread(group);

        FrameLayout wrap = new FrameLayout(this);
        wrap.setBackground(Ui.card(this, theme));
        Ui.setRipple(wrap, theme, com.dsh.gamedock.ui.M3E.SHAPE_L);
        wrap.setClickable(true);
        wrap.setFocusable(true);


        LinearLayout inner = Ui.column(this);
        inner.setPadding(Ui.dp(this, 16), Ui.dp(this, 12),
                Ui.dp(this, 16), Ui.dp(this, 13));
        wrap.addView(inner, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout meta = Ui.row(this);
        meta.setGravity(Gravity.CENTER_VERTICAL);
        // 游戏标识：带游戏图标 + 放大加粗的名字，一眼能认出是哪款游戏。
        String pkg = group.items.isEmpty() ? "" : group.items.get(0).pkg;
        if (pkg != null && !pkg.isEmpty()) {
            android.graphics.Bitmap icon = com.dsh.gamedock.util.AppIcons.load(
                    this, pkg, Ui.dp(this, 20));
            if (icon != null) {
                android.widget.ImageView iconView = new android.widget.ImageView(this);
                iconView.setImageBitmap(icon);
                iconView.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
                android.graphics.drawable.GradientDrawable mask =
                        new android.graphics.drawable.GradientDrawable();
                mask.setColor(0x00000000);
                mask.setCornerRadius(Ui.dpF(this, 5));
                iconView.setBackground(mask);
                iconView.setClipToOutline(true);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                        Ui.dp(this, 20), Ui.dp(this, 20));
                ilp.rightMargin = Ui.dp(this, 7);
                meta.addView(iconView, ilp);
            }
        }
        meta.addView(Ui.text(this, group.game, 13.5f, theme.primary, Typeface.BOLD));
        for (String source : sourcesOf(group)) {
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.leftMargin = Ui.dp(this, 6);
            meta.addView(sourceBadge(source), slp);
        }
        TextView time = Ui.text(this, "  " + cardTime(group.publishedAt),
                10.5f, theme.onSurfaceVariant, Typeface.NORMAL);
        meta.addView(time);
        View spacer = new View(this);
        meta.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        if (unread) {
            meta.addView(unreadDot());
        }
        inner.addView(meta);

        TextView title = Ui.text(this, group.title, 15f, theme.onSurface, Typeface.BOLD);
        title.setLineSpacing(Ui.dp(this, 2), 1f);
        title.setMaxLines(3);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(this, 7);
        inner.addView(title, tlp);

        wrap.setOnClickListener(v -> {            for (NewsItem item : group.items) Db.get(this).markNewsRead(item.id);
            NewsItem primary = group.primary(Prefs.get().newsOpenBili());
            if (primary != null) {
                NewsLinker.open(this, primary.game, primary.title, primary.url);
            }
        });
        return wrap;
    }

    /** 来源徽标：官网用 secondaryContainer，B 站用 tertiaryContainer，一眼分开。 */
    private TextView sourceBadge(String source) {
        boolean official = "官网".equals(source);
        int bg = official ? theme.secondaryContainer : theme.tertiaryContainer;
        int fg = official ? theme.onSecondaryContainer : theme.onTertiaryContainer;
        TextView tv = Ui.text(this, source, 9.5f, fg, Typeface.BOLD);
        tv.setPadding(Ui.dp(this, 6), Ui.dp(this, 2), Ui.dp(this, 6), Ui.dp(this, 2));
        tv.setBackground(Ui.rounded(this, bg, com.dsh.gamedock.ui.M3E.SHAPE_FULL));
        return tv;
    }

    private TextView unreadDot() {
        TextView dot = Ui.text(this, "未读", 9.5f, theme.onPrimary, Typeface.BOLD);
        dot.setPadding(Ui.dp(this, 6), Ui.dp(this, 2), Ui.dp(this, 6), Ui.dp(this, 2));
        dot.setBackground(Ui.rounded(this, theme.primary, com.dsh.gamedock.ui.M3E.SHAPE_FULL));
        return dot;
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

    // ------------------------------------------------------------------
    // 空态 / 加载态
    // ------------------------------------------------------------------

    private void renderSkeleton() {
        List<View> cards = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            LinearLayout card = Ui.column(this);
            card.setBackground(Ui.card(this, theme));
            card.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 16));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(this, 10);
            list.addView(card, lp);
            card.addView(metaLine(0.3f, 10));
            card.addView(fullLine(13));
            card.addView(fullLine(13));
            cards.add(card);
        }
        TextView hint = Ui.text(this, "正在收集官方公告与账号动态…", 11f,
                theme.onSurfaceVariant, Typeface.NORMAL);
        hint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = Ui.dp(this, 18);
        list.addView(hint, hlp);

        // 骨架呼吸：微弱透明度脉动，让人看出是「正在加载」而不是坏了。
        ValueAnimator breath = ValueAnimator.ofFloat(1f, 0.55f);
        breath.setDuration(Motion.duration(700));
        breath.setRepeatMode(ValueAnimator.REVERSE);
        breath.setRepeatCount(ValueAnimator.INFINITE);
        breath.addUpdateListener(a -> {
            float v = (float) a.getAnimatedValue();
            for (View card : cards) card.setAlpha(v);
        });
        breath.start();
        skeletonAnim = breath;
    }

    /** 占位条里「内容占 x% + 空白」的一行，用横向 weight 分配宽度。 */
    private View metaLine(float fraction, float heightDp) {
        LinearLayout row = Ui.row(this);
        View bar = new View(this);
        bar.setBackground(Ui.rounded(this, theme.surfaceContainerHighest, 6));
        row.addView(bar, new LinearLayout.LayoutParams(0, Ui.dp(this, heightDp), fraction));
        View spacer = new View(this);
        row.addView(spacer, new LinearLayout.LayoutParams(0, Ui.dp(this, heightDp), 1f - fraction));
        return row;
    }

    private View fullLine(float heightDp) {
        View block = new View(this);
        block.setBackground(Ui.rounded(this, theme.surfaceContainerHighest, 6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, heightDp));
        lp.topMargin = Ui.dp(this, 8);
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
        Sheet sheet = new Sheet(this, theme, "资讯设置");
        LinearLayout content = sheet.content();

        content.addView(toggleRow("新资讯通知", Prefs.get().newsNotify(),
                checked -> Prefs.get().setNewsNotify(checked)));
        content.addView(Ui.divider(this, theme));
        content.addView(toggleRow("详情页显示资讯", Prefs.get().detailNews(),
                checked -> Prefs.get().setDetailNews(checked)));
        content.addView(Ui.divider(this, theme));

        LinearLayout openRow = Ui.row(this);
        openRow.setGravity(Gravity.CENTER_VERTICAL);
        openRow.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        openRow.addView(Ui.text(this, "默认打开", 13f, theme.onSurface, Typeface.NORMAL),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        SegmentedControl openSeg = new SegmentedControl(this, theme,
                new String[]{"官网", "B站"}, Prefs.get().newsOpenBili() ? 1 : 0,
                index -> Prefs.get().setNewsOpenBili(index == 1));
        LinearLayout.LayoutParams segLp = new LinearLayout.LayoutParams(
                Ui.dp(this, 150), Ui.dp(this, 44));
        openRow.addView(openSeg, segLp);
        content.addView(openRow);
        content.addView(Ui.divider(this, theme));

        LinearLayout readRow = Ui.row(this);
        readRow.setGravity(Gravity.CENTER_VERTICAL);
        readRow.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 10));
        readRow.setClickable(true);
        TextView readLabel = Ui.text(this, "全部标记为已读", 13f, theme.onSurface, Typeface.NORMAL);
        readRow.addView(readLabel, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        readRow.addView(Ui.text(this, "全部已读", 12f, theme.primary, Typeface.BOLD));
        Ui.setRipple(readRow, theme, M3E.SHAPE_S);
        readRow.setOnClickListener(v -> {
            Db.get(this).markAllNewsRead();
            sheet.dismiss();
            render();
            snackbar("已全部标记为已读");
        });
        content.addView(readRow);

        sheet.show();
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

    private void refreshOnline() {
        if (refreshing) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - lastRefreshAt < REFRESH_COOLDOWN_MS) {
            flashSubtitle("刚刷新过，稍等几秒");
            return;
        }
        lastRefreshAt = now;
        refreshing = true;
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
                    if (refreshIcon == null) return;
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
        Calendar yesterday = Calendar.getInstance();
        yesterday.add(Calendar.DAY_OF_YEAR, -1);
        if (sameDay(yesterday, t)) return "昨天";
        return new SimpleDateFormat("M 月 d 日", Locale.CHINA).format(new Date(ts));
    }

    private String cardTime(long ts) {
        if (ts <= 0) return "";
        Calendar now = Calendar.getInstance();
        Calendar t = Calendar.getInstance();
        t.setTimeInMillis(ts);
        if (sameDay(now, t)) {
            return new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date(ts));
        }
        return new SimpleDateFormat("MM-dd", Locale.CHINA).format(new Date(ts));
    }

    private static boolean sameDay(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
                && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }

    private void snackbar(String message) {
        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show();
    }
}
