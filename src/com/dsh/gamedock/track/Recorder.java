package com.dsh.gamedock.track;

import android.content.Context;

import com.dsh.gamedock.data.Db;

/** 把 TrackingEngine 的事件写成数据库记录。实时记录与历史回填共用同一套写入语义。 */
public final class Recorder implements TrackingEngine.Listener {

    private static final long HEARTBEAT_INTERVAL = 10_000L;

    private final Db db;

    private volatile String activePkg;
    private volatile long activeStart;
    private long lastHeartbeat;

    public Recorder(Context context) {
        this.db = Db.get(context);
    }

    @Override
    public void onSessionStart(String pkg, long start) {
        long now = System.currentTimeMillis();
        activePkg = pkg;
        activeStart = start;
        lastHeartbeat = now;
        db.openSession(pkg, start, now);
        db.touchLastPlayed(pkg, start);
    }

    @Override
    public void onSessionEnd(String pkg, long start, long end) {
        db.closeSession(pkg, start, end);
        if (pkg.equals(activePkg)) {
            activePkg = null;
            activeStart = 0;
        }
    }

    @Override
    public void onSessionDiscard(String pkg, long start) {
        db.deleteSession(pkg, start);
        if (pkg.equals(activePkg)) {
            activePkg = null;
            activeStart = 0;
        }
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
