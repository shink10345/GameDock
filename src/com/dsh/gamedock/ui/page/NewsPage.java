package com.dsh.gamedock.ui.page;

import android.animation.ValueAnimator;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.Typeface;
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
import com.dsh.gamedock.ui.widget.M3Switch;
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
 * 沉浸式资讯页：顶部悬浮圆形按钮与渐隐遮罩 + 左图标右正文扁平时间线 +
 * 文上图下（单图 16:9 / 多图横滑 / 无图自然省略）+ 外接 AI 摘要整理。
 *
 * <p>同时作为主界面底栏「资讯」独立 Tab 页，以及从游戏详情页/通知打开的
 * {@code NewsActivity} 内容容器，确保各入口体验一致。</p>
 */
public final class NewsPage extends FrameLayout {

    private static final int PAGE_LIMIT = 300;
    private static final long REFRESH_COOLDOWN_MS = 8000L;
    private static final int UNREAD_DOT_COLOR = 0xFFE5484D;
    private static final float COVER_FOCUS_Y = 0.42f;
    private static final Typeface TYPEFACE_MEDIUM =
            Typeface.create("sans-serif-medium", Typeface.NORMAL);

    private final Context ctx;
    private final Theme theme;
    private final Runnable backAction;
    private final String fixedGame;

    private final ScrollView scroll;
    private LinearLayout list;
    private final View topScrim;
    private final FrameLayout topBar;
    private final FrameLayout centerPill;
    private final View centerUnreadDot;
    private final TextView centerLabel;
    private final View filterBadgeDot;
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
     * @param initialGame 非空时默认按该游戏筛选（从详情页进入）
     * @param backAction  非空时左上角按钮显示返回箭头并触发此回调；为 null 时显示菜单图标（主底栏 Tab 模式）
     */
    public NewsPage(Context context, Theme theme, String initialGame, Runnable backAction) {
        super(context);
        this.ctx = context;
        this.theme = theme;
        this.backAction = backAction;
        this.fixedGame = initialGame == null ? "" : initialGame.trim();
        this.selectedGame = this.fixedGame;

        setBackgroundColor(theme.surface);

        // 0. 全屏沉浸式滚动信息流（滚到顶部平滑融入渐隐遮罩，滚到底部平滑融入底栏）
        scroll = new ScrollView(ctx);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
        scroll.setOnScrollChangeListener((v, sx, sy, osx, osy) -> scheduleVisibleLoad());
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        list = Ui.column(ctx);
        scroll.addView(list, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // 1. 顶部渐隐遮罩（适配浅色/深色主题底色，不挡点击）
        topScrim = new View(ctx);
        topScrim.setBackground(makeVerticalScrim(theme.surface, true));
        topScrim.setClickable(false);
        topScrim.setFocusable(false);
        A11y.decorative(topScrim);
        addView(topScrim, new LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(ctx, 84), Gravity.TOP));

        // 2. 顶部悬浮控制栏：左上圆形按钮 + 居中胶囊 + 右上筛选圆形按钮
        topBar = new FrameLayout(ctx);
        addView(topBar, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP));

        FrameLayout leftBtn = makeFloatingCircleButton(
                backAction != null ? Icons.of("back") : Icons.of("menu"),
                backAction != null ? "返回" : "资讯菜单",
                v -> {
                    if (backAction != null) backAction.run();
                    else openMenuSheet();
                });
        LayoutParams leftLp = new LayoutParams(Ui.dp(ctx, 42), Ui.dp(ctx, 42),
                Gravity.TOP | Gravity.START);
        leftLp.leftMargin = Ui.dp(ctx, 16);
        leftLp.topMargin = Ui.dp(ctx, 8);
        topBar.addView(leftBtn, leftLp);

        // 居中悬浮状态/快捷切换胶囊
        centerPill = new FrameLayout(ctx);
        centerPill.setBackground(floatingSurfaceDrawable(M3E.SHAPE_FULL));
        centerPill.setElevation(Ui.dp(ctx, 3));
        centerPill.setClipToOutline(true);
        Ui.setRipple(centerPill, theme, M3E.SHAPE_FULL);
        centerPill.setClickable(true);
        centerPill.setFocusable(true);
        Ui.pressScale(centerPill);
        centerPill.setOnClickListener(v -> onCenterPillTap());
        centerPill.setOnLongClickListener(v -> {
            scrollToTop();
            return true;
        });

        LinearLayout pillInner = Ui.row(ctx);
        pillInner.setGravity(Gravity.CENTER_VERTICAL);
        pillInner.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 8), Ui.dp(ctx, 14), Ui.dp(ctx, 8));

        centerUnreadDot = new View(ctx);
        centerUnreadDot.setBackground(Ui.rounded(ctx, UNREAD_DOT_COLOR, M3E.SHAPE_FULL));
        centerUnreadDot.setVisibility(GONE);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(
                Ui.dp(ctx, 7), Ui.dp(ctx, 7));
        dotLp.rightMargin = Ui.dp(ctx, 7);
        pillInner.addView(centerUnreadDot, dotLp);

        centerLabel = Ui.text(ctx, fixedGame.isEmpty() ? "资讯" : fixedGame,
                13f, theme.onSurface, Typeface.BOLD);
        centerLabel.setSingleLine(true);
        centerLabel.setMaxWidth(Ui.dp(ctx, 196));
        pillInner.addView(centerLabel);

        centerPill.addView(pillInner, new LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        LayoutParams centerLp = new LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.dp(ctx, 36),
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        centerLp.topMargin = Ui.dp(ctx, 11);
        topBar.addView(centerPill, centerLp);

        // 右上筛选悬浮圆形按钮（带激活小圆点）
        FrameLayout rightWrap = new FrameLayout(ctx);
        FrameLayout rightBtn = makeFloatingCircleButton(
                Icons.of("tune"), "筛选与整理", v -> openFilterSheet());
        rightWrap.addView(rightBtn, new LayoutParams(Ui.dp(ctx, 42), Ui.dp(ctx, 42), Gravity.CENTER));

        filterBadgeDot = new View(ctx);
        filterBadgeDot.setBackground(Ui.roundedStroke(ctx, theme.primary,
                M3E.SHAPE_FULL, theme.surface, 1.5f));
        filterBadgeDot.setVisibility(GONE);
        LayoutParams badgeLp = new LayoutParams(Ui.dp(ctx, 10), Ui.dp(ctx, 10),
                Gravity.TOP | Gravity.END);
        badgeLp.topMargin = Ui.dp(ctx, 2);
        badgeLp.rightMargin = Ui.dp(ctx, 2);
        rightWrap.addView(filterBadgeDot, badgeLp);

        LayoutParams rightLp = new LayoutParams(Ui.dp(ctx, 44), Ui.dp(ctx, 44),
                Gravity.TOP | Gravity.END);
        rightLp.rightMargin = Ui.dp(ctx, 15);
        rightLp.topMargin = Ui.dp(ctx, 7);
        topBar.addView(rightWrap, rightLp);

        // 3. 底部轻微渐隐遮罩
        bottomScrim = new View(ctx);
        bottomScrim.setBackground(makeVerticalScrim(theme.surface, false));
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
        int topHeader = insetTop + Ui.dp(ctx, 64);
        if (list != null) {
            list.setPadding(0, topHeader, 0, insetBottom + Ui.dp(ctx, 20));
        }
        topBar.setPadding(0, insetTop, 0, 0);
        LayoutParams scrimLp = (LayoutParams) topScrim.getLayoutParams();
        if (scrimLp != null) {
            scrimLp.height = insetTop + Ui.dp(ctx, 84);
            topScrim.setLayoutParams(scrimLp);
        }
        LayoutParams bScrimLp = (LayoutParams) bottomScrim.getLayoutParams();
        if (bScrimLp != null) {
            bScrimLp.height = Math.max(Ui.dp(ctx, 24), Math.min(Ui.dp(ctx, 48), insetBottom / 2));
            bottomScrim.setLayoutParams(bScrimLp);
        }
    }

    /** 页面切到前台时调用（底栏切到资讯 Tab 或独立页打开）。 */
    public void onShown() {
        if (disposed) return;
        if (!shownOnce) {
            shownOnce = true;
            postDelayed(() -> {
                if (!disposed) NewsFetcher.maybeRefresh(ctx);
            }, 350);
            postDelayed(() -> {
                if (!disposed) maybePromptBiliLogin();
            }, 650);
        }
        onResumeCheck();
    }

    /** 从外部返回或重新切入时检查数据与筛选同步。 */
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
        scheduleVisibleLoad();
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
                "登录后资讯抓取不会被匿名风控限制，部分游戏的内容和封面也能正常加载。不登录也能正常使用。",
                "以后再说", "去登录", () -> BiliLoginActivity.open(ctx)).show();
    }

    // ------------------------------------------------------------------
    // 顶部悬浮控件交互
    // ------------------------------------------------------------------

    private Drawable floatingSurfaceDrawable(float radiusDp) {
        int bg = Theme.alpha(theme.surfaceContainerHigh, theme.dark ? 0.90f : 0.94f);
        int stroke = Theme.alpha(theme.outlineVariant, theme.dark ? 0.45f : 0.65f);
        return Ui.roundedStroke(ctx, bg, radiusDp, stroke, 0.5f);
    }

    private FrameLayout makeFloatingCircleButton(int iconRes, String desc, OnClickListener listener) {
        FrameLayout box = new FrameLayout(ctx);
        box.setBackground(floatingSurfaceDrawable(M3E.SHAPE_FULL));
        box.setElevation(Ui.dp(ctx, 3));
        box.setClipToOutline(true);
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

    private static Drawable makeVerticalScrim(int surfaceColor, boolean topDown) {
        int solid = Theme.alpha(surfaceColor, 1f);
        int mid = Theme.alpha(surfaceColor, topDown ? 0.86f : 0.58f);
        int clear = Theme.alpha(surfaceColor, 0f);
        GradientDrawable gd = new GradientDrawable(
                topDown ? GradientDrawable.Orientation.TOP_BOTTOM
                        : GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{solid, mid, clear});
        gd.setGradientType(GradientDrawable.LINEAR_GRADIENT);
        return gd;
    }

    private void onCenterPillTap() {
        if (scroll != null && scroll.getScrollY() > Ui.dp(ctx, 120)) {
            scrollToTop();
            return;
        }
        if (unreadOnly) {
            unreadOnly = false;
            animateFilter = true;
            applyFilter();
        } else if (lastUnreadTotal > 0) {
            unreadOnly = true;
            animateFilter = true;
            applyFilter();
        } else {
            refreshOnline();
        }
    }

    private void updateCenterPill() {
        if (centerLabel == null) return;
        if (flashStatus != null && !flashStatus.isEmpty()) {
            centerUnreadDot.setVisibility(GONE);
            centerLabel.setText(flashStatus);
            return;
        }
        String base = selectedGame.isEmpty() ? "资讯" : selectedGame;
        if (unreadOnly) {
            centerUnreadDot.setVisibility(VISIBLE);
            centerLabel.setText(base + " · 未读 " + lastUnreadTotal);
        } else if (lastUnreadTotal > 0) {
            centerUnreadDot.setVisibility(VISIBLE);
            centerLabel.setText(base + " · " + lastUnreadTotal);
        } else {
            centerUnreadDot.setVisibility(GONE);
            centerLabel.setText(base);
        }
        boolean filterActive = unreadOnly || (!selectedGame.isEmpty() && !selectedGame.equals(fixedGame));
        filterBadgeDot.setVisibility(filterActive ? VISIBLE : GONE);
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
    // 菜单与筛选面板
    // ------------------------------------------------------------------

    private void openMenuSheet() {
        Sheet sheet = new Sheet(ctx, theme, "资讯");
        LinearLayout content = sheet.content();

        ListRow refreshRow = new ListRow(ctx, theme)
                .icon(Icons.of("refresh"), theme.onSurface)
                .title("刷新资讯")
                .subtitle(refreshing ? "正在抓取官方公告与账号动态…" : "立即拉取官网与 B 站官方动态")
                .clickable(() -> {
                    sheet.dismiss();
                    refreshOnline();
                });
        content.addView(refreshRow, matchWrap());
        content.addView(Ui.divider(ctx, theme));

        boolean aiReady = Prefs.get().aiEnabled() && NewsAiSummarizer.isConfigured();
        String aiSub = aiBusy ? "正在通过外接接口整理摘要…"
                : (aiReady ? "模型：" + Prefs.get().aiModel() + " · 整理未摘要条目"
                : "前往设置填写 OpenAI 兼容接口与 API Key");
        ListRow aiRow = new ListRow(ctx, theme)
                .icon(Icons.of("sparkle"), theme.primary)
                .title(aiReady ? "AI 整理资讯" : "配置外接 AI 整理")
                .subtitle(aiSub)
                .clickable(() -> {
                    sheet.dismiss();
                    if (aiReady) runAiSummarize(false);
                    else openSettings();
                });
        content.addView(aiRow, matchWrap());
        content.addView(Ui.divider(ctx, theme));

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
                .title("资讯与 AI 接口设置")
                .subtitle("外接 AI 模型、通知与默认打开渠道")
                .chevron()
                .clickable(() -> {
                    sheet.dismiss();
                    openSettings();
                });
        content.addView(settingsRow, matchWrap());

        if (Prefs.get().biliCookie().isEmpty()) {
            content.addView(Ui.divider(ctx, theme));
            ListRow biliRow = new ListRow(ctx, theme)
                    .icon(Icons.of("verified"), theme.onSurfaceVariant)
                    .title("登录 B 站账号")
                    .subtitle("解除匿名抓取风控，补全封面与动态")
                    .chevron()
                    .clickable(() -> {
                        sheet.dismiss();
                        BiliLoginActivity.open(ctx);
                    });
            content.addView(biliRow, matchWrap());
        }

        sheet.show();
    }

    private void openFilterSheet() {
        Sheet sheet = new Sheet(ctx, theme, "筛选与整理");
        LinearLayout content = sheet.content();

        // 只看未读开关
        LinearLayout unreadRow = Ui.row(ctx);
        unreadRow.setGravity(Gravity.CENTER_VERTICAL);
        unreadRow.setPadding(Ui.dp(ctx, 4), Ui.dp(ctx, 8), Ui.dp(ctx, 4), Ui.dp(ctx, 10));
        LinearLayout uCol = Ui.column(ctx);
        uCol.addView(Ui.text(ctx, "只看未读", 14f, theme.onSurface, Typeface.BOLD));
        uCol.addView(Ui.text(ctx, lastUnreadTotal > 0 ? "当前 " + lastUnreadTotal + " 条未读" : "暂无未读资讯",
                11.5f, theme.onSurfaceVariant, Typeface.NORMAL));
        unreadRow.addView(uCol, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        M3Switch unreadSw = new M3Switch(ctx, theme, unreadOnly);
        unreadSw.setOnCheckedChange(checked -> {
            if (checked && lastUnreadTotal <= 0) {
                unreadSw.setChecked(false, false);
                showSnack("当前没有未读资讯", null, null);
                return;
            }
            unreadOnly = checked;
            animateFilter = true;
            applyFilter();
        });
        unreadRow.addView(unreadSw, new LinearLayout.LayoutParams(Ui.dp(ctx, 44), Ui.dp(ctx, 26)));
        content.addView(unreadRow, matchWrap());
        content.addView(Ui.divider(ctx, theme));

        // AI 整理快捷入口
        boolean aiReady = Prefs.get().aiEnabled() && NewsAiSummarizer.isConfigured();
        ListRow aiRow = new ListRow(ctx, theme)
                .icon(Icons.of("sparkle"), theme.primary)
                .title(aiReady ? "AI 整理未摘要资讯" : "配置外接 AI 整理")
                .subtitle(aiReady ? "批量提炼短标题与核心摘要（" + Prefs.get().aiModel() + "）"
                        : "接入 DeepSeek / OpenAI / 硅基流动 / 自定义接口")
                .clickable(() -> {
                    sheet.dismiss();
                    if (aiReady) runAiSummarize(false);
                    else openSettings();
                });
        content.addView(aiRow, matchWrap());
        content.addView(Ui.divider(ctx, theme));

        // 游戏筛选列表
        TextView gameHeader = Ui.text(ctx, "按游戏筛选", 12f, theme.onSurfaceVariant, Typeface.BOLD);
        LinearLayout.LayoutParams ghlp = matchWrap();
        ghlp.topMargin = Ui.dp(ctx, 10);
        ghlp.bottomMargin = Ui.dp(ctx, 4);
        ghlp.leftMargin = Ui.dp(ctx, 4);
        content.addView(gameHeader, ghlp);

        addGameFilterRow(content, "全部游戏", selectedGame.isEmpty(), sheet);
        for (String game : lastGameSet) {
            addGameFilterRow(content, game, game.equals(selectedGame), sheet);
        }

        // 独立模式（左上角是返回时）在筛选面板底部补一个「全部标已读 / 资讯设置」入口
        if (backAction != null) {
            content.addView(Ui.divider(ctx, theme));
            ListRow moreRead = new ListRow(ctx, theme)
                    .icon(Icons.of("check"), theme.onSurface)
                    .title("全部标为已读")
                    .clickable(() -> {
                        sheet.dismiss();
                        confirmMarkAllRead();
                    });
            content.addView(moreRead, matchWrap());
            ListRow moreSet = new ListRow(ctx, theme)
                    .icon(Icons.of("settings"), theme.onSurface)
                    .title("资讯与 AI 接口设置")
                    .chevron()
                    .clickable(() -> {
                        sheet.dismiss();
                        openSettings();
                    });
            content.addView(moreSet, matchWrap());
        }

        sheet.show();
    }

    private void addGameFilterRow(LinearLayout content, String label, boolean active, Sheet sheet) {
        ListRow row = new ListRow(ctx, theme)
                .title(label)
                .clickable(() -> {
                    selectedGame = "全部游戏".equals(label) ? "" : label;
                    animateFilter = true;
                    applyFilter();
                    sheet.dismiss();
                });
        if (active) row.status("当前", theme.primary);
        content.addView(row, matchWrap());
    }

    private void openItemActionSheet(EntryHolder holder) {
        NewsItem primary = holder.group.primary(Prefs.get().newsOpenBili());
        Sheet sheet = new Sheet(ctx, theme, holder.group.game);
        LinearLayout content = sheet.content();

        TextView fullTitle = Ui.text(ctx, holder.group.title, 13.5f, theme.onSurface, Typeface.BOLD);
        fullTitle.setLineSpacing(Ui.dp(ctx, 2), 1f);
        LinearLayout.LayoutParams tlp = matchWrap();
        tlp.bottomMargin = Ui.dp(ctx, 8);
        tlp.leftMargin = Ui.dp(ctx, 4);
        tlp.rightMargin = Ui.dp(ctx, 4);
        content.addView(fullTitle, tlp);

        if (primary != null && primary.url != null && !primary.url.isEmpty()) {
            content.addView(new ListRow(ctx, theme)
                    .icon(Icons.of("open"), theme.onSurface)
                    .title("打开原文")
                    .subtitle(holder.group.sources)
                    .clickable(() -> {
                        sheet.dismiss();
                        openGroup(holder);
                    }), matchWrap());
            content.addView(Ui.divider(ctx, theme));
        }

        boolean aiReady = Prefs.get().aiEnabled() && NewsAiSummarizer.isConfigured();
        content.addView(new ListRow(ctx, theme)
                .icon(Icons.of("sparkle"), theme.primary)
                .title(holder.hasAi ? "用 AI 重新整理这条" : "用 AI 整理这条")
                .subtitle(aiReady ? "调用 " + Prefs.get().aiModel() + " 提炼标题与摘要" : "前往配置外接 AI 接口")
                .clickable(() -> {
                    sheet.dismiss();
                    if (aiReady) runSingleAiSummarize(holder.group);
                    else openSettings();
                }), matchWrap());
        content.addView(Ui.divider(ctx, theme));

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
        if (!(ctx instanceof android.app.Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        ctx.startActivity(intent);
        if (ctx instanceof android.app.Activity) {
            ((android.app.Activity) ctx).overridePendingTransition(0, 0);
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
        LinkedHashSet<String> gameSet = new LinkedHashSet<>();
        for (NewsItem item : all) {
            if (item.game != null && !item.game.isEmpty()) gameSet.add(item.game);
        }
        for (String configured : NewsFetcher.configuredGames()) {
            if (configured != null && !configured.isEmpty()) gameSet.add(configured);
        }
        lastGameSet.clear();
        lastGameSet.addAll(gameSet);

        int unreadTotal = 0;
        for (NewsDigest.Group g : groups) {
            if (groupUnread(g)) unreadTotal++;
        }
        lastUnreadTotal = unreadTotal;
        lastUnreadCount = rawUnread;
        if (unreadOnly && unreadTotal == 0) unreadOnly = false;

        holders.clear();
        headerViews.clear();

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
        tv.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, first ? 4 : 14), Ui.dp(ctx, 16), Ui.dp(ctx, 4));
        tv.setIncludeFontPadding(false);
        return tv;
    }

    // ------------------------------------------------------------------
    // 扁平时间线单条构建（左图标 + 右标题/摘要/下置媒体/底部元信息 + 细分割线）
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
        row.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 14), Ui.dp(ctx, 16), Ui.dp(ctx, 14));
        row.setClickable(true);
        row.setFocusable(true);
        Ui.setRipple(row, theme, 0);
        container.addView(row, matchWrap());

        // 左栏：38dp 圆形游戏图标（或首字主题色徽标）
        View avatar = buildGameAvatar(group);
        LinearLayout.LayoutParams avatarLp = new LinearLayout.LayoutParams(
                Ui.dp(ctx, 38), Ui.dp(ctx, 38));
        avatarLp.rightMargin = Ui.dp(ctx, 12);
        avatarLp.topMargin = Ui.dp(ctx, 2);
        row.addView(avatar, avatarLp);

        // 右栏：主内容列
        LinearLayout rightCol = Ui.column(ctx);
        row.addView(rightCol, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        final EntryHolder holder = new EntryHolder(container, group, headerIdx, unread, hasAi, mediaUrls);

        // 1. 粗体标题
        TextView titleView = Ui.text(ctx, displayTitle, 16f, titleColor(unread), Typeface.BOLD);
        titleView.setLineSpacing(0f, 1.3f);
        titleView.setIncludeFontPadding(false);
        titleView.setMaxLines(2);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        rightCol.addView(titleView, matchWrap());
        holder.titleView = titleView;

        // 2. 摘要正文（最多 4 行，有真实摘要或 AI 摘要时显示，无摘要不留空）
        if (!displaySummary.isEmpty()) {
            TextView summaryView = Ui.text(ctx, displaySummary, 14f, bodyColor(unread), Typeface.NORMAL);
            summaryView.setLineSpacing(0f, 1.42f);
            summaryView.setIncludeFontPadding(false);
            summaryView.setMaxLines(4);
            summaryView.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams slp = matchWrap();
            slp.topMargin = Ui.dp(ctx, 5);
            rightCol.addView(summaryView, slp);
            holder.summaryView = summaryView;
        }

        // 3. 配图区（位于文字下方：单图 16:9 / 多图横向滑动 / 无图省略）
        if (!mediaUrls.isEmpty()) {
            buildMediaSection(rightCol, holder, mediaUrls);
        }

        // 4. 底部元信息行（左：来源 + 游戏名 + AI 标识；右：相对时间 + 未读点 + ⓘ 菜单）
        LinearLayout footer = Ui.row(ctx);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams flp = matchWrap();
        flp.topMargin = Ui.dp(ctx, 10);

        for (int i = 0; i < sources.size(); i++) {
            TextView badge = buildSourcePill(sources.get(i));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            if (i > 0) blp.leftMargin = Ui.dp(ctx, 6);
            footer.addView(badge, blp);
        }

        TextView gameTv = Ui.text(ctx, group.game, 12f, metaColor(unread), Typeface.NORMAL);
        gameTv.setSingleLine(true);
        gameTv.setMaxWidth(Ui.dp(ctx, 120));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        glp.leftMargin = sources.isEmpty() ? 0 : Ui.dp(ctx, 8);
        footer.addView(gameTv, glp);
        holder.gameView = gameTv;

        if (hasAi) {
            LinearLayout aiTag = Ui.row(ctx);
            aiTag.setGravity(Gravity.CENTER_VERTICAL);
            ImageView spk = Ui.icon(ctx, Icons.of("sparkle"), 12, theme.primary);
            aiTag.addView(spk);
            TextView aiTv = Ui.text(ctx, "AI", 11f, theme.primary, Typeface.BOLD);
            LinearLayout.LayoutParams atlp = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            atlp.leftMargin = Ui.dp(ctx, 2);
            aiTag.addView(aiTv, atlp);
            LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            tagLp.leftMargin = Ui.dp(ctx, 8);
            footer.addView(aiTag, tagLp);
        }

        footer.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));

        String relTime = relativeTime(group.publishedAt);
        TextView timeView = Ui.text(ctx, relTime, 12f, metaColor(unread), Typeface.NORMAL);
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
        infoBtn.setContentDescription("条目操作");
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(ctx, 28), Ui.dp(ctx, 28));
        ilp.leftMargin = Ui.dp(ctx, 4);
        footer.addView(infoBtn, ilp);

        rightCol.addView(footer, flp);

        // 全宽细分割线
        View div = new View(ctx);
        div.setBackgroundColor(Theme.alpha(theme.outlineVariant, theme.dark ? 0.32f : 0.55f));
        container.addView(div, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(ctx, 0.5f))));
        holder.divider = div;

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

    private void buildMediaSection(LinearLayout rightCol, EntryHolder holder, List<String> urls) {
        int strokeColor = Theme.alpha(theme.outlineVariant, theme.dark ? 0.35f : 0.60f);
        if (urls.size() == 1) {
            Skeleton.AspectFrame frame = new Skeleton.AspectFrame(ctx, 16, 9);
            frame.setBackground(Ui.roundedStroke(ctx, theme.surfaceContainerLow,
                    M3E.SHAPE_M, strokeColor, 0.5f));
            frame.setClipToOutline(true);

            View ph = Skeleton.block(ctx, theme, 0);
            frame.addView(ph, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

            TopFocusCoverView iv = new TopFocusCoverView(ctx, COVER_FOCUS_Y);
            iv.setAlpha(0f);
            A11y.decorative(iv);
            frame.addView(iv, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

            LinearLayout.LayoutParams mlp = matchWrap();
            mlp.topMargin = Ui.dp(ctx, 10);
            rightCol.addView(frame, mlp);

            holder.mediaRoot = frame;
            holder.slots.add(new MediaSlot(urls.get(0), frame, ph, iv, false));
        } else {
            HorizontalScrollView hsv = new HorizontalScrollView(ctx);
            hsv.setHorizontalScrollBarEnabled(false);
            hsv.setOverScrollMode(OVER_SCROLL_NEVER);
            hsv.setClipToPadding(false);

            LinearLayout strip = Ui.row(ctx);
            int tileW = Ui.dp(ctx, 196);
            int tileH = Ui.dp(ctx, 160);
            for (int i = 0; i < urls.size(); i++) {
                FrameLayout tile = new FrameLayout(ctx);
                tile.setBackground(Ui.roundedStroke(ctx, theme.surfaceContainerLow,
                        M3E.SHAPE_M, strokeColor, 0.5f));
                tile.setClipToOutline(true);

                View ph = Skeleton.block(ctx, theme, 0);
                tile.addView(ph, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

                TopFocusCoverView iv = new TopFocusCoverView(ctx, 0.45f);
                iv.setAlpha(0f);
                A11y.decorative(iv);
                tile.addView(iv, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(tileW, tileH);
                if (i > 0) tlp.leftMargin = Ui.dp(ctx, 10);
                strip.addView(tile, tlp);
                holder.slots.add(new MediaSlot(urls.get(i), tile, ph, iv, true));
            }
            hsv.addView(strip, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

            LinearLayout.LayoutParams mlp = matchWrap();
            mlp.topMargin = Ui.dp(ctx, 10);
            rightCol.addView(hsv, mlp);
            holder.mediaRoot = hsv;
        }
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
        int unreadVisible = 0;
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
                if (h.unread) unreadVisible++;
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
            emptyFilterSub.setText(unreadOnly ? "点上方胶囊切回「全部」" : "点击右上角切换其它游戏");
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
    // 媒体懒加载调度（可视区优先 + 上下各一屏预取 + 超出释放）
    // ------------------------------------------------------------------

    private void scheduleVisibleLoad() {
        if (disposed || scroll == null || visibleCheckPosted) return;
        visibleCheckPosted = true;
        scroll.post(visibleCheckTask);
    }

    private int singleMediaWidthPx() {
        int w = getWidth();
        if (w <= 0) w = ctx.getResources().getDisplayMetrics().widthPixels;
        return Math.max(Ui.dp(ctx, 220), w - Ui.dp(ctx, 82));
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
        int singleW = singleMediaWidthPx();
        int tileW = Ui.dp(ctx, 196);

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
            row.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 16), Ui.dp(ctx, 16), Ui.dp(ctx, 16));

            LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(
                    Ui.dp(ctx, 38), Ui.dp(ctx, 38));
            avLp.rightMargin = Ui.dp(ctx, 12);
            row.addView(Skeleton.block(ctx, theme, M3E.SHAPE_S), avLp);

            LinearLayout col = Ui.column(ctx);
            col.addView(skelLine(0.86f, 16, 0));
            col.addView(skelLine(0.95f, 13, 8));
            col.addView(skelLine(0.72f, 13, 6));
            if (i % 2 == 0) {
                FrameLayout cover = Skeleton.cover16x9(ctx, theme);
                cover.setBackground(Ui.rounded(ctx, theme.surfaceContainerHigh, M3E.SHAPE_M));
                cover.setClipToOutline(true);
                LinearLayout.LayoutParams clp = matchWrap();
                clp.topMargin = Ui.dp(ctx, 10);
                col.addView(cover, clp);
            }
            col.addView(skelLine(0.38f, 11, 10));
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

        String sub = onlyUnread ? "点击顶部胶囊切回「全部」查看历史资讯。"
                : "联网后会自动收集官网公告与官方账号动态，也可接入外接 AI 整理摘要。";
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

    /** 仅收集当前资讯（或同事件聚合条目）自身且未进入失败冷却的配图地址，不硬凑无关图片。 */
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
        boolean unread;

        TextView titleView;
        TextView summaryView;
        TextView gameView;
        TextView timeView;
        View unreadDot;
        View divider;
        View mediaRoot;
        final List<MediaSlot> slots = new ArrayList<>();
        ValueAnimator titleAnim;
        ValueAnimator bodyAnim;

        EntryHolder(View container, NewsDigest.Group group, int headerIdx,
                    boolean unread, boolean hasAi, List<String> urls) {
            this.container = container;
            this.group = group;
            this.headerIdx = headerIdx;
            this.unread = unread;
            this.hasAi = hasAi;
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
