package com.dsh.gamedock.data;

import android.content.Context;
import android.content.SharedPreferences;

/** 轻量配置。只保存偏好，不保存业务数据（业务数据在 SQLite 中）。 */
public final class Prefs {

    private static final String FILE = "gamedock";
    private static final String SECRETS_FILE = "gamedock_secrets";
    private static Prefs instance;

    private final SharedPreferences sp;
    private final SharedPreferences secrets;
    private static Context appContext;
    /** {@link #noTrack()} 的解析缓存；写入时置空。 */
    private volatile java.util.Set<String> noTrackCache;

    private Prefs(Context context) {
        Context app = context.getApplicationContext();
        sp = app.getSharedPreferences(FILE, Context.MODE_PRIVATE);
        secrets = app.getSharedPreferences(SECRETS_FILE, Context.MODE_PRIVATE);
        migrateSecrets();
    }

    /** 把旧版存在普通 SP 里的登录凭据一次性迁移到不参与云备份的 secrets SP。 */
    private void migrateSecrets() {
        String[] keys = {"bili_cookie", "steam_id", "steam_key"};
        boolean hasLegacy = false;
        for (String key : keys) {
            if (sp.contains(key)) {
                hasLegacy = true;
                break;
            }
        }
        if (!hasLegacy) return;
        SharedPreferences.Editor sec = secrets.edit();
        SharedPreferences.Editor legacy = sp.edit();
        boolean wroteSecret = false;
        for (String key : keys) {
            if (!sp.contains(key)) continue;
            String val = sp.getString(key, "");
            if (val != null && !val.isEmpty() && secrets.getString(key, "").isEmpty()) {
                sec.putString(key, val);
                wroteSecret = true;
            }
            legacy.remove(key);
        }
        if (!wroteSecret || sec.commit()) {
            legacy.apply();
        }
    }

    public static synchronized void init(Context context) {
        if (instance == null) {
            appContext = context.getApplicationContext();
            instance = new Prefs(context);
        }
    }

    public static Prefs get() {
        if (instance == null) throw new IllegalStateException("Prefs.init() not called");
        return instance;
    }

    public boolean autoTrack() {
        return sp.getBoolean("auto_track", true);
    }

    public void setAutoTrack(boolean value) {
        sp.edit().putBoolean("auto_track", value).apply();
    }

    /**
     * 不记录时长的包名集合（逗号分隔存储）。
     *
     * <p>卡片每次绑定都会问一次「这款不计时吗」，原先每次都要 split + 重建 Set；
     * 这里缓存解析结果（只读集合），写入时失效。</p>
     */
    public java.util.Set<String> noTrack() {
        java.util.Set<String> cached = noTrackCache;
        if (cached != null) return cached;
        java.util.Set<String> set = new java.util.HashSet<>();
        String raw = sp.getString("no_track", "");
        if (raw != null && !raw.isEmpty()) {
            for (String part : raw.split(",")) {
                String pkg = part.trim();
                if (!pkg.isEmpty()) set.add(pkg);
            }
        }
        cached = java.util.Collections.unmodifiableSet(set);
        noTrackCache = cached;
        return cached;
    }

    public long lastVersionCode() {
        return sp.getLong("last_version_code", -1L);
    }

    public void setLastVersionCode(long code) {
        sp.edit().putLong("last_version_code", code).apply();
    }

    /** 忽略过短记录：0=10s，1=20s，2=30s，3=自定义。 */
    public int ignorePreset() {
        return sp.getInt("ignore_preset", 2);
    }

    public void setIgnorePreset(int value) {
        sp.edit().putInt("ignore_preset", value).apply();
    }

    /** 自定义忽略秒数（1–120）。 */
    public int ignoreCustomSeconds() {
        return sp.getInt("ignore_custom_s", 45);
    }

    public void setIgnoreCustomSeconds(int value) {
        sp.edit().putInt("ignore_custom_s", Math.max(1, Math.min(120, value))).apply();
    }

    /** 实际生效的忽略阈值（毫秒）。 */
    public long ignoreMs() {
        switch (ignorePreset()) {
            case 0: return 10_000L;
            case 1: return 20_000L;
            case 3: return ignoreCustomSeconds() * 1000L;
            default: return 30_000L;
        }
    }

    /** 统计页「按游戏」排序：0 时长，1 次数，2 名称。 */
    public int statsSort() {
        return sp.getInt("stats_sort", 0);
    }

    public void setStatsSort(int value) {
        sp.edit().putInt("stats_sort", value).apply();
    }

    /** 全部游戏卡片背景：0 图标取色，1 跟随主题，2 描边，3 渐变。 */
    public int cardTint() {
        return Math.max(0, Math.min(3, sp.getInt("card_tint", 1)));
    }

    public void setCardTint(int value) {
        sp.edit().putInt("card_tint", Math.max(0, Math.min(3, value))).apply();
    }

    /** 游戏库当前板块：0=移动，1=PC。 */
    public int libBoard() {
        return sp.getInt("lib_board", 0) == 1 ? 1 : 0;
    }

    public void setLibBoard(int value) {
        sp.edit().putInt("lib_board", value == 0 ? 0 : 1).apply();
    }

    /** Steam 导入用的账号凭据：只存本地，不写日志、不导出、不随云备份同步。 */
    public String steamId() {
        return secrets.getString("steam_id", "");
    }

    public void setSteamId(String value) {
        secrets.edit().putString("steam_id", value == null ? "" : value).apply();
    }

    public String steamKey() {
        return secrets.getString("steam_key", "");
    }

    public void setSteamKey(String value) {
        secrets.edit().putString("steam_key", value == null ? "" : value).apply();
    }

    /** 游戏资讯：总开关、上次检查时间、通知开关。 */
    public boolean newsEnabled() {
        return sp.getBoolean("news_enabled", true);
    }

    public void setNewsEnabled(boolean value) {
        sp.edit().putBoolean("news_enabled", value).apply();
    }

    /** 默认关闭：没主动开启就不该弹系统通知。 */
    public boolean newsNotify() {
        return sp.getBoolean("news_notify", false);
    }

    public void setNewsNotify(boolean value) {
        sp.edit().putBoolean("news_notify", value).apply();
    }

    /** 已经为哪些游戏加载过资讯（用于「新游戏自动拉一次」）。 */
    public java.util.Set<String> newsKnownPkgs() {
        String raw = sp.getString("news_known_pkgs", "");
        java.util.HashSet<String> set = new java.util.HashSet<>();
        if (!raw.isEmpty()) {
            for (String pkg : raw.split("\n")) {
                if (!pkg.trim().isEmpty()) set.add(pkg.trim());
            }
        }
        return set;
    }

    public void setNewsKnownPkgs(java.util.Set<String> pkgs) {
        StringBuilder sb = new StringBuilder();
        for (String pkg : pkgs) {
            if (pkg == null || pkg.isEmpty()) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(pkg);
        }
        sp.edit().putString("news_known_pkgs", sb.toString()).apply();
    }

    /** 多渠道同一条资讯时，默认打开官网还是 B 站。 */
    public boolean newsOpenBili() {
        return sp.getBoolean("news_open_bili", true);
    }

    public void setNewsOpenBili(boolean value) {
        sp.edit().putBoolean("news_open_bili", value).apply();
    }

    /** 游戏详情页是否显示该游戏的资讯区块。 */
    public boolean detailNews() {
        return sp.getBoolean("detail_news", true);
    }

    public void setDetailNews(boolean value) {
        sp.edit().putBoolean("detail_news", value).apply();
    }

    public long newsNotifyAt() {
        return sp.getLong("news_notify_at", 0L);
    }

    public void setNewsNotifyAt(long at) {
        sp.edit().putLong("news_notify_at", at).apply();
    }

    public long newsLastCheck() {
        return sp.getLong("news_last_check", 0L);
    }

    public void setNewsLastCheck(long at) {
        sp.edit().putLong("news_last_check", at).apply();
    }

    /** 最近一次 Steam 导入完成的时间（0=从未导入）。 */
    public long steamLastImport() {
        return sp.getLong("steam_last_import", 0L);
    }

    public void setSteamLastImport(long at) {
        sp.edit().putLong("steam_last_import", at).apply();
    }

    /** 数据页里的「系统进程」入口：默认隐藏，点「数据」标题后显示。 */
    public boolean sysProcEntry() {
        return sp.getBoolean("sys_proc_entry", false);
    }

    public void setSysProcEntry(boolean value) {
        sp.edit().putBoolean("sys_proc_entry", value).apply();
    }

    /** Root 增强：进程存活兜底探测、一键授权后台权限、系统进程 ps 备用通道与 UsagePlus 对照（默认关闭）。 */
    public boolean rootEnhance() {
        return sp.getBoolean("root_enhance", false);
    }

    /** Root 增强里是否在统计页展示 UsagePlus 同期真实使用时长对照。 */
    public boolean realUsage() {
        return sp.getBoolean("real_usage", false);
    }

    public void setRealUsage(boolean on) {
        sp.edit().putBoolean("real_usage", on).apply();
    }

    public void setRootEnhance(boolean on) {
        sp.edit().putBoolean("root_enhance", on).apply();
    }

    public long lastGithubCheck() {
        return sp.getLong("github_check_at", 0L);
    }

    public void setLastGithubCheck(long at) {
        sp.edit().putLong("github_check_at", at).apply();
    }

    public boolean isNoTrack(String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        return noTrack().contains(pkg);
    }

    public void setNoTrack(String pkg, boolean noTrack) {
        if (pkg == null || pkg.isEmpty()) return;
        java.util.Set<String> set = new java.util.HashSet<>(noTrack());
        if (noTrack) set.add(pkg); else set.remove(pkg);
        sp.edit().putString("no_track", join(set)).apply();
        noTrackCache = null;
    }

    private static String join(java.util.Set<String> set) {
        StringBuilder sb = new StringBuilder();
        for (String s : set) {
            if (sb.length() > 0) sb.append(',');
            sb.append(s);
        }
        return sb.toString();
    }

    /** 通知栏“暂停”的时长（分钟），固定四档。 */
    public int pauseMinutes() {
        int v = sp.getInt("pause_minutes", 60);
        return v == 15 || v == 30 || v == 60 || v == 120 ? v : 60;
    }

    public void setPauseMinutes(int value) {
        sp.edit().putInt("pause_minutes",
                value == 15 || value == 30 || value == 60 || value == 120 ? value : 60).apply();
    }

    /** 通知栏“暂停”的截止时间；0 表示未暂停。 */
    public long pauseUntil() {
        return sp.getLong("pause_until", 0L);
    }

    public void setPauseUntil(long ts) {
        sp.edit().putLong("pause_until", ts).apply();
    }

    /**
     * 游戏日记结束提醒。默认开：这是用户主动选择的功能，且规则克制
     * （满 45 分钟、退出游戏时提醒、同游戏每天最多一次），设置里可关。
     */
    public boolean diaryReminder() {
        return sp.getBoolean("diary_reminder", true);
    }

    public void setDiaryReminder(boolean value) {
        sp.edit().putBoolean("diary_reminder", value).apply();
    }

    public boolean liveNotification() {
        return sp.getBoolean("live_notification", true);
    }

    public void setLiveNotification(boolean value) {
        sp.edit().putBoolean("live_notification", value).apply();
    }

    /** 0 跟随系统，1 浅色，2 深色。 */
    public int themeMode() {
        return sp.getInt("theme_mode", 0);
    }

    public void setThemeMode(int mode) {
        sp.edit().putInt("theme_mode", mode).apply();
    }

    /** 内置配色索引（ThemeColor）；莫奈取色开启时不使用。 */
    public int colorSeed() {
        return sp.getInt("color_seed", 0);
    }

    public void setColorSeed(int value) {
        sp.edit().putInt("color_seed", value).apply();
    }

    public boolean dynamicColor() {
        return sp.getBoolean("dynamic_color", true);
    }

    public void setDynamicColor(boolean value) {
        sp.edit().putBoolean("dynamic_color", value).apply();
    }

    /** 悬浮底栏：底栏变成浮在内容上的圆角卡片。 */
    public boolean floatingNav() {
        return sp.getBoolean("floating_nav", true);
    }

    public void setFloatingNav(boolean value) {
        sp.edit().putBoolean("floating_nav", value).apply();
    }

    /** 磨砂玻璃：面板/详情页打开时把背后的内容模糊（Android 12+）。 */
    public boolean frostedGlass() {
        return sp.getBoolean("frosted_glass", true);
    }

    public void setFrostedGlass(boolean value) {
        sp.edit().putBoolean("frosted_glass", value).apply();
    }

    /** 液态玻璃主题：流体光晕画布 + 透明玻璃高光卡片 + Android 13+ AGSL 实时光学折射。 */
    public boolean liquidGlass() {
        return sp.getBoolean("liquid_glass", false);
    }

    public void setLiquidGlass(boolean value) {
        sp.edit().putBoolean("liquid_glass", value).apply();
    }

    /** 悬浮底栏内部上间距（dp）。 */
    public int navTopPadDp() {
        return Math.max(0, Math.min(26, sp.getInt("nav_top_pad_dp", 6)));
    }

    public void setNavTopPadDp(int value) {
        sp.edit().putInt("nav_top_pad_dp", Math.max(0, Math.min(26, value))).apply();
    }

    /** 悬浮底栏下沿到屏幕底部的距离（dp）。 */
    public int navBottomGapDp() {
        return Math.max(0, Math.min(40, sp.getInt("nav_bottom_gap_dp", 10)));
    }

    public void setNavBottomGapDp(int value) {
        sp.edit().putInt("nav_bottom_gap_dp", Math.max(0, Math.min(40, value))).apply();
    }

    /** 悬浮底栏左右外边距（dp），0 = 贴边。 */
    public int navSideMarginDp() {
        return Math.max(0, Math.min(48, sp.getInt("nav_side_margin_dp", 14)));
    }

    public void setNavSideMarginDp(int value) {
        sp.edit().putInt("nav_side_margin_dp", Math.max(0, Math.min(48, value))).apply();
    }

    /** 悬浮底栏圆角（dp）。 */
    public int navRadiusDp() {
        return Math.max(0, Math.min(38, sp.getInt("nav_radius_dp", 28)));
    }

    public void setNavRadiusDp(int value) {
        sp.edit().putInt("nav_radius_dp", Math.max(0, Math.min(38, value))).apply();
    }

    /** 游戏库顶部「继续游玩」分类开关。 */
    public boolean heroEnabled() {
        return sp.getBoolean("hero_enabled", true);
    }

    public void setHeroEnabled(boolean value) {
        sp.edit().putBoolean("hero_enabled", value).apply();
    }

    /** 快速 / 标准 / 舒缓：跨度拉到 4 倍，体感差异才明显。 */
    private static final float[] ANIM_PRESETS = {0.5f, 1f, 2f};

    /** 动画速率预设：0 快速，1 标准，2 舒缓，3 自定义。 */
    public int animPreset() {
        return sp.getInt("anim_preset", 1);
    }

    public void setAnimPreset(int value) {
        sp.edit().putInt("anim_preset", Math.max(0, Math.min(3, value))).apply();
    }

    public float animCustomSpeed() {
        return sp.getFloat("anim_custom_speed", 1.2f);
    }

    public void setAnimCustomSpeed(float value) {
        sp.edit().putFloat("anim_custom_speed",
                Math.max(0.5f, Math.min(2.0f, value))).apply();
    }

    /** 自适应：跟随系统动画缩放（开发者选项 / 无障碍里的动画倍率，0 = 关闭动画）。 */
    public boolean animFollowSystem() {
        return sp.getBoolean("anim_follow_system", false);
    }

    public void setAnimFollowSystem(boolean value) {
        sp.edit().putBoolean("anim_follow_system", value).apply();
    }

    private float systemAnimScale() {
        if (appContext == null) return 1f;
        try {
            return android.provider.Settings.Global.getFloat(appContext.getContentResolver(),
                    android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        } catch (Throwable ignored) {
            return 1f;
        }
    }

    /** 全局动画时长倍率（>1 更慢）。自适应时由系统动画缩放决定，0 表示跳过动画。 */
    public float animSpeed() {
        if (animFollowSystem()) return systemAnimScale();
        int preset = animPreset();
        if (preset >= 0 && preset < ANIM_PRESETS.length) return ANIM_PRESETS[preset];
        return animCustomSpeed();
    }

    /** 自动备份：0 关闭，1 每天，2 每周。 */
    public int autoBackupMode() {
        return sp.getInt("auto_backup_mode", 0);
    }

    public void setAutoBackupMode(int value) {
        sp.edit().putInt("auto_backup_mode", Math.max(0, Math.min(2, value))).apply();
    }

    /** SAF 备份目录（持久授权的 tree uri）。 */
    public String backupTree() {
        return sp.getString("backup_tree", "");
    }

    public void setBackupTree(String value) {
        sp.edit().putString("backup_tree", value == null ? "" : value).apply();
    }

    /** 最近一次自动/手动备份的失败原因；成功后清空。 */
    public String backupError() {
        return sp.getString("backup_error", "");
    }

    public void setBackupError(String value) {
        sp.edit().putString("backup_error", value == null ? "" : value).apply();
    }

    public long lastAutoBackup() {
        return sp.getLong("last_auto_backup", 0L);
    }

    public void setLastAutoBackup(long value) {
        sp.edit().putLong("last_auto_backup", value).apply();
    }

    /** 头版背景：0 图标取色，1 跟随主题，2 描边，3 渐变（与全部游戏卡片同一套四档）。 */
    public int heroStyle() {
        return Math.max(0, Math.min(3, sp.getInt("hero_style", 0)));
    }

    public void setHeroStyle(int value) {
        sp.edit().putInt("hero_style", Math.max(0, Math.min(3, value))).apply();
    }

    /** 新游戏添加后自动搜寻资讯与封面（默认开）。 */
    public boolean newsAutoNewGames() {
        return sp.getBoolean("news_auto_new_games", true);
    }

    public void setNewsAutoNewGames(boolean value) {
        sp.edit().putBoolean("news_auto_new_games", value).apply();
    }

    /** 移动网络下也自动搜寻（默认只在 Wi-Fi 下抓取）。 */
    public boolean newsAutoMobile() {
        return sp.getBoolean("news_auto_mobile", false);
    }

    public void setNewsAutoMobile(boolean value) {
        sp.edit().putBoolean("news_auto_mobile", value).apply();
    }

    /** B 站登录态 cookie（含 SESSDATA），空表示未登录；只存本地不参与云备份。 */
    public String biliCookie() {
        return secrets.getString("bili_cookie", "");
    }

    public void setBiliCookie(String cookie) {
        secrets.edit().putString("bili_cookie", cookie == null ? "" : cookie).apply();
    }

    /** 资讯页是否已经弹过「登录 B 站」提醒（只提醒一次，不强制）。 */
    public boolean biliPrompted() {
        return sp.getBoolean("bili_prompted", false);
    }

    public void setBiliPrompted(boolean value) {
        sp.edit().putBoolean("bili_prompted", value).apply();
    }

    /** 继续游玩卡片是否使用「封面图 + 模糊」这套样式；关闭后退回纯渐变卡片。 */

    /** 页面切换动效：0 滑动，1 淡入，2 缩放，3 扩散。 */
    public int pageMotion() {
        // 0.10.4 起默认“扩散”；老安装一次性迁移，仍可在外观里改回。
        if (!sp.getBoolean("motion_reveal_migrated", false)) {
            sp.edit().putInt("page_motion", 3)
                    .putBoolean("motion_reveal_migrated", true).apply();
        }
        return sp.getInt("page_motion", 3);
    }

    public void setPageMotion(int value) {
        sp.edit().putInt("page_motion", value).apply();
    }

    /** 0 最近游玩，1 名称，2 总时长，3 最近添加，4 启动次数，5 安装时间，6 应用大小。 */
    public int sortMode() {
        return Math.max(0, Math.min(6, sp.getInt("sort_mode", 0)));
    }

    public void setSortMode(int mode) {
        sp.edit().putInt("sort_mode", Math.max(0, Math.min(6, mode))).apply();
    }

    /** 游戏卡片样式：0 标准（2 列），2 紧凑列表（1 列）；已移除的 1（大图标）按 0 返回。 */
    public int cardStyle() {
        int style = Math.max(0, Math.min(2, sp.getInt("card_style", 0)));
        return style == 1 ? 0 : style;
    }

    public void setCardStyle(int style) {
        sp.edit().putInt("card_style", Math.max(0, Math.min(2, style))).apply();
    }

    public long lastScan() {
        return sp.getLong("last_scan", 0);
    }

    public void setLastScan(long ts) {
        sp.edit().putLong("last_scan", ts).apply();
    }

    public long lastSync() {
        return sp.getLong("last_sync", 0);
    }

    public void setLastSync(long ts) {
        sp.edit().putLong("last_sync", ts).apply();
    }

    public boolean updateNotify() {
        return sp.getBoolean("update_notify", true);
    }

    public void setUpdateNotify(boolean value) {
        sp.edit().putBoolean("update_notify", value).apply();
    }

    public boolean storeCheck() {
        return sp.getBoolean("store_check", true);
    }

    public void setStoreCheck(boolean value) {
        sp.edit().putBoolean("store_check", value).apply();
    }

    public long lastStoreCheck() {
        return sp.getLong("last_store_check", 0);
    }

    public void setLastStoreCheck(long ts) {
        sp.edit().putLong("last_store_check", ts).apply();
    }

    public long lastUpdateCheck() {
        return sp.getLong("last_update_check", 0);
    }

    public void setLastUpdateCheck(long ts) {
        sp.edit().putLong("last_update_check", ts).apply();
    }

    public boolean usagePromptShown() {
        return sp.getBoolean("usage_prompt", false);
    }

    public void setUsagePromptShown() {
        sp.edit().putBoolean("usage_prompt", true).apply();
    }

    // ------------------------------------------------------------------
    // 资讯外接 AI 整理接口（OpenAI 兼容协议）
    // ------------------------------------------------------------------

    public boolean aiEnabled() {
        return sp.getBoolean("news_ai_enabled", false);
    }

    public void setAiEnabled(boolean value) {
        sp.edit().putBoolean("news_ai_enabled", value).apply();
    }

    public boolean aiAutoSummarize() {
        return sp.getBoolean("news_ai_auto", true);
    }

    public void setAiAutoSummarize(boolean value) {
        sp.edit().putBoolean("news_ai_auto", value).apply();
    }

    public String aiBaseUrl() {
        return sp.getString("news_ai_base_url", "https://api.deepseek.com/v1");
    }

    public void setAiBaseUrl(String value) {
        sp.edit().putString("news_ai_base_url", value == null ? "" : value.trim()).apply();
    }

    public String aiApiKey() {
        return sp.getString("news_ai_api_key", "");
    }

    public void setAiApiKey(String value) {
        sp.edit().putString("news_ai_api_key", value == null ? "" : value.trim()).apply();
    }

    public String aiModel() {
        return sp.getString("news_ai_model", "deepseek-chat");
    }

    public void setAiModel(String value) {
        sp.edit().putString("news_ai_model", value == null ? "" : value.trim()).apply();
    }

    public String aiPrompt() {
        return sp.getString("news_ai_prompt", "");
    }

    public void setAiPrompt(String value) {
        sp.edit().putString("news_ai_prompt", value == null ? "" : value.trim()).apply();
    }
}
