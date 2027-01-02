package com.dsh.gamedock.track;

import android.content.Context;

import com.dsh.gamedock.core.ErrorLog;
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
 * <p>来源：明日方舟官网公告、明日方舟（含 B 服）/终末地/异环的 B 站官号视频与专栏。
 * 每个来源失败都静默跳过，不影响其它来源，也不阻塞界面。</p>
 */
public final class NewsFetcher {

    /** 联网后最多每小时刷新一次。 */
    private static final long THROTTLE = 3600_000L;

    private static final class Source {
        final String game;
        final String[] pkgs;
        final String kind;
        final String url;
        final long uid;

        Source(String game, String[] pkgs, String kind, String url, long uid) {
            this.game = game;
            this.pkgs = pkgs;
            this.kind = kind;
            this.url = url;
            this.uid = uid;
        }
    }

    private NewsFetcher() {
    }

    private static List<Source> sources() {
        ArrayList<Source> list = new ArrayList<>();
        String[] arknights = {"com.hypergryph.arknights", "com.hypergryph.arknights.bilibili"};
        String[] endfield = {"com.hypergryph.endfield"};
        String[] neverness = {"com.hottagames.yh.laohu"};

        list.add(new Source("明日方舟", arknights, "ak",
                "https://ak.hypergryph.com/news", 0));
        list.add(new Source("明日方舟", arknights, "bili", "", 161775300L));
        list.add(new Source("明日方舟", arknights, "biliArticle", "", 161775300L));
        list.add(new Source("明日方舟：终末地", endfield, "bili", "", 1265652806L));
        list.add(new Source("明日方舟：终末地", endfield, "biliArticle", "", 1265652806L));
        list.add(new Source("异环", neverness, "bili", "", 3546636978489848L));
        list.add(new Source("异环", neverness, "biliArticle", "", 3546636978489848L));

        String[] wuthering = {"com.kurogame.mingchao"};
        list.add(new Source("鸣潮", wuthering, "bili", "", 1955897084L));
        list.add(new Source("鸣潮", wuthering, "biliArticle", "", 1955897084L));

        String[] honor = {"com.tencent.tmgp.sgame"};
        list.add(new Source("王者荣耀", honor, "bili", "", 57863910L));
        list.add(new Source("王者荣耀", honor, "biliArticle", "", 57863910L));

        // 蓝色星原：旅谣（蛮啾）B 站官方账号「蓝色星原旅谣」。
        String[] azur = {"com.manjuu.promilia"};
        // 空间视频接口对她的风控比较严，改用搜索接口按账号过滤。
        list.add(new Source("蓝色星原：旅谣", azur, "bili", "", 3546569016085336L));
        list.add(new Source("蓝色星原：旅谣", azur, "biliSearch", "", 3546569016085336L));
        return list;
    }

    /**
     * 新游戏自动加载资讯：把当前已安装游戏与「已加载过」的包名集合比对，
     * 有新包名就立刻抓它对应的来源（后台线程），不影响界面。
     */
    /** 新游戏自动抓取：受设置控制，默认只在 Wi-Fi/以太网下联网。 */
    private static boolean shouldAutoFetch(Context context) {
        if (!Prefs.get().newsAutoNewGames()) return false;
        if (Prefs.get().newsAutoMobile()) return true;
        android.net.ConnectivityManager cm = (android.net.ConnectivityManager)
                context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        android.net.NetworkCapabilities caps =
                cm.getNetworkCapabilities(cm.getActiveNetwork());
        return caps != null
                && (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)
                || caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET));
    }

    public static void refreshForNewGames(Context context) {
        if (!Prefs.get().newsEnabled()) return;
        if (!shouldAutoFetch(context)) return;
        Db db = Db.get(context);
        java.util.Set<String> known = Prefs.get().newsKnownPkgs();
        java.util.LinkedHashSet<String> installed = new java.util.LinkedHashSet<>();
        java.util.ArrayList<String> added = new java.util.ArrayList<>();
        for (com.dsh.gamedock.core.Game game : db.allGames()) {
            if (!game.installed || game.hidden || game.isPc()) continue;
            installed.add(game.pkg);
            if (!known.contains(game.pkg)) added.add(game.pkg);
        }
        if (installed.isEmpty()) return;
        Prefs.get().setNewsKnownPkgs(installed);
        if (added.isEmpty()) return;

        java.util.ArrayList<Source> wanted = matchSources(added);
        if (wanted.isEmpty()) return;
        Context app = context.getApplicationContext();
        // 新游戏自动补抓是静默行为，不弹通知；与定时刷新共用互斥锁。
        new Thread(() -> {
            if (!FETCHING.compareAndSet(false, true)) return;
            try {
                fetchSources(app, wanted, false);
            } finally {
                FETCHING.set(false);
            }
        }, "news-new-game").start();
    }

    /** 筛选包含给定包名集合中任意包名的资讯源（去重）。 */
    private static java.util.ArrayList<Source> matchSources(java.util.Collection<String> pkgs) {
        java.util.ArrayList<Source> wanted = new java.util.ArrayList<>();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        for (Source source : sources()) {
            boolean match = false;
            for (String pkg : source.pkgs) {
                if (pkgs.contains(pkg)) {
                    match = true;
                    break;
                }
            }
            if (!match) continue;
            String key = source.kind + "|" + source.uid + "|" + source.url;
            if (seen.add(key)) wanted.add(source);
        }
        return wanted;
    }

    private static java.util.ArrayList<Source> installedSources(Context context) {
        java.util.HashSet<String> installed = new java.util.HashSet<>();
        for (com.dsh.gamedock.core.Game game : Db.get(context).allGames()) {
            if (game.installed && !game.hidden && !game.isPc()) installed.add(game.pkg);
        }
        return installed.isEmpty() ? new java.util.ArrayList<>() : matchSources(installed);
    }

    /** 忽略节流立刻抓一次。 */
    public static void refreshNow(Context context) {
        if (!Prefs.get().newsEnabled()) return;
        new Thread(() -> fetchAll(context.getApplicationContext(), false), "news-fetch").start();
    }

    /** 打开软件时用：距上次检查超过 1 小时才联网，仅抓取已安装游戏；用户已经在看资讯，不推通知。 */
    public static void maybeRefresh(Context context) {
        if (!Prefs.get().newsEnabled()) return;
        long now = System.currentTimeMillis();
        if (now - Prefs.get().newsLastCheck() < THROTTLE) return;
        new Thread(() -> fetchInstalled(context.getApplicationContext(), false), "news-fetch").start();
    }

    /** 同一时间只允许一次抓取：连点刷新/定时任务撞在一起时，后来的直接放弃。 */
    private static final java.util.concurrent.atomic.AtomicBoolean FETCHING =
            new java.util.concurrent.atomic.AtomicBoolean();

    /** 仅抓取已安装且未隐藏游戏的资讯（定时任务与自动刷新使用，避免为未装游戏空耗网络与触发风控）。 */
    public static int fetchInstalled(Context context, boolean notify) {
        if (!Prefs.get().newsEnabled()) return 0;
        if (!FETCHING.compareAndSet(false, true)) return 0;
        try {
            java.util.ArrayList<Source> wanted = installedSources(context);
            if (wanted.isEmpty()) return 0;
            boolean firstRun = Prefs.get().newsLastCheck() == 0;
            int[] fetchedCount = {0};
            int added = fetchSources(context, wanted, notify && !firstRun, fetchedCount);
            if (fetchedCount[0] > 0) {
                Prefs.get().setNewsLastCheck(System.currentTimeMillis());
            }
            return added;
        } finally {
            FETCHING.set(false);
        }
    }

    /** 抓取全部已配置来源（资讯页手动刷新用）；返回新增条数。firstRun 时不发通知，避免第一次装完狂弹。 */
    public static int fetchAll(Context context, boolean notify) {
        if (!Prefs.get().newsEnabled()) return 0;
        if (!FETCHING.compareAndSet(false, true)) return 0;
        try {
            boolean firstRun = Prefs.get().newsLastCheck() == 0;
            int[] fetchedCount = {0};
            int added = fetchSources(context, sources(), notify && !firstRun, fetchedCount);
            if (fetchedCount[0] > 0) {
                Prefs.get().setNewsLastCheck(System.currentTimeMillis());
            }
            return added;
        } finally {
            FETCHING.set(false);
        }
    }

    private static int fetchSources(Context context, List<Source> sources, boolean notify) {
        return fetchSources(context, sources, notify, null);
    }

    private static int fetchSources(Context context, List<Source> sources, boolean notify,
                                    int[] fetchedOut) {
        ArrayList<NewsItem> items = new ArrayList<>();
        for (Source source : sources) {
            try {
                ArrayList<NewsItem> fetched = new ArrayList<>();
                if ("ak".equals(source.kind)) {
                    fetched.addAll(fromHypergryph(source));
                } else if ("bili".equals(source.kind)) {
                    fetched.addAll(fromBilibili(source));
                    Thread.sleep(1500);
                } else if ("biliArticle".equals(source.kind)) {
                    fetched.addAll(fromBilibiliArticle(source));
                    Thread.sleep(1500);
                } else if ("biliSearch".equals(source.kind)) {
                    fetched.addAll(fromBiliSearch(source));
                    Thread.sleep(1500);
                }
                // 同一份内容关联多个包名（官服 / B 服），让各游戏详情页都能看到。
                for (NewsItem item : fetched) {
                    for (String pkg : source.pkgs) {
                        NewsItem copy = copy(item);
                        copy.pkg = pkg;
                        copy.id = item.id + "@" + pkg;
                        items.add(copy);
                    }
                }
            } catch (Throwable t) {
                // 单个来源失败仍静默跳过，但留痕：资讯不更新时诊断页能看出是哪个来源。
                ErrorLog.record("NewsFetcher." + source.kind + "(" + source.game + ")", t);
            }
        }
        if (fetchedOut != null) fetchedOut[0] = items.size();
        if (items.isEmpty()) return 0;
        long now = System.currentTimeMillis();
        for (NewsItem item : items) item.fetchedAt = now;
        java.util.Set<String> existing = Db.get(context).newsIds();
        int added = Db.get(context).insertNews(items);
        if (added > 0) {
            try {
                context.sendBroadcast(new android.content.Intent(
                        "com.dsh.gamedock.action.NEWS_UPDATED")
                        .setPackage(context.getPackageName()));
            } catch (Throwable ignored) {
            }
            if (Prefs.get().aiEnabled() && Prefs.get().aiAutoSummarize()
                    && NewsAiSummarizer.isConfigured()) {
                NewsAiSummarizer.summarizePendingAsync(context.getApplicationContext(), 8);
            }
        }
        backfillDescriptionsAsync(context);
        if (notify) {
            // 只把「真正新增」的条目交给通知；不再用整批抓取结果兜底，
            // 否则旧公告会被当成新消息推出去。notifyNew 里还会再过滤成一天内的。
            ArrayList<NewsItem> fresh = new ArrayList<>();
            for (NewsItem item : items) {
                if (!existing.contains(item.id)) fresh.add(item);
            }
            NewsNotifier.notifyNew(context, fresh, added);
        }
        return added;
    }

    private static NewsItem copy(NewsItem src) {
        NewsItem item = new NewsItem();
        item.id = src.id;
        item.pkg = src.pkg;
        item.game = src.game;
        item.source = src.source;
        item.title = src.title;
        item.summary = src.summary;
        item.aiTitle = src.aiTitle;
        item.aiSummary = src.aiSummary;
        item.url = src.url;
        item.imageUrl = src.imageUrl;
        item.extraImages = src.extraImages;
        item.publishedAt = src.publishedAt;
        item.fetchedAt = src.fetchedAt;
        item.read = src.read;
        return item;
    }

    // ------------------------------------------------------------------
    // 官方站点
    // ------------------------------------------------------------------

    /**
     * 列表项结构：{"cid":"8560","tab":"0","sticky":false,"title":"…","author":"…",
     * "displayTime":1796184000,...}。详情页地址固定为 /news/<cid>。
     * 之前抓的是页面里另一段带 link 的横幅数据，标题和链接会错位（「制作组通讯」跳到活动页）。
     */
    private static final Pattern AK_CID = Pattern.compile("\"cid\":\"(\\d+)\"");
    private static final Pattern AK_TITLE = Pattern.compile("\"title\":\"([^\"]{2,200})\"");
    private static final Pattern AK_TIME = Pattern.compile("\"displayTime\":(\\d+)");
    private static final Pattern AK_PCOVER = Pattern.compile("\"pcCover\":\"((?:https?:)?//[^\"]+)\"");
    private static final Pattern AK_MCOVER = Pattern.compile("\"mobileCover\":\"((?:https?:)?//[^\"]+)\"");
    private static final Pattern AK_COVER = Pattern.compile("\"cover\":\"((?:https?:)?//[^\"]+)\"");
    private static final Pattern AK_BRIEF = Pattern.compile("\"brief\":\"([^\"]{2,300})\"");
    private static final Pattern AK_SUMMARY = Pattern.compile("\"summary\":\"([^\"]{2,300})\"");

    private static List<NewsItem> fromHypergryph(Source source) {
        ArrayList<NewsItem> out = new ArrayList<>();
        String html = httpGet(source.url, null);
        if (html == null) return out;
        String json = html.replace("\\\"", "\"");
        Matcher ids = AK_CID.matcher(json);
        int count = 0;
        while (ids.find() && count < 12) {
            // 严格按当前公告对象的花括号边界切片，只读取这条公告自己的头图与简介，
            // 绝不跨对象误读、也不用官网轮播图硬凑无封面公告。
            String block = extractJsonObject(json, ids.start());
            if (block.isEmpty()) continue;
            String title = firstGroup(AK_TITLE, block);
            String time = firstGroup(AK_TIME, block);
            if (title.isEmpty() || time.isEmpty()) continue;
            String cover = firstGroup(AK_PCOVER, block);
            if (cover.isEmpty()) cover = firstGroup(AK_MCOVER, block);
            if (cover.isEmpty()) cover = firstGroup(AK_COVER, block);
            String cleanTitle = unescape(title);
            String rawSummary = firstGroup(AK_BRIEF, block);
            if (rawSummary.isEmpty()) rawSummary = firstGroup(AK_SUMMARY, block);

            NewsItem item = new NewsItem();
            item.id = "ak:" + ids.group(1);
            item.pkg = source.pkgs[0];
            item.game = source.game;
            item.source = "官网";
            item.title = cleanTitle;
            item.summary = cleanSummary(unescape(rawSummary), cleanTitle);
            item.url = "https://ak.hypergryph.com/news/" + ids.group(1);
            item.imageUrl = biliImage(cover);
            item.publishedAt = Long.parseLong(time) * 1000L;
            out.add(item);
            count++;
        }
        return out;
    }

    /** 从指定位置向外定位所属的单个 JSON 对象（{ ... }），避免正则跨对象串字段。 */
    private static String extractJsonObject(String json, int pos) {
        int open = json.lastIndexOf('{', pos);
        if (open < 0 || pos - open > 1200) return "";
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        int limit = Math.min(json.length(), open + 4000);
        for (int i = open; i < limit; i++) {
            char c = json.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
            } else {
                if (c == '"') {
                    inString = true;
                } else if (c == '{') {
                    depth++;
                } else if (c == '}') {
                    depth--;
                    if (depth == 0) return json.substring(open, i + 1);
                }
            }
        }
        return "";
    }

    private static String firstGroup(Pattern pattern, String text) {
        Matcher m = pattern.matcher(text);
        return m.find() ? m.group(1) : "";
    }

    // ------------------------------------------------------------------
    // B 站官方账号：视频 + 专栏（图文）
    // ------------------------------------------------------------------

    private static List<NewsItem> fromBilibili(Source source) {
        ArrayList<NewsItem> out = new ArrayList<>();
        String url = "https://api.bilibili.com/x/space/arc/search?mid=" + source.uid
                + "&ps=12&pn=1&order=pubdate";
        String json = biliJson(url);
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
                item.pkg = source.pkgs[0];
                item.game = source.game;
                item.source = "B站";
                item.title = stripTags(v.optString("title", ""));
                item.summary = cleanSummary(v.optString("description", ""), item.title);
                item.url = "https://www.bilibili.com/video/" + bvid;
                item.imageUrl = biliImage(v.optString("pic", ""));
                item.publishedAt = v.optLong("created", 0) * 1000L;
                out.add(item);
            }
        } catch (Throwable t) {
            ErrorLog.record("NewsFetcher.fromBilibili", t);
        }
        return out;
    }

    /** B 站专栏/图文：官方账号发布的非视频公告也能进资讯并跳转 B 站。 */
    private static List<NewsItem> fromBilibiliArticle(Source source) {
        ArrayList<NewsItem> out = new ArrayList<>();
        String url = "https://api.bilibili.com/x/space/article?mid=" + source.uid
                + "&ps=10&pn=1&sort=publish_time";
        String json = biliJson(url);
        if (json == null) return out;
        try {
            org.json.JSONObject root = new org.json.JSONObject(json);
            if (root.optInt("code", -1) != 0) return out;
            org.json.JSONArray list = root.optJSONObject("data") == null ? null
                    : root.optJSONObject("data").optJSONArray("articles");
            if (list == null) return out;
            for (int i = 0; i < Math.min(list.length(), 10); i++) {
                org.json.JSONObject v = list.optJSONObject(i);
                if (v == null) continue;
                long id = v.optLong("id", 0);
                if (id <= 0) continue;
                NewsItem item = new NewsItem();
                item.id = "cv:" + id;
                item.pkg = source.pkgs[0];
                item.game = source.game;
                item.source = "B站";
                item.title = stripTags(v.optString("title", ""));
                item.summary = cleanSummary(v.optString("summary", ""), item.title);
                item.url = "https://www.bilibili.com/read/cv" + id;
                // 主头图取专栏 banner_url；若专栏列表自带多张预览图（image_urls），记录到 extraImages 供多图横滑。
                item.imageUrl = biliImage(v.optString("banner_url", ""));
                org.json.JSONArray imgs = v.optJSONArray("image_urls");
                if (imgs != null && imgs.length() > 0) {
                    StringBuilder extra = new StringBuilder();
                    int addedImgs = 0;
                    for (int j = 0; j < imgs.length() && addedImgs < 4; j++) {
                        String u = biliImage(imgs.optString(j, ""));
                        if (u.isEmpty() || u.equals(item.imageUrl)) continue;
                        if (extra.length() > 0) extra.append('\n');
                        extra.append(u);
                        addedImgs++;
                    }
                    item.extraImages = extra.toString();
                }
                item.publishedAt = v.optLong("publish_time", 0) * 1000L;
                out.add(item);
            }
        } catch (Throwable t) {
            ErrorLog.record("NewsFetcher.fromBilibiliArticle", t);
        }
        return out;
    }

    /**
     * 按关键词搜索 B 站视频，只保留官方账号（mid 匹配）发布的条目。
     * 空间视频列表接口对部分账号风控较严，搜索接口能稳定拿到官方 PV 封面。
     */
    private static List<NewsItem> fromBiliSearch(Source source) {
        ArrayList<NewsItem> out = new ArrayList<>();
        String keyword;
        try {
            // 搜索词去掉冒号等标点：官方账号名是「蓝色星原旅谣」，带冒号搜不到。
            String query = source.game.replace("：", "").replace(":", "")
                    .replace(" ", "").replace("　", "");
            keyword = java.net.URLEncoder.encode(query, "UTF-8");
        } catch (Throwable t) {
            return out;
        }
        // 官方账号的视频在搜索结果里排名不一定靠前，翻几页按 mid 过滤。
        for (int page = 1; page <= 5; page++) {
            String json = biliJson("https://api.bilibili.com/x/web-interface/search/type"
                    + "?search_type=video&keyword=" + keyword + "&ps=20&pn=" + page);
            if (json == null) break;
            try {
                org.json.JSONObject root = new org.json.JSONObject(json);
                if (root.optInt("code", -1) != 0) break;
                org.json.JSONObject data = root.optJSONObject("data");
                if (data == null) break;
                org.json.JSONArray list = data.optJSONArray("result");
                if (list == null || list.length() == 0) break;
                for (int i = 0; i < list.length(); i++) {
                    org.json.JSONObject v = list.optJSONObject(i);
                    if (v == null) continue;
                    if (v.optLong("mid", 0) != source.uid) continue;
                    String bvid = v.optString("bvid", "");
                    if (bvid.isEmpty()) continue;
                    NewsItem item = new NewsItem();
                    item.id = "bili:" + bvid;
                    item.pkg = source.pkgs[0];
                    item.game = source.game;
                    item.source = "B站";
                    item.title = stripTags(v.optString("title", ""));
                    item.summary = cleanSummary(v.optString("description", ""), item.title);
                    item.url = "https://www.bilibili.com/video/" + bvid;
                    item.imageUrl = biliImage(v.optString("pic", ""));
                    item.publishedAt = v.optLong("pubdate", 0) * 1000L;
                    out.add(item);
                }
            } catch (Throwable ignored) {
            }
            try {
                Thread.sleep(1200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return out;
    }

    private static final java.util.concurrent.atomic.AtomicBoolean BACKFILLING =
            new java.util.concurrent.atomic.AtomicBoolean();
    private static final java.util.Set<String> BACKFILL_TRIED =
            java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<>());

    /**
     * 后台补抓 B 站视频简介：对库里近期还没简介的 B 站视频调用 view?bvid= 接口
     * 拉取视频下方完整简介并持久化，已抓过或无简介的同会话不重复请求。
     */
    public static void backfillDescriptionsAsync(Context context) {
        if (context == null || !Prefs.get().newsEnabled()) return;
        if (!BACKFILLING.compareAndSet(false, true)) return;
        final Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                Db db = Db.get(app);
                List<String[]> missing = db.recentBiliWithoutSummary(12);
                int updated = 0;
                for (String[] pair : missing) {
                    String bvid = pair[0];
                    String title = pair[1];
                    if (!BACKFILL_TRIED.add(bvid)) continue;
                    String desc = fetchBiliVideoDesc(bvid, title);
                    if (!desc.isEmpty()) {
                        db.updateNewsSummaryForBvid(bvid, desc);
                        updated++;
                    }
                    try {
                        Thread.sleep(320);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
                if (updated > 0) {
                    try {
                        app.sendBroadcast(new android.content.Intent(
                                "com.dsh.gamedock.action.NEWS_UPDATED")
                                .setPackage(app.getPackageName()));
                    } catch (Throwable ignored) {
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                BACKFILLING.set(false);
            }
        }, "news-desc-backfill").start();
    }

    /** 调用 B 站视频详情公开接口读取视频下方完整简介（data.desc / desc_v2）。 */
    private static String fetchBiliVideoDesc(String bvid, String title) {
        String json = httpGet("https://api.bilibili.com/x/web-interface/view?bvid=" + bvid, cookie());
        if (json == null || !json.trim().startsWith("{")) return "";
        try {
            org.json.JSONObject root = new org.json.JSONObject(json);
            if (root.optInt("code", -1) != 0) return "";
            org.json.JSONObject data = root.optJSONObject("data");
            if (data == null) return "";
            String desc = data.optString("desc", "");
            if (desc.trim().isEmpty()) {
                org.json.JSONArray v2 = data.optJSONArray("desc_v2");
                if (v2 != null && v2.length() > 0) {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < v2.length(); i++) {
                        org.json.JSONObject seg = v2.optJSONObject(i);
                        if (seg == null) continue;
                        String raw = seg.optString("raw_text", "");
                        if (!raw.isEmpty()) {
                            if (sb.length() > 0) sb.append('\n');
                            sb.append(raw);
                        }
                    }
                    desc = sb.toString();
                }
            }
            return cleanSummary(desc, title);
        } catch (Throwable ignored) {
            return "";
        }
    }

    /** 清洗摘要/视频简介：去 HTML 标签、保留自然换行、过滤占位符与复读标题。 */
    private static String cleanSummary(String raw, String title) {
        if (raw == null) return "";
        String stripped = raw.replaceAll("<[^>]+>", " ")
                .replace("\r\n", "\n").replace('\r', '\n').replace('\t', ' ');
        String[] lines = stripped.split("\n");
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            String trimmed = line.replaceAll("[ \\u00A0]+", " ").trim();
            if (trimmed.isEmpty()) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(trimmed);
            if (sb.length() > 460) break;
        }
        String value = sb.toString().trim();
        if (value.isEmpty() || "-".equals(value) || "暂无简介".equals(value) || "无".equals(value)) {
            return "";
        }
        if (title != null && value.equals(title.trim())) return "";
        return value.length() > 420 ? value.substring(0, 420) + "…" : value;
    }

    /** 已配置资讯来源的游戏名（资讯页筛选 chips 用，即使暂时没抓到内容）。 */
    public static java.util.List<String> configuredGames() {
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        for (Source source : sources()) out.add(source.game);
        return new java.util.ArrayList<>(out);
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    /** B 站图片地址以 // 开头，补全协议；没有时返回空串。 */
    private static String biliImage(String url) {
        if (url == null) return "";
        String s = url.trim();
        if (s.startsWith("//")) return "https:" + s;
        // Android 默认禁止明文 HTTP，B 站返回的 http 图必须升级到 https 才能下载。
        if (s.startsWith("http://")) return "https://" + s.substring("http://".length());
        return s;
    }

    /** B 站匿名接口容易触发反爬：失败后间隔重试一次，仍失败就跳过该来源。 */
    private static String biliJson(String url) {
        for (int attempt = 0; attempt < 3; attempt++) {
            String json = httpGet(url, cookie());
            if (json != null && json.trim().startsWith("{")) return json;
            try {
                Thread.sleep(2200);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        return null;
    }

    private static String cookie() {
        // 登录过就用登录态（不受匿名风控限制），否则退回匿名 buvid3。
        String saved = Prefs.get().biliCookie();
        if (saved != null && !saved.isEmpty()) return saved;
        long now = System.currentTimeMillis() / 1000L;
        String buvid3 = UUID.randomUUID().toString().replace("-", "") + "infoc";
        String lsid = Long.toHexString(System.currentTimeMillis()).toUpperCase();
        return "buvid3=" + buvid3 + "; b_nut=" + now + "; b_lsid=" + lsid
                + "; CURRENT_FNVAL=4048; buvid4=" + buvid3;
    }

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
            if (url != null && url.contains("bilibili.com")) {
                conn.setRequestProperty("Referer", "https://space.bilibili.com/");
            }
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
        } catch (Throwable t) {
            // 网络层失败留痕（重试的重复记录会被 ErrorLog 合并计数）；
            // 非 2xx 是风控/限流的常态，仍静默返回 null 不记录。
            ErrorLog.record("NewsFetcher.httpGet", t);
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
