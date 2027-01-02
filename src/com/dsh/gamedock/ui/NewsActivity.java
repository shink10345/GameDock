package com.dsh.gamedock.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.dsh.gamedock.ui.page.NewsPage;
import com.dsh.gamedock.ui.theme.Theme;

/**
 * 独立资讯页入口（供游戏详情页单游戏资讯与通知点击直接拉起）。
 *
 * <p>复用与主界面底栏「资讯」完全一致的沉浸式 {@link NewsPage}，
 * 采用与详情页统一的半透明窗口淡入淡出微缩放过渡。</p>
 */
public final class NewsActivity extends Activity {

    private static final String EXTRA_PKG = "pkg";
    private static final String EXTRA_GAME = "game";

    private FrameLayout sceneRoot;
    private NewsPage page;
    private boolean closing;

    public static void open(Context context) {
        Intent intent = new Intent(context, NewsActivity.class);
        if (!(context instanceof Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        context.startActivity(intent);
        if (context instanceof Activity) {
            ((Activity) context).overridePendingTransition(0, 0);
        }
    }

    /** 从游戏详情页进入：只看这款游戏的资讯。 */
    public static void openForGame(Context context, String pkg, String game) {
        Intent intent = new Intent(context, NewsActivity.class)
                .putExtra(EXTRA_PKG, pkg)
                .putExtra(EXTRA_GAME, game);
        if (!(context instanceof Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        context.startActivity(intent);
        if (context instanceof Activity) {
            ((Activity) context).overridePendingTransition(0, 0);
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Theme theme = Theme.get(this);
        String game = getIntent().getStringExtra(EXTRA_GAME);

        FrameLayout outer = new FrameLayout(this);
        outer.setBackgroundColor(Color.TRANSPARENT);
        setContentView(outer);
        Ui.edgeToEdge(this, theme);

        sceneRoot = new FrameLayout(this);
        sceneRoot.setBackgroundColor(theme.surface);
        sceneRoot.setAlpha(0f);
        sceneRoot.setScaleX(0.985f);
        sceneRoot.setScaleY(0.985f);
        outer.addView(sceneRoot, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        page = new NewsPage(this, theme, game, this::closePage);
        sceneRoot.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        Ui.listenInsets(outer, (top, bottom) -> {
            if (page != null) page.setInsets(top, bottom);
        });
        page.onShown();

        sceneRoot.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(Motion.duration(220))
                .setInterpolator(Motion.EMPHASIZED)
                .start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (page != null) page.onResumeCheck();
    }

    @Override
    protected void onDestroy() {
        if (page != null) {
            page.dispose();
            page = null;
        }
        super.onDestroy();
    }

    private void closePage() {
        if (closing || sceneRoot == null) {
            finish();
            overridePendingTransition(0, 0);
            return;
        }
        closing = true;
        long outMs = Motion.duration(170);
        if (outMs <= 0) {
            finish();
            overridePendingTransition(0, 0);
            return;
        }
        sceneRoot.postDelayed(() -> {
            if (isFinishing() || isDestroyed()) return;
            finish();
            overridePendingTransition(0, 0);
        }, outMs + 60);
        sceneRoot.animate().cancel();
        sceneRoot.animate().alpha(0f).scaleX(0.985f).scaleY(0.985f)
                .setDuration(outMs)
                .setInterpolator(Motion.STANDARD)
                .withEndAction(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    finish();
                    overridePendingTransition(0, 0);
                }).start();
    }

    @Override
    public void onBackPressed() {
        closePage();
    }
}
