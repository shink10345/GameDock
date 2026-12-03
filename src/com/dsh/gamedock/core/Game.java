package com.dsh.gamedock.core;

/**
 * 游戏库中的一条记录。手机板块由已安装应用扫描得到；PC 板块复用同样的字段，
 * 用 {@link #platform} 区分，聚合时长放在 {@link #externalMs}，不进会话表。
 */
public final class Game {

    /** 自动识别来源。 */
    public static final int SOURCE_AUTO = 0;
    /** 用户手动加入游戏库。 */
    public static final int SOURCE_MANUAL = 1;

    public String pkg;
    public String title = "";
    public String versionName = "";
    public String channelId = "";
    public String channelName = "";
    public String channelSource = "";
    /** 自动识别的证据，用于“识别诊断”，也方便用户修改规则时核对。 */
    public String evidence = "";
    public int confidence;
    public int source = SOURCE_AUTO;
    public boolean hidden;
    public boolean launchable = true;
    public boolean installed = true;
    public boolean systemApp;
    public long addedAt;
    public long lastPlayed;
    public long sizeBytes;
    public long installTime;
    public long versionCode;
    public long updatedAt;
    public String previousVersionName = "";
    public boolean updateSeen = true;
    /** 商店最新版本（联网检查得到）。 */
    public String availableVersion = "";
    public String availableSource = "";
    public long availableCheckedAt;
    /** 用户忽略的商店版本；商店出现更新版本时自动失效。 */
    public String ignoredVersion = "";
    /** 用户管理字段。 */
    public boolean favorite;
    public boolean pinned;
    public String tags = "";
    public String note = "";
    /** 用户改过标题/渠道时，扫描不再覆盖。 */
    public boolean titleOverride;
    public boolean channelOverride;
    /** 用户标记“不是游戏”，保留隐藏记录但不再出现在库中。 */
    public boolean notGame;

    /** 平台：手机（默认）/ PC / 主机。PC 记录由导入生成，不可启动。 */
    public static final String PLATFORM_ANDROID = "android";
    public static final String PLATFORM_PC = "pc";
    public static final String PLATFORM_CONSOLE = "console";

    public String platform = PLATFORM_ANDROID;
    /** 外部来源 id：Steam 为 appid，留空表示无外部来源。 */
    public String externalId = "";
    /** 数据来源设备/程序，例如 "steam"、"pc-agent"。 */
    public String sourceDevice = "";
    /** 外部聚合时长（毫秒）：Steam 等只有总时长、没有会话记录。 */
    public long externalMs;
    /** 时长来源：0=本机会话汇总，1=外部聚合值。 */
    public int durationSource;

    public boolean isPc() {
        return PLATFORM_PC.equals(platform);
    }

    public Game() {
    }

    public Game(String pkg) {
        this.pkg = pkg;
    }

    public boolean isManual() {
        return source == SOURCE_MANUAL;
    }

    public boolean hasPendingUpdate() {
        return !updateSeen && updatedAt > 0;
    }

    /** 商店版本比已安装版本新。 */
    public boolean hasStoreUpdate() {
        return VersionText.isNewer(availableVersion, versionName)
                && !availableVersion.equals(ignoredVersion);
    }

    public Game copy() {
        Game g = new Game(pkg);
        g.title = title;
        g.versionName = versionName;
        g.channelId = channelId;
        g.channelName = channelName;
        g.channelSource = channelSource;
        g.evidence = evidence;
        g.confidence = confidence;
        g.source = source;
        g.hidden = hidden;
        g.launchable = launchable;
        g.installed = installed;
        g.systemApp = systemApp;
        g.addedAt = addedAt;
        g.lastPlayed = lastPlayed;
        g.sizeBytes = sizeBytes;
        g.installTime = installTime;
        g.versionCode = versionCode;
        g.updatedAt = updatedAt;
        g.previousVersionName = previousVersionName;
        g.updateSeen = updateSeen;
        g.availableVersion = availableVersion;
        g.availableSource = availableSource;
        g.availableCheckedAt = availableCheckedAt;
        g.ignoredVersion = ignoredVersion;
        g.favorite = favorite;
        g.pinned = pinned;
        g.tags = tags;
        g.note = note;
        g.titleOverride = titleOverride;
        g.channelOverride = channelOverride;
        g.notGame = notGame;
        return g;
    }
}
