package com.dsh.gamedock.track;

import android.app.usage.UsageEvents;

import com.dsh.gamedock.core.RecordRules;

import java.util.Set;

/**
 * 使用事件 → 真实游玩区间。
 *
 * <p>只有同时满足以下条件才计时：</p>
 * <ul>
 *   <li>游戏 Activity 处于前台（Activity RESUME 且没有被别的应用接替）</li>
 *   <li>屏幕点亮（SCREEN_INTERACTIVE）</li>
 *   <li>没有锁屏（KEYGUARD_HIDDEN）</li>
 * </ul>
 *
 * <p>另外做了 Activity 切换容错：游戏自己的 SplashActivity → MainActivity
 * 不会把一段游玩切成两段；短暂切出（&lt; 2.5 秒）也不会。规则常量见
 * {@link com.dsh.gamedock.core.RecordRules}：&lt; 30 秒的误触会话丢弃，
 * 5 秒内回到同一游戏合并为同一段（游戏内启动器不切段）。</p>
 */
public final class TrackingEngine {

    private final java.util.function.LongSupplier minSessionMs;

    private long minSessionMs() {
        return minSessionMs.getAsLong();
    }

    private static final long MERGE_GAP = RecordRules.MERGE_GAP_MS;
    private static final long PAUSE_GRACE = RecordRules.PAUSE_GRACE_MS;

    /** 进程状态探测：用来兜住「杀进程时没收到 STOPPED」的情况。 */
    public interface Probe {
        /** 1=前台/可见，0=在跑但不可见，-1=进程不存在，-2=通道不可用。 */
        int state(String pkg);
    }

    public interface Listener {
        void onSessionStart(String pkg, long start);

        void onSessionEnd(String pkg, long start, long end);

        void onSessionDiscard(String pkg, long start);

        void onLaunch(String pkg, long ts);
    }

    private final Set<String> games;
    private final Listener listener;

    private String foreground;
    private String active;
    private long activeStart;
    private long pendingPauseAt;
    private boolean screenOn = true;
    private boolean locked;
    private String lastEndedPkg;
    private long lastEndedAt;
    private long lastEndedStart;
    private long lastEventAt;
    private long screenStateAt;
    private long lockStateAt;
    private Probe probe;
    /** 收到 STOPPED 的时刻：稍等 1.5s，确认同包没有紧跟着 RESUME 再收尾。 */
    private long pendingStopAt;
    /** 上一次结束是「真的走了」（STOPPED / 划掉 / 杀进程），再启动应当开新段，不合并。 */
    private boolean hardExit;
    /**
     * 最近处理过的事件指纹（10 秒滑动窗口）：poll() 回看 1.5s 捕获晚到事件时，
     * 已处理过的事件不能重复回放（否则会冲掉 pendingStopAt 或把刚点亮的屏幕又置灭）。
     */
    private static final long DEDUPE_WINDOW_MS = 10_000L;
    private static final int DEDUPE_MAX = 256;
    private final java.util.ArrayDeque<EventKey> recentOrder = new java.util.ArrayDeque<>();
    private final java.util.HashSet<EventKey> recentSet = new java.util.HashSet<>();

    private static final class EventKey {
        final long ts;
        final int type;
        final String pkg;

        EventKey(long ts, int type, String pkg) {
            this.ts = ts;
            this.type = type;
            this.pkg = pkg == null ? "" : pkg;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof EventKey)) return false;
            EventKey k = (EventKey) o;
            return ts == k.ts && type == k.type && pkg.equals(k.pkg);
        }

        @Override
        public int hashCode() {
            int h = Long.hashCode(ts);
            h = h * 31 + type;
            return h * 31 + pkg.hashCode();
        }
    }

    /**
     * 当前处于 RESUMED 的包集合。
     *
     * <p>Android 支持多 resume：分屏/小窗/画中画里游戏仍然是 RESUMED，只是上面又盖了别的东西。
     * 用集合判断「游戏是否还活着」，而不是「最后谁 resume 了」——后者会把悬浮窗、系统弹窗
     * 当成「游戏被切走」，导致小窗盖在游戏上就停表。</p>
     */
    private final java.util.LinkedHashSet<String> resumed = new java.util.LinkedHashSet<>();

    public TrackingEngine(Set<String> games, Listener listener) {
        this(games, listener, () -> com.dsh.gamedock.data.Prefs.get().ignoreMs());
    }

    /** 测试/回填可注入最小会话时长，避免依赖全局偏好。 */
    public TrackingEngine(Set<String> games, Listener listener,
                          java.util.function.LongSupplier minSessionMs) {
        this.games = games;
        this.listener = listener;
        this.minSessionMs = minSessionMs;
    }

    /** 可选：由服务注入系统级进程探测（需要 LSPosed 模块）。 */
    public void setProbe(Probe probe) {
        this.probe = probe;
    }

    public void setGames(Set<String> games) {
        this.games.clear();
        this.games.addAll(games);
        // 正在游玩的游戏被移出可跟踪集合（隐藏 / 不记录 / 卸载）时立刻收尾。
        if (active != null && !this.games.contains(active)) {
            closeAt(System.currentTimeMillis());
        }
        // 手动加入/新扫描到的游戏如果已经在前台，立即从当前时刻开始记录。
        if (active == null && screenOn && !locked && foreground != null
                && this.games.contains(foreground)) {
            start(foreground, System.currentTimeMillis(), false);
        }
    }

    public boolean hasActive() {
        return active != null;
    }

    public String activePackage() {
        return active;
    }

    public long activeStart() {
        return activeStart;
    }

    public void feed(UsageEvents events) {
        if (events == null) return;
        UsageEvents.Event event = new UsageEvents.Event();
        while (events.getNextEvent(event)) {
            handle(event);
        }
    }

    public void handle(UsageEvents.Event event) {
        handleEvent(event.getEventType(), event.getPackageName(), event.getTimeStamp());
    }

    private boolean isDuplicate(int type, String pkg, long ts) {
        EventKey key = new EventKey(ts, type, pkg);
        if (!recentSet.add(key)) return true;
        recentOrder.addLast(key);
        long cutoff = Math.max(lastEventAt, ts) - DEDUPE_WINDOW_MS;
        while (recentOrder.size() > DEDUPE_MAX
                || (!recentOrder.isEmpty() && recentOrder.peekFirst().ts < cutoff)) {
            EventKey old = recentOrder.removeFirst();
            recentSet.remove(old);
        }
        return false;
    }

    private void flushPendingStop(long now) {
        if (pendingStopAt > 0 && now - pendingStopAt > 1500L) {
            String pkg = active;
            if (pkg == null || !resumed.contains(pkg)) {
                closeAt(pendingStopAt);
                hardExit = true;
            }
            pendingStopAt = 0;
        }
    }

    /** 事件入口（与 UsageEvents 解耦，便于自动化测试直接喂事件序列）。 */
    public void handleEvent(int type, String pkg, long ts) {
        if (isDuplicate(type, pkg, ts)) return;
        if (ts > lastEventAt) lastEventAt = ts;
        // 历史回填或一批跨度超过 1.5s 的事件流中，先把已到期的 STOPPED 收尾，
        // 避免前一款游戏的 active 一直挂着把下一款游戏吞掉。
        flushPendingStop(ts);
        switch (type) {
            case UsageEvents.Event.SCREEN_NON_INTERACTIVE:
                if (ts < screenStateAt) break;
                screenStateAt = ts;
                screenOn = false;
                closeAt(ts);
                break;
            case UsageEvents.Event.SCREEN_INTERACTIVE:
                if (ts < screenStateAt) break;
                screenStateAt = ts;
                screenOn = true;
                if (active == null && foreground != null && !locked && games.contains(foreground)) {
                    start(foreground, ts, false);
                }
                break;
            case UsageEvents.Event.KEYGUARD_SHOWN:
                if (ts < lockStateAt) break;
                lockStateAt = ts;
                locked = true;
                // 锁屏时先把本段记到锁屏时刻，但保留 lastEnded* 让解锁回来能合并（MERGE_GAP=10 分钟）。
                closeAt(ts);
                break;
            case UsageEvents.Event.KEYGUARD_HIDDEN:
                if (ts < lockStateAt) break;
                lockStateAt = ts;
                locked = false;
                if (active == null && foreground != null && screenOn && games.contains(foreground)) {
                    start(foreground, ts, false);
                }
                break;
            case UsageEvents.Event.ACTIVITY_RESUMED:
                if (active != null && pkg != null && pkg.equals(active)
                        && pendingStopAt > 0 && ts < pendingStopAt) {
                    break;
                }
                if (pkg != null) resumed.add(pkg);
                onResume(pkg, ts);
                break;
            case UsageEvents.Event.ACTIVITY_PAUSED:
                // 只是失焦：小窗/悬浮层盖上来、弹窗都会 PAUSED，游戏还看得见，继续计时。
                if (pkg != null) resumed.remove(pkg);
                onPause(pkg, ts, false);
                break;
            case UsageEvents.Event.ACTIVITY_STOPPED:
                if (pkg != null) resumed.remove(pkg);
                onPause(pkg, ts, true);
                break;
            case UsageEvents.Event.DEVICE_SHUTDOWN:
                screenStateAt = Math.max(screenStateAt, ts);
                screenOn = false;
                closeAt(ts);
                break;
            default:
                break;
        }
    }

    /** 本应用包名：它自身出现在前台（小窗/分屏）时不能打断游戏的计时。 */
    private String ownerPackage;

    public void setOwnerPackage(String pkg) {
        this.ownerPackage = pkg;
    }

    private void onResume(String pkg, long ts) {
        if (pkg == null || pkg.isEmpty()) return;
        foreground = pkg;

        if (ownerPackage != null && pkg.equals(ownerPackage)) {
            // 自家小窗/分屏盖在游戏上：取消待关闭，继续计时。
            pendingPauseAt = 0;
            return;
        }
        if (active != null && pkg.equals(active)) {
            // 同一应用内部换 Activity / 从浮窗回来：取消待关闭，继续同一段。
            pendingPauseAt = 0;
            pendingStopAt = 0;
            return;
        }
        if (!games.contains(pkg)) {
            // 别的应用（含悬浮窗、系统面板、桌面）出现在游戏上方：
            // 只要游戏自己还处于 RESUMED（多 resume），计时不该被打断。
            // 真正切走时游戏会收到 PAUSED/STOPPED，由 onPause 走宽限收尾。
            return;
        }
        if (!screenOn || locked) return;

        boolean merge = !hardExit && pkg.equals(lastEndedPkg) && ts - lastEndedAt <= MERGE_GAP;
        if (active == null) {
            if (merge) {
                start(pkg, lastEndedStart, false);
                lastEndedPkg = null;
            } else {
                start(pkg, ts, true);
            }
            return;
        }
        // 已经有一段在计时，另一个游戏又 resume（分屏/小窗）：保持当前段，不来回切。
    }

    /**
     * @param stopped true  = ACTIVITY_STOPPED（整包离开前台）：记下时刻，1.5s 后确认没有同包
     *                      RESUME 再收尾，并标记「真实退出」——再启动要开新的一段，不能合并。
     *                false = ACTIVITY_PAUSED（仅失焦）：不收尾。小窗/悬浮层盖在游戏上时
     *                      系统也只发 PAUSED，若按它收尾，小窗一出现就停表；真正切走会有 STOPPED。
     */
    private void onPause(String pkg, long ts, boolean stopped) {
        if (active == null || pkg == null || !pkg.equals(active)) return;
        if (stopped) {
            // 先记下来，1.5s 后确认没有同包 RESUME 再收尾：
            // 游戏内换 Activity 时 STOPPED / RESUMED 的先后顺序不固定，立即收尾会把一局拆成两段。
            if (!resumed.contains(pkg)) pendingStopAt = ts;
            return;
        }
        if (!screenOn || locked) {
            closeAt(ts);
            hardExit = true;
            return;
        }
        if (probe != null) {
            // 有进程探测：先按失焦进宽限，到期问一次「是否还可见」再决定，避免小窗误停表。
            pendingPauseAt = ts;
        }
        // 没有探测时不做任何事：系统在「游戏上方盖了小窗」时也只发 PAUSED，
        // 这里若按失焦立即收尾，小窗一出现就停表；真正切走会有 STOPPED。
    }

    private void start(String pkg, long ts, boolean launch) {
        hardExit = false;
        active = pkg;
        activeStart = ts;
        pendingPauseAt = 0;
        pendingStopAt = 0;
        listener.onSessionStart(pkg, ts);
        if (launch) listener.onLaunch(pkg, ts);
    }

    /**
     * 服务重启后恢复当前状态。foreground 为 null 时只恢复屏幕/锁屏状态。
     * 已经开始游玩的游戏从当前时刻继续计时，不重复计启动次数。
     */
    public void prime(String pkg, boolean screen, boolean lockState, long now) {
        screenStateAt = Math.max(screenStateAt, now);
        lockStateAt = Math.max(lockStateAt, now);
        screenOn = screen;
        locked = lockState;
        if (pkg != null) {
            foreground = pkg;
            // 重启后没有历史 RESUMED 事件，这里补登记，否则 sync() 会把它当成「已离开」而收尾。
            if (games.contains(pkg)) resumed.add(pkg);
        }
        if (active == null && foreground != null && screenOn && !locked
                && games.contains(foreground)) {
            start(foreground, now, false);
        }
    }

    /** 屏幕关闭（来自系统广播，比 UsageEvents 更及时）。 */
    public void screenOff(long now) {
        screenStateAt = Math.max(screenStateAt, now);
        screenOn = false;
        closeAt(now);
    }

    /** 屏幕点亮 / 解锁。锁屏仍由 KEYGUARD 事件负责。 */
    public void screenOn(long now) {
        screenStateAt = Math.max(screenStateAt, now);
        screenOn = true;
        if (active == null && foreground != null && !locked && games.contains(foreground)) {
            start(foreground, now, false);
        }
    }

    /** 解锁完成（ACTION_USER_PRESENT），部分 ROM 不发 KEYGUARD_HIDDEN，用它兜底。 */
    public void userPresent(long now) {
        screenStateAt = Math.max(screenStateAt, now);
        lockStateAt = Math.max(lockStateAt, now);
        screenOn = true;
        locked = false;
        if (active == null && foreground != null && games.contains(foreground)) {
            start(foreground, now, false);
        }
    }

    public void sync(long now) {
        // 失焦宽限到期：有进程探测时用它来判「还在不在」。
        // 小窗/悬浮层盖在游戏上只会 PAUSED，此时进程仍是前台/可见，应当继续计时；
        // 真的切走或被杀，进程会变成服务/缓存或直接消失，这才收尾。
        if (pendingPauseAt > 0 && now - pendingPauseAt > PAUSE_GRACE && active != null) {
            if (probe == null) {
                closeAt(pendingPauseAt);
            } else {
                int st = probe.state(active);
                if (st == 1) {
                    pendingPauseAt = 0;          // 仍然可见：继续计
                } else if (st == -2) {
                    pendingPauseAt = 0;          // 通道不可用：交回给事件（STOPPED）判断
                } else {
                    closeAt(pendingPauseAt);
                    hardExit = st == -1;         // 进程都没了 = 真实退出
                }
            }
        }
        // 收尾只由 STOPPED / 息屏 / 锁屏驱动；PAUSED 可能是小窗盖上来，不能凭它收尾。
        flushPendingStop(now);
    }

    /** 历史回填结束时，把仍在进行的那一段截止到窗口末尾；已待收尾的按 STOPPED 时刻收。 */
    public void finish(long now) {
        flushPendingStop(now);
        closeAt(now);
    }

    private void closeAt(long ts) {
        if (active == null) return;
        long end = Math.max(ts, activeStart);
        long duration = end - activeStart;
        String pkg = active;
        long start = activeStart;
        active = null;
        activeStart = 0;
        pendingPauseAt = 0;
        pendingStopAt = 0;
        lastEndedPkg = pkg;
        lastEndedAt = end;
        lastEndedStart = start;
        if (duration >= minSessionMs()) {
            listener.onSessionEnd(pkg, start, end);
        } else {
            listener.onSessionDiscard(pkg, start);
        }
    }
}
