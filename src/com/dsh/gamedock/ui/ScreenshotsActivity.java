package com.dsh.gamedock.ui;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.dsh.gamedock.R;
import com.dsh.gamedock.core.Game;
import com.dsh.gamedock.core.TimeText;
import com.dsh.gamedock.data.Db;
import com.dsh.gamedock.data.Screenshots;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.ui.widget.M3Dialog;
import com.dsh.gamedock.ui.widget.ZoomableImageView;
import com.dsh.gamedock.util.ShotThumbs;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 截图查看：双击/双指缩放、放大后拖动、单击切换界面、左右滑动翻页；
 * 顶栏分享与删除，底栏显示时间、尺寸、大小与文件名。
 */
public final class ScreenshotsActivity extends Activity {

    public static final String EXTRA_PKG = "pkg";
    /** 打开时定位到的那一张（截图 id）。 */
    public static final String EXTRA_SHOT = "shot";
    /** 缩略图在屏幕上的矩形（left, top, width, height），退出时缩回这里。 */
    public static final String EXTRA_BOUNDS = "bounds";
    /** 共享元素名：列表/详情的缩略图与全屏图片同名，由系统做放大/缩回转场。 */
    public static final String SHARED_NAME = "shot";

    private final ExecutorService io = Executors.newFixedThreadPool(2);
    private final ArrayList<Screenshots.Shot> shots = new ArrayList<>();
    private Theme theme;
    private ZoomableImageView image;
    /** 翻页时显示相邻的一张。 */
    private ImageView neighbor;
    private int neighborIndex = -1;
    /** 拖动起点：上一次翻页动画被打断时保留当前平移，避免拖回 0 跳动。 */
    private float dragBaseX;
    private boolean draggingLayer;
    /** 拖动期间用的低清采样宽度，松手后换回高清。 */
    private int lowPx;
    private LinearLayout topBar;
    private LinearLayout bottomBar;
    private TextView counter;
    private TextView titleText;
    private TextView timeText;
    private TextView metaText;
    private TextView nameText;
    private String pkg;
    private String gameTitle = "截图";
    private FrameLayout rootView;
    private boolean entered;
    private boolean awaitingAccess;
    private int index;
    private int loadToken;
    private boolean barsVisible = true;
    private boolean closing;

    /** 从缩略图处打开：缩略图作为共享元素放大到全屏（系统相册式），返回时缩回。 */
    public static void open(Context context, String pkg, long shotId, View origin) {
        Intent intent = new Intent(context, ScreenshotsActivity.class)
                .putExtra(EXTRA_PKG, pkg)
                .putExtra(EXTRA_SHOT, shotId);
        if (!(context instanceof Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return;
        }
        Activity activity = (Activity) context;
        Bundle options = null;
        if (origin != null && origin.getWidth() > 0 && origin.getHeight() > 0) {
            try {
                origin.setTransitionName(SHARED_NAME);
                options = ActivityOptions.makeSceneTransitionAnimation(
                        activity, origin, SHARED_NAME).toBundle();
            } catch (Throwable ignored) {
                options = null;
            }
        }
        activity.startActivity(intent, options);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().requestFeature(Window.FEATURE_ACTIVITY_TRANSITIONS);
        theme = Theme.get(this);
        pkg = getIntent().getStringExtra(EXTRA_PKG);
        if (pkg != null) {
            Game game = Db.get(this).gameMap().get(pkg);
            if (game != null && !game.title.isEmpty()) gameTitle = game.title;
        }
        setupWindow();

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        setContentView(root);
        rootView = root;

        image = new ZoomableImageView(this);
        image.setTransitionName(SHARED_NAME);
        image.setTouchEnabled(false);
        image.setListener(new ZoomableImageView.Listener() {
            @Override
            public void onDragStart() {
                image.animate().cancel();
                neighbor.animate().cancel();
                // 保留当前平移作为拖动基准：动画中途再拖不会跳回 0。
                dragBaseX = image.getTranslationX();
                neighborIndex = -1;
                neighbor.setVisibility(View.GONE);
                neighbor.setTranslationX(0);
                dropDragLayers();
                // 拖动期间改用低清图，减小每帧绘制量。
                if (lowPx > 0 && index >= 0 && index < shots.size()) {
                    Bitmap low = ShotThumbs.peek(shots.get(index).id, lowPx);
                    if (low != null) image.setImageBitmap(low);
                }
            }

            @Override
            public void onDrag(float dx) {
                if (!draggingLayer) {
                    draggingLayer = true;
                    // 拖动时把两张全屏图放进硬件图层，平移不再逐帧重绘位图。
                    image.setLayerType(View.LAYER_TYPE_HARDWARE, null);
                    neighbor.setLayerType(View.LAYER_TYPE_HARDWARE, null);
                }
                dragTo(dragBaseX + dx);
            }

            @Override
            public void onDragEnd(float dx, float velocityX) {
                endDrag(dx, velocityX);
            }

            @Override
            public void onTap() {
                toggleBars();
            }
        });
        root.addView(image, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        neighbor = new ImageView(this);
        neighbor.setScaleType(ImageView.ScaleType.FIT_CENTER);
        neighbor.setVisibility(View.GONE);
        root.addView(neighbor, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        topBar = buildTopBar();
        root.addView(topBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP));

        bottomBar = buildBottomBar();
        root.addView(bottomBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM));

        Ui.listenInsets(root, (top, bottom) -> {
            topBar.setPadding(Ui.dp(this, 10), top + Ui.dp(this, 8), Ui.dp(this, 10),
                    Ui.dp(this, 8));
            bottomBar.setPadding(Ui.dp(this, 20), Ui.dp(this, 14), Ui.dp(this, 20),
                    bottom + Ui.dp(this, 16));
        });

        // 共享元素转场要等首帧图片就绪再开始，否则会先放大一块空白。
        postponeEnterTransition();
        loadShots();
    }

    private void setupWindow() {
        Window window = getWindow();
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false);
            android.view.WindowInsetsController controller =
                    window.getDecorView().getWindowInsetsController();
            if (controller != null) {
                // 黑底看图：状态栏/导航栏图标固定白色。
                controller.setSystemBarsAppearance(0,
                        android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            }
        } else {
            window.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
    }

    private LinearLayout buildTopBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 8));
        bar.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x99000000, 0x00000000}));

        View back = circleButton(R.drawable.ic_arrow_back, "返回", this::closeActivity);
        bar.addView(back, new LinearLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 42)));

        // 计数做成居中的胶囊，比裸文字更清楚，也不跟按钮挤在一起。
        LinearLayout center = Ui.row(this);
        center.setGravity(Gravity.CENTER);
        counter = Ui.text(this, "", 13f, Color.WHITE, Typeface.BOLD);
        counter.setGravity(Gravity.CENTER);
        counter.setPadding(Ui.dp(this, 14), Ui.dp(this, 5),
                Ui.dp(this, 14), Ui.dp(this, 5));
        counter.setBackground(Ui.rounded(this, 0x59000000, M3E.SHAPE_FULL));
        center.addView(counter);
        bar.addView(center, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        View share = circleButton(R.drawable.ic_share, "分享", this::share);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                Ui.dp(this, 42), Ui.dp(this, 42));
        slp.leftMargin = Ui.dp(this, 8);
        bar.addView(share, slp);
        View delete = circleButton(R.drawable.ic_delete, "删除", this::confirmDelete);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                Ui.dp(this, 42), Ui.dp(this, 42));
        dlp.leftMargin = Ui.dp(this, 8);
        bar.addView(delete, dlp);
        return bar;
    }

    private LinearLayout buildBottomBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setPadding(Ui.dp(this, 20), Ui.dp(this, 12), Ui.dp(this, 20), Ui.dp(this, 16));
        bar.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{0x99000000, 0x00000000}));

        // 主行：游戏名占满、时间靠右。
        LinearLayout head = Ui.row(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        titleText = Ui.text(this, gameTitle, 15f, Color.WHITE, Typeface.BOLD);
        titleText.setMaxLines(1);
        titleText.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(titleText, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        timeText = Ui.text(this, "", 12f, 0xCCFFFFFF, Typeface.NORMAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = Ui.dp(this, 10);
        head.addView(timeText, tlp);
        bar.addView(head);

        // 次行：尺寸与大小。
        metaText = Ui.text(this, "", 11f, 0x99FFFFFF, Typeface.NORMAL);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = Ui.dp(this, 4);
        bar.addView(metaText, mlp);

        // 第三行：文件名（太长就中间省略）。
        nameText = Ui.text(this, "", 10.5f, 0x66FFFFFF, Typeface.NORMAL);
        nameText.setSingleLine(true);
        nameText.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = Ui.dp(this, 2);
        bar.addView(nameText, nlp);
        return bar;
    }

    /** 首次进入的操作提示：左右滑动切换、双击缩放。 */
    private void showGestureHint() {
        final TextView hint = Ui.text(this, "左右滑动切换 · 双击缩放", 12f, 0xE6FFFFFF,
                Typeface.NORMAL);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(Ui.dp(this, 16), Ui.dp(this, 7), Ui.dp(this, 16), Ui.dp(this, 7));
        hint.setBackground(Ui.rounded(this, 0x59000000, M3E.SHAPE_FULL));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = Ui.dp(this, 116);
        rootView.addView(hint, lp);
        hint.setAlpha(0f);
        hint.animate().alpha(1f).setDuration(Motion.duration(160)).start();
        hint.postDelayed(() -> hint.animate().alpha(0f)
                .setDuration(Motion.duration(220))
                .withEndAction(() -> {
                    try {
                        rootView.removeView(hint);
                    } catch (Throwable ignored) {
                        // 已经移除。
                    }
                }).start(), 2800);
    }

    private View circleButton(int iconRes, String description, Runnable action) {
        FrameLayout frame = new FrameLayout(this);
        frame.setBackground(Ui.rounded(this, 0x59000000, M3E.SHAPE_FULL));
        frame.setClickable(true);
        frame.setFocusable(true);
        frame.setContentDescription(description);
        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(Color.WHITE);
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        frame.addView(icon, new FrameLayout.LayoutParams(
                Ui.dp(this, 20), Ui.dp(this, 20), Gravity.CENTER));
        frame.setOnClickListener(v -> action.run());
        return frame;
    }

    private void loadShots() {
        final String targetPkg = pkg;
        final long shotId = getIntent().getLongExtra(EXTRA_SHOT, -1L);
        io.execute(() -> {
            List<Screenshots.Group> groups = Screenshots.load(this, false);
            ArrayList<Screenshots.Shot> all = new ArrayList<>();
            for (Screenshots.Group group : groups) {
                if (targetPkg == null ? group.pkg == null : targetPkg.equals(group.pkg)) {
                    all.addAll(group.shots);
                }
            }
            all.sort((a, b) -> Long.compare(b.date, a.date));
            int start = 0;
            if (shotId >= 0) {
                for (int i = 0; i < all.size(); i++) {
                    if (all.get(i).id == shotId) {
                        start = i;
                        break;
                    }
                }
            }
            final int first = start;
            runOnUiThread(() -> {
                shots.clear();
                shots.addAll(all);
                if (shots.isEmpty()) {
                    finish();
                    return;
                }
                index = Math.max(0, Math.min(shots.size() - 1, first));
                show(index, false);
            });
        });
    }

    /** 拖动中：主图跟手，相邻图贴在旁边；到头了给阻尼。 */
    private void dragTo(float position) {
        if (closing || shots.size() < 2) return;
        int width = image.getWidth() > 0 ? image.getWidth()
                : getResources().getDisplayMetrics().widthPixels;
        int target = position < 0 ? index + 1 : index - 1;
        boolean canGo = target >= 0 && target < shots.size();
        if (!canGo) {
            // 第一张往右 / 最后一张往左：只跟一半，松手回弹。
            image.setTranslationX(position * 0.55f);
            neighbor.setVisibility(View.GONE);
            return;
        }
        image.setTranslationX(position);
        if (neighborIndex != target) {
            neighborIndex = target;
            loadNeighbor(target);
        }
        neighbor.setTranslationX(position + (position < 0 ? width : -width));
        if (neighbor.getVisibility() != View.VISIBLE) neighbor.setVisibility(View.VISIBLE);
    }

    /**
     * 松手：位移超过 1/5 屏宽、或者甩得快（>900px/s）就翻页，否则回弹。
     * 翻页时长按剩余距离和甩动速度算，甩得越快收得越快，接近系统相册的手感。
     */
    private void endDrag(float dx, float velocityX) {
        if (closing) return;
        float position = dragBaseX + dx;
        int width = image.getWidth() > 0 ? image.getWidth()
                : getResources().getDisplayMetrics().widthPixels;
        int target = position < 0 ? index + 1 : index - 1;
        boolean canGo = target >= 0 && target < shots.size();
        float speed = Math.abs(velocityX);
        boolean go = canGo && (Math.abs(position) > width / 5f || speed > 900f);
        if (go) {
            float to = position < 0 ? -width : width;
            float remaining = Math.abs(to - position);
            long dur = (long) Math.max(90,
                    Math.min(320, remaining / Math.max(speed, 380f) * 1000f));
            image.animate().translationX(to).setDuration(dur)
                    .setInterpolator(Motion.EMPHASIZED).start();
            neighbor.animate().translationX(0).setDuration(dur)
                    .setInterpolator(Motion.EMPHASIZED)
                    .withEndAction(() -> {
                        dropDragLayers();
                        finishFlip(target);
                    }).start();
        } else {
            long dur = Motion.duration(200);
            image.animate().translationX(0).setDuration(dur)
                    .setInterpolator(Motion.EMPHASIZED).start();
            neighbor.animate().translationX(position < 0 ? width : -width).setDuration(dur)
                    .setInterpolator(Motion.EMPHASIZED)
                    .withEndAction(() -> {
                        dropDragLayers();
                        neighborIndex = -1;
                        neighbor.setVisibility(View.GONE);
                        neighbor.setTranslationX(0);
                        restoreHighRes(index);
                    }).start();
        }
    }

    /** 把主图换回高清（同一张图，位置不变，不会闪现）。 */
    private void restoreHighRes(final int position) {
        if (position < 0 || position >= shots.size()) return;
        final Screenshots.Shot shot = shots.get(position);
        final int maxPx = Math.max(getResources().getDisplayMetrics().widthPixels,
                getResources().getDisplayMetrics().heightPixels);
        io.execute(() -> {
            final Bitmap hd = ShotThumbs.getFull(this, shot, maxPx);
            runOnUiThread(() -> {
                if (closing || index != position || hd == null) return;
                image.setImageBitmap(hd);
            });
        });
    }

    private void dropDragLayers() {
        if (!draggingLayer) return;
        draggingLayer = false;
        image.setLayerType(View.LAYER_TYPE_NONE, null);
        neighbor.setLayerType(View.LAYER_TYPE_NONE, null);
    }

    /** 翻页收尾：直接复用已经贴在旁边的图，避免再走 show() 的重新加载造成抽动。 */
    private void finishFlip(int target) {
        Bitmap next = null;
        if (neighbor.getDrawable() instanceof android.graphics.drawable.BitmapDrawable) {
            next = ((android.graphics.drawable.BitmapDrawable) neighbor.getDrawable()).getBitmap();
        }
        neighborIndex = -1;
        neighbor.setVisibility(View.GONE);
        neighbor.setTranslationX(0);
        if (next == null) {
            show(target, false);
            return;
        }
        index = target;
        image.setScaleX(1f);
        image.setScaleY(1f);
        image.setTranslationX(0);
        image.setImageBitmap(next);
        image.setAlpha(1f);
        updateLabels(target);
        final int maxPx = Math.max(getResources().getDisplayMetrics().widthPixels,
                getResources().getDisplayMetrics().heightPixels);
        lowPx = Math.max(480, maxPx / 3);
        restoreHighRes(target);
        io.execute(() -> preloadNeighbors(target, maxPx));
    }

    private void loadNeighbor(final int target) {
        final Screenshots.Shot shot = shots.get(target);
        final int maxPx = Math.max(getResources().getDisplayMetrics().widthPixels,
                getResources().getDisplayMetrics().heightPixels);
        // 拖动期间用低清图，先看缓存，没有再后台解。
        final int px = lowPx > 0 ? lowPx : maxPx;
        Bitmap cached = ShotThumbs.peek(shot.id, px);
        if (cached != null) {
            neighbor.setImageBitmap(cached);
            return;
        }
        io.execute(() -> {
            final Bitmap bitmap = ShotThumbs.getFull(this, shot, px);
            runOnUiThread(() -> {
                if (neighborIndex == target && bitmap != null) {
                    neighbor.setImageBitmap(bitmap);
                }
            });
        });
    }

    private void updateLabels(int position) {
        if (position < 0 || position >= shots.size()) return;
        Screenshots.Shot shot = shots.get(position);
        counter.setText((position + 1) + " / " + shots.size());
        timeText.setText(TimeText.dateTime(shot.date));
        metaText.setText((shot.width > 0 && shot.height > 0
                ? shot.width + "×" + shot.height + " · " : "")
                + TimeText.bytes(shot.size));
        nameText.setText(shot.name);
    }

    private void show(int position, boolean animate) {
        if (position < 0 || position >= shots.size()) return;
        index = position;
        neighborIndex = -1;
        neighbor.setVisibility(View.GONE);
        neighbor.setTranslationX(0);
        image.setTranslationX(0);
        image.setScaleX(1f);
        image.setScaleY(1f);
        final Screenshots.Shot shot = shots.get(position);
        updateLabels(position);
        if (entered) image.reset(false);

        final int token = ++loadToken;
        final int maxPx = Math.max(getResources().getDisplayMetrics().widthPixels,
                getResources().getDisplayMetrics().heightPixels);
        lowPx = Math.max(480, maxPx / 3);
        // 预先准备拖动用的低清图，拖动时直接换、不用等解码。
        io.execute(() -> ShotThumbs.getFull(this, shot, lowPx));
        // 翻页交接时缓存通常已就绪：直接显示，免得等异步加载闪一帧。
        Bitmap cached = ShotThumbs.peek(shot.id, maxPx);
        if (cached != null) {
            image.setImageBitmap(cached);
            image.setAlpha(1f);
        }
        io.execute(() -> preloadNeighbors(position, maxPx));
        io.execute(() -> {
            final Bitmap bitmap = ShotThumbs.getFull(this, shot, maxPx);
            preloadNeighbors(position, maxPx);
            runOnUiThread(() -> {
                if (token != loadToken || closing) return;
                if (bitmap != null) image.setImageBitmap(bitmap);
                if (!entered) {
                    entered = true;
                    startPostponedEnterTransition();
                    // 共享元素转场期间先别接手势，转场结束再开放拖动。
                    image.postDelayed(() -> image.setTouchEnabled(true),
                            Motion.duration(420));
                    image.postDelayed(ScreenshotsActivity.this::showGestureHint,
                            Motion.duration(600));
                } else if (bitmap != null) {
                    image.setAlpha(animate ? 0f : 1f);
                    image.animate().alpha(1f)
                            .setDuration(Motion.duration(animate ? 160 : 0)).start();
                }
            });
        });
    }

    private void preloadNeighbors(int position, int maxPx) {
        for (int delta : new int[]{-1, 1}) {
            int next = position + delta;
            if (next >= 0 && next < shots.size()) {
                ShotThumbs.getFull(this, shots.get(next), maxPx);
            }
        }
    }

    private void toggleBars() {
        barsVisible = !barsVisible;
        float target = barsVisible ? 1f : 0f;
        topBar.animate().alpha(target).setDuration(Motion.duration(180)).start();
        bottomBar.animate().alpha(target).setDuration(Motion.duration(180)).start();
    }

    /**
     * 分享：先把当前图解码、按最长边 2000 压成 JPEG 写进缓存，再用 ShareProvider 分享。
     * 直接传 MediaStore URI 时部分 ROM 的分享面板预览会黑图或方向不对。
     */
    private void share() {
        if (closing || shots.isEmpty()) return;
        final Screenshots.Shot shot = shots.get(index);
        toast("正在准备图片…");
        io.execute(() -> {
            Bitmap bitmap = ShotThumbs.getFull(this, shot, 2000);
            if (bitmap == null) {
                runOnUiThread(() -> toast("读不到这张图片"));
                return;
            }
            File file = new File(getCacheDir(), "screenshot-share.jpg");
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(file)) {
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out);
            } catch (Throwable t) {
                runOnUiThread(() -> toast("准备图片失败"));
                return;
            }
            final Uri uri = Uri.parse("content://com.dsh.gamedock.share/screenshot-share.jpg");
            runOnUiThread(() -> {
                Intent send = new Intent(Intent.ACTION_SEND)
                        .setType("image/jpeg")
                        .putExtra(Intent.EXTRA_STREAM, uri)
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

    /** 有「所有文件访问」权限时，删除不再走系统逐次确认。 */
    private boolean hasFileAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            return Environment.isExternalStorageManager();
        }
        return true;
    }

    private void confirmDelete() {
        if (closing || shots.isEmpty()) return;
        if (!hasFileAccess()) {
            showFileAccessDialog();
            return;
        }
        final Screenshots.Shot shot = shots.get(index);
        showDeleteDialog(shot);
    }

    /** 未授权时的引导：去系统设置开启「所有文件访问」。 */
    private void showFileAccessDialog() {
        new M3Dialog(this, theme, "需要文件访问权限",
                "允许游迹访问手机文件后，删除截图只需在这里确认一次，不会再弹出系统确认框。",
                "取消", "去开启", theme.primary, () -> {
                    awaitingAccess = true;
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
    }

    /** 删除确认：缩略图 + 文件名 + 永久删除提示，确认后直接删。 */
    private void showDeleteDialog(final Screenshots.Shot shot) {
        final Dialog dialog = new Dialog(this, R.style.Theme_GameDock_Dialog);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.rounded(this, theme.surfaceContainerHigh, M3E.SHAPE_XL));
        card.setPadding(Ui.dp(this, 24), Ui.dp(this, 24), Ui.dp(this, 24), Ui.dp(this, 12));

        int size = Ui.dp(this, 88);
        ImageView thumb = new ImageView(this);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.setBackground(Ui.rounded(this, theme.surfaceContainerHighest, M3E.SHAPE_S));
        thumb.setClipToOutline(true);
        ShotThumbs.load(thumb, shot, size * 2);
        card.addView(thumb, new LinearLayout.LayoutParams(size, size));

        TextView title = Ui.text(this, "删除这张截图？",
                M3E.TITLE_LARGE, theme.onSurface, Typeface.BOLD);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(this, 16);
        card.addView(title, tlp);

        TextView name = Ui.text(this, shot.name,
                M3E.BODY_SMALL, theme.onSurfaceVariant, Typeface.NORMAL);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = Ui.dp(this, 6);
        card.addView(name, nlp);

        TextView warn = Ui.text(this, "从此设备永久删除，无法恢复。",
                M3E.BODY_MEDIUM, theme.error, Typeface.NORMAL);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wlp.topMargin = Ui.dp(this, 10);
        card.addView(warn, wlp);

        LinearLayout actions = Ui.row(this);
        actions.setGravity(Gravity.END);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = Ui.dp(this, 18);
        card.addView(actions, alp);

        TextView cancel = dialogButton("取消", theme.primary, () -> dialog.dismiss());
        actions.addView(cancel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 44)));
        TextView delete = dialogButton("删除", theme.error, () -> {
            dialog.dismiss();
            deleteNow(shot);
        });
        actions.addView(delete, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 44)));

        dialog.setContentView(card);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.34f);
            window.setGravity(Gravity.CENTER);
            window.setWindowAnimations(0);
        }
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
    }

    private TextView dialogButton(String text, int color, Runnable action) {
        TextView view = Ui.text(this, text, M3E.LABEL_LARGE, color, Typeface.BOLD);
        view.setGravity(Gravity.CENTER);
        view.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), 0);
        view.setClickable(true);
        view.setFocusable(true);
        view.setBackground(Ui.circleRipple(theme, color));
        view.setOnClickListener(v -> action.run());
        return view;
    }

    private void deleteNow(final Screenshots.Shot shot) {
        try {
            int rows = getContentResolver().delete(shot.uri(), null, null);
            if (rows > 0) {
                afterDelete(shot);
                return;
            }
        } catch (Throwable ignored) {
            // 落到下面统一提示。
        }
        toast("删除失败：没有文件访问权限");
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (awaitingAccess && hasFileAccess()) {
            awaitingAccess = false;
            toast("文件访问权限已开启，可以删除截图了");
        }
    }

    private void afterDelete(Screenshots.Shot shot) {
        Screenshots.invalidate();
        int position = shots.indexOf(shot);
        if (position < 0) return;
        shots.remove(position);
        if (shots.isEmpty()) {
            closeActivity();
            return;
        }
        index = Math.min(position, shots.size() - 1);
        show(index, false);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onBackPressed() {
        closeActivity();
    }

    private void closeActivity() {
        if (closing) return;
        closing = true;
        image.setTouchEnabled(false);
        // 放大过就先回到 1 倍，再交给共享元素转场缩回缩略图。
        if (image.isZoomed()) {
            image.reset(false);
            image.post(this::finishAfterTransition);
        } else {
            finishAfterTransition();
        }
    }
}
