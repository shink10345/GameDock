package com.dsh.gamedock.core;

import com.dsh.gamedock.scan.ChannelResolver;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 同一游戏的不同渠道服（官服 / B 服 / 小米服…）。
 *
 * <p>判定用两条，满足其一即可：包名去掉渠道后缀后相同（官服 = 渠道服 + 后缀），
 * 或标题去掉渠道词后相同（有些渠道服包名改过、只靠标题能认出来）。</p>
 */
public final class GameSiblings {

    /** 标题里出现时视为渠道标记，不参与“同一游戏”的比对。 */
    private static final String[] TITLE_WORDS = {
            "官方服", "官服", "官方", "B服", "B站服", "哔哩哔哩服", "b站服",
            "小米服", "华为服", "OPPO服", "vivo服", "TapTap服", "应用宝服",
            "九游服", "4399服", "三星服", "百度服", "360服", "魅族服",
            "联想服", "豌豆荚服", "渠道服"};

    private GameSiblings() {
    }

    /** 返回同一游戏的其它渠道服（已安装、且不是自己）。 */
    public static List<Game> of(List<Game> all, Game self) {
        List<Game> out = new ArrayList<>();
        if (all == null || self == null) return out;
        String base = ChannelResolver.stripSuffix(self.pkg);
        String title = normTitle(self.title);
        for (Game g : all) {
            if (g == null || g.pkg.equals(self.pkg) || !g.installed) continue;
            boolean sameBase = !base.isEmpty()
                    && base.equals(ChannelResolver.stripSuffix(g.pkg));
            boolean sameTitle = title.length() > 1 && title.equals(normTitle(g.title));
            if (sameBase || sameTitle) out.add(g);
        }
        return out;
    }

    static String normTitle(String title) {
        if (title == null) return "";
        String t = title.toLowerCase(Locale.ROOT);
        for (String word : TITLE_WORDS) {
            t = t.replace(word.toLowerCase(Locale.ROOT), "");
        }
        return t.replaceAll("[\\s\\p{Punct}（）()：:·・\\-]", "");
    }
}
