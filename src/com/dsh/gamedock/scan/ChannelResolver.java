package com.dsh.gamedock.scan;

import android.content.pm.ApplicationInfo;
import android.content.pm.InstallSourceInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;

import com.dsh.gamedock.core.ChannelInfo;

import java.util.Locale;

/**
 * 渠道识别。规则顺序：APK 清单中的渠道元数据 → 包名渠道后缀 → 安装来源 → 发行商。
 * 所有映射表都集中在这里，用户可以直接增删。
 */
public final class ChannelResolver {

    private static final String[][] INSTALLERS = {
            {"com.android.vending", "play", "Google Play"},
            {"com.tencent.android.qqdownloader", "yyb", "应用宝"},
            {"com.tencent.mobileqq", "qq", "QQ"},
            {"com.taptap.global", "taptap", "TapTap"},
            {"com.taptap", "taptap", "TapTap"},
            {"com.xiaomi.market", "mi", "小米应用商店"},
            {"com.xiaomi.gamecenter", "mi", "小米游戏中心"},
            {"com.huawei.appmarket", "huawei", "华为应用市场"},
            {"com.huawei.gamebox", "huawei", "华为游戏中心"},
            {"com.heytap.market", "oppo", "OPPO 软件商店"},
            {"com.oppo.market", "oppo", "OPPO 软件商店"},
            {"com.bbk.appstore", "vivo", "vivo 应用商店"},
            {"com.vivo.appstore", "vivo", "vivo 应用商店"},
            {"com.qihoo.appstore", "360", "360 手机助手"},
            {"com.baidu.appsearch", "baidu", "百度手机助手"},
            {"com.wandoujia.phoenix2", "wandoujia", "豌豆荚"},
            {"com.sec.android.app.samsungapps", "samsung", "三星应用商店"},
            {"com.coolapk.market", "coolapk", "酷安"},
            {"tv.danmaku.bili", "bilibili", "哔哩哔哩"},
            {"com.leiting.game", "leiting", "雷霆游戏"},
            {"com.uc.mobile", "uc", "UC 浏览器"},
            {"com.m4399.gamecenter", "4399", "4399 游戏盒"},
            {"com.qihoo.game", "360", "360 游戏"},
            {"com.lenovo.leos.appstore", "lenovo", "联想应用商店"},
            {"com.meizu.mstore", "meizu", "魅族应用商店"},
            {"com.dsh.gamedock", "manual", "手动添加"},
    };

    private static final String[][] SUFFIXES = {
            {".bilibili", "bilibili", "B服"},
            {".mihoyo", "mihoyo", "米哈游"},
            {".mi", "mi", "小米服"},
            {".xiaomi", "mi", "小米服"},
            {".huawei", "huawei", "华为服"},
            {".oppo", "oppo", "OPPO服"},
            {".vivo", "vivo", "vivo服"},
            {".yyb", "yyb", "应用宝服"},
            {".uc", "uc", "九游服"},
            {".9game", "uc", "九游服"},
            {".4399", "4399", "4399服"},
            {".m4399", "4399", "4399服"},
            {".samsung", "samsung", "三星服"},
            {".tap", "taptap", "TapTap服"},
            {".taptap", "taptap", "TapTap服"},
            {".bd", "baidu", "百度服"},
            {".baidu", "baidu", "百度服"},
            {".360", "360", "360服"},
            {".wandoujia", "wandoujia", "豌豆荚服"},
            {".lenovo", "lenovo", "联想服"},
            {".meizu", "meizu", "魅族服"},
            {".wn", "wn", "应用汇服"},
    };

    /** 去掉包名里的渠道后缀，得到同一游戏的基包名（识别“不同服”用）。 */
    public static String stripSuffix(String pkg) {
        if (pkg == null) return "";
        String lower = pkg.toLowerCase(Locale.ROOT);
        for (String[] row : SUFFIXES) {
            if (lower.endsWith(row[0])) {
                return pkg.substring(0, pkg.length() - row[0].length());
            }
        }
        return pkg;
    }

    private static final String[][] PUBLISHERS = {
            {"com.tencent.tmgp.", "tencent", "腾讯游戏"},
            {"com.tencent.ig", "tencent", "腾讯游戏"},
            {"com.tencent.lolm", "tencent", "腾讯游戏"},
            {"com.tencent.jkchess", "tencent", "腾讯游戏"},
            {"com.tencent.qqgame", "tencent", "腾讯游戏"},
            {"com.miHoYo.", "mihoyo", "米哈游"},
            {"com.HoYoverse.", "mihoyo", "米哈游"},
            {"com.hypergryph.", "hypergryph", "鹰角网络"},
            {"com.gryphline.", "hypergryph", "鹰角网络"},
            {"com.kurogame.", "kuro", "库洛游戏"},
            {"com.manjuu.", "manjuu", "蛮啾网络"},
            {"com.hottagames.", "hotta", "Hotta Studio"},
            {"com.papegames.", "paper", "叠纸游戏"},
            {"com.bluepoch.", "bluepoch", "深蓝互动"},
            {"com.netease.", "netease", "网易游戏"},
            {"com.bilibili.", "bilibili", "哔哩哔哩"},
            {"com.Yostar.", "yostar", "悠星网络"},
            {"com.zlongame.", "zlongame", "紫龙游戏"},
            {"com.hermes.", "hermes", "Hermes"},
            {"com.supercell.", "supercell", "Supercell"},
            {"com.mojang.", "mojang", "Mojang"},
            {"com.roblox.", "roblox", "Roblox"},
            {"com.riotgames.", "riot", "Riot Games"},
            {"com.garena.", "garena", "Garena"},
    };

    private static final String[][] META_VALUES = {
            {"taptap", "taptap", "TapTap"},
            {"bilibili", "bilibili", "B服"},
            {"b站", "bilibili", "B服"},
            {"mi", "mi", "小米服"},
            {"xiaomi", "mi", "小米服"},
            {"huawei", "huawei", "华为服"},
            {"oppo", "oppo", "OPPO服"},
            {"vivo", "vivo", "vivo服"},
            {"yyb", "yyb", "应用宝服"},
            {"tencent", "tencent", "应用宝服"},
            {"uc", "uc", "九游服"},
            {"9game", "uc", "九游服"},
            {"4399", "4399", "4399服"},
            {"official", "official", "官服"},
            {"gw", "official", "官服"},
            {"samsung", "samsung", "三星服"},
    };

    private final PackageManager pm;

    public ChannelResolver(PackageManager pm) {
        this.pm = pm;
    }

    public ChannelInfo resolve(String pkg, ApplicationInfo ai) {
        // 1. 清单元数据里直接写明的渠道（部分国内包会写 UMENG_CHANNEL）
        String meta = readMetaChannel(ai);
        if (meta != null) {
            ChannelInfo mapped = mapMetaValue(meta);
            if (mapped != null) return mapped;
        }

        // 2. 包名后缀，例如 com.hypergryph.arknights.bilibili
        String lower = pkg.toLowerCase(Locale.ROOT);
        for (String[] suffix : SUFFIXES) {
            if (lower.endsWith(suffix[0])) {
                return new ChannelInfo(suffix[1], suffix[2], "包名后缀 " + suffix[0]);
            }
        }

        // 3. 安装来源（应用商店）
        String installer = installerOf(pkg);
        if (installer != null) {
            for (String[] row : INSTALLERS) {
                if (row[0].equals(installer)) {
                    return new ChannelInfo(row[1], row[2], "安装来源 " + installer);
                }
            }
            if (isLocalInstaller(installer)) {
                // 本地安装不直接给渠道，继续看发行商
            } else {
                return new ChannelInfo(installer, shortInstaller(installer), "安装来源 " + installer);
            }
        }

        // 4. 发行商。没有可识别渠道时标注“官服”，让玩家知道不是渠道服。
        for (String[] row : PUBLISHERS) {
            if (lower.startsWith(row[0])) {
                return new ChannelInfo(row[1], "官服", "发行商 " + row[2]);
            }
        }

        return ChannelInfo.unknown();
    }

    private String installerOf(String pkg) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                InstallSourceInfo info = pm.getInstallSourceInfo(pkg);
                String name = info.getInstallingPackageName();
                if (name == null) name = info.getInitiatingPackageName();
                if (name == null) name = info.getOriginatingPackageName();
                return name;
            }
            return pm.getInstallerPackageName(pkg);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isLocalInstaller(String installer) {
        return installer.equals("com.android.packageinstaller")
                || installer.equals("com.google.android.packageinstaller")
                || installer.equals("com.miui.packageinstaller")
                || installer.equals("com.rosan.installer.x")
                || installer.startsWith("com.android.packageinstaller");
    }

    private static String shortInstaller(String pkg) {
        int dot = pkg.lastIndexOf('.');
        if (dot > 0 && dot < pkg.length() - 1) {
            String tail = pkg.substring(dot + 1);
            if (tail.length() > 12) tail = tail.substring(0, 12);
            return tail;
        }
        return pkg.length() > 14 ? pkg.substring(0, 14) : pkg;
    }

    /** 读取 application 里 key 包含 channel 的字符串元数据。 */
    private static String readMetaChannel(ApplicationInfo ai) {
        Bundle meta = ai.metaData;
        if (meta == null) return null;
        for (String key : meta.keySet()) {
            String k = key.toLowerCase(Locale.ROOT);
            if (!k.contains("channel") && !k.contains("chanel")) continue;
            Object value;
            try {
                value = meta.get(key);
            } catch (Throwable t) {
                continue;
            }
            if (!(value instanceof String)) continue;
            String v = ((String) value).trim();
            if (v.isEmpty() || v.length() > 20) continue;
            if (v.contains(" ") || v.contains("/") || v.contains(":")) continue;
            return v;
        }
        return null;
    }

    private static ChannelInfo mapMetaValue(String raw) {
        String v = raw.toLowerCase(Locale.ROOT);
        for (String[] row : META_VALUES) {
            if (row[0].equals(v)) return new ChannelInfo(row[1], row[2], "清单元数据 " + raw);
        }
        // 只接受已知渠道名。很多包会把构建号（如 C000）写在 channel 字段里，
        // 直接展示会变成无意义徽标，因此未知值回退到包名/安装来源/发行商规则。
        return null;
    }
}
