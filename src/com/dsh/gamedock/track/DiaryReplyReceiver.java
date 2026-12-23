package com.dsh.gamedock.track;

import android.app.RemoteInput;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import com.dsh.gamedock.data.Db;

/** 通知里直接回复一句：写入这条日记并收起通知。 */
public final class DiaryReplyReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        try {
            String pkg = intent.getStringExtra(DiaryNotifier.EXTRA_PKG);
            long start = intent.getLongExtra(DiaryNotifier.EXTRA_SESSION_START, 0L);
            Bundle results = RemoteInput.getResultsFromIntent(intent);
            CharSequence text = results == null ? null
                    : results.getCharSequence(DiaryNotifier.REPLY_KEY);
            if (pkg != null && !pkg.isEmpty() && start > 0 && text != null) {
                String value = text.toString().trim();
                if (!value.isEmpty()) Db.get(context).saveDiary(pkg, start, value);
            }
            DiaryNotifier.cancel(context, pkg);
        } catch (Throwable ignored) {
        }
    }
}
