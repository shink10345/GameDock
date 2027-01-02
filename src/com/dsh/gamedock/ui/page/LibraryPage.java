package com.dsh.gamedock.ui.page;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.dsh.gamedock.core.Features;
import com.dsh.gamedock.core.Game;
import com.dsh.gamedock.core.GameStat;
import com.dsh.gamedock.data.Prefs;
import com.dsh.gamedock.ui.BatchSheet;
import com.dsh.gamedock.ui.GameEditSheet;
import com.dsh.gamedock.ui.Host;
import com.dsh.gamedock.ui.Icons;
import com.dsh.gamedock.ui.M3E;
import com.dsh.gamedock.ui.Motion;
import com.dsh.gamedock.ui.Ui;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.ui.widget.GameCard;
import com.dsh.gamedock.ui.widget.HeroCarousel;
import com.dsh.gamedock.ui.widget.M3Button;
import com.dsh.gamedock.ui.widget.M3Dialog;
import com.dsh.gamedock.ui.widget.Sheet;
import com.dsh.gamedock.util.Pinyin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 游戏库：头版、搜索、筛选、卡片网格与批量/单卡操作。
 *
 * <p>0.34.0 起按正常写法重写（此前为反编译产物）。标签直接铺在筛选栏，
 * 标签管理/筛选入口放在「全部游戏」标题右侧，与卡片样式并列。</p>
 */
public final class LibraryPage extends FrameLayout {

    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "gamedock-lib-io");
        t.setDaemon(true);
        return t;
    });

    private static final class SearchEntry {
        final String lowerAll;
        final String title;
        final String tags;
        final String note;
        String pinyinAll;

        SearchEntry(Game g) {
            this.title = g.title == null ? "" : g.title;
            this.tags = g.tags == null ? "" : g.tags;
            this.note = g.note == null ? "" : g.note;
            String pkg = g.pkg == null ? "" : g.pkg;
            this.lowerAll = (title + '\n' + pkg + '\n' + tags + '\n' + note).toLowerCase(Locale.ROOT);
        }

        boolean matches(String q, boolean ascii) {
            if (lowerAll.contains(q)) return true;
            if (!ascii) return false;
            if (pinyinAll == null) {
                String[] t = Pinyin.index(title);
                String[] tg = Pinyin.index(tags);
                String[] n = Pinyin.index(note);
                pinyinAll = t[0] + '\n' + t[1] + '\n'
                        + tg[0] + '\n' + tg[1] + '\n'
                        + n[0] + '\n' + n[1];
            }
            return pinyinAll.contains(q);
        }
    }

    private final Host host;
    private final Theme theme;

    private LinearLayout header;
    private final TextView subtitle;
    private final View searchButton;
    private View searchWrap;
    private EditText searchInput;
    private View clearButton;
    private final LinearLayout heroSection;
    private HeroCarousel hero;
    private final View banner;
    private final View updateBanner;
    private final View styleButton;
    private final View tagButton;
    private final TextView gridCount;
    private final LinearLayout filterBar;
    private final GridLayout grid;
    private final View emptyState;
    private TextView emptyTitle;
    private TextView emptyBody;
    private M3Button emptyScan;
    private M3Button emptyClear;
    private final View addLink;
    private ScrollView scroll;
    private LinearLayout content;
    private ImageView scanIcon;

    private final Map<String, GameCard> cards = new HashMap<>();
    private final Map<String, SearchEntry> searchIndex = new HashMap<>();
    private final Map<String, Long> totals = new HashMap<>();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable renderQuery = () -> render(false);

    private List<Game> games = new ArrayList<>();
    private String query = "";
    private String tagFilter = "";
    /** 0 全部，1 收藏，2 可更新（仅更新功能开启时）。 */
    private int filterMode;
    private int cardStyle = Prefs.get().cardStyle();
    private String activePkg;
    private boolean scanning;
    private boolean heroEnabled = true;
    private boolean heroHasData;
    private int updateCount;
    private int storeUpdateCount;
    private boolean usageGranted;
    private TextView[] filterChips = new TextView[0];
    private int topInset;
    private int bottomInset;
    private int savedScroll;
    private com.dsh.gamedock.ui.theme.LiquidGlass.GlassHeaderDock glassHeaderDock;

    public LibraryPage(Context context, Host host) {
        super(context);
        this.host = host;
        this.theme = host.theme();
        setBackgroundColor(theme.liquidGlass ? android.graphics.Color.TRANSPARENT : theme.surface);

        // 头部：标题 + 四个入口
        header = Ui.column(context);
        header.setPadding(Ui.dp(context, theme.liquidGlass ? 16 : 20),
                Ui.dp(context, 12),
                Ui.dp(context, theme.liquidGlass ? 12 : 20),
                Ui.dp(context, theme.liquidGlass ? 12 : 8));
        LinearLayout titleRow = Ui.row(context);
        TextView big = Ui.text(context, "游迹", M3E.HEADLINE_LARGE, theme.onSurface, Typeface.BOLD);
        titleRow.addView(big, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        searchButton = Ui.iconButton(context, theme, Icons.of("search"), 22,
                theme.onSurfaceVariant, v -> toggleSearch());
        View sortButton = Ui.iconButton(context, theme, Icons.of("tune"), 22,
                theme.onSurfaceVariant, v -> showSort());
        View batchButton = Ui.iconButton(context, theme, Icons.of("apps"), 22,
                theme.onSurfaceVariant, v -> BatchSheet.show((Activity) getContext(), theme, host));
        View scanButton = Ui.iconButton(context, theme, Icons.of("refresh"), 22,
                theme.primary, v -> {
                    spinRefreshIcon();
                    host.requestScan();
                });
        scanIcon = (ImageView) ((ViewGroup) scanButton).getChildAt(0);
        int btnGap = theme.liquidGlass ? Ui.dp(context, 6) : 0;
        titleRow.addView(searchButton);
        addWithLeftGap(titleRow, sortButton, btnGap);
        addWithLeftGap(titleRow, batchButton, btnGap);
        addWithLeftGap(titleRow, scanButton, btnGap);
        header.addView(titleRow);
        subtitle = Ui.text(context, "自动识别手机游戏与渠道", 12f,
                theme.onSurfaceVariant, Typeface.NORMAL);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(context, 2);
        header.addView(subtitle, slp);

        // 搜索栏（默认隐藏）
        searchWrap = buildSearchBar(context);

        scroll = new ScrollView(context);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        content = Ui.column(context);
        content.setPadding(Ui.dp(context, 16), 0, Ui.dp(context, 16), Ui.dp(context, 32));
        scroll.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (theme.liquidGlass) {
            // 柔光玻璃模式：全屏滚动贯穿，顶部悬浮 32dp 实时模糊玻璃岛，卡片从顶栏下方滑过自然虚化。
            addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            glassHeaderDock = new com.dsh.gamedock.ui.theme.LiquidGlass.GlassHeaderDock(
                    context, theme, Ui.RADIUS_SECTION);
            LinearLayout dockBody = Ui.column(context);
            dockBody.addView(header, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            dockBody.addView(searchWrap, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            glassHeaderDock.addView(dockBody, new LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            glassHeaderDock.attachBackdrop(scroll);
            LayoutParams dockLp = new LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP);
            dockLp.leftMargin = Ui.dp(context, 12);
            dockLp.rightMargin = Ui.dp(context, 12);
            dockLp.topMargin = Ui.dp(context, 6);
            addView(glassHeaderDock, dockLp);
            glassHeaderDock.addOnLayoutChangeListener(
                    (v, l, t, r, b, ol, ot, or, ob) -> syncGlassContentPadding());
        } else {
            LinearLayout root = Ui.column(context);
            addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            root.addView(header, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            root.addView(searchWrap, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            root.addView(scroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }

        banner = buildPermissionBanner(context);
        // 初始即按真实授权状态显示，避免先渲染横幅、数据到达后再收起导致整页上跳。
        banner.setVisibility(com.dsh.gamedock.track.UsageAccess.has(context) ? GONE : VISIBLE);
        content.addView(banner);
        updateBanner = buildUpdateBanner(context);
        updateBanner.setVisibility(GONE);
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ulp.topMargin = Ui.dp(context, 10);
        content.addView(updateBanner, ulp);

        heroSection = buildHero(context);
        content.addView(heroSection);

        // 「全部游戏 N 款」+ 标签/样式入口
        LinearLayout gridHeader = Ui.row(context);
        TextView gridTitle = Ui.text(context, "全部游戏", M3E.TITLE_MEDIUM,
                theme.onSurface, Typeface.BOLD);
        gridHeader.addView(gridTitle);
        gridCount = Ui.text(context, "0 款", 12f, theme.onSurfaceVariant, Typeface.NORMAL);
        LinearLayout.LayoutParams countLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        countLp.leftMargin = Ui.dp(context, 8);
        gridHeader.addView(gridCount, countLp);
        View spacer = new View(context);
        gridHeader.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        tagButton = Ui.iconButton(context, theme, Icons.of("tag"), 20,
                theme.onSurfaceVariant, v -> showTagFilter(), 6);
        tagButton.setContentDescription("标签");
        LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(Ui.dp(context, 40), Ui.dp(context, 32));
        tagLp.leftMargin = Ui.dp(context, 8);
        gridHeader.addView(tagButton, tagLp);
        styleButton = Ui.iconButton(context, theme, Icons.of("cardstyle"), 20,
                theme.onSurfaceVariant, v -> showCardStyle(), 6);
        styleButton.setContentDescription("卡片样式");
        LinearLayout.LayoutParams styleLp = new LinearLayout.LayoutParams(
                Ui.dp(context, 40), Ui.dp(context, 32));
        styleLp.leftMargin = Ui.dp(context, 8);
        gridHeader.addView(styleButton, styleLp);
        LinearLayout.LayoutParams ghLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ghLp.topMargin = Ui.dp(context, 18);
        content.addView(gridHeader, ghLp);

        HorizontalScrollView filterScroll = new HorizontalScrollView(context);
        filterScroll.setHorizontalScrollBarEnabled(false);
        filterScroll.setOverScrollMode(OVER_SCROLL_NEVER);
        filterBar = Ui.row(context);
        filterScroll.addView(filterBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = Ui.dp(context, 8);
        content.addView(filterScroll, flp);
        rebuildFilterChips();

        grid = new GridLayout(context);
        grid.setColumnCount(columns());
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.topMargin = Ui.dp(context, 10);
        content.addView(grid, glp);

        emptyState = buildEmpty(context);
        emptyState.setVisibility(GONE);
        content.addView(emptyState);

        addLink = Ui.text(context, "＋ 添加未识别的游戏", 13f, theme.primary, Typeface.BOLD);
        ((TextView) addLink).setGravity(Gravity.CENTER);
        ((TextView) addLink).setPadding(0, Ui.dp(context, 18), 0, Ui.dp(context, 10));
        addLink.setOnClickListener(v -> host.openAddGames());
        content.addView(addLink);

        updateStyleButton();
    }

    private static void addWithLeftGap(LinearLayout row, View child, int gapPx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = gapPx;
        row.addView(child, lp);
    }

    private void syncGlassContentPadding() {
        if (glassHeaderDock == null || content == null) return;
        int dockH = glassHeaderDock.getHeight();
        int topPad = dockH > 0
                ? (topInset + Ui.dp(getContext(), 6) + dockH + Ui.dp(getContext(), 10))
                : (topInset + Ui.dp(getContext(), 96));
        int bottomPad = bottomInset + Ui.dp(getContext(), 16);
        int side = Ui.dp(getContext(), 16);
        if (Math.abs(content.getPaddingTop() - topPad) > 2
                || content.getPaddingBottom() != bottomPad) {
            content.setPadding(side, topPad, side, bottomPad);
        }
    }

    // ------------------------------------------------------------------
    // 对外 API
    // ------------------------------------------------------------------

    public void setInsets(int top, int bottom) {
        topInset = top;
        bottomInset = bottom;
        if (glassHeaderDock != null) {
            LayoutParams lp = (LayoutParams) glassHeaderDock.getLayoutParams();
            lp.topMargin = top + Ui.dp(getContext(), 6);
            glassHeaderDock.setLayoutParams(lp);
            syncGlassContentPadding();
            return;
        }
        // 头部必须让开状态栏，否则标题会压在时间/信号上。
        if (header != null) {
            header.setPadding(Ui.dp(getContext(), 20), top + Ui.dp(getContext(), 12),
                    Ui.dp(getContext(), 20), Ui.dp(getContext(), 8));
        }
        content.setPadding(Ui.dp(getContext(), 16), Ui.dp(getContext(), 8),
                Ui.dp(getContext(), 16), bottom + Ui.dp(getContext(), 16));
    }

    public void restoreScroll(int y) {
        savedScroll = Math.max(0, y);
        scroll.post(() -> scroll.scrollTo(0, savedScroll));
    }

    /** 扫描开始时清掉筛选/搜索，避免"扫完看不到新游戏"。 */
    public void resetFilterForScan() {
        filterMode = 0;
        tagFilter = "";
        query = "";
        if (searchInput != null) searchInput.setText("");
        if (searchWrap != null) closeSearch();
        applyHeroVisibility();
        rebuildFilterChips();
    }

    public void setPlayTotals(Map<String, Long> map) {
        totals.clear();
        if (map != null) totals.putAll(map);
    }

    public int scrollY() {
        return scroll == null ? 0 : scroll.getScrollY();
    }

    public void scrollToTop() {
        if (scroll != null) scroll.smoothScrollTo(0, 0);
    }

    public int currentScrollY() {
        return scroll.getScrollY();
    }

    public View heroView() {
        return hero;
    }

    public void setHeroEnabled(boolean enabled) {
        heroEnabled = enabled;
        applyHeroVisibility();
    }

    public void setHeroStyle(int style) {
        hero.setStyle(style);
    }

    public void setTopGames(List<GameStat> top) {
        heroHasData = top != null && !top.isEmpty();
        hero.setItems(top == null ? Collections.emptyList() : top);
        applyHeroVisibility();
    }

    public void setGames(List<Game> list) {
        games = list == null ? new ArrayList<>() : list;
        Set<String> present = new HashSet<>(games.size());
        searchIndex.clear();
        for (Game g : games) {
            present.add(g.pkg);
            searchIndex.put(g.pkg, new SearchEntry(g));
        }
        cards.keySet().retainAll(present);
        rebuildFilterChips();
        render(true);
    }

    public void setActive(String pkg) {
        activePkg = pkg;
        if (hero != null) hero.setActive(pkg);
        for (GameCard card : cards.values()) {
            card.setActive(card.game() != null && card.game().pkg.equals(pkg));
        }
    }

    public void setUsageGranted(boolean granted) {
        usageGranted = granted;
        banner.setVisibility(granted ? GONE : VISIBLE);
        updateSubtitle();
    }

    public void setUpdateInfo(int installedCount, int availableCount) {
        updateCount = Math.max(0, installedCount);
        storeUpdateCount = Math.max(0, availableCount);
        boolean visible = Features.UPDATES && (storeUpdateCount > 0 || updateCount > 0);
        updateBanner.setVisibility(visible ? VISIBLE : GONE);
        if (visible) {
            TextView title = (TextView) ((ViewGroup) ((LinearLayout) updateBanner).getChildAt(1)).getChildAt(0);
            if (storeUpdateCount > 0) {
                title.setText("有 " + storeUpdateCount + " 款游戏可更新");
                updateBanner.setOnClickListener(v -> host.openStoreUpdates());
            } else {
                title.setText("有 " + updateCount + " 款游戏已更新");
                updateBanner.setOnClickListener(v -> host.openUpdates());
            }
        }
        updateSubtitle();
    }

    public void setScanning(boolean value) {
        scanning = value;
        updateSubtitle();
        // 扫描中让刷新图标自己转：点击就转一整圈，扫描没结束就接着转。
        // 结束时不再硬停，让当前这一圈转完再归零，避免转过一半被掰回去。
        if (value) spinRefreshIcon();
    }

    /** 刷新图标转一圈；仍在扫描就再转一圈，停止时自然停在 0°。 */
    private void spinRefreshIcon() {
        if (scanIcon == null) return;
        scanIcon.animate().cancel();
        scanIcon.setRotation(0f);
        scanIcon.animate()
                .rotation(360f)
                .setDuration(Motion.duration(650))
                .setInterpolator(Motion.STANDARD)
                .withEndAction(() -> {
                    if (scanIcon == null) return;
                    scanIcon.setRotation(0f);
                    if (scanning) spinRefreshIcon();
                })
                .start();
    }

    public boolean isSearchOpen() {
        return searchWrap.getVisibility() == VISIBLE;
    }

    public boolean closeSearch() {
        if (!isSearchOpen()) return false;
        searchWrap.setVisibility(GONE);
        clearButton.setVisibility(GONE);
        query = "";
        searchInput.setText("");
        render(false);
        return true;
    }

    // ------------------------------------------------------------------
    // 渲染
    // ------------------------------------------------------------------

    private void render(boolean animate) {
        render(animate, 0);
    }

    private void render(boolean animate, int slideDirection) {
        applyHeroVisibility();
        List<Game> filtered = filterGames();
        boolean sameOrder = sameOrder(filtered);
        Map<String, int[]> before = null;
        if (!sameOrder) {
            before = new HashMap<>();
            for (GameCard card : cards.values()) {
                Game g = card.game();
                if (g != null) before.put(g.pkg, new int[]{card.getLeft(), card.getTop()});
            }
            grid.removeAllViews();
        }
        for (int i = 0; i < filtered.size(); i++) {
            Game game = filtered.get(i);
            boolean isActive = game.pkg.equals(activePkg);
            GameCard card = cards.get(game.pkg);
            boolean created = card == null;
            long totalMs = totals.containsKey(game.pkg) ? totals.get(game.pkg) : 0L;
            if (created) {
                card = new GameCard(getContext(), theme, game, isActive,
                        this::openDetail, this::showGameActions, cardStyle);
                cards.put(game.pkg, card);
            }
            card.bind(game, isActive, totalMs);
            if (!sameOrder) grid.addView(card, cardParams());
            if (animate && created) {
                card.setAlpha(0f);
                card.animate().alpha(1f).setStartDelay(Math.min(Motion.delay(i * 14L), Motion.delay(220L)))
                        .setDuration(Motion.duration(200)).start();
            }
        }
        final Map<String, int[]> positions = before;
        if (positions != null && !positions.isEmpty()) {
            grid.post(() -> animateReorder(positions));
        }

        gridCount.setText(filtered.size() + " 款");
        boolean empty = filtered.isEmpty();
        if (empty) updateEmptyState();
        emptyState.setVisibility(empty ? VISIBLE : GONE);
        addLink.setVisibility(empty ? GONE : VISIBLE);
        updateSubtitle();
    }

    /**
     * 筛选/标签切换：先重建，再让整块内容淡入并轻微上移。
     * 原来切换是整块内容瞬间替换，看起来像闪一下。
     */
    private void renderFilterChange() {
        render(false);
        grid.animate().cancel();
        grid.setAlpha(0f);
        grid.setTranslationY(Ui.dp(getContext(), 6));
        grid.animate().alpha(1f).translationY(0f)
                .setDuration(Motion.duration(180))
                .setInterpolator(Motion.STANDARD).start();
        if (emptyState.getVisibility() == View.VISIBLE) {
            emptyState.animate().cancel();
            emptyState.setAlpha(0f);
            emptyState.animate().alpha(1f)
                    .setDuration(Motion.duration(180)).start();
        }
    }

    /** 位置变化时用 FLIP 从旧位置滑到新位置（置顶/筛选切换）。 */
    private void animateReorder(Map<String, int[]> before) {
        for (GameCard card : cards.values()) {
            Game g = card.game();
            if (g == null) continue;
            int[] old = before.get(g.pkg);
            if (old == null) continue;
            int dx = old[0] - card.getLeft();
            int dy = old[1] - card.getTop();
            if (dx == 0 && dy == 0) continue;
            card.setTranslationX(dx);
            card.setTranslationY(dy);
            card.animate().translationX(0f).translationY(0f)
                    .setDuration(Motion.duration(340))
                    .setInterpolator(Motion.EMPHASIZED).start();
        }
    }

    private List<Game> filterGames() {
        List<Game> out = new ArrayList<>();
        String q = query.trim().toLowerCase(Locale.ROOT);
        boolean ascii = !q.isEmpty() && Pinyin.isAsciiQuery(q);
        for (Game g : games) {
            if (filterMode == 1 && !g.favorite) continue;
            if (Features.UPDATES && filterMode == 2
                    && !g.hasStoreUpdate() && !g.hasPendingUpdate()) continue;
            if (!tagFilter.isEmpty() && !tagsContain(g.tags, tagFilter)) continue;
            if (q.isEmpty()) {
                out.add(g);
                continue;
            }
            SearchEntry entry = searchIndex.get(g.pkg);
            if (entry == null) {
                entry = new SearchEntry(g);
                searchIndex.put(g.pkg, entry);
            }
            if (entry.matches(q, ascii)) out.add(g);
        }
        return out;
    }

    private boolean sameOrder(List<Game> filtered) {
        if (grid.getChildCount() != filtered.size()) return false;
        for (int i = 0; i < filtered.size(); i++) {
            View child = grid.getChildAt(i);
            if (!(child instanceof GameCard)) return false;
            Game bound = ((GameCard) child).game();
            if (bound == null || !bound.pkg.equals(filtered.get(i).pkg)) return false;
        }
        return true;
    }

    private void openDetail(Game game) {
        host.openDetail(game);
    }

    // ------------------------------------------------------------------
    // 构建各块
    // ------------------------------------------------------------------

    private View buildSearchBar(Context context) {
        LinearLayout wrap = Ui.column(context);
        wrap.setVisibility(GONE);
        wrap.setPadding(Ui.dp(context, 20), Ui.dp(context, 4), Ui.dp(context, 20), Ui.dp(context, 4));
        LinearLayout row = Ui.row(context);
        row.setBackground(Ui.rounded(context, theme.surfaceContainerHigh, M3E.SHAPE_FULL));
        row.setPadding(Ui.dp(context, 14), 0, Ui.dp(context, 6), 0);
        row.addView(Ui.icon(context, Icons.of("search"), 18, theme.onSurfaceVariant));
        searchInput = new EditText(context);
        searchInput.setHint("搜索游戏、拼音或标签");
        searchInput.setHintTextColor(theme.onSurfaceVariant);
        searchInput.setTextColor(theme.onSurface);
        searchInput.setTextSize(14f);
        searchInput.setSingleLine(true);
        searchInput.setBackground(null);
        searchInput.setPadding(Ui.dp(context, 10), 0, Ui.dp(context, 10), 0);
        row.addView(searchInput, new LinearLayout.LayoutParams(0,
                Ui.dp(context, 46), 1f));
        clearButton = Ui.iconButton(context, theme, Icons.of("close"), 18,
                theme.onSurfaceVariant, v -> {
                    searchInput.setText("");
                    query = "";
                    render(false);
                });
        clearButton.setVisibility(GONE);
        row.addView(clearButton);
        wrap.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 46)));
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                query = s.toString();
                clearButton.setVisibility(query.isEmpty() ? GONE : VISIBLE);
                ui.removeCallbacks(renderQuery);
                ui.postDelayed(renderQuery, 90);
            }
        });
        return wrap;
    }

    private LinearLayout buildHero(Context context) {
        LinearLayout section = Ui.column(context);
        LinearLayout head = Ui.row(context);
        head.addView(Ui.text(context, "继续游玩", 14f, theme.onSurface, Typeface.BOLD),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(Ui.text(context, "近 7 天", 11f, theme.onSurfaceVariant, Typeface.NORMAL));
        section.addView(head);
        hero = new HeroCarousel(context, theme, Prefs.get().heroStyle(),
                g -> host.openDetail(g), g -> host.launchGame(g), this::showGameActions);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = Ui.dp(context, 10);
        section.addView(hero, hlp);
        applyHeroVisibility();
        return section;
    }

    private void applyHeroVisibility() {
        if (heroSection == null) return;
        boolean visible = heroEnabled && heroHasData && query.trim().isEmpty();
        heroSection.setVisibility(visible ? VISIBLE : GONE);
    }

    private View buildPermissionBanner(Context context) {
        LinearLayout box = Ui.row(context);
        Ui.applyCard(box, theme);
        box.setPadding(Ui.dp(context, 14), Ui.dp(context, 12), Ui.dp(context, 14), Ui.dp(context, 12));
        box.addView(Ui.icon(context, Icons.of("bolt"), 20, theme.primary));
        LinearLayout texts = Ui.column(context);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = Ui.dp(context, 12);
        box.addView(texts, tlp);
        texts.addView(Ui.text(context, "开启「使用情况访问」", 14f, theme.onSurface, Typeface.BOLD));
        texts.addView(Ui.text(context, "用于识别游戏并统计真实游玩时长", 12f,
                theme.onSurfaceVariant, Typeface.NORMAL));
        TextView action = Ui.text(context, "去开启", 12f, theme.primary, Typeface.BOLD);
        action.setPadding(Ui.dp(context, 10), Ui.dp(context, 6), Ui.dp(context, 10), Ui.dp(context, 6));
        action.setClickable(true);
        action.setOnClickListener(v -> host.requestUsageAccess());
        box.addView(action);
        return box;
    }

    private View buildUpdateBanner(Context context) {
        LinearLayout box = Ui.row(context);
        box.setBackground(Ui.card(context, theme));
        box.setPadding(Ui.dp(context, 14), Ui.dp(context, 12), Ui.dp(context, 14), Ui.dp(context, 12));
        box.addView(Ui.icon(context, Icons.of("download"), 20, theme.primary));
        LinearLayout texts = Ui.column(context);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = Ui.dp(context, 12);
        box.addView(texts, tlp);
        texts.addView(Ui.text(context, "", 14f, theme.onSurface, Typeface.BOLD));
        texts.addView(Ui.text(context, "点按查看详情", 12f,
                theme.onSurfaceVariant, Typeface.NORMAL));
        return box;
    }

    private View buildEmpty(Context context) {
        LinearLayout box = Ui.column(context);
        box.setPadding(0, Ui.dp(context, 48), 0, Ui.dp(context, 24));
        box.setGravity(Gravity.CENTER_HORIZONTAL);

        ImageView icon = Ui.icon(context, Icons.of("gamepad"), 52,
                Theme.alpha(theme.onSurfaceVariant, 0.4f));
        box.addView(icon);

        emptyTitle = Ui.text(context, "还没有识别到游戏", 16f, theme.onSurface, Typeface.BOLD);
        emptyTitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(context, 14);
        box.addView(emptyTitle, tlp);

        emptyBody = Ui.text(context, "", 12.5f, theme.onSurfaceVariant, Typeface.NORMAL);
        emptyBody.setGravity(Gravity.CENTER);
        emptyBody.setLineSpacing(Ui.dp(context, 3), 1f);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Ui.dp(context, 8);
        box.addView(emptyBody, blp);

        // 两个出口：没游戏时去扫描，筛不出结果时清条件。图标只给扫描，避免「查看全部」配刷新图标。
        emptyScan = new M3Button(context, theme, "重新扫描", Icons.of("refresh"), M3Button.TONAL);
        emptyScan.setOnClickListener(v -> host.requestScan());
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(context, 44));
        slp.topMargin = Ui.dp(context, 18);
        box.addView(emptyScan, slp);

        emptyClear = new M3Button(context, theme, "查看全部", 0, M3Button.TONAL);
        emptyClear.setOnClickListener(v -> {
            resetFilterForScan();
            renderFilterChange();
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(context, 44));
        clp.topMargin = Ui.dp(context, 18);
        box.addView(emptyClear, clp);
        emptyClear.setVisibility(View.GONE);
        return box;
    }

    /** 空态不是一种情况：没识别到游戏 / 搜索无结果 / 收藏为空 要说不同的话、给不同的出口。 */
    private void updateEmptyState() {
        String q = query == null ? "" : query.trim();
        if (games.isEmpty()) {
            emptyTitle.setText("还没有识别到游戏");
            emptyBody.setText("点右上角的刷新按钮重新扫描已安装的应用，\n识别出的游戏会出现在这里。");
            setEmptyAction("重新扫描", true);
        } else if (!q.isEmpty()) {
            emptyTitle.setText("没有找到匹配的游戏");
            emptyBody.setText("换个关键词试试，或者清除搜索条件。");
            setEmptyAction("清除搜索", false);
        } else if (!tagFilter.isEmpty()) {
            emptyTitle.setText("「" + tagFilter + "」下还没有游戏");
            emptyBody.setText("给游戏加上这个标签，或切回全部。");
            setEmptyAction("查看全部", false);
        } else if (filterMode == 1) {
            emptyTitle.setText("收藏夹还是空的");
            emptyBody.setText("在游戏卡片上长按，或进入详情页后收藏。");
            setEmptyAction("查看全部", false);
        } else if (filterMode == 2) {
            emptyTitle.setText("没有可更新的游戏");
            emptyBody.setText("已安装的游戏都是最新版本。");
            setEmptyAction("查看全部", false);
        } else {
            emptyTitle.setText("没有符合条件的游戏");
            emptyBody.setText("试试换个筛选条件。");
            setEmptyAction("查看全部", false);
        }
    }

    private void setEmptyAction(String label, boolean isScan) {
        emptyScan.setVisibility(isScan ? View.VISIBLE : View.GONE);
        emptyClear.setVisibility(isScan ? View.GONE : View.VISIBLE);
        if (!isScan) emptyClear.setText(label);
    }

    // ------------------------------------------------------------------
    // 筛选栏 / 排序 / 样式
    // ------------------------------------------------------------------

    /** 自定义标签直接铺在筛选栏：全部 / 收藏（/ 可更新）/ 每个标签。 */
    private void rebuildFilterChips() {
        if (filterBar == null) return;
        Context context = getContext();
        filterBar.removeAllViews();
        List<String> labels = new ArrayList<>();
        labels.add("全部");
        labels.add("收藏");
        if (Features.UPDATES) labels.add("可更新");
        List<String> tags = new ArrayList<>();
        for (Game g : games) {
            for (String t : splitTags(g.tags)) {
                if (!tags.contains(t)) tags.add(t);
            }
        }
        Collections.sort(tags);
        labels.addAll(tags);
        filterChips = new TextView[labels.size()];
        for (int i = 0; i < labels.size(); i++) {
            final int index = i;
            final String tag = i >= (labels.size() - tags.size()) && !tags.isEmpty()
                    ? labels.get(i) : null;
            boolean active = tag != null ? tag.equals(tagFilter)
                    : tagFilter.isEmpty() && filterMode == index;
            TextView chip = Ui.text(context, labels.get(i), 13f,
                    active ? (theme.liquidGlass ? theme.onPrimary : theme.onSecondaryContainer)
                            : theme.onSurfaceVariant,
                    (theme.liquidGlass && !active) ? Typeface.NORMAL : Typeface.BOLD);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(Ui.dp(context, 14), Ui.dp(context, 7),
                    Ui.dp(context, 14), Ui.dp(context, 7));
            if (theme.liquidGlass) {
                chip.setBackground(new com.dsh.gamedock.ui.theme.MiuixSquircle.SquircleDrawable(
                        context,
                        active ? theme.primary : theme.surfaceContainer,
                        M3E.SHAPE_FULL));
            } else {
                chip.setBackground(Ui.rounded(context,
                        active ? theme.secondaryContainer : theme.surfaceContainerHigh,
                        M3E.SHAPE_FULL));
            }
            chip.setClickable(true);
            chip.setFocusable(true);
            Ui.setRipple(chip, theme, M3E.SHAPE_FULL);
            chip.setOnClickListener(v -> {
                if (tag != null) {
                    tagFilter = tag;
                    filterMode = 0;
                } else {
                    filterMode = index;
                    tagFilter = "";
                }
                rebuildFilterChips();
                renderFilterChange();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(context, 34));
            lp.rightMargin = Ui.dp(context, 8);
            filterBar.addView(chip, lp);
            filterChips[i] = chip;
        }
    }

    private static List<String> splitTags(String tags) {
        List<String> out = new ArrayList<>();
        if (tags == null || tags.isEmpty()) return out;
        for (String part : tags.split("[,，;；]")) {
            String t = part.trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    private static boolean tagsContain(String tags, String target) {
        for (String t : splitTags(tags)) {
            if (t.equalsIgnoreCase(target)) return true;
        }
        return false;
    }

    private void showSort() {
        Sheet sheet = new Sheet(getContext(), theme, "排序方式");
        String[] labels = {"最近游玩", "名称", "总时长", "最近添加", "启动次数", "安装时间", "应用大小"};
        String[] subs = {"按上次游玩时间倒序", "按中文名称排序", "按历史游玩时长倒序",
                "按加入游戏库的时间倒序", "按历史启动次数倒序", "按系统安装时间倒序", "按安装包体积倒序"};
        int current = Prefs.get().sortMode();
        for (int i = 0; i < labels.length; i++) {
            final int mode = i;
            sheet.addAction(i == current ? Icons.of("check") : 0, labels[i], subs[i], () -> {
                Prefs.get().setSortMode(mode);
                host.reloadLibrary();
            }, true);
        }
        sheet.show();
    }

    private String styleName() {
        return cardStyle == GameCard.STYLE_COMPACT ? "紧凑列表" : "标准";
    }

    private void updateStyleButton() {
        if (styleButton != null) {
            styleButton.setContentDescription("卡片样式，当前 " + styleName());
        }
    }

    private int availableWidthPx() {
        int w = getWidth();
        if (w <= 0) w = getResources().getDisplayMetrics().widthPixels;
        return Math.max(1, w - Ui.dp(getContext(), 32));
    }

    private int columnsForWidth(int totalWidthPx) {
        float density = Math.max(1f, getResources().getDisplayMetrics().density);
        float availDp = Math.max(1f, (totalWidthPx - Ui.dp(getContext(), 32)) / density);
        if (cardStyle == GameCard.STYLE_COMPACT) {
            return availDp >= 680f ? 2 : 1;
        }
        return Math.max(2, Math.min(4, (int) (availDp / 172f)));
    }

    private int columns() {
        int w = getWidth() > 0 ? getWidth() : getResources().getDisplayMetrics().widthPixels;
        return columnsForWidth(w);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || w == oldw || grid == null) return;
        int cols = columnsForWidth(w);
        if (grid.getColumnCount() != cols || oldw > 0) {
            grid.removeAllViews();
            grid.setColumnCount(cols);
            post(() -> render(false));
        }
    }

    private GridLayout.LayoutParams cardParams() {
        int cols = columns();
        int margin = Ui.dp(getContext(), 8);
        int width = Math.max(1, (availableWidthPx() - margin * 2 * cols) / cols);
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = width;
        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED);
        lp.setMargins(margin, 0, margin, Ui.dp(getContext(), 10));
        return lp;
    }

    private void showCardStyle() {
        Sheet sheet = new Sheet(getContext(), theme, "卡片样式");
        int[] styles = {GameCard.STYLE_STANDARD, GameCard.STYLE_COMPACT};
        String[] labels = {"标准", "紧凑列表"};
        String[] subs = {"两列卡片：图标、名称、累计时长、状态与版本",
                "单列一行，一屏能看更多游戏"};
        for (int i = 0; i < styles.length; i++) {
            final int style = styles[i];
            sheet.addAction(style == cardStyle ? Icons.of("check") : 0, labels[i], subs[i],
                    () -> applyCardStyle(style), true);
        }
        sheet.show();
    }

    private void applyCardStyle(int style) {
        if (style == cardStyle) return;
        cardStyle = style;
        Prefs.get().setCardStyle(style);
        updateStyleButton();
        // 先快速淡出旧网格，重建后再淡入：切换不会"卡一下"地硬切。
        final int next = style;
        grid.animate().cancel();
        grid.animate().alpha(0f).setDuration(Motion.duration(110))
                .withEndAction(() -> {
                    cards.clear();
                    grid.removeAllViews();
                    grid.setColumnCount(columns());
                    render(false);
                    grid.setAlpha(0f);
                    grid.animate().alpha(1f).setDuration(Motion.duration(160))
                            .setInterpolator(Motion.STANDARD).start();
                }).start();
    }

    /** 标签面板：列出所有标签，点一个直接筛选。 */
    private void showTagFilter() {
        List<String> tags = new ArrayList<>();
        for (Game g : games) {
            for (String t : splitTags(g.tags)) {
                if (!tags.contains(t)) tags.add(t);
            }
        }
        Collections.sort(tags);
        Sheet sheet = new Sheet(getContext(), theme, "标签");
        if (tags.isEmpty()) {
            sheet.addAction(0, "还没有标签", "长按游戏 → 编辑信息 可以添加标签", null);
        } else {
            for (String tag : tags) {
                String label = tag;
                sheet.addAction(tag.equals(tagFilter) ? Icons.of("check") : 0, label, "按标签筛选", () -> {
                    tagFilter = label;
                    filterMode = 0;
                    rebuildFilterChips();
                    renderFilterChange();
                }, true);
            }
            sheet.addAction(Icons.of("close"), "清除标签筛选", null, () -> {
                tagFilter = "";
                rebuildFilterChips();
                renderFilterChange();
            });
        }
        sheet.show();
    }

    private void showGameActions(Game game) {
        Sheet sheet = new Sheet(getContext(), theme, game.title);
        sheet.addAction(Icons.of("play"), "启动游戏",
                game.channelName.isEmpty() ? "未知渠道" : game.channelName,
                () -> host.launchGame(game));
        sheet.addAction(Icons.of("star"), game.favorite ? "取消收藏" : "收藏",
                "收藏后可在「收藏」里快速找到", () -> IO.execute(() -> {
                    host.repo().setFavorite(game.pkg, !game.favorite);
                    ui.post(host::reloadLibrary);
                }));
        sheet.addAction(Icons.of("pin"), game.pinned ? "取消置顶" : "置顶",
                "置顶的游戏排在游戏库最前", () -> IO.execute(() -> {
                    host.repo().setPinned(game.pkg, !game.pinned);
                    ui.post(host::reloadLibrary);
                }));
        boolean noTrack = Prefs.get().isNoTrack(game.pkg);
        sheet.addAction(Icons.of("timer"), noTrack ? "恢复计时" : "不记录时间",
                noTrack ? "重新统计这款游戏的时长与启动" : "保留在库中，但不统计时长与启动", () -> {
                    Prefs.get().setNoTrack(game.pkg, !noTrack);
                    host.reloadLibrary();
                });
        sheet.addAction(Icons.of("edit"), "编辑信息", "修改名称、渠道、标签与备注",
                () -> GameEditSheet.show((Activity) getContext(), theme, game,
                        host::reloadLibrary));
        sheet.addAction(Icons.of("hide"), "从游戏库隐藏", "可在设置里恢复",
                () -> new M3Dialog(getContext(), theme, "隐藏这款游戏？",
                        "游戏仍会保留在设备上，可随时在设置 → 数据 → 已隐藏的游戏里恢复。",
                        "取消", "隐藏", theme.error, () -> IO.execute(() -> {
                    host.repo().setHidden(game.pkg, true);
                    ui.post(() -> {
                        host.snack("已移出游戏库");
                        host.reloadLibrary();
                    });
                })).show());
        sheet.show();
    }

    // ------------------------------------------------------------------
    // 搜索
    // ------------------------------------------------------------------

    private void toggleSearch() {
        if (isSearchOpen()) {
            closeSearch();
        } else {
            openSearch();
        }
    }

    private void openSearch() {
        searchWrap.setVisibility(VISIBLE);
        searchWrap.setAlpha(0f);
        searchWrap.setTranslationY(-Ui.dpF(getContext(), 6));
        searchWrap.animate().alpha(1f).translationY(0f)
                .setDuration(Motion.duration(180)).setInterpolator(Motion.STANDARD).start();
        searchInput.requestFocus();
        android.view.inputmethod.InputMethodManager im = (android.view.inputmethod.InputMethodManager)
                getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im != null) im.showSoftInput(searchInput, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
    }

    private void updateSubtitle() {
        if (scanning) {
            subtitle.setText("正在扫描已安装应用…");
            return;
        }
        String base = games.isEmpty() ? "自动识别手机游戏与渠道"
                : "手机 · " + games.size() + " 款游戏";
        if (Features.UPDATES && storeUpdateCount > 0) {
            base += " · " + storeUpdateCount + " 可更新";
        }
        subtitle.setText(base);
    }
}
