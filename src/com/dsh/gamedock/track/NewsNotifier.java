package com.dsh.gamedock.track;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import com.dsh.gamedock.R;
import com.dsh.gamedock.core.NewsItem;
import com.dsh.gamedock.data.Prefs;
import com.dsh.gamedock.ui.NewsActivity;

import java.util.List;

/** 新资讯的系统通知：聚合成本地一条，点开进「资讯」页。 */
public final class NewsNotifier {

    public static final String CHANNEL = "game_news";
    /** 只通知最近一天内发布的消息；超过一天的不再通知。 */
    private static final long DAY_MS = 24L * 3600 * 1000;
    private static final int NOTIFY_ID = 7200;

    private NewsNotifier() {
    }

    public static void createChannel(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL, "游戏资讯", NotificationManager.IMPORTANCE_DEFAULT);
        channel.setDescription("官方公告与官方账号动态的聚合提醒");
        channel.setShowBadge(true);
        nm.createNotificationChannel(channel);
    }

    public static void notifyNew(Context context, List<NewsItem> items, int added) {
        if (!Prefs.get().newsNotify()) return;
        long now = System.currentTimeMillis();
        // 只保留一天内发布的；旧的即使没读过也不再通知。
        List<NewsItem> recent = new java.util.ArrayList<>();
        for (NewsItem item : items) {
            if (item.publishedAt > 0 && now - item.publishedAt <= DAY_MS) recent.add(item);
        }
        if (recent.isEmpty() || added <= 0) {
            clearStale(context);
            return;
        }
        try {
            NewsItem latest = recent.get(0);
            for (NewsItem item : recent) {
                if (item.publishedAt > latest.publishedAt) latest = item;
            }
            String text = "《" + latest.game + "》" + latest.title;
            if (recent.size() > 1) text += " 等 " + recent.size() + " 条";
            NotificationManager nm = context.getSystemService(NotificationManager.class);
            if (nm == null) return;
            Intent intent = new Intent(context, NewsActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pending = PendingIntent.getActivity(context, 7201, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? new Notification.Builder(context, CHANNEL)
                    : new Notification.Builder(context);
            builder.setSmallIcon(R.drawable.ic_sports_esports)
                    .setContentTitle("游迹 · 游戏资讯")
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setContentIntent(pending)
                    .setAutoCancel(true)
                    .setShowWhen(true);
            nm.notify(NOTIFY_ID, builder.build());
            Prefs.get().setNewsNotifyAt(now);
        } catch (Throwable ignored) {
        }
    }

    /** 通知发出超过一天就撤掉，避免旧消息一直挂着。 */
    public static void clearStale(Context context) {
        try {
            long at = Prefs.get().newsNotifyAt();
            if (at > 0 && System.currentTimeMillis() - at > DAY_MS) {
                NotificationManager nm = context.getSystemService(NotificationManager.class);
                if (nm != null) nm.cancel(NOTIFY_ID);
                Prefs.get().setNewsNotifyAt(0L);
            }
        } catch (Throwable ignored) {
        }
    }
}
