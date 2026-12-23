package com.dsh.gamedock.track;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Build;

import com.dsh.gamedock.R;
import com.dsh.gamedock.core.TimeText;
import com.dsh.gamedock.data.Prefs;
import com.dsh.gamedock.ui.DiaryActivity;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 游戏日记提醒：同游戏当天最多一次，划掉后当天不再提醒；
 * 通知里可直接输入回复，点开进入日记页。
 */
public final class DiaryNotifier {

    public static final String CHANNEL = "game_diary";
    public static final String ACTION_REPLY = "com.dsh.gamedock.action.DIARY_REPLY";
    public static final String ACTION_DISMISS = "com.dsh.gamedock.action.DIARY_DISMISS";
    public static final String REPLY_KEY = "diary_reply_text";
    public static final String EXTRA_PKG = "pkg";
    public static final String EXTRA_SESSION_START = "session_start";
    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_DURATION = "duration";

    private DiaryNotifier() {
    }

    public static void createChannel(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL, "游戏日记", NotificationManager.IMPORTANCE_DEFAULT);
        channel.setDescription("玩了一段时间后提醒写一句日记");
        channel.setShowBadge(true);
        nm.createNotificationChannel(channel);
    }

    public static String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(new Date());
    }

    public static int idFor(String pkg) {
        return 7300 + (pkg == null ? 0 : (pkg.hashCode() & 0x7fff));
    }

    /** 发提醒；当天已提醒/已划掉就跳过。 */
    public static void notifyReminder(Context context, String pkg, String title,
                                      long sessionStart, long durationMs) {
        if (pkg == null || pkg.isEmpty()) return;
        String today = today();
        if (today.equals(Prefs.get().diaryRemindedDate(pkg))
                || today.equals(Prefs.get().diaryDismissedDate(pkg))) return;
        try {
            Prefs.get().setDiaryRemindedDate(pkg, today);
            NotificationManager nm = context.getSystemService(NotificationManager.class);
            if (nm == null) return;
            int id = idFor(pkg);
            Intent open = new Intent(context, DiaryActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra(DiaryActivity.EXTRA_PKG, pkg)
                    .putExtra(DiaryActivity.EXTRA_SESSION_START, sessionStart);
            PendingIntent openPi = PendingIntent.getActivity(context, id, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            Intent reply = new Intent(context, DiaryReplyReceiver.class)
                    .setAction(ACTION_REPLY)
                    .putExtra(EXTRA_PKG, pkg)
                    .putExtra(EXTRA_SESSION_START, sessionStart);
            PendingIntent replyPi = PendingIntent.getBroadcast(context, id + 1, reply,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            RemoteInput remote = new RemoteInput.Builder(REPLY_KEY)
                    .setLabel("写一句…")
                    .build();
            Notification.Action action = new Notification.Action.Builder(
                    Icon.createWithResource(context, R.drawable.ic_sports_esports),
                    "写一句", replyPi).addRemoteInput(remote).build();

            Intent del = new Intent(context, DiaryDismissReceiver.class)
                    .setAction(ACTION_DISMISS)
                    .putExtra(EXTRA_PKG, pkg);
            PendingIntent delPi = PendingIntent.getBroadcast(context, id + 2, del,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            String text = "这次玩了 " + TimeText.duration(durationMs) + "，记一句当下的感受吧";
            String safeTitle = title == null || title.isEmpty() ? "游戏" : title;
            Notification.Builder b = new Notification.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_sports_esports)
                    .setContentTitle("《" + safeTitle + "》玩了一会儿")
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setContentIntent(openPi)
                    .setDeleteIntent(delPi)
                    .setAutoCancel(true)
                    .setShowWhen(true)
                    .addAction(action);
            nm.notify(id, b.build());
        } catch (Throwable ignored) {
        }
    }

    public static void cancel(Context context, String pkg) {
        try {
            NotificationManager nm = context.getSystemService(NotificationManager.class);
            if (nm != null) nm.cancel(idFor(pkg));
        } catch (Throwable ignored) {
        }
    }
}
