package com.dsh.gamedock.track;

import android.content.Context;
import android.content.Intent;

import com.dsh.gamedock.data.Db;

/** 把 TrackingEngine 的事件写成数据库记录。实时记录与历史回填共用同一套写入语义。 */
public final class Recorder implements TrackingEngine.Listener {

    private static final long HEARTBEAT_INTERVAL = 10_000L;

    /** 游玩状态变化（开始/结束/丢弃）：界面据此立刻刷新「正在游玩」，不必等整页重载。 */
    public static final String ACTION_ACTIVE = "com.dsh.gamedock.action.ACTIVE_CHANGED";

    private final Db db;
    private final Context context;

    private static volatile String latestActivePkg;

    private volatile String activePkg;
    private volatile long activeStart;
    private long lastHeartbeat;

    public Recorder(Context context) {
        this.context = context.getApplicationContext();
        this.db = Db.get(context);
    }

    /** 当前进程内正在计时的包名（无锁、不查库，供 UI 主线程快速判断）。 */
    public static String currentActivePackage() {
        return latestActivePkg;
    }

    private void notifyActive() {
        try {
            context.sendBroadcast(new Intent(ACTION_ACTIVE).setPackage(context.getPackageName()));
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onSessionStart(String pkg, long start) {
        long now = System.currentTimeMillis();
        activePkg = pkg;
        latestActivePkg = pkg;
        activeStart = start;
        lastHeartbeat = now;
        db.openSession(pkg, start, now);
        db.touchLastPlayed(pkg, start);
        DiaryReminder.onSessionStarted(context, pkg);
        notifyActive();
    }

    @Override
    public void onSessionEnd(String pkg, long start, long end) {
        db.closeSession(pkg, start, end);
        DiaryReminder.onSessionEnded(context, pkg, start, end);
        if (pkg.equals(activePkg)) {
            activePkg = null;
            activeStart = 0;
        }
        if (pkg.equals(latestActivePkg)) latestActivePkg = null;
        notifyActive();
        com.dsh.gamedock.widget.GameDockWidget.update(context);
    }

    @Override
    public void onSessionDiscard(String pkg, long start) {
        db.deleteSession(pkg, start);
        DiaryReminder.onSessionDiscarded(context, pkg, start);
        if (pkg.equals(activePkg)) {
            activePkg = null;
            activeStart = 0;
        }
        if (pkg.equals(latestActivePkg)) latestActivePkg = null;
        notifyActive();
    }

    @Override
    public void onLaunch(String pkg, long ts) {
        // 应用内启动会先写一条；8 秒内不重复计数。
        if (db.hasLaunchNear(pkg, ts, 8000L)) return;
        db.insertLaunch(pkg, ts, 0);
    }

    /** 每秒调用一次也不会频繁写库。 */
    public void heartbeat(long now) {
        if (activePkg == null) return;
        if (now - lastHeartbeat < HEARTBEAT_INTERVAL) return;
        lastHeartbeat = now;
        db.heartbeat(activePkg, activeStart, now);
    }

    public String activePackage() {
        return activePkg;
    }

    public long activeStart() {
        return activeStart;
    }
}
