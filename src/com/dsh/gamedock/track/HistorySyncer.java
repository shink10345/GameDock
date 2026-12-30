package com.dsh.gamedock.track;

import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;

import com.dsh.gamedock.data.Db;
import com.dsh.gamedock.data.LibraryRepository;
import com.dsh.gamedock.data.Prefs;

import java.util.Set;

/**
 * 从系统 UsageEvents 回填历史记录。
 *
 * <p>UsageStats 只保证最近一段时间的逐条事件（通常数天到数周），
 * 因此首次安装时导入系统仍保留的全部事件；此后由前台服务持续记录，
 * 形成自己的长期数据库。</p>
 */
public final class HistorySyncer {

    private HistorySyncer() {
    }

    /**
     * @param days 最多回溯天数
     * @return 写入的会话条数
     */
    public static int sync(Context context, int days) {
        if (!UsageAccess.has(context)) return -1;
        UsageStatsManager usm = context.getSystemService(UsageStatsManager.class);
        if (usm == null) return -1;

        long now = System.currentTimeMillis();
        long begin = now - days * 86_400_000L;
        Set<String> games = LibraryRepository.get(context).trackablePackages();
        // 尚未扫描到游戏时不要写入 lastSync，否则后续不会再次导入。
        if (games.isEmpty()) return 0;
        final int[] inserted = {0};

        Db db = Db.get(context);
        TrackingEngine.Listener listener = new TrackingEngine.Listener() {
            @Override
            public void onSessionStart(String pkg, long start) {
                // 回填只关心完整区间，开始事件不落库。
            }

            @Override
            public void onSessionEnd(String pkg, long start, long end) {
                if (db.insertBackfillSession(pkg, start, end)) {
                    db.touchLastPlayed(pkg, start);
                    inserted[0]++;
                }
            }

            @Override
            public void onSessionDiscard(String pkg, long start) {
            }

            @Override
            public void onLaunch(String pkg, long ts) {
                if (db.hasLaunchNear(pkg, ts, 3000L)) return;
                db.insertLaunch(pkg, ts, 2);
            }
        };

        TrackingEngine engine = new TrackingEngine(games, listener);
        long chunk = 12 * 3600_000L;
        for (long from = begin; from < now; from += chunk) {
            long to = Math.min(now, from + chunk);
            try {
                UsageEvents events = usm.queryEvents(from, to);
                engine.feed(events);
                engine.sync(to);
            } catch (Throwable t) {
                com.dsh.gamedock.core.ErrorLog.record("HistorySyncer.queryEvents", t);
            }
        }
        engine.finish(now);
        Prefs.get().setLastSync(now);
        return inserted[0];
    }
}
