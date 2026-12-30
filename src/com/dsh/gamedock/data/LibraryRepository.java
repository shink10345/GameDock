package com.dsh.gamedock.data;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

import com.dsh.gamedock.core.Game;
import com.dsh.gamedock.core.GameDetail;
import com.dsh.gamedock.core.GameStat;
import com.dsh.gamedock.core.SessionRow;
import com.dsh.gamedock.core.StatRange;
import com.dsh.gamedock.core.Stats;
import com.dsh.gamedock.core.UpdateEvent;
import com.dsh.gamedock.scan.ScanReport;

import java.text.Collator;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 游戏库 + 统计的读写入口。UI 不直接碰 SQLite，方便替换存储实现。
 */
public final class LibraryRepository {

    private static volatile LibraryRepository instance;

    private final Context context;
    private final Db db;
    private final Prefs prefs;

    private LibraryRepository(Context context) {
        this.context = context.getApplicationContext();
        this.db = Db.get(context);
        this.prefs = Prefs.get();
    }

    public static LibraryRepository get(Context context) {
        if (instance == null) {
            synchronized (LibraryRepository.class) {
                if (instance == null) instance = new LibraryRepository(context);
            }
        }
        return instance;
    }

    // ---------------------------------------------------------------------
    // 游戏库
    // ---------------------------------------------------------------------

    /** 每个游戏的历史总时长（含进行中的游玩），游戏库卡片显示“累计 …”用。 */
    public Map<String, Long> playTotals() {
        return db.totalsByPkg(System.currentTimeMillis());
    }

    public List<Game> visibleGames(int sortMode) {
        return visibleGames(sortMode, null);
    }

    /**
     * @param totals 已经查好的历史总时长；按「时长」排序时传进来可省一次全表聚合，
     *               传 null 时函数自己查。
     */
    public List<Game> visibleGames(int sortMode, Map<String, Long> totals) {
        ArrayList<Game> out = new ArrayList<>();
        for (Game g : db.allGames()) {
            // PC 板块已回撤：库里保留的 PC 聚合记录不进入移动板块列表。
            if (g.installed && !g.hidden && !g.isPc()) out.add(g);
        }
        if (sortMode == 1) {
            Collator collator = Collator.getInstance(Locale.CHINA);
            Collections.sort(out, (a, b) -> collator.compare(a.title, b.title));
        } else if (sortMode == 2) {
            if (totals == null) totals = db.totalsByPkg(System.currentTimeMillis());
            final Map<String, Long> byPkg = totals;
            Collections.sort(out, (a, b) -> {
                long ta = byPkg.containsKey(a.pkg) ? byPkg.get(a.pkg) : 0L;
                long tb = byPkg.containsKey(b.pkg) ? byPkg.get(b.pkg) : 0L;
                if (ta != tb) return Long.compare(tb, ta);
                return a.title.compareToIgnoreCase(b.title);
            });
        } else if (sortMode == 3) {
            // 最近添加
            Collections.sort(out, (a, b) -> {
                if (a.addedAt != b.addedAt) return Long.compare(b.addedAt, a.addedAt);
                return a.title.compareToIgnoreCase(b.title);
            });
        } else if (sortMode == 5) {
            // 安装时间（新装在前）
            Collections.sort(out, (a, b) -> {
                if (a.installTime != b.installTime) return Long.compare(b.installTime, a.installTime);
                return a.title.compareToIgnoreCase(b.title);
            });
        } else if (sortMode == 6) {
            // 应用大小（大在前）
            Collections.sort(out, (a, b) -> {
                if (a.sizeBytes != b.sizeBytes) return Long.compare(b.sizeBytes, a.sizeBytes);
                return a.title.compareToIgnoreCase(b.title);
            });
        } else if (sortMode == 4) {
            // 启动次数（历史累计）
            Map<String, Integer> counts = db.launchCounts(0, Long.MAX_VALUE);
            Collections.sort(out, (a, b) -> {
                int ca = counts.containsKey(a.pkg) ? counts.get(a.pkg) : 0;
                int cb = counts.containsKey(b.pkg) ? counts.get(b.pkg) : 0;
                if (ca != cb) return Integer.compare(cb, ca);
                return a.title.compareToIgnoreCase(b.title);
            });
        } else {
            Collections.sort(out, (a, b) -> {
                if (a.lastPlayed != b.lastPlayed) return Long.compare(b.lastPlayed, a.lastPlayed);
                return a.title.compareToIgnoreCase(b.title);
            });
        }
        Collections.sort(out, (a, b) -> {
            if (a.pinned != b.pinned) return a.pinned ? -1 : 1;
            return 0;
        });
        return out;
    }

    public void setFavorite(String pkg, boolean favorite) {
        db.setFavorite(pkg, favorite);
    }

    public void ignoreAvailableVersion(String pkg, String version) {
        db.ignoreAvailableVersion(pkg, version);
    }

    public void clearIgnoredVersion(String pkg) {
        db.clearIgnoredVersion(pkg);
    }

    public void setPinned(String pkg, boolean pinned) {
        db.setPinned(pkg, pinned);
    }

    public void setFavoriteBatch(java.util.Collection<String> pkgs, boolean favorite) {
        db.setFavoriteBatch(pkgs, favorite);
    }

    public void addTagsBatch(java.util.Collection<String> pkgs, String tags) {
        db.addTagsBatch(pkgs, tags);
    }

    public void hideBatch(java.util.Collection<String> pkgs) {
        db.hideBatch(pkgs);
        invalidateStreakCache();
    }

    public void updateMeta(String pkg, String title, String tags, String note,
                           String channelName, boolean favorite, boolean pinned,
                           boolean titleOverride, boolean channelOverride) {
        db.updateMeta(pkg, title, tags, note, channelName, favorite, pinned,
                titleOverride, channelOverride);
    }

    public void resetOverrides(String pkg) {
        db.resetOverrides(pkg);
    }

    public void markNotGame(String pkg) {
        db.markNotGame(pkg);
        invalidateStreakCache();
    }

    public int anomalyCount() {
        return db.anomalyCount();
    }

    public int deleteAnomalies() {
        int deleted = db.deleteAnomalies();
        invalidateStreakCache();
        return deleted;
    }

    public int gameCount() {
        return db.gameCount();
    }

    public int totalSessionCount() {
        return db.totalSessionCount();
    }

    public int totalLaunchCount() {
        return db.totalLaunchCount();
    }

    public String exportJson() {
        return db.exportJson();
    }

    public int importJson(String json) throws Exception {
        int count = db.importJson(json);
        invalidateStreakCache();
        return count;
    }

    public String exportCsv() {
        return db.exportCsv();
    }

    public List<Game> hiddenGames() {
        return db.hiddenGames();
    }

    public Game findGame(String pkg) {
        return db.findGame(pkg);
    }

    public java.util.List<Game> allGames() {
        return db.allGames();
    }

    public void clearStats() {
        db.clearStats();
        invalidateStreakCache();
    }

    /** 某款游戏最近的游玩记录（详情页“全部记录”用）。 */
    public List<com.dsh.gamedock.core.SessionRow> sessions(String pkg, int limit) {
        return db.recentSessions(pkg, Math.max(1, limit));
    }

    public List<UpdateEvent> recentUpdates(int limit) {
        return db.updates(limit);
    }

    public int pendingUpdates() {
        return db.pendingUpdateCount();
    }

    public UpdateEvent latestUpdate(String pkg) {
        return db.latestUpdate(pkg);
    }

    public void markUpdateSeen(String pkg) {
        db.markUpdateSeen(pkg);
    }

    public void markAllUpdatesSeen() {
        db.markAllUpdatesSeen();
    }

    public List<Game> storeUpdates() {
        ArrayList<Game> out = new ArrayList<>();
        for (Game g : db.allGames()) {
            if (g.installed && !g.hidden && g.hasStoreUpdate()) out.add(g);
        }
        return out;
    }

    public int storeUpdateCount() {
        return storeUpdates().size();
    }

    public void clearUpdates() {
        db.clearUpdates();
    }

    /** 应用占用：code + data + cache（需要“使用情况访问”权限，取不到返回 -1）。 */
    private long storageBytes(String pkg) {
        try {
            android.content.pm.PackageManager pm = context.getPackageManager();
            android.content.pm.ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O) return -1;
            android.app.usage.StorageStatsManager ssm =
                    context.getSystemService(android.app.usage.StorageStatsManager.class);
            if (ssm == null) return -1;
            android.app.usage.StorageStats stats =
                    ssm.queryStatsForUid(android.os.storage.StorageManager.UUID_DEFAULT, ai.uid);
            return stats.getAppBytes() + stats.getDataBytes() + stats.getCacheBytes();
        } catch (Throwable t) {
            return -1;
        }
    }

    public Game game(String pkg) {
        return db.findGame(pkg);
    }

    public Map<String, Game> gameMap() {
        return db.gameMap();
    }

    public void setHidden(String pkg, boolean hidden) {
        db.setHidden(pkg, hidden);
        invalidateStreakCache();
    }

    public void addManual(String pkg, String title, boolean launchable) {
        db.addManualGame(pkg, title, launchable);
    }

    public void applyScan(ScanReport report) {
        db.upsertAutoGames(report.games);
        // 扫描异常时 installedPkgs 可能不完整，不能据此把游戏标记为已卸载。
        if (report.error == null) {
            // 只根据“已安装包列表”标记卸载；不再因某次扫描没命中就自动隐藏。
            // 识别误判交给用户“移出游戏库/标记不是游戏”，避免已有游戏突然消失。
            db.markMissing(report.installedPkgs);
        }
        invalidateStreakCache();
        prefs.setLastScan(System.currentTimeMillis());
    }

    public Set<String> trackablePackages() {
        HashSet<String> set = new HashSet<>();
        java.util.Set<String> noTrack = com.dsh.gamedock.data.Prefs.get().noTrack();
        for (Game g : db.allGames()) {
            if (g.installed && !g.hidden && g.launchable && !noTrack.contains(g.pkg)) set.add(g.pkg);
        }
        return set;
    }

    /** 删除单条 PC 记录。 */
    public int deletePcGame(String pkg) {
        return db.deletePcGame(pkg);
    }

    /** PC 板块汇总：{款数, 聚合总时长}；没有 PC 记录时返回 {0,0}。 */
    public long[] pcSummary() {
        long count = 0, total = 0;
        for (Game g : db.allGames()) {
            if (!g.isPc() || g.hidden) continue;
            count++;
            total += Math.max(0L, g.externalMs);
        }
        return new long[]{count, total};
    }

    /** 首页“继续游玩”头版：最近 7 天游玩时长最高的游戏（最多 limit 款）。 */
    public List<GameStat> topPlayed(int limit) {
        return topPlayed(limit, null);
    }

    /**
     * @param lifetimeTotals 已查好的历史总时长（游戏库这次刷新本来就要用），
     *                       传进来可省掉重复的一次全表聚合。
     */
    public List<GameStat> topPlayed(int limit, Map<String, Long> lifetimeTotals) {
        long now = System.currentTimeMillis();
        long from = now - 7L * 24 * 3600_000L;
        Map<String, Game> games = db.gameMap();
        Map<String, Integer> launches = db.launchCounts(from, now);
        Map<String, Long> lifetime = lifetimeTotals != null ? lifetimeTotals : db.totalsByPkg(now);
        Map<String, GameStat> perGame = new HashMap<>();
        for (SessionRow row : db.sessionsBetween(from, now)) {
            Game game = games.get(row.pkg);
            if (game == null || game.hidden || !game.installed) continue;
            long start = Math.max(from, row.start);
            long end = Math.min(now, row.effectiveEnd(now));
            if (end <= start) continue;
            GameStat stat = perGame.get(row.pkg);
            if (stat == null) {
                stat = new GameStat(game);
                perGame.put(row.pkg, stat);
            }
            stat.totalMs += end - start;
            if (row.start > stat.lastPlayed) stat.lastPlayed = row.start;
        }
        List<GameStat> out = new ArrayList<>(perGame.values());
        for (GameStat stat : out) {
            Integer count = launches.get(stat.game.pkg);
            stat.launches = count == null ? 0 : count;
            Long total = lifetime.get(stat.game.pkg);
            stat.lifetimeMs = total == null ? stat.totalMs : total;
        }
        Collections.sort(out, (a, b) -> Long.compare(b.totalMs, a.totalMs));
        // 「继续游玩」必须先能续上：最近一次游玩的游戏即使 7 天内时长不靠前、甚至超过 7 天，也置顶。
        String latestPkg = db.latestSessionPkg();
        GameStat recent = null;
        if (latestPkg != null) {
            recent = perGame.get(latestPkg);
            if (recent == null) {
                Game game = games.get(latestPkg);
                if (game != null && !game.hidden && game.installed) {
                    recent = new GameStat(game);
                    Long total = lifetime.get(latestPkg);
                    recent.lifetimeMs = total == null ? 0 : total;
                }
            }
        }
        if (recent == null) {
            for (GameStat stat : out) {
                if (recent == null || stat.lastPlayed > recent.lastPlayed) recent = stat;
            }
        }
        if (recent != null && limit > 0) {
            List<GameStat> result = new ArrayList<>();
            result.add(recent);
            for (GameStat stat : out) {
                if (stat == recent) continue;
                if (result.size() >= limit) break;
                result.add(stat);
            }
            return result;
        }
        if (out.size() > limit) out = new ArrayList<>(out.subList(0, limit));
        return out;
    }

    // ---------------------------------------------------------------------
    // 统计
    // ---------------------------------------------------------------------

    private volatile Set<Long> cachedStreakDays;
    private volatile long cachedStreakAt;

    private void invalidateStreakCache() {
        cachedStreakDays = null;
        cachedStreakAt = 0L;
    }

    /** 最近 months 个月（含本月）的游玩总时长，跨月会话按月界切分；已卸载/隐藏游戏不计。 */
    public long[] monthlyTotals(int months, long now) {
        long[] out = new long[Math.max(1, months)];
        ZoneId zone = ZoneId.systemDefault();
        LocalDate today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        LocalDate firstMonth = today.withDayOfMonth(1);
        long[] bounds = new long[out.length + 1];
        for (int i = 0; i < out.length; i++) {
            bounds[i] = firstMonth.minusMonths(out.length - 1 - i)
                    .atStartOfDay(zone).toInstant().toEpochMilli();
        }
        bounds[out.length] = now;
        Map<String, Game> games = db.gameMap();
        for (SessionRow row : db.sessionsBetween(bounds[0], now)) {
            Game game = games.get(row.pkg);
            if (game == null || game.hidden || !game.installed) continue;
            long from = Math.max(bounds[0], row.start);
            long to = Math.min(now, row.effectiveEnd(now));
            if (to <= from) continue;
            for (int i = 0; i < out.length; i++) {
                long segStart = Math.max(from, bounds[i]);
                long segEnd = Math.min(to, bounds[i + 1]);
                if (segEnd > segStart) out[i] += segEnd - segStart;
            }
        }
        return out;
    }

    /**
     * 最近 weeks 周（含本周）每天的总时长，从「最早那周的周一」到今天；
     * 跨午夜会话按日界拆分，避免全部压到开始那天。已卸载/隐藏游戏不计。
     */
    public long[] dailyTotals(int weeks, long now) {
        ZoneId zone = ZoneId.systemDefault();
        LocalDate today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        LocalDate monday = today.minusDays(today.getDayOfWeek().getValue() - 1);
        LocalDate start = monday.minusWeeks(Math.max(0, weeks - 1));
        long[] out = new long[Math.max(1, weeks) * 7];
        long from = start.atStartOfDay(zone).toInstant().toEpochMilli();
        Map<String, Game> games = db.gameMap();
        for (SessionRow row : db.sessionsBetween(from, now)) {
            Game game = games.get(row.pkg);
            if (game == null || game.hidden || !game.installed) continue;
            long cursor = Math.max(from, row.start);
            long end = Math.min(now, row.effectiveEnd(now));
            if (end <= cursor) continue;
            int guard = 0;
            while (cursor < end && guard++ < 400) {
                LocalDate day = Instant.ofEpochMilli(cursor).atZone(zone).toLocalDate();
                long nextDay = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
                if (nextDay <= cursor) nextDay = cursor + 24L * 3600_000L;
                long segEnd = Math.min(end, nextDay);
                int index = (int) ChronoUnit.DAYS.between(start, day);
                if (index >= 0 && index < out.length) out[index] += segEnd - cursor;
                cursor = segEnd;
            }
        }
        return out;
    }

    public Stats stats(StatRange range) {
        long now = System.currentTimeMillis();
        db.closeStale(now, 120_000L);

        StatRange.Frame frame = range.frame(now);
        Map<String, Game> games = db.gameMap();
        long pcCount = 0, pcTotal = 0;
        for (Game g : games.values()) {
            if (g.isPc() && !g.hidden) {
                pcCount++;
                pcTotal += Math.max(0L, g.externalMs);
            }
        }
        Map<String, GameStat> perGame = new HashMap<>();
        long[] buckets = new long[frame.bucketCount()];
        long[] hours = new long[24];
        int[] lengthBuckets = new int[3];
        int sessionCount = 0;
        long longestSession = 0;
        Set<Long> activeDays = new HashSet<>();

        List<SessionRow> rows = db.sessionsBetween(frame.start, now);
        for (SessionRow row : rows) {
            Game game = games.get(row.pkg);
            if (game == null || game.hidden || !game.installed) continue;
            long from = Math.max(frame.start, row.start);
            long to = Math.min(frame.end, row.effectiveEnd(now));
            if (to <= from) continue;

            GameStat stat = perGame.get(row.pkg);
            if (stat == null) {
                stat = new GameStat(game);
                perGame.put(row.pkg, stat);
            }
            long duration = to - from;
            stat.totalMs += duration;
            sessionCount++;
            longestSession = Math.max(longestSession, duration);
            lengthBuckets[duration < 5 * 60_000L ? 0
                    : duration < 30 * 60_000L ? 1 : 2]++;
            if (row.start > stat.lastPlayed) stat.lastPlayed = row.start;
            frame.distribute(from, to, buckets);
            addHours(hours, from, to);
            addDays(activeDays, from, to);
        }

        Map<String, Integer> launchCounts = db.launchCounts(frame.start, now);
        for (Map.Entry<String, Integer> e : launchCounts.entrySet()) {
            Game game = games.get(e.getKey());
            if (game == null || game.hidden || !game.installed) continue;
            GameStat stat = perGame.get(e.getKey());
            if (stat == null) {
                stat = new GameStat(game);
                perGame.put(e.getKey(), stat);
            }
            stat.launches = e.getValue();
        }

        Stats stats = new Stats();
        stats.frame = frame;
        stats.buckets = buckets;
        stats.updatedAt = now;
        stats.activeDays = activeDays.size();
        stats.sessions = sessionCount;
        stats.longestSessionMs = longestSession;
        stats.hourBuckets = hours;
        stats.lengthBuckets = lengthBuckets;
        stats.currentStreak = currentStreak(streakDays(games, now), now);
        stats.previousTotalMs = previousTotal(games, frame.start, frame.end, now);
        for (GameStat stat : perGame.values()) {
            if (stat.totalMs <= 0 && stat.launches <= 0) continue;
            stats.games.add(stat);
            stats.totalMs += stat.totalMs;
            stats.launches += stat.launches;
        }
        Collections.sort(stats.games, (a, b) -> {
            if (a.totalMs != b.totalMs) return Long.compare(b.totalMs, a.totalMs);
            if (a.launches != b.launches) return Integer.compare(b.launches, a.launches);
            return a.game.title.compareToIgnoreCase(b.game.title);
        });
        stats.firstRecorded = db.firstRecorded();
        stats.pcCount = pcCount;
        stats.pcTotalMs = pcTotal;
        return stats;
    }

    public GameDetail detail(String pkg) {
        long now = System.currentTimeMillis();
        db.closeStale(now, 120_000L);
        Game game = db.findGame(pkg);
        if (game == null) return null;

        GameDetail d = new GameDetail();
        d.game = game;
        d.totalMs = db.totalPlayed(pkg, now);
        // PC 等外部来源只有聚合时长：并入详情页「总时长」，但不进趋势/最近游玩。
        d.totalMs += Math.max(0L, game.externalMs);
        d.launches = db.launchCount(pkg);
        d.sessions = db.sessionCount(pkg);
        d.recent.addAll(db.recentSessions(pkg, 8));
        d.storageBytes = storageBytes(pkg);

        StatRange.Frame week = StatRange.WEEK.frame(now);
        List<SessionRow> rows = db.sessionsBetweenForPkg(pkg, week.start, now);
        for (SessionRow row : rows) {
            long from = Math.max(week.start, row.start);
            long to = Math.min(now, row.effectiveEnd(now));
            if (to > from) week.distribute(from, to, d.week);
        }
        return d;
    }

    public String[] weekLabels() {
        return StatRange.WEEK.frame(System.currentTimeMillis()).labels;
    }

    private static void addHours(long[] hours, long from, long to) {
        ZoneId zone = ZoneId.systemDefault();
        long cursor = from;
        int guard = 0;
        while (cursor < to && guard++ < 400) {
            java.time.ZonedDateTime z = Instant.ofEpochMilli(cursor).atZone(zone);
            long next = z.truncatedTo(ChronoUnit.HOURS).plusHours(1).toInstant().toEpochMilli();
            if (next <= cursor) next = cursor + 3600_000L;
            long end = Math.min(to, next);
            int hour = z.getHour();
            if (hour >= 0 && hour < 24) hours[hour] += end - cursor;
            cursor = end;
        }
    }

    private static int currentStreak(Set<Long> days, long now) {
        if (days.isEmpty()) return 0;
        LocalDate day = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate();
        int streak = 0;
        while (days.contains(day.toEpochDay()) && streak < 3660) {
            streak++;
            day = day.minusDays(1);
        }
        return streak;
    }

    private Set<Long> streakDays(Map<String, Game> games, long now) {
        Set<Long> hit = cachedStreakDays;
        if (hit != null && now - cachedStreakAt < 10_000L) return hit;
        HashSet<Long> days = new HashSet<>();
        for (SessionRow row : db.sessionsBetween(now - 366L * 24 * 3600_000L, now)) {
            Game game = games.get(row.pkg);
            if (game == null || game.hidden || !game.installed) continue;
            long from = row.start;
            long to = Math.min(now, row.effectiveEnd(now));
            if (to > from) addDays(days, from, to);
        }
        cachedStreakDays = days;
        cachedStreakAt = now;
        return days;
    }

    private long previousTotal(Map<String, Game> games, long frameStart, long frameEnd, long now) {
        long span = Math.max(1L, frameEnd - frameStart);
        long prevStart = frameStart - span;
        long total = 0;
        for (SessionRow row : db.sessionsBetween(prevStart, frameStart)) {
            Game game = games.get(row.pkg);
            if (game == null || game.hidden || !game.installed) continue;
            long from = Math.max(prevStart, row.start);
            long to = Math.min(frameStart, row.effectiveEnd(now));
            if (to > from) total += to - from;
        }
        return total;
    }

    private static void addDays(Set<Long> days, long from, long to) {
        ZoneId zone = ZoneId.systemDefault();
        LocalDate day = Instant.ofEpochMilli(from).atZone(zone).toLocalDate();
        LocalDate last = Instant.ofEpochMilli(Math.max(from, to - 1)).atZone(zone).toLocalDate();
        int guard = 0;
        while (!day.isAfter(last) && guard++ < 400) {
            days.add(day.toEpochDay());
            day = day.plusDays(1);
        }
    }

    // ---------------------------------------------------------------------
    // 启动
    // ---------------------------------------------------------------------

    /** 当前正在记录且心跳新鲜的包名，用于卡片“正在游玩”状态。 */
    public String activePackage() {
        long now = System.currentTimeMillis();
        for (SessionRow row : db.activeSessions()) {
            if (now - row.heartbeat < 120_000L) return row.pkg;
        }
        return null;
    }

    public Intent launchIntent(String pkg) {
        PackageManager pm = context.getPackageManager();
        Intent intent = pm.getLaunchIntentForPackage(pkg);
        if (intent == null) {
            intent = pm.getLeanbackLaunchIntentForPackage(pkg);
        }
        if (intent == null) return null;
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        return intent;
    }

}
