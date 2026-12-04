package com.dsh.gamedock.track;

import android.content.Context;

import com.dsh.gamedock.core.NewsItem;
import com.dsh.gamedock.data.Db;
import com.dsh.gamedock.data.Prefs;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 游戏资讯抓取。直接读官方公开页面 / 官方账号的公开接口，不登录、不碰用户账号。
 *
 * <p>目前接入：明日方舟官网公告、明日方舟 B 站官号、终末地 B 站官号。
 * 每个来源失败都静默跳过，不影响其它来源，也不阻塞界面。</p>
 */
public final class NewsFetcher {

    private static final long THROTTLE = 6L * 3600 * 1000;

    private static final class Source {
        final String game;
        final String pkg;
        final String kind;
        final String url;
        final long uid;

        Source(String game, String pkg, String kind, String url, long uid) {
            this.game = game;
            this.pkg = pkg;
            this.kind = kind;
            this.url = url;
            this.uid = uid;
        }
    }

    private NewsFetcher() {
    }

    private static List<Source> sources() {
        ArrayList<Source> list = new ArrayList<>();
        list.add(new Source("明日方舟", "com.hypergryph.arknights", "ak",
                "https://ak.hypergryph.com/news", 0));
        list.add(new Source("明日方舟", "com.hypergryph.arknights", "bili",
                "", 161775300L));
        list.add(new Source("明日方舟：终末地", "com.hypergryph.endfield", "bili",
                "", 1265652806L));
        return list;
    }

    /** 打开软件时用：距上次检查超过 6 小时才联网。 */
    public static void maybeRefresh(Context context) {
        if (!Prefs.get().newsEnabled()) return;
        long now = System.currentTimeMillis();
        if (now - Prefs.get().newsLastCheck() < THROTTLE) return;
        new Thread(() -> fetchAll(context.getApplicationContext(), true), "news-fetch").start();
    }

    /** 抓取全部来源；返回新增条数。firstRun 时不发通知，避免第一次装完狂弹。 */
    public static int fetchAll(Context context, boolean notify) {
        if (!Prefs.get().newsEnabled()) return 0;
        boolean firstRun = Prefs.get().newsLastCheck() == 0;
        ArrayList<NewsItem> items = new ArrayList<>();
        for (Source source : sources()) {
            try {
                if ("ak".equals(source.kind)) {
                    items.addAll(fromHypergryph(source));
                } else if ("bili".equals(source.kind)) {
                    items.addAll(fromBilibili(source));
                    Thread.sleep(1200);   // 匿名接口有限流，串行并留间隔
                }
            } catch (Throwable ignored) {
            }
        }
        long now = System.currentTimeMillis();
        for (NewsItem item : items) item.fetchedAt = now;
        int added = Db.get(context).insertNews(items);
        Prefs.get().setNewsLastCheck(now);
        if (added > 0 && notify && !firstRun) {
            NewsNotifier.notifyNew(context, items, added);
        }
        return added;
    }

    // ------------------------------------------------------------------
    // 官方站点
    // ------------------------------------------------------------------

    /**
     * 官网页面把列表塞在一段转义过的 JSON 里。按单个对象解析（对象是扁平的、没有嵌套花括号），
     * 避免用「标题…链接」跨对象匹配导致标题和链接错位（之前「制作组通讯」会跳到别的公告）。
     */
    /**
     * 列表项结构：{"cid":"8560","tab":"0","sticky":false,"title":"…","author":"…",
     * "displayTime":1796184000,...}。详情页地址固定为 /news/<cid>。
     * 之前抓的是页面里另一段带 link 的横幅数据，标题和链接会错位（「制作组通讯」跳到活动页）。
     */
    private static final Pattern AK_ITEM = Pattern.compile(
            "\\{\"cid\":\"(\\d+)\",\"tab\":\"\\d+\",\"sticky\":(?:true|false),"
                    + "\"title\":\"([^\"]{2,200})\",\"author\":\"[^\"]*\","
                    + "\"displayTime\":(\\d+)");

    private static List<NewsItem> fromHypergryph(Source source) {
        ArrayList<NewsItem> out = new ArrayList<>();
        String html = httpGet(source.url, null);
        if (html == null) return out;
        // 先把页面里的 \" 还原成普通引号，再按对象解析。
        String json = html.replace("\\\"", "\"");
        Matcher m = AK_ITEM.matcher(json);
        int count = 0;
        while (m.find() && count < 12) {
            NewsItem item = new NewsItem();
            String cid = m.group(1);
            item.id = "ak:" + cid;
            item.pkg = source.pkg;
            item.game = source.game;
            item.source = "官网";
            item.title = unescape(m.group(2));
            item.url = "https://ak.hypergryph.com/news/" + cid;
            item.publishedAt = Long.parseLong(m.group(3)) * 1000L;
            out.add(item);
            count++;
        }
        return out;
    }

    // ------------------------------------------------------------------
    // B 站官方账号
    // ------------------------------------------------------------------

    private static List<NewsItem> fromBilibili(Source source) {
        ArrayList<NewsItem> out = new ArrayList<>();
        String url = "https://api.bilibili.com/x/space/arc/search?mid=" + source.uid
                + "&ps=12&pn=1&order=pubdate";
        String cookie = "buvid3=" + UUID.randomUUID().toString().replace("-", "") + "infoc";
        String json = httpGet(url, cookie);
        if (json == null) return out;
        try {
            org.json.JSONObject root = new org.json.JSONObject(json);
            if (root.optInt("code", -1) != 0) return out;
            org.json.JSONObject data = root.optJSONObject("data");
            if (data == null) return out;
            org.json.JSONArray list = data.optJSONObject("list") == null ? null
                    : data.optJSONObject("list").optJSONArray("vlist");
            if (list == null) return out;
            for (int i = 0; i < Math.min(list.length(), 12); i++) {
                org.json.JSONObject v = list.optJSONObject(i);
                if (v == null) continue;
                String bvid = v.optString("bvid", "");
                if (bvid.isEmpty()) continue;
                NewsItem item = new NewsItem();
                item.id = "bili:" + bvid;
                item.pkg = source.pkg;
                item.game = source.game;
                item.source = "B站";
                item.title = stripTags(v.optString("title", ""));
                item.url = "https://www.bilibili.com/video/" + bvid;
                item.publishedAt = v.optLong("created", 0) * 1000L;
                out.add(item);
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private static String httpGet(String url, String cookie) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(10000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 "
                            + "(KHTML, like Gecko) Chrome/122.0 Mobile Safari/537.36");
            conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
            if (cookie != null) conn.setRequestProperty("Cookie", cookie);
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) return null;
            try (InputStream in = conn.getInputStream();
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[16384];
                int read;
                int total = 0;
                while ((read = in.read(buffer)) > 0) {
                    total += read;
                    if (total > 2_500_000) break;
                    out.write(buffer, 0, read);
                }
                return new String(out.toByteArray(), StandardCharsets.UTF_8);
            }
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String unescape(String text) {
        String value = text.replace("\\\"", "\"")
                .replace("&amp;", "&").replace("&quot;", "\"")
                .replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">");
        return stripTags(value);
    }

    private static String stripTags(String text) {
        String value = text.replaceAll("<[^>]+>", "").trim();
        return value.length() > 140 ? value.substring(0, 140) + "…" : value;
    }

    /** 供界面显示：把毫秒时间格式化成「12-04 15:20」。 */
    public static String timeText(long millis) {
        if (millis <= 0) return "";
        return new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date(millis));
    }
}
