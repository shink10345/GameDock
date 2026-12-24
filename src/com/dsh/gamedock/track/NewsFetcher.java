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
            if (!game.installed || game.isPc()) continue;
            installed.add(game.pkg);
            if (!known.contains(game.pkg)) added.add(game.pkg);
        }
        if (installed.isEmpty()) return;
        Prefs.get().setNewsKnownPkgs(installed);
        if (added.isEmpty()) return;

        java.util.ArrayList<Source> wanted = new java.util.ArrayList<>();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        for (Source source : sources()) {
            boolean match = false;
            for (String pkg : source.pkgs) {
                if (added.contains(pkg)) {
                    match = true;
                    break;
                }
            }
            if (!match) continue;
            String key = source.kind + "|" + source.uid + "|" + source.url;
            if (seen.add(key)) wanted.add(source);
        }
        if (wanted.isEmpty()) return;
        Context app = context.getApplicationContext();
        // 新游戏自动补抓是静默行为，不弹通知。
        new Thread(() -> fetchSources(app, wanted, false), "news-new-game").start();
    }

    /** 忽略节流立刻抓一次：启动时发现头版还有游戏缺封面图时用。 */
    public static void refreshNow(Context context) {
        if (!Prefs.get().newsEnabled()) return;
        new Thread(() -> fetchAll(context.getApplicationContext(), false), "news-fetch").start();
    }

    /** 打开软件时用：距上次检查超过 1 小时才联网；用户已经在看资讯，不推通知。 */
    public static void maybeRefresh(Context context) {
        if (!Prefs.get().newsEnabled()) return;
        long now = System.currentTimeMillis();
        if (now - Prefs.get().newsLastCheck() < THROTTLE) return;
        new Thread(() -> fetchAll(context.getApplicationContext(), false), "news-fetch").start();
    }

    /** 同一时间只允许一次抓取：连点刷新/定时任务撞在一起时，后来的直接放弃。 */
    private static final java.util.concurrent.atomic.AtomicBoolean FETCHING =
            new java.util.concurrent.atomic.AtomicBoolean();

    /** 抓取全部来源；返回新增条数。firstRun 时不发通知，避免第一次装完狂弹。 */
    public static int fetchAll(Context context, boolean notify) {
        if (!Prefs.get().newsEnabled()) return 0;
        if (!FETCHING.compareAndSet(false, true)) return 0;
        try {
            boolean firstRun = Prefs.get().newsLastCheck() == 0;
            int added = fetchSources(context, sources(), notify && !firstRun);
            Prefs.get().setNewsLastCheck(System.currentTimeMillis());
            return added;
        } finally {
            FETCHING.set(false);
        }
    }

    private static int fetchSources(Context context, List<Source> sources, boolean notify) {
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
        long now = System.currentTimeMillis();
        for (NewsItem item : items) item.fetchedAt = now;
        fillMissingCovers(items);
        java.util.Set<String> existing = Db.get(context).newsIds();
        int added = Db.get(context).insertNews(items);
        if (added > 0) {
            // 新资讯可能带新封面：通知界面刷新头版，不必杀进程重启。
            try {
                context.sendBroadcast(new android.content.Intent(
                        "com.dsh.gamedock.action.NEWS_UPDATED")
                        .setPackage(context.getPackageName()));
            } catch (Throwable ignored) {
            }
        }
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
        item.url = src.url;
        item.imageUrl = src.imageUrl;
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
    private static final Pattern AK_PCOVER = Pattern.compile("\"pcCover\":\"([^\"]+)\"");
    private static final Pattern AK_MCOVER = Pattern.compile("\"mobileCover\":\"([^\"]+)\"");
    /** 轮播图数据：公告本身没有封面，官方宣传图在 bannerData 里。 */
    private static final Pattern AK_BANNER = Pattern.compile(
            "\"bannerData\":.*?\"pcCover\":\"([^\"]+)\"", Pattern.DOTALL);

    private static List<NewsItem> fromHypergryph(Source source) {
        ArrayList<NewsItem> out = new ArrayList<>();
        String html = httpGet(source.url, null);
        if (html == null) return out;
        String json = html.replace("\\\"", "\"");
        Matcher bannerMatcher = AK_BANNER.matcher(json);
        String banner = bannerMatcher.find() ? bannerMatcher.group(1) : "";
        Matcher ids = AK_CID.matcher(json);
        int count = 0;
        while (ids.find() && count < 12) {
            // 每个公告对象从自己的 cid 开始，到下一个 cid 之前结束；
            // 对象里逐字段取标题/时间/封面（鹰角页面用 pcCover / mobileCover 存封面）。
            int start = ids.start();
            Matcher next = AK_CID.matcher(json);
            int end = next.find(ids.end()) ? next.start() : json.length();
            String block = json.substring(start, Math.min(end, start + 3000));
            String title = firstGroup(AK_TITLE, block);
            String time = firstGroup(AK_TIME, block);
            if (title.isEmpty() || time.isEmpty()) continue;
            String cover = firstGroup(AK_PCOVER, block);
            if (cover.isEmpty()) cover = firstGroup(AK_MCOVER, block);
            // 公告自己没有封面：用官网轮播的首张宣传图顶上，头版才有图可用。
            if (cover.isEmpty()) cover = banner;
            NewsItem item = new NewsItem();
            item.id = "ak:" + ids.group(1);
            item.pkg = source.pkgs[0];
            item.game = source.game;
            item.source = "官网";
            item.title = unescape(title);
            item.url = "https://ak.hypergryph.com/news/" + ids.group(1);
            item.imageUrl = cover;
            item.publishedAt = Long.parseLong(time) * 1000L;
            out.add(item);
            count++;
        }
        return out;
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
                item.url = "https://www.bilibili.com/read/cv" + id;
                item.imageUrl = biliImage(v.optString("banner_url", ""));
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

    /** 已配置资讯来源的游戏名（资讯页筛选 chips 用，即使暂时没抓到内容）。 */
    public static java.util.List<String> configuredGames() {
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        for (Source source : sources()) out.add(source.game);
        return new java.util.ArrayList<>(out);
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private static final java.util.regex.Pattern OG_IMAGE_A =
            java.util.regex.Pattern.compile(
                    "<meta[^>]+property=[\"']og:image[\"'][^>]*content=[\"']([^\"']+)[\"']",
                    java.util.regex.Pattern.CASE_INSENSITIVE);
    private static final java.util.regex.Pattern OG_IMAGE_B =
            java.util.regex.Pattern.compile(
                    "<meta[^>]+content=[\"']([^\"']+)[\"'][^>]*property=[\"']og:image[\"']",
                    java.util.regex.Pattern.CASE_INSENSITIVE);

    /**
     * 封面兜底：列表接口对视频有风控、专栏列表的 banner 常为空，
     * 对每个游戏最新一条没图的资讯，再用「视频详情 / 专栏详情」接口取封面。
     */
    private static void fillMissingCovers(List<NewsItem> items) {
        // 同一个游戏可能同时有官网公告（页面没有 og:image）与 B 站内容，
        // 每个包最多试最新的 3 条，避免被排在前面但没图的那条挡住。
        java.util.LinkedHashMap<String, java.util.List<NewsItem>> perPkg =
                new java.util.LinkedHashMap<>();
        for (NewsItem item : items) {
            if (item.imageUrl != null && !item.imageUrl.isEmpty()) continue;
            // 只有 B 站视频 / 专栏能用详情接口取封面；官网公告页没有可用的封面字段。
            if (!hasCoverSource(item.url)) continue;
            java.util.List<NewsItem> list = perPkg.get(item.pkg);
            if (list == null) {
                list = new java.util.ArrayList<>();
                perPkg.put(item.pkg, list);
            }
            list.add(item);
        }
        for (java.util.List<NewsItem> list : perPkg.values()) {
            list.sort((a, b) -> Long.compare(b.publishedAt, a.publishedAt));
            int size = Math.min(3, list.size());
            for (int i = 0; i < size; i++) {
                NewsItem item = list.get(i);
                String image = coverFromUrl(item.url);
                if (!image.isEmpty()) {
                    item.imageUrl = image;
                    break;
                }
                try {
                    Thread.sleep(1200);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    private static boolean hasCoverSource(String url) {
        return url != null && (url.contains("/read/cv") || url.contains("/video/BV"));
    }

    /** 从资讯链接判断是视频还是专栏，调对应详情接口取封面。 */
    private static String coverFromUrl(String url) {
        if (url == null) return "";
        int cv = url.indexOf("/read/cv");
        if (cv >= 0) {
            return articleCover(url.substring(cv + "/read/cv".length()));
        }
        int bv = url.indexOf("/video/BV");
        if (bv >= 0) {
            return videoCover(url.substring(bv + "/video/".length()));
        }
        return "";
    }

    private static String articleCover(String cvId) {
        if (cvId == null || cvId.isEmpty()) return "";
        String json = biliJson("https://api.bilibili.com/x/article/viewinfo?id=" + cvId
                + "&mobi_app=pc");
        if (json == null) return "";
        try {
            org.json.JSONObject root = new org.json.JSONObject(json);
            if (root.optInt("code", -1) != 0) return "";
            org.json.JSONObject data = root.optJSONObject("data");
            if (data == null) return "";
            String banner = data.optString("banner_url", "");
            if (banner != null && !banner.isEmpty()) return biliImage(banner);
            org.json.JSONArray images = data.optJSONArray("image_urls");
            if (images != null && images.length() > 0) {
                return biliImage(images.optString(0, ""));
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static String videoCover(String bvid) {
        if (bvid == null || bvid.isEmpty()) return "";
        String json = biliJson("https://api.bilibili.com/x/web-interface/view?bvid=" + bvid);
        if (json == null) return "";
        try {
            org.json.JSONObject root = new org.json.JSONObject(json);
            if (root.optInt("code", -1) != 0) return "";
            org.json.JSONObject data = root.optJSONObject("data");
            if (data == null) return "";
            return biliImage(data.optString("pic", ""));
        } catch (Throwable ignored) {
        }
        return "";
    }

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
            conn.setRequestProperty("Referer", "https://space.bilibili.com/");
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
