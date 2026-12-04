package com.dsh.gamedock.ui;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

/**
 * 资讯链接的打开策略：B 站视频优先交给第三方客户端（PiliPlus）或官方 B 站 App；
 * 其它官方页面走内置 WebView，尽量不跳出应用。
 */
public final class NewsLinker {

    private static final String PILIPLUS = "com.example.piliplus";
    private static final String BILIBILI = "tv.danmaku.bili";

    private NewsLinker() {
    }

    public static void open(Context context, String game, String title, String url) {
        if (url == null || url.isEmpty()) return;
        if (isBilibiliVideo(url) && openBilibili(context, url)) return;
        NewsWebActivity.open(context, game, title, url);
    }

    /** 详情页/资讯页「用浏览器打开」：B 站链接同样优先跳客户端。 */
    public static boolean openExternal(Context context, String url) {
        if (url == null || url.isEmpty()) return false;
        if (isBilibiliVideo(url) && openBilibili(context, url)) return true;
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            if (!(context instanceof android.app.Activity)) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            context.startActivity(intent);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isBilibiliVideo(String url) {
        return url.contains("bilibili.com/video/") || url.contains("b23.tv/")
                || url.contains("bilibili.com/read/") || url.contains("bilibili.com/opus/");
    }

    private static boolean openBilibili(Context context, String url) {
        String[] packages = {PILIPLUS, BILIBILI};
        for (String pkg : packages) {
            try {
                Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(pkg);
                if (!(context instanceof android.app.Activity)) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                }
                if (context.getPackageManager().resolveActivity(intent, 0) != null) {
                    context.startActivity(intent);
                    return true;
                }
            } catch (Throwable ignored) {
            }
        }
        // 没有可用的 B 站客户端：继续用内置 WebView（调用方决定），这里只提示。
        try {
            Toast.makeText(context, "未找到 PiliPlus / 哔哩哔哩，已改用内置页面",
                    Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
        }
        return false;
    }
}
