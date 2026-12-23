package com.dsh.gamedock.track;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** 游玩结束后延迟 3 分钟发日记提醒（JobScheduler 一次性任务）。 */
public final class DiaryReminderJobService extends JobService {

    @Override
    public boolean onStartJob(JobParameters params) {
        try {
            android.os.PersistableBundle ex = params.getExtras();
            String pkg = ex.getString("pkg");
            String title = ex.getString("title");
            long start = ex.getLong("session_start");
            long duration = ex.getLong("duration");
            DiaryNotifier.notifyReminder(this, pkg, title, start, duration);
        } catch (Throwable ignored) {
        }
        jobFinished(params, false);
        return false;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return false;
    }
}
