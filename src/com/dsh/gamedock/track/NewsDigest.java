package com.dsh.gamedock.track;

import com.dsh.gamedock.core.NewsItem;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
            for (NewsItem item : items) {
                if ("官网".equals(item.source)) return item;
            }
            return items.isEmpty() ? null : items.get(0);
        }
    }

    private NewsDigest() {
    }

    public static List<Group> group(List<NewsItem> items) {
        LinkedHashMap<String, Group> map = new LinkedHashMap<>();
        for (NewsItem item : items) {
            String key = normalize(item.title);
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
