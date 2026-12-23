package com.dsh.gamedock.track;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.dsh.gamedock.data.Prefs;

/** 通知被划掉：当天不再提醒这个游戏。 */
public final class DiaryDismissReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String pkg = intent.getStringExtra(DiaryNotifier.EXTRA_PKG);
        if (pkg != null && !pkg.isEmpty()) {
            Prefs.get().setDiaryDismissedDate(pkg, DiaryNotifier.today());
        }
    }
}
