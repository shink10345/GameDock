package com.dsh.gamedock.track;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** 周期抓取资讯的后台任务：网络与写库都放到工作线程，绝不占用主线程。 */
public final class NewsJobService extends JobService {

    @Override
    public boolean onStartJob(JobParameters params) {
        new Thread(() -> {
            try {
                NewsFetcher.fetchInstalled(getApplicationContext(), true);
            } finally {
                jobFinished(params, false);
            }
        }, "news-job").start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return false;
    }
}
