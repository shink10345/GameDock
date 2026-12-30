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
import com.dsh.gamedock.core.ErrorLog;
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

    /** 暂停时长（分钟）由设置决定。 */
    private static long pauseMillis() {
        return Prefs.get().pauseMinutes() * 60_000L;
    }

    private static final int NOTIFICATION_ID = 7101;
    /** 正在游玩时 1 秒轮询一次，保证退出确认与实时通知及时。 */
    private static final long POLL_ACTIVE = 1000L;
    /** 亮屏空闲时放宽到 3 秒；UsageEvents 带原始时间戳，放宽不影响计时精度。 */
    private static final long POLL_IDLE = 3000L;
    /** 熄屏后记录本就不计时，放宽到 15 秒；亮屏广播会立刻唤醒轮询。 */
    private static final long POLL_SCREEN_OFF = 15_000L;
    /** 暂停期间不计时，15 秒检查一次是否到期即可。 */
    private static final long POLL_PAUSED = 15_000L;

    private static volatile boolean running;

    private HandlerThread thread;
    private Handler worker;
    private UsageStatsManager usm;
    private Db db;
    private Recorder recorder;
    private TrackingEngine engine;
    private long lastPoll;
    private long lastNotify;
    private String lastNotificationKey;
    private long lastNamesAt;
    private long lastAccessCheck;
    private boolean accessOk;
    private long lastGamesAt;
    private long lastUpdateCheck;
    private volatile boolean screenOn = true;
    /** 通知当前是否作为前台通知显示。 */
    private volatile boolean foregroundShown = true;
    /** 最近一次"正在游玩"的时刻：失焦后先保留通知一段时间，避免小窗/更新瞬间就消失。 */
    private long lastPlayingAt;
    private final Map<String, String> names = new HashMap<>();

    // 复用不变的 PendingIntent 与图标，避免游玩中每秒重建触发多余 Binder IPC。
    private PendingIntent piContent;
    private PendingIntent piStop;
    private PendingIntent piPause;
    private PendingIntent piResume;
    private PendingIntent piDetail;
    private String piDetailPkg;
    private Icon iconPlay;
    private Icon iconPause;
    private Icon iconClose;
    private Icon iconInfo;

    public static boolean isRunning() {
        return running;
    }

    private final Runnable poller = new Runnable() {
        @Override
        public void run() {
            poll();
            if (worker != null) worker.postDelayed(this, nextPollDelay());
        }
    };

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || intent.getAction() == null) return;
            final String action = intent.getAction();
            final long now = System.currentTimeMillis();
            final Handler h = worker;
            if (h == null) return;
            h.post(() -> {
                switch (action) {
                    case Intent.ACTION_SCREEN_OFF:
                        screenOn = false;
                        if (engine != null) engine.screenOff(now);
                        refreshForegroundState(now);
                        break;
                    case Intent.ACTION_SCREEN_ON:
                        screenOn = true;
                        if (engine != null) engine.screenOn(now);
                        h.removeCallbacks(poller);
                        h.post(poller);
                        break;
                    case Intent.ACTION_USER_PRESENT:
                        if (engine != null) engine.userPresent(now);
                        h.removeCallbacks(poller);
                        h.post(poller);
                        break;
                    default:
                        break;
                }
            });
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

    private void initPendingIntents() {
        piContent = PendingIntent.getActivity(
                this, 0,
                new Intent(this, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        piStop = PendingIntent.getService(
                this, 1,
                new Intent(this, GameWatchService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        piPause = PendingIntent.getService(
                this, 2,
                new Intent(this, GameWatchService.class).setAction(ACTION_PAUSE),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        piResume = PendingIntent.getService(
                this, 3,
                new Intent(this, GameWatchService.class).setAction(ACTION_RESUME),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        iconPlay = Icon.createWithResource(this, R.drawable.ic_play_arrow);
        iconPause = Icon.createWithResource(this, R.drawable.ic_pause);
        iconClose = Icon.createWithResource(this, R.drawable.ic_close);
        iconInfo = Icon.createWithResource(this, R.drawable.ic_info);
    }

    private PendingIntent detailPendingIntent(String pkg) {
        if (piDetail != null && (pkg == null ? piDetailPkg == null : pkg.equals(piDetailPkg))) {
            return piDetail;
        }
        piDetailPkg = pkg;
        Intent detailIntent = pkg != null
                ? new Intent(this, DetailActivity.class)
                        .putExtra(DetailActivity.EXTRA_PKG, pkg)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                : new Intent(this, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        piDetail = PendingIntent.getActivity(this, 4, detailIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return piDetail;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;
        initPendingIntents();
        // 先满足 startForegroundService 的 5 秒契约，再把所有 DB/UsageStats 初始化放到后台线程。
        try {
            startAsForeground(buildNotification(System.currentTimeMillis(), true));
            foregroundShown = true;
        } catch (Throwable t) {
            running = false;
            stopSelf();
            return;
        }
        db = Db.get(this);
        usm = getSystemService(UsageStatsManager.class);
        recorder = new Recorder(this);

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

        worker.post(() -> {
            refreshNames(true);
            engine = new TrackingEngine(LibraryRepository.get(this).trackablePackages(), recorder);
            engine.setOwnerPackage(getPackageName());
            // 进程探测：只有在失焦宽限到期时才调用，用来兜住「杀进程没发 STOPPED」。
            engine.setProbe(pkg -> {
                int imp = ProcBridge.importanceOf(this, pkg);
                if (imp == ProcBridge.PROC_UNKNOWN) return -2;
                if (imp == ProcBridge.PROC_GONE) return -1;
                if (imp == 0) return 0;
                return imp <= android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
                        ? 1 : 0;
            });
            long now = System.currentTimeMillis();
            primeState(now);
            lastPoll = now - 5000L;
            poller.run();
        });
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // startForegroundService() 的契约：onStartCommand 返回前必须在 5 秒内调用 startForeground()。
        if (!foregroundShown) {
            long now0 = System.currentTimeMillis();
            try {
                startAsForeground(buildNotification(now0, true));
                foregroundShown = true;
            } catch (Throwable ignored) {
            }
        }
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_STOP.equals(action)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        final Handler h = worker;
        if (ACTION_PAUSE.equals(action)) {
            long now = System.currentTimeMillis();
            Prefs.get().setPauseUntil(now + pauseMillis());
            if (h != null) {
                h.post(() -> {
                    if (engine != null) engine.finish(now);
                    lastPoll = now;
                    lastNotify = 0;
                    lastNotificationKey = null;
                    refreshForegroundState(now);
                });
            }
            return START_STICKY;
        }
        if (ACTION_RESUME.equals(action)) {
            long now = System.currentTimeMillis();
            Prefs.get().setPauseUntil(0L);
            if (h != null) {
                h.post(() -> {
                    lastPoll = now;
                    lastNotify = 0;
                    lastNotificationKey = null;
                    primeState(now);
                    refreshForegroundState(now);
                    h.removeCallbacks(poller);
                    h.post(poller);
                });
            }
            return START_STICKY;
        }
        if (ACTION_REFRESH.equals(action)) {
            if (h != null) {
                h.post(() -> {
                    refreshGames(true);
                    refreshNames(true);
                    lastNotificationKey = null;
                    refreshForegroundState(System.currentTimeMillis());
                });
            }
            return START_STICKY;
        }
        if (!UsageAccess.has(this)) {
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

    private long nextPollDelay() {
        long now = System.currentTimeMillis();
        long pauseUntil = Prefs.get().pauseUntil();
        if (pauseUntil > now) {
            return Math.max(250L, Math.min(POLL_PAUSED, pauseUntil - now + 250L));
        }
        if (!screenOn) return POLL_SCREEN_OFF;
        boolean active = (engine != null && engine.hasActive())
                || (recorder != null && recorder.activePackage() != null);
        return active ? POLL_ACTIVE : POLL_IDLE;
    }

    private void poll() {
        long now = System.currentTimeMillis();
        if (!hasAccess()) {
            stopSelf();
            return;
        }
        if (engine == null) return;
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
            if (com.dsh.gamedock.core.Features.UPDATES && now - lastUpdateCheck > 10 * 60_000L) {
                lastUpdateCheck = now;
                UpdateCenter.checkInstalled(this);
            }
            UsageEvents events = usm.queryEvents(Math.max(lastPoll - 1500L, now - 24 * 3600_000L), now);
            engine.feed(events);
            engine.sync(now);
            recorder.heartbeat(now);
            lastPoll = now;
        } catch (Throwable t) {
            // 个别 ROM 的 UsageStats 会抛异常，不让服务崩溃，但要留痕。
            ErrorLog.record("GameWatchService.poll", t);
        }
        refreshNames(false);
        refreshForegroundState(now);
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
        screenOn = screen;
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
        String key = notificationKey(now);
        if (!force && key.equals(lastNotificationKey)) return;
        if (force && key.equals(lastNotificationKey)
                && now - lastNotify < 60_000L) return;
        lastNotify = now;
        lastNotificationKey = key;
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

    /** 通知可见内容指纹：内容没变就不重复 notify，避免空闲时每秒重建通知。 */
    private String notificationKey(long now) {
        long pauseUntil = Prefs.get().pauseUntil();
        if (pauseUntil > now) {
            long leftMinutes = (pauseUntil - now + 59_999L) / 60_000L;
            return "paused:" + leftMinutes + ":" + Prefs.get().pauseMinutes();
        }
        String pkg = recorder != null ? recorder.activePackage() : null;
        if (pkg == null) return "idle:" + Prefs.get().pauseMinutes();
        long start = recorder.activeStart();
        boolean live = Prefs.get().liveNotification();
        long tick = live ? Math.max(0L, now - start) / 1000L : 0L;
        String name = names.get(pkg);
        return "playing:" + pkg + ":" + start + ":" + live + ":" + tick + ":"
                + (name == null ? "" : name) + ":" + Prefs.get().pauseMinutes();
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

        int minutes = Prefs.get().pauseMinutes();
        String pauseLabel = minutes == 60 ? "暂停 1 小时" : "暂停 " + minutes + " 分钟";
        Notification.Action pauseAction = paused
                ? new Notification.Action.Builder(iconPlay, "继续记录", piResume).build()
                : new Notification.Action.Builder(iconPause, pauseLabel, piPause).build();
        Notification.Action stopAction = new Notification.Action.Builder(
                iconClose, "结束记录", piStop).build();
        Notification.Action detailAction = new Notification.Action.Builder(
                iconInfo, "打开详情", detailPendingIntent(pkg)).build();

        Notification.Builder b = new Notification.Builder(this, App.TRACKING_CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_gamedock)
                .setColor(Theme.get(this).primary)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(piContent)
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
        running = false;
        try {
            unregisterReceiver(screenReceiver);
        } catch (Throwable ignored) {
        }
        final Handler h = worker;
        if (h != null) {
            h.removeCallbacks(poller);
            final java.util.concurrent.CountDownLatch done =
                    new java.util.concurrent.CountDownLatch(1);
            long now = System.currentTimeMillis();
            boolean posted = h.post(() -> {
                try {
                    if (engine != null) {
                        engine.finish(now);
                        if (recorder != null) recorder.heartbeat(now);
                    }
                } finally {
                    done.countDown();
                }
            });
            if (posted) {
                try {
                    //noinspection ResultOfMethodCallIgnored
                    done.await(500L, java.util.concurrent.TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            h.removeCallbacksAndMessages(null);
        }
        if (thread != null) thread.quitSafely();
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
