package com.dsh.gamedock.ui;

import android.app.Activity;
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
import com.dsh.gamedock.core.TimeText;
import com.dsh.gamedock.data.Screenshots;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.ui.widget.M3Dialog;
import com.dsh.gamedock.ui.widget.ZoomableImageView;
import com.dsh.gamedock.util.ShotThumbs;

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
    /** 进入/退出动画基准时长：所有阶段都从它派生，并跟随全局动画速率（Motion.duration）。 */
    private static final long ENTER_BASE_MS = 260;
    private static final long EXIT_BASE_MS = 240;

    private final ExecutorService io = Executors.newFixedThreadPool(2);
    private final ArrayList<Screenshots.Shot> shots = new ArrayList<>();
    private Theme theme;
    private ZoomableImageView image;
    private LinearLayout topBar;
    private LinearLayout bottomBar;
    private TextView counter;
    private TextView timeText;
    private TextView metaText;
    private TextView nameText;
    private View rootView;
    private View maskView;
    private int[] originBounds;
    private boolean entered;
    private boolean awaitingAccess;
    private int index;
    private int loadToken;
    private boolean barsVisible = true;
    private boolean closing;

    /** 从缩略图处放大进入；origin 为空时直接切换。 */
    public static void open(Context context, String pkg, long shotId, View origin) {
        Intent intent = new Intent(context, ScreenshotsActivity.class)
                .putExtra(EXTRA_PKG, pkg)
                .putExtra(EXTRA_SHOT, shotId);
        if (origin != null && origin.getWidth() > 0 && origin.getHeight() > 0) {
            int[] location = new int[2];
            origin.getLocationOnScreen(location);
            intent.putExtra(EXTRA_BOUNDS, new int[]{location[0], location[1],
                    origin.getWidth(), origin.getHeight()});
        }
        if (!(context instanceof Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return;
        }
        Activity activity = (Activity) context;
        // 进入/退出都用同一套手动缩放动画；窗口转场固定 0,0，避免系统默认退出滑动叠在后面。
        activity.startActivity(intent);
        activity.overridePendingTransition(0, 0);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        theme = Theme.get(this);
        setupWindow();

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0);
        originBounds = getIntent().getIntArrayExtra(EXTRA_BOUNDS);
        setContentView(root);
        rootView = root;

        // 黑色遮罩单独一层：进入/退出淡入淡出，只影响背景，不带着图片一起变透明。
        maskView = new View(this);
        maskView.setBackgroundColor(Color.BLACK);
        if (originBounds == null) maskView.setAlpha(1f);
        root.addView(maskView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        image = new ZoomableImageView(this);
        image.setListener(new ZoomableImageView.Listener() {
            @Override
            public void onSwipe(int direction) {
                move(direction);
            }

            @Override
            public void onTap() {
                toggleBars();
            }
        });
        root.addView(image, new FrameLayout.LayoutParams(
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

        prepareEnter();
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
        bar.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
        bar.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x99000000, 0x00000000}));

        View back = circleButton(R.drawable.ic_arrow_back, "返回", this::closeActivity);
        bar.addView(back, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));
        counter = Ui.text(this, "", 13f, Color.WHITE, Typeface.BOLD);
        counter.setGravity(Gravity.CENTER);
        bar.addView(counter, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        View share = circleButton(R.drawable.ic_share, "分享", this::share);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                Ui.dp(this, 44), Ui.dp(this, 44));
        slp.leftMargin = Ui.dp(this, 8);
        bar.addView(share, slp);
        View delete = circleButton(R.drawable.ic_delete, "删除", this::confirmDelete);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                Ui.dp(this, 44), Ui.dp(this, 44));
        dlp.leftMargin = Ui.dp(this, 8);
        bar.addView(delete, dlp);
        return bar;
    }

    private LinearLayout buildBottomBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setPadding(Ui.dp(this, 20), Ui.dp(this, 14), Ui.dp(this, 20), Ui.dp(this, 16));
        bar.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{0x99000000, 0x00000000}));

        timeText = Ui.text(this, "", 13f, Color.WHITE, Typeface.BOLD);
        bar.addView(timeText);
        metaText = Ui.text(this, "", 11f, 0xCCFFFFFF, Typeface.NORMAL);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = Ui.dp(this, 3);
        bar.addView(metaText, mlp);
        nameText = Ui.text(this, "", 10.5f, 0x99FFFFFF, Typeface.NORMAL);
        nameText.setSingleLine(true);
        nameText.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = Ui.dp(this, 2);
        bar.addView(nameText, nlp);
        return bar;
    }

    private View circleButton(int iconRes, String description, Runnable action) {
        FrameLayout frame = new FrameLayout(this);
        frame.setBackground(Ui.rounded(this, 0x33FFFFFF, M3E.SHAPE_FULL));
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
        final String pkg = getIntent().getStringExtra(EXTRA_PKG);
        final long shotId = getIntent().getLongExtra(EXTRA_SHOT, -1L);
        io.execute(() -> {
            List<Screenshots.Group> groups = Screenshots.load(this, false);
            ArrayList<Screenshots.Shot> all = new ArrayList<>();
            for (Screenshots.Group group : groups) {
                if (pkg == null ? group.pkg == null : pkg.equals(group.pkg)) {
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

    private void move(int delta) {
        if (closing || shots.isEmpty()) return;
        int next = Math.max(0, Math.min(shots.size() - 1, index + delta));
        if (next == index) return;
        show(next, true);
    }

    private void show(int position, boolean animate) {
        if (position < 0 || position >= shots.size()) return;
        index = position;
        final Screenshots.Shot shot = shots.get(position);
        counter.setText((position + 1) + " / " + shots.size());
        timeText.setText(TimeText.dateTime(shot.date));
        metaText.setText((shot.width > 0 && shot.height > 0
                ? shot.width + "×" + shot.height + " · " : "")
                + TimeText.bytes(shot.size));
        nameText.setText(shot.name);
        if (entered) image.reset(false);

        final int token = ++loadToken;
        final int maxPx = Math.max(getResources().getDisplayMetrics().widthPixels,
                getResources().getDisplayMetrics().heightPixels);
        io.execute(() -> {
            final Bitmap bitmap = ShotThumbs.getFull(this, shot, maxPx);
            preloadNeighbors(position, maxPx);
            runOnUiThread(() -> {
                if (token != loadToken || closing) return;
                if (bitmap != null) {
                    image.setImageBitmap(bitmap);
                    if (!entered) {
                        entered = true;
                        animateEnter();
                    } else {
                        image.setAlpha(animate ? 0f : 1f);
                        image.animate().alpha(1f)
                                .setDuration(Motion.duration(animate ? 160 : 0)).start();
                    }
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

    private void share() {
        if (closing || shots.isEmpty()) return;
        Screenshots.Shot shot = shots.get(index);
        Intent send = new Intent(Intent.ACTION_SEND)
                .setType(shot.name.toLowerCase(java.util.Locale.ROOT).endsWith(".png")
                        ? "image/png" : "image/jpeg")
                .putExtra(Intent.EXTRA_STREAM, shot.uri())
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(send, "分享截图"));
        } catch (Throwable t) {
            toast("没有可以分享的应用");
        }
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

    /** 进入前先把图片摆到缩略图位置并透明，遮罩先铺满；图片加载完再展开。 */
    private void prepareEnter() {
        float[] from = thumbnailTransform();
        if (from == null) {
            maskView.setAlpha(1f);
            image.setAlpha(1f);
            return;
        }
        image.setScaleX(from[0]);
        image.setScaleY(from[0]);
        image.setTranslationX(from[1]);
        image.setTranslationY(from[2]);
        image.setAlpha(0f);
        maskView.setAlpha(0f);
        long dur = Motion.duration(ENTER_BASE_MS);
        maskView.animate().alpha(1f).setDuration(dur / 3).start();
    }

    /** 图片加载完后的展开：等待遮罩铺满（同一基准的 1/3），再用剩余的 2/3 展开。 */
    private void animateEnter() {
        if (originBounds == null) {
            maskView.setAlpha(1f);
            image.setAlpha(1f);
            return;
        }
        long dur = Motion.duration(ENTER_BASE_MS);
        image.animate().scaleX(1f).scaleY(1f)
                .translationX(0f).translationY(0f).alpha(1f)
                .setStartDelay(dur / 3)
                .setDuration(dur - dur / 3)
                .setInterpolator(Motion.EMPHASIZED).start();
    }

    /** 缩略图矩形的等比缩放与平移；没有原点时返回 null。 */
    private float[] thumbnailTransform() {
        int width = image.getWidth() > 0 ? image.getWidth()
                : getResources().getDisplayMetrics().widthPixels;
        int height = image.getHeight() > 0 ? image.getHeight()
                : getResources().getDisplayMetrics().heightPixels;
        if (originBounds == null || originBounds[2] <= 0 || originBounds[3] <= 0
                || width <= 0 || height <= 0) {
            return null;
        }
        float scale = Math.min((float) originBounds[2] / width,
                (float) originBounds[3] / height);
        scale = Math.max(0.15f, Math.min(1f, scale));
        return new float[]{scale,
                originBounds[0] + originBounds[2] / 2f - width / 2f,
                originBounds[1] + originBounds[3] / 2f - height / 2f};
    }

    private void closeActivity() {
        if (closing) return;
        closing = true;
        image.animate().cancel();
        image.setTouchEnabled(false);
        topBar.animate().alpha(0f).setDuration(Motion.duration(100)).start();
        bottomBar.animate().alpha(0f).setDuration(Motion.duration(100)).start();

        float[] to = thumbnailTransform();
        float scale = to != null ? to[0] : 0.86f;
        float targetX = to != null ? to[1] : 0f;
        float targetY = to != null ? to[2] : 0f;
        float alpha = to != null ? 0.5f : 0f;
        long dur = Motion.duration(EXIT_BASE_MS);
        image.animate().scaleX(scale).scaleY(scale)
                .translationX(targetX).translationY(targetY).alpha(alpha)
                .setDuration(dur * 7 / 10).setInterpolator(Motion.ACCELERATE)
                .withEndAction(() -> {
                    finish();
                    overridePendingTransition(0, 0);
                }).start();
        // 黑遮罩在图片收尾的同一段里淡出，露出下面的缩略图页。
        maskView.animate().alpha(0f).setDuration(dur * 3 / 10)
                .setStartDelay(dur * 7 / 10).start();
    }
}
