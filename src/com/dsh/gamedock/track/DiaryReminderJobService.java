package com.dsh.gamedock.track;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** 游戏日记提醒的延迟任务：到期后在后台线程校验状态并发通知。 */
public final class DiaryReminderJobService extends JobService {

    @Override
    public boolean onStartJob(JobParameters params) {
        new Thread(() -> {
            try {
                DiaryReminder.processDue(getApplicationContext());
            } finally {
                jobFinished(params, false);
            }
        }, "diary-reminder").start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        // 状态已落库；系统停止任务时要求稍后重跑，避免提醒丢失。
        return true;
    }
}
