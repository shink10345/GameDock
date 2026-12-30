package com.dsh.gamedock.scan;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;

import com.dsh.gamedock.core.ChannelInfo;
import com.dsh.gamedock.core.Game;

import java.io.File;
import java.text.Collator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 已安装游戏扫描器。
 *
 * <p>判定方式不是单一包名白名单，而是多信号加权：</p>
 * <ol>
 *   <li>ApplicationInfo.category == CATEGORY_GAME（Play 商店/系统分类）</li>
 *   <li>Unity / Cocos / Unreal 的清单元数据、原生库、启动 Activity</li>
 *   <li>已知发行商与游戏包名前缀</li>
 *   <li>名称中的游戏/非游戏关键词</li>
 * </ol>
 * 任一强信号即可识别，弱信号需要组合达到阈值。命中证据会写入数据库，
 * 在“设置 → 识别诊断”里可以看到，方便用户调整规则。
 */
public final class GameScanner {

    private static final String[] GAME_PREFIXES = {
            "com.tencent.tmgp.", "com.tencent.ig", "com.tencent.lolm", "com.tencent.jkchess",
            "com.tencent.qqgame", "com.tencent.game", "com.tencent.af",
            "com.miHoYo.", "com.HoYoverse.", "com.hypergryph.", "com.gryphline.",
            "com.kurogame.", "com.manjuu.", "com.hottagames.", "com.papegames.",
            "com.bluepoch.", "com.bilibili.", "com.Yostar.", "com.zlongame.",
            "com.mojang.", "com.roblox.", "com.supercell.", "com.riotgames.",
            "com.epicgames.", "com.ea.games", "com.gameloft.", "com.activision.",
            "com.playrix.", "com.outfit7.", "com.miniclip.", "com.rovio.",
            "com.halfbrick.", "com.imangi.", "com.kiloo.", "com.rockstargames.",
            "com.squareenix.", "com.square_enix.", "com.capcom.", "com.sega.",
            "com.bandainamcoent.", "com.nintendo.", "com.pokemon.", "com.nianticlabs.",
            "com.innersloth.", "com.mediocre.", "com.noodlecake.", "com.glu.",
            "com.zeptolab.", "com.king.candycrush", "com.king.boom",
            "org.ppsspp.", "org.dolphinemu.", "org.citra.", "com.aetherSX2.",
            "com.flycast.", "com.retroarch.", "com.winlator.", "com.yuzu.", "com.skyline.",
    };

    /** 绝不当作游戏的应用（商店、社区、助手等），权重直接压到阈值以下。 */
    private static final Set<String> NON_GAME_PKGS = new HashSet<>(java.util.Arrays.asList(
            "com.tencent.mm", "com.tencent.mobileqq", "com.tencent.qqmusic",
            "com.netease.cloudmusic", "com.netease.uuremote", "com.netease.newsreader",
            "com.taptap", "com.taptap.global", "com.valvesoftware.android.steam.community",
            "com.steampy.app", "com.max.xiaoheihe", "com.better.heybox", "com.coolapk.market",
            "com.xiaomi.gamecenter", "com.xiaomi.market", "com.android.vending",
            "com.google.android.play.games", "com.huawei.gamebox", "com.huawei.gameassistant",
            "com.heytap.gamecenter", "com.coloros.gamespace", "com.oplus.games",
            "com.vivo.game", "com.vivo.gamecube", "com.oppo.gamecenter",
            "com.samsung.android.game.gamehome", "com.samsung.android.game.gametools",
            "com.miui.gamebooster", "com.epicgames.portal", "com.dsh.youxia",
            "com.One.WoodenLetter", "com.lucky.luckyclient", "com.kookong.app",
            "com.bilibili.insta", "tv.danmaku.bili", "com.xiaomi.smarthome"));

    private static final String[] GAME_WORDS = {
            "游戏", "手游", "大作战", "对决", "荣耀", "王者", "和平", "精英", "原神", "崩坏",
            "星穹", "铁道", "绝区零", "蛋仔", "派对", "光遇", "方舟", "联盟", "金铲铲", "三角洲",
            "火影", "忍者", "阴阳师", "我的世界", "迷你世界", "跑酷", "猫和老鼠", "球球", "香肠",
            "暗区", "突围", "飞车", "穿越火线", "使命召唤", "部落冲突", "皇室战争", "碧蓝",
            "少女前线", "蔚蓝档案", "战双", "鸣潮", "无限暖暖", "燕云", "永劫无间", "晶核",
            "逆水寒", "天涯明月刀", "一梦江湖", "倩女幽魂", "梦幻西游", "大话西游", "率土之滨",
            "三国志", "万国觉醒", "植物大战僵尸", "保卫萝卜", "消消乐", "斗地主", "麻将",
            "狼人杀", "第五人格", "明日之后", "黎明觉醒", "妄想山海", "元气骑士", "泰拉瑞亚",
            "星露谷", "饥荒", "重生细胞", "暖雪", "帕斯卡契约", "恋与深空", "光与夜之恋",
            "闪耀暖暖", "以闪亮之名", "云顶之弈", "无畏契约", "地下城与勇士", "剑网", "逆战",
            "航海王", "圣斗士", "拳皇", "街霸", "真人快打", "汤姆猫", "愤怒的小鸟", "割绳子",
            "神庙逃亡", "地铁跑酷", "滑雪大冒险", "登山赛车", "疯狂动物园", "钢琴块", "贪吃蛇",
            "俄罗斯方块", "数独", "围棋", "象棋", "五子棋", "桌球", "台球", "保龄球", "高尔夫",
            "赛车", "足球", "篮球", "网球", "羽毛球", "乒乓球", "钓鱼", "模拟器", "街机",
            "合金弹头", "三国战纪", "恐龙快打", "明日方舟", "崩坏3", "星穹铁道", "绝地求生",
            "英雄联盟", "荒野乱斗", "刺客信条", "模拟人生", "帝国时代", "红警", "魔兽", "星际",
            "炉石", "守望先锋", "暗黑破坏神", "糖豆人", "Minecraft", "Roblox", "Pokemon",
            "Mario", "Sonic", "Genshin", "Honkai", "Arknights", "Last War", "Blue Archive",
    };

    private static final String[] NON_GAME_WORDS = {
            "应用商店", "游戏中心", "游戏大厅", "游戏助手", "游戏社区", "游戏攻略", "游戏盒子",
            "游戏平台", "加速器", "直播", "视频", "音乐", "商城", "商店", "社区", "攻略",
            "盒子", "输入法", "浏览器", "相机", "相册", "文件", "管家", "安全", "设置", "天气",
            "地图", "银行", "支付", "笔记", "邮箱", "日历", "时钟", "计算器", "录音", "翻译",
            "招聘", "外卖", "购物", "出行", "酒店", "机票", "快递", "健康", "学习", "教育",
            "阅读", "小说", "漫画", "壁纸", "主题", "字体", "插件", "模块", "框架", "终端",
            "远程", "投屏", "下载", "清理", "优化", "测速", "排行", "云盘", "网盘", "遥控",
            "聊天", "社交", "扫描", "影视", "电视", "文档", "办公", "邮件", "钱包", "记账",
            "酷安", "小黑盒", "TapTap", "Steam", "论坛", "资讯", "新闻", "一个木函",
    };

    private static final String[] UNITY_META_KEYS = {
            "unity.build-id", "unity.splash-mode", "unity.version", "unity.template",
            "com.unity3d.player.UnityPlayerActivity",
    };

    private static final String[] GAME_LIBS = {
            "libunity.so", "libil2cpp.so", "libmonobdwgc-2.0.so", "libmonosgen-2.0.so",
            "libcocos2d.so", "libcocos2dcpp.so", "libcocos.so", "libue4.so", "libue4game.so",
            "libgodot_android.so", "liblayaair.so", "libegret.so", "libpanda.so",
            "libstardust.so", "libgame.so",
    };

    private static final String[] GAME_ACTIVITY_WORDS = {
            "unityplayeractivity", "unityplayergameactivity", "cocos2dxactivity",
            "cocos2dactivity", "gameactivity", "ue4game", "gamenativeactivity",
    };

    private final Context context;
    private final PackageManager pm;
    private final ChannelResolver channels;

    public GameScanner(Context context) {
        this.context = context.getApplicationContext();
        this.pm = context.getPackageManager();
        this.channels = new ChannelResolver(pm);
    }

    public ScanReport scan() {
        long begin = System.currentTimeMillis();
        ScanReport report = new ScanReport();
        try {
            Map<String, ResolveInfo> launchers = new HashMap<>();
            Intent intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> resolved = pm.queryIntentActivities(intent, 0);
            for (ResolveInfo ri : resolved) {
                if (ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                if (!launchers.containsKey(pkg)) launchers.put(pkg, ri);
            }

            List<ApplicationInfo> apps = pm.getInstalledApplications(PackageManager.GET_META_DATA);
            report.scannedApps = apps.size();
            for (ApplicationInfo ai : apps) {
                if (ai == null || ai.packageName == null) continue;
                report.installedPkgs.add(ai.packageName);
                if (ai.packageName.equals(context.getPackageName())) continue;
                // 预装游戏（系统分区但分类为游戏）也要识别；其他系统应用跳过。
                if (isSystem(ai) && ai.category != ApplicationInfo.CATEGORY_GAME) continue;

                ResolveInfo ri = launchers.get(ai.packageName);
                if (ri == null) continue;

                String label;
                try {
                    label = String.valueOf(ai.loadLabel(pm));
                } catch (Throwable t) {
                    label = ai.packageName;
                }
                if (label == null || label.trim().isEmpty()) label = ai.packageName;

                Detection d = detect(ai, ri.activityInfo.name, label);
                if (!d.game) continue;

                Game g = new Game(ai.packageName);
                g.title = label;
                g.systemApp = isSystem(ai);
                g.launchable = true;
                g.installed = true;
                g.confidence = d.score;
                g.evidence = d.evidence.toString();
                g.sizeBytes = apkSize(ai);
                fillPackageInfo(g);

                ChannelInfo channel = channels.resolve(ai.packageName, ai);
                g.channelId = channel.id;
                g.channelName = channel.label;
                g.channelSource = channel.source;
                report.games.add(g);
            }
        } catch (Throwable t) {
            report.error = t.getClass().getSimpleName() + ": " + t.getMessage();
            com.dsh.gamedock.core.ErrorLog.record("GameScanner.scan", t);
        }
        report.durationMs = System.currentTimeMillis() - begin;
        return report;
    }

    /** 手动添加页使用：所有可启动的应用。 */
    public List<AppEntry> listLaunchableApps() {
        Map<String, ResolveInfo> launchers = new HashMap<>();
        Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.addCategory(Intent.CATEGORY_LAUNCHER);
        for (ResolveInfo ri : pm.queryIntentActivities(intent, 0)) {
            if (ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            if (!launchers.containsKey(pkg)) launchers.put(pkg, ri);
        }
        List<AppEntry> out = new ArrayList<>();
        for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
            if (ai == null || ai.packageName == null) continue;
            if (ai.packageName.equals(context.getPackageName())) continue;
            ResolveInfo ri = launchers.get(ai.packageName);
            if (ri == null) continue;
            String label;
            try {
                label = String.valueOf(ai.loadLabel(pm));
            } catch (Throwable t) {
                label = ai.packageName;
            }
            out.add(new AppEntry(ai.packageName, label, isSystem(ai)));
        }
        Collator collator = Collator.getInstance(Locale.CHINA);
        out.sort((a, b) -> collator.compare(a.label, b.label));
        return out;
    }

    private Detection detect(ApplicationInfo ai, String activity, String label) {
        Detection d = new Detection();
        String lowerLabel = label.toLowerCase(Locale.ROOT);
        String pkg = ai.packageName;
        String lowerPkg = pkg.toLowerCase(Locale.ROOT);

        if (NON_GAME_PKGS.contains(pkg)) {
            d.score = -200;
            d.evidence.append("已知非游戏应用");
            return d;
        }
        for (String word : NON_GAME_WORDS) {
            if (lowerLabel.contains(word.toLowerCase(Locale.ROOT))) {
                d.score -= 120;
                d.why("名称含非游戏词“" + word + "”");
                break;
            }
        }

        if (ai.category == ApplicationInfo.CATEGORY_GAME) {
            d.score += 70;
            d.why("系统分类=游戏");
        }

        // Unity / Cocos 元数据在非游戏应用（智能家居、AR 展示）中也会出现，
        // 因此单独不再足以判定为游戏；需要结合名称、发行商或引擎 Activity。
        String engine = engineFromMeta(ai);
        if (engine == null) engine = engineFromLibs(ai);
        if (engine != null) {
            d.score += 35;
            d.why(engine);
        }
        if (activity != null && containsAny(activity.toLowerCase(Locale.ROOT), GAME_ACTIVITY_WORDS)) {
            d.score += 30;
            d.why("启动 Activity 含游戏引擎特征");
        }

        for (String prefix : GAME_PREFIXES) {
            if (lowerPkg.startsWith(prefix.toLowerCase(Locale.ROOT))) {
                d.score += 50;
                d.why("发行商包名 " + prefix);
                break;
            }
        }

        for (String word : GAME_WORDS) {
            if (lowerLabel.contains(word.toLowerCase(Locale.ROOT))) {
                d.score += 25;
                d.why("名称含“" + word + "”");
                break;
            }
        }
        if (lowerLabel.endsWith(" game") || lowerLabel.contains(": game")) {
            d.score += 15;
            d.why("名称含 game");
        }

        try {
            String installer = installerPackage(pkg);
            if (installer != null && (installer.contains("game") || installer.contains("taptap")
                    || installer.contains("vending"))) {
                d.score += 5;
                d.why("来自游戏分发渠道");
            }
        } catch (Throwable ignored) {
        }

        d.game = d.score >= 60;
        return d;
    }

    private String installerPackage(String pkg) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                return pm.getInstallSourceInfo(pkg).getInstallingPackageName();
            }
            return pm.getInstallerPackageName(pkg);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String engineFromMeta(ApplicationInfo ai) {
        if (ai.metaData == null) return null;
        for (String key : ai.metaData.keySet()) {
            String k = key.toLowerCase(Locale.ROOT);
            for (String unityKey : UNITY_META_KEYS) {
                if (k.equals(unityKey)) return "Unity 运行时（清单元数据）";
            }
            if (k.startsWith("com.unity3d.")) return "Unity 运行时（清单元数据）";
        }
        return null;
    }

    private static String engineFromLibs(ApplicationInfo ai) {
        if (ai.nativeLibraryDir == null) return null;
        File dir = new File(ai.nativeLibraryDir);
        String[] files;
        try {
            files = dir.list();
        } catch (Throwable t) {
            return null;
        }
        if (files == null) return null;
        for (String file : files) {
            String f = file.toLowerCase(Locale.ROOT);
            for (String lib : GAME_LIBS) {
                if (f.equals(lib)) {
                    if (lib.contains("unity") || lib.contains("il2cpp") || lib.contains("mono")) {
                        return "Unity 运行时（libunity/IL2CPP）";
                    }
                    if (lib.contains("cocos")) return "Cocos 运行时";
                    if (lib.contains("ue4")) return "Unreal 运行时";
                    return "游戏引擎 " + lib;
                }
            }
        }
        return null;
    }

    private void fillPackageInfo(Game g) {
        try {
            PackageInfo info = pm.getPackageInfo(g.pkg, 0);
            g.versionName = info.versionName == null ? "" : info.versionName;
            g.versionCode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? info.getLongVersionCode() : info.versionCode;
            long installed = info.firstInstallTime;
            // 部分 ROM 对系统更新应用返回 1970 年附近的占位值。
            g.installTime = installed > 946684800000L ? installed : 0;
        } catch (Throwable ignored) {
        }
    }

    private static long apkSize(ApplicationInfo ai) {
        long total = fileSize(ai.sourceDir);
        if (ai.splitSourceDirs != null) {
            for (String split : ai.splitSourceDirs) total += fileSize(split);
        }
        return total;
    }

    private static long fileSize(String path) {
        if (path == null) return 0;
        try {
            return new File(path).length();
        } catch (Throwable t) {
            return 0;
        }
    }

    private static boolean isSystem(ApplicationInfo ai) {
        boolean system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
        boolean updated = (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
        return system && !updated;
    }

    private static boolean containsAny(String value, String[] words) {
        for (String word : words) {
            if (value.contains(word)) return true;
        }
        return false;
    }

    private static final class Detection {
        boolean game;
        int score = 10; // 基础分：能出现在桌面上的应用有较低可能是游戏
        final StringBuilder evidence = new StringBuilder();

        void why(String reason) {
            if (evidence.length() > 0) evidence.append("；");
            evidence.append(reason);
        }
    }

    public static final class AppEntry {
        public final String pkg;
        public final String label;
        public final boolean system;

        AppEntry(String pkg, String label, boolean system) {
            this.pkg = pkg;
            this.label = label;
            this.system = system;
        }
    }
}
