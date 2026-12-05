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
        if (!Prefs.get().newsNotify() || added <= 0 || items.isEmpty()) return;
        try {
            NewsItem latest = items.get(0);
            for (NewsItem item : items) {
                if (item.publishedAt > latest.publishedAt) latest = item;
            }
            String text = "《" + latest.game + "》" + latest.title;
            if (added > 1) text += " 等 " + added + " 条";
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
            nm.notify(7200, builder.build());
        } catch (Throwable ignored) {
        }
    }
}
