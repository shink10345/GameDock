package com.dsh.gamedock.track;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.PersistableBundle;

import com.dsh.gamedock.R;
import com.dsh.gamedock.core.DiaryReminderState;
import com.dsh.gamedock.core.ErrorLog;
import com.dsh.gamedock.core.Game;
import com.dsh.gamedock.core.SessionRow;
import com.dsh.gamedock.data.Db;
import com.dsh.gamedock.data.Prefs;
import com.dsh.gamedock.data.Screenshots;
import com.dsh.gamedock.ui.DiaryActivity;
import com.dsh.gamedock.ui.theme.Theme;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * 游戏日记结束提醒。
 *
 * <p>规则：单次游玩满 45 分钟、退出游戏确认会话结束时安静提醒；回到同一游戏取消已挂通知；
 * 同一游戏每天最多一次；划掉/不用了后当天不再提醒。待发状态落库并立即处理，JobScheduler 持久化排程作兜底恢复，不依赖内存 Handler。</p>
 */
public final class DiaryReminder {

    public static final String CHANNEL = "game_diary";
    public static final String ACTION_REPLY = "com.dsh.gamedock.action.DIARY_REPLY";
    public static final String ACTION_DISMISS = "com.dsh.gamedock.action.DIARY_DISMISS";
    public static final String EXTRA_PKG = "pkg";
    public static final String EXTRA_SESSION_START = "session_start";
    public static final String KEY_REPLY = "diary_reply";

    static final long MIN_SESSION_MS = 45L * 60_000L;
    private static final long STALE_END_MS = 10L * 60_000L;
    private static final long EXPIRE_PENDING_MS = 12L * 3600_000L;
    private static final int JOB_ID = 7601;
    private static final DateTimeFormatter DAY_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT);

    private static final java.util.concurrent.ExecutorService IO =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "diary-reminder");
                t.setDaemon(true);
                return t;
            });

    private static boolean processingDue;

    private DiaryReminder() {
    }

    public static void createChannel(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL, "游戏日记", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("游玩结束后，轻轻提醒你给这一局留一句话");
        channel.setShowBadge(false);
        channel.setSound(null, null);
        channel.enableVibration(false);
        nm.createNotificationChannel(channel);
    }

    /** 实时会话结束时调用。历史回填不走这里，因此不会为旧记录补发提醒。 */
    public static synchronized void onSessionEnded(Context context, String pkg, long start, long end) {
        try {
            if (pkg == null || pkg.isEmpty() || start <= 0 || end <= start) return;
            if (end - start < MIN_SESSION_MS) return;
            long now = System.currentTimeMillis();
            // 服务补处理旧事件时不要突然弹一条迟到很久的提醒。
            if (end < now - STALE_END_MS) return;
            if (!Prefs.get().diaryReminder() || Prefs.get().isNoTrack(pkg)) return;
            Db db = Db.get(context);
            Game game = db.findGame(pkg);
            if (game == null || game.hidden || game.isPc()) return;
            if (db.diaryEntry(pkg, start) != null) return;
            DiaryReminderState state = db.reserveDiaryReminder(
                    pkg, start, end, end, dayKey(end), now);
            if (state != null) {
                // processDue 内部可能扫相册统计截图数：切到独立后台线程，绝不阻塞计时服务的 worker。
                final Context app = context.getApplicationContext();
                IO.execute(() -> processDue(app));
            }
        } catch (Throwable t) {
            // 提醒是锦上添花，任何异常都不能影响计时落库，但要留痕。
            ErrorLog.record("DiaryReminder.onSessionEnded", t);
        }
    }

    /** 回到同一游戏：取消尚未发出的提醒，并撤掉已经挂着的旧通知。 */
    public static synchronized void onSessionStarted(Context context, String pkg) {
        try {
            if (pkg == null || pkg.isEmpty()) return;
            Db.get(context).cancelPendingDiaryReminders(pkg);
            cancelNotification(context, pkg);
            scheduleNext(context, true);
        } catch (Throwable ignored) {
        }
    }

    public static synchronized void onSessionDiscarded(Context context, String pkg, long start) {
        try {
            Db.get(context).deleteDiaryReminder(pkg, start);
            cancelNotification(context, pkg);
            scheduleNext(context, true);
        } catch (Throwable ignored) {
        }
    }

    /** 日记已保存：待发提醒取消，已发通知撤掉，并把当天状态记为已完成。 */
    public static synchronized void onDiarySaved(Context context, String pkg, long start) {
        try {
            Db db = Db.get(context);
            DiaryReminderState state = db.diaryReminder(pkg, start);
            if (state != null) {
                if (state.state == DiaryReminderState.PENDING) {
                    db.deleteDiaryReminder(pkg, start);
                } else {
                    long now = System.currentTimeMillis();
                    db.setDiaryReminderStateAndDay(pkg, start, DiaryReminderState.DONE,
                            dayKey(now), now);
                }
            }
            cancelNotification(context, pkg);
            scheduleNext(context, true);
        } catch (Throwable ignored) {
        }
    }

    /** 设置里关掉提醒：取消全部待发任务；已挂出的日记通知也一并撤掉。 */
    public static synchronized void cancelAll(Context context) {
        try {
            Db db = Db.get(context);
            List<DiaryReminderState> pending = db.cancelPendingDiaryReminders(null);
            for (DiaryReminderState state : pending) cancelNotification(context, state.pkg);
            for (DiaryReminderState state
                    : db.diaryRemindersInState(DiaryReminderState.NOTIFIED)) {
                cancelNotification(context, state.pkg);
            }
            JobScheduler scheduler = context.getSystemService(JobScheduler.class);
            if (scheduler != null) scheduler.cancel(JOB_ID);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 进程启动/开机后恢复排程。Job 本身是 persisted，这里再补一次是为了处理
     * 状态已落库但排程时进程被杀、或系统清掉任务的边缘情况。
     */
    public static synchronized void reschedulePending(Context context) {
        try {
            Db db = Db.get(context);
            long now = System.currentTimeMillis();
            db.pruneDiaryReminders(now - 90L * 24 * 3600_000L);
            if (!Prefs.get().diaryReminder()) {
                cancelAll(context);
                return;
            }
            for (DiaryReminderState state : db.pendingDiaryReminders()) {
                if (state.dueAt < now - EXPIRE_PENDING_MS) {
                    db.deleteDiaryReminder(state.pkg, state.sessionStart);
                }
            }
            scheduleNext(context, true);
        } catch (Throwable ignored) {
        }
    }

    /** JobService 到期后调用（后台线程）。处理所有到期提醒，再排下一次。 */
    static synchronized void processDue(Context context) {
        if (processingDue) return;
        processingDue = true;
        try {
            Db db = Db.get(context);
            long now = System.currentTimeMillis();
            if (!Prefs.get().diaryReminder()) {
                cancelAll(context);
                return;
            }
            boolean reReserved = false;
            for (DiaryReminderState state : db.pendingDiaryReminders()) {
                if (state.dueAt > now) continue;
                if (state.dueAt < now - EXPIRE_PENDING_MS) {
                    db.deleteDiaryReminder(state.pkg, state.sessionStart);
                    continue;
                }
                if (notifyIfStillValid(context, state, now)) reReserved = true;
            }
            // 通知权限被关时到期项会留在 pending 里等下次打开应用时恢复，
            // 这里只排未来项，避免 Job 立刻重跑形成循环；但本轮因会话合并
            // 新预留的到期项要立刻再排一次，不能被这条规则取消掉。
            scheduleNext(context, reReserved);
        } catch (Throwable ignored) {
        } finally {
            processingDue = false;
        }
    }

    private static boolean notifyIfStillValid(Context context, DiaryReminderState state, long now) {
        Db db = Db.get(context);
        SessionRow session = db.findSession(state.pkg, state.sessionStart);
        if (session == null || session.open()) {
            db.deleteDiaryReminder(state.pkg, state.sessionStart);
            return false;
        }
        if (session.end - session.start < MIN_SESSION_MS) {
            // 旧版本预留的短会话提醒在新门槛下不再发出。
            db.deleteDiaryReminder(state.pkg, state.sessionStart);
            return false;
        }
        if (session.end != state.sessionEnd) {
            // 会话后来被合并延长了：旧提醒作废，按新的结束时间重新判断。
            db.deleteDiaryReminder(state.pkg, state.sessionStart);
            onSessionEnded(context, session.pkg, session.start, session.end);
            DiaryReminderState again = db.diaryReminder(state.pkg, state.sessionStart);
            return again != null && again.state == DiaryReminderState.PENDING;
        }
        if (db.diaryEntry(state.pkg, state.sessionStart) != null) {
            db.setDiaryReminderState(state.pkg, state.sessionStart,
                    DiaryReminderState.DONE, now);
            return false;
        }
        Game game = db.findGame(state.pkg);
        if (game == null || game.hidden || game.isPc() || Prefs.get().isNoTrack(state.pkg)) {
            db.deleteDiaryReminder(state.pkg, state.sessionStart);
            return false;
        }
        for (SessionRow active : db.activeSessions()) {
            if (state.pkg.equals(active.pkg) && now - active.heartbeat < 120_000L) {
                // 已经回到游戏里了，不打扰，并释放当天名额给真正结束的那次。
                db.deleteDiaryReminder(state.pkg, state.sessionStart);
                return false;
            }
        }
        if (postNotification(context, state, game, session)) {
            db.setDiaryReminderState(state.pkg, state.sessionStart,
                    DiaryReminderState.NOTIFIED, now);
        }
        return false;
    }

    private static boolean postNotification(Context context, DiaryReminderState state,
                                            Game game, SessionRow session) {
        return postNotification(context, state, game, session, true);
    }

    private static boolean postNotification(Context context, DiaryReminderState state,
                                            Game game, SessionRow session,
                                            boolean includeShots) {
        try {
            createChannel(context);
            NotificationManager nm = context.getSystemService(NotificationManager.class);
            if (nm == null || !nm.areNotificationsEnabled()) return false;
            android.app.NotificationChannel channel = nm.getNotificationChannel(CHANNEL);
            if (channel != null
                    && channel.getImportance() == NotificationManager.IMPORTANCE_NONE) {
                return false;
            }
            String title = game.title == null || game.title.isEmpty() ? state.pkg : game.title;
            long duration = Math.max(0L, session.end - session.start);
            String text = "刚玩了《" + title + "》" + durationText(duration) + "。";
            int shots = includeShots ? screenshotCount(context, session) : 0;
            if (shots > 0) text += "还留下了 " + shots + " 张截图。";

            Intent open = new Intent(context, DiaryActivity.class)
                    .putExtra(DiaryActivity.EXTRA_PKG, state.pkg)
                    .putExtra(DiaryActivity.EXTRA_SESSION_START, state.sessionStart)
                    .putExtra(DiaryActivity.EXTRA_OPEN_EDITOR, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent content = PendingIntent.getActivity(context,
                    requestCode(state, 1), open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            RemoteInput remoteInput = new RemoteInput.Builder(KEY_REPLY)
                    .setLabel("写一句")
                    .build();
            Notification.Action reply = new Notification.Action.Builder(
                    R.drawable.ic_edit, "写一句",
                    broadcastPendingIntent(context, state, ACTION_REPLY, 2, true))
                    .addRemoteInput(remoteInput)
                    .build();
            Notification.Action dismiss = new Notification.Action.Builder(
                    R.drawable.ic_close, "不用了",
                    broadcastPendingIntent(context, state, ACTION_DISMISS, 3, false))
                    .build();

            Notification.Builder builder = new Notification.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_sports_esports)
                    .setColor(Theme.get(context).primary)
                    .setContentTitle("要给这一局留一句话吗？")
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setContentIntent(content)
                    .setDeleteIntent(broadcastPendingIntent(
                            context, state, ACTION_DISMISS, 4, false))
                    .addAction(reply)
                    .addAction(dismiss)
                    .setAutoCancel(true)
                    .setTimeoutAfter(12L * 3600_000L)
                    .setShowWhen(true)
                    .setWhen(session.end)
                    .setCategory(Notification.CATEGORY_REMINDER)
                    .setVisibility(Notification.VISIBILITY_PRIVATE);
            nm.notify(notificationId(state.pkg), builder.build());
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 通知内直接输入保存；空输入不保存，并把原通知重新挂回去。 */
    static synchronized void handleReply(Context context, String pkg, long start, CharSequence input) {
        try {
            if (!Prefs.get().diaryReminder()) {
                cancelNotification(context, pkg);
                return;
            }
            String body = input == null ? "" : input.toString().trim();
            Db db = Db.get(context);
            DiaryReminderState state = db.diaryReminder(pkg, start);
            if (body.isEmpty()) {
                if (state != null && state.state == DiaryReminderState.NOTIFIED) {
                    Game game = db.findGame(pkg);
                    SessionRow session = db.findSession(pkg, start);
                    if (game != null && session != null && !session.open()) {
                        postNotification(context, state, game, session, false);
                    }
                }
                return;
            }
            if (db.findSession(pkg, start) == null) {
                cancelNotification(context, pkg);
                return;
            }
            boolean saved = db.upsertDiaryEntry(pkg, start, body, System.currentTimeMillis());
            if (!saved) return;
            if (state != null) {
                long now = System.currentTimeMillis();
                db.setDiaryReminderStateAndDay(pkg, start, DiaryReminderState.DONE,
                        dayKey(now), now);
            }
            showSavedFeedback(context, pkg, body);
            scheduleNext(context, true);
        } catch (Throwable ignored) {
        }
    }

    static synchronized void handleDismiss(Context context, String pkg, long start) {
        try {
            if (!Prefs.get().diaryReminder()) {
                cancelNotification(context, pkg);
                return;
            }
            Db db = Db.get(context);
            DiaryReminderState state = db.diaryReminder(pkg, start);
            if (state != null && state.state != DiaryReminderState.DONE) {
                long now = System.currentTimeMillis();
                db.setDiaryReminderStateAndDay(pkg, start, DiaryReminderState.DISMISSED,
                        dayKey(now), now);
            }
            cancelNotification(context, pkg);
            scheduleNext(context, true);
        } catch (Throwable ignored) {
        }
    }

    private static void showSavedFeedback(Context context, String pkg, String body) {
        try {
            createChannel(context);
            NotificationManager nm = context.getSystemService(NotificationManager.class);
            if (nm == null || !nm.areNotificationsEnabled()) return;
            android.app.NotificationChannel channel = nm.getNotificationChannel(CHANNEL);
            if (channel != null
                    && channel.getImportance() == NotificationManager.IMPORTANCE_NONE) {
                return;
            }
            String text = body.length() > 80 ? body.substring(0, 80) + "…" : body;
            Notification notification = new Notification.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_sports_esports)
                    .setColor(Theme.get(context).primary)
                    .setContentTitle("已记下")
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setAutoCancel(true)
                    .setTimeoutAfter(5000L)
                    .setCategory(Notification.CATEGORY_REMINDER)
                    .setVisibility(Notification.VISIBILITY_PRIVATE)
                    .build();
            nm.notify(notificationId(pkg), notification);
        } catch (Throwable ignored) {
        }
    }

    private static void scheduleNext(Context context, boolean includeOverdue) {
        try {
            JobScheduler scheduler = context.getSystemService(JobScheduler.class);
            if (scheduler == null) return;
            if (!Prefs.get().diaryReminder()) {
                scheduler.cancel(JOB_ID);
                return;
            }
            long now = System.currentTimeMillis();
            long earliest = Long.MAX_VALUE;
            for (DiaryReminderState state : Db.get(context).pendingDiaryReminders()) {
                if (!includeOverdue && state.dueAt <= now) continue;
                earliest = Math.min(earliest, state.dueAt);
            }
            if (earliest == Long.MAX_VALUE) {
                scheduler.cancel(JOB_ID);
                return;
            }
            long delay = Math.max(0L, earliest - now);
            JobInfo job = new JobInfo.Builder(JOB_ID,
                    new ComponentName(context, DiaryReminderJobService.class))
                    .setMinimumLatency(delay)
                    // 给系统留一点调度弹性，但不要迟到太久；提醒本身不要求秒级精确。
                    .setOverrideDeadline(delay + 5L * 60_000L)
                    .setPersisted(true)
                    .setExtras(new PersistableBundle())
                    .build();
            scheduler.schedule(job);
        } catch (Throwable ignored) {
        }
    }

    private static PendingIntent broadcastPendingIntent(Context context, DiaryReminderState state,
                                                        String action, int salt, boolean mutable) {
        Intent intent = new Intent(context, DiaryReminderReceiver.class)
                .setAction(action)
                .putExtra(EXTRA_PKG, state.pkg)
                .putExtra(EXTRA_SESSION_START, state.sessionStart);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT
                | (mutable ? PendingIntent.FLAG_MUTABLE : PendingIntent.FLAG_IMMUTABLE);
        return PendingIntent.getBroadcast(context, requestCode(state, salt), intent, flags);
    }

    private static int requestCode(DiaryReminderState state, int salt) {
        int hash = state.pkg.hashCode() * 31 + (int) (state.sessionStart ^ (state.sessionStart >>> 32));
        return hash * 10 + salt;
    }

    static int notificationId(String pkg) {
        return 730000 + ((pkg == null ? "" : pkg).hashCode() & 0x3fffffff);
    }

    static void cancelNotification(Context context, String pkg) {
        try {
            NotificationManager nm = context.getSystemService(NotificationManager.class);
            if (nm != null && pkg != null) nm.cancel(notificationId(pkg));
        } catch (Throwable ignored) {
        }
    }

    private static int screenshotCount(Context context, SessionRow session) {
        try {
            if (!Screenshots.hasPermission(context)) return 0;
            for (Screenshots.Group group : Screenshots.load(context, false)) {
                if (!session.pkg.equals(group.pkg)) continue;
                int count = 0;
                for (Screenshots.Shot shot : group.shots) {
                    if (shot.date >= session.start - 120_000L
                            && shot.date <= session.end + 120_000L) {
                        count++;
                    }
                }
                return count;
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    private static String durationText(long ms) {
        long minutes = Math.max(1L, ms / 60_000L);
        if (minutes < 60L) return minutes + " 分钟";
        long hours = minutes / 60L;
        long rest = minutes % 60L;
        return rest == 0L ? hours + " 小时" : hours + " 小时 " + rest + " 分钟";
    }

    private static String dayKey(long ts) {
        LocalDate day = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).toLocalDate();
        return DAY_FMT.format(day);
    }
}
