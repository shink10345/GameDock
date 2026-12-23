package com.dsh.gamedock.track;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.dsh.gamedock.data.Prefs;

/** 重启后恢复记录服务。 */
public final class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)) return;
        // 重启后补排一次周期备份任务（JobScheduler setPersisted 之外的兜底）。
        AutoBackup.schedule(context);
        com.dsh.gamedock.track.NewsScheduler.ensure(context);
        DiaryReminder.reschedulePending(context);
        if (!Prefs.get().autoTrack()) return;
        if (!UsageAccess.has(context)) return;
        GameWatchService.start(context);
    }
}
