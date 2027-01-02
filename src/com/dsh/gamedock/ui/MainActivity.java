package com.dsh.gamedock.ui;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.view.ViewAnimationUtils;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import com.dsh.gamedock.R;
import com.dsh.gamedock.core.Game;
import com.dsh.gamedock.core.GameStat;
import com.dsh.gamedock.data.LibraryRepository;
import com.dsh.gamedock.data.Prefs;
import com.dsh.gamedock.scan.GameScanner;
import com.dsh.gamedock.scan.ScanReport;
import com.dsh.gamedock.track.AutoBackup;
import com.dsh.gamedock.track.GameWatchService;
import com.dsh.gamedock.core.UpdateEvent;
import com.dsh.gamedock.track.HistorySyncer;
import com.dsh.gamedock.track.StoreUpdateChecker;
import com.dsh.gamedock.track.UpdateCenter;
import com.dsh.gamedock.track.UsageAccess;
import com.dsh.gamedock.ui.page.LibraryPage;
import com.dsh.gamedock.ui.page.NewsPage;
import com.dsh.gamedock.ui.page.SettingsPage;
import com.dsh.gamedock.ui.page.StatsPage;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.ui.widget.M3Dialog;
import com.dsh.gamedock.ui.widget.NavBar;
import com.dsh.gamedock.ui.widget.SwipePager;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 单 Activity + 四页容器（游戏库 / 资讯 / 统计 / 设置）。底部导航常驻，
 * 页面切换使用 Material fade-through / 滑动动效。
 */
public final class MainActivity extends Activity implements Host {

    private static final int TAB_LIBRARY = 0;
    private static final int TAB_NEWS = 1;
    private static final int TAB_STATS = 2;
    private static final int TAB_SETTINGS = 3;

    private static final int REQ_NOTIFICATIONS = 42;
    private static final int REQ_BACKUP = 1001;
    private static final int REQ_TREE = 1004;
    private static final int REQ_RESTORE = 1002;
    private static final int REQ_CSV = 1003;

    private Theme theme;
    private FrameLayout sceneHost;
    private FrameLayout root;
    private SwipePager contentHost;
    private float lastTouchX;
    private float lastTouchY;
    private long lastTouchAt;
    private ImageView revealOverlay;
    private Animator revealAnimator;
    private int revealTarget = -1;
    private NavBar navBar;
    private LibraryPage libraryPage;
    private NewsPage newsPage;
    private StatsPage statsPage;
    private SettingsPage settingsPage;
    private View[] pages;
    private int current = 0;
    private int navInset;
    private int insetTop;
    /** 重建场景前的主题模式，用于新场景里主题滑块从旧选项滑到新选项。 */
    private int pendingThemeModeFrom = -1;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ExecutorService netIo = Executors.newSingleThreadExecutor();
    private boolean scanning;
    private boolean storeChecking;
    private final java.util.concurrent.atomic.AtomicBoolean reloadInFlight = new java.util.concurrent.atomic.AtomicBoolean();
    private final java.util.concurrent.atomic.AtomicBoolean reloadPending = new java.util.concurrent.atomic.AtomicBoolean();
    private volatile boolean destroyed;
    private boolean bootstrapped;
    private boolean skipFirstResumeReload;
    private boolean reloadDelayed;
    private volatile String cachedActivePkg;
    private TextView snackView;
    private String pendingRestoreJson;
    private boolean internalNavigation;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 更新后从后台恢复：旧进程已死，直接重建任务，避免"点图标进不去"。
        // 更新后重启：已经 finish() 并起了新实例，当前这次 onCreate 必须立刻收手，
        // 否则会在正在销毁的 Activity 上继续建场景/装回调（从后台点图标偶发崩溃的源头之一）。
        if (restartAfterUpdate(savedInstanceState)) return;
        installBackHandler();
        theme = Theme.get(this);
        getWindow().setBackgroundDrawable(
                new android.graphics.drawable.ColorDrawable(theme.surface));

        sceneHost = new FrameLayout(this);
        sceneHost.setBackgroundColor(theme.surface);
        setContentView(sceneHost);
        Ui.edgeToEdge(this, theme);

        int tab = 0;
        if (savedInstanceState != null) {
            tab = savedInstanceState.getInt("tab", 0);
        } else {
            tab = getIntent().getIntExtra("icon_tab", 0);
        }
        buildScene(tab, -1, -1, -1, -1, null, 0f, 0f);
        skipFirstResumeReload = true;
        registerActiveReceiver();
        com.dsh.gamedock.track.NewsFetcher.maybeRefresh(this);
        io.execute(() -> com.dsh.gamedock.track.NewsFetcher.refreshForNewGames(MainActivity.this));
    }

    private void registerActiveReceiver() {
        if (activeReceiverOn) return;
        activeReceiver = new android.content.BroadcastReceiver() {
            @Override
            public void onReceive(android.content.Context context, android.content.Intent intent) {
                if (!alive()) return;
                // 查「当前是否还有在记的游戏」要走数据库，放到后台线程。
                io.execute(() -> {
                    String pkg = repo().activePackage();
                    cachedActivePkg = pkg;
                    runOnUiThread(() -> {
                        if (alive() && libraryPage != null) libraryPage.setActive(pkg);
                    });
                });
                // 统计数字（累计/上次）跟着刷新；reloadLibrary 自带去抖。
                reloadLibrary();
            }
        };
        try {
            android.content.IntentFilter filter =
                    new android.content.IntentFilter(com.dsh.gamedock.track.Recorder.ACTION_ACTIVE);
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                registerReceiver(activeReceiver, filter, android.content.Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(activeReceiver, filter);
            }
            activeReceiverOn = true;
        } catch (Throwable ignored) {
        }
    }

    private void unregisterActiveReceiver() {
        if (!activeReceiverOn || activeReceiver == null) return;
        try {
            unregisterReceiver(activeReceiver);
        } catch (Throwable ignored) {
        }
        activeReceiverOn = false;
        activeReceiver = null;
    }

    /**
     * 场景化主题切换：旧场景保持可见，新场景构建完成后用系统 CircularReveal
     * 从点击位置向外揭示，结束后移除旧场景。不截屏、不重建 Activity。
     */
    private void buildScene(int restoreTab, int libraryY, int newsY, int statsY, int settingsY,
                            View oldRoot, float centerX, float centerY) {
        theme = Theme.get(this);
        final NewsPage oldNews = newsPage;
        final StatsPage oldStats = statsPage;
        final int settingsSub = settingsPage != null ? settingsPage.subPage() : -1;
        final FrameLayout scene = new FrameLayout(this);
        Ui.applyWindowBackdrop(scene, theme);
        scene.setVisibility(oldRoot == null ? View.VISIBLE : View.INVISIBLE);
        sceneHost.addView(scene, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root = scene;

        contentHost = new SwipePager(this);
        contentHost.setListener(new SwipePager.Listener() {
            @Override
            public void onPageScrolled(float position) {
                if (navBar != null) navBar.showFraction(position);
            }

            @Override
            public void onPageSettled(int index) {
                if (!alive() || navBar == null || index == current) return;
                current = index;
                navBar.updateSelection(index);
                onPageShown(index);
            }
        });
        scene.addView(contentHost, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        navBar = new NavBar(this, theme,
                new int[]{Icons.of("gamepad"), Icons.of("news"), Icons.of("stats"), Icons.of("settings")},
                new String[]{"游戏库", "资讯", "统计", "设置"}, 0, this::switchTo);
        navBar.attachBackdrop(contentHost);
        FrameLayout.LayoutParams navLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        scene.addView(navBar, navLp);

        libraryPage = new LibraryPage(this, this);
        libraryPage.setHeroEnabled(Prefs.get().heroEnabled());
        libraryPage.setHeroStyle(Prefs.get().heroStyle());
        contentHost.setTouchExclusion(libraryPage.heroView());
        newsPage = new NewsPage(this, theme, "", null);
        statsPage = new StatsPage(this, this);
        settingsPage = new SettingsPage(this, this, pendingThemeModeFrom);
        pendingThemeModeFrom = -1;
        if (settingsSub > 0) settingsPage.setSubPage(settingsSub);
        pages = new View[]{libraryPage, newsPage, statsPage, settingsPage};
        for (View page : pages) {
            contentHost.addView(page, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        int tab = Math.max(0, Math.min(pages.length - 1, restoreTab));
        current = tab;
        contentHost.setCurrent(tab, false);
        navBar.select(tab, false);
        snackView = null;
        internalNavigation = false;

        Ui.listenInsets(scene, (top, bottom) -> {
            navInset = bottom;
            insetTop = top;
            applyNavStyle();
            applyPageInsets();
        });

        bootstrapped = false;
        bootstrap(false);
        if (tab == TAB_NEWS) newsPage.onShown();
        else if (tab == TAB_STATS) statsPage.onShown();
        else if (tab == TAB_SETTINGS) settingsPage.onShown();
        libraryPage.restoreScroll(libraryY);
        newsPage.restoreScroll(newsY);
        statsPage.restoreScroll(statsY);
        settingsPage.restoreScroll(settingsY);

        if (oldRoot == null) {
            Ui.applyWindowBackdrop(sceneHost, theme);
            getWindow().setBackgroundDrawable(
                    new android.graphics.drawable.ColorDrawable(theme.surface));
            return;
        }

        final View previous = oldRoot;
        scene.post(() -> {
            if (!alive() || scene.getParent() == null) return;
            int width = scene.getWidth();
            int height = scene.getHeight();
            if (width <= 0 || height <= 0) {
                scene.postDelayed(() -> revealScene(scene, previous, oldNews, oldStats,
                        centerX, centerY), 16);
                return;
            }
            revealScene(scene, previous, oldNews, oldStats, centerX, centerY);
        });
    }

    private void revealScene(final FrameLayout scene, final View oldRoot,
                             final NewsPage oldNews, final StatsPage oldStats,
                             float centerX, float centerY) {
        if (!alive() || scene.getParent() == null) return;
        int width = scene.getWidth();
        int height = scene.getHeight();
        if (width <= 0 || height <= 0) return;
        float cx = centerX > 0 ? centerX : width / 2f;
        float cy = centerY > 0 ? centerY : height / 2f;
        float maxRadius = (float) Math.hypot(Math.max(cx, width - cx),
                Math.max(cy, height - cy));

        scene.setVisibility(View.VISIBLE);
        // 新场景已经可见：此时让主题分段滑块从旧选项滑到新选项。
        if (settingsPage != null) settingsPage.startThemeSlide();
        Animator reveal = ViewAnimationUtils.createCircularReveal(
                scene, Math.round(cx), Math.round(cy), 0f, maxRadius);
        reveal.setDuration(Motion.duration(600L));
        reveal.setInterpolator(Motion.EMPHASIZED);
        reveal.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (!alive()) return;
                try {
                    sceneHost.removeView(oldRoot);
                } catch (Throwable ignored) {
                }
                if (oldNews != null) oldNews.dispose();
                if (oldStats != null) oldStats.dispose();
                Ui.applyWindowBackdrop(sceneHost, theme);
                getWindow().setBackgroundDrawable(
                        new android.graphics.drawable.ColorDrawable(theme.surface));
            }
        });
        reveal.start();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
            lastTouchX = ev.getX();
            lastTouchY = ev.getY();
            lastTouchAt = SystemClock.uptimeMillis();
        }
        return super.dispatchTouchEvent(ev);
    }

    /** 1500ms 内的触摸点用于主题揭示；没有触摸（如代码触发）则退回给定中心点。 */
    private boolean hasRecentTouch() {
        return SystemClock.uptimeMillis() - lastTouchAt < 1500L;
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("tab", current);
    }

    // ------------------------------------------------------------------
    // 生命周期
    // ------------------------------------------------------------------

    @Override
    protected void onStart() {
        super.onStart();
        if (UsageAccess.has(this) && Prefs.get().autoTrack()) {
            GameWatchService.start(this);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        isResumed = true;
        // 从后台回来时强制把分页吸附到当前页：动画被打断会留下"半页卡住"的偏移。
        if (contentHost != null) {
            contentHost.post(() -> {
                if (contentHost == null) return;
                contentHost.setCurrent(current, false);
            });
        }
        checkStartupUpdate();
        // 通知权限可能刚在系统设置里打开，恢复待发日记提醒排程（放后台避免阻塞主线程）。
        io.execute(() -> com.dsh.gamedock.track.DiaryReminder.reschedulePending(MainActivity.this));
        internalNavigation = false;
        if (libraryPage != null) {
            libraryPage.setUsageGranted(UsageAccess.has(this));
        }
        if (current == TAB_NEWS && newsPage != null) newsPage.onResumeCheck();
        if (current == TAB_SETTINGS && settingsPage != null) settingsPage.refreshState();
        if (UsageAccess.has(this) && Prefs.get().autoTrack() && !GameWatchService.isRunning()) {
            GameWatchService.start(this);
        }
        if (skipFirstResumeReload) {
            skipFirstResumeReload = false;
            return;
        }
        reloadLibrary();
        checkStoreUpdatesInBackground(false);
        refreshStats();
        maybeImportHistory();
    }

    @Override
    protected void onPause() {
        isResumed = false;
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        unregisterActiveReceiver();
        destroyed = true;
        cancelReveal();
        if (newsPage != null) newsPage.dispose();
        if (statsPage != null) statsPage.dispose();
        super.onDestroy();
        io.shutdownNow();
        netIo.shutdownNow();
    }

    private boolean alive() {
        return !destroyed && !isFinishing() && !isDestroyed();
    }

    @Override
    public void onBackPressed() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            handleBack();
        } else {
            super.onBackPressed();
        }
    }

    private void installBackHandler() {
        // 预测性返回已移除：统一走普通返回（详情页由各自 Activity 处理）。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::handleBack);
        }
    }

    private void handleBack() {
        if (current == TAB_LIBRARY && libraryPage.isSearchOpen()) {
            libraryPage.closeSearch();
            return;
        }
        if (current == TAB_SETTINGS && settingsPage.goBack()) {
            return;
        }
        if (current != TAB_LIBRARY) {
            switchTo(TAB_LIBRARY);
            return;
        }
        finishAfterTransition();
    }

    // ------------------------------------------------------------------
    // 页面切换
    // ------------------------------------------------------------------

    private void switchTo(int index) {
        if (index < 0 || index >= pages.length) return;
        if (index != TAB_SETTINGS && settingsPage != null) settingsPage.setFromStats(false);
        if (index == current) {
            scrollCurrentToTop(index);
            onPageShown(index);
            return;
        }
        final View in = pages[index];
        final int motion = Prefs.get().pageMotion();
        current = index;
        if (motion == 0) navBar.updateSelection(index);
        else navBar.select(index, false);
        in.animate().cancel();
        in.setAlpha(1f);
        in.setScaleX(1f);
        in.setScaleY(1f);
        if (motion != 0) {
            // 滑动模式由 Pager 自己用 translationX 摆放页面；
            // 这里再清零会让目标页在动画首帧闪到第 0 页位置（"闪一下设置页"）。
            in.setTranslationX(0f);
            in.setTranslationY(0f);
        }

        if (motion == 3) {
            revealSwitch(index);
        } else if (motion == 1) {
            cancelReveal();
            contentHost.setCurrent(index, false);
            in.setAlpha(0f);
            in.animate().alpha(1f).setDuration(Motion.duration(240))
                    .setInterpolator(Motion.STANDARD).start();
        } else if (motion == 2) {
            cancelReveal();
            contentHost.setCurrent(index, false);
            in.setAlpha(0f);
            in.setScaleX(0.94f);
            in.setScaleY(0.94f);
            in.setTranslationY(0f);
            in.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(Motion.duration(280)).setInterpolator(Motion.EMPHASIZED).start();
        } else {
            // 滑动：交给 pager，沿着页面方向滑过去。
            contentHost.setCurrent(index, true);
        }
        onPageShown(index);
    }

    /** 二次点击当前底栏 Tab 时平滑回顶。 */
    private void scrollCurrentToTop(int index) {
        if (index == TAB_LIBRARY && libraryPage != null) libraryPage.scrollToTop();
        else if (index == TAB_NEWS && newsPage != null) newsPage.scrollToTop();
        else if (index == TAB_STATS && statsPage != null) statsPage.scrollToTop();
        else if (index == TAB_SETTINGS && settingsPage != null) settingsPage.scrollToTop();
    }

    /** 底栏点击时的圆形扩散：目标页快照从点击处铺开，结束后切换到目标页。 */
    private void revealSwitch(final int index) {
        final View target = pages[index];
        cancelReveal();
        int width = target.getWidth();
        int height = target.getHeight();
        if (width <= 0 || height <= 0) {
            contentHost.setCurrent(index, false);
            return;
        }
        Bitmap bitmap;
        try {
            bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            target.draw(new Canvas(bitmap));
        } catch (Throwable t) {
            bitmap = null;
        }
        if (bitmap == null) {
            contentHost.setCurrent(index, false);
            return;
        }
        final Bitmap frame = bitmap;
        final ImageView overlay = new ImageView(this);
        overlay.setImageBitmap(frame);
        overlay.setScaleType(ImageView.ScaleType.FIT_XY);
        root.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        navBar.bringToFront();
        revealOverlay = overlay;
        revealTarget = index;

        float cx = hasRecentTouch() ? lastTouchX : width / 2f;
        float cy = hasRecentTouch() ? lastTouchY : height / 2f;
        cx = Math.max(0, Math.min(width, cx));
        cy = Math.max(0, Math.min(height, cy));
        float maxRadius = (float) Math.hypot(Math.max(cx, width - cx), Math.max(cy, height - cy));
        overlay.setVisibility(View.INVISIBLE);
        Animator animator = ViewAnimationUtils.createCircularReveal(overlay,
                Math.round(cx), Math.round(cy), 0f, maxRadius);
        animator.setDuration(Motion.duration(320L));
        animator.setInterpolator(Motion.EMPHASIZED);
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationStart(Animator animation) {
                overlay.setVisibility(View.VISIBLE);
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (!alive()) {
                    cancelReveal();
                    return;
                }
                revealTarget = -1;
                contentHost.setCurrent(index, false);
                cancelReveal();
            }
        });
        revealAnimator = animator;
        animator.start();
    }

    private void cancelReveal() {
        if (revealAnimator != null) {
            revealAnimator.removeAllListeners();
            revealAnimator.cancel();
            revealAnimator = null;
        }
        if (revealTarget >= 0) {
            // 扩散被打断时也必须把分页定格到目标页，否则下一次切页会露出旧的设置页。
            int target = revealTarget;
            revealTarget = -1;
            if (!destroyed && contentHost != null) contentHost.setCurrent(target, false);
        }
        if (revealOverlay != null) {
            root.removeView(revealOverlay);
            android.graphics.drawable.Drawable d = revealOverlay.getDrawable();
            revealOverlay.setImageDrawable(null);
            if (d instanceof android.graphics.drawable.BitmapDrawable) {
                Bitmap bmp = ((android.graphics.drawable.BitmapDrawable) d).getBitmap();
                if (bmp != null && !bmp.isRecycled()) bmp.recycle();
            }
            revealOverlay = null;
        }
    }

    /** 底栏样式：整宽贴底 / 悬浮圆角卡片（外观里的开关），高度与圆角可调。 */
    private void applyNavStyle() {
        if (navBar == null) return;
        boolean floating = Prefs.get().floatingNav();
        int topPad = Prefs.get().navTopPadDp();
        int bottomGap = Prefs.get().navBottomGapDp();
        int sideMargin = Prefs.get().navSideMarginDp();
        int radiusDp = Prefs.get().navRadiusDp();
        if (navBar.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) navBar.getLayoutParams();
            int side = floating ? Ui.dp(this, sideMargin) : 0;
            lp.leftMargin = side;
            lp.rightMargin = side;
            lp.bottomMargin = floating ? navInset + Ui.dp(this, bottomGap) : 0;
            navBar.setLayoutParams(lp);
        }
        navBar.setFloating(floating);
        navBar.setPadding(Ui.dp(this, 8), Ui.dp(this, topPad), Ui.dp(this, 8),
                Ui.dp(this, 8) + (floating ? 0 : navInset));
        navBar.setMetrics(topPad, sideMargin, radiusDp);
    }

    /** 页面底部留白跟随底栏高度（悬浮时 高度 + 10dp 间距）。 */
    private void applyPageInsets() {
        if (pages == null) return;
        boolean floating = Prefs.get().floatingNav();
        int navHeight = Ui.dp(this, navBar.barHeightDp()
                + (floating ? Prefs.get().navBottomGapDp() : 0));
        int bottomPad = navInset + navHeight + Ui.dp(this, 16);
        for (View page : pages) {
            if (page == libraryPage) libraryPage.setInsets(insetTop, bottomPad);
            else if (page == newsPage) newsPage.setInsets(insetTop, bottomPad);
            else if (page == statsPage) statsPage.setInsets(insetTop, bottomPad);
            else if (page == settingsPage) settingsPage.setInsets(insetTop, bottomPad);
        }
    }

    @Override
    public void setFloatingNav(boolean enabled) {
        Prefs.get().setFloatingNav(enabled);
        applyNavStyle();
        applyPageInsets();
        if (navBar != null) navBar.bringToFront();
    }

    @Override
    public void openRecordSettings() {
        if (!alive()) return;
        switchTo(TAB_SETTINGS);
        settingsPage.setSubPage(0);
        settingsPage.setFromStats(true);
    }

    @Override
    public void openStats() {
        if (!alive()) return;
        settingsPage.setFromStats(false);
        switchTo(TAB_STATS);
    }

    @Override
    public void refreshNavStyle() {
        applyNavStyle();
        applyPageInsets();
    }

    /** 数据写入或对照开关变更后：清掉统计页缓存，若正停留在统计页则立即重查。 */
    @Override
    public void refreshStats() {
        if (statsPage == null) return;
        statsPage.invalidateData();
        if (current == TAB_STATS) statsPage.onShown();
    }

    private void onPageShown(int index) {
        if (index == TAB_NEWS) {
            if (newsPage != null) newsPage.onShown();
        } else if (index == TAB_STATS) {
            statsPage.onShown();
        } else if (index == TAB_SETTINGS) {
            settingsPage.onShown();
        } else {
            libraryPage.setUsageGranted(UsageAccess.has(this));
            io.execute(() -> {
                String active = repo().activePackage();
                cachedActivePkg = active;
                runOnUiThread(() -> {
                    if (alive() && libraryPage != null) libraryPage.setActive(active);
                });
            });
        }
    }

    // ------------------------------------------------------------------
    // 数据
    // ------------------------------------------------------------------

    private void bootstrap(boolean forceScan) {
        if (destroyed) return;
        if (bootstrapped) {
            if (forceScan) requestScan();
            return;
        }
        bootstrapped = true;
        lastReloadAt = SystemClock.uptimeMillis();
        libraryPage.setScanning(true);
        libraryPage.setUsageGranted(UsageAccess.has(this));
        io.execute(() -> {
            LibraryRepository repository = repo();
            if (com.dsh.gamedock.core.Features.UPDATES) {
                UpdateCenter.checkInstalled(MainActivity.this);
            }
            java.util.Map<String, Long> totals = repository.playTotals();
            List<Game> games = repository.visibleGames(Prefs.get().sortMode(), totals);
            boolean needScan = forceScan || games.isEmpty()
                    || System.currentTimeMillis() - Prefs.get().lastScan() > 12 * 3600_000L;
            if (needScan) {
                ScanReport report;
                try {
                    report = new GameScanner(MainActivity.this).scan();
                    repository.applyScan(report);
                } catch (Throwable ignored) {
                }
                totals = repository.playTotals();
                games = repository.visibleGames(Prefs.get().sortMode(), totals);
            }
            boolean needHistory = UsageAccess.has(MainActivity.this) && Prefs.get().lastSync() == 0;
            if (needHistory) {
                try {
                    HistorySyncer.sync(MainActivity.this, 30);
                } catch (Throwable ignored) {
                }
                totals = repository.playTotals();
                games = repository.visibleGames(Prefs.get().sortMode(), totals);
            }
            final List<Game> result = games;
            // 场景重建（切主题）也走这里；不带上累计时长，卡片上的「累计 …」就会消失到下次 reload。
            final java.util.Map<String, Long> finalTotals = totals;
            final List<GameStat> top = repository.topPlayed(3, finalTotals);
            final String active = repository.activePackage();
            cachedActivePkg = active;
            final int installedUpdates = com.dsh.gamedock.core.Features.UPDATES
                    ? repository.pendingUpdates() : 0;
            final int storeUpdates = com.dsh.gamedock.core.Features.UPDATES
                    ? repository.storeUpdateCount() : 0;
            Shortcuts.update(MainActivity.this);
            com.dsh.gamedock.widget.GameDockWidget.update(MainActivity.this);
            prefetchIcons(games);
            runOnUiThread(() -> {
                if (!alive()) return;
                libraryPage.setPlayTotals(finalTotals);
                libraryPage.setGames(result);
                libraryPage.setTopGames(top);
                libraryPage.setScanning(false);
                libraryPage.setUsageGranted(UsageAccess.has(MainActivity.this));
                libraryPage.setActive(active);
                libraryPage.setUpdateInfo(installedUpdates, storeUpdates);
                statsPage.onShown();
                checkStoreUpdatesInBackground(false);
                if (needHistory) snack("已从系统记录导入历史游戏时长");
            });
        });
    }

    private void maybeImportHistory() {
        if (!UsageAccess.has(this)) return;
        if (Prefs.get().lastSync() != 0) return;
        io.execute(() -> {
            try {
                HistorySyncer.sync(this, 30);
            } catch (Throwable ignored) {
            }
            runOnUiThread(() -> {
                reloadLibrary();
                refreshStats();
            });
        });
    }

    public void setHeroStyle(int style) {
        Prefs.get().setHeroStyle(style);
        if (libraryPage != null) libraryPage.setHeroStyle(style);
    }

    @Override
    public void setHeroEnabled(boolean enabled) {
        Prefs.get().setHeroEnabled(enabled);
        if (libraryPage != null) libraryPage.setHeroEnabled(enabled);
    }

    @Override
    public void requestScan() {
        if (!alive() || scanning) return;
        scanning = true;
        libraryPage.resetFilterForScan();
        libraryPage.setScanning(true);
        io.execute(() -> {
            ScanReport report = null;
            try {
                report = new GameScanner(MainActivity.this).scan();
                repo().applyScan(report);
                if (UsageAccess.has(MainActivity.this)) {
                    // 新识别到的游戏补一次历史，已有记录会按主键去重。
                    try {
                        HistorySyncer.sync(MainActivity.this, 30);
                    } catch (Throwable ignored) {
                    }
                }
                com.dsh.gamedock.track.NewsFetcher.refreshForNewGames(MainActivity.this);
            } catch (Throwable ignored) {
            }
            final ScanReport result = report;
            runOnUiThread(() -> {
                if (!alive()) return;
                scanning = false;
                libraryPage.setScanning(false);
                reloadLibrary();
                checkStoreUpdatesInBackground(false);
                refreshStats();
                if (result != null) {
                    snack(result.error != null ? "扫描遇到问题：" + result.error
                            : "扫描完成，识别到 " + result.games.size() + " 款游戏");
                } else {
                    snack("扫描失败");
                }
            });
        });
    }

    private long lastReloadAt;
    /** 记录服务发出的「游玩状态变化」广播：结束时立刻把「正在游玩」撤掉，不必等重载。 */
    private android.content.BroadcastReceiver activeReceiver;
    /** 后台预热当前卡片尺寸的图标；开启图标取色时顺带预热 96dp 取色用的位图。 */
    private void prefetchIcons(List<Game> games) {
        if (games == null || games.isEmpty()) return;
        java.util.ArrayList<String> pkgs = new java.util.ArrayList<>(games.size());
        for (Game g : games) {
            if (g != null && g.pkg != null) pkgs.add(g.pkg);
        }
        if (pkgs.isEmpty()) return;
        int style = Prefs.get().cardStyle();
        int cardSize = Ui.dp(this, style == com.dsh.gamedock.ui.widget.GameCard.STYLE_COMPACT ? 42 : 50);
        int tint = Prefs.get().cardTint();
        if (tint == 0 || tint == 3) {
            com.dsh.gamedock.util.AppIcons.prefetch(this, pkgs, cardSize, Ui.dp(this, 96));
        } else {
            com.dsh.gamedock.util.AppIcons.prefetch(this, pkgs, cardSize);
        }
    }

    private boolean activeReceiverOn;

    @Override
    public void reloadLibrary() {
        if (!alive()) return;
        // 短时间内连续触发合并成一次，避免重复数据库查询与图标读取。
        long nowMs = android.os.SystemClock.uptimeMillis();
        long since = nowMs - lastReloadAt;
        if (since < 700L) {
            // 不要直接丢弃：稍后补一次，同时避免多次叠加 postDelayed。
            if (!reloadDelayed && root != null) {
                reloadDelayed = true;
                root.postDelayed(() -> {
                    reloadDelayed = false;
                    if (alive()) reloadLibrary();
                }, 700L - since + 16L);
            }
            return;
        }
        lastReloadAt = nowMs;
        // 同一时刻只跑一次；期间的新请求合并成结束后再跑一次。
        if (!reloadInFlight.compareAndSet(false, true)) {
            reloadPending.set(true);
            return;
        }
        io.execute(() -> {
            try {
                if (com.dsh.gamedock.core.Features.UPDATES) {
                    UpdateCenter.checkInstalled(this);
                }
                if (!alive()) return;
                // 先查累计时长，排序和头版都复用它，避免同一张表被聚合三次。
                java.util.Map<String, Long> totals = repo().playTotals();
                List<Game> games = repo().visibleGames(Prefs.get().sortMode(), totals);
                Shortcuts.update(this);
                com.dsh.gamedock.widget.GameDockWidget.update(this);
                String active = repo().activePackage();
                cachedActivePkg = active;
                int installedUpdates = com.dsh.gamedock.core.Features.UPDATES
                        ? repo().pendingUpdates() : 0;
                int storeUpdates = com.dsh.gamedock.core.Features.UPDATES
                        ? repo().storeUpdateCount() : 0;
                final java.util.List<com.dsh.gamedock.core.GameStat> top = repo().topPlayed(3, totals);
                // 图标解码放在后台：第一帧不再逐款读 PackageManager。
                prefetchIcons(games);
                runOnUiThread(() -> {
                    if (!alive()) return;
                    libraryPage.setPlayTotals(totals);
                    libraryPage.setGames(games);
                    libraryPage.setTopGames(top);
                    libraryPage.setActive(active);
                    libraryPage.setUpdateInfo(installedUpdates, storeUpdates);
                    GameWatchService.refresh(this);
                });
            } finally {
                reloadInFlight.set(false);
                if (reloadPending.compareAndSet(true, false) && alive()) reloadLibrary();
            }
        });
    }

    @Override
    public void launchGame(Game game) {
        // 游戏已经在运行（记录服务正在计时）：直接切回，不重新拉起（否则会杀掉重开）。
        String running = com.dsh.gamedock.track.Recorder.currentActivePackage();
        if (running == null) running = cachedActivePkg;
        if (running != null && running.equals(game.pkg)) {
            snack("游戏正在运行，已为你切回");
            moveTaskToBack(true);
            return;
        }
        Intent intent = repo().launchIntent(game.pkg);
        if (intent == null) {
            snack("这个应用没有可启动的入口");
            return;
        }
        // 后台启动别的应用会被系统拦成"请求打开游戏页"的弹窗（需每次确认）。
        // 先把本页拉回前台再启动，让 startActivity 发生在可见的 Activity 里。
        if (!isResumed || !hasWindowFocus()) {
            try {
                startActivity(new Intent(this, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                                | Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Throwable ignored) {
            }
            root.postDelayed(() -> startGameIntent(intent), 220);
            return;
        }
        startGameIntent(intent);
    }

    private boolean isResumed;

    /** 版本号变化且带着旧状态恢复时，清掉任务栈重开一次。 */
    /** @return true 表示已经安排重启，调用方应立即 return。 */
    private boolean restartAfterUpdate(Bundle savedInstanceState) {
        try {
            android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            long current = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? pi.getLongVersionCode() : pi.versionCode;
            long last = com.dsh.gamedock.data.Prefs.get().lastVersionCode();
            com.dsh.gamedock.data.Prefs.get().setLastVersionCode(current);
            if (savedInstanceState == null) return false;
            if (last < 0 || last == current) return false;
            android.content.Intent intent = new android.content.Intent(this, MainActivity.class)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                            | android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK);
            finish();
            startActivity(intent);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 启动静默检测 GitHub 更新：每天最多一次，有新版才弹窗。 */
    private void checkStartupUpdate() {
        final Prefs prefs = Prefs.get();
        long now = System.currentTimeMillis();
        if (now - prefs.lastGithubCheck() < 24 * 60 * 60_000L) return;
        prefs.setLastGithubCheck(now);
        com.dsh.gamedock.core.GithubUpdates.check(getApplicationContext(), (release, error) -> {
            if (release == null || isFinishing()) return;
            String body = com.dsh.gamedock.ui.page.SettingsPage.summarize(release.body);
            new com.dsh.gamedock.ui.widget.M3Dialog(this, theme,
                    "有新版 " + release.version, body,
                    "稍后", "去下载", theme.primary,
                    () -> com.dsh.gamedock.core.GithubUpdates.openRelease(this, release.url))
                    .show();
        });
    }

    private void startGameIntent(Intent intent) {
        try {
            startActivity(intent);
        } catch (Throwable t) {
            snack("启动失败：" + t.getClass().getSimpleName());
        }
    }

    @Override
    public void openDetail(Game game) {
        internalNavigation = true;
        startActivity(new Intent(this, DetailActivity.class)
                .putExtra(DetailActivity.EXTRA_PKG, game.pkg));
        // 详情页自己用 Motion.duration 做进入/退出动画，这里只关掉系统默认转场。
        overridePendingTransition(0, 0);
    }

    @Override
    public void requestUsageAccess() {
        try {
            startActivity(UsageAccess.openSettings(this));
        } catch (Throwable t) {
            snack("无法打开系统设置");
        }
    }

    @Override
    public void requestNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS);
        } else {
            try {
                startActivity(UsageAccess.appNotificationSettings(this));
            } catch (Throwable t) {
                snack("无法打开通知设置");
            }
        }
    }

    @Override
    public void grantBatteryExemption() {
        try {
            startActivity(UsageAccess.batterySettings(this));
        } catch (Throwable t) {
            snack("无法打开电池设置");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        if (requestCode == REQ_TREE) {
            try {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (Throwable ignored) {
            }
            Prefs.get().setBackupTree(uri.toString());
            Prefs.get().setBackupError("");
            AutoBackup.schedule(this);
            settingsPage.refreshState();
            snack("已选择备份位置");
            return;
        }
        if (requestCode == REQ_BACKUP) {
            io.execute(() -> {
                String json = repo().exportJson();
                boolean ok = json != null && writeText(uri, json);
                runOnUiThread(() -> snack(ok ? "备份已保存" : "备份写入失败"));
            });
        } else if (requestCode == REQ_CSV) {
            io.execute(() -> {
                String csv = repo().exportCsv();
                boolean ok = csv != null && writeText(uri, csv);
                runOnUiThread(() -> snack(ok ? "CSV 已导出" : "CSV 写入失败"));
            });
        } else if (requestCode == REQ_RESTORE) {
            io.execute(() -> {
                String json = readText(uri);
                if (json == null || json.isEmpty()) {
                    runOnUiThread(() -> snack("无法读取备份文件"));
                    return;
                }
                pendingRestoreJson = json;
                runOnUiThread(() -> new M3Dialog(this, theme, "恢复数据？",
                        "将用备份覆盖本机游戏库、游玩记录、游戏日记、启动记录与更新历史；此操作无法撤销。",
                        "取消", "恢复", theme.error, this::applyRestore).show());
            });
        }
    }

    private void applyRestore() {
        final String json = pendingRestoreJson;
        if (json == null) return;
        io.execute(() -> {
            int count;
            try {
                com.dsh.gamedock.track.DiaryReminder.cancelAll(this);
                count = repo().importJson(json);
            } catch (Throwable t) {
                count = -1;
            }
            final int restored = count;
            runOnUiThread(() -> {
                pendingRestoreJson = null;
                if (restored < 0) {
                    snack("恢复失败：文件格式不正确");
                    return;
                }
                snack("已恢复 " + restored + " 款游戏");
                reloadLibrary();
                refreshStats();
                settingsPage.refreshState();
            });
        });
    }

    private boolean writeText(Uri uri, String text) {
        try (java.io.OutputStream out = getContentResolver().openOutputStream(uri, "w")) {
            if (out == null) return false;
            out.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            out.flush();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private String readText(Uri uri) {
        try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) return null;
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
            return out.toString(java.nio.charset.StandardCharsets.UTF_8.name());
        } catch (Throwable t) {
            return null;
        }
    }

    private static String stamp() {
        return new java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.CHINA)
                .format(new java.util.Date());
    }

    @Override
    public void backupData() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json")
                .putExtra(Intent.EXTRA_TITLE, "gamedock-backup-" + stamp() + ".json");
        try {
            startActivityForResult(intent, REQ_BACKUP);
        } catch (Throwable t) {
            snack("无法打开文件选择器");
        }
    }

    @Override
    public void chooseBackupFolder() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQ_TREE);
        } catch (Throwable t) {
            snack("无法打开文件选择器");
        }
    }

    @Override
    public void backupNow() {
        if (!AutoBackup.hasFolder(this)) {
            snack("请先选择备份位置");
            chooseBackupFolder();
            return;
        }
        io.execute(() -> {
            boolean ok = AutoBackup.runNow(this);
            runOnUiThread(() -> {
                snack(ok ? "备份完成" : "备份失败，请检查目录权限");
                settingsPage.refreshState();
            });
        });
    }

    @Override
    public void setAutoBackupMode(int mode) {
        Prefs.get().setAutoBackupMode(mode);
        AutoBackup.schedule(this);
        settingsPage.refreshState();
        if (mode > 0 && !AutoBackup.hasFolder(this)) {
            snack("请选择备份位置以启用自动备份");
        }
    }

    @Override
    public void openReport() {
        com.dsh.gamedock.ui.ReportSheet.show(this, theme);
    }

    @Override
    public void restoreData() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json");
        try {
            startActivityForResult(intent, REQ_RESTORE);
        } catch (Throwable t) {
            snack("无法打开文件选择器");
        }
    }

    @Override
    public void exportCsv() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/csv")
                .putExtra(Intent.EXTRA_TITLE, "gamedock-sessions-" + stamp() + ".csv");
        try {
            startActivityForResult(intent, REQ_CSV);
        } catch (Throwable t) {
            snack("无法打开文件选择器");
        }
    }

    @Override
    public void openDataHealth() {
        DataHealthSheet.show(this, theme, this);
    }

    @Override
    public void openChangelog() {
        ChangelogSheet.show(this, theme);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_NOTIFICATIONS && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            snack("通知权限已开启");
        }
        settingsPage.refreshState();
    }

    @Override
    public void switchIconColor(boolean monet, int colorIndex, float centerX, float centerY) {
        // 图标已固定为应用主图，不再随配色变化；这里只切换界面配色（选中「柔光玻璃」独立色彩时自动启用柔光材质）。
        Prefs.get().setDynamicColor(monet);
        Prefs.get().setColorSeed(colorIndex);
        Prefs.get().setLiquidGlass(!monet && com.dsh.gamedock.ui.theme.ThemeColor.of(colorIndex).isGlass());
        Theme.invalidate();
        onThemeChanged();
    }

    @Override
    public void onThemeChanged() {
        if (hasRecentTouch()) {
            onThemeChangedAt(lastTouchX, lastTouchY);
            return;
        }
        float cx = root != null ? root.getWidth() / 2f : 0f;
        float cy = root != null ? root.getHeight() / 2f : 0f;
        onThemeChangedAt(cx, cy);
    }

    private void onThemeChangedAt(float centerX, float centerY) {
        final Theme previous = theme;
        Theme.invalidate();
        final Theme next = Theme.get(this);
        if (previous != null && previous.sameScheme(next)) {
            // 同色切换：配色完全一致（跟随系统 ↔ 当前系统模式等），
            // 重建场景 + 整屏揭示只会让界面无意义地闪一下，这里直接跳过，
            // 只把主题对象换成新的，并同步设置页的选中滑块。
            theme = next;
            if (settingsPage != null) settingsPage.refreshState();
            return;
        }
        final int tab = current;
        final int libraryY = libraryPage.scrollY();
        final int newsY = newsPage != null ? newsPage.scrollY() : 0;
        final int statsY = statsPage.scrollY();
        final int settingsY = settingsPage.scrollY();
        final int oldThemeMode = settingsPage != null
                ? settingsPage.consumeThemeModeFrom() : -1;
        final View oldRoot = root;
        pendingThemeModeFrom = oldThemeMode;
        buildScene(tab, libraryY, newsY, statsY, settingsY, oldRoot, centerX, centerY);
    }

    @Override
    protected void onStop() {
        super.onStop();
        // 主题/图标在用户真正离开页面后更新；重建配置时保持旧 alias，避免收掉当前任务。
        if (!isChangingConfigurations() && !internalNavigation) {
            try {
                AppIcons.apply(this, Prefs.get().dynamicColor()
                        && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S, Prefs.get().colorSeed());
            } catch (Throwable ignored) {
                // 桌面不支持时不影响应用；下次离开会再尝试。
            }
        }
    }

    @Override
    public void simulateStoreUpdate() {
        if (!alive()) return;
        com.dsh.gamedock.core.Game game = StoreUpdateChecker.simulate(this);
        if (game == null) {
            snack("没有可用于演示的游戏");
            return;
        }
        snack("已模拟 " + game.title + " 的商店新版");
        reloadLibrary();
        settingsPage.refreshState();
        openStoreUpdates();
    }

    @Override
    public void checkUpdates() {
        if (!com.dsh.gamedock.core.Features.UPDATES) return;
        if (!alive()) return;
        snack("正在检查已安装版本与商店…");
        netIo.execute(() -> {
            int changes = UpdateCenter.checkInstalled(this, true);
            int available = StoreUpdateChecker.check(this, true);
            int installed = repo().pendingUpdates();
            int store = repo().storeUpdateCount();
            runOnUiThread(() -> {
                if (!alive()) return;
                libraryPage.setUpdateInfo(installed, store);
                settingsPage.refreshState();
                if (available > 0) {
                    snack("发现 " + available + " 款游戏可更新");
                    openStoreUpdates();
                } else if (changes > 0) {
                    snack("发现 " + changes + " 款游戏版本变化");
                    openUpdates();
                } else {
                    snack("未发现可更新版本");
                }
                reloadLibrary();
            });
        });
    }

    private void checkStoreUpdatesInBackground(boolean force) {
        if (!com.dsh.gamedock.core.Features.UPDATES) return;
        if (!alive() || !Prefs.get().storeCheck() || storeChecking) return;
        storeChecking = true;
        netIo.execute(() -> {
            int found;
            try {
                found = StoreUpdateChecker.check(this, force);
            } catch (Throwable t) {
                found = 0;
            }
            int store = repo().storeUpdateCount();
            int installed = repo().pendingUpdates();
            final int finalFound = found;
            runOnUiThread(() -> {
                if (!alive()) return;
                storeChecking = false;
                libraryPage.setUpdateInfo(installed, store);
                if (current == TAB_SETTINGS) settingsPage.refreshState();
                if (finalFound > 0) reloadLibrary();
            });
        });
    }

    @Override
    public void openStoreUpdates() {
        if (!com.dsh.gamedock.core.Features.UPDATES) return;
        StoreUpdatesSheet.show(this, theme, this);
    }

    @Override
    public void openUpdates() {
        UpdatesSheet.show(this, theme, this);
    }

    @Override
    public void simulateUpdate() {
        if (!alive()) return;
        UpdateEvent event = UpdateCenter.simulate(this);
        if (event == null) {
            snack("没有可用于演示的游戏");
            return;
        }
        String name = event.game != null ? event.game.title : event.pkg;
        snack("已模拟 " + name + " 的更新提示");
        reloadLibrary();
        settingsPage.refreshState();
    }

    @Override
    public void syncHistory() {
        snack("正在导入历史记录…");
        io.execute(() -> {
            int inserted;
            try {
                inserted = HistorySyncer.sync(this, 30);
            } catch (Throwable t) {
                inserted = -1;
            }
            final int count = inserted;
            runOnUiThread(() -> {
                snack(count < 0 ? "导入失败，请检查使用情况访问权限"
                        : "历史导入完成，补充 " + count + " 段游玩记录");
                reloadLibrary();
                refreshStats();
            });
        });
    }

    @Override
    public void clearStats() {
        io.execute(() -> {
            com.dsh.gamedock.track.DiaryReminder.cancelAll(this);
            repo().clearStats();
            runOnUiThread(() -> {
                snack("统计数据已清除");
                reloadLibrary();
                refreshStats();
                settingsPage.afterClear();
            });
        });
    }

    @Override
    public void openAddGames() {
        AddGamesSheet.show(this, theme, this);
    }

    @Override
    public void openHiddenGames() {
        HiddenSheet.show(this, theme, this);
    }

    @Override
    public void openDiagnostics() {
        DiagnosticsSheet.show(this, theme, this);
    }

    @Override
    public void openSysProc() {
        SysProcActivity.open(this);
    }

    @Override
    public void openNews() {
        if (!alive()) return;
        switchTo(TAB_NEWS);
    }

    @Override
    public boolean usageGranted() {
        return UsageAccess.has(this);
    }

    @Override
    public Theme theme() {
        return theme;
    }

    @Override
    public LibraryRepository repo() {
        return LibraryRepository.get(this);
    }

    // ------------------------------------------------------------------
    // 反馈
    // ------------------------------------------------------------------

    @Override
    public void snack(String message) {
        if (destroyed) return;
        if (snackView != null) {
            root.removeView(snackView);
            snackView = null;
        }
        TextView view = Ui.text(this, message, 13f, theme.inverseOnSurface, Typeface.NORMAL);
        view.setBackground(Ui.rounded(this, theme.inverseSurface, 12));
        view.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 12));
        view.setElevation(Ui.dp(this, 6));
        view.setAlpha(0f);
        view.setTranslationY(Ui.dp(this, 16));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        int navLift = navBar != null
                ? navBar.barHeightDp() + (Prefs.get().floatingNav() ? Prefs.get().navBottomGapDp() : 0)
                : 80;
        lp.bottomMargin = Ui.dp(this, navLift + 16) + navInset;
        lp.leftMargin = Ui.dp(this, 24);
        lp.rightMargin = Ui.dp(this, 24);
        snackView = view;
        root.addView(view, lp);
        view.animate().alpha(1f).translationY(0f).setDuration(Motion.duration(200))
                .setInterpolator(Motion.EMPHASIZED).start();
        view.postDelayed(() -> {
            if (snackView == view) {
                view.animate().alpha(0f).translationY(Ui.dp(this, 10)).setDuration(Motion.duration(180))
                        .withEndAction(() -> {
                            if (snackView == view) {
                                root.removeView(view);
                                snackView = null;
                            }
                        }).start();
            }
        }, 3200L);
    }
}
