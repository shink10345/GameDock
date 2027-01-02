package com.dsh.gamedock.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.dsh.gamedock.ui.page.NewsPage;
import com.dsh.gamedock.ui.theme.Theme;

/**
 * 独立资讯页入口（供游戏详情页单游戏资讯与通知点击直接拉起）。
 *
 * <p>复用与主界面底栏「资讯」完全一致的沉浸式 {@link NewsPage}，仅把左上角悬浮按钮切换为返回。</p>
 */
public final class NewsActivity extends Activity {

    private static final String EXTRA_PKG = "pkg";
    private static final String EXTRA_GAME = "game";

    private NewsPage page;

    public static void open(Context context) {
        Intent intent = new Intent(context, NewsActivity.class);
        if (!(context instanceof Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        context.startActivity(intent);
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
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Theme theme = Theme.get(this);
        String game = getIntent().getStringExtra(EXTRA_GAME);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(theme.surface);
        setContentView(root);
        Ui.edgeToEdge(this, theme);

        page = new NewsPage(this, theme, game, this::closePage);
        root.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        Ui.listenInsets(root, (top, bottom) -> {
            if (page != null) page.setInsets(top, bottom);
        });
        page.onShown();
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
        finish();
        overridePendingTransition(0, 0);
    }

    @Override
    public void onBackPressed() {
        closePage();
    }
}
