package com.dsh.gamedock.track;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;

/** 联网时每小时抓一次游戏资讯；失败由系统重试，不影响其它任务。 */
public final class NewsScheduler {

    private static final int JOB_ID = 4301;

    private NewsScheduler() {
    }

    public static void ensure(Context context) {
        try {
            JobScheduler scheduler = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (scheduler == null) return;
            if (!com.dsh.gamedock.data.Prefs.get().newsEnabled()) {
                scheduler.cancel(JOB_ID);
                return;
            }
            if (scheduler.getPendingJob(JOB_ID) != null) return;
            JobInfo job = new JobInfo.Builder(JOB_ID,
                    new ComponentName(context, com.dsh.gamedock.track.NewsJobService.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(3600_000L)
                    .setPersisted(true)
                    .build();
            scheduler.schedule(job);
        } catch (Throwable ignored) {
        }
    }
}
