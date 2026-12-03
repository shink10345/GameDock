package com.dsh.gamedock.core;

/** 一次前台游玩区间。end == 0 表示仍在进行（用 heartbeat 计算当前时长）。 */
public final class SessionRow {

    public final String pkg;
    public final long start;
    public long end;
    public long heartbeat;

    public SessionRow(String pkg, long start, long end) {
        this.pkg = pkg;
        this.start = start;
        this.end = end;
        this.heartbeat = end;
    }

    public SessionRow(String pkg, long start, long end, long heartbeat) {
        this.pkg = pkg;
        this.start = start;
        this.end = end;
        this.heartbeat = heartbeat;
    }

    public boolean open() {
        return end <= 0;
    }

    public long effectiveEnd(long now) {
        if (end > 0) return end;
        return Math.max(start, Math.min(heartbeat > 0 ? heartbeat : now, now));
    }
}
