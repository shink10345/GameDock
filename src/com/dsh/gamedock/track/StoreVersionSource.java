package com.dsh.gamedock.track;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 商店版本查询。Android 没有公开 API，这里读取商店公开页面的版本号：
 * 优先应用宝（国内游戏覆盖较好），Google Play 兜底。只在联网检查时访问，
 * 不上传任何账号或使用数据。
 */
final class StoreVersionSource {

    static final class Result {
        final String version;
        final String source;

        Result(String version, String source) {
            this.version = version;
            this.source = source;
        }
    }

    private static final Pattern YYB_VERSION = Pattern.compile(
            "版本号\\s*</p>\\s*<p[^>]*title=\"([^\"]+)\"");
    private static final Pattern PLAY_VERSION = Pattern.compile(
            "\\[\\[\\[\"([0-9][^\"\\]]{0,48})\"\\]\\]");

    private StoreVersionSource() {
    }

    static Result fetch(String pkg) {
        if (pkg == null || pkg.isEmpty()) return null;
        String encoded;
        try {
            encoded = URLEncoder.encode(pkg, "UTF-8");
        } catch (Throwable t) {
            encoded = pkg;
        }

        // 1) 应用宝页面。必须确认页面确实包含该包名，避免 404 页里的推荐版本。
        String yyb = httpGet("https://sj.qq.com/appdetail/" + encoded);
        if (yyb != null && yyb.contains(pkg)) {
            Matcher m = YYB_VERSION.matcher(yyb);
            if (m.find()) {
                String version = clean(m.group(1));
                if (version != null) return new Result(version, "应用宝");
            }
        }

        // 2) Google Play 页面。
        String play = httpGet("https://play.google.com/store/apps/details?id=" + encoded
                + "&hl=zh-CN&gl=CN");
        if (play != null) {
            Matcher m = PLAY_VERSION.matcher(play);
            if (m.find()) {
                String version = clean(m.group(1));
                if (version != null) return new Result(version, "Google Play");
            }
        }
        return null;
    }

    private static String clean(String raw) {
        if (raw == null) return null;
        String v = raw.trim();
        if (v.isEmpty() || v.length() > 40) return null;
        if (!v.matches("[0-9A-Za-z][0-9A-Za-z.+_-]*")) return null;
        return v;
    }

    private static String httpGet(String url) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(7000);
            conn.setReadTimeout(9000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 "
                            + "(KHTML, like Gecko) Chrome/122.0 Mobile Safari/537.36");
            conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8");
            conn.setRequestProperty("Accept", "text/html,application/xhtml+xml");
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) return null;
            try (InputStream in = conn.getInputStream();
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[16384];
                int read;
                int total = 0;
                while ((read = in.read(buffer)) > 0) {
                    total += read;
                    if (total > 3_000_000) break;
                    out.write(buffer, 0, read);
                }
                return new String(out.toByteArray(), StandardCharsets.UTF_8);
            }
        } catch (Throwable t) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
