package com.dsh.gamedock.track;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;

import com.dsh.gamedock.R;
import com.dsh.gamedock.core.Game;
import com.dsh.gamedock.core.UpdateEvent;
import com.dsh.gamedock.data.Db;
import com.dsh.gamedock.data.LibraryRepository;
import com.dsh.gamedock.data.Prefs;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.ui.DetailActivity;

/**
 * 更新检测中心。
 *
 * <p>Android 没有公开 API 查询“其他应用在商店里有没有新版本”，因此这里做的是
 * 可验证的本地更新检测：监听系统 PACKAGE_REPLACED、周期比对已安装 versionCode，
 * 发现“已经发生的版本变化”后发通知、写入更新记录并在游戏库提示。详情页提供
 * “在商店检查更新”入口，由用户打开对应商店确认是否有可用更新。</p>
 */
public final class UpdateCenter {

    public static final String CHANNEL = "game_updates";
    private static final String GROUP = "gamedock_updates";
    /** 版本比对要逐包查询 PackageManager，短时间内重复触发没有意义。 */
    private static final long CHECK_THROTTLE = 30_000L;

    private UpdateCenter() {
    }

    public static void createChannel(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL, "游戏更新", NotificationManager.IMPORTANCE_DEFAULT);
        channel.setDescription("检测到已安装游戏版本变化时提醒");
        channel.setShowBadge(true);
        nm.createNotificationChannel(channel);
    }

    /** 逐款比对已安装 versionCode；返回本次新发现的更新数量。 */
    public static int checkInstalled(Context context) {
        return checkInstalled(context, false);
    }

    /** force=true 用于用户手动点击“检查更新”，跳过节流。 */
    public static int checkInstalled(Context context, boolean force) {
        long now = System.currentTimeMillis();
        if (!force && now - Prefs.get().lastUpdateCheck() < CHECK_THROTTLE) return 0;
        Db db = Db.get(context);
        PackageManager pm = context.getPackageManager();
        int changes = 0;
        for (Game game : db.allGames()) {
            // PC 记录没有安装包：逐款 getPackageInfo 只会抛异常，也会拖慢后台检查。
            if (!game.installed || !com.dsh.gamedock.core.Game.PLATFORM_ANDROID.equals(game.platform)) continue;
            try {
                PackageInfo info = pm.getPackageInfo(game.pkg, 0);
                long code = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                        ? info.getLongVersionCode() : info.versionCode;
                if (code <= 0) continue;
                if (game.versionCode != code) {
                    UpdateEvent event = db.recordVersionChange(
                            game.pkg, code, info.versionName == null ? "" : info.versionName, now);
                    if (event != null) {
                        changes++;
                        if (!game.hidden) notifyUpdate(context, event);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        Prefs.get().setLastUpdateCheck(now);
        return changes;
    }

    /** PACKAGE_REPLACED 实时入口；返回更新事件（无变化时 null）。 */
    public static UpdateEvent onPackageChanged(Context context, String pkg) {
        if (pkg == null) return null;
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(pkg, 0);
            long code = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? info.getLongVersionCode() : info.versionCode;
            UpdateEvent event = Db.get(context).recordVersionChange(
                    pkg, code, info.versionName == null ? "" : info.versionName,
                    System.currentTimeMillis());
            if (event != null && event.game != null && !event.game.hidden) {
                notifyUpdate(context, event);
            }
            return event;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static void notifyUpdate(Context context, UpdateEvent event) {
        if (!Prefs.get().updateNotify()) return;
        try {
            NotificationManager nm = context.getSystemService(NotificationManager.class);
            if (nm == null || !nm.areNotificationsEnabled()) return;
            Game game = event.game;
            String title = game != null && !game.title.isEmpty() ? game.title : event.pkg;
            PendingIntent content = PendingIntent.getActivity(
                    context,
                    (event.pkg.hashCode() & 0x7fffffff) + 9000,
                    new Intent(context, DetailActivity.class)
                            .putExtra(DetailActivity.EXTRA_PKG, event.pkg)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder builder = new Notification.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_sports_esports)
                    .setColor(Theme.get(context).primary)
                    .setContentTitle("游戏已更新 · " + title)
                    .setContentText(event.versionLine())
                    .setContentIntent(content)
                    .setAutoCancel(true)
                    .setShowWhen(true)
                    .setWhen(event.ts)
                    .setGroup(GROUP)
                    .setCategory(Notification.CATEGORY_STATUS);
            int id = 9000 + Math.abs(event.pkg.hashCode() % 100000);
            nm.notify(id, builder.build());
        } catch (Throwable ignored) {
        }
    }

    /** 打开对应商店的应用详情页；找不到市场时回退到 Google Play 网页。 */
    public static Intent storeIntent(Context context, String pkg) {
        Intent market = new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + pkg))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            if (market.resolveActivity(context.getPackageManager()) != null) return market;
        } catch (Throwable ignored) {
        }
        return new Intent(Intent.ACTION_VIEW,
                Uri.parse("https://play.google.com/store/apps/details?id=" + pkg))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    /** QA/演示入口：为第一款游戏生成一条更新事件，不修改真实安装版本。 */
    public static UpdateEvent simulate(Context context) {
        for (Game game : LibraryRepository.get(context).allGames()) {
            if (!game.installed || game.hidden || game.title.isEmpty()) continue;
            if (!com.dsh.gamedock.core.Game.PLATFORM_ANDROID.equals(game.platform)) continue;
            UpdateEvent event = Db.get(context).recordSimulatedUpdate(
                    game.pkg, System.currentTimeMillis());
            if (event != null) {
                notifyUpdate(context, event);
                return event;
            }
        }
        return null;
    }

    /** 已读/清除记录时同步撤掉对应更新通知。 */
    public static void cancelNotification(Context context, String pkg) {
        try {
            NotificationManager nm = context.getSystemService(NotificationManager.class);
            if (nm != null && pkg != null) {
                nm.cancel(9000 + Math.abs(pkg.hashCode() % 100000));
            }
        } catch (Throwable ignored) {
        }
    }

    public static int pendingCount(Context context) {
        return Db.get(context).pendingUpdateCount();
    }
}
