package com.dsh.gamedock.core;

/** 一次游玩对应的日记。用 pkg + sessionStart 关联 sessions，不随会话行替换而丢失。 */
public final class DiaryEntry {

    public final String pkg;
    public final long sessionStart;
    public final String body;
    public final long createdAt;
    public final long updatedAt;

    public DiaryEntry(String pkg, long sessionStart, String body,
                      long createdAt, long updatedAt) {
        this.pkg = pkg == null ? "" : pkg;
        this.sessionStart = sessionStart;
        this.body = body == null ? "" : body;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }
}
