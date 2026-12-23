package com.dsh.gamedock.track;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;

import com.dsh.gamedock.App;
import com.dsh.gamedock.R;
import com.dsh.gamedock.core.ProcBridge;
import com.dsh.gamedock.core.TimeText;
import com.dsh.gamedock.data.Db;
import com.dsh.gamedock.data.LibraryRepository;
import com.dsh.gamedock.data.Prefs;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.ui.DetailActivity;
import com.dsh.gamedock.ui.MainActivity;

import java.util.HashMap;
import java.util.Map;

/**
 * 前台记录服务：周期读取 UsageEvents，交给 TrackingEngine 计算真实区间。
 * 屏幕熄灭后降低轮询频率，点亮时立刻恢复。
 */
public final class GameWatchService extends Service {

    public static final String ACTION_START = "com.dsh.gamedock.action.START";
    public static final String ACTION_STOP = "com.dsh.gamedock.action.STOP";
    public static final String ACTION_REFRESH = "com.dsh.gamedock.action.REFRESH";
    /** 通知栏：暂停 1 小时（暂停期间完全不计时）。 */
    public static final String ACTION_PAUSE = "com.dsh.gamedock.action.PAUSE_1H";
    /** 通知栏：取消暂停，从当前时刻继续计时。 */
    public static final String ACTION_RESUME = "com.dsh.gamedock.action.RESUME";

    /** 日记提醒：本次游玩满 20 分钟才算「值得写一句」，结束后 3 分钟提醒。 */
    private static final long DIARY_MIN_MS = 20L * 60_000L;
    private String diaryPkg;
    private long diaryStart;
    private boolean diaryArmed;

    /** 暂停时长（分钟）由设置决定。 */
    private static long pauseMillis() {
        return Prefs.get().pauseMinutes() * 60_000L;
    }

    private static final int NOTIFICATION_ID = 7101;
    /** 亮屏时 1 秒轮询一次（UsageStats 能提供的最小有效粒度），通知同步刷新。 */
    private static final long POLL_SCREEN_ON = 1000L;
    /** 熄屏后记录本就不计时，放宽到 5 秒，省电。 */
    private static final long POLL_SCREEN_OFF = 5000L;
    /** 通知跟轮询同频，避免"通知停在一个时间点上不动"的延迟感。 */
    private static final long NOTIFY_EVERY = 1000L;

    private HandlerThread thread;
    private Handler worker;
    private Handler main;
    private UsageStatsManager usm;
    private Db db;
    private Recorder recorder;
    private TrackingEngine engine;
    private long lastPoll;
    private long lastNotify;
    private long lastNamesAt;
    private long lastAccessCheck;
    private boolean accessOk;
    private long lastGamesAt;
    private long lastUpdateCheck;
    private boolean screenOn = true;
    /** 通知当前是否作为前台通知显示（没有游玩时隐藏）。 */
    private boolean foregroundShown = true;
    /** 最近一次"正在游玩"的时刻：失焦后先保留通知一段时间，避免小窗/更新瞬间就消失。 */
    private long lastPlayingAt;
    private final Map<String, String> names = new HashMap<>();

    private final Runnable poller = new Runnable() {
        @Override
        public void run() {
            poll();
            if (worker != null) {
                worker.postDelayed(this, screenOn ? POLL_SCREEN_ON : POLL_SCREEN_OFF);
            }
        }
    };

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || intent.getAction() == null) return;
            long now = System.currentTimeMillis();
            switch (intent.getAction()) {
                case Intent.ACTION_SCREEN_OFF:
                    screenOn = false;
                    if (engine != null) engine.screenOff(now);
                    refreshForegroundState(now);
                    break;
                case Intent.ACTION_SCREEN_ON:
                    screenOn = true;
                    if (engine != null) engine.screenOn(now);
                    lastPoll = now - 3000L;
                    if (worker != null) {
                        worker.removeCallbacks(poller);
                        worker.post(poller);
                    }
                    break;
                case Intent.ACTION_USER_PRESENT:
                    if (engine != null) engine.userPresent(now);
                    break;
                default:
                    break;
            }
        }
    };

    public static void start(Context context) {
        if (!UsageAccess.has(context)) return;
        Intent intent = new Intent(context, GameWatchService.class).setAction(ACTION_START);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
        } catch (Throwable ignored) {
            // Android 12+ 后台启动限制；应用回到前台时会再次尝试。
        }
    }

    public static void stop(Context context) {
        context.stopService(new Intent(context, GameWatchService.class));
    }

    /** 游戏库变化后立即让记录服务刷新可跟踪包名。 */
    public static void refresh(Context context) {
        if (!Prefs.get().autoTrack() || !UsageAccess.has(context)) return;
        try {
            context.startService(new Intent(context, GameWatchService.class).setAction(ACTION_REFRESH));
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        // 先满足 startForegroundService 的 5 秒契约，再初始化（Db/扫描都可能慢）。
        try {
            startAsForeground(buildNotification(System.currentTimeMillis(), true));
            foregroundShown = true;
        } catch (Throwable ignored) {
            // 初始化后还会再尝试一次。
        }
        db = Db.get(this);
        usm = getSystemService(UsageStatsManager.class);
        main = new Handler(getMainLooper());
        recorder = new Recorder(this);
        refreshNames(true);
        engine = new TrackingEngine(LibraryRepository.get(this).trackablePackages(), recorder);
        engine.setOwnerPackage(getPackageName());
        // 进程探测：只有在「90 秒没有事件」时才会被调用，用来兜住「杀进程没发 STOPPED」。
        engine.setProbe(pkg -> {
            int imp = ProcBridge.importanceOf(this, pkg);
            if (imp == ProcBridge.PROC_UNKNOWN) return -2;
            if (imp == ProcBridge.PROC_GONE) return -1;
            if (imp == 0) return 0;
            return imp <= android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
                    ? 1 : 0;
        });

        thread = new HandlerThread("gamedock-watch");
        thread.start();
        worker = new Handler(thread.getLooper());

        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(screenReceiver, filter);
            }
        } catch (Throwable ignored) {
        }

        try {
            startAsForeground(buildNotification(System.currentTimeMillis(), true));
            foregroundShown = true;
        } catch (Throwable t) {
            stopSelf();
            return;
        }
        long now = System.currentTimeMillis();
        primeState(now);
        lastPoll = now - 5000L;
        worker.post(poller);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // startForegroundService() 的契约：onStartCommand 返回前必须在 5 秒内调用 startForeground()。
        // 空闲时通知是要隐藏的，所以先挂上、立刻再按状态移除，避免 ForegroundServiceDidNotStartInTime。
        if (!foregroundShown) {
            long now0 = System.currentTimeMillis();
            try {
                startAsForeground(buildNotification(now0, true));
                foregroundShown = true;
            } catch (Throwable ignored) {
            }
            refreshForegroundState(now0);
        }
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null && ACTION_PAUSE.equals(intent.getAction())) {
            long now = System.currentTimeMillis();
            Prefs.get().setPauseUntil(now + pauseMillis());
            if (engine != null) engine.finish(now);
            lastPoll = now;
            lastNotify = 0;
            refreshForegroundState(now);
            return START_STICKY;
        }
        if (intent != null && ACTION_RESUME.equals(intent.getAction())) {
            long now = System.currentTimeMillis();
            Prefs.get().setPauseUntil(0L);
            lastPoll = now;
            lastNotify = 0;
            primeState(now);
            refreshForegroundState(now);
            if (worker != null) {
                worker.removeCallbacks(poller);
                worker.post(poller);
            }
            return START_STICKY;
        }
        if (intent != null && ACTION_REFRESH.equals(intent.getAction())) {
            refreshGames(true);
            refreshNames(true);
            refreshForegroundState(System.currentTimeMillis());
            return START_STICKY;
        }
        if (!hasAccess()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    private void startAsForeground(Notification notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private void poll() {
        long now = System.currentTimeMillis();
        if (!hasAccess()) {
            stopSelf();
            return;
        }
        long pauseUntil = Prefs.get().pauseUntil();
        if (pauseUntil > 0) {
            if (now < pauseUntil) {
                // 暂停中：这段时间的事件直接丢弃，不写入任何游玩时长。
                lastPoll = now;
                refreshNames(false);
                refreshForegroundState(now);
                return;
            }
            // 暂停到期：清标记并从当前时刻恢复计时。
            Prefs.get().setPauseUntil(0L);
            lastPoll = now;
            primeState(now);
        }
        try {
            refreshGames(false);
            if (now - lastUpdateCheck > 10 * 60_000L) {
                lastUpdateCheck = now;
                UpdateCenter.checkInstalled(this);
            }
            UsageEvents events = usm.queryEvents(Math.max(lastPoll - 1500L, now - 24 * 3600_000L), now);
            engine.feed(events);
            engine.sync(now);
            diaryReminderTick(now);
            recorder.heartbeat(now);
            lastPoll = now;
        } catch (Throwable ignored) {
            // 个别 ROM 的 UsageStats 会抛异常，不让服务崩溃。
        }
        refreshNames(false);
        refreshForegroundState(now);
    }

    /** 游玩满 20 分钟标记候选；会话结束时安排 3 分钟后的日记提醒。 */
    private void diaryReminderTick(long now) {
        try {
            boolean active = engine != null && engine.hasActive();
            if (!active) {
                flushDiarySession(now);
                return;
            }
            String pkg = engine.activePackage();
            long start = engine.activeStart();
            if (pkg == null || start <= 0) {
                flushDiarySession(now);
                return;
            }
            if (!pkg.equals(diaryPkg) || start != diaryStart) {
                flushDiarySession(now);
                diaryPkg = pkg;
                diaryStart = start;
                diaryArmed = false;
            }
            if (!diaryArmed && now - start >= DIARY_MIN_MS) {
                diaryArmed = true;
            }
        } catch (Throwable ignored) {
        }
    }

    private void flushDiarySession(long now) {
        if (diaryPkg == null) return;
        String pkg = diaryPkg;
        long start = diaryStart;
        boolean armed = diaryArmed;
        diaryPkg = null;
        diaryStart = 0;
        diaryArmed = false;
        if (!armed) return;
        String title = "";
        try {
            com.dsh.gamedock.core.Game game = Db.get(this).gameMap().get(pkg);
            if (game != null) title = game.title;
        } catch (Throwable ignored) {
        }
        DiaryReminderScheduler.schedule(this, pkg, title, start, now);
    }

    /** 服务重启时恢复“当前前台应用/屏幕/锁屏”状态，避免错过已经开始游玩的游戏。 */
    private void primeState(long now) {
        if (Prefs.get().pauseUntil() > now) return;
        String foreground = null;
        boolean screen = true;
        boolean locked = false;
        try {
            UsageEvents events = usm.queryEvents(now - 2 * 3600_000L, now);
            UsageEvents.Event e = new UsageEvents.Event();
            while (events.getNextEvent(e)) {
                int type = e.getEventType();
                if (type == UsageEvents.Event.ACTIVITY_RESUMED) {
                    if (e.getPackageName() != null) foreground = e.getPackageName();
                } else if (type == UsageEvents.Event.SCREEN_NON_INTERACTIVE) {
                    screen = false;
                } else if (type == UsageEvents.Event.SCREEN_INTERACTIVE) {
                    screen = true;
                } else if (type == UsageEvents.Event.KEYGUARD_SHOWN) {
                    locked = true;
                } else if (type == UsageEvents.Event.KEYGUARD_HIDDEN) {
                    locked = false;
                    // 解锁后立刻补一次状态同步，避免错过"锁屏期间已经回到游戏"的情况。
                    if (engine != null) engine.userPresent(now);
                }
            }
        } catch (Throwable ignored) {
        }
        if (foreground == null) {
            // 长时间未切前台时，用最近使用时间兜底（最多 24 小时）。
            try {
                String best = null;
                long bestTs = 0;
                for (android.app.usage.UsageStats s : usm.queryUsageStats(
                        UsageStatsManager.INTERVAL_DAILY, now - 24 * 3600_000L, now)) {
                    if (s.getLastTimeUsed() > bestTs) {
                        bestTs = s.getLastTimeUsed();
                        best = s.getPackageName();
                    }
                }
                if (best != null && now - bestTs < 3600_000L) foreground = best;
            } catch (Throwable ignored) {
            }
        }
        if (engine != null) engine.prime(foreground, screen, locked, now);
    }

    private void refreshGames(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && now - lastGamesAt < 30_000L) return;
        lastGamesAt = now;
        if (engine != null) {
            engine.setGames(LibraryRepository.get(this).trackablePackages());
        }
    }

    private boolean hasAccess() {
        long now = System.currentTimeMillis();
        if (now - lastAccessCheck < 30_000L) return accessOk;
        lastAccessCheck = now;
        accessOk = UsageAccess.has(this);
        return accessOk;
    }

    private void refreshNames(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && now - lastNamesAt < 60_000L) return;
        lastNamesAt = now;
        names.clear();
        for (com.dsh.gamedock.core.Game g : db.allGames()) {
            names.put(g.pkg, g.title);
        }
    }

    private void updateNotification(long now, boolean force) {
        if (!foregroundShown) return;
        if (!force && now - lastNotify < NOTIFY_EVERY) return;
        lastNotify = now;
        Notification n = buildNotification(now, false);
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(NOTIFICATION_ID, n);
    }

    /**
     * 空闲时也保持前台服务。
     *
     * <p>原实现在没有活跃游戏 5 分钟后 {@code stopForeground(REMOVE)}，服务降级成后台服务，
     * 随后被系统回收——用户从桌面/别的应用切回游戏时没人在采集事件，直到再次打开游迹
     * 才恢复（表现为“必须走一遍软件才会开始计时”）。既然自动记录依赖持续轮询，
     * 这里就不降级：通知文案改成“已就绪，启动游戏后自动计时”。</p>
     */
    /** 自家应用（小窗/分屏覆盖在游戏上）不应中断正在计时的游戏。 */
    private boolean isOwnPackage(String pkg) {
        return pkg != null && pkg.equals(getPackageName());
    }

    private void refreshForegroundState(long now) {
        boolean playing = recorder != null && recorder.activePackage() != null;
        if (playing) lastPlayingAt = now;
        // 锁屏 / 小窗 / 系统弹窗 / 游戏更新都会短暂失焦。这段时间保持前台状态，
        // 服务不被降级成后台服务（否则会被系统回收，解锁回来就"记录中断"）。
        boolean recentlyPlaying = lastPlayingAt > 0 && now - lastPlayingAt < 5 * 60_000L;
        if (playing) {
            if (!foregroundShown) {
                try {
                    startAsForeground(buildNotification(now, false));
                    foregroundShown = true;
                    lastNotify = now;
                } catch (Throwable ignored) {
                }
            } else {
                updateNotification(now, false);
            }
        } else if (!foregroundShown) {
            // 空闲也要挂在通知栏：前台服务被降级后会被系统回收，回到游戏就没人计时了。
            try {
                startAsForeground(buildNotification(now, false));
                foregroundShown = true;
                lastNotify = now;
            } catch (Throwable ignored) {
            }
        } else {
            // 已在前台：文案在“已暂停”（刚刚还在玩）与“已就绪”之间切换。
            updateNotification(now, recentlyPlaying);
        }
    }

    /** 通知栏关键文本：本局已记录时长（超过一小时显示 h:mm）。 */
    private String TextClock(long elapsedMs) {
        long totalMinutes = Math.max(0L, elapsedMs) / 60_000L;
        if (totalMinutes < 60L) return totalMinutes + " 分钟";
        long h = totalMinutes / 60L;
        long m = totalMinutes % 60L;
        return m == 0L ? h + " 小时" : h + " 小时 " + m + " 分";
    }

    private Notification buildNotification(long now, boolean initial) {
        String pkg = recorder != null ? recorder.activePackage() : null;
        long start = recorder != null ? recorder.activeStart() : 0;
        String title;
        String text;
        boolean live = Prefs.get().liveNotification();
        long pauseUntil = Prefs.get().pauseUntil();
        boolean paused = pauseUntil > now;

        if (paused) {
            long left = Math.max(0L, pauseUntil - now);
            title = "已暂停记录";
            text = "约 " + ((left + 59_999L) / 60_000L) + " 分钟后自动恢复 · 暂停期间不计时";
        } else if (pkg != null && live) {
            String name = names.get(pkg);
            if (name == null || name.isEmpty()) name = pkg;
            title = "正在记录 · " + name;
            text = TimeText.clock(now - start) + " · 仅统计点亮屏幕的前台时间"; // lint-allow: clock 通知栏需逐秒跳动，实时计时用 h:mm:ss
        } else if (pkg != null) {
            title = getString(R.string.notification_title);
            text = "游戏运行中，已开启静默记录";
        } else {
            title = getString(R.string.notification_title);
            text = initial ? "正在准备记录" : "已就绪，启动游戏后自动计时";
        }

        PendingIntent content = PendingIntent.getActivity(
                this, 0,
                new Intent(this, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(
                this, 1,
                new Intent(this, GameWatchService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent pause = PendingIntent.getService(
                this, 2,
                new Intent(this, GameWatchService.class).setAction(ACTION_PAUSE),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent resume = PendingIntent.getService(
                this, 3,
                new Intent(this, GameWatchService.class).setAction(ACTION_RESUME),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent detailIntent = pkg != null
                ? new Intent(this, DetailActivity.class)
                        .putExtra(DetailActivity.EXTRA_PKG, pkg)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                : new Intent(this, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent detail = PendingIntent.getActivity(this, 4, detailIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        int minutes = Prefs.get().pauseMinutes();
        String pauseLabel = minutes == 60 ? "暂停 1 小时" : "暂停 " + minutes + " 分钟";
        Notification.Action pauseAction = paused
                ? new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_play_arrow), "继续记录", resume).build()
                : new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_pause), pauseLabel, pause).build();
        Notification.Action stopAction = new Notification.Action.Builder(
                Icon.createWithResource(this, R.drawable.ic_close), "结束记录", stop).build();
        Notification.Action detailAction = new Notification.Action.Builder(
                Icon.createWithResource(this, R.drawable.ic_info), "打开详情", detail).build();

        Notification.Builder b = new Notification.Builder(this, App.TRACKING_CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_gamedock)
                .setColor(Theme.get(this).primary)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(content)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .addAction(pauseAction)
                .addAction(stopAction)
                .addAction(detailAction);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }
        return b.build();
    }

    @Override
    public void onDestroy() {
        try {
            flushDiarySession(System.currentTimeMillis());
        } catch (Throwable ignored) {
        }
        try {
            unregisterReceiver(screenReceiver);
        } catch (Throwable ignored) {
        }
        if (engine != null) {
            long now = System.currentTimeMillis();
            engine.finish(now);
            if (recorder != null) recorder.heartbeat(now);
        }
        if (worker != null) worker.removeCallbacksAndMessages(null);
        if (thread != null) thread.quitSafely();
        stopForeground(true);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
