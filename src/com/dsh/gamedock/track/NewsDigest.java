package com.dsh.gamedock.track;

import com.dsh.gamedock.core.NewsItem;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 资讯聚合：同一款游戏、同一条内容被多个渠道（官网 / B 站）发布时合并成一组，
 * 显示「官网 · B站」，点开时优先跳官网原文；只有一个渠道时保留该渠道名。
 */
public final class NewsDigest {

    public static final class Group {
        public String title = "";
        public String game = "";
        public String sources = "";
        public long publishedAt;
        public final List<NewsItem> items = new ArrayList<>();

        /** 打开时优先用官网；没有官网再用第一条（通常是 B 站视频）。 */
        public NewsItem primary() {
            return primary(false);
        }

        /** preferBili=true 时优先打开 B 站条目（用户设置），没有再用官网。 */
        public NewsItem primary(boolean preferBili) {
            String wanted = preferBili ? "B站" : "官网";
            for (NewsItem item : items) {
                if (wanted.equals(item.source)) return item;
            }
            return items.isEmpty() ? null : items.get(0);
        }
    }

    private NewsDigest() {
    }

    private static final Pattern QUOTED = Pattern.compile("[「《]([^」》]{2,30})[」》]");

    public static List<Group> group(List<NewsItem> items) {
        LinkedHashMap<String, Group> map = new LinkedHashMap<>();
        for (NewsItem item : items) {
            // 游戏名也进聚合键：不同游戏的事件名可能撞车，绝不能合到同一张卡上。
            String key = (item.game == null ? "" : item.game) + "|" + key(item.title, item.game);
            if (key.isEmpty()) key = item.id;
            Group group = map.get(key);
            if (group == null) {
                group = new Group();
                group.title = item.title;
                group.game = item.game;
                group.items.add(item);
                group.publishedAt = item.publishedAt;
                map.put(key, group);
            } else {
                group.items.add(item);
                if (item.publishedAt > group.publishedAt) group.publishedAt = item.publishedAt;
            }
        }
        ArrayList<Group> out = new ArrayList<>(map.values());
        for (Group group : out) {
            group.sources = sources(group.items);
        }
        return out;
    }

    private static String sources(List<NewsItem> items) {
        StringBuilder sb = new StringBuilder();
        for (NewsItem item : items) {
            if (item.source == null || item.source.isEmpty()) continue;
            if (sb.indexOf(item.source) >= 0) continue;
            if (sb.length() > 0) sb.append(" · ");
            sb.append(item.source);
        }
        return sb.toString();
    }

    /**
     * 聚合键：优先用标题里「」/《》括起来的事件名（跳过游戏名本身），
     * 这样「SideStory「星星不愿入睡」限时活动即将开启」和「《明日方舟》SideStory「星星不愿入睡」宣传PV」
     * 能归到同一组；没有括号的标题退回整句归一化。
     */
    static String key(String title, String game) {
        if (title == null) return "";
        Matcher m = QUOTED.matcher(title);
        while (m.find()) {
            String inner = m.group(1);
            if (inner == null) continue;
            String clean = inner.trim();
            if (clean.isEmpty() || clean.equals(game) || "明日方舟".equals(clean)) continue;
            if (clean.length() < 2) continue;
            return "q:" + normalize(clean);
        }
        return normalize(title);
    }

    /** 只保留文字与数字，去掉空白/标点/《》，用于跨渠道去重。 */
    static String normalize(String title) {
        if (title == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < title.length(); i++) {
            char c = title.charAt(i);
            if (Character.isLetterOrDigit(c)) sb.append(Character.toLowerCase(c));
        }
        return sb.toString();
    }
}
