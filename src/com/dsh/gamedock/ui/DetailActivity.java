package com.dsh.gamedock.ui;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.dsh.gamedock.R;
import com.dsh.gamedock.core.Game;
import com.dsh.gamedock.core.GameDetail;
import com.dsh.gamedock.core.SessionRow;
import com.dsh.gamedock.core.TimeText;
import com.dsh.gamedock.core.UpdateEvent;
import com.dsh.gamedock.data.LibraryRepository;
import com.dsh.gamedock.data.Prefs;
import com.dsh.gamedock.data.Screenshots;
import com.dsh.gamedock.scan.GameScanner;
import com.dsh.gamedock.scan.ScanReport;
import com.dsh.gamedock.track.GameWatchService;
import com.dsh.gamedock.track.UpdateCenter;
import com.dsh.gamedock.track.UsageAccess;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.ui.widget.BarChart;
import com.dsh.gamedock.ui.widget.M3Button;
import com.dsh.gamedock.ui.widget.M3Dialog;
import com.dsh.gamedock.ui.widget.ListRow;
import com.dsh.gamedock.ui.widget.Sheet;
import com.dsh.gamedock.util.ShotThumbs;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 游戏详情：启动、总览、最近 7 天曲线、最近游玩与识别信息。 */
public final class DetailActivity extends Activity {

    public static final String EXTRA_PKG = "pkg";
    /** 请求相册权限（详情页截图卡入口）。 */
    private static final int REQ_SCREENSHOTS = 3001;
    /** 游戏截图列表页返回：有删除就刷新详情页（删光后截图卡消失）。 */
    private static final int REQ_SCREENS_LIST = 3002;

    private Theme theme;
    private String pkg;
    private FrameLayout topBar;
    private TextView titleBar;
    private LinearLayout content;
    private ScrollView scroll;
    private android.animation.ValueAnimator skeletonAnim;
    private boolean renderedOnce;
    private int topInset;
    private int bottomInset;
    private GameDetail detail;
    private java.util.List<Game> siblings = new java.util.ArrayList<>();
    private java.util.List<com.dsh.gamedock.track.NewsDigest.Group> newsGroups = new java.util.ArrayList<>();
    private String activePkg;
    private UpdateEvent latestUpdate;
    private boolean switching;
    /** 从截图查看/列表页返回时跳过 onResume 的整页重载，避免页面跳动。 */
    private boolean skipNextResume;
    private boolean refreshOnResume;

    /** 以指定包名打开详情（同游戏切换服务器时复用）。 */
    public static void open(android.content.Context context, String pkg) {
        android.content.Intent intent = new android.content.Intent(context, DetailActivity.class)
                .putExtra(EXTRA_PKG, pkg);
        if (!(context instanceof Activity)) {
            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        context.startActivity(intent);
        if (context instanceof Activity) {
            ((Activity) context).overridePendingTransition(0, 0);
        }
    }

    private View sceneRoot;
    private android.widget.FrameLayout windowRoot;
    private View surfaceLayer;
    private boolean closing;
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        theme = Theme.get(this);
        pkg = getIntent().getStringExtra(EXTRA_PKG);
        if (pkg == null) {
            finish();
            return;
        }

        android.widget.FrameLayout windowRoot = new android.widget.FrameLayout(this);
        android.widget.FrameLayout shell = new android.widget.FrameLayout(this);
        final android.view.View surface = new android.view.View(this);
        Ui.applyWindowBackdrop(surface, theme);
        shell.addView(surface, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        shell.addView(root, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        windowRoot.addView(shell, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(windowRoot);
        this.windowRoot = windowRoot;
        this.surfaceLayer = surface;
        Ui.edgeToEdge(this, theme);
        // 入场：窗口底色从第一帧就是不透明的（不透视游戏库），只让内容原位淡入（不做位移，避免打开时上跳），
        // 这样打开过程中不会出现"详情页和背景叠在一起"的重影。
        sceneRoot = shell;

        topBar = new FrameLayout(this);
        Ui.applyHeaderSurface(topBar, theme);
        root.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 56)));

        View back = Ui.iconButton(this, theme, Icons.of("back"), 22, theme.onSurface,
                v -> finish());
        FrameLayout.LayoutParams backLp = new FrameLayout.LayoutParams(
                Ui.dp(this, 44), Ui.dp(this, 44), Gravity.START | Gravity.CENTER_VERTICAL);
        backLp.leftMargin = Ui.dp(this, 8);
        back.setContentDescription("返回");
        topBar.addView(back, backLp);

        titleBar = Ui.text(this, "游戏详情", 18f, theme.onSurface, Typeface.BOLD);
        titleBar.setSingleLine(true);
        titleBar.setEllipsize(android.text.TextUtils.TruncateAt.END);
        // 首屏已有头部大标题，顶栏标题在滚过头部后再渐显，避免上下连着重复显示同一游戏名。
        titleBar.setAlpha(0f);
        titleBar.setTranslationY(Ui.dpF(this, 6));
        FrameLayout.LayoutParams titleLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.START | Gravity.CENTER_VERTICAL);
        titleLp.leftMargin = Ui.dp(this, 60);
        titleLp.rightMargin = Ui.dp(this, 60);
        topBar.addView(titleBar, titleLp);

        View more = Ui.iconButton(this, theme, Icons.of("more"), 22, theme.onSurfaceVariant,
                v -> showMore());
        FrameLayout.LayoutParams moreLp = new FrameLayout.LayoutParams(
                Ui.dp(this, 44), Ui.dp(this, 44), Gravity.END | Gravity.CENTER_VERTICAL);
        moreLp.rightMargin = Ui.dp(this, 8);
        more.setContentDescription("更多操作");
        topBar.addView(more, moreLp);

        scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOnScrollChangeListener((v, sx, sy, osx, osy) -> updateTopBarForScroll(sy));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        content = Ui.column(this);
        content.setPadding(Ui.dp(this, 20), Ui.dp(this, 4), Ui.dp(this, 20), Ui.dp(this, 28));
        scroll.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        showSkeleton();

        Ui.listenInsets(root, (top, bottom) -> {
            topInset = top;
            bottomInset = bottom;
            topBar.setPadding(0, top, 0, 0);
            topBar.getLayoutParams().height = Ui.dp(this, 56) + top;
            content.setPadding(Ui.dp(this, 20), Ui.dp(this, 4), Ui.dp(this, 20),
                    bottom + Ui.dp(this, 28));
        });

        // 预测性返回已整体移除：只保留普通返回，避免手势动画带来的裁切/错位问题。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::finish);
        }
        load();
    }

    private void updateTopBarForScroll(int scrollY) {
        if (titleBar == null || topBar == null) return;
        float start = Ui.dpF(this, 36);
        float span = Ui.dpF(this, 60);
        float t = Math.max(0f, Math.min(1f, (scrollY - start) / span));
        titleBar.setAlpha(t);
        titleBar.setTranslationY(Ui.dpF(this, 6) * (1f - t));
        topBar.setBackgroundColor(Theme.blend(theme.surface, theme.surfaceContainer, t));
    }

    private void showSkeleton() {
        stopSkeleton();
        content.removeAllViews();
        LinearLayout wrap = Ui.column(this);
        LinearLayout hero = Ui.row(this);
        hero.addView(com.dsh.gamedock.ui.widget.Skeleton.block(this, theme, M3E.SHAPE_L),
                new LinearLayout.LayoutParams(Ui.dp(this, 84), Ui.dp(this, 84)));
        LinearLayout heroRight = Ui.column(this);
        LinearLayout.LayoutParams hrlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        hrlp.leftMargin = Ui.dp(this, 18);
        hero.addView(heroRight, hrlp);
        heroRight.addView(com.dsh.gamedock.ui.widget.Skeleton.block(this, theme, M3E.SHAPE_XS),
                new LinearLayout.LayoutParams(Ui.dp(this, 160), Ui.dp(this, 24)));
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                Ui.dp(this, 96), Ui.dp(this, 18));
        subLp.topMargin = Ui.dp(this, 10);
        heroRight.addView(com.dsh.gamedock.ui.widget.Skeleton.block(this, theme, M3E.SHAPE_FULL), subLp);
        wrap.addView(hero);

        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 52));
        barLp.topMargin = Ui.dp(this, 22);
        wrap.addView(com.dsh.gamedock.ui.widget.Skeleton.block(this, theme, M3E.SHAPE_FULL), barLp);

        LinearLayout.LayoutParams card1Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 120));
        card1Lp.topMargin = Ui.dp(this, 18);
        wrap.addView(com.dsh.gamedock.ui.widget.Skeleton.block(this, theme, Ui.RADIUS_SECTION), card1Lp);

        LinearLayout.LayoutParams card2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 164));
        card2Lp.topMargin = Ui.dp(this, 12);
        wrap.addView(com.dsh.gamedock.ui.widget.Skeleton.block(this, theme, Ui.RADIUS_SECTION), card2Lp);

        content.addView(wrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        skeletonAnim = com.dsh.gamedock.ui.widget.Skeleton.pulse(wrap);
    }

    private void stopSkeleton() {
        if (skeletonAnim != null) {
            skeletonAnim.cancel();
            skeletonAnim = null;
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (UsageAccess.has(this) && Prefs.get().autoTrack() && !GameWatchService.isRunning()) {
            GameWatchService.start(this);
        }
    }

    @Override
    public void onBackPressed() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            finish();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean refresh = refreshOnResume;
        refreshOnResume = false;
        if (refresh) {
            // 只刷新截图卡，避免整页重建造成的跳动。
            skipNextResume = false;
            refreshScreenshotCard();
            return;
        }
        if (skipNextResume) {
            skipNextResume = false;
            return;
        }
        if (detail != null) load();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SCREENS_LIST && resultCode == RESULT_OK) {
            // 列表页里删了图：返回时刷新详情，删光后截图卡自然消失。
            refreshOnResume = true;
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_SCREENSHOTS) {
            if (Screenshots.hasPermission(this) && detail != null) load();
            else if (detail != null) render();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        clearOwnBlur();
        if (!isChangingConfigurations() && !isFinishing()) {
            try {
                com.dsh.gamedock.ui.AppIcons.apply(this,
                        com.dsh.gamedock.data.Prefs.get().dynamicColor()
                                && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S,
                        com.dsh.gamedock.data.Prefs.get().colorSeed());
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    protected void onDestroy() {
        stopSkeleton();
        super.onDestroy();
        io.shutdownNow();
    }

    @Override
    public void finish() {
        if (closing || sceneRoot == null) {
            super.finish();
            overridePendingTransition(0, 0);
            return;
        }
        closing = true;
        long outMs = Motion.duration(160);
        // 动画被打断（再次点击、系统回收、返回手势取消）时也不能卡在退出状态：
        // 兜底定时器到点直接收尾，先把窗口关掉再淡出是安全的。
        if (sceneRoot != null) sceneRoot.animate().cancel();
        sceneRoot.postDelayed(() -> {
            if (isFinishing() || isDestroyed()) return;
            DetailActivity.super.finish();
            overridePendingTransition(0, 0);
        }, outMs + 60);
        // 整窗淡出，露出游戏库。
        if (windowRoot != null) {
            windowRoot.animate().cancel();
            windowRoot.animate().alpha(0f)
                    .scaleX(0.98f).scaleY(0.98f)
                    .setDuration(outMs)
                    .setInterpolator(Motion.STANDARD)
                    .withEndAction(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        DetailActivity.super.finish();
                        overridePendingTransition(0, 0);
                    }).start();
        }
    }

    /**
     * 入场：只让内容原位淡入（不做位移，避免打开时上跳）。
     *
     * <p>这里刻意**不做**页面缩放、表面层淡入——表面层从第一帧就是不透明的，
     * 整个入场过程不会看到上一页。</p>
     */
    private void playEnter() {
        if (content == null) return;
        content.animate().cancel();
        content.setTranslationY(0f);
        content.animate().alpha(1f)
                .setDuration(Motion.duration(240))
                .setInterpolator(Motion.STANDARD).start();
    }

    /** 面板在本页打开过磨砂时，页面退到后台要还原，否则会"卡"着一层模糊。 */
    private void clearOwnBlur() {
        if (Build.VERSION.SDK_INT < 31) return;
        try {
            getWindow().getDecorView().setRenderEffect(null);
        } catch (Throwable ignored) {
        }
    }

    private void load() {
        final String targetPkg = pkg;
        io.execute(() -> {
            LibraryRepository repo = LibraryRepository.get(this);
            GameDetail d = repo.detail(targetPkg);
            java.util.List<Game> loadedSiblings = new java.util.ArrayList<>();
            java.util.List<com.dsh.gamedock.track.NewsDigest.Group> loadedNews = new java.util.ArrayList<>();
            String loadedActive = null;
            UpdateEvent loadedUpdate = null;
            if (d != null && d.game != null) {
                loadedSiblings = com.dsh.gamedock.core.GameSiblings.of(
                        com.dsh.gamedock.data.Db.get(this).allGames(), d.game);
                loadedActive = repo.activePackage();
                loadedUpdate = repo.latestUpdate(targetPkg);
                if (loadedUpdate != null && !loadedUpdate.seen) {
                    repo.markUpdateSeen(targetPkg);
                    d.game.updateSeen = true;
                }
                if (Prefs.get().detailNews()) {
                    java.util.List<com.dsh.gamedock.core.NewsItem> raw =
                            com.dsh.gamedock.data.Db.get(this).latestNewsForPkg(targetPkg, 60);
                    if (!raw.isEmpty()) {
                        loadedNews = com.dsh.gamedock.track.NewsDigest.group(raw);
                    }
                }
                // 详情页顶部 84dp 图标先在这里解码好，render() 里就不用在主线程读 PackageManager。
                com.dsh.gamedock.util.AppIcons.prefetch(this,
                        java.util.Collections.singletonList(targetPkg), Ui.dp(this, 84));
            }
            final java.util.List<Game> finalSiblings = loadedSiblings;
            final java.util.List<com.dsh.gamedock.track.NewsDigest.Group> finalNews = loadedNews;
            final String finalActive = loadedActive;
            final UpdateEvent finalUpdate = loadedUpdate;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || !targetPkg.equals(pkg)) return;
                detail = d;
                siblings = finalSiblings;
                newsGroups = finalNews;
                activePkg = finalActive;
                latestUpdate = finalUpdate;
                if (d == null || d.game == null) {
                    stopSkeleton();
                    content.removeAllViews();
                    content.addView(Ui.text(this, "找不到这个游戏", 16f, theme.onSurfaceVariant,
                            Typeface.NORMAL));
                    switching = false;
                    content.setAlpha(1f);
                    content.setTranslationY(0f);
                    return;
                }
                render();
            });
        });
    }

    /** 同一游戏的不同服：当前服高亮，其它服点一下就切换（比右上角图标显眼）。 */
    private View serverRow(Game self) {
        LinearLayout row = Ui.row(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(Ui.text(this, "服务器", 11f, theme.onSurfaceVariant, Typeface.BOLD));
        row.addView(serverChip(self, true));
        for (Game g : siblings) {
            row.addView(serverChip(g, false));
        }
        return row;
    }

    private TextView serverChip(Game g, boolean current) {
        String name = g.channelName == null || g.channelName.isEmpty() ? "默认服" : g.channelName;
        TextView chip = Ui.text(this, name, 11.5f,
                current ? theme.onPrimary : theme.onSurfaceVariant, Typeface.BOLD);
        chip.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6));
        chip.setBackground(Ui.rounded(this,
                current ? theme.primary : theme.surfaceContainerHigh,
                com.dsh.gamedock.ui.M3E.SHAPE_FULL));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.dp(this, 8);
        chip.setLayoutParams(lp);
        if (current) {
            chip.setSelected(true);
        } else {
            chip.setClickable(true);
            chip.setOnClickListener(v -> switchServer(g));
            Ui.pressScale(chip);
        }
        return chip;
    }

    /**
     * 就地切换服务器：不重建 Activity，内容先淡出、加载完再淡入，
     * 图标位置不变，看起来是同一页换了数据，而不是两页硬切。
     */
    private void switchServer(Game target) {
        if (target == null || switching || closing) return;
        if (target.pkg.equals(pkg)) return;
        switching = true;
        pkg = target.pkg;
        content.animate().cancel();
        content.animate().alpha(0f).translationY(-Ui.dpF(this, 6))
                .setDuration(Motion.duration(110))
                .withEndAction(this::load)
                .start();
    }

    /** 该游戏的截图：最新 3 张缩略图，点开进入整组全屏浏览。 */
    private void addScreenshotCard(LinearLayout parent) {
        if (detail == null || detail.game == null) return;
        if (!Screenshots.hasPermission(this)) {
            buildScreenshotPermissionCard(parent);
            return;
        }
        final String target = detail.game.pkg;
        io.execute(() -> {
            Screenshots.Group found = null;
            for (Screenshots.Group group : Screenshots.load(this, false)) {
                if (target.equals(group.pkg)) {
                    found = group;
                    break;
                }
            }
            if (found == null || found.shots.isEmpty()) return;
            final Screenshots.Group group = found;
            runOnUiThread(() -> {
                if (detail == null || detail.game == null
                        || !target.equals(detail.game.pkg)) return;
                buildScreenshotCard(parent, group);
            });
        });
    }

    /** 从截图列表页删图返回时：只替换截图卡，不重建整页；删光时动画收起。 */
    private void refreshScreenshotCard() {
        if (detail == null || detail.game == null || content == null) return;
        final String target = detail.game.pkg;
        io.execute(() -> {
            Screenshots.Group found = null;
            for (Screenshots.Group group : Screenshots.load(this, true)) {
                if (target.equals(group.pkg)) {
                    found = group;
                    break;
                }
            }
            final Screenshots.Group group = found;
            runOnUiThread(() -> {
                if (detail == null || detail.game == null
                        || !target.equals(detail.game.pkg)) return;
                if (group == null || group.shots.isEmpty()) {
                    removeScreenshotCardAnimated();
                } else {
                    replaceScreenshotCard(group);
                }
            });
        });
    }

    private View findScreenshotCard() {
        for (int i = 0; i < content.getChildCount(); i++) {
            if ("screenshot-card".equals(content.getChildAt(i).getTag())) {
                return content.getChildAt(i);
            }
        }
        return null;
    }

    /** 删光：卡片淡出 + 高度收起，其他内容平滑上移，不闪。 */
    private void removeScreenshotCardAnimated() {
        final View card = findScreenshotCard();
        if (card == null) return;
        int height = card.getHeight();
        if (height <= 0) {
            content.removeView(card);
            return;
        }
        final int h = height;
        android.animation.ValueAnimator animator =
                android.animation.ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(Motion.duration(180));
        animator.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            ViewGroup.LayoutParams lp = card.getLayoutParams();
            lp.height = Math.max(0, (int) (h * (1f - f)));
            card.setLayoutParams(lp);
            card.setAlpha(1f - f);
        });
        animator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                try {
                    content.removeView(card);
                } catch (Throwable ignored) {
                    // 已经移除。
                }
            }
        });
        animator.start();
    }

    private void replaceScreenshotCard(Screenshots.Group group) {
        View old = findScreenshotCard();
        int at = content.getChildCount();
        if (old != null) {
            at = content.indexOfChild(old);
            content.removeView(old);
        }
        buildScreenshotCard(content, group, at);
    }

    private void openScreenshotList(String pkg) {
        Intent intent = new Intent(this, GameScreenshotsActivity.class)
                .putExtra(GameScreenshotsActivity.EXTRA_PKG, pkg);
        startActivityForResult(intent, REQ_SCREENS_LIST);
        overridePendingTransition(0, 0);
    }

    /** 没有相册权限时给一个授权入口（独立截图页已移除，这里是唯一入口）。 */
    private void buildScreenshotPermissionCard(LinearLayout parent) {
        LinearLayout card = Ui.column(this);
        card.setTag("screenshot-card");
        card.setBackground(Ui.card(this, theme));
        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 12);
        int at = parent.getChildCount();
        for (int i = 0; i < parent.getChildCount(); i++) {
            if ("news-card".equals(parent.getChildAt(i).getTag())) {
                at = i + 1;
                break;
            }
        }
        parent.addView(card, at, lp);

        LinearLayout head = Ui.row(this);
        head.setGravity(android.view.Gravity.CENTER_VERTICAL);
        head.addView(Ui.text(this, "截图", 14f, theme.onSurface, Typeface.BOLD),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ListRow grant = new ListRow(this, theme)
                .title("授权查看截图")
                .status("相册")
                .chevron()
                .clickable(() -> requestPermissions(Screenshots.permissions(), REQ_SCREENSHOTS));
        card.addView(head);
        card.addView(grant, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void buildScreenshotCard(LinearLayout parent, Screenshots.Group group) {
        buildScreenshotCard(parent, group, -1);
    }

    private void buildScreenshotCard(LinearLayout parent, Screenshots.Group group, int insertIndex) {
        if (insertIndex < 0) {
            // 默认放在资讯卡下方；没有资讯卡就放最后。
            insertIndex = parent.getChildCount();
            for (int i = 0; i < parent.getChildCount(); i++) {
                if ("news-card".equals(parent.getChildAt(i).getTag())) {
                    insertIndex = i + 1;
                    break;
                }
            }
        }
        LinearLayout card = Ui.column(this);
        card.setTag("screenshot-card");
        card.setBackground(Ui.card(this, theme));
        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 4));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 12);
        if (insertIndex >= 0 && insertIndex <= parent.getChildCount()) {
            parent.addView(card, insertIndex, lp);
        } else {
            parent.addView(card, lp);
        }

        LinearLayout head = Ui.row(this);
        head.setGravity(android.view.Gravity.CENTER_VERTICAL);
        head.addView(Ui.text(this, "截图", 14f, theme.onSurface, Typeface.BOLD),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(Ui.text(this, group.shots.size() + " 张", 11f,
                theme.onSurfaceVariant, Typeface.NORMAL));
        card.addView(head);

        int screen = getResources().getDisplayMetrics().widthPixels;
        int size = Math.max(Ui.dp(this, 64), (screen - Ui.dp(this, 84)) / 3);
        int gap = Ui.dp(this, 6);
        LinearLayout row = Ui.row(this);
        row.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 8));
        int shown = Math.min(3, group.shots.size());
        for (int i = 0; i < shown; i++) {
            final Screenshots.Shot shot = group.shots.get(i);
            FrameLayout cell = new FrameLayout(this);
            cell.setBackground(Ui.rounded(this, theme.surfaceContainerHighest,
                    com.dsh.gamedock.ui.M3E.SHAPE_S));
            cell.setClipToOutline(true);
            ImageView image = new ImageView(this);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cell.addView(image, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            ShotThumbs.load(image, shot, size);
            cell.setClickable(true);
            cell.setFocusable(true);
            cell.setContentDescription("查看截图");
            cell.setOnClickListener(v -> {
                skipNextResume = true;
                openScreenshotList(group.pkg);
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(size, size);
            if (i > 0) clp.leftMargin = gap;
            row.addView(cell, clp);
        }
        card.addView(row);

        if (group.shots.size() > shown) {
            card.addView(seeAllRow("查看全部 " + group.shots.size() + " 张", () -> {
                skipNextResume = true;
                openScreenshotList(group.pkg);
            }));
        }
    }

    /** 该游戏匹配的资讯：详情页内一块可关闭的卡片，多渠道同一条合并显示。 */
    private void addNewsCard(LinearLayout parent) {
        if (!com.dsh.gamedock.data.Prefs.get().detailNews()) return;
        Game game = detail.game;
        java.util.List<com.dsh.gamedock.track.NewsDigest.Group> groups = newsGroups;
        if (groups == null || groups.isEmpty()) return;

        int unreadCount = 0;
        for (com.dsh.gamedock.track.NewsDigest.Group g : groups) {
            if (newsUnread(g)) unreadCount++;
        }

        LinearLayout card = Ui.column(this);
        card.setTag("news-card");
        card.setBackground(Ui.card(this, theme));
        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 12);
        parent.addView(card, lp);

        LinearLayout head = Ui.row(this);
        head.setGravity(android.view.Gravity.CENTER_VERTICAL);
        head.addView(Ui.text(this, "资讯", 14f, theme.onSurface, Typeface.BOLD),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (unreadCount > 0) {
            head.addView(Ui.text(this, unreadCount + " 条未读", 11f,
                    theme.primary, Typeface.BOLD));
        }
        card.addView(head);

        int shown = Math.min(3, groups.size());
        for (int i = 0; i < shown; i++) {
            com.dsh.gamedock.track.NewsDigest.Group group = groups.get(i);
            if (i > 0) card.addView(Ui.divider(this, theme));

            LinearLayout row = Ui.row(this);
            row.setGravity(android.view.Gravity.TOP);
            row.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 11));
            row.setClickable(true);
            row.setFocusable(true);
            Ui.setRipple(row, theme, com.dsh.gamedock.ui.M3E.SHAPE_M);

            if (newsUnread(group)) {
                View bar = new View(this);
                bar.setBackground(Ui.rounded(this, theme.primary, 2));
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                        Ui.dp(this, 3), Ui.dp(this, 18));
                blp.topMargin = Ui.dp(this, 3);
                blp.rightMargin = Ui.dp(this, 10);
                row.addView(bar, blp);
            }

            LinearLayout body = Ui.column(this);
            row.addView(body, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            // 与资讯页一致：来源徽标 + 时间在上，标题在下。
            LinearLayout metaRow = Ui.row(this);
            metaRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
            int badgeIndex = 0;
            for (String source : newsSources(group)) {
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (badgeIndex++ > 0) slp.leftMargin = Ui.dp(this, 6);
                metaRow.addView(newsSourceBadge(source), slp);
            }
            metaRow.addView(Ui.text(this, "  "
                            + com.dsh.gamedock.track.NewsFetcher.timeText(group.publishedAt),
                    10.5f, theme.onSurfaceVariant, Typeface.NORMAL));
            body.addView(metaRow);

            TextView title = Ui.text(this, group.title, 14f, theme.onSurface, Typeface.BOLD);
            title.setMaxLines(2);
            title.setLineSpacing(Ui.dp(this, 2), 1f);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = Ui.dp(this, 5);
            body.addView(title, tlp);

            row.setOnClickListener(v -> {
                final java.util.List<com.dsh.gamedock.core.NewsItem> toMark =
                        new java.util.ArrayList<>(group.items);
                io.execute(() -> {
                    for (com.dsh.gamedock.core.NewsItem item : toMark) {
                        com.dsh.gamedock.data.Db.get(this).markNewsRead(item.id);
                    }
                });
                com.dsh.gamedock.core.NewsItem primary =
                        group.primary(com.dsh.gamedock.data.Prefs.get().newsOpenBili());
                if (primary != null) {
                    NewsLinker.open(this, primary.game, primary.title, primary.url);
                }
            });
            card.addView(row);
        }

        if (groups.size() > 3) {
            card.addView(Ui.divider(this, theme));
            card.addView(seeAllRow("查看全部 " + groups.size() + " 条",
                    () -> NewsActivity.openForGame(this, game.pkg, game.title)));
        }
    }

    private java.util.List<String> newsSources(com.dsh.gamedock.track.NewsDigest.Group group) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (com.dsh.gamedock.core.NewsItem item : group.items) {
            if (item.source != null && !item.source.isEmpty() && !out.contains(item.source)) {
                out.add(item.source);
            }
        }
        return out;
    }

    private TextView newsSourceBadge(String source) {
        boolean official = "官网".equals(source);
        int bg = official ? theme.secondaryContainer : theme.tertiaryContainer;
        int fg = official ? theme.onSecondaryContainer : theme.onTertiaryContainer;
        TextView tv = Ui.text(this, source, 9.5f, fg, Typeface.BOLD);
        tv.setPadding(Ui.dp(this, 6), Ui.dp(this, 2), Ui.dp(this, 6), Ui.dp(this, 2));
        tv.setBackground(Ui.rounded(this, bg, com.dsh.gamedock.ui.M3E.SHAPE_FULL));
        return tv;
    }

    private boolean newsUnread(com.dsh.gamedock.track.NewsDigest.Group group) {
        for (com.dsh.gamedock.core.NewsItem item : group.items) {
            if (!item.read) return true;
        }
        return false;
    }

    private void render() {
        stopSkeleton();
        Game game = detail.game;
        titleBar.setText(game.title);
        updateTopBarForScroll(scroll == null ? 0 : scroll.getScrollY());
        content.removeAllViews();

        LinearLayout hero = Ui.row(this);
        FrameLayout iconBox = new FrameLayout(this);
        iconBox.setBackground(Ui.rounded(this, theme.surfaceContainerLowest, M3E.SHAPE_L));
        iconBox.setClipToOutline(true);
        int iconSize = Ui.dp(this, 84);
        android.graphics.Bitmap bitmap = com.dsh.gamedock.util.AppIcons.load(this, game.pkg, iconSize);
        if (bitmap != null) {
            android.widget.ImageView image = new android.widget.ImageView(this);
            image.setImageBitmap(bitmap);
            image.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            iconBox.addView(image, new FrameLayout.LayoutParams(iconSize, iconSize));
        } else {
            TextView letter = Ui.text(this, game.title.isEmpty() ? "?" : game.title.substring(0, 1),
                    32f, theme.onSurfaceVariant, Typeface.BOLD);
            letter.setGravity(Gravity.CENTER);
            iconBox.addView(letter, new FrameLayout.LayoutParams(iconSize, iconSize));
        }
        hero.addView(iconBox, new LinearLayout.LayoutParams(iconSize, iconSize));

        LinearLayout heroTexts = Ui.column(this);
        TextView name = Ui.text(this, game.title, 24f, theme.onSurface, Typeface.BOLD);
        name.setMaxLines(2);
        heroTexts.addView(name);
        LinearLayout tags = Ui.row(this);
        LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tagLp.topMargin = Ui.dp(this, 7);
        heroTexts.addView(tags, tagLp);
        boolean known = !game.channelName.isEmpty();
        TextView chip = Ui.text(this, known ? game.channelName : "未知渠道", 11f,
                theme.chipText(known), Typeface.BOLD);
        chip.setPadding(Ui.dp(this, 10), Ui.dp(this, 3), Ui.dp(this, 10), Ui.dp(this, 3));
        chip.setBackground(Ui.rounded(this, theme.chipBackground(known), M3E.SHAPE_FULL));
        tags.addView(chip);
        if (!game.versionName.isEmpty()) {
            TextView version = Ui.text(this, "v" + game.versionName, 11f,
                    theme.onSurfaceVariant, Typeface.NORMAL);
            LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            vlp.leftMargin = Ui.dp(this, 8);
            tags.addView(version, vlp);
        }
        LinearLayout.LayoutParams htlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        htlp.leftMargin = Ui.dp(this, 18);
        hero.addView(heroTexts, htlp);
        content.addView(hero, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (!siblings.isEmpty()) {
            LinearLayout.LayoutParams srlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            srlp.topMargin = Ui.dp(this, 12);
            content.addView(serverRow(game), srlp);
        }

        if (game.tags != null && !game.tags.isEmpty()) {
            com.dsh.gamedock.ui.widget.FlowLayout tagFlow =
                    new com.dsh.gamedock.ui.widget.FlowLayout(this);
            int addedTags = 0;
            for (String rawTag : game.tags.split("[,，;；]")) {
                String t = rawTag.trim();
                if (t.isEmpty()) continue;
                TextView tagChip = Ui.text(this, "#" + t, 11.5f,
                        theme.onSecondaryContainer, Typeface.BOLD);
                tagChip.setPadding(Ui.dp(this, 10), Ui.dp(this, 4),
                        Ui.dp(this, 10), Ui.dp(this, 4));
                tagChip.setBackground(Ui.rounded(this, theme.secondaryContainer, M3E.SHAPE_FULL));
                tagFlow.addView(tagChip);
                addedTags++;
            }
            if (addedTags > 0) {
                LinearLayout.LayoutParams tglp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tglp.topMargin = Ui.dp(this, 10);
                content.addView(tagFlow, tglp);
            }
        }

        // 收藏 / 置顶 / 编辑：就地切换胶囊选中态与文案，不触发整页重建闪烁。
        LinearLayout manage = Ui.row(this);
        manage.setBackground(Ui.rounded(this, theme.surfaceContainerHigh, M3E.SHAPE_FULL));
        manage.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
        final M3Button favorite = new M3Button(this, theme,
                game.favorite ? "已收藏" : "收藏", Icons.of("star"),
                game.favorite ? M3Button.TONAL : M3Button.TEXT);
        favorite.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), 0);
        favorite.setTag("group");
        favorite.setOnClickListener(v -> {
            game.favorite = !game.favorite;
            final boolean nextFav = game.favorite;
            favorite.setText(nextFav ? "已收藏" : "收藏")
                    .setStyle(nextFav ? M3Button.TONAL : M3Button.TEXT);
            io.execute(() -> LibraryRepository.get(this).setFavorite(game.pkg, nextFav));
            Motion.spring(1f, 1.09f, 0.6f, 620f, value -> {
                v.setScaleX(value);
                v.setScaleY(value);
            }, () -> Motion.spring(1.09f, 1f, 0.7f, 480f, value -> {
                v.setScaleX(value);
                v.setScaleY(value);
            }, null));
        });
        final M3Button pinned = new M3Button(this, theme,
                game.pinned ? "已置顶" : "置顶", Icons.of("pin"),
                game.pinned ? M3Button.TONAL : M3Button.TEXT);
        pinned.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), 0);
        pinned.setOnClickListener(v -> {
            game.pinned = !game.pinned;
            final boolean nextPin = game.pinned;
            pinned.setText(nextPin ? "已置顶" : "置顶")
                    .setStyle(nextPin ? M3Button.TONAL : M3Button.TEXT);
            io.execute(() -> LibraryRepository.get(this).setPinned(game.pkg, nextPin));
            Motion.spring(1f, 1.09f, 0.6f, 620f, value -> {
                v.setScaleX(value);
                v.setScaleY(value);
            }, () -> Motion.spring(1.09f, 1f, 0.7f, 480f, value -> {
                v.setScaleX(value);
                v.setScaleY(value);
            }, null));
        });
        M3Button edit = new M3Button(this, theme, "编辑", Icons.of("edit"), M3Button.TEXT);
        edit.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), 0);
        edit.setOnClickListener(v -> GameEditSheet.show(this, theme, game, this::load));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                0, Ui.dp(this, 44), 1f);
        mlp.leftMargin = Ui.dp(this, 2);
        mlp.rightMargin = Ui.dp(this, 2);
        manage.addView(favorite, mlp);
        LinearLayout.LayoutParams pinLp = new LinearLayout.LayoutParams(0, Ui.dp(this, 44), 1f);
        pinLp.rightMargin = Ui.dp(this, 2);
        manage.addView(pinned, pinLp);
        manage.addView(edit, new LinearLayout.LayoutParams(0, Ui.dp(this, 44), 1f));
        LinearLayout.LayoutParams manageLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        manageLp.topMargin = Ui.dp(this, 10);
        content.addView(manage, manageLp);

        // 启动按钮（M3E 分裂按钮：主操作 + 右侧更多操作）
        // 游戏已经在计时时，主操作变成「回到游戏」：切回去而不是重新 startActivity（会重启游戏）。
        String active = com.dsh.gamedock.track.Recorder.currentActivePackage();
        if (active == null) active = activePkg;
        final boolean playing = game.pkg.equals(active);
        String launchLabel = !game.launchable ? "无法启动" : (playing ? "回到游戏" : "启动游戏");
        com.dsh.gamedock.ui.widget.SplitButton launch = new com.dsh.gamedock.ui.widget.SplitButton(
                this, theme, launchLabel, game.launchable);
        if (game.launchable) {
            launch.setOnPrimary(v -> {
                if (playing) {
                    moveTaskToBack(true);
                } else {
                    launchGame(game);
                }
            });
        }
        launch.setOnMenu(v -> showSecondary());
        LinearLayout.LayoutParams launchLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 54));
        launchLp.topMargin = Ui.dp(this, 16);
        content.addView(launch, launchLp);

        if (playing) {
            TextView live = Ui.text(this, "正在游玩中，记录服务正在计时", 12f, theme.success, Typeface.BOLD);
            live.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            llp.topMargin = Ui.dp(this, 8);
            content.addView(live, llp);
        }

        // 商店可更新：商店版本高于已安装版本。
        if (com.dsh.gamedock.core.Features.UPDATES && game.hasStoreUpdate()) {
            LinearLayout storeCard = Ui.row(this);
            storeCard.setBackground(Ui.rounded(this, theme.primaryContainer, M3E.SHAPE_M));
            storeCard.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));
            storeCard.setClickable(true);
            storeCard.setFocusable(true);
            Ui.setRipple(storeCard, theme.onPrimaryContainer, M3E.SHAPE_M);
            storeCard.setOnClickListener(v -> openStore(game));
            storeCard.addView(Ui.icon(this, Icons.of("download"), 20, theme.onPrimaryContainer));
            LinearLayout storeTexts = Ui.column(this);
            TextView storeTitle = Ui.text(this,
                    "发现新版本 · " + game.versionName + "  →  " + game.availableVersion,
                    13f, theme.onPrimaryContainer, Typeface.BOLD);
            storeTitle.setMaxLines(2);
            storeTexts.addView(storeTitle);
            TextView storeSub = Ui.text(this,
                    (game.availableSource.isEmpty() ? "商店" : game.availableSource)
                            + " · 点击打开商店更新", 11f,
                    Theme.alpha(theme.onPrimaryContainer, 0.8f), Typeface.NORMAL);
            LinearLayout.LayoutParams sslp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sslp.topMargin = Ui.dp(this, 2);
            storeTexts.addView(storeSub, sslp);
            LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            stlp.leftMargin = Ui.dp(this, 10);
            storeCard.addView(storeTexts, stlp);
            TextView updateAction = Ui.text(this, "更新", 12.5f, theme.onPrimaryContainer, Typeface.BOLD);
            updateAction.setPadding(Ui.dp(this, 10), Ui.dp(this, 6),
                    Ui.dp(this, 10), Ui.dp(this, 6));
            storeCard.addView(updateAction);
            LinearLayout.LayoutParams sclp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sclp.topMargin = Ui.dp(this, 16);
            content.addView(storeCard, sclp);
        }

        // 版本更新提示：已在 load() 后台标记已读，这里直接渲染。
        if (latestUpdate != null) {
            LinearLayout updateCard = Ui.row(this);
            updateCard.setBackground(Ui.rounded(this, theme.secondaryContainer, M3E.SHAPE_M));
            updateCard.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));
            updateCard.setClickable(true);
            updateCard.setFocusable(true);
            Ui.setRipple(updateCard, theme.onSecondaryContainer, M3E.SHAPE_M);
            updateCard.setOnClickListener(v -> openStore(game));
            updateCard.addView(Ui.icon(this, Icons.of("sync"), 20, theme.onSecondaryContainer));
            LinearLayout updateTexts = Ui.column(this);
            TextView updateTitle = Ui.text(this,
                    (latestUpdate.seen ? "最近更新 · " : "已更新 · ") + latestUpdate.versionLine(),
                    12.5f, theme.onSecondaryContainer, Typeface.BOLD);
            updateTitle.setMaxLines(2);
            updateTexts.addView(updateTitle);
            TextView updateSub = Ui.text(this,
                    TimeText.relative(latestUpdate.ts, System.currentTimeMillis())
                            + " · 点击在商店检查更新", 11f,
                    Theme.alpha(theme.onSecondaryContainer, 0.8f), Typeface.NORMAL);
            LinearLayout.LayoutParams uslp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            uslp.topMargin = Ui.dp(this, 2);
            updateTexts.addView(updateSub, uslp);
            LinearLayout.LayoutParams utlp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            utlp.leftMargin = Ui.dp(this, 10);
            updateCard.addView(updateTexts, utlp);
            LinearLayout.LayoutParams uclp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            uclp.topMargin = Ui.dp(this, 16);
            content.addView(updateCard, uclp);
        }

        // 总览：总时长独占一行（避免长文本换行），启动次数/平均单次并排
        LinearLayout statsCard = Ui.column(this);
        statsCard.setBackground(Ui.card(this, theme));
        statsCard.setPadding(Ui.dp(this, 18), Ui.dp(this, 16), Ui.dp(this, 18), Ui.dp(this, 14));
        statsCard.addView(statCol("总时长", TimeText.brief(detail.totalMs)));

        LinearLayout stats = Ui.row(this);
        LinearLayout.LayoutParams statsRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statsRowLp.topMargin = Ui.dp(this, 12);
        statsCard.addView(stats, statsRowLp);
        // 与总时长、平均单次保持一致：没有数据就显示「—」，不要一项 0 次、两项 —。
        stats.addView(statCol("启动次数", detail.launches <= 0 ? "—" : detail.launches + " 次"), weight());
        stats.addView(verticalDivider(), dividerLp());
        stats.addView(statCol("平均单次",
                detail.averageMs() <= 0 ? "—" : TimeText.precise(detail.averageMs())), weight());
        LinearLayout.LayoutParams statsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statsLp.topMargin = Ui.dp(this, 18);
        content.addView(statsCard, statsLp);

        // 最近 7 天
        LinearLayout chartCard = Ui.column(this);
        chartCard.setBackground(Ui.card(this, theme));
        chartCard.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 10));
        LinearLayout.LayoutParams cclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cclp.topMargin = Ui.dp(this, 12);
        content.addView(chartCard, cclp);
        LinearLayout chartHead = Ui.row(this);
        chartHead.addView(Ui.text(this, "最近 7 天", 14f, theme.onSurface, Typeface.BOLD),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        long weekTotal = sum(detail.week);
        final String defaultWeekSummary = weekTotal <= 0 ? "暂无游玩记录"
                : "合计 " + TimeText.compact(weekTotal);
        final TextView chartSummary = Ui.text(this, defaultWeekSummary, 11.5f,
                theme.onSurfaceVariant, Typeface.NORMAL);
        chartHead.addView(chartSummary);
        chartCard.addView(chartHead, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final String[] weekLabels = LibraryRepository.get(this).weekLabels();
        final long[] weekValues = detail.week;
        BarChart chart = new BarChart(this, theme);
        chart.setData(weekValues, weekLabels);
        chart.setOnSelect(index -> {
            if (index >= 0 && index < weekValues.length && index < weekLabels.length) {
                long ms = weekValues[index];
                chartSummary.setText(weekLabels[index] + " · "
                        + (ms <= 0 ? "无记录" : TimeText.precise(ms)));
                chartSummary.setTextColor(ms > 0 ? theme.primary : theme.onSurfaceVariant);
                chartSummary.setTypeface(Typeface.create("sans-serif",
                        ms > 0 ? Typeface.BOLD : Typeface.NORMAL));
            }
        });
        LinearLayout.LayoutParams chartLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 128));
        chartLp.topMargin = Ui.dp(this, 4);
        chart.setAlpha(weekTotal <= 0 ? 0.35f : 1f);
        chartCard.addView(chart, chartLp);

        // 最近游玩
        LinearLayout sessions = Ui.column(this);
        sessions.setBackground(Ui.card(this, theme));
        sessions.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 8));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(this, 12);
        content.addView(sessions, slp);

        LinearLayout sessHead = Ui.row(this);
        sessHead.setGravity(Gravity.CENTER_VERTICAL);
        sessHead.addView(Ui.text(this, "最近游玩", 14.5f, theme.onSurface, Typeface.BOLD),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (detail.sessions > 0) {
            TextView badge = Ui.text(this, "共 " + detail.sessions + " 次",
                    11f, theme.onSurfaceVariant, Typeface.BOLD);
            badge.setBackground(Ui.rounded(this,
                    Theme.alpha(theme.surfaceContainerHighest, theme.dark ? 0.7f : 0.9f),
                    M3E.SHAPE_FULL));
            badge.setPadding(Ui.dp(this, 9), Ui.dp(this, 3), Ui.dp(this, 9), Ui.dp(this, 3));
            sessHead.addView(badge);
        }
        LinearLayout.LayoutParams shlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        shlp.bottomMargin = Ui.dp(this, 6);
        sessions.addView(sessHead, shlp);

        if (detail.recent.isEmpty()) {
            TextView none = Ui.text(this, "还没有游玩记录", 12.5f, theme.onSurfaceVariant, Typeface.NORMAL);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = Ui.dp(this, 6);
            nlp.bottomMargin = Ui.dp(this, 10);
            sessions.addView(none, nlp);
        } else {
            long now = System.currentTimeMillis();
            int shown = Math.min(5, detail.recent.size());
            long maxDur = 60_000L;
            for (int i = 0; i < shown; i++) {
                SessionRow r = detail.recent.get(i);
                long d = Math.max(0L, r.effectiveEnd(now) - r.start);
                if (d > maxDur) maxDur = d;
            }
            for (int i = 0; i < shown; i++) {
                SessionRow row = detail.recent.get(i);
                long end = row.effectiveEnd(now);
                long dur = Math.max(0L, end - row.start);
                boolean open = row.open();
                boolean longSession = dur >= 30 * 60_000L;

                LinearLayout item = Ui.row(this);
                item.setGravity(Gravity.CENTER_VERTICAL);
                item.setPadding(Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10));
                if (!game.isPc()) {
                    item.setClickable(true);
                    item.setFocusable(true);
                    Ui.setRipple(item, theme, M3E.SHAPE_M);
                    final long sessionStart = row.start;
                    item.setOnClickListener(v -> {
                        Intent intent = new Intent(this, DiaryActivity.class)
                                .putExtra(DiaryActivity.EXTRA_PKG, game.pkg)
                                .putExtra(DiaryActivity.EXTRA_SESSION_START, sessionStart);
                        startActivity(intent);
                        overridePendingTransition(0, 0);
                    });
                }

                // 左侧状态圆点：进行中=绿，深度游玩(≥30m)=主色，短时=柔灰
                View dot = new View(this);
                int dotColor = open ? theme.success
                        : (longSession ? theme.primary
                        : Theme.alpha(theme.primary, dur >= 5 * 60_000L ? 0.55f : 0.30f));
                dot.setBackground(Ui.rounded(this, dotColor, M3E.SHAPE_FULL));
                LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(
                        Ui.dp(this, 8), Ui.dp(this, 8));
                dotLp.rightMargin = Ui.dp(this, 12);
                item.addView(dot, dotLp);

                LinearLayout infoCol = Ui.column(this);
                TextView dayView = Ui.text(this, TimeText.todayOrDate(row.start, now),
                        13f, theme.onSurface, Typeface.BOLD);
                dayView.setSingleLine(true);
                infoCol.addView(dayView);

                TextView spanView = Ui.text(this, TimeText.span(row.start, end, open),
                        11.5f, open ? theme.success : theme.onSurfaceVariant, Typeface.NORMAL);
                spanView.setSingleLine(true);
                LinearLayout.LayoutParams spanLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                spanLp.topMargin = Ui.dp(this, 2);
                infoCol.addView(spanView, spanLp);

                // 相对时长微缩比例条：一眼扫出哪几局是长局、哪几局是短局
                LinearLayout barTrack = Ui.row(this);
                barTrack.setBackground(Ui.rounded(this,
                        Theme.alpha(theme.outlineVariant, theme.dark ? 0.28f : 0.35f),
                        M3E.SHAPE_FULL));
                float ratio = Math.max(0.08f, Math.min(1f, dur / (float) maxDur));
                View barFill = new View(this);
                barFill.setBackground(Ui.rounded(this,
                        open ? theme.success : Theme.alpha(theme.primary, longSession ? 0.85f : 0.52f),
                        M3E.SHAPE_FULL));
                barTrack.addView(barFill, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.MATCH_PARENT, ratio));
                if (ratio < 0.995f) {
                    barTrack.addView(new View(this), new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.MATCH_PARENT, 1f - ratio));
                }
                LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                        Ui.dp(this, 108), Ui.dp(this, 3));
                barLp.topMargin = Ui.dp(this, 5);
                infoCol.addView(barTrack, barLp);

                item.addView(infoCol, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView duration = Ui.text(this, TimeText.brief(dur),
                        12f, open ? theme.onSuccessContainer
                                : (longSession ? theme.onSecondaryContainer : theme.onSurface),
                        Typeface.BOLD);
                duration.setSingleLine(true);
                duration.setBackground(Ui.rounded(this,
                        open ? theme.successContainer
                                : (longSession ? theme.secondaryContainer
                                : Theme.alpha(theme.surfaceContainerHighest, theme.dark ? 0.65f : 0.85f)),
                        M3E.SHAPE_FULL));
                duration.setPadding(Ui.dp(this, 10), Ui.dp(this, 5),
                        Ui.dp(this, 10), Ui.dp(this, 5));
                LinearLayout.LayoutParams durLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                durLp.leftMargin = Ui.dp(this, 10);
                item.addView(duration, durLp);

                sessions.addView(item, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                if (i < shown - 1 || detail.sessions > shown) {
                    View div = Ui.divider(this, theme);
                    LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(this, 0.5f)));
                    divLp.leftMargin = Ui.dp(this, 24);
                    sessions.addView(div, divLp);
                }
            }
            if (detail.sessions > shown) {
                sessions.addView(seeAllRow("查看全部 " + detail.sessions + " 条",
                        this::showAllSessions));
            }
        }

        // 游戏日记入口：时间线、截图与里程碑都在独立页，详情页只留安静入口。
        // PC 游戏只有聚合时长、没有单次会话，第一版不进入日记时间线。
        if (!game.isPc()) {
            LinearLayout diaryCard = Ui.column(this);
            diaryCard.setTag("diary-card");
            diaryCard.setBackground(Ui.card(this, theme));
            diaryCard.setPadding(Ui.dp(this, 6), Ui.dp(this, 4),
                    Ui.dp(this, 6), Ui.dp(this, 4));
            LinearLayout.LayoutParams diaryLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            diaryLp.topMargin = Ui.dp(this, 12);
            content.addView(diaryCard, diaryLp);
            diaryCard.addView(new ListRow(this, theme)
                            .icon(Icons.of("diary"))
                            .title("游戏日记")
                            .subtitle("把每一次游玩留成以后能回看的故事")
                            .chevron()
                            .clickable(() -> DiaryActivity.open(this, game.pkg)),
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        addNewsCard(content);
        addScreenshotCard(content);

        // 信息
        LinearLayout info = Ui.column(this);
        info.setBackground(Ui.card(this, theme));
        info.setPadding(Ui.dp(this, 16), Ui.dp(this, 6), Ui.dp(this, 16), Ui.dp(this, 6));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.topMargin = Ui.dp(this, 12);
        content.addView(info, ilp);
        info.addView(infoRow("包名", game.pkg));
        info.addView(infoRow("渠道", (game.channelName.isEmpty() ? "未知渠道" : game.channelName)
                + (game.channelSource.isEmpty() ? "" : " · " + game.channelSource)));
        info.addView(infoRow("版本", game.versionName.isEmpty() ? "—" : game.versionName));
        info.addView(infoRow("安装时间", game.installTime > 0 ? TimeText.fullDate(game.installTime) : "—"));
        info.addView(infoRow("安装大小", TimeText.bytes(game.sizeBytes)));
        if (detail.storageBytes >= 0) {
            info.addView(infoRow("储存容量", TimeText.bytes(detail.storageBytes)));
        }
        if (!game.tags.isEmpty()) info.addView(infoRow("标签", game.tags));
        if (!game.note.isEmpty()) info.addView(infoRow("备注", game.note));
        if (!game.evidence.isEmpty()) {
            info.addView(infoBlock("识别依据", game.evidence));
        }

        if (com.dsh.gamedock.core.Features.UPDATES) {
            M3Button store = new M3Button(this, theme, "在商店检查更新",
                    Icons.of("open"), M3Button.TONAL);
            store.setOnClickListener(v -> openStore(game));
            LinearLayout.LayoutParams storeLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 52));
            storeLp.topMargin = Ui.dp(this, 12);
            content.addView(store, storeLp);
        }

        TextView hide = Ui.text(this, "从游戏库隐藏", 13f, theme.error, Typeface.BOLD);
        hide.setGravity(Gravity.CENTER);
        hide.setPadding(0, Ui.dp(this, 18), 0, Ui.dp(this, 8));
        hide.setClickable(true);
        hide.setFocusable(true);
        hide.setOnClickListener(v -> confirmHide(game));
        content.addView(hide, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        boolean animateEnter = !renderedOnce || switching;
        renderedOnce = true;
        switching = false;
        if (animateEnter) {
            // 先同步隐藏，避免真实内容先闪一帧再被下移、随后“上跳”。
            content.setAlpha(0f);
            content.setTranslationY(0f);
            content.post(this::playEnter);
        } else {
            content.setAlpha(1f);
            content.setTranslationY(0f);
        }
    }

    /** 全部游玩记录：先在后台取齐数据，再建 Sheet 展示（避免主线程查库与空面板闪烁）。 */
    private void showAllSessions() {
        if (detail == null || detail.game == null) return;
        final String targetPkg = detail.game.pkg;
        final boolean isPc = detail.game.isPc();
        final int totalSessions = detail.sessions;
        io.execute(() -> {
            java.util.List<SessionRow> all = LibraryRepository.get(this).sessions(targetPkg, 300);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || closing) return;
                Sheet sheet = new Sheet(this, theme, "游玩记录");
                LinearLayout sheetContent = sheet.content();
                long now = System.currentTimeMillis();
                TextView count = Ui.text(this, "共 " + totalSessions + " 条 · 显示最近 " + all.size() + " 条"
                                + (isPc ? "" : " · 点按可跳转对应日记"),
                        11.5f, theme.onSurfaceVariant, Typeface.NORMAL);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.bottomMargin = Ui.dp(this, 8);
                sheetContent.addView(count, clp);

                if (all.isEmpty()) {
                    sheetContent.addView(Ui.text(this, "还没有游玩记录", 12.5f, theme.onSurfaceVariant,
                            Typeface.NORMAL));
                    sheet.show();
                    return;
                }

                // 按自然日分组并计算当日合计，避免几百条扁平时间戳难以回溯。
                java.util.LinkedHashMap<String, java.util.List<SessionRow>> byDay =
                        new java.util.LinkedHashMap<>();
                for (SessionRow row : all) {
                    String dayKey = TimeText.todayOrDate(row.start, now);
                    java.util.List<SessionRow> bucket = byDay.get(dayKey);
                    if (bucket == null) {
                        bucket = new java.util.ArrayList<>();
                        byDay.put(dayKey, bucket);
                    }
                    bucket.add(row);
                }

                boolean firstGroup = true;
                for (java.util.Map.Entry<String, java.util.List<SessionRow>> entry : byDay.entrySet()) {
                    java.util.List<SessionRow> dayRows = entry.getValue();
                    long dayTotal = 0L;
                    for (SessionRow r : dayRows) {
                        dayTotal += Math.max(0L, r.effectiveEnd(now) - r.start);
                    }
                    LinearLayout dayHead = Ui.row(this);
                    dayHead.setGravity(Gravity.CENTER_VERTICAL);
                    dayHead.addView(Ui.text(this, entry.getKey(), 12f, theme.primary, Typeface.BOLD),
                            new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    dayHead.addView(Ui.text(this,
                            dayRows.size() + " 次 · 合计 " + TimeText.brief(dayTotal),
                            11f, theme.onSurfaceVariant, Typeface.NORMAL));
                    LinearLayout.LayoutParams dhlp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    dhlp.topMargin = Ui.dp(this, firstGroup ? 2 : 12);
                    dhlp.bottomMargin = Ui.dp(this, 6);
                    sheetContent.addView(dayHead, dhlp);
                    firstGroup = false;

                    LinearLayout groupCard = Ui.column(this);
                    groupCard.setBackground(Ui.rounded(this,
                            Theme.alpha(theme.surfaceContainerHigh, theme.liquidGlass ? 0.62f : 1f),
                            M3E.SHAPE_L));
                    groupCard.setPadding(Ui.dp(this, 12), Ui.dp(this, 4),
                            Ui.dp(this, 12), Ui.dp(this, 4));
                    for (int i = 0; i < dayRows.size(); i++) {
                        SessionRow row = dayRows.get(i);
                        long end = row.effectiveEnd(now);
                        long dur = Math.max(0L, end - row.start);
                        boolean open = row.open();
                        LinearLayout line = Ui.row(this);
                        line.setGravity(Gravity.CENTER_VERTICAL);
                        line.setPadding(Ui.dp(this, 4), Ui.dp(this, 10),
                                Ui.dp(this, 4), Ui.dp(this, 10));
                        if (!isPc) {
                            line.setClickable(true);
                            line.setFocusable(true);
                            Ui.setRipple(line, theme, M3E.SHAPE_S);
                            final long sessionStart = row.start;
                            line.setOnClickListener(v -> {
                                sheet.dismiss();
                                Intent intent = new Intent(this, DiaryActivity.class)
                                        .putExtra(DiaryActivity.EXTRA_PKG, targetPkg)
                                        .putExtra(DiaryActivity.EXTRA_SESSION_START, sessionStart);
                                startActivity(intent);
                                overridePendingTransition(0, 0);
                            });
                        }
                        View dot = new View(this);
                        dot.setBackground(Ui.rounded(this,
                                open ? theme.success : Theme.alpha(theme.primary, 0.7f),
                                M3E.SHAPE_FULL));
                        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                                Ui.dp(this, 7), Ui.dp(this, 7));
                        dlp.rightMargin = Ui.dp(this, 10);
                        line.addView(dot, dlp);

                        TextView spanTv = Ui.text(this, TimeText.span(row.start, end, open),
                                12.5f, open ? theme.success : theme.onSurface, Typeface.NORMAL);
                        line.addView(spanTv, new LinearLayout.LayoutParams(
                                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                        TextView durTv = Ui.text(this, TimeText.brief(dur),
                                12f, open ? theme.success : theme.onSurfaceVariant, Typeface.BOLD);
                        line.addView(durTv);
                        groupCard.addView(line, new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                        if (i < dayRows.size() - 1) {
                            groupCard.addView(Ui.divider(this, theme));
                        }
                    }
                    sheetContent.addView(groupCard, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                }
                sheet.show();
            });
        });
    }

    private long sum(long[] values) {
        long total = 0;
        for (long v : values) total += v;
        return total;
    }

    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    /** 总览列：小标签 + 大数字（单位小一号、底对齐），数字与标签保持 5dp 间距。 */
    private View statCol(String label, String value) {
        LinearLayout col = Ui.column(this);
        col.setGravity(Gravity.CENTER);
        // 标签与数值都按整列宽度居中，避免“标签靠左、数字居中”的错位。
        TextView labelView = Ui.text(this, label, 11f, theme.onSurfaceVariant, Typeface.NORMAL);
        labelView.setGravity(Gravity.CENTER);
        col.addView(labelView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        String[] parts = splitUnit(value);
        LinearLayout valueRow = Ui.row(this);
        valueRow.setGravity(Gravity.CENTER);
        if (parts[0].isEmpty()) {
            // “—”这类占位直接居中显示，不做单位拆分。
            valueRow.addView(Ui.text(this, value, 19f, theme.onSurfaceVariant, Typeface.BOLD));
        } else {
            valueRow.addView(Ui.text(this, parts[0], 19f, theme.onSurface, Typeface.BOLD));
            if (!parts[1].isEmpty()) {
                TextView unit = Ui.text(this, parts[1], 19f, theme.onSurface,
                        Typeface.BOLD);
                LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                ulp.leftMargin = Ui.dp(this, 4);
                ulp.gravity = Gravity.CENTER_VERTICAL;
                valueRow.addView(unit, ulp);
            }
        }
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = Ui.dp(this, 5);
        col.addView(valueRow, vlp);
        return col;
    }

    /** 数字与单位拆开：从末尾往前找第一段数字，前面是数值、后面是单位。 */
    private static String[] splitUnit(String value) {
        if (value == null) return new String[]{"", ""};
        int i = value.length();
        while (i > 0 && !Character.isDigit(value.charAt(i - 1))) i--;
        return new String[]{value.substring(0, i).trim(), value.substring(i).trim()};
    }

    /** 竖分隔线：更细、更短，并留出左右呼吸空间。 */
    private LinearLayout.LayoutParams dividerLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Math.max(1, Ui.dp(this, 0.5f)), Ui.dp(this, 30));
        lp.leftMargin = Ui.dp(this, 6);
        lp.rightMargin = Ui.dp(this, 6);
        return lp;
    }

    private View verticalDivider() {
        View v = new View(this);
        v.setBackgroundColor(Theme.alpha(theme.outlineVariant, 0.7f));
        return v;
    }

    /** 详情页各卡片统一的「查看全部 N 条 >」入口：靠右、主色、小号字。 */
    private View seeAllRow(String text, Runnable onClick) {
        LinearLayout moreRow = Ui.row(this);
        moreRow.setGravity(Gravity.CENTER_VERTICAL);
        moreRow.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
        moreRow.setClickable(true);
        moreRow.setFocusable(true);
        Ui.setRipple(moreRow, theme, com.dsh.gamedock.ui.M3E.SHAPE_M);
        moreRow.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        moreRow.addView(Ui.text(this, text, 12f, theme.primary, Typeface.BOLD));
        android.widget.ImageView arrow = new android.widget.ImageView(this);
        arrow.setImageResource(Icons.of("chevron"));
        arrow.setColorFilter(theme.primary);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                Ui.dp(this, 14), Ui.dp(this, 14));
        alp.leftMargin = Ui.dp(this, 2);
        moreRow.addView(arrow, alp);
        moreRow.setOnClickListener(v -> onClick.run());
        moreRow.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return moreRow;
    }

    /** 长文本信息（如识别依据）：标签在上、内容左对齐在下，避免靠右多行难读。 */
    private View infoBlock(String label, String value) {
        LinearLayout col = Ui.column(this);
        col.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        col.addView(Ui.text(this, label, 12f, theme.onSurfaceVariant, Typeface.NORMAL));
        TextView v = Ui.text(this, value, 12f, theme.onSurface, Typeface.NORMAL);
        v.setTextIsSelectable(true);
        v.setLineSpacing(Ui.dpF(this, 2), 1f);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = Ui.dp(this, 4);
        col.addView(v, vlp);
        col.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return col;
    }

    private View infoRow(String label, String value) {
        LinearLayout row = Ui.row(this);
        row.setMinimumHeight(Ui.dp(this, 42));
        TextView l = Ui.text(this, label, 12f, theme.onSurfaceVariant, Typeface.NORMAL);
        row.addView(l, new LinearLayout.LayoutParams(Ui.dp(this, 64), ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView v = Ui.text(this, value, 12f, theme.onSurface, Typeface.NORMAL);
        v.setGravity(Gravity.END);
        v.setTextIsSelectable(true);
        row.addView(v, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private void launchGame(Game game) {
        Intent intent = LibraryRepository.get(this).launchIntent(game.pkg);
        if (intent == null) {
            new M3Dialog(this, theme, "无法启动",
                    "系统没有找到这个应用的启动入口，可能已经被卸载或禁用。",
                    null, "知道了", null).show();
            return;
        }
        try {
            startActivity(intent);
        } catch (Throwable t) {
            new M3Dialog(this, theme, "启动失败",
                    "系统拒绝了启动请求：" + t.getClass().getSimpleName(),
                    null, "知道了", null).show();
        }
    }

    private void openStore(Game game) {
        try {
            startActivity(UpdateCenter.storeIntent(this, game.pkg));
        } catch (Throwable t) {
            new M3Dialog(this, theme, "无法打开商店",
                    "本机没有可处理应用详情页的商店或浏览器。", null, "知道了", null).show();
        }
    }

    /** 分裂按钮右侧：只放"次要但常用"的动作，管理类操作留给右上角 ⋮。 */
    private void showSecondary() {
        if (detail == null || detail.game == null) return;
        Game game = detail.game;
        Sheet sheet = new Sheet(this, theme, "更多操作");
        if (com.dsh.gamedock.core.Features.UPDATES) {
            sheet.addAction(Icons.of("open"), "在商店查看", "打开应用商店详情页",
                    () -> openStore(game));
        }
        sheet.addAction(Icons.of("apps"), "应用信息", "查看系统的应用详情页", () -> {
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:" + game.pkg)));
            } catch (Throwable ignored) {
                android.widget.Toast.makeText(this, "打不开应用信息",
                        android.widget.Toast.LENGTH_SHORT).show();
            }
        });
        sheet.addAction(Icons.of("edit"), "编辑信息", "修改名称、渠道、标签与备注",
                () -> GameEditSheet.show(this, theme, game, this::load));
        sheet.show();
    }

    private void showMore() {
        if (detail == null) return;
        final Game game = detail.game;
        Sheet sheet = new Sheet(this, theme, game.title);
        sheet.addAction(Icons.of("play"), "启动游戏", null, () -> launchGame(game));
        sheet.addAction(Icons.of("star"), game.favorite ? "取消收藏" : "收藏",
                "收藏游戏便于筛选", () -> {
                    final boolean next = !game.favorite;
                    io.execute(() -> {
                        LibraryRepository.get(this).setFavorite(game.pkg, next);
                        runOnUiThread(() -> {
                            if (!isFinishing() && !isDestroyed() && !closing) load();
                        });
                    });
                });
        sheet.addAction(Icons.of("pin"), game.pinned ? "取消置顶" : "置顶",
                "置顶后排在游戏库最前", () -> {
                    final boolean next = !game.pinned;
                    io.execute(() -> {
                        LibraryRepository.get(this).setPinned(game.pkg, next);
                        runOnUiThread(() -> {
                            if (!isFinishing() && !isDestroyed() && !closing) load();
                        });
                    });
                });
        boolean noTrack = com.dsh.gamedock.data.Prefs.get().isNoTrack(game.pkg);
        sheet.addAction(Icons.of("timer"), noTrack ? "恢复计时" : "不记录时间",
                noTrack ? "重新统计这款游戏的时长与启动" : "保留在库中，但不统计时长与启动",
                () -> {
                    com.dsh.gamedock.data.Prefs.get().setNoTrack(game.pkg, !noTrack);
                    GameWatchService.refresh(this);
                    load();
                });
        sheet.addAction(Icons.of("edit"), "编辑信息", "标题、标签、备注与渠道",
                () -> GameEditSheet.show(this, theme, game, this::load));
        if (game.titleOverride || game.channelOverride) {
            sheet.addAction(Icons.of("sync"), "恢复自动标题/渠道", "重新扫描并用识别结果覆盖",
                    this::confirmResetAuto);
        }
        if (com.dsh.gamedock.core.Features.UPDATES && game.hasStoreUpdate()) {
            sheet.addAction(Icons.of("hide"), "忽略此商店版本",
                    "忽略 " + game.availableVersion + "，有新版本时再提示", () -> io.execute(() -> {
                        LibraryRepository.get(this).ignoreAvailableVersion(
                                game.pkg, game.availableVersion);
                        runOnUiThread(() -> {
                            if (!isFinishing() && !isDestroyed() && !closing) load();
                        });
                    }));
        } else if (!game.ignoredVersion.isEmpty()) {
            sheet.addAction(Icons.of("sync"), "取消忽略商店版本",
                    "重新提示 " + game.ignoredVersion, () -> io.execute(() -> {
                        LibraryRepository.get(this).clearIgnoredVersion(game.pkg);
                        runOnUiThread(() -> {
                            if (!isFinishing() && !isDestroyed() && !closing) load();
                        });
                    }));
        }
        if (com.dsh.gamedock.core.Features.UPDATES) {
            sheet.addAction(Icons.of("open"), "在商店检查更新", "打开应用商店详情页",
                    () -> openStore(game));
        }
        sheet.addAction(Icons.of("apps"), "应用信息", "查看系统应用详情", () -> {
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + game.pkg))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Throwable ignored) {
            }
        });
        sheet.addAction(Icons.of("hide"), "从游戏库隐藏", "只隐藏，不卸载", () -> confirmHide(game));
        sheet.addAction(Icons.of("error"), "标记为不是游戏", "从游戏库移除并阻止自动识别再次加入",
                () -> confirmNotGame(game));
        sheet.show();
    }

    private void confirmResetAuto() {
        new M3Dialog(this, theme, "恢复自动识别？",
                "会清除标题与渠道的手动覆盖，并重新扫描全部应用。", "取消", "恢复",
                () -> io.execute(() -> {
                    LibraryRepository.get(this).resetOverrides(pkg);
                    try {
                        ScanReport report = new GameScanner(this).scan();
                        LibraryRepository.get(this).applyScan(report);
                    } catch (Throwable ignored) {
                    }
                    runOnUiThread(() -> {
                        if (!isFinishing() && !isDestroyed()) load();
                    });
                })).show();
    }

    private void confirmNotGame(Game game) {
        new M3Dialog(this, theme, "标记为不是游戏？",
                "会从游戏库移除，并在后续扫描中忽略这个应用；历史统计保留，可在“已隐藏的游戏”中恢复。",
                "取消", "标记", theme.error, () -> io.execute(() -> {
            LibraryRepository.get(this).markNotGame(game.pkg);
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) finish();
            });
        })).show();
    }

    private void confirmHide(Game game) {
        new M3Dialog(this, theme, "从游戏库隐藏？",
                "游戏本身不会被卸载，历史记录会保留，可在设置中恢复。", "取消", "隐藏", () -> io.execute(() -> {
            LibraryRepository.get(this).setHidden(game.pkg, true);
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) finish();
            });
        })).show();
    }
}
