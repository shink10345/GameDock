package com.dsh.gamedock;

import android.app.Application;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.os.Build;

import com.dsh.gamedock.data.Db;
import com.dsh.gamedock.data.Prefs;
import com.dsh.gamedock.track.AutoBackup;
import com.dsh.gamedock.track.GameWatchService;
import com.dsh.gamedock.track.UpdateCenter;

/**
 * 应用入口。只做三件事：初始化配置、数据库、通知渠道。
 * 业务逻辑分别放在 data / scan / track / ui 中，保证每一层都可以独立修改。
 */
public final class App extends Application {

    public static final String TRACKING_CHANNEL = "game_tracking";

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            // 异常留痕最先就绪：落盘到私有目录 + 崩溃捕获，
            // 后面任何初始化崩了也能在诊断页留下证据。
            com.dsh.gamedock.core.ErrorLog.init(
                    new java.io.File(getFilesDir(), "errorlog.tsv"));
            com.dsh.gamedock.core.ErrorLog.installCrashHandler();
        } catch (Throwable ignored) {
        }
        Prefs.init(this);
        Db.init(this);
        createNotificationChannel();
        UpdateCenter.createChannel(this);
        com.dsh.gamedock.track.NewsNotifier.createChannel(this);
        com.dsh.gamedock.track.DiaryReminder.createChannel(this);
        com.dsh.gamedock.track.NewsScheduler.ensure(this);
        AutoBackup.schedule(this);
        try {
            com.dsh.gamedock.widget.WatchdogJobService.ensureScheduled(this);
        } catch (Throwable ignored) {
        }
        // 启动期耗时初始化放到后台，避免阻塞主线程；仅在开启 Root 增强时探测 su，不打扰普通用户。
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            try {
                com.dsh.gamedock.track.DiaryReminder.reschedulePending(app);
            } catch (Throwable ignored) {
            }
            if (Prefs.get().rootEnhance()) {
                try {
                    com.dsh.gamedock.core.RootBridge.available();
                } catch (Throwable ignored) {
                }
            }
        }, "app-init").start();
        // 记录服务如果已开启，会在 MainActivity 获得前台时再次确认启动，
        // 避免在 Application 中触发后台启动前台服务的限制。
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            com.dsh.gamedock.util.ShotThumbs.clear();
            com.dsh.gamedock.util.NewsImages.clearMemory();
        }
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            com.dsh.gamedock.util.AppIcons.clear();
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        com.dsh.gamedock.util.ShotThumbs.clear();
        com.dsh.gamedock.util.NewsImages.clearMemory();
        com.dsh.gamedock.util.AppIcons.clear();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel channel = new NotificationChannel(
                TRACKING_CHANNEL,
                getString(R.string.channel_tracking),
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(getString(R.string.channel_tracking_desc));
        channel.setShowBadge(false);
        channel.setSound(null, null);
        nm.createNotificationChannel(channel);
    }

    /** 便捷入口：确保记录服务按用户设置运行。 */
    public static void ensureTrackingService(android.content.Context context) {
        if (Prefs.get().autoTrack()) {
            GameWatchService.start(context);
        }
    }
}
