package com.dsh.gamedock.ui.page;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.TextUtils;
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
import com.dsh.gamedock.track.NewsAiSummarizer;
import com.dsh.gamedock.track.NewsDigest;
import com.dsh.gamedock.track.NewsFetcher;
import com.dsh.gamedock.ui.BiliLoginActivity;
import com.dsh.gamedock.ui.Icons;
import com.dsh.gamedock.ui.M3E;
import com.dsh.gamedock.ui.Motion;
import com.dsh.gamedock.ui.NewsLinker;
import com.dsh.gamedock.ui.NewsSettingsActivity;
import com.dsh.gamedock.ui.Ui;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.ui.widget.A11y;
import com.dsh.gamedock.ui.widget.ListRow;
import com.dsh.gamedock.ui.widget.M3Button;
import com.dsh.gamedock.ui.widget.M3Dialog;
import com.dsh.gamedock.ui.widget.NewsImageViewer;
import com.dsh.gamedock.ui.widget.Sheet;
import com.dsh.gamedock.ui.widget.Skeleton;
import com.dsh.gamedock.util.AppIcons;
import com.dsh.gamedock.util.NewsImages;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 沉浸式资讯页：顶部悬浮控制栏 + 横向一键筛选芯片（全部 / 未读 / 各游戏）+
 * 左图标右正文扁平时间线 + 视频简介展示 + 紧凑缩略图（点开全屏放大查看）。
 *
 * <p>同时作为主界面底栏「资讯」Tab 页与独立 {@code NewsActivity} 容器。</p>
 */
public final class NewsPage extends FrameLayout {

    private static final int PAGE_LIMIT = 300;
    private static final long REFRESH_COOLDOWN_MS = 8000L;
    private static final int UNREAD_DOT_COLOR = 0xFFE5484D;
    private static final float COVER_FOCUS_Y = 0.42f;

    /** 单图缩略图尺寸（16:9 克制占位）与多图横滑缩略图尺寸。 */
    private static final int SINGLE_THUMB_W_DP = 196;
    private static final int SINGLE_THUMB_H_DP = 112;
    private static final int MULTI_THUMB_W_DP = 132;
    private static final int MULTI_THUMB_H_DP = 98;

    private final Context ctx;
    private final Theme theme;
    private final Runnable backAction;
    private final String fixedGame;

    private final ScrollView scroll;
    private LinearLayout list;
    private final View topScrim;
    private final LinearLayout topOverlay;
    private final FrameLayout centerPill;
    private final View centerUnreadDot;
    private final TextView centerLabel;
    private final ImageView refreshIcon;
    private final HorizontalScrollView chipScroll;
    private final LinearLayout chipsBar;
    private final List<ChipHolder> chipHolders = new ArrayList<>();
    private final List<String> chipKeys = new ArrayList<>();
    private final java.util.Map<String, String> gamePkgMap = new java.util.HashMap<>();
    private final java.util.Map<String, Integer> gameUnreadMap = new java.util.HashMap<>();
    private final View bottomScrim;
    private View snackView;

    private int insetTop;
    private int insetBottom;
    private int pendingScrollY = -1;

    private final List<EntryHolder> holders = new ArrayList<>();
    private final List<View> headerViews = new ArrayList<>();
    private final LinkedHashSet<String> lastGameSet = new LinkedHashSet<>();
    private View filterEmptyBox;
    private TextView emptyFilterMain;
    private TextView emptyFilterSub;

    private String selectedGame = "";
    private boolean unreadOnly;
    private boolean animateFilter;
    private boolean filterDirtyOnResume;
    private boolean refreshing;
    private boolean aiBusy;
    private boolean loadedOnce;
    private boolean firstRender = true;
    private boolean shownOnce;
    private boolean lastAiEnabled;
    private long lastRefreshAt;
    private int lastUnreadTotal;
    private int lastUnreadCount;
    private String flashStatus = "";
    private final Runnable clearFlashTask = () -> {
        flashStatus = "";
        updateCenterPill();
    };

    private ValueAnimator skeletonAnim;
    private final List<View> enterQueue = new ArrayList<>();
    private boolean enterPending;
    private boolean visibleCheckPosted;
    private final Runnable visibleCheckTask = this::updateVisibleMedia;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private volatile boolean disposed;
    private int renderToken;
    private int renderGen;
    private boolean receiverRegistered;
    private final BroadcastReceiver newsReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!disposed) render();
        }
    };

    private final SimpleDateFormat fmtMonthDay = new SimpleDateFormat("M 月 d 日", Locale.CHINA);
    private final SimpleDateFormat fmtShortDate = new SimpleDateFormat("MM-dd", Locale.CHINA);

    /**
     * @param initialGame 非空时默认选中该游戏（如从详情页进入）
     * @param backAction  非空时左上角按钮显示返回箭头；为 null 时显示菜单图标（主底栏 Tab 模式）
     */
    public NewsPage(Context context, Theme theme, String initialGame, Runnable backAction) {
        super(context);
        this.ctx = context;
        this.theme = theme;
        this.backAction = backAction;
        this.fixedGame = initialGame == null ? "" : initialGame.trim();
        this.selectedGame = this.fixedGame;

        setBackgroundColor(theme.liquidGlass ? android.graphics.Color.TRANSPARENT : theme.surface);

        // 0. 全屏沉浸式滚动信息流
        scroll = new ScrollView(ctx);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
        scroll.setOnScrollChangeListener((v, sx, sy, osx, osy) -> scheduleVisibleLoad());
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        list = Ui.column(ctx);
        scroll.addView(list, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // 1. 顶部渐隐遮罩（覆盖悬浮控制行 + 筛选芯片行）
        topScrim = new View(ctx);
        topScrim.setBackground(makeVerticalScrim(theme.surface, true, theme.liquidGlass));
        topScrim.setClickable(false);
        topScrim.setFocusable(false);
        A11y.decorative(topScrim);
        addView(topScrim, new LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(ctx, 122), Gravity.TOP));

        // 2. 顶部悬浮层：第一行（左菜单/返回 + 居中状态胶囊 + 右刷新），第二行（横向带图标游戏筛选栏）
        topOverlay = Ui.column(ctx);
        addView(topOverlay, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP));

        FrameLayout topRow = new FrameLayout(ctx);
        topOverlay.addView(topRow, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.dp(ctx, 50)));

        FrameLayout leftBtn = makeFloatingCircleButton(
                backAction != null ? Icons.of("back") : Icons.of("menu"),
                backAction != null ? "返回" : "资讯菜单",
                v -> {
                    if (backAction != null) backAction.run();
                    else openMenuSheet();
                });
        LayoutParams leftLp = new LayoutParams(Ui.dp(ctx, 40), Ui.dp(ctx, 40),
                Gravity.CENTER_VERTICAL | Gravity.START);
        leftLp.leftMargin = Ui.dp(ctx, 16);
        topRow.addView(leftBtn, leftLp);

        // 居中悬浮状态胶囊：点击平滑回顶；液态玻璃模式下支持实时 AGSL 光学折射
        if (theme.liquidGlass) {
            GlassPillFrame glassPill = new GlassPillFrame(ctx, theme, M3E.SHAPE_FULL);
            glassPill.attachBackdrop(scroll);
            centerPill = glassPill;
        } else {
            centerPill = new FrameLayout(ctx);
            centerPill.setBackground(floatingSurfaceDrawable(M3E.SHAPE_FULL));
            centerPill.setElevation(Ui.dp(ctx, 2));
            centerPill.setClipToOutline(true);
        }
        Ui.setRipple(centerPill, theme, M3E.SHAPE_FULL);
        centerPill.setClickable(true);
        centerPill.setFocusable(true);
        Ui.pressScale(centerPill);
        centerPill.setOnClickListener(v -> scrollToTop());

        LinearLayout pillInner = Ui.row(ctx);
        pillInner.setGravity(Gravity.CENTER_VERTICAL);
        pillInner.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 6), Ui.dp(ctx, 14), Ui.dp(ctx, 6));

        centerUnreadDot = new View(ctx);
        centerUnreadDot.setBackground(Ui.rounded(ctx, UNREAD_DOT_COLOR, M3E.SHAPE_FULL));
        centerUnreadDot.setVisibility(GONE);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(
                Ui.dp(ctx, 7), Ui.dp(ctx, 7));
        dotLp.rightMargin = Ui.dp(ctx, 6);
        pillInner.addView(centerUnreadDot, dotLp);

        centerLabel = Ui.text(ctx, fixedGame.isEmpty() ? "资讯" : fixedGame,
                13f, theme.onSurface, Typeface.BOLD);
        centerLabel.setSingleLine(true);
        centerLabel.setMaxWidth(Ui.dp(ctx, 180));
        pillInner.addView(centerLabel);

        centerPill.addView(pillInner, new LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        topRow.addView(centerPill, new LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.dp(ctx, 34), Gravity.CENTER));

        // 右上角一键刷新（独立单游戏模式长按可开菜单）
        FrameLayout rightBtn = makeFloatingCircleButton(
                Icons.of("refresh"), "刷新资讯", v -> refreshOnline());
        if (backAction != null) {
            rightBtn.setOnLongClickListener(v -> {
                openMenuSheet();
                return true;
            });
        }
        refreshIcon = (ImageView) rightBtn.getChildAt(0);
        LayoutParams rightLp = new LayoutParams(Ui.dp(ctx, 40), Ui.dp(ctx, 40),
                Gravity.CENTER_VERTICAL | Gravity.END);
        rightLp.rightMargin = Ui.dp(ctx, 16);
        topRow.addView(rightBtn, rightLp);

        // 第二行：顶栏横向游戏筛选栏（全部 / 未读 | 带游戏图标与未读角标的游戏胶囊）
        chipScroll = new HorizontalScrollView(ctx);
        chipScroll.setHorizontalScrollBarEnabled(false);
        chipScroll.setOverScrollMode(OVER_SCROLL_NEVER);
        chipScroll.setClipToPadding(false);
        chipScroll.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 4), Ui.dp(ctx, 16), Ui.dp(ctx, 8));
        chipsBar = Ui.row(ctx);
        chipsBar.setGravity(Gravity.CENTER_VERTICAL);
        chipScroll.addView(chipsBar, new LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        topOverlay.addView(chipScroll, matchWrap());

        // 3. 底部轻微渐隐遮罩
        bottomScrim = new View(ctx);
        bottomScrim.setBackground(makeVerticalScrim(theme.surface, false, theme.liquidGlass));
        bottomScrim.setClickable(false);
        bottomScrim.setFocusable(false);
        A11y.decorative(bottomScrim);
        addView(bottomScrim, new LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(ctx, 28), Gravity.BOTTOM));

        applyPadding();
        registerNewsReceiver();
        post(this::render);
        postDelayed(() -> {
            if (!disposed && !loadedOnce) {
                loadedOnce = true;
                render();
            }
        }, 2500);
    }

    // ------------------------------------------------------------------
    // 宿主集成生命周期方法
    // ------------------------------------------------------------------

    public void setInsets(int top, int bottom) {
        this.insetTop = Math.max(0, top);
        this.insetBottom = Math.max(0, bottom);
        applyPadding();
    }

    private void applyPadding() {
        int topHeader = insetTop + Ui.dp(ctx, 102);
        if (list != null) {
            list.setPadding(0, topHeader, 0, insetBottom + Ui.dp(ctx, 20));
        }
        topOverlay.setPadding(0, insetTop + Ui.dp(ctx, 4), 0, 0);
        LayoutParams scrimLp = (LayoutParams) topScrim.getLayoutParams();
        if (scrimLp != null) {
            scrimLp.height = insetTop + Ui.dp(ctx, 122);
            topScrim.setLayoutParams(scrimLp);
        }
        LayoutParams bScrimLp = (LayoutParams) bottomScrim.getLayoutParams();
        if (bScrimLp != null) {
            bScrimLp.height = Math.max(Ui.dp(ctx, 24), Math.min(Ui.dp(ctx, 48), insetBottom / 2));
            bottomScrim.setLayoutParams(bScrimLp);
        }
    }

    /** 页面切到前台时调用：错峰启动后台抓取与 B 站视频简介补全，避免与切页动画抢帧。 */
    public void onShown() {
        if (disposed) return;
        if (!shownOnce) {
            shownOnce = true;
            postDelayed(() -> {
                if (!disposed) {
                    NewsFetcher.maybeRefresh(ctx);
                    NewsFetcher.backfillDescriptionsAsync(ctx);
                }
            }, 380);
            postDelayed(() -> {
                if (!disposed) maybePromptBiliLogin();
            }, 720);
        }
        onResumeCheck();
    }

    /** 从设置页或外部应用返回时同步数据与 AI 开关状态。 */
    public void onResumeCheck() {
        if (disposed) return;
        boolean aiNow = Prefs.get().aiEnabled();
        if (!firstRender && aiNow != lastAiEnabled) {
            lastAiEnabled = aiNow;
            render();
            return;
        }
        if (filterDirtyOnResume) {
            filterDirtyOnResume = false;
            if (unreadOnly && lastUnreadTotal <= 0) unreadOnly = false;
            updateChips();
            applyFilter();
        }
        if (list != null && !firstRender) {
            final int expected = lastUnreadCount;
            io.execute(() -> {
                int nowUnread = Db.get(ctx).unreadNewsCount();
                if (nowUnread != expected) {
                    post(() -> {
                        if (!disposed) render();
                    });
                }
            });
        }
        // 错峰调度首屏缩略图，避免切 Tab 过渡第一帧与图片解码竞争。
        postDelayed(this::scheduleVisibleLoad, Motion.duration(160));
    }

    public int scrollY() {
        return scroll == null ? 0 : scroll.getScrollY();
    }

    public void restoreScroll(int y) {
        if (y <= 0) return;
        pendingScrollY = y;
        if (scroll != null) {
            scroll.post(() -> {
                if (!disposed && scroll != null && pendingScrollY > 0) {
                    scroll.scrollTo(0, pendingScrollY);
                    pendingScrollY = -1;
                    scheduleVisibleLoad();
                }
            });
        }
    }

    public void scrollToTop() {
        if (scroll != null) scroll.smoothScrollTo(0, 0);
    }

    public void dispose() {
        disposed = true;
        unregisterNewsReceiver();
        removeCallbacks(clearFlashTask);
        if (skeletonAnim != null) {
            skeletonAnim.cancel();
            skeletonAnim = null;
        }
        if (scroll != null) scroll.removeCallbacks(visibleCheckTask);
        cleanupHolders();
        dismissSnackImmediate();
        io.shutdownNow();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (disposed) unregisterNewsReceiver();
    }

    private void registerNewsReceiver() {
        if (receiverRegistered) return;
        try {
            IntentFilter filter = new IntentFilter("com.dsh.gamedock.action.NEWS_UPDATED");
            if (Build.VERSION.SDK_INT >= 33) {
                ctx.registerReceiver(newsReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                ctx.registerReceiver(newsReceiver, filter);
            }
            receiverRegistered = true;
        } catch (Throwable ignored) {
        }
    }

    private void unregisterNewsReceiver() {
        if (!receiverRegistered) return;
        try {
            ctx.unregisterReceiver(newsReceiver);
        } catch (Throwable ignored) {
        }
        receiverRegistered = false;
    }

    private void maybePromptBiliLogin() {
        Prefs prefs = Prefs.get();
        if (!prefs.biliCookie().isEmpty() || prefs.biliPrompted()) return;
        prefs.setBiliPrompted(true);
        new M3Dialog(ctx, theme, "登录 B 站账号？",
                "登录后资讯抓取不会被匿名风控限制，部分游戏的内容、视频简介和封面也能正常加载。不登录也能正常使用。",
                "以后再说", "去登录", () -> BiliLoginActivity.open(ctx)).show();
    }

    // ------------------------------------------------------------------
    // 顶部悬浮控件 & 横向筛选芯片
    // ------------------------------------------------------------------

    private Drawable floatingSurfaceDrawable(float radiusDp) {
        if (theme.liquidGlass) {
            return com.dsh.gamedock.ui.theme.LiquidGlass.pillDrawable(ctx, theme, radiusDp);
        }
        int bg = Theme.alpha(theme.surfaceContainerHigh, theme.dark ? 0.90f : 0.95f);
        int stroke = Theme.alpha(theme.outlineVariant, theme.dark ? 0.42f : 0.65f);
        return Ui.roundedStroke(ctx, bg, radiusDp, stroke, 0.5f);
    }

    private FrameLayout makeFloatingCircleButton(int iconRes, String desc, OnClickListener listener) {
        FrameLayout box;
        if (theme.liquidGlass) {
            GlassPillFrame glassBtn = new GlassPillFrame(ctx, theme, M3E.SHAPE_FULL);
            glassBtn.attachBackdrop(scroll);
            box = glassBtn;
        } else {
            box = new FrameLayout(ctx);
            box.setBackground(floatingSurfaceDrawable(M3E.SHAPE_FULL));
            box.setElevation(Ui.dp(ctx, 2));
            box.setClipToOutline(true);
        }
        box.setForeground(Ui.circleRipple(theme, theme.onSurface));
        box.setClickable(true);
        box.setFocusable(true);
        box.setContentDescription(desc);
        Ui.pressScale(box);
        box.setOnClickListener(listener);

        ImageView iv = new ImageView(ctx);
        iv.setImageResource(iconRes);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setColorFilter(theme.onSurface);
        box.addView(iv, new LayoutParams(Ui.dp(ctx, 20), Ui.dp(ctx, 20), Gravity.CENTER));
        return box;
    }

    private static Drawable makeVerticalScrim(int surfaceColor, boolean topDown, boolean liquidGlass) {
        int solid = Theme.alpha(surfaceColor, liquidGlass ? (topDown ? 0.78f : 0.44f) : 1f);
        int mid = Theme.alpha(surfaceColor, liquidGlass ? (topDown ? 0.38f : 0.16f) : (topDown ? 0.92f : 0.58f));
        int clear = Theme.alpha(surfaceColor, 0f);
        GradientDrawable gd = new GradientDrawable(
                topDown ? GradientDrawable.Orientation.TOP_BOTTOM
                        : GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{solid, mid, clear});
        gd.setGradientType(GradientDrawable.LINEAR_GRADIENT);
        return gd;
    }

    /** 柔光玻璃模式下的顶部悬浮柔光胶囊（深层模糊 + 悬浮微阴影 + 点按柔光）。 */
    private static final class GlassPillFrame extends FrameLayout {
        private final com.dsh.gamedock.ui.theme.LiquidGlass.BackdropLens lens;

        GlassPillFrame(Context context, Theme theme, float radiusDp) {
            super(context);
            this.lens = new com.dsh.gamedock.ui.theme.LiquidGlass.BackdropLens(this, theme, radiusDp);
            com.dsh.gamedock.ui.theme.LiquidGlass.applySoftElevation(this, theme, radiusDp, 6f);
            setWillNotDraw(false);
        }

        void attachBackdrop(View source) {
            lens.setSource(source);
        }

        @Override
        public void setPressed(boolean pressed) {
            super.setPressed(pressed);
            if (getWidth() > 0 && getHeight() > 0) {
                lens.setTouchLight(getWidth() * 0.5f, getHeight() * 0.5f, pressed ? 0.85f : 0f);
            }
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            lens.onAttachedToWindow();
        }

        @Override
        protected void onDetachedFromWindow() {
            lens.onDetachedFromWindow();
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(android.graphics.Canvas canvas) {
            lens.draw(canvas);
            super.onDraw(canvas);
        }
    }

    private static final class ChipHolder {
        final String key;
        final LinearLayout root;
        final View dot;
        final ImageView iconView;
        final TextView initialView;
        final TextView label;
        final TextView badge;
        String boundPkg = "";

        ChipHolder(String key, LinearLayout root, View dot, ImageView iconView,
                   TextView initialView, TextView label, TextView badge) {
            this.key = key;
            this.root = root;
            this.dot = dot;
            this.iconView = iconView;
            this.initialView = initialView;
            this.label = label;
            this.badge = badge;
        }
    }

    private void buildChips(LinkedHashSet<String> gameSet) {
        lastGameSet.clear();
        lastGameSet.addAll(gameSet);
        List<String> keys = new ArrayList<>();
        keys.add("ALL");
        keys.add("UNREAD");
        for (String g : gameSet) {
            keys.add("G:" + g);
        }
        if (!keys.equals(chipKeys)) {
            chipKeys.clear();
            chipKeys.addAll(keys);
            chipHolders.clear();
            chipsBar.removeAllViews();
            for (int i = 0; i < keys.size(); i++) {
                String key = keys.get(i);
                // 在「全部 / 未读」快捷筛选与具体游戏胶囊之间加一根柔和竖分隔线，层次更清楚。
                if (i == 2 && key.startsWith("G:")) {
                    View sep = new View(ctx);
                    sep.setBackgroundColor(Theme.alpha(theme.outlineVariant, theme.dark ? 0.45f : 0.65f));
                    LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                            Math.max(1, Ui.dp(ctx, 1)), Ui.dp(ctx, 18));
                    slp.leftMargin = Ui.dp(ctx, 10);
                    slp.rightMargin = Ui.dp(ctx, 2);
                    chipsBar.addView(sep, slp);
                }
                ChipHolder holder = makeTopChip(key);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LayoutParams.WRAP_CONTENT, Ui.dp(ctx, 34));
                if (i > 0) lp.leftMargin = Ui.dp(ctx, 8);
                chipsBar.addView(holder.root, lp);
                chipHolders.add(holder);
            }
        }
        updateChips();
    }

    private ChipHolder makeTopChip(final String key) {
        boolean isGame = key.startsWith("G:");
        boolean isUnread = "UNREAD".equals(key);

        LinearLayout chip = Ui.row(ctx);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPadding(Ui.dp(ctx, isGame ? 7 : 13), 0, Ui.dp(ctx, 12), 0);
        chip.setClickable(true);
        chip.setFocusable(true);

        View dot = null;
        ImageView iconView = null;
        TextView initialView = null;

        if (isUnread) {
            dot = new View(ctx);
            dot.setBackground(Ui.rounded(ctx, UNREAD_DOT_COLOR, M3E.SHAPE_FULL));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    Ui.dp(ctx, 6), Ui.dp(ctx, 6));
            dlp.rightMargin = Ui.dp(ctx, 6);
            chip.addView(dot, dlp);
        } else if (isGame) {
            int sz = Ui.dp(ctx, 20);
            FrameLayout iconWrap = new FrameLayout(ctx);
            iconWrap.setBackground(Ui.rounded(ctx,
                    Theme.alpha(theme.secondaryContainer, 0.9f), M3E.SHAPE_FULL));
            iconWrap.setClipToOutline(true);

            iconView = new ImageView(ctx);
            iconView.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iconView.setVisibility(GONE);
            iconWrap.addView(iconView, new LayoutParams(sz, sz));

            String gameName = key.substring(2);
            String shortName = shortGameChipName(gameName);
            String letter = shortName.isEmpty() ? "?" : shortName.substring(0, 1);
            initialView = Ui.text(ctx, letter, 10f, theme.onSecondaryContainer, Typeface.BOLD);
            initialView.setGravity(Gravity.CENTER);
            iconWrap.addView(initialView, new LayoutParams(sz, sz));

            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(sz, sz);
            ilp.rightMargin = Ui.dp(ctx, 6);
            chip.addView(iconWrap, ilp);
        }

        TextView label = Ui.text(ctx, "", 12.5f, theme.onSurfaceVariant, Typeface.BOLD);
        label.setSingleLine(true);
        label.setGravity(Gravity.CENTER_VERTICAL);
        chip.addView(label);

        TextView badge = null;
        if (isGame || isUnread) {
            badge = Ui.text(ctx, "", 10f, theme.onPrimary, Typeface.BOLD);
            badge.setSingleLine(true);
            badge.setGravity(Gravity.CENTER);
            badge.setMinWidth(Ui.dp(ctx, 16));
            badge.setPadding(Ui.dp(ctx, 5), Ui.dp(ctx, 1), Ui.dp(ctx, 5), Ui.dp(ctx, 1));
            badge.setVisibility(GONE);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, Ui.dp(ctx, 16));
            blp.leftMargin = Ui.dp(ctx, 5);
            chip.addView(badge, blp);
        }

        chip.setOnClickListener(v -> {
            if ("ALL".equals(key)) {
                selectedGame = "";
                unreadOnly = false;
            } else if ("UNREAD".equals(key)) {
                if (!unreadOnly && lastUnreadTotal <= 0) return;
                unreadOnly = !unreadOnly;
            } else if (key.startsWith("G:")) {
                String g = key.substring(2);
                selectedGame = g.equals(selectedGame) ? "" : g;
            }
            animateFilter = true;
            updateChips();
            applyFilter();
            smoothCenterChip(chip);
        });
        Ui.pressScale(chip);
        return new ChipHolder(key, chip, dot, iconView, initialView, label, badge);
    }

    private void smoothCenterChip(View chip) {
        if (chipScroll == null || chip == null) return;
        chipScroll.post(() -> {
            int viewW = chipScroll.getWidth();
            if (viewW <= 0) return;
            int targetX = Math.max(0, chip.getLeft() - (viewW - chip.getWidth()) / 2);
            chipScroll.smoothScrollTo(targetX, 0);
        });
    }

    private void updateChips() {
        // 如果信息流已构建，用实时未读状态刷新每个游戏的未读角标。
        if (!holders.isEmpty()) {
            gameUnreadMap.clear();
            for (EntryHolder h : holders) {
                if (h.unread && h.group != null && h.group.game != null) {
                    Integer cur = gameUnreadMap.get(h.group.game);
                    gameUnreadMap.put(h.group.game, cur == null ? 1 : cur + 1);
                }
            }
        }
        int iconPx = Ui.dp(ctx, 20);
        for (int i = 0; i < chipHolders.size(); i++) {
            ChipHolder ch = chipHolders.get(i);
            String key = ch.key;
            boolean active;
            boolean enabled = true;
            String labelText;
            int unreadCount = 0;

            if ("ALL".equals(key)) {
                labelText = "全部";
                active = selectedGame.isEmpty() && !unreadOnly;
            } else if ("UNREAD".equals(key)) {
                labelText = "未读";
                unreadCount = lastUnreadTotal;
                active = unreadOnly;
                enabled = unreadOnly || lastUnreadTotal > 0;
            } else {
                String g = key.substring(2);
                labelText = shortGameChipName(g);
                active = g.equals(selectedGame);
                Integer u = gameUnreadMap.get(g);
                unreadCount = u == null ? 0 : u;
                // 绑定游戏图标（复用已预取内存缓存，不阻塞主线程）
                String pkg = gamePkgMap.get(g);
                if (pkg != null && !pkg.isEmpty() && !pkg.equals(ch.boundPkg) && ch.iconView != null) {
                    Bitmap bmp = AppIcons.load(ctx, pkg, iconPx);
                    if (bmp != null) {
                        ch.boundPkg = pkg;
                        ch.iconView.setImageBitmap(bmp);
                        ch.iconView.setVisibility(VISIBLE);
                        if (ch.initialView != null) ch.initialView.setVisibility(GONE);
                    }
                }
            }

            ch.label.setText(labelText);
            ch.root.setEnabled(enabled);
            ch.root.setAlpha(enabled ? 1f : 0.42f);
            ch.root.setSelected(active);

            if (ch.dot != null) {
                ch.dot.setVisibility(unreadCount > 0 ? VISIBLE : GONE);
                ch.dot.setBackground(Ui.rounded(ctx,
                        active ? theme.onPrimary : UNREAD_DOT_COLOR, M3E.SHAPE_FULL));
            }
            if (ch.badge != null) {
                if (unreadCount > 0) {
                    ch.badge.setVisibility(VISIBLE);
                    ch.badge.setText(unreadCount > 99 ? "99+" : String.valueOf(unreadCount));
                    if (active) {
                        ch.badge.setTextColor(theme.primary);
                        ch.badge.setBackground(Ui.rounded(ctx,
                                Theme.alpha(theme.onPrimary, 0.92f), M3E.SHAPE_FULL));
                    } else {
                        ch.badge.setTextColor(android.graphics.Color.WHITE);
                        ch.badge.setBackground(Ui.rounded(ctx, UNREAD_DOT_COLOR, M3E.SHAPE_FULL));
                    }
                } else {
                    ch.badge.setVisibility(GONE);
                }
            }

            if (active) {
                ch.label.setTextColor(theme.onPrimary);
                ch.root.setBackground(Ui.rounded(ctx, theme.primary, M3E.SHAPE_FULL));
                Ui.setRipple(ch.root, theme.onPrimary, M3E.SHAPE_FULL);
            } else {
                ch.label.setTextColor(theme.onSurfaceVariant);
                ch.root.setBackground(floatingSurfaceDrawable(M3E.SHAPE_FULL));
                Ui.setRipple(ch.root, theme, M3E.SHAPE_FULL);
            }
        }
    }

    /** 顶栏芯片名适当精简（如「明日方舟：终末地」显示「终末地」），不占满一整排。 */
    private static String shortGameChipName(String game) {
        if (game == null) return "";
        int colon = game.indexOf('：');
        if (colon < 0) colon = game.indexOf(':');
        if (colon > 0 && colon + 1 < game.length()) {
            String tail = game.substring(colon + 1).trim();
            if (tail.length() >= 2 && tail.length() <= 6) return tail;
        }
        return game;
    }

    private void updateCenterPill() {
        if (centerLabel == null) return;
        if (flashStatus != null && !flashStatus.isEmpty()) {
            centerUnreadDot.setVisibility(GONE);
            centerLabel.setText(flashStatus);
            return;
        }
        String base = selectedGame.isEmpty() ? "资讯" : shortGameChipName(selectedGame);
        if (lastUnreadTotal > 0) {
            centerUnreadDot.setVisibility(VISIBLE);
            centerLabel.setText(base + " · " + lastUnreadTotal);
        } else {
            centerUnreadDot.setVisibility(GONE);
            centerLabel.setText(base);
        }
    }

    private void flashCenter(String text, long durationMs) {
        removeCallbacks(clearFlashTask);
        flashStatus = text == null ? "" : text;
        updateCenterPill();
        if (durationMs > 0 && !flashStatus.isEmpty()) {
            postDelayed(clearFlashTask, durationMs);
        }
    }

    // ------------------------------------------------------------------
    // 精简菜单（零重复 AI 入口）与条目详情面板
    // ------------------------------------------------------------------

    private void openMenuSheet() {
        Sheet sheet = new Sheet(ctx, theme, "资讯");
        LinearLayout content = sheet.content();

        // 仅在用户已经开启并配置好外接 AI 接口时才显示「AI 整理资讯」，不反复推销。
        boolean aiReady = Prefs.get().aiEnabled() && NewsAiSummarizer.isConfigured();
        if (aiReady) {
            ListRow aiRow = new ListRow(ctx, theme)
                    .icon(Icons.of("sparkle"), theme.primary)
                    .title("AI 整理资讯")
                    .subtitle(aiBusy ? "正在通过外接接口整理摘要…"
                            : "使用 " + Prefs.get().aiModel() + " 整理未摘要条目")
                    .clickable(() -> {
                        sheet.dismiss();
                        runAiSummarize(false);
                    });
            content.addView(aiRow, matchWrap());
            content.addView(Ui.divider(ctx, theme));
        }

        String readSub = lastUnreadTotal > 0
                ? "将 " + lastUnreadTotal + " 条未读标为已读"
                : "当前没有未读资讯";
        ListRow readRow = new ListRow(ctx, theme)
                .icon(Icons.of("check"), lastUnreadTotal > 0 ? theme.onSurface : theme.onSurfaceVariant)
                .title("全部标为已读")
                .subtitle(readSub)
                .clickable(() -> {
                    sheet.dismiss();
                    confirmMarkAllRead();
                });
        if (lastUnreadTotal <= 0) readRow.setAlpha(0.5f);
        content.addView(readRow, matchWrap());
        content.addView(Ui.divider(ctx, theme));

        ListRow settingsRow = new ListRow(ctx, theme)
                .icon(Icons.of("settings"), theme.onSurface)
                .title("资讯设置")
                .subtitle("通知、默认渠道、外接 AI 接口与 B 站登录")
                .chevron()
                .clickable(() -> {
                    sheet.dismiss();
                    // 等底栏面板退场过渡开始后再拉起设置页，避免两套动画撞在一起发涩。
                    postDelayed(this::openSettings, Motion.duration(110));
                });
        content.addView(settingsRow, matchWrap());

        sheet.show();
    }

    private void openItemActionSheet(EntryHolder holder) {
        NewsItem primary = holder.group.primary(Prefs.get().newsOpenBili());
        Sheet sheet = new Sheet(ctx, theme, holder.group.game);
        LinearLayout content = sheet.content();

        TextView fullTitle = Ui.text(ctx, holder.group.title, 14f, theme.onSurface, Typeface.BOLD);
        fullTitle.setLineSpacing(Ui.dp(ctx, 2), 1f);
        LinearLayout.LayoutParams tlp = matchWrap();
        tlp.bottomMargin = Ui.dp(ctx, 6);
        tlp.leftMargin = Ui.dp(ctx, 4);
        tlp.rightMargin = Ui.dp(ctx, 4);
        content.addView(fullTitle, tlp);

        // 展示完整视频简介 / AI 摘要，便于在应用内直接读完长简介。
        String fullDesc = !holder.displaySummary.isEmpty()
                ? holder.displaySummary : rawSummaryOf(holder.group);
        if (!fullDesc.isEmpty()) {
            ScrollView descScroll = new ScrollView(ctx);
            descScroll.setVerticalScrollBarEnabled(false);
            TextView descTv = Ui.text(ctx, fullDesc, 13f, theme.onSurfaceVariant, Typeface.NORMAL);
            descTv.setLineSpacing(Ui.dp(ctx, 3), 1f);
            descTv.setPadding(Ui.dp(ctx, 4), Ui.dp(ctx, 2), Ui.dp(ctx, 4), Ui.dp(ctx, 8));
            descScroll.addView(descTv, matchWrap());
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            dlp.bottomMargin = Ui.dp(ctx, 6);
            content.addView(descScroll, dlp);
            content.addView(Ui.divider(ctx, theme));
        }

        if (primary != null && primary.url != null && !primary.url.isEmpty()) {
            content.addView(new ListRow(ctx, theme)
                    .icon(Icons.of("open"), theme.onSurface)
                    .title("打开原文")
                    .subtitle(holder.group.sources)
                    .clickable(() -> {
                        sheet.dismiss();
                        postDelayed(() -> openGroup(holder), Motion.duration(90));
                    }), matchWrap());
            content.addView(Ui.divider(ctx, theme));
        }

        if (Prefs.get().aiEnabled() && NewsAiSummarizer.isConfigured()) {
            content.addView(new ListRow(ctx, theme)
                    .icon(Icons.of("sparkle"), theme.primary)
                    .title(holder.hasAi ? "AI 重新整理这条" : "AI 整理这条")
                    .clickable(() -> {
                        sheet.dismiss();
                        runSingleAiSummarize(holder.group);
                    }), matchWrap());
            content.addView(Ui.divider(ctx, theme));
        }

        content.addView(new ListRow(ctx, theme)
                .icon(Icons.of("check"), theme.onSurface)
                .title(holder.unread ? "标为已读" : "标为未读")
                .clickable(() -> {
                    sheet.dismiss();
                    toggleSingleRead(holder);
                }), matchWrap());

        if (primary != null && primary.url != null && !primary.url.isEmpty()) {
            content.addView(Ui.divider(ctx, theme));
            content.addView(new ListRow(ctx, theme)
                    .icon(Icons.of("share"), theme.onSurfaceVariant)
                    .title("复制链接")
                    .clickable(() -> {
                        sheet.dismiss();
                        copyUrl(primary.url);
                    }), matchWrap());
        }

        sheet.show();
    }

    private void copyUrl(String url) {
        try {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("news_url", url));
                showSnack("已复制原文链接", null, null);
            }
        } catch (Throwable ignored) {
        }
    }

    private void openSettings() {
        Intent intent = new Intent(ctx, NewsSettingsActivity.class);
        if (!(ctx instanceof Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        ctx.startActivity(intent);
        if (ctx instanceof Activity) {
            ((Activity) ctx).overridePendingTransition(0, 0);
        }
    }

    // ------------------------------------------------------------------
    // 渲染与数据绑定
    // ------------------------------------------------------------------

    public void render() {
        if (disposed) return;
        final int token = ++renderToken;
        io.execute(() -> {
            Db db = Db.get(ctx);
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
            AppIcons.prefetch(ctx, pkgs, Ui.dp(ctx, 38));
            post(() -> {
                if (disposed || token != renderToken) return;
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

        LinearLayout old = list;
        LinearLayout fresh = Ui.column(ctx);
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
        int keepY = pendingScrollY > 0 ? pendingScrollY : (scroll == null ? 0 : scroll.getScrollY());
        pendingScrollY = -1;
        parent.removeView(old);
        parent.addView(fresh);
        fresh.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (b - t != ob - ot || r - l != or - ol) scheduleVisibleLoad();
        });
        if (scroll != null) scroll.scrollTo(0, keepY);
        scheduleVisibleLoad();
    }

    private void renderContent(boolean enter, List<NewsItem> all,
                               List<NewsDigest.Group> groups, int rawUnread) {
        lastAiEnabled = Prefs.get().aiEnabled();
        holders.clear();
        headerViews.clear();
        gamePkgMap.clear();
        gameUnreadMap.clear();

        int unreadTotal = 0;
        LinkedHashSet<String> unreadGames = new LinkedHashSet<>();
        for (NewsDigest.Group g : groups) {
            if (groupUnread(g)) {
                unreadTotal++;
                if (g.game != null && !g.game.isEmpty()) {
                    unreadGames.add(g.game);
                    Integer cur = gameUnreadMap.get(g.game);
                    gameUnreadMap.put(g.game, cur == null ? 1 : cur + 1);
                }
            }
        }
        // 有未读的游戏优先排在前排，便于一键直达，同时保持最新资讯的先后顺序。
        LinkedHashSet<String> gameSet = new LinkedHashSet<>(unreadGames);
        for (NewsItem item : all) {
            if (item.game != null && !item.game.isEmpty()) {
                gameSet.add(item.game);
                if (item.pkg != null && !item.pkg.isEmpty() && !gamePkgMap.containsKey(item.game)) {
                    gamePkgMap.put(item.game, item.pkg);
                }
            }
        }
        for (String configured : NewsFetcher.configuredGames()) {
            if (configured != null && !configured.isEmpty()) gameSet.add(configured);
        }

        lastUnreadTotal = unreadTotal;
        lastUnreadCount = rawUnread;
        if (unreadOnly && unreadTotal == 0) unreadOnly = false;
        buildChips(gameSet);

        if (groups.isEmpty()) {
            updateCenterPill();
            if (!loadedOnce && all.isEmpty()) {
                renderSkeleton();
            } else {
                renderEmpty(true, false);
            }
            return;
        }

        String lastDay = null;
        int entered = 0;
        for (NewsDigest.Group group : groups) {
            String day = dayLabel(group.publishedAt);
            if (!day.equals(lastDay)) {
                View header = dayHeader(day, headerViews.isEmpty());
                list.addView(header);
                headerViews.add(header);
                lastDay = day;
            }
            int headerIdx = headerViews.size() - 1;
            EntryHolder holder = buildTimelineEntry(group, headerIdx);
            list.addView(holder.container, matchWrap());
            holders.add(holder);
            if (enter && entered < 8) {
                holder.container.setAlpha(0f);
                holder.container.setTranslationY(0f);
                enterQueue.add(holder.container);
                entered++;
            }
        }

        filterEmptyBox = buildFilterEmpty();
        list.addView(filterEmptyBox);
        applyFilter();
        scheduleEnter();
    }

    private void scheduleEnter() {
        if (enterQueue.isEmpty()) return;
        enterPending = true;
        post(() -> {
            if (enterPending) startEnter();
        });
    }

    private void startEnter() {
        if (!enterPending) return;
        enterPending = false;
        int i = 0;
        for (View row : enterQueue) {
            row.animate().alpha(1f).translationY(0f)
                    .setStartDelay(Motion.delay(i * 22L))
                    .setDuration(Motion.duration(240))
                    .setInterpolator(Motion.STANDARD)
                    .start();
            i++;
        }
        enterQueue.clear();
    }

    private View dayHeader(String label, boolean first) {
        TextView tv = Ui.text(ctx, label, 12f, theme.onSurfaceVariant, Typeface.BOLD);
        tv.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, first ? 2 : 14), Ui.dp(ctx, 16), Ui.dp(ctx, 4));
        tv.setIncludeFontPadding(false);
        return tv;
    }

    // ------------------------------------------------------------------
    // 扁平时间线单条构建（紧凑缩略图 + 点击放大 + 视频简介）
    // ------------------------------------------------------------------

    private int titleColor(boolean unread) {
        return unread ? theme.onSurface
                : Theme.alpha(theme.onSurface, theme.dark ? 0.58f : 0.54f);
    }

    private int bodyColor(boolean unread) {
        return unread ? Theme.alpha(theme.onSurface, theme.dark ? 0.84f : 0.80f)
                : Theme.alpha(theme.onSurfaceVariant, theme.dark ? 0.65f : 0.62f);
    }

    private int metaColor(boolean unread) {
        return unread ? theme.onSurfaceVariant
                : Theme.alpha(theme.onSurfaceVariant, theme.dark ? 0.65f : 0.62f);
    }

    private EntryHolder buildTimelineEntry(NewsDigest.Group group, int headerIdx) {
        final boolean unread = groupUnread(group);
        final boolean aiOn = Prefs.get().aiEnabled();
        final String aiTitle = aiOn ? aiTitleOf(group) : "";
        final String aiSummary = aiOn ? aiSummaryOf(group) : "";
        final boolean hasAi = !aiSummary.isEmpty() || !aiTitle.isEmpty();
        final String displayTitle = !aiTitle.isEmpty() ? aiTitle : group.title;
        final String displaySummary = !aiSummary.isEmpty() ? aiSummary : rawSummaryOf(group);
        final List<String> mediaUrls = mediaUrlsOf(group);
        final List<String> sources = sourcesOf(group);

        LinearLayout container = Ui.column(ctx);

        LinearLayout row = Ui.row(ctx);
        row.setGravity(Gravity.TOP);
        row.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 13), Ui.dp(ctx, 16), Ui.dp(ctx, 13));
        row.setClickable(true);
        row.setFocusable(true);
        Ui.setRipple(row, theme, 0);
        container.addView(row, matchWrap());

        // 左栏：38dp 圆角游戏图标
        View avatar = buildGameAvatar(group);
        LinearLayout.LayoutParams avatarLp = new LinearLayout.LayoutParams(
                Ui.dp(ctx, 38), Ui.dp(ctx, 38));
        avatarLp.rightMargin = Ui.dp(ctx, 12);
        avatarLp.topMargin = Ui.dp(ctx, 2);
        row.addView(avatar, avatarLp);

        // 右栏：主内容列
        LinearLayout rightCol = Ui.column(ctx);
        row.addView(rightCol, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        final EntryHolder holder = new EntryHolder(
                container, group, headerIdx, unread, hasAi, displayTitle, displaySummary, mediaUrls);

        // 1. 粗体标题
        TextView titleView = Ui.text(ctx, displayTitle, 15.5f, titleColor(unread), Typeface.BOLD);
        titleView.setLineSpacing(0f, 1.3f);
        titleView.setIncludeFontPadding(false);
        titleView.setMaxLines(2);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        rightCol.addView(titleView, matchWrap());
        holder.titleView = titleView;

        // 2. 视频简介 / 摘要正文（最多 4 行，保留自然换行）
        if (!displaySummary.isEmpty()) {
            TextView summaryView = Ui.text(ctx, displaySummary, 13.5f, bodyColor(unread), Typeface.NORMAL);
            summaryView.setLineSpacing(0f, 1.4f);
            summaryView.setIncludeFontPadding(false);
            summaryView.setMaxLines(4);
            summaryView.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams slp = matchWrap();
            slp.topMargin = Ui.dp(ctx, 5);
            rightCol.addView(summaryView, slp);
            holder.summaryView = summaryView;
        }

        // 3. 紧凑缩略图区（点击缩略图平滑全屏放大，不抢占过多纵向空间）
        if (!mediaUrls.isEmpty()) {
            buildThumbnailSection(rightCol, holder, mediaUrls);
        }

        // 4. 底部元信息行
        LinearLayout footer = Ui.row(ctx);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams flp = matchWrap();
        flp.topMargin = Ui.dp(ctx, 9);

        for (int i = 0; i < sources.size(); i++) {
            TextView badge = buildSourcePill(sources.get(i));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            if (i > 0) blp.leftMargin = Ui.dp(ctx, 6);
            footer.addView(badge, blp);
        }

        TextView gameTv = Ui.text(ctx, group.game, 12f, metaColor(unread), Typeface.NORMAL);
        gameTv.setSingleLine(true);
        gameTv.setMaxWidth(Ui.dp(ctx, 118));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        glp.leftMargin = sources.isEmpty() ? 0 : Ui.dp(ctx, 8);
        footer.addView(gameTv, glp);
        holder.gameView = gameTv;

        if (hasAi) {
            LinearLayout aiTag = Ui.row(ctx);
            aiTag.setGravity(Gravity.CENTER_VERTICAL);
            aiTag.addView(Ui.icon(ctx, Icons.of("sparkle"), 12, theme.primary));
            TextView aiTv = Ui.text(ctx, "AI", 11f, theme.primary, Typeface.BOLD);
            LinearLayout.LayoutParams atlp = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            atlp.leftMargin = Ui.dp(ctx, 2);
            aiTag.addView(aiTv, atlp);
            LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            tagLp.leftMargin = Ui.dp(ctx, 7);
            footer.addView(aiTag, tagLp);
        }

        footer.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));

        TextView timeView = Ui.text(ctx, relativeTime(group.publishedAt), 12f, metaColor(unread), Typeface.NORMAL);
        timeView.setSingleLine(true);
        footer.addView(timeView);
        holder.timeView = timeView;

        View unreadDot = new View(ctx);
        unreadDot.setBackground(Ui.rounded(ctx, UNREAD_DOT_COLOR, M3E.SHAPE_FULL));
        unreadDot.setContentDescription("未读");
        unreadDot.setVisibility(unread ? VISIBLE : GONE);
        LinearLayout.LayoutParams udlp = new LinearLayout.LayoutParams(Ui.dp(ctx, 7), Ui.dp(ctx, 7));
        udlp.leftMargin = Ui.dp(ctx, 7);
        footer.addView(unreadDot, udlp);
        holder.unreadDot = unreadDot;

        FrameLayout infoBtn = Ui.iconButton(ctx, theme, Icons.of("info"), 16,
                Theme.alpha(theme.onSurfaceVariant, 0.72f),
                v -> openItemActionSheet(holder), 6);
        infoBtn.setContentDescription("查看简介与操作");
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(ctx, 28), Ui.dp(ctx, 28));
        ilp.leftMargin = Ui.dp(ctx, 4);
        footer.addView(infoBtn, ilp);

        rightCol.addView(footer, flp);

        // 全宽细分割线
        View div = new View(ctx);
        div.setBackgroundColor(Theme.alpha(theme.outlineVariant, theme.dark ? 0.32f : 0.55f));
        container.addView(div, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(ctx, 0.5f))));

        row.setOnClickListener(v -> openGroup(holder));
        row.setOnLongClickListener(v -> {
            openItemActionSheet(holder);
            return true;
        });

        return holder;
    }

    private View buildGameAvatar(NewsDigest.Group group) {
        String pkg = group.items.isEmpty() ? "" : group.items.get(0).pkg;
        if (pkg != null && !pkg.isEmpty()) {
            Bitmap bmp = AppIcons.load(ctx, pkg, Ui.dp(ctx, 38));
            if (bmp != null) {
                ImageView iv = new ImageView(ctx);
                iv.setImageBitmap(bmp);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setBackground(Ui.rounded(ctx, 0x00000000, M3E.SHAPE_S));
                iv.setClipToOutline(true);
                A11y.decorative(iv);
                return iv;
            }
        }
        String ch = (group.game != null && !group.game.isEmpty()) ? group.game.substring(0, 1) : "资";
        TextView mono = Ui.text(ctx, ch, 15f, theme.onSecondaryContainer, Typeface.BOLD);
        mono.setGravity(Gravity.CENTER);
        mono.setBackground(Ui.rounded(ctx, theme.secondaryContainer, M3E.SHAPE_S));
        A11y.decorative(mono);
        return mono;
    }

    private TextView buildSourcePill(String source) {
        boolean official = "官网".equals(source);
        int bg = official
                ? Theme.alpha(theme.secondaryContainer, theme.dark ? 0.65f : 0.85f)
                : Theme.alpha(theme.tertiaryContainer, theme.dark ? 0.65f : 0.85f);
        int fg = official ? theme.onSecondaryContainer : theme.onTertiaryContainer;
        TextView tv = Ui.text(ctx, source, 10.5f, fg, Typeface.BOLD);
        tv.setPadding(Ui.dp(ctx, 7), Ui.dp(ctx, 2), Ui.dp(ctx, 7), Ui.dp(ctx, 2));
        tv.setBackground(Ui.rounded(ctx, bg, M3E.SHAPE_FULL));
        return tv;
    }

    private void buildThumbnailSection(LinearLayout rightCol, EntryHolder holder, List<String> urls) {
        int strokeColor = Theme.alpha(theme.outlineVariant, theme.dark ? 0.35f : 0.60f);
        if (urls.size() == 1) {
            FrameLayout thumb = new FrameLayout(ctx);
            thumb.setBackground(Ui.roundedStroke(ctx, theme.surfaceContainerLow,
                    M3E.SHAPE_S, strokeColor, 0.5f));
            thumb.setClipToOutline(true);
            thumb.setClickable(true);
            thumb.setFocusable(true);
            thumb.setContentDescription("点击放大预览图片");
            Ui.setRipple(thumb, theme, M3E.SHAPE_S);
            Ui.pressScale(thumb);

            View ph = Skeleton.block(ctx, theme, 0);
            thumb.addView(ph, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

            TopFocusCoverView iv = new TopFocusCoverView(ctx, COVER_FOCUS_Y);
            iv.setAlpha(0f);
            A11y.decorative(iv);
            thumb.addView(iv, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

            thumb.setOnClickListener(v -> openImageLightbox(holder, 0, iv, false));

            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                    Ui.dp(ctx, SINGLE_THUMB_W_DP), Ui.dp(ctx, SINGLE_THUMB_H_DP));
            mlp.topMargin = Ui.dp(ctx, 9);
            rightCol.addView(thumb, mlp);

            holder.mediaRoot = thumb;
            holder.slots.add(new MediaSlot(urls.get(0), thumb, ph, iv, false));
        } else {
            HorizontalScrollView hsv = new HorizontalScrollView(ctx);
            hsv.setHorizontalScrollBarEnabled(false);
            hsv.setOverScrollMode(OVER_SCROLL_NEVER);
            hsv.setClipToPadding(false);

            LinearLayout strip = Ui.row(ctx);
            int tileW = Ui.dp(ctx, MULTI_THUMB_W_DP);
            int tileH = Ui.dp(ctx, MULTI_THUMB_H_DP);
            for (int i = 0; i < urls.size(); i++) {
                final int idx = i;
                FrameLayout tile = new FrameLayout(ctx);
                tile.setBackground(Ui.roundedStroke(ctx, theme.surfaceContainerLow,
                        M3E.SHAPE_S, strokeColor, 0.5f));
                tile.setClipToOutline(true);
                tile.setClickable(true);
                tile.setFocusable(true);
                tile.setContentDescription("点击放大预览图片");
                Ui.setRipple(tile, theme, M3E.SHAPE_S);
                Ui.pressScale(tile);

                View ph = Skeleton.block(ctx, theme, 0);
                tile.addView(ph, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

                TopFocusCoverView iv = new TopFocusCoverView(ctx, 0.45f);
                iv.setAlpha(0f);
                A11y.decorative(iv);
                tile.addView(iv, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

                tile.setOnClickListener(v -> openImageLightbox(holder, idx, iv, true));

                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(tileW, tileH);
                if (i > 0) tlp.leftMargin = Ui.dp(ctx, 8);
                strip.addView(tile, tlp);
                holder.slots.add(new MediaSlot(urls.get(i), tile, ph, iv, true));
            }
            hsv.addView(strip, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

            LinearLayout.LayoutParams mlp = matchWrap();
            mlp.topMargin = Ui.dp(ctx, 9);
            rightCol.addView(hsv, mlp);
            holder.mediaRoot = hsv;
        }
    }

    private void openImageLightbox(EntryHolder holder, int clickedSlotIndex,
                                   ImageView thumbView, boolean allowSquare) {
        List<String> validUrls = new ArrayList<>();
        int mappedIndex = 0;
        for (int i = 0; i < holder.slots.size(); i++) {
            MediaSlot s = holder.slots.get(i);
            if (s.state == MediaSlot.FAILED) continue;
            if (i == clickedSlotIndex) mappedIndex = validUrls.size();
            validUrls.add(s.url);
        }
        if (validUrls.isEmpty()) return;
        Bitmap preview = null;
        Drawable d = thumbView.getDrawable();
        if (d instanceof BitmapDrawable) {
            Bitmap b = ((BitmapDrawable) d).getBitmap();
            if (b != null && !b.isRecycled()) preview = b;
        }
        NewsImageViewer.show(ctx, theme, validUrls, mappedIndex, preview, allowSquare,
                holder.displayTitle, () -> openGroup(holder));
    }

    private void openGroup(EntryHolder holder) {
        if (holder.unread) {
            int newlyRead = 0;
            for (NewsItem item : holder.group.items) {
                if (!item.read) {
                    item.read = true;
                    newlyRead++;
                }
            }
            lastUnreadTotal = Math.max(0, lastUnreadTotal - 1);
            lastUnreadCount = Math.max(0, lastUnreadCount - newlyRead);
            holder.animateMarkRead();
            updateChips();
            updateCenterPill();
            if (unreadOnly) filterDirtyOnResume = true;
        }
        final List<NewsItem> toMark = new ArrayList<>(holder.group.items);
        io.execute(() -> {
            for (NewsItem item : toMark) Db.get(ctx).markNewsRead(item.id);
        });
        NewsItem primary = holder.group.primary(Prefs.get().newsOpenBili());
        if (primary != null) {
            NewsLinker.open(ctx, primary.game, primary.title, primary.url);
        }
    }

    private void toggleSingleRead(EntryHolder holder) {
        final boolean markRead = holder.unread;
        final List<String> ids = new ArrayList<>();
        for (NewsItem item : holder.group.items) {
            item.read = markRead;
            if (item.id != null && !item.id.isEmpty()) ids.add(item.id);
        }
        if (markRead) {
            lastUnreadTotal = Math.max(0, lastUnreadTotal - 1);
            lastUnreadCount = Math.max(0, lastUnreadCount - ids.size());
            holder.animateMarkRead();
        } else {
            lastUnreadTotal++;
            lastUnreadCount += ids.size();
            holder.animateMarkUnread();
        }
        updateChips();
        updateCenterPill();
        io.execute(() -> {
            Db db = Db.get(ctx);
            if (markRead) {
                for (String id : ids) db.markNewsRead(id);
            } else {
                db.markNewsUnread(ids);
            }
        });
        if (unreadOnly && markRead) applyFilter();
    }

    // ------------------------------------------------------------------
    // 筛选 / 全部已读 / 刷新 / AI 整理
    // ------------------------------------------------------------------

    private void applyFilter() {
        boolean animate = animateFilter;
        animateFilter = false;
        int animIndex = 0;
        int[] visible = new int[headerViews.size()];
        int visibleCount = 0;
        for (EntryHolder h : holders) {
            boolean wasVisible = h.container.getVisibility() == VISIBLE;
            boolean show = (selectedGame.isEmpty() || selectedGame.equals(h.group.game))
                    && (!unreadOnly || h.unread);
            if (show) {
                h.container.setVisibility(VISIBLE);
                if (animate && !wasVisible && animIndex < 10) {
                    h.container.animate().cancel();
                    h.container.setAlpha(0f);
                    h.container.animate().alpha(1f)
                            .setStartDelay(Motion.delay(animIndex * 18L))
                            .setDuration(Motion.duration(200))
                            .setInterpolator(Motion.STANDARD)
                            .start();
                    animIndex++;
                } else if (!wasVisible) {
                    h.container.animate().cancel();
                    h.container.setAlpha(1f);
                }
                if (h.headerIdx >= 0 && h.headerIdx < visible.length) visible[h.headerIdx]++;
                visibleCount++;
            } else {
                h.container.animate().cancel();
                h.container.setVisibility(GONE);
                h.cancelPendingMedia();
            }
        }
        for (int i = 0; i < headerViews.size(); i++) {
            headerViews.get(i).setVisibility(visible[i] > 0 ? VISIBLE : GONE);
        }
        if (filterEmptyBox != null) {
            boolean none = visibleCount == 0;
            emptyFilterMain.setText(unreadOnly ? "没有未读资讯" : "这个筛选下没有资讯");
            emptyFilterSub.setText(unreadOnly ? "点上方「全部」看看历史资讯" : "点上方芯片切换其它游戏");
            filterEmptyBox.setVisibility(none ? VISIBLE : GONE);
        }
        updateCenterPill();
        scheduleVisibleLoad();
    }

    private void confirmMarkAllRead() {
        if (lastUnreadTotal <= 0) {
            showSnack("当前没有未读资讯", null, null);
            return;
        }
        new M3Dialog(ctx, theme,
                "将 " + lastUnreadTotal + " 条标为已读？",
                "之后仍可在「全部」里翻看，也可以在下方提示中撤销。",
                "取消", "标为已读", this::executeMarkAllRead).show();
    }

    private void executeMarkAllRead() {
        final int expectedGen = renderGen;
        final int prevUnreadTotal = lastUnreadTotal;
        final int prevUnreadCount = lastUnreadCount;
        final boolean prevUnreadOnly = unreadOnly;
        final List<Integer> affected = new ArrayList<>();
        final List<List<String>> affectedIds = new ArrayList<>();
        for (int i = 0; i < holders.size(); i++) {
            EntryHolder h = holders.get(i);
            if (!h.unread) continue;
            affected.add(i);
            List<String> ids = new ArrayList<>();
            for (NewsItem item : h.group.items) {
                if (!item.read) ids.add(item.id);
            }
            affectedIds.add(ids);
        }
        io.execute(() -> {
            Db db = Db.get(ctx);
            final List<String> dbUnreadIds = db.unreadNewsIds();
            db.markAllNewsRead();
            post(() -> {
                if (disposed) return;
                if (renderGen != expectedGen) {
                    render();
                    showSnack("已将 " + prevUnreadTotal + " 条标为已读", "撤销",
                            () -> undoMarkAllRead(dbUnreadIds, expectedGen, affected,
                                    affectedIds, prevUnreadTotal, prevUnreadCount, prevUnreadOnly));
                    return;
                }
                for (int idx : affected) {
                    if (idx < 0 || idx >= holders.size()) continue;
                    EntryHolder h = holders.get(idx);
                    for (NewsItem item : h.group.items) item.read = true;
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
                applyFilter();
                showSnack("已将 " + prevUnreadTotal + " 条标为已读", "撤销",
                        () -> undoMarkAllRead(dbUnreadIds, expectedGen, affected,
                                affectedIds, prevUnreadTotal, prevUnreadCount, prevUnreadOnly));
            });
        });
    }

    private void undoMarkAllRead(List<String> dbUnreadIds, int expectedGen,
                                 List<Integer> affected, List<List<String>> affectedIds,
                                 int prevUnreadTotal, int prevUnreadCount, boolean prevUnreadOnly) {
        io.execute(() -> {
            Db.get(ctx).markNewsUnread(dbUnreadIds);
            post(() -> {
                if (disposed) return;
                if (renderGen != expectedGen) {
                    render();
                    showSnack("已撤销", null, null);
                    return;
                }
                for (int k = 0; k < affected.size(); k++) {
                    int idx = affected.get(k);
                    if (idx < 0 || idx >= holders.size()) continue;
                    EntryHolder h = holders.get(idx);
                    List<String> ids = affectedIds.get(k);
                    for (NewsItem item : h.group.items) {
                        if (ids.contains(item.id)) item.read = false;
                    }
                    h.animateMarkUnread();
                }
                lastUnreadTotal = prevUnreadTotal;
                lastUnreadCount = prevUnreadCount;
                if (prevUnreadOnly) {
                    unreadOnly = true;
                    animateFilter = true;
                }
                updateChips();
                applyFilter();
                showSnack("已撤销", null, null);
            });
        });
    }

    private void refreshOnline() {
        long now = android.os.SystemClock.uptimeMillis();
        if (refreshing || now - lastRefreshAt < REFRESH_COOLDOWN_MS) {
            if (!refreshing) flashCenter("刚刚已刷新", 1600L);
            return;
        }
        refreshing = true;
        lastRefreshAt = now;
        NewsImages.clearFailures();
        if (refreshIcon != null) {
            refreshIcon.animate().rotationBy(360f)
                    .setDuration(Motion.duration(720))
                    .setInterpolator(Motion.STANDARD)
                    .start();
        }
        flashCenter("正在刷新…", 0L);
        new Thread(() -> {
            int added = 0;
            try {
                added = NewsFetcher.fetchAll(ctx.getApplicationContext(), false);
            } catch (Throwable ignored) {
            }
            final int count = added;
            post(() -> {
                refreshing = false;
                if (disposed) return;
                loadedOnce = true;
                render();
                flashCenter(count > 0 ? "更新 " + count + " 条资讯" : "已是最新", 2200L);
            });
        }, "news-refresh").start();
    }

    private void runAiSummarize(boolean forceAll) {
        if (aiBusy) {
            showSnack("AI 正在整理中，请稍候", null, null);
            return;
        }
        aiBusy = true;
        flashCenter("AI 整理中…", 0L);
        new Thread(() -> {
            NewsAiSummarizer.Result res = NewsAiSummarizer.summarizePending(
                    ctx.getApplicationContext(), 8, forceAll);
            post(() -> {
                aiBusy = false;
                if (disposed) return;
                if (res.ok && res.updatedCount > 0) render();
                flashCenter(res.ok ? res.message : "AI 整理失败", 2600L);
                if (!res.ok) showSnack(res.message, "设置", this::openSettings);
            });
        }, "news-ai-batch").start();
    }

    private void runSingleAiSummarize(NewsDigest.Group group) {
        if (aiBusy) {
            showSnack("AI 正在整理中，请稍候", null, null);
            return;
        }
        aiBusy = true;
        flashCenter("AI 整理中…", 0L);
        new Thread(() -> {
            NewsAiSummarizer.Result res = NewsAiSummarizer.summarizeSingle(
                    ctx.getApplicationContext(), group);
            post(() -> {
                aiBusy = false;
                if (disposed) return;
                if (res.ok && res.updatedCount > 0) render();
                flashCenter(res.ok ? "AI 整理完成" : "AI 整理失败", 2200L);
                if (!res.ok) showSnack(res.message, "设置", this::openSettings);
            });
        }, "news-ai-single").start();
    }

    // ------------------------------------------------------------------
    // 缩略图懒加载调度
    // ------------------------------------------------------------------

    private void scheduleVisibleLoad() {
        if (disposed || scroll == null || visibleCheckPosted) return;
        visibleCheckPosted = true;
        scroll.post(visibleCheckTask);
    }

    private void updateVisibleMedia() {
        visibleCheckPosted = false;
        if (disposed || scroll == null || holders.isEmpty()) return;
        int viewportH = scroll.getHeight();
        if (viewportH <= 0) return;

        int scrollY = scroll.getScrollY();
        int visTop = scrollY;
        int visBottom = scrollY + viewportH;
        int loadTop = scrollY - viewportH;
        int loadBottom = scrollY + viewportH * 2;
        int releaseTop = scrollY - (viewportH * 5) / 2;
        int releaseBottom = scrollY + (viewportH * 7) / 2;
        int singleW = Ui.dp(ctx, SINGLE_THUMB_W_DP);
        int tileW = Ui.dp(ctx, MULTI_THUMB_W_DP);

        List<EntryHolder> preload = null;
        for (EntryHolder h : holders) {
            if (!h.hasMedia()) continue;
            if (h.container.getVisibility() != VISIBLE) {
                h.cancelPendingMedia();
                continue;
            }
            int top = h.container.getTop();
            int bottom = h.container.getBottom();
            if (bottom <= top) continue;

            if (bottom >= visTop && top <= visBottom) {
                h.ensureMediaLoaded(singleW, tileW);
            } else if (bottom >= loadTop && top <= loadBottom) {
                if (preload == null) preload = new ArrayList<>();
                preload.add(h);
            } else {
                h.cancelPendingMedia();
                if (bottom < releaseTop || top > releaseBottom) {
                    h.releaseLoadedMedia();
                }
            }
        }
        if (preload != null) {
            for (EntryHolder h : preload) h.ensureMediaLoaded(singleW, tileW);
        }
    }

    private void cleanupHolders() {
        for (EntryHolder h : holders) h.dispose();
        holders.clear();
    }

    // ------------------------------------------------------------------
    // 骨架屏 / 空态 / Snackbar
    // ------------------------------------------------------------------

    private void renderSkeleton() {
        LinearLayout container = Ui.column(ctx);
        for (int i = 0; i < 4; i++) {
            LinearLayout row = Ui.row(ctx);
            row.setGravity(Gravity.TOP);
            row.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 14), Ui.dp(ctx, 16), Ui.dp(ctx, 14));

            LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(
                    Ui.dp(ctx, 38), Ui.dp(ctx, 38));
            avLp.rightMargin = Ui.dp(ctx, 12);
            row.addView(Skeleton.block(ctx, theme, M3E.SHAPE_S), avLp);

            LinearLayout col = Ui.column(ctx);
            col.addView(skelLine(0.86f, 15, 0));
            col.addView(skelLine(0.95f, 12, 8));
            col.addView(skelLine(0.72f, 12, 5));
            if (i % 2 == 0) {
                View thumb = Skeleton.block(ctx, theme, M3E.SHAPE_S);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                        Ui.dp(ctx, SINGLE_THUMB_W_DP), Ui.dp(ctx, SINGLE_THUMB_H_DP));
                tlp.topMargin = Ui.dp(ctx, 9);
                col.addView(thumb, tlp);
            }
            col.addView(skelLine(0.38f, 11, 9));
            row.addView(col, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
            container.addView(row, matchWrap());

            View div = new View(ctx);
            div.setBackgroundColor(Theme.alpha(theme.outlineVariant, theme.dark ? 0.32f : 0.55f));
            container.addView(div, new LinearLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(ctx, 0.5f))));
        }
        list.addView(container, matchWrap());
        skeletonAnim = Skeleton.pulse(container);
    }

    private View skelLine(float fraction, float heightDp, float topMarginDp) {
        LinearLayout row = Ui.row(ctx);
        LinearLayout.LayoutParams lp = matchWrap();
        lp.topMargin = Ui.dp(ctx, topMarginDp);
        row.setLayoutParams(lp);
        row.addView(Skeleton.block(ctx, theme, 6), new LinearLayout.LayoutParams(
                0, Ui.dp(ctx, heightDp), fraction));
        if (fraction < 1f) {
            row.addView(new View(ctx), new LinearLayout.LayoutParams(
                    0, Ui.dp(ctx, heightDp), 1f - fraction));
        }
        return row;
    }

    private void renderEmpty(boolean noItems, boolean onlyUnread) {
        LinearLayout box = Ui.column(ctx);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(Ui.dp(ctx, 24), Ui.dp(ctx, 72), Ui.dp(ctx, 24), Ui.dp(ctx, 24));

        ImageView icon = new ImageView(ctx);
        icon.setImageResource(Icons.of("news"));
        icon.setColorFilter(Theme.alpha(theme.onSurfaceVariant, 0.55f));
        box.addView(icon, new LinearLayout.LayoutParams(Ui.dp(ctx, 40), Ui.dp(ctx, 40)));

        String title = onlyUnread ? "没有未读资讯" : (noItems ? "还没有资讯" : "暂无资讯");
        TextView main = Ui.text(ctx, title, 15f, theme.onSurface, Typeface.BOLD);
        main.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        mlp.topMargin = Ui.dp(ctx, 14);
        box.addView(main, mlp);

        String sub = onlyUnread ? "点上方「全部」查看历史资讯。"
                : "联网后会自动收集官网公告与官方账号动态。";
        TextView subTv = Ui.text(ctx, sub, 12.5f, theme.onSurfaceVariant, Typeface.NORMAL);
        subTv.setGravity(Gravity.CENTER);
        subTv.setLineSpacing(Ui.dp(ctx, 3), 1f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(ctx, 6);
        box.addView(subTv, slp);

        if (!onlyUnread) {
            M3Button btn = new M3Button(ctx, theme, "立即刷新", Icons.of("refresh"), M3Button.TONAL);
            btn.setOnClickListener(v -> refreshOnline());
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            blp.topMargin = Ui.dp(ctx, 18);
            box.addView(btn, blp);
        }
        list.addView(box, matchWrap());
    }

    private View buildFilterEmpty() {
        LinearLayout box = Ui.column(ctx);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(Ui.dp(ctx, 24), Ui.dp(ctx, 64), Ui.dp(ctx, 24), Ui.dp(ctx, 24));
        emptyFilterMain = Ui.text(ctx, "", 15f, theme.onSurface, Typeface.BOLD);
        emptyFilterMain.setGravity(Gravity.CENTER);
        box.addView(emptyFilterMain);
        emptyFilterSub = Ui.text(ctx, "", 12f, theme.onSurfaceVariant, Typeface.NORMAL);
        emptyFilterSub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(ctx, 6);
        box.addView(emptyFilterSub, slp);
        box.setVisibility(GONE);
        return box;
    }

    private void showSnack(String message, String actionLabel, Runnable onAction) {
        if (disposed) return;
        dismissSnackImmediate();

        LinearLayout bar = Ui.row(ctx);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(Ui.rounded(ctx, theme.inverseSurface, M3E.SHAPE_S));
        bar.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 10),
                Ui.dp(ctx, actionLabel != null ? 10 : 16), Ui.dp(ctx, 10));
        bar.setElevation(Ui.dp(ctx, 6));
        bar.setAlpha(0f);
        bar.setTranslationY(Ui.dp(ctx, 16));

        TextView msg = Ui.text(ctx, message, 13f, theme.inverseOnSurface, Typeface.NORMAL);
        bar.addView(msg, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        if (actionLabel != null && onAction != null) {
            TextView act = Ui.text(ctx, actionLabel, 13f, theme.primaryContainer, Typeface.BOLD);
            act.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 6), Ui.dp(ctx, 12), Ui.dp(ctx, 6));
            act.setClickable(true);
            act.setFocusable(true);
            Ui.setRipple(act, theme.primaryContainer, M3E.SHAPE_FULL);
            act.setOnClickListener(v -> {
                dismissSnackImmediate();
                onAction.run();
            });
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            alp.leftMargin = Ui.dp(ctx, 8);
            bar.addView(act, alp);
        }

        LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        lp.leftMargin = Ui.dp(ctx, 16);
        lp.rightMargin = Ui.dp(ctx, 16);
        lp.bottomMargin = insetBottom + Ui.dp(ctx, 12);
        snackView = bar;
        addView(bar, lp);

        bar.animate().alpha(1f).translationY(0f)
                .setDuration(Motion.duration(200))
                .setInterpolator(Motion.EMPHASIZED)
                .start();
        long holdMs = actionLabel != null ? 4500L : 2600L;
        bar.postDelayed(() -> {
            if (snackView == bar) {
                bar.animate().alpha(0f).translationY(Ui.dp(ctx, 10))
                        .setDuration(Motion.duration(180))
                        .withEndAction(() -> {
                            if (snackView == bar) dismissSnackImmediate();
                        }).start();
            }
        }, holdMs);
    }

    private void dismissSnackImmediate() {
        if (snackView != null) {
            snackView.animate().cancel();
            removeView(snackView);
            snackView = null;
        }
    }

    // ------------------------------------------------------------------
    // 工具函数
    // ------------------------------------------------------------------

    private static LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
    }

    private static boolean groupUnread(NewsDigest.Group group) {
        for (NewsItem item : group.items) {
            if (!item.read) return true;
        }
        return false;
    }

    private static List<String> sourcesOf(NewsDigest.Group group) {
        List<String> out = new ArrayList<>();
        for (NewsItem item : group.items) {
            if (item.source != null && !item.source.isEmpty() && !out.contains(item.source)) {
                out.add(item.source);
            }
        }
        return out;
    }

    private static String aiTitleOf(NewsDigest.Group group) {
        for (NewsItem item : group.items) {
            if (item.aiTitle != null && !item.aiTitle.trim().isEmpty()) return item.aiTitle.trim();
        }
        return "";
    }

    private static String aiSummaryOf(NewsDigest.Group group) {
        for (NewsItem item : group.items) {
            if (item.aiSummary != null && !item.aiSummary.trim().isEmpty()) return item.aiSummary.trim();
        }
        return "";
    }

    private String rawSummaryOf(NewsDigest.Group group) {
        NewsItem preferred = group.primary(Prefs.get().newsOpenBili());
        if (preferred != null && preferred.summary != null && !preferred.summary.trim().isEmpty()) {
            return preferred.summary.trim();
        }
        for (NewsItem item : group.items) {
            if (item.summary != null && !item.summary.trim().isEmpty()) return item.summary.trim();
        }
        return "";
    }

    private List<String> mediaUrlsOf(NewsDigest.Group group) {
        List<String> out = new ArrayList<>();
        NewsItem preferred = group.primary(Prefs.get().newsOpenBili());
        if (preferred != null) addNormalizedImages(preferred, out);
        for (NewsItem item : group.items) {
            if (item == preferred) continue;
            addNormalizedImages(item, out);
        }
        return out;
    }

    private static void addNormalizedImages(NewsItem item, List<String> out) {
        for (String raw : item.allImages()) {
            if (out.size() >= 4) return;
            String u = NewsImages.normalizeUrl(raw);
            if (!u.isEmpty() && !NewsImages.isRecentlyFailed(u) && !out.contains(u)) {
                out.add(u);
            }
        }
    }

    private String dayLabel(long millis) {
        if (millis <= 0) return "较早";
        Calendar today = Calendar.getInstance();
        Calendar target = Calendar.getInstance();
        target.setTimeInMillis(millis);
        if (sameDay(today, target)) return "今天";
        today.add(Calendar.DAY_OF_YEAR, -1);
        if (sameDay(today, target)) return "昨天";
        return fmtMonthDay.format(new Date(millis));
    }

    private String relativeTime(long millis) {
        if (millis <= 0) return "";
        long diff = System.currentTimeMillis() - millis;
        if (diff < 60_000L) return "刚刚";
        long mins = diff / 60_000L;
        if (mins < 60L) return mins + "分钟";
        long hours = mins / 60L;
        if (hours < 24L) return hours + "小时";
        long days = hours / 24L;
        if (days == 1L) return "昨天";
        if (days < 7L) return days + "天";
        return fmtShortDate.format(new Date(millis));
    }

    private static boolean sameDay(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
                && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }

    // ------------------------------------------------------------------
    // 内部 ViewHolder 与媒体槽位
    // ------------------------------------------------------------------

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

    private final class MediaSlot {
        private static final int IDLE = 0;
        private static final int LOADING = 1;
        private static final int LOADED = 2;
        private static final int FAILED = 3;

        final String url;
        final View box;
        final View placeholder;
        final ImageView image;
        final boolean tile;
        int state = IDLE;
        NewsImages.Request request;
        ValueAnimator pulse;

        MediaSlot(String url, View box, View placeholder, ImageView image, boolean tile) {
            this.url = url;
            this.box = box;
            this.placeholder = placeholder;
            this.image = image;
            this.tile = tile;
        }

        void load(int widthPx, Runnable onSlotFailed) {
            if (state == LOADING || state == LOADED || state == FAILED) return;
            state = LOADING;
            NewsImages.Callback cb = new NewsImages.Callback() {
                @Override
                public void onLoaded(Bitmap bitmap, boolean fromMemory) {
                    request = null;
                    if (disposed) return;
                    state = LOADED;
                    stopPulse();
                    image.setImageBitmap(bitmap);
                    if (fromMemory) {
                        image.animate().cancel();
                        image.setAlpha(1f);
                        placeholder.setVisibility(GONE);
                    } else {
                        image.animate().cancel();
                        image.setAlpha(0f);
                        long ms = Motion.duration(220);
                        if (ms <= 0) {
                            image.setAlpha(1f);
                            placeholder.setVisibility(GONE);
                        } else {
                            image.animate().alpha(1f)
                                    .setDuration(ms)
                                    .setInterpolator(Motion.STANDARD)
                                    .withEndAction(() -> {
                                        if (state == LOADED) placeholder.setVisibility(GONE);
                                    }).start();
                        }
                    }
                }

                @Override
                public void onFailed() {
                    request = null;
                    if (disposed) return;
                    state = FAILED;
                    stopPulse();
                    image.animate().cancel();
                    image.setImageDrawable(null);
                    box.setVisibility(GONE);
                    onSlotFailed.run();
                }
            };
            NewsImages.Request req = tile
                    ? NewsImages.loadTile(ctx, url, widthPx, cb)
                    : NewsImages.load(ctx, url, widthPx, cb);
            if (state == LOADING) {
                request = req;
                startPulse();
            } else {
                request = null;
            }
        }

        void cancelPending() {
            if (request != null) {
                request.cancel();
                request = null;
            }
            stopPulse();
            if (state == LOADING) state = IDLE;
        }

        void releaseLoaded() {
            if (state != LOADED) return;
            image.animate().cancel();
            image.setImageDrawable(null);
            image.setAlpha(0f);
            placeholder.setAlpha(1f);
            placeholder.setVisibility(VISIBLE);
            state = IDLE;
        }

        void startPulse() {
            if (pulse != null) return;
            placeholder.setVisibility(VISIBLE);
            pulse = Skeleton.pulse(placeholder);
        }

        void stopPulse() {
            if (pulse != null) {
                pulse.cancel();
                pulse = null;
            }
            placeholder.setAlpha(1f);
        }

        void dispose() {
            cancelPending();
            image.animate().cancel();
            image.setImageDrawable(null);
        }
    }

    private final class EntryHolder {
        final View container;
        final NewsDigest.Group group;
        final int headerIdx;
        final boolean hasAi;
        final String displayTitle;
        final String displaySummary;
        boolean unread;

        TextView titleView;
        TextView summaryView;
        TextView gameView;
        TextView timeView;
        View unreadDot;
        View mediaRoot;
        final List<MediaSlot> slots = new ArrayList<>();
        ValueAnimator titleAnim;
        ValueAnimator bodyAnim;

        EntryHolder(View container, NewsDigest.Group group, int headerIdx,
                    boolean unread, boolean hasAi, String displayTitle,
                    String displaySummary, List<String> urls) {
            this.container = container;
            this.group = group;
            this.headerIdx = headerIdx;
            this.unread = unread;
            this.hasAi = hasAi;
            this.displayTitle = displayTitle;
            this.displaySummary = displaySummary;
        }

        boolean hasMedia() {
            return mediaRoot != null && mediaRoot.getVisibility() == VISIBLE && !slots.isEmpty();
        }

        void ensureMediaLoaded(int singleWidthPx, int tileWidthPx) {
            if (!hasMedia()) return;
            for (MediaSlot slot : slots) {
                slot.load(slot.tile ? tileWidthPx : singleWidthPx, this::checkMediaCollapse);
            }
        }

        private void checkMediaCollapse() {
            if (mediaRoot == null) return;
            for (MediaSlot slot : slots) {
                if (slot.state != MediaSlot.FAILED) return;
            }
            mediaRoot.setVisibility(GONE);
            scheduleVisibleLoad();
        }

        void cancelPendingMedia() {
            for (MediaSlot slot : slots) slot.cancelPending();
        }

        void releaseLoadedMedia() {
            for (MediaSlot slot : slots) slot.releaseLoaded();
        }

        void animateMarkRead() {
            if (!unread) return;
            unread = false;
            long ms = Motion.duration(220);
            if (unreadDot != null && unreadDot.getVisibility() == VISIBLE) {
                unreadDot.animate().cancel();
                if (ms <= 0) {
                    unreadDot.setVisibility(GONE);
                } else {
                    unreadDot.animate().alpha(0f).scaleX(0.4f).scaleY(0.4f)
                            .setDuration(ms)
                            .setInterpolator(Motion.STANDARD)
                            .withEndAction(() -> {
                                if (!unread) unreadDot.setVisibility(GONE);
                            }).start();
                }
            }
            animateColors(false);
        }

        void animateMarkUnread() {
            if (unread) return;
            unread = true;
            long ms = Motion.duration(220);
            if (unreadDot != null) {
                unreadDot.animate().cancel();
                unreadDot.setVisibility(VISIBLE);
                if (ms <= 0) {
                    unreadDot.setAlpha(1f);
                    unreadDot.setScaleX(1f);
                    unreadDot.setScaleY(1f);
                } else {
                    unreadDot.setAlpha(0f);
                    unreadDot.setScaleX(0.4f);
                    unreadDot.setScaleY(0.4f);
                    unreadDot.animate().alpha(1f).scaleX(1f).scaleY(1f)
                            .setDuration(ms)
                            .setInterpolator(Motion.STANDARD)
                            .start();
                }
            }
            animateColors(true);
        }

        private void animateColors(boolean toUnread) {
            if (titleAnim != null) {
                titleAnim.cancel();
                titleAnim = null;
            }
            if (bodyAnim != null) {
                bodyAnim.cancel();
                bodyAnim = null;
            }
            int targetTitle = titleColor(toUnread);
            int targetBody = bodyColor(toUnread);
            int targetMeta = metaColor(toUnread);
            long ms = Motion.duration(240);
            if (ms <= 0) {
                titleView.setTextColor(targetTitle);
                if (summaryView != null) summaryView.setTextColor(targetBody);
                if (gameView != null) gameView.setTextColor(targetMeta);
                if (timeView != null) timeView.setTextColor(targetMeta);
                return;
            }
            titleAnim = ValueAnimator.ofArgb(titleView.getCurrentTextColor(), targetTitle);
            titleAnim.setDuration(ms);
            titleAnim.setInterpolator(Motion.STANDARD);
            titleAnim.addUpdateListener(a -> titleView.setTextColor((int) a.getAnimatedValue()));
            titleAnim.start();

            if (summaryView != null) {
                bodyAnim = ValueAnimator.ofArgb(summaryView.getCurrentTextColor(), targetBody);
                bodyAnim.setDuration(ms);
                bodyAnim.setInterpolator(Motion.STANDARD);
                bodyAnim.addUpdateListener(a -> summaryView.setTextColor((int) a.getAnimatedValue()));
                bodyAnim.start();
            }
            if (gameView != null) gameView.setTextColor(targetMeta);
            if (timeView != null) timeView.setTextColor(targetMeta);
        }

        void dispose() {
            for (MediaSlot slot : slots) slot.dispose();
            if (titleAnim != null) {
                titleAnim.cancel();
                titleAnim = null;
            }
            if (bodyAnim != null) {
                bodyAnim.cancel();
                bodyAnim = null;
            }
            if (unreadDot != null) unreadDot.animate().cancel();
        }
    }
}
