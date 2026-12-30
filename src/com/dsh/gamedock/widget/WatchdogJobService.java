package com.dsh.gamedock.widget;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

import com.dsh.gamedock.data.Prefs;
import com.dsh.gamedock.track.GameWatchService;
import com.dsh.gamedock.track.UsageAccess;

/**
 * 记录服务看护：每 15 分钟检查一次，服务被系统回收就重新拉起。
 * 只在「后台记录」开启且已授权时执行，避免无谓唤醒。
 */
public final class WatchdogJobService extends JobService {

    private static final int JOB_ID = 4711;

    public static void ensureScheduled(Context context) {
        JobScheduler js = context.getSystemService(JobScheduler.class);
        if (js == null) return;
        if (js.getPendingJob(JOB_ID) != null) return;
        JobInfo job = new JobInfo.Builder(JOB_ID,
                new ComponentName(context, WatchdogJobService.class))
                .setPeriodic(15 * 60_000L)
                .setPersisted(true)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_NONE)
                .build();
        try {
            js.schedule(job);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        if (Prefs.get().autoTrack() && UsageAccess.has(this) && !GameWatchService.isRunning()) {
            GameWatchService.start(this);
        }
        return false;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return false;
    }
}
