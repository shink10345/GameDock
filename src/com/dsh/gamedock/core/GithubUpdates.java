package com.dsh.gamedock.core;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * GitHub Releases 更新检查（原生主题版通道）。
 *
 * <p>同一仓库同时分发「原生主题版（v*）」与「Miuix 版（miuix-v*）」，
 * 本客户端仅匹配 {@code v} 开头且非 {@code miuix-} 前缀的正式发布。</p>
 */
public final class GithubUpdates {

    public static final String REPO = "shink10345/GameDock";
    private static final String API = "https://api.github.com/repos/" + REPO + "/releases?per_page=25";

    public interface Callback {
        /** release 为 null 表示"已是最新"；error 非空表示检查失败。 */
        void onResult(Release release, String error);
    }

    public static final class Release {
        public final String version;
        public final String body;
        public final String url;

        Release(String version, String body, String url) {
            this.version = version;
            this.body = body;
            this.url = url;
        }
    }

    public static String currentVersion(Context context) {
        try {
            return context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (Throwable t) {
            return "0";
        }
    }

    private static final int MAX_RESPONSE_BYTES = 768 * 1024;

    /** 后台线程请求，回调在主线程。 */
    public static void check(final Context context, final Callback callback) {
        final Context app = context.getApplicationContext();
        final Handler main = new Handler(Looper.getMainLooper());
        Thread worker = new Thread(() -> {
            Release release = null;
            String error = null;
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(API).openConnection();
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(6000);
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                conn.setRequestProperty("User-Agent", "GameDock-Android");
                int code = conn.getResponseCode();
                if (code != 200) {
                    error = "HTTP " + code;
                } else {
                    String payload = readBounded(conn.getInputStream(), MAX_RESPONSE_BYTES);
                    if (payload == null) {
                        error = "ResponseTooLarge";
                    } else {
                        JSONArray arr = new JSONArray(payload);
                        Release best = null;
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject o = arr.optJSONObject(i);
                            if (o == null || o.optBoolean("draft", false)) continue;
                            String tag = o.optString("tag_name", "").trim();
                            if (!tag.startsWith("v") || tag.startsWith("miuix-")) continue;
                            String version = tag.substring(1).trim();
                            if (version.isEmpty()) continue;
                            if (best == null || compare(version, best.version) > 0) {
                                String body = o.optString("body", "");
                                String url = o.optString("html_url", "");
                                best = new Release(version, body, url);
                            }
                        }
                        if (best != null && compare(best.version, currentVersion(app)) > 0) {
                            release = best;
                        }
                    }
                }
            } catch (Throwable t) {
                error = t.getClass().getSimpleName();
            } finally {
                if (conn != null) conn.disconnect();
            }
            final Release result = release;
            final String err = error;
            main.post(() -> callback.onResult(result, err));
        }, "gamedock-github-check");
        worker.setDaemon(true);
        worker.start();
    }

    private static String readBounded(InputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int total = 0;
        int n;
        try (InputStream stream = in) {
            while ((n = stream.read(buf)) > 0) {
                total += n;
                if (total > maxBytes) return null;
                out.write(buf, 0, n);
            }
        }
        return out.toString("UTF-8");
    }

    /** 用浏览器打开 Release 页面。 */
    public static void openRelease(Context context, String url) {
        try {
            String target = "https://github.com/" + REPO + "/releases";
            if (url != null && !url.trim().isEmpty()) {
                Uri parsed = Uri.parse(url.trim());
                String scheme = parsed.getScheme();
                if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) {
                    target = url.trim();
                }
            }
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(target));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } catch (Throwable ignored) {
        }
    }

    /** 语义化版本比较：1.10.0 > 1.9.9。 */
    public static int compare(String a, String b) {
        String[] x = a.split("\\.");
        String[] y = b.split("\\.");
        int n = Math.max(x.length, y.length);
        for (int i = 0; i < n; i++) {
            int xi = i < x.length ? parseInt(x[i]) : 0;
            int yi = i < y.length ? parseInt(y[i]) : 0;
            if (xi != yi) return Integer.compare(xi, yi);
        }
        return 0;
    }

    private static int parseInt(String s) {
        try {
            StringBuilder sb = new StringBuilder();
            for (char c : s.toCharArray()) {
                if (Character.isDigit(c)) sb.append(c);
                else break;
            }
            return sb.length() == 0 ? 0 : Integer.parseInt(sb.toString());
        } catch (Throwable t) {
            return 0;
        }
    }
}
