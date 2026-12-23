package com.dsh.gamedock.core;

/** 一条游戏日记：关联一次游玩（pkg + session_start），文字可随时修改。 */
public final class DiaryEntry {
    public String pkg = "";
    public long sessionStart;
    public String text = "";
    public long createdAt;
    public long updatedAt;
}
