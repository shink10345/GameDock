package com.dsh.gamedock.core;

/** 一次已安装版本变化（游戏在系统里被更新）。 */
public final class UpdateEvent {

    public long id;
    public String pkg;
    public String oldVersion;
    public String newVersion;
    public long oldCode;
    public long newCode;
    public long ts;
    public boolean seen;
    /** 关联的游戏（可能已不在库中）。 */
    public Game game;

    public String versionLine() {
        String from = oldVersion == null || oldVersion.isEmpty() ? "旧版本" : oldVersion;
        String to = newVersion == null || newVersion.isEmpty() ? "新版本" : newVersion;
        return from + "  →  " + to;
    }
}
