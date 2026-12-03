package com.dsh.gamedock.core;

import java.util.ArrayList;
import java.util.List;

/** 单个游戏的详情页数据。 */
public final class GameDetail {

    public Game game;
    public long totalMs;
    public int launches;
    public int sessions;
    /** 应用本体 + 数据 + 缓存的总占用；-1 表示取不到（无权限/系统限制）。 */
    public long storageBytes = -1;
    public long[] week = new long[7];
    public final List<SessionRow> recent = new ArrayList<>();

    public long averageMs() {
        return sessions <= 0 ? 0 : totalMs / sessions;
    }
}
