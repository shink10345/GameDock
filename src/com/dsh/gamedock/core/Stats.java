package com.dsh.gamedock.core;

import java.util.ArrayList;
import java.util.List;

/** 统计页一次查询的完整结果。所有数值已经按时间窗口裁剪。 */
public final class Stats {

    public StatRange.Frame frame;
    public long totalMs;
    public int launches;
    public long[] buckets = new long[0];
    /** 本窗口内计入的游玩次数、最长单次、24 小时分布、单次时长分布。 */
    public int sessions;
    public long longestSessionMs;
    public long[] hourBuckets = new long[24];
    public int[] lengthBuckets = new int[3];
    /** 连续活跃天数与上一周期总时长。 */
    public int currentStreak;
    public long previousTotalMs;
    public final List<GameStat> games = new ArrayList<>();
    /** 数据库里最早的一条记录，用于提示“统计开始于”。 */
    public long firstRecorded;
    public int activeDays;
    public long updatedAt;
    /** PC 板块：聚合记录数与总时长（与周期无关，只作参考，不进趋势）。 */
    public long pcCount;
    public long pcTotalMs;

    public long averagePerActiveDay() {
        if (activeDays <= 0) return 0;
        return totalMs / activeDays;
    }

    public GameStat top() {
        return games.isEmpty() ? null : games.get(0);
    }
}
