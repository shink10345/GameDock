package com.dsh.gamedock.track;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.os.PersistableBundle;

import com.dsh.gamedock.data.Prefs;

/** 游玩满 20 分钟、结束后 3 分钟提醒写一句日记（JobScheduler 延迟任务）。 */
public final class DiaryReminderScheduler {

    private static final int JOB_ID = 4401;
    private static final long REMIND_MIN_MS = 20L * 60_000L;
    private static final long DELAY_MS = 180_000L;

    private DiaryReminderScheduler() {
    }

    public static void schedule(Context context, String pkg, String title,
                                long sessionStart, long sessionEnd) {
        if (pkg == null || pkg.isEmpty() || sessionStart <= 0) return;
        String today = DiaryNotifier.today();
        if (today.equals(Prefs.get().diaryRemindedDate(pkg))
                || today.equals(Prefs.get().diaryDismissedDate(pkg))) return;
        try {
            long now = System.currentTimeMillis();
            long duration = Math.max(0L, Math.min(now, sessionEnd) - sessionStart);
            if (duration < REMIND_MIN_MS) return;
            JobScheduler scheduler =
                    (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (scheduler == null) return;
            PersistableBundle extras = new PersistableBundle();
            extras.putString("pkg", pkg);
            extras.putString("title", title == null ? "" : title);
            extras.putLong("session_start", sessionStart);
            extras.putLong("duration", duration);
            JobInfo job = new JobInfo.Builder(JOB_ID,
                    new ComponentName(context, DiaryReminderJobService.class))
                    .setMinimumLatency(DELAY_MS)
                    .setOverrideDeadline(DELAY_MS + 60_000L)
                    .setExtras(extras)
                    .build();
            scheduler.schedule(job);
        } catch (Throwable ignored) {
        }
    }
}
