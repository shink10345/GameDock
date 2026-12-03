package com.dsh.gamedock.core;

/** 某个时间跨度内，单个游戏的统计结果。 */
public final class GameStat {

    public final Game game;
    public long totalMs;
    public int launches;
    public long lastPlayed;
    /** 全部历史的累计时长（首页头版展示用）。 */
    public long lifetimeMs;

    public GameStat(Game game) {
        this.game = game;
        this.lastPlayed = game != null ? game.lastPlayed : 0;
    }
}
