package com.dsh.gamedock.track;

import android.app.RemoteInput;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

/** 处理日记通知里的直接输入、不用了和划掉。数据库与截图扫描放后台，避免广播超时。 */
public final class DiaryReminderReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String pkg = intent.getStringExtra(DiaryReminder.EXTRA_PKG);
        long start = intent.getLongExtra(DiaryReminder.EXTRA_SESSION_START, 0L);
        if (pkg == null || pkg.isEmpty() || start <= 0) return;
        String action = intent.getAction();
        boolean reply = DiaryReminder.ACTION_REPLY.equals(action);
        boolean dismiss = DiaryReminder.ACTION_DISMISS.equals(action);
        if (!reply && !dismiss) return;
        CharSequence input = null;
        if (reply) {
            Bundle results = RemoteInput.getResultsFromIntent(intent);
            input = results == null ? null : results.getCharSequence(DiaryReminder.KEY_REPLY);
        }
        final CharSequence replyText = input;
        final Context app = context.getApplicationContext();
        final PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                if (reply) DiaryReminder.handleReply(app, pkg, start, replyText);
                else DiaryReminder.handleDismiss(app, pkg, start);
            } finally {
                pending.finish();
            }
        }, "diary-reply").start();
    }
}
