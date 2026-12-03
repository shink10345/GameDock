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

    private long minSessionMs() {
        return com.dsh.gamedock.data.Prefs.get().ignoreMs();
    }

    private static final long MERGE_GAP = RecordRules.MERGE_GAP_MS;
    private static final long PAUSE_GRACE = RecordRules.PAUSE_GRACE_MS;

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
    /**
     * 当前处于 RESUMED 的包集合。
     *
     * <p>Android 支持多 resume：分屏/小窗/画中画里游戏仍然是 RESUMED，只是上面又盖了别的东西。
     * 用集合判断「游戏是否还活着」，而不是「最后谁 resume 了」——后者会把悬浮窗、系统弹窗
     * 当成「游戏被切走」，导致小窗盖在游戏上就停表。</p>
     */
    private final java.util.LinkedHashSet<String> resumed = new java.util.LinkedHashSet<>();

    public TrackingEngine(Set<String> games, Listener listener) {
        this.games = games;
        this.listener = listener;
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
        long ts = event.getTimeStamp();
        int type = event.getEventType();
        String pkg = event.getPackageName();
        if (ts > lastEventAt) lastEventAt = ts;
        switch (type) {
            case UsageEvents.Event.SCREEN_NON_INTERACTIVE:
                screenOn = false;
                closeAt(ts);
                break;
            case UsageEvents.Event.SCREEN_INTERACTIVE:
                screenOn = true;
                if (active == null && foreground != null && !locked && games.contains(foreground)) {
                    start(foreground, ts, false);
                }
                break;
            case UsageEvents.Event.KEYGUARD_SHOWN:
                locked = true;
                // 锁屏时先把本段记到锁屏时刻，但保留 lastEnded* 让解锁回来能合并（MERGE_GAP=10 分钟）。
                closeAt(ts);
                break;
            case UsageEvents.Event.KEYGUARD_HIDDEN:
                locked = false;
                if (active == null && foreground != null && screenOn && games.contains(foreground)) {
                    start(foreground, ts, false);
                }
                break;
            case UsageEvents.Event.ACTIVITY_RESUMED:
                if (pkg != null) resumed.add(pkg);
                onResume(pkg, ts);
                break;
            case UsageEvents.Event.ACTIVITY_PAUSED:
                // PAUSED 只代表失焦：小窗/悬浮层盖上来、弹个对话框都会 PAUSED，
                // 但游戏仍在 RESUMED 集合里、画面上也还看得见，不能因此停表。
                onPause(pkg, ts, false);
                break;
            case UsageEvents.Event.ACTIVITY_STOPPED:
                // STOPPED 才是「真的不在前台了」（被切走、进后台、划掉）。
                if (pkg != null) resumed.remove(pkg);
                onPause(pkg, ts, true);
                break;
            case UsageEvents.Event.DEVICE_SHUTDOWN:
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
            return;
        }
        if (!games.contains(pkg)) {
            // 别的应用（含悬浮窗、系统面板、桌面）出现在游戏上方：
            // 只要游戏自己还处于 RESUMED（多 resume），计时不该被打断。
            // 真正切走时游戏会收到 PAUSED/STOPPED，由 onPause 走宽限收尾。
            return;
        }
        if (!screenOn || locked) return;

        boolean merge = pkg.equals(lastEndedPkg) && ts - lastEndedAt <= MERGE_GAP;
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
     * @param stopped true 表示 ACTIVITY_STOPPED（真的离开前台）；false 表示只是 PAUSED（失焦）。
     *                小窗/悬浮窗/对话框盖在游戏上只会 PAUSED，此时应当继续计时。
     */
    private void onPause(String pkg, long ts, boolean stopped) {
        if (active == null || pkg == null || !pkg.equals(active)) return;
        if (!stopped) return;
        if (screenOn && !locked) {
            // 先等宽限期（Activity 切换 / 小窗拖拽这类短暂状态），超时再收尾。
            pendingPauseAt = ts;
        } else {
            closeAt(ts);
        }
    }

    private void start(String pkg, long ts, boolean launch) {
        active = pkg;
        activeStart = ts;
        pendingPauseAt = 0;
        listener.onSessionStart(pkg, ts);
        if (launch) listener.onLaunch(pkg, ts);
    }

    /**
     * 服务重启后恢复当前状态。foreground 为 null 时只恢复屏幕/锁屏状态。
     * 已经开始游玩的游戏从当前时刻继续计时，不重复计启动次数。
     */
    public void prime(String pkg, boolean screen, boolean lockState, long now) {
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
        screenOn = false;
        closeAt(now);
    }

    /** 屏幕点亮 / 解锁。锁屏仍由 KEYGUARD 事件负责。 */
    public void screenOn(long now) {
        screenOn = true;
        if (active == null && foreground != null && !locked && games.contains(foreground)) {
            start(foreground, now, false);
        }
    }

    /** 解锁完成（ACTION_USER_PRESENT），部分 ROM 不发 KEYGUARD_HIDDEN，用它兜底。 */
    public void userPresent(long now) {
        screenOn = true;
        locked = false;
        if (active == null && foreground != null && games.contains(foreground)) {
            start(foreground, now, false);
        }
    }

    public void sync(long now) {
        if (active != null && !resumed.contains(active) && pendingPauseAt <= 0) {
            // 兜底：漏了 PAUSED 事件（部分 ROM 小窗切换会丢），从这一刻起算宽限。
            pendingPauseAt = now;
        }
        if (pendingPauseAt > 0 && now - pendingPauseAt > PAUSE_GRACE) {
            closeAt(pendingPauseAt);
        }
    }

    /** 历史回填结束时，把仍在进行的那一段截止到窗口末尾。 */
    public void finish(long now) {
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
