package com.dsh.gamedock.ui;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.gamedock.data.Prefs;
import com.dsh.gamedock.ui.theme.Theme;

/**
 * B 站登录：内置 WebView 打开官方登录页（扫码 / 手机号验证码都在这一页）。
 *
 * <p>登录成功后把 cookie（含 SESSDATA）存到本地，资讯抓取会带上它；
 * 带登录态的接口不受匿名风控限制，官方视频/封面就能正常拿到。</p>
 */
public final class BiliLoginActivity extends Activity {

    /** B 站登录后 cookie 一定带 SESSDATA；出现即视为登录成功。 */
    private static final String SESSION_KEY = "SESSDATA=";

    private WebView web;
    private boolean saved;

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            checkLogin();
            if (!saved && web != null) web.postDelayed(this, 1500);
        }
    };

    public static void open(android.content.Context context) {
        Intent intent = new Intent(context, BiliLoginActivity.class);
        if (!(context instanceof Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Theme theme = Theme.get(this);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(theme.surface);
        setContentView(root);
        Ui.edgeToEdge(this, theme);

        LinearLayout column = Ui.column(this);
        root.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout bar = new FrameLayout(this);
        bar.setBackgroundColor(theme.surface);
        column.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 56)));

        View back = Ui.iconButton(this, theme, Icons.of("back"), 22, theme.onSurface,
                v -> finish());
        FrameLayout.LayoutParams backLp = new FrameLayout.LayoutParams(
                Ui.dp(this, 44), Ui.dp(this, 44), Gravity.START | Gravity.CENTER_VERTICAL);
        backLp.leftMargin = Ui.dp(this, 8);
        bar.addView(back, backLp);

        TextView title = Ui.text(this, "登录 B 站", 18f, theme.onSurface, Typeface.BOLD);
        FrameLayout.LayoutParams titleLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.START | Gravity.CENTER_VERTICAL);
        titleLp.leftMargin = Ui.dp(this, 60);
        bar.addView(title, titleLp);

        TextView hint = Ui.text(this, "扫码 / 手机号登录后，资讯抓取不再被风控",
                11f, theme.onSurfaceVariant, Typeface.NORMAL);
        FrameLayout.LayoutParams hintLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.END | Gravity.CENTER_VERTICAL);
        hintLp.rightMargin = Ui.dp(this, 16);
        bar.addView(hint, hintLp);

        web = new WebView(this);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(web, true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                checkLogin();
            }
        });
        web.loadUrl("https://passport.bilibili.com/login");
        column.addView(web, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        Ui.listenInsets(column, (top, bottom) -> {
            bar.setPadding(0, top, 0, 0);
            bar.getLayoutParams().height = Ui.dp(this, 56) + top;
        });
        web.postDelayed(poll, 1500);
    }

    private void checkLogin() {
        if (saved) return;
        String cookie = CookieManager.getInstance().getCookie("https://www.bilibili.com");
        if (cookie == null || !cookie.contains(SESSION_KEY)) return;
        saved = true;
        if (web != null) web.removeCallbacks(poll);
        Prefs.get().setBiliCookie(cookie);
        android.widget.Toast.makeText(this, "已登录 B 站账号", android.widget.Toast.LENGTH_SHORT).show();
        setResult(RESULT_OK);
        finish();
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            web.removeCallbacks(poll);
            web.stopLoading();
            ViewGroup parent = (ViewGroup) web.getParent();
            if (parent != null) parent.removeView(web);
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
