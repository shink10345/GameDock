package com.dsh.gamedock.ui;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.gamedock.R;
import com.dsh.gamedock.core.TimeText;
import com.dsh.gamedock.data.Screenshots;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.util.ShotThumbs;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 截图全屏查看：左右切换，底栏显示时间与尺寸。 */
public final class ScreenshotsActivity extends Activity {

    public static final String EXTRA_PKG = "pkg";
    /** 打开时定位到的那一张（截图 id）。 */
    public static final String EXTRA_SHOT = "shot";

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ArrayList<Screenshots.Shot> shots = new ArrayList<>();
    private Theme theme;
    private ImageView image;
    private TextView counter;
    private TextView caption;
    private View leftButton;
    private View rightButton;
    private int index;
    private int loadToken;
    private float downX;
    private float downY;

    public static void open(android.content.Context context, String pkg, long shotId) {
        Intent intent = new Intent(context, ScreenshotsActivity.class)
                .putExtra(EXTRA_PKG, pkg)
                .putExtra(EXTRA_SHOT, shotId);
        if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
        if (context instanceof Activity) ((Activity) context).overridePendingTransition(0, 0);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        theme = Theme.get(this);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            android.view.WindowInsetsController controller =
                    getWindow().getDecorView().getWindowInsetsController();
            if (controller != null) {
                // 黑底看图：状态栏/导航栏图标固定白色。
                controller.setSystemBarsAppearance(0,
                        android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        setContentView(root);

        image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        root.addView(image, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout topBar = Ui.row(this);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));
        View back = circleButton();
        ((ImageView) ((FrameLayout) back).getChildAt(0)).setImageResource(R.drawable.ic_arrow_back);
        ((ImageView) ((FrameLayout) back).getChildAt(0)).setColorFilter(Color.WHITE);
        back.setOnClickListener(v -> finish());
        back.setContentDescription("返回");
        topBar.addView(back, new LinearLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 42)));
        counter = Ui.text(this, "", 13f, Color.WHITE, Typeface.BOLD);
        LinearLayout.LayoutParams countLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        countLp.leftMargin = Ui.dp(this, 12);
        topBar.addView(counter, countLp);
        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP);
        root.addView(topBar, topLp);

        leftButton = arrowButton("‹");
        leftButton.setOnClickListener(v -> move(-1));
        FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48), Gravity.START | Gravity.CENTER_VERTICAL);
        llp.leftMargin = Ui.dp(this, 8);
        root.addView(leftButton, llp);

        rightButton = arrowButton("›");
        rightButton.setOnClickListener(v -> move(1));
        FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48), Gravity.END | Gravity.CENTER_VERTICAL);
        rlp.rightMargin = Ui.dp(this, 8);
        root.addView(rightButton, rlp);

        caption = Ui.text(this, "", 12f, Color.WHITE, Typeface.NORMAL);
        caption.setGravity(Gravity.CENTER);
        caption.setPadding(Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 16), Ui.dp(this, 16));
        root.addView(caption, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM));

        Ui.listenInsets(root, (top, bottom) -> {
            topBar.setPadding(topBar.getPaddingLeft(), top + Ui.dp(this, 10),
                    topBar.getPaddingRight(), topBar.getPaddingBottom());
            caption.setPadding(caption.getPaddingLeft(), caption.getPaddingTop(),
                    caption.getPaddingRight(), bottom + Ui.dp(this, 16));
        });

        root.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getX();
                    downY = event.getY();
                    return true;
                case MotionEvent.ACTION_UP:
                    float dx = event.getX() - downX;
                    float dy = event.getY() - downY;
                    if (Math.abs(dx) > Ui.dp(this, 56) && Math.abs(dx) > Math.abs(dy) * 1.4f) {
                        move(dx < 0 ? 1 : -1);
                    }
                    return true;
                default:
                    return false;
            }
        });

        loadShots();
    }

    private View circleButton() {
        FrameLayout frame = new FrameLayout(this);
        frame.setBackground(Ui.rounded(this, 0x33000000, M3E_SHAPE_FULL));
        frame.setClickable(true);
        frame.setFocusable(true);
        ImageView icon = new ImageView(this);
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                Ui.dp(this, 20), Ui.dp(this, 20), Gravity.CENTER);
        frame.addView(icon, lp);
        return frame;
    }

    private static final float M3E_SHAPE_FULL = 999f;

    private View arrowButton(String glyph) {
        TextView text = Ui.text(this, glyph, 26f, Color.WHITE, Typeface.BOLD);
        text.setGravity(Gravity.CENTER);
        text.setBackground(Ui.rounded(this, 0x33000000, M3E_SHAPE_FULL));
        text.setClickable(true);
        text.setFocusable(true);
        return text;
    }

    private void loadShots() {
        final String pkg = getIntent().getStringExtra(EXTRA_PKG);
        final long shotId = getIntent().getLongExtra(EXTRA_SHOT, -1L);
        io.execute(() -> {
            List<Screenshots.Group> groups = Screenshots.load(this, false);
            ArrayList<Screenshots.Shot> all = new ArrayList<>();
            for (Screenshots.Group group : groups) {
                // pkg 为 null 时只看「其他截图」组，避免把各游戏组混进来。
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
                index = Math.max(0, Math.min(shots.size() - 1, first));
                if (shots.isEmpty()) {
                    finish();
                    return;
                }
                show(index, false);
            });
        });
    }

    private void move(int delta) {
        if (shots.isEmpty()) return;
        int next = Math.max(0, Math.min(shots.size() - 1, index + delta));
        if (next == index) return;
        show(next, true);
    }

    private void show(int position, boolean animate) {
        index = position;
        final Screenshots.Shot shot = shots.get(position);
        counter.setText((position + 1) + " / " + shots.size());
        caption.setText(TimeText.fullDate(shot.date)
                + (shot.width > 0 && shot.height > 0 ? " · " + shot.width + "×" + shot.height : ""));
        leftButton.setAlpha(position > 0 ? 1f : 0.25f);
        rightButton.setAlpha(position < shots.size() - 1 ? 1f : 0.25f);

        final int token = ++loadToken;
        final int maxPx = Math.max(getResources().getDisplayMetrics().widthPixels,
                getResources().getDisplayMetrics().heightPixels);
        if (animate) {
            image.animate().alpha(0f).setDuration(Motion.duration(90)).start();
        }
        io.execute(() -> {
            final android.graphics.Bitmap bitmap = ShotThumbs.getFull(this, shot, maxPx);
            runOnUiThread(() -> {
                if (token != loadToken) return;
                if (bitmap != null) {
                    image.setImageBitmap(bitmap);
                    image.setAlpha(animate ? 0f : 1f);
                    image.animate().alpha(1f).setDuration(Motion.duration(animate ? 160 : 0)).start();
                }
            });
        });
    }
}
