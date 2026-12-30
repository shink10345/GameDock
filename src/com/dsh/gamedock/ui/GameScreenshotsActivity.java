package com.dsh.gamedock.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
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

import com.dsh.gamedock.R;
import com.dsh.gamedock.core.Game;
import com.dsh.gamedock.data.Db;
import com.dsh.gamedock.data.Screenshots;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.ui.widget.M3Dialog;
import com.dsh.gamedock.ui.widget.ScreenshotViewer;
import com.dsh.gamedock.util.ShotThumbs;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 某个游戏的全部截图列表（从详情页「查看全部」进入）。
 * 点缩略图进全屏查看，长按进入批量分享/删除。
 */
public final class GameScreenshotsActivity extends Activity {

    public static final String EXTRA_PKG = "pkg";
    private static final int REQ_SHOTS = 1006;
    private static final int COLUMNS = 3;
    /** 增量渲染：先画最近一页缩略图，点「加载更多」再追加，避免几千张图一次建完。 */
    private static final int PAGE_SIZE = 120;
    private static final java.time.format.DateTimeFormatter TIME_FMT =
            java.time.format.DateTimeFormatter.ofPattern("HH:mm");

    private Theme theme;
    private String pkg;
    private String gameTitle = "截图";
    private TextView titleView;
    private final ArrayList<Screenshots.Shot> shots = new ArrayList<>();
    private final LinkedHashSet<Long> selected = new LinkedHashSet<>();
    private final HashMap<Long, View> markers = new HashMap<>();
    private final HashMap<Long, View> cells = new HashMap<>();
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final android.os.Handler mainHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable observerReload = () -> {
        if (isFinishing() || isDestroyed() || this.closing) return;
        Screenshots.invalidate();
        load(false);
    };
    private android.database.ContentObserver observer;
    private TextView subtitle;
    private TextView cancelButton;
    private ScrollView scroll;
    private LinearLayout content;
    private TextView selectAllButton;
    private View shareButton;
    private View deleteButton;
    private boolean selecting;
    /** 0 按天 / 1 按月 / 2 按年（双指捏合切换）。 */
    private int zoomLevel;
    private long pendingJumpKey = Long.MIN_VALUE;
    private View dateButton;
    private boolean requesting;
    private boolean closing;
    private View rootView;
    private ScreenshotViewer viewer;
    private View maskView;
    private View columnView;
    private int insetsTop;
    private int insetsBottom;
    private int loadToken;
    private String lastSignature = "";
    private int visibleShotLimit = PAGE_SIZE;

    /** 交给系统相册查看：滑动、缩放、分享、删除都由系统处理。 */
    public static void openInGallery(Context context, Screenshots.Shot shot) {
        Intent view = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(shot.uri(), "image/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            if (!(context instanceof Activity)) {
                view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            context.startActivity(view);
        } catch (Throwable t) {
            android.widget.Toast.makeText(context, "没有可以打开图片的应用",
                    android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    public static void open(Context context, String pkg) {
        Intent intent = new Intent(context, GameScreenshotsActivity.class)
                .putExtra(EXTRA_PKG, pkg);
        if (!(context instanceof Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return;
        }
        Activity activity = (Activity) context;
        activity.startActivity(intent);
        activity.overridePendingTransition(0, 0);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        theme = Theme.get(this);
        pkg = getIntent().getStringExtra(EXTRA_PKG);
        Ui.edgeToEdge(this, theme);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0);
        setContentView(root);
        rootView = root;

        // 遮罩层：进入/退出时单独淡入淡出，避免半透明窗口整页透出背后的详情页。
        maskView = new View(this);
        maskView.setBackgroundColor(theme.surface);
        root.addView(maskView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout column = Ui.column(this);
        root.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        columnView = column;

        LinearLayout header = Ui.column(this);
        header.setBackgroundColor(theme.surface);
        LinearLayout titleRow = Ui.row(this);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        View back = Ui.iconButton(this, theme, Icons.of("back"), 22,
                theme.onSurfaceVariant, v -> {
                    if (selecting) setSelecting(false);
                    else closeWithAnimation();
                });
        back.setContentDescription("返回");
        titleRow.addView(back, new LinearLayout.LayoutParams(
                Ui.dp(this, 40), Ui.dp(this, 40)));
        titleView = Ui.text(this, gameTitle, M3E.HEADLINE_SMALL,
                theme.onSurface, Typeface.BOLD);
        titleView.setMaxLines(1);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = Ui.dp(this, 8);
        titleRow.addView(titleView, tlp);
        if (pkg != null) {
            final String targetPkg = pkg;
            io.execute(() -> {
                Game game = Db.get(this).findGame(targetPkg);
                if (game != null && game.title != null && !game.title.isEmpty()) {
                    final String resolved = game.title;
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        gameTitle = resolved;
                        if (titleView != null) titleView.setText(resolved);
                    });
                }
            });
        }
        // 日历按钮做成主题色圆钮：primaryContainer 底 + onPrimaryContainer 图标 + ripple。
        dateButton = Ui.iconButton(this, theme, Icons.of("calendar"), 20,
                theme.onPrimaryContainer, v -> showDatePicker());
        dateButton.setBackground(Ui.rounded(this, theme.primaryContainer, M3E.SHAPE_FULL));
        dateButton.setContentDescription("按日期查找截图");
        titleRow.addView(dateButton, new LinearLayout.LayoutParams(
                Ui.dp(this, 44), Ui.dp(this, 44)));

        cancelButton = Ui.text(this, "取消", 13f, theme.primary, Typeface.BOLD);
        cancelButton.setPadding(Ui.dp(this, 12), Ui.dp(this, 6),
                Ui.dp(this, 12), Ui.dp(this, 6));
        cancelButton.setClickable(true);
        cancelButton.setFocusable(true);
        cancelButton.setBackground(Ui.circleRipple(theme, theme.primary));
        cancelButton.setOnClickListener(v -> setSelecting(false));
        cancelButton.setVisibility(View.GONE);
        titleRow.addView(cancelButton);

        // 批量操作放在顶栏右侧，比底部操作栏更顺手。
        selectAllButton = Ui.text(this, "全选", 12f, theme.primary, Typeface.BOLD);
        selectAllButton.setPadding(Ui.dp(this, 8), Ui.dp(this, 6),
                Ui.dp(this, 8), Ui.dp(this, 6));
        selectAllButton.setClickable(true);
        selectAllButton.setFocusable(true);
        selectAllButton.setBackground(Ui.circleRipple(theme, theme.primary));
        selectAllButton.setOnClickListener(v -> toggleSelectAll());
        selectAllButton.setVisibility(View.GONE);
        titleRow.addView(selectAllButton);

        shareButton = Ui.iconButton(this, theme, Icons.of("share"), 20,
                theme.onSurfaceVariant, v -> shareSelected());
        shareButton.setContentDescription("分享选中的截图");
        shareButton.setVisibility(View.GONE);
        titleRow.addView(shareButton, new LinearLayout.LayoutParams(
                Ui.dp(this, 40), Ui.dp(this, 40)));

        deleteButton = Ui.iconButton(this, theme, Icons.of("delete"), 20,
                theme.error, v -> confirmDeleteSelected());
        deleteButton.setContentDescription("删除选中的截图");
        deleteButton.setVisibility(View.GONE);
        titleRow.addView(deleteButton, new LinearLayout.LayoutParams(
                Ui.dp(this, 40), Ui.dp(this, 40)));
        header.addView(titleRow);

        subtitle = Ui.text(this, "截图", 12f, theme.onSurfaceVariant, Typeface.NORMAL);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(this, 2);
        slp.leftMargin = Ui.dp(this, 48);
        header.addView(subtitle, slp);
        column.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        content = Ui.column(this);
        content.setPadding(Ui.dp(this, 16), Ui.dp(this, 4),
                Ui.dp(this, 16), Ui.dp(this, 24));
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        Ui.listenInsets(root, (top, bottom) -> {
            insetsTop = top;
            insetsBottom = bottom;
            header.setPadding(Ui.dp(this, 16), top + Ui.dp(this, 8),
                    Ui.dp(this, 16), Ui.dp(this, 8));
            content.setPadding(Ui.dp(this, 16), Ui.dp(this, 4),
                    Ui.dp(this, 16), bottom + Ui.dp(this, 24));
        });

        observer = new android.database.ContentObserver(mainHandler) {
            @Override
            public void onChange(boolean selfChange) {
                // 批量删除或连拍时会连续触发多次 onChange，去抖 300ms 合并成一次刷新。
                mainHandler.removeCallbacks(observerReload);
                mainHandler.postDelayed(observerReload, 300L);
            }
        };
        try {
            getContentResolver().registerContentObserver(
                    android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    true, observer);
        } catch (Throwable ignored) {
            // 退化为手动刷新。
        }
        viewer = new ScreenshotViewer(this,
                getResources().getDisplayMetrics().widthPixels);
        viewer.setActions(this::shareCurrentShot, this::deleteCurrentShot);
        root.addView(viewer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final android.view.ScaleGestureDetector scaleDetector =
                new android.view.ScaleGestureDetector(this,
                        new android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
                            private boolean handled;

                            @Override
                            public boolean onScaleBegin(android.view.ScaleGestureDetector d) {
                                handled = false;
                                return true;
                            }

                            @Override
                            public boolean onScale(android.view.ScaleGestureDetector d) {
                                if (handled) return true;
                                float factor = d.getScaleFactor();
                                // 捏合（<1）拉远看月/年；张开（>1）放大看天。
                                if (factor < 0.85f) {
                                    handled = true;
                                    setZoomLevel(zoomLevel + 1);
                                } else if (factor > 1.15f) {
                                    handled = true;
                                    setZoomLevel(zoomLevel - 1);
                                }
                                return true;
                            }
                        });
        scroll.setOnTouchListener((v, event) -> {
            scaleDetector.onTouchEvent(event);
            return false;
        });

        load(true);
        playEnter();
    }

    /** 进入/退出基准时长：所有阶段从同一基准派生，跟随全局动画速率。 */
    private static final long ENTER_BASE_MS = 260;
    private static final long EXIT_BASE_MS = 180;

    /** 入场：遮罩先渐显（基准的 1/3），内容随后展开（剩余 2/3），不用系统转场。 */
    private void playEnter() {
        maskView.setAlpha(0f);
        columnView.setAlpha(0f);
        columnView.setScaleX(0.97f);
        columnView.setScaleY(0.97f);
        columnView.setTranslationY(Ui.dp(this, 16));
        columnView.post(() -> {
            if (closing) return;
            long dur = Motion.duration(ENTER_BASE_MS);
            maskView.animate().alpha(1f).setDuration(dur / 3).start();
            columnView.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
                    .setStartDelay(dur / 3)
                    .setDuration(dur - dur / 3)
                    .setInterpolator(Motion.EMPHASIZED).start();
        });
    }

    /** 退场：内容缩小淡出（基准的 7/10）、遮罩在收尾段淡出，转场固定 0,0。 */
    private void closeWithAnimation() {
        if (closing) return;
        closing = true;
        long dur = Motion.duration(EXIT_BASE_MS);
        // 内容缩回淡出，遮罩不淡出、随窗口关闭一起消失，背景不会先没。
        maskView.animate().cancel();
        columnView.animate().alpha(0f).scaleX(0.97f).scaleY(0.97f)
                .translationY(Ui.dp(this, 16))
                .setDuration(dur).setInterpolator(Motion.ACCELERATE)
                .withEndAction(() -> {
                    finish();
                    overridePendingTransition(0, 0);
                }).start();
    }

    /** 应用内查看：只包含当前游戏的截图，左右滑动用系统滚动。 */
    private void openViewer(long shotId) {
        if (shots.isEmpty()) return;
        int start = 0;
        for (int i = 0; i < shots.size(); i++) {
            if (shots.get(i).id == shotId) {
                start = i;
                break;
            }
        }
        viewer.bind(shots, start);
        viewer.show();
    }

    /** 清理上次分享留下的临时 JPEG，避免缓存目录无限膨胀。 */
    private void clearOldShareFiles() {
        File dir = getCacheDir();
        if (dir == null) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            String n = f.getName();
            if (n.startsWith("screenshot-share") && n.endsWith(".jpg")) {
                f.delete();
            }
        }
    }

    /** 分享查看器里的当前图（缓存 JPEG + ShareProvider）。 */
    private void shareCurrentShot() {
        Screenshots.Shot shot = viewer.currentShot();
        if (shot == null) return;
        toast("正在准备图片…");
        io.execute(() -> {
            Bitmap bitmap = ShotThumbs.getFull(this, shot, 2000);
            if (bitmap == null) {
                runOnUiThread(() -> toast("读不到这张图片"));
                return;
            }
            clearOldShareFiles();
            File file = new File(getCacheDir(), "screenshot-share.jpg");
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(file)) {
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out);
            } catch (Throwable t) {
                runOnUiThread(() -> toast("准备图片失败"));
                return;
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                Intent send = new Intent(Intent.ACTION_SEND)
                        .setType("image/jpeg")
                        .putExtra(Intent.EXTRA_STREAM,
                                Uri.parse("content://com.dsh.gamedock.share/screenshot-share.jpg"))
                        .putExtra(Intent.EXTRA_TITLE, shot.name)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try {
                    startActivity(Intent.createChooser(send, "分享截图"));
                } catch (Throwable t) {
                    toast("没有可以分享的应用");
                }
            });
        });
    }

    /** 删除查看器里的当前图。 */
    private void deleteCurrentShot() {
        final Screenshots.Shot shot = viewer.currentShot();
        if (shot == null) return;
        if (!hasFileAccess()) {
            new M3Dialog(this, theme, "需要文件访问权限",
                    "允许游迹访问手机文件后，删除截图只需在这里确认一次，不会再弹出系统确认框。",
                    "取消", "去开启", theme.primary, () -> {
                        try {
                            startActivity(new Intent(
                                    android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                    Uri.parse("package:" + getPackageName())));
                        } catch (Throwable t) {
                            try {
                                startActivity(new Intent(android.provider.Settings
                                        .ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                            } catch (Throwable ignored) {
                                toast("无法打开权限设置");
                            }
                        }
                    }).show();
            return;
        }
        new M3Dialog(this, theme, "删除这张截图？", "将从相册中永久删除，无法恢复。",
                "取消", "删除", theme.error, () -> io.execute(() -> {
            int deleted;
            boolean permError = false;
            try {
                deleted = getContentResolver().delete(shot.uri(), null, null);
            } catch (Throwable t) {
                deleted = 0;
                permError = true;
            }
            final int count = deleted;
            final boolean noPerm = permError;
            if (count > 0) Screenshots.invalidate();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (count > 0) {
                    if (!viewer.removeCurrent()) {
                        // 删光了：带退出动画回到详情页，并让详情页刷新隐藏截图入口。
                        setResult(RESULT_OK);
                        viewer.dismiss();
                        closeWithAnimation();
                        return;
                    }
                    // 还有图：留在查看器里滑到相邻一张，不退回列表；
                    // 同时标记结果，回到详情页时刷新截图卡（避免残留已删除的图）。
                    setResult(RESULT_OK);
                    toast("已删除");
                    lastSignature = "";
                } else {
                    toast(noPerm ? "删除失败：没有文件访问权限" : "删除失败");
                }
            });
        })).show();
    }

    private void load(boolean refresh) {
        if (!Screenshots.hasPermission(this)) {
            renderPermission();
            return;
        }
        final int token = ++loadToken;
        io.execute(() -> {
            List<Screenshots.Group> groups = Screenshots.load(this, refresh);
            ArrayList<Screenshots.Shot> all = new ArrayList<>();
            for (Screenshots.Group group : groups) {
                if (pkg == null ? group.pkg == null : pkg.equals(group.pkg)) {
                    all.addAll(group.shots);
                }
            }
            all.sort((a, b) -> Long.compare(b.date, a.date));
            runOnUiThread(() -> {
                if (token != loadToken) return;
                shots.clear();
                shots.addAll(all);
                visibleShotLimit = PAGE_SIZE;
                render();
            });
        });
    }

    private void renderPermission() {
        lastSignature = "";
        content.removeAllViews();
        subtitle.setText("截图");
        LinearLayout card = Ui.column(this);
        card.setBackground(Ui.card(this, theme));
        card.setPadding(Ui.dp(this, 18), Ui.dp(this, 18), Ui.dp(this, 18), Ui.dp(this, 18));
        card.addView(Ui.text(this, "需要相册权限", 15f, theme.onSurface, Typeface.BOLD));
        TextView body = Ui.text(this,
                "读相册是为了找出游戏截屏和游戏保存的图片；不会上传。",
                13f, theme.onSurfaceVariant, Typeface.NORMAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Ui.dp(this, 8);
        card.addView(body, blp);
        com.dsh.gamedock.ui.widget.M3Button grant = new com.dsh.gamedock.ui.widget.M3Button(
                this, theme, "授权查看截图", Icons.of("lock"),
                com.dsh.gamedock.ui.widget.M3Button.TONAL);
        grant.setOnClickListener(v -> requestPermission());
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 52));
        glp.topMargin = Ui.dp(this, 16);
        card.addView(grant, glp);
        content.addView(card);
    }

    private void requestPermission() {
        if (requesting) return;
        requesting = true;
        Screenshots.request(this, REQ_SHOTS);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_SHOTS) {
            requesting = false;
            load(true);
        }
    }

    private void render() {
        int total = shots.size();
        String zoomText = zoomLevel == 0 ? "按天" : (zoomLevel == 1 ? "按月" : "按年");
        subtitle.setText(selecting
                ? "已选 " + selected.size() + " 张"
                : total + " 张截图 · " + zoomText + " · 长按可批量选择");
        StringBuilder signature = new StringBuilder();
        for (Screenshots.Shot shot : shots) signature.append(shot.id).append(',');
        String next = visibleShotLimit + "/" + zoomLevel + ":" + signature;
        if (next.equals(lastSignature) && content.getChildCount() > 0) return;
        lastSignature = next;
        rebuild();
    }

    private void rebuild() {
        int keepScroll = scroll.getScrollY();
        content.removeAllViews();
        markers.clear();
        cells.clear();
        if (shots.isEmpty()) {
            renderEmpty();
            return;
        }
        int columns = columnsForZoom();
        int size = thumbSize(columns);
        int gap = Ui.dp(this, 6);
        long currentKey = Long.MIN_VALUE;
        LinearLayout card = null;
        LinearLayout row = null;
        int inRow = 0;
        int shown = Math.min(visibleShotLimit, shots.size());
        for (int index = 0; index < shown; index++) {
            Screenshots.Shot shot = shots.get(index);
            long key = keyFor(shot.date);
            if (key != currentKey) {
                currentKey = key;
                card = Ui.column(this);
                card.setTag("group:" + key);
                TextView head = Ui.text(this, labelFor(key), 15f, theme.onSurface,
                        Typeface.BOLD);
                head.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 4));
                card.addView(head);
                content.addView(card, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
                inRow = 0;
                row = null;
            }
            if (inRow % columns == 0) {
                row = Ui.row(this);
                row.setPadding(0, Ui.dp(this, 6), 0, 0);
                card.addView(row);
            }
            View cell = thumbCell(shot, size);
            int cellHeight = size + (zoomLevel == 0 ? Ui.dp(this, 16) : 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, cellHeight);
            if (inRow % columns > 0) lp.leftMargin = gap;
            row.addView(cell, lp);
            inRow++;
        }
        if (shown < shots.size()) {
            com.dsh.gamedock.ui.widget.M3Button more =
                    new com.dsh.gamedock.ui.widget.M3Button(this, theme,
                            "加载更多（还有 " + (shots.size() - shown) + " 张）",
                            Icons.of("expand"),
                            com.dsh.gamedock.ui.widget.M3Button.TONAL);
            more.setOnClickListener(v -> {
                visibleShotLimit += PAGE_SIZE;
                rebuild();
            });
            LinearLayout.LayoutParams moreLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 52));
            moreLp.topMargin = Ui.dp(this, 16);
            moreLp.bottomMargin = Ui.dp(this, 12);
            content.addView(more, moreLp);
        }
        if (keepScroll > 0) scroll.post(() -> scroll.scrollTo(0, keepScroll));
        if (pendingJumpKey != Long.MIN_VALUE) {
            final long key = pendingJumpKey;
            pendingJumpKey = Long.MIN_VALUE;
            scroll.post(() -> {
                for (int i = 0; i < content.getChildCount(); i++) {
                    View v = content.getChildAt(i);
                    if (("group:" + key).equals(v.getTag())) {
                        scroll.scrollTo(0, v.getTop());
                        return;
                    }
                }
                toast("这一天没有截图");
            });
        }
    }

    private long keyFor(long ts) {
        java.time.LocalDate d = java.time.Instant.ofEpochMilli(ts)
                .atZone(java.time.ZoneId.systemDefault()).toLocalDate();
        if (zoomLevel == 0) return d.toEpochDay();
        if (zoomLevel == 1) return d.getYear() * 100L + d.getMonthValue();
        return d.getYear();
    }

    private String labelFor(long key) {
        if (zoomLevel == 0) {
            java.time.LocalDate d = java.time.LocalDate.ofEpochDay(key);
            String[] week = {"一", "二", "三", "四", "五", "六", "日"};
            return d.getMonthValue() + "月" + d.getDayOfMonth() + "日 · 周"
                    + week[d.getDayOfWeek().getValue() - 1];
        }
        if (zoomLevel == 1) return (key / 100) + "年" + (key % 100) + "月";
        return key + "年";
    }

    private int columnsForZoom() {
        return zoomLevel == 0 ? 3 : (zoomLevel == 1 ? 4 : 5);
    }

    private void setZoomLevel(int level) {
        if (level < 0 || level > 2 || level == zoomLevel) return;
        zoomLevel = level;
        lastSignature = "";
        rebuild();
        toast(level == 0 ? "按天" : (level == 1 ? "按月" : "按年"));
    }

    private void showDatePicker() {
        java.util.Set<java.time.LocalDate> marked = new java.util.HashSet<>();
        for (Screenshots.Shot shot : shots) {
            marked.add(java.time.Instant.ofEpochMilli(shot.date)
                    .atZone(java.time.ZoneId.systemDefault()).toLocalDate());
        }
        new com.dsh.gamedock.ui.widget.CalendarDialog(this, theme, marked,
                (year, month, day) -> jumpToDate(year, month, day)).show();
    }

    private void jumpToDate(int year, int month, int day) {
        if (zoomLevel != 0) {
            zoomLevel = 0;
            lastSignature = "";
        }
        pendingJumpKey = java.time.LocalDate.of(year, month, day).toEpochDay();
        for (int i = 0; i < shots.size(); i++) {
            if (keyFor(shots.get(i).date) == pendingJumpKey && i >= visibleShotLimit) {
                visibleShotLimit = i + PAGE_SIZE;
                break;
            }
        }
        rebuild();
    }

    private void renderEmpty() {
        LinearLayout card = Ui.column(this);
        card.setBackground(Ui.card(this, theme));
        card.setPadding(Ui.dp(this, 18), Ui.dp(this, 18), Ui.dp(this, 18), Ui.dp(this, 18));
        card.addView(Ui.text(this, "没有这个游戏的截图", 15f, theme.onSurface, Typeface.BOLD));
        card.addView(Ui.text(this,
                "相册里没有能确认属于这个游戏的截屏或图片。",
                13f, theme.onSurfaceVariant, Typeface.NORMAL));
        content.addView(card);
    }

    private View thumbCell(Screenshots.Shot shot, int size) {
        LinearLayout wrapper = Ui.column(this);
        FrameLayout cell = new FrameLayout(this);
        cell.setBackground(Ui.rounded(this, theme.surfaceContainerHighest, M3E.SHAPE_S));
        cell.setClipToOutline(true);
        ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cell.addView(image, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ShotThumbs.load(image, shot, size);

        View marker = selectionMarker();
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(
                Ui.dp(this, 24), Ui.dp(this, 24), Gravity.TOP | Gravity.END);
        mlp.topMargin = Ui.dp(this, 6);
        mlp.rightMargin = Ui.dp(this, 6);
        cell.addView(marker, mlp);
        marker.setVisibility(selecting ? View.VISIBLE : View.GONE);
        markers.put(shot.id, marker);
        cells.put(shot.id, cell);
        applyMarker(shot.id, selected.contains(shot.id));

        cell.setClickable(true);
        cell.setFocusable(true);
        cell.setContentDescription("查看截图");
        cell.setOnClickListener(v -> {
            if (selecting) toggleSelect(shot.id);
            else openViewer(shot.id);
        });
        cell.setOnLongClickListener(v -> {
            if (!selecting) {
                setSelecting(true);
                toggleSelect(shot.id);
            }
            return true;
        });
        wrapper.addView(cell, new LinearLayout.LayoutParams(size, size));
        if (zoomLevel == 0) {
            TextView time = Ui.text(this, timeOf(shot.date), 10f,
                    theme.onSurfaceVariant, Typeface.NORMAL);
            time.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = Ui.dp(this, 2);
            wrapper.addView(time, tlp);
        }
        return wrapper;
    }

    private String timeOf(long ts) {
        return java.time.Instant.ofEpochMilli(ts).atZone(java.time.ZoneId.systemDefault())
                .format(TIME_FMT);
    }

    private View selectionMarker() {
        FrameLayout mark = new FrameLayout(this);
        ImageView check = new ImageView(this);
        check.setImageResource(R.drawable.ic_check_circle);
        check.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        mark.addView(check, new FrameLayout.LayoutParams(
                Ui.dp(this, 16), Ui.dp(this, 16), Gravity.CENTER));
        return mark;
    }

    private void applyMarker(long id, boolean checked) {
        View marker = markers.get(id);
        if (marker == null) return;
        FrameLayout mark = (FrameLayout) marker;
        ImageView check = (ImageView) mark.getChildAt(0);
        mark.setBackground(Ui.rounded(this, checked ? theme.primary : 0x66000000,
                M3E.SHAPE_FULL));
        check.setColorFilter(checked ? theme.onPrimary : 0x00FFFFFF);
    }

    private void toggleSelect(long id) {
        if (selected.contains(id)) selected.remove(id);
        else selected.add(id);
        applyMarker(id, selected.contains(id));
        updateSelectionUi();
        updateSubtitle();
    }

    private void updateSubtitle() {
        String zoomText = zoomLevel == 0 ? "按天" : (zoomLevel == 1 ? "按月" : "按年");
        subtitle.setText(selecting ? "已选 " + selected.size() + " 张"
                : shots.size() + " 张截图 · " + zoomText + " · 长按可批量选择");
    }

    private void setSelecting(boolean on) {
        selecting = on;
        cancelButton.setVisibility(on ? View.VISIBLE : View.GONE);
        dateButton.setVisibility(on ? View.GONE : View.VISIBLE);
        selectAllButton.setVisibility(on ? View.VISIBLE : View.GONE);
        shareButton.setVisibility(on ? View.VISIBLE : View.GONE);
        deleteButton.setVisibility(on ? View.VISIBLE : View.GONE);
        if (!on) selected.clear();
        // 原地切换已有角标显隐，不必销毁并重建整页上百张缩略图。
        int vis = on ? View.VISIBLE : View.GONE;
        for (java.util.Map.Entry<Long, View> entry : markers.entrySet()) {
            entry.getValue().setVisibility(vis);
            if (!on) applyMarker(entry.getKey(), false);
        }
        updateSelectionUi();
        updateSubtitle();
    }

    private void updateSelectionUi() {
        int count = selected.size();
        boolean enabled = count > 0;
        shareButton.setAlpha(enabled ? 1f : 0.4f);
        deleteButton.setAlpha(enabled ? 1f : 0.4f);
        shareButton.setEnabled(enabled);
        deleteButton.setEnabled(enabled);
        selectAllButton.setText(count >= shots.size() && !shots.isEmpty() ? "取消全选" : "全选");
        selectAllButton.setAlpha(shots.isEmpty() ? 0.4f : 1f);
    }

    private void toggleSelectAll() {
        if (shots.isEmpty()) return;
        if (selected.size() >= shots.size()) {
            selected.clear();
        } else {
            for (Screenshots.Shot shot : shots) selected.add(shot.id);
        }
        for (Screenshots.Shot shot : shots) {
            applyMarker(shot.id, selected.contains(shot.id));
        }
        updateSelectionUi();
        updateSubtitle();
    }

    private boolean hasFileAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            return android.os.Environment.isExternalStorageManager();
        }
        return true;
    }

    private void confirmDeleteSelected() {
        if (selected.isEmpty()) return;
        if (!hasFileAccess()) {
            new M3Dialog(this, theme, "需要文件访问权限",
                    "允许游迹访问手机文件后，删除截图只需在这里确认一次，不会再弹出系统确认框。",
                    "取消", "去开启", theme.primary, () -> {
                        try {
                            startActivity(new Intent(
                                    android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                    Uri.parse("package:" + getPackageName())));
                        } catch (Throwable t) {
                            try {
                                startActivity(new Intent(android.provider.Settings
                                        .ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                            } catch (Throwable ignored) {
                                toast("无法打开权限设置");
                            }
                        }
                    }).show();
            return;
        }
        new M3Dialog(this, theme, "删除 " + selected.size() + " 张截图？",
                "将从相册中永久删除，无法恢复。", "取消", "删除", theme.error,
                this::deleteSelectedNow).show();
    }

    private void deleteSelectedNow() {
        final ArrayList<Long> ids = new ArrayList<>(selected);
        boolean animated = false;
        for (long id : ids) {
            View cell = cells.get(id);
            if (cell == null) continue;
            animated = true;
            cell.animate().scaleX(0.72f).scaleY(0.72f).alpha(0f)
                    .setDuration(Motion.duration(170)).setInterpolator(Motion.ACCELERATE)
                    .start();
        }
        mainHandler.postDelayed(() -> doDeleteSelected(ids),
                animated ? Motion.duration(190) : 0);
    }

    private void doDeleteSelected(List<Long> ids) {
        final ArrayList<Screenshots.Shot> targets = new ArrayList<>();
        for (long id : ids) {
            Screenshots.Shot shot = findShot(id);
            if (shot != null) targets.add(shot);
        }
        io.execute(() -> {
            int removed = 0;
            final java.util.HashSet<Long> deletedIds = new java.util.HashSet<>();
            for (Screenshots.Shot shot : targets) {
                try {
                    if (getContentResolver().delete(shot.uri(), null, null) > 0) {
                        removed++;
                        deletedIds.add(shot.id);
                    }
                } catch (Throwable ignored) {
                    // 单张失败不影响其它。
                }
            }
            if (removed > 0) Screenshots.invalidate();
            final int removedCount = removed;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                for (int i = shots.size() - 1; i >= 0; i--) {
                    if (deletedIds.contains(shots.get(i).id)) shots.remove(i);
                }
                selected.clear();
                setSelecting(false);
                if (shots.isEmpty()) {
                    setResult(RESULT_OK);
                    closeWithAnimation();
                    return;
                }
                if (removedCount > 0) setResult(RESULT_OK);
                lastSignature = "";
                rebuild();
                if (removedCount > 0) toast("已删除 " + removedCount + " 张截图");
                else if (!targets.isEmpty()) toast("删除失败：没有文件访问权限");
            });
        });
    }

    /** 批量分享：同样先把图片压缩写入缓存，避免系统分享面板预览黑图。 */
    private void shareSelected() {
        if (selected.isEmpty()) return;
        final ArrayList<Screenshots.Shot> targets = new ArrayList<>();
        for (long id : selected) {
            Screenshots.Shot shot = findShot(id);
            if (shot != null) targets.add(shot);
        }
        if (targets.isEmpty()) return;
        toast("正在准备 " + targets.size() + " 张图片…");
        io.execute(() -> {
            clearOldShareFiles();
            final ArrayList<Uri> uris = new ArrayList<>();
            for (int i = 0; i < targets.size(); i++) {
                Bitmap bitmap = ShotThumbs.getFull(this, targets.get(i), 2000);
                if (bitmap == null) continue;
                File file = new File(getCacheDir(), "screenshot-share-" + i + ".jpg");
                try (java.io.FileOutputStream out = new java.io.FileOutputStream(file)) {
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out);
                    uris.add(Uri.parse("content://com.dsh.gamedock.share/"
                            + "screenshot-share-" + i + ".jpg"));
                } catch (Throwable ignored) {
                    // 单张失败就跳过。
                }
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (uris.isEmpty()) {
                    toast("准备图片失败");
                    return;
                }
                Intent send = new Intent(Intent.ACTION_SEND_MULTIPLE)
                        .setType("image/jpeg")
                        .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try {
                    startActivity(Intent.createChooser(send, "分享截图"));
                } catch (Throwable t) {
                    toast("没有可以分享的应用");
                }
            });
        });
    }

    private Screenshots.Shot findShot(long id) {
        for (Screenshots.Shot shot : shots) {
            if (shot.id == id) return shot;
        }
        return null;
    }

    private void toast(String message) {
        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onBackPressed() {
        if (viewer != null && viewer.getVisibility() == View.VISIBLE) {
            viewer.dismiss();
            return;
        }
        if (selecting) {
            setSelecting(false);
            return;
        }
        closeWithAnimation();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try {
            getContentResolver().unregisterContentObserver(observer);
        } catch (Throwable ignored) {
            // 已注销。
        }
        mainHandler.removeCallbacksAndMessages(null);
        if (viewer != null) viewer.dispose();
        io.shutdownNow();
    }

    private int thumbSize(int columns) {
        int screen = getResources().getDisplayMetrics().widthPixels;
        int padding = Ui.dp(this, 16) * 2;
        int gap = Ui.dp(this, 6) * (columns - 1);
        return Math.max(Ui.dp(this, 56), (screen - padding - gap) / columns);
    }
}
