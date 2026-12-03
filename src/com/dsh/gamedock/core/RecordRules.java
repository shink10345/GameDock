package com.dsh.gamedock.core;

/**
 * 记录规则常量（实时记录与历史回填共用）。
 *
 * <p>0.12.0 起：短于 {@link #MIN_SESSION_MS} 的会话视为误触直接丢弃；
 * 同一游戏在 {@link #MERGE_GAP_MS} 内回到前台时合并为同一段，
 * 避免游戏内启动器/加载界面把一次游玩切成两段。</p>
 */
public final class RecordRules {

    /** 忽略 <30 秒的误触会话。 */
    public static final long MIN_SESSION_MS = 30_000L;
    /** 同一游戏在此时间内回到前台：沿用上一段起点合并计时（不计新的启动）。 */
    /** 切到后台（微信、桌面）后再回来的合并窗口：2 分钟内视为同一段，不重新计时。 */
    /** 游戏更新、系统重启进程后再回来仍算同一段：10 分钟。 */
    public static final long MERGE_GAP_MS = 600_000L;
    /** Activity 切换的等待窗口：超过后才真正收尾。 */
    /** 短暂失焦（系统弹窗、下拉通知）先不结束本局，等待回前台。 */
    public static final long PAUSE_GRACE_MS = 20_000L;

    private RecordRules() {
    }
}
