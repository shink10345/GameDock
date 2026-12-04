package com.dsh.gamedock.track;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** 周期抓取资讯的后台任务。 */
public final class NewsJobService extends JobService {

    @Override
    public boolean onStartJob(JobParameters params) {
        NewsFetcher.fetchAll(getApplicationContext(), true);
        jobFinished(params, false);
        return false;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return false;
    }
}
