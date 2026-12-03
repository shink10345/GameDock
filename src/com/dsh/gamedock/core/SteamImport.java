package com.dsh.gamedock.core;

import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Steam 库导入（只读）。
 *
 * <p>用 Steam Web API 的 {@code IPlayerService/GetOwnedGames} 拿「已购游戏 + 总时长 +
 * 最后游玩」。资料必须是公开的；只有聚合值，没有逐局会话——所以这些记录只进「累计」，
 * 不进每日趋势（口径见 docs/PC板块构想.md）。</p>
 *
 * <p>纯 HttpURLConnection，无第三方库；必须在后台线程调用。</p>
 */
public final class SteamImport {

    private static final String ENDPOINT =
            "https://api.steampowered.com/IPlayerService/GetOwnedGames/v1/";
    /** 导入记录的 pkg 前缀，避免和手机包名冲突。 */
    public static final String PKG_PREFIX = "pc:steam:";

    private SteamImport() {
    }

    /** 导入结果：成功返回游戏列表，失败抛带可读原因的异常。 */
    public static List<Game> fetch(String steamId, String apiKey) throws Exception {
        if (TextUtils.isEmpty(steamId) || TextUtils.isEmpty(apiKey)) {
            throw new IllegalArgumentException("需要 SteamID64 和 API Key");
        }
        String url = ENDPOINT
                + "?key=" + enc(apiKey)
                + "&steamid=" + enc(steamId)
                + "&include_appinfo=1&include_played_free_games=1&format=json";
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(12000);
            conn.setReadTimeout(20000);
            conn.setRequestProperty("Accept", "application/json");
            int code = conn.getResponseCode();
            if (code != 200) {
                throw new IllegalStateException(httpMessage(code));
            }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) sb.append(line);
            }
            return parse(sb.toString());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** 把常见的 HTTP 状态翻译成能照做的提示。 */
    private static String httpMessage(int code) {
        switch (code) {
            case 400: return "SteamID64 格式不对";
            case 401: return "API Key 无效";
            case 403: return "API Key 没有权限（检查是否从 Steam 帮助页新申请）";
            case 429: return "请求太频繁，过几分钟再试";
            default: return "Steam 返回 HTTP " + code;
        }
    }

    /** 解析 GetOwnedGames 的 JSON；空 response 说明资料不公开或没有游戏。 */
    static List<Game> parse(String json) throws Exception {
        List<Game> out = new ArrayList<>();
        JSONObject root = new JSONObject(json);
        JSONObject response = root.optJSONObject("response");
        if (response == null) throw new IllegalStateException("Steam 返回格式不认识");
        JSONArray games = response.optJSONArray("games");
        if (games == null) {
            throw new IllegalStateException("没有读到游戏：请把「游戏详情」设为公开，或确认 SteamID");
        }
        long now = System.currentTimeMillis();
        for (int i = 0; i < games.length(); i++) {
            JSONObject item = games.optJSONObject(i);
            if (item == null) continue;
            int appid = item.optInt("appid", 0);
            String name = item.optString("name", "").trim();
            if (appid <= 0 || name.isEmpty()) continue;
            Game g = new Game(PKG_PREFIX + appid);
            g.title = name;
            g.platform = Game.PLATFORM_PC;
            g.externalId = String.valueOf(appid);
            g.sourceDevice = "Steam";
            g.channelId = "steam";
            g.channelName = "Steam";
            g.channelSource = "steam";
            long minutes = Math.max(0L, item.optLong("playtime_forever", 0L));
            // 0 分钟的游戏不进库：Steam 库里常有几百款只领过没玩的，导入只会把列表灌满。
            if (minutes <= 0) continue;
            g.externalMs = minutes * 60_000L;
            long last = item.optLong("rtime_last_played", 0L) * 1000L;
            g.lastPlayed = last > 0 ? last : 0L;
            g.launchable = false;
            g.installed = true;
            g.source = Game.SOURCE_MANUAL;
            g.addedAt = now;
            g.durationSource = 1;
            out.add(g);
        }
        return out;
    }

    private static String enc(String value) throws Exception {
        return URLEncoder.encode(value == null ? "" : value, "UTF-8");
    }
}
