package com.dsh.gamedock.track;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;

/** 每 6 小时抓一次游戏资讯；失败由系统重试，不影响其它任务。 */
public final class NewsScheduler {

    private static final int JOB_ID = 4301;

    private NewsScheduler() {
    }

    public static void ensure(Context context) {
        try {
            JobScheduler scheduler = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (scheduler == null) return;
            JobInfo job = new JobInfo.Builder(JOB_ID,
                    new ComponentName(context, com.dsh.gamedock.track.NewsJobService.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(6L * 3600 * 1000)
                    .setPersisted(true)
                    .build();
            scheduler.schedule(job);
        } catch (Throwable ignored) {
        }
    }
}
