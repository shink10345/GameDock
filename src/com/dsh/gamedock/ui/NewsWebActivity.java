package com.dsh.gamedock.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.gamedock.ui.theme.Theme;

/** 资讯详情：内置 WebView 打开官方页面，不跳出应用。 */
public final class NewsWebActivity extends Activity {

    private static final String EXTRA_GAME = "game";
    private static final String EXTRA_TITLE = "title";
    private static final String EXTRA_URL = "url";

    private Theme theme;
    private WebView web;
    private String url;

    public static void open(Context context, String game, String title, String url) {
        Intent intent = new Intent(context, NewsWebActivity.class)
                .putExtra(EXTRA_GAME, game)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_URL, url);
        if (!(context instanceof Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        context.startActivity(intent);
    }

    private static boolean isHttpUrl(String raw) {
        if (raw == null) return false;
        Uri parsed = Uri.parse(raw.trim());
        String scheme = parsed.getScheme();
        return "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        theme = Theme.get(this);
        url = getIntent().getStringExtra(EXTRA_URL);
        String game = getIntent().getStringExtra(EXTRA_GAME);
        String title = getIntent().getStringExtra(EXTRA_TITLE);
        build(game, title);
        if (isHttpUrl(url)) web.loadUrl(url.trim());
    }

    private void build(String game, String title) {
        FrameLayout window = new FrameLayout(this);
        window.setBackgroundColor(theme.surface);
        setContentView(window);
        Ui.edgeToEdge(this, theme);

        LinearLayout root = Ui.column(this);
        window.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout bar = new FrameLayout(this);
        bar.setBackgroundColor(theme.surface);
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 56)));

        View back = Ui.iconButton(this, theme, Icons.of("back"), 22, theme.onSurface, v -> finish());
        FrameLayout.LayoutParams backLp = new FrameLayout.LayoutParams(
                Ui.dp(this, 44), Ui.dp(this, 44), Gravity.START | Gravity.CENTER_VERTICAL);
        backLp.leftMargin = Ui.dp(this, 8);
        bar.addView(back, backLp);

        TextView heading = Ui.text(this, game == null ? "资讯" : game, 16f,
                theme.onSurface, Typeface.BOLD);
        heading.setSingleLine(true);
        heading.setEllipsize(android.text.TextUtils.TruncateAt.END);
        FrameLayout.LayoutParams hLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.START | Gravity.CENTER_VERTICAL);
        hLp.leftMargin = Ui.dp(this, 60);
        hLp.rightMargin = Ui.dp(this, 100);
        bar.addView(heading, hLp);

        View open = Ui.iconButton(this, theme, Icons.of("open"), 20, theme.onSurfaceVariant,
                v -> {
                    if (isHttpUrl(url)) {
                        NewsLinker.openExternal(NewsWebActivity.this, url.trim());
                    }
                });
        FrameLayout.LayoutParams openLp = new FrameLayout.LayoutParams(
                Ui.dp(this, 44), Ui.dp(this, 44), Gravity.END | Gravity.CENTER_VERTICAL);
        openLp.rightMargin = Ui.dp(this, 52);
        bar.addView(open, openLp);
        open.setContentDescription("用浏览器打开");

        View refresh = Ui.iconButton(this, theme, Icons.of("refresh"), 20, theme.onSurfaceVariant,
                v -> {
                    if (isHttpUrl(url)) web.loadUrl(url.trim());
                });
        FrameLayout.LayoutParams refreshLp = new FrameLayout.LayoutParams(
                Ui.dp(this, 44), Ui.dp(this, 44), Gravity.END | Gravity.CENTER_VERTICAL);
        refreshLp.rightMargin = Ui.dp(this, 8);
        bar.addView(refresh, refreshLp);

        web = new WebView(this);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        CookieManager.getInstance().setAcceptCookie(true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request == null ? null : request.getUrl();
                if (uri == null) return true;
                String target = uri.toString();
                if (target.contains("bilibili.com/video/") || target.contains("b23.tv/")) {
                    return NewsLinker.openExternal(NewsWebActivity.this, target);
                }
                String scheme = uri.getScheme();
                return !"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme);
            }
        });
        root.addView(web, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        Ui.listenInsets(root, (top, bottom) -> {
            bar.setPadding(0, top, 0, 0);
            bar.getLayoutParams().height = Ui.dp(this, 56) + top;
        });
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) {
            web.goBack();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        try {
            if (web != null) {
                web.stopLoading();
                web.loadUrl("about:blank");
                ViewGroup parent = (ViewGroup) web.getParent();
                if (parent != null) parent.removeView(web);
                web.destroy();
                web = null;
            }
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }
}
