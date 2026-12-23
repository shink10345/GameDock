package com.dsh.gamedock.core;

/** 游戏日记结束提醒的持久化状态。state 见 Db 中的常量说明。 */
public final class DiaryReminderState {

    public static final int PENDING = 0;
    public static final int NOTIFIED = 1;
    public static final int DISMISSED = 2;
    public static final int DONE = 3;

    public final String pkg;
    public final long sessionStart;
    public final long sessionEnd;
    public final long dueAt;
    public final String dayKey;
    public final int state;
    public final long createdAt;
    public final long updatedAt;

    public DiaryReminderState(String pkg, long sessionStart, long sessionEnd, long dueAt,
                              String dayKey, int state, long createdAt, long updatedAt) {
        this.pkg = pkg == null ? "" : pkg;
        this.sessionStart = sessionStart;
        this.sessionEnd = sessionEnd;
        this.dueAt = dueAt;
        this.dayKey = dayKey == null ? "" : dayKey;
        this.state = state;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }
}
