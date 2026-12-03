package com.dsh.gamedock.ui;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.gamedock.R;
import com.dsh.gamedock.ui.theme.Theme;

/**
 * Steam 网页登录：应用内打开 Steam 官方登录页（支持账号密码与扫码），
 * 登录完成后从 cookie 里读出 SteamID64 回填。
 *
 * <p>只取 SteamID：Steam 没有开放「登录后读已购游戏」的第三方接口，游戏库仍要 Web API Key。
 * 登录页由 Steam 官方提供，应用接触不到密码；拿到 SteamID 后会清掉这次 WebView 的 cookie，
 * 不长期保留 Steam 会话。</p>
 */
public final class SteamLoginDialog extends Dialog {

    public interface OnSteamId {
        void onResult(String steamId);
    }

    private final Theme theme;
    private final OnSteamId callback;
    private WebView web;
    private boolean handled;

    public SteamLoginDialog(Activity activity, Theme theme, OnSteamId callback) {
        super(activity, R.style.Theme_GameDock_Dialog);
        this.theme = theme;
        this.callback = callback;
        build(activity);
    }

    private void build(Activity activity) {
        LinearLayout card = Ui.column(activity);
        card.setBackground(Ui.rounded(activity, theme.surfaceContainerHigh, 24));
        card.setClipToOutline(true);

        LinearLayout head = Ui.row(activity);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(activity, 16), Ui.dp(activity, 10),
                Ui.dp(activity, 10), Ui.dp(activity, 6));
        TextView title = Ui.text(activity, "登录 Steam", 16f, theme.onSurface, Typeface.BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView close = Ui.text(activity, "关闭", 13f, theme.primary, Typeface.BOLD);
        close.setPadding(Ui.dp(activity, 12), Ui.dp(activity, 8),
                Ui.dp(activity, 12), Ui.dp(activity, 8));
        close.setClickable(true);
        close.setOnClickListener(v -> dismiss());
        head.addView(close);
        card.addView(head);

        TextView tip = Ui.text(activity,
                "登录页由 Steam 官方提供，应用不会读取你的密码。登录只用来获取 SteamID64；"
                        + "读取已购游戏与总时长仍需要 Web API Key。",
                10.5f, theme.onSurfaceVariant, Typeface.NORMAL);
        tip.setLineSpacing(Ui.dp(activity, 2), 1f);
        LinearLayout.LayoutParams tipLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tipLp.leftMargin = Ui.dp(activity, 16);
        tipLp.rightMargin = Ui.dp(activity, 16);
        tipLp.bottomMargin = Ui.dp(activity, 8);
        card.addView(tip, tipLp);

        FrameLayout host = new FrameLayout(activity);
        host.setBackgroundColor(0xFF1B2838); // Steam 登录页的深色底，避免加载时白闪
        web = new WebView(activity);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        // 桌面 UA：登录页会提供二维码登录（手机 Steam App 扫码）。
        settings.setUserAgentString("Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
                + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36");
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(web, true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                checkLogin();
            }
        });
        host.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams hostLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(activity, 520));
        card.addView(host, hostLp);

        setContentView(card);
        Window window = getWindow();
        if (window != null) {
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setDimAmount(0.4f);
        }
        web.loadUrl("https://steamcommunity.com/login/home/?goto=my%2F");
    }

    private void checkLogin() {
        if (handled) return;
        String id = parseSteamId(CookieManager.getInstance()
                .getCookie("https://steamcommunity.com"));
        if (id == null) return;
        handled = true;
        try {
            CookieManager.getInstance().removeAllCookies(null);
            CookieManager.getInstance().flush();
        } catch (Throwable ignored) {
        }
        if (callback != null) callback.onResult(id);
        dismiss();
    }

    /** 从 cookie 里取 steamLoginSecure 的第一段（SteamID64）。包内可见便于验证。 */
    static String parseSteamId(String cookies) {
        if (cookies == null || cookies.isEmpty()) return null;
        for (String part : cookies.split(";")) {
            String item = part.trim();
            int eq = item.indexOf('=');
            if (eq <= 0 || !"steamLoginSecure".equals(item.substring(0, eq))) continue;
            String value = item.substring(eq + 1);
            try {
                value = Uri.decode(value);
            } catch (Throwable ignored) {
            }
            int split = value.indexOf("||");
            String id = split > 0 ? value.substring(0, split) : value;
            if (id.matches("\\d{17}")) return id;
        }
        return null;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
    }

    @Override
    public void dismiss() {
        try {
            if (web != null) {
                web.stopLoading();
                web.loadUrl("about:blank");
                web.destroy();
                web = null;
            }
        } catch (Throwable ignored) {
        }
        super.dismiss();
    }
}
