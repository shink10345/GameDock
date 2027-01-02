package com.dsh.gamedock.core;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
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
 * GitHub Releases 更新检查（Miuix 版通道）。
 *
 * <p>同一仓库 {@code shink10345/GameDock} 同时分发「原生主题版（v0.x）」与
 * 「Miuix 版（miuix-v1.x）」，本客户端仅匹配 {@code miuix-v} 前缀的正式发布，
 * 避免与原生主题版互相干扰。</p>
 */
public final class GithubUpdates {

    public static final String REPO = "shink10345/GameDock";
    public static final String REPO_URL = "https://github.com/" + REPO;
    public static final String RELEASES_URL = REPO_URL + "/releases";
    public static final String ISSUES_URL = REPO_URL + "/issues";
    public static final String MIUIX_UPSTREAM_URL = "https://github.com/compose-miuix-ui/miuix";

    private static final String TAG_PREFIX = "miuix-v";
    private static final String API = "https://api.github.com/repos/" + REPO + "/releases?per_page=25";
    private static final int MAX_RESPONSE_BYTES = 768 * 1024;

    public interface Callback {
        /** release 为 null 表示「已是最新」；error 非空表示检查失败。 */
        void onResult(Release release, String error);
    }

    public static final class Release {
        public final String tagName;
        public final String version;
        public final String body;
        public final String url;
        public final String apkUrl;
        public final String publishedAt;

        Release(String tagName, String version, String body, String url, String apkUrl, String publishedAt) {
            this.tagName = tagName;
            this.version = version;
            this.body = body;
            this.url = url;
            this.apkUrl = apkUrl;
            this.publishedAt = publishedAt;
        }
    }

    public static String currentVersion(Context context) {
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            return info.versionName == null ? "1.0.0" : info.versionName;
        } catch (Throwable t) {
            return "1.0.0";
        }
    }

    public static long currentVersionCode(Context context) {
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
        } catch (Throwable t) {
            return 10000L;
        }
    }

    /** 后台线程请求，回调在主线程。仅当发现更新的 Miuix 版本时返回非空 Release。 */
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
                conn.setRequestProperty("User-Agent", "GameDock-Miuix-Android");
                int code = conn.getResponseCode();
                if (code != 200) {
                    error = "HTTP " + code;
                } else {
                    String payload = readBounded(conn.getInputStream(), MAX_RESPONSE_BYTES);
                    if (payload == null) {
                        error = "响应体过大";
                    } else {
                        JSONArray arr = new JSONArray(payload);
                        Release best = null;
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject o = arr.optJSONObject(i);
                            if (o == null || o.optBoolean("draft", false)) continue;
                            String tag = o.optString("tag_name", "").trim();
                            if (!tag.startsWith(TAG_PREFIX)) continue;
                            String ver = tag.substring(TAG_PREFIX.length()).trim();
                            if (ver.isEmpty()) continue;
                            if (best == null || compare(ver, best.version) > 0) {
                                String body = o.optString("body", "");
                                String htmlUrl = o.optString("html_url", RELEASES_URL);
                                String published = o.optString("published_at", "");
                                String apkUrl = findApkUrl(o.optJSONArray("assets"));
                                best = new Release(tag, ver, body, htmlUrl, apkUrl, published);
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
        }, "gamedock-miuix-update-check");
        worker.setDaemon(true);
        worker.start();
    }

    private static String findApkUrl(JSONArray assets) {
        if (assets == null) return "";
        String fallback = "";
        for (int i = 0; i < assets.length(); i++) {
            JSONObject a = assets.optJSONObject(i);
            if (a == null) continue;
            String name = a.optString("name", "");
            String dl = a.optString("browser_download_url", "");
            if (name.toLowerCase(java.util.Locale.ROOT).endsWith(".apk") && !dl.isEmpty()) {
                if (name.toLowerCase(java.util.Locale.ROOT).contains("miuix")) return dl;
                if (fallback.isEmpty()) fallback = dl;
            }
        }
        return fallback;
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

    /** 用浏览器打开指定 GitHub 或 Release 链接。 */
    public static void openUrl(Context context, String url) {
        try {
            String target = RELEASES_URL;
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

    public static void openRelease(Context context, String url) {
        openUrl(context, url);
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
