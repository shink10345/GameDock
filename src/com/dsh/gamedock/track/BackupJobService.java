package com.dsh.gamedock.track;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** 周期备份任务：在后台线程写一份 JSON，然后结束任务。 */
public final class BackupJobService extends JobService {

    @Override
    public boolean onStartJob(JobParameters params) {
        new Thread(() -> {
            AutoBackup.runNow(this);
            jobFinished(params, false);
        }, "gamedock-backup").start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return false;
    }
}
