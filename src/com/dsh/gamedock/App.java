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
        try {
            // root 探测放到后台线程，避免主线程执行 su 造成卡顿/ANR。
            new Thread(() -> com.dsh.gamedock.core.RootBridge.available()).start();
            com.dsh.gamedock.widget.WatchdogJobService.ensureScheduled(this);
        } catch (Throwable ignored) {
        }
        Prefs.init(this);
        Db.init(this);
        createNotificationChannel();
        UpdateCenter.createChannel(this);
        com.dsh.gamedock.track.NewsNotifier.createChannel(this);
        com.dsh.gamedock.track.DiaryReminder.createChannel(this);
        com.dsh.gamedock.track.DiaryReminder.reschedulePending(this);
        com.dsh.gamedock.track.NewsScheduler.ensure(this);
        AutoBackup.schedule(this);
        // 记录服务如果已开启，会在 MainActivity 获得前台时再次确认启动，
        // 避免在 Application 中触发后台启动前台服务的限制。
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
