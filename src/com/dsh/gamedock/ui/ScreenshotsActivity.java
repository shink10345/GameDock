package com.dsh.gamedock.ui;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Build;
import android.provider.MediaStore;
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
import java.util.Collections;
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
    private static final int REQ_DELETE = 2001;
    /** 进入/退出动画时长：接近系统默认转场，两个方向一致，不会一头快一头慢。 */
    private static final long ENTER_MS = 220;
    private static final long EXIT_MS = 220;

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
    private int[] originBounds;
    private boolean entered;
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
        originBounds = getIntent().getIntArrayExtra(EXTRA_BOUNDS);
        setupWindow();

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        setContentView(root);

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
        image.reset(false);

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
                        playEnter();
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

    private void confirmDelete() {
        if (closing || shots.isEmpty()) return;
        final Screenshots.Shot shot = shots.get(index);
        if (Build.VERSION.SDK_INT >= 30) {
            // 系统删除确认已经问过一次，不再叠一层应用内确认。
            deleteShot(shot);
            return;
        }
        new M3Dialog(this, theme, "删除这张截图？", "将从相册中永久删除，无法恢复。",
                "取消", "删除", theme.error, () -> deleteShot(shot)).show();
    }

    private void deleteShot(final Screenshots.Shot shot) {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                PendingIntent request = MediaStore.createDeleteRequest(getContentResolver(),
                        Collections.singletonList(shot.uri()));
                startIntentSenderForResult(request.getIntentSender(), REQ_DELETE, null, 0, 0, 0);
            } catch (Throwable t) {
                toast("无法发起删除");
            }
        } else {
            try {
                int rows = getContentResolver().delete(shot.uri(), null, null);
                if (rows > 0) afterDelete(shot);
                else toast("删除失败");
            } catch (Throwable t) {
                toast("删除失败");
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_DELETE && resultCode == RESULT_OK && !shots.isEmpty()) {
            afterDelete(shots.get(index));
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

    /** 打开：从缩略图位置展开到全屏，与关闭动画同一套参数（速率对称）。 */
    private void playEnter() {
        float[] from = thumbnailTransform();
        if (from == null) {
            image.setAlpha(1f);
            return;
        }
        image.setScaleX(from[0]);
        image.setScaleY(from[0]);
        image.setTranslationX(from[1]);
        image.setTranslationY(from[2]);
        image.setAlpha(0.55f);
        image.animate().scaleX(1f).scaleY(1f)
                .translationX(0f).translationY(0f).alpha(1f)
                .setDuration(Motion.duration(ENTER_MS)).setInterpolator(Motion.EMPHASIZED)
                .start();
    }

    /** 缩略图矩形的等比缩放与平移；没有原点时返回 null。 */
    private float[] thumbnailTransform() {
        int width = image.getWidth();
        int height = image.getHeight();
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
        float alpha = to != null ? 0.2f : 0f;
        image.animate().scaleX(scale).scaleY(scale)
                .translationX(targetX).translationY(targetY).alpha(alpha)
                .setDuration(Motion.duration(EXIT_MS)).setInterpolator(Motion.ACCELERATE)
                .withEndAction(() -> {
                    finish();
                    overridePendingTransition(0, 0);
                }).start();
    }
}
