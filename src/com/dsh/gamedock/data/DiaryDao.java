package com.dsh.gamedock.data;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.dsh.gamedock.core.DiaryEntry;
import com.dsh.gamedock.core.DiaryReminderState;

import java.util.ArrayList;
import java.util.List;

/**
 * 游戏日记与结束提醒状态的存储（从 Db 拆出，Db 只保留委托入口）。
 * 表结构与迁移仍在 Db，行为与拆分前完全一致。
 */
final class DiaryDao {

    private final Db db;

    DiaryDao(Db db) {
        this.db = db;
    }

    /** 某款游戏的日记，按会话开始时间倒序。 */
    public List<DiaryEntry> diaryEntries(String pkg) {
        ArrayList<DiaryEntry> out = new ArrayList<>();
        if (pkg == null || pkg.isEmpty()) return out;
        try (Cursor c = db.readable().rawQuery(
                "SELECT pkg,session_start_ms,body,created_at,updated_at FROM diary_entries "
                        + "WHERE pkg=? ORDER BY session_start_ms DESC",
                new String[]{pkg})) {
            while (c.moveToNext()) out.add(readDiaryEntry(c));
        }
        return out;
    }

    public DiaryEntry diaryEntry(String pkg, long sessionStart) {
        if (pkg == null || pkg.isEmpty() || sessionStart <= 0) return null;
        try (Cursor c = db.readable().rawQuery(
                "SELECT pkg,session_start_ms,body,created_at,updated_at FROM diary_entries "
                        + "WHERE pkg=? AND session_start_ms=? LIMIT 1",
                new String[]{pkg, String.valueOf(sessionStart)})) {
            return c.moveToFirst() ? readDiaryEntry(c) : null;
        }
    }

    private static DiaryEntry readDiaryEntry(Cursor c) {
        return new DiaryEntry(c.getString(0), c.getLong(1), c.getString(2),
                c.getLong(3), c.getLong(4));
    }

    public int diaryCount(String pkg) {
        if (pkg == null || pkg.isEmpty()) return 0;
        try (Cursor c = db.readable().rawQuery(
                "SELECT COUNT(*) FROM diary_entries WHERE pkg=?", new String[]{pkg})) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    /**
     * 写入/更新日记。空正文视为删除，避免留下“写过但空白”的假记录。
     *
     * @return true 表示已保存非空日记；false 表示已删除或参数无效
     */
    public synchronized boolean upsertDiaryEntry(String pkg, long sessionStart,
                                                 String body, long now) {
        if (pkg == null || pkg.isEmpty() || sessionStart <= 0) return false;
        if (db.findSession(pkg, sessionStart) == null) return false;
        String clean = truncateDiaryBody(body == null ? "" : body.trim());
        if (clean.isEmpty()) {
            deleteDiaryEntry(pkg, sessionStart);
            return false;
        }
        DiaryEntry old = diaryEntry(pkg, sessionStart);
        ContentValues cv = new ContentValues();
        cv.put("pkg", pkg);
        cv.put("session_start_ms", sessionStart);
        cv.put("body", clean);
        cv.put("created_at", old != null && old.createdAt > 0 ? old.createdAt : now);
        cv.put("updated_at", now);
        db.writable().insertWithOnConflict("diary_entries", null, cv,
                SQLiteDatabase.CONFLICT_REPLACE);
        return true;
    }

    static String truncateDiaryBody(String body) {
        if (body.length() <= 2000) return body;
        int end = 2000;
        if (Character.isHighSurrogate(body.charAt(end - 1))) end--;
        return body.substring(0, end).trim();
    }

    public synchronized int deleteDiaryEntry(String pkg, long sessionStart) {
        if (pkg == null || pkg.isEmpty() || sessionStart <= 0) return 0;
        return db.writable().delete("diary_entries",
                "pkg=? AND session_start_ms=?",
                new String[]{pkg, String.valueOf(sessionStart)});
    }

    // ---------------------------------------------------------------------
    // 游戏日记结束提醒状态
    // ---------------------------------------------------------------------

    /**
     * 预留一次提醒。同一游戏同一天只要已有待发/已通知/已划掉/已写状态，
     * 就不再为另一段会话排提醒；返回 null 表示被每日一次规则挡住。
     */
    public synchronized DiaryReminderState reserveDiaryReminder(
            String pkg, long sessionStart, long sessionEnd, long dueAt,
            String dayKey, long now) {
        if (pkg == null || pkg.isEmpty() || sessionStart <= 0 || dayKey == null) return null;
        DiaryReminderState existing = diaryReminder(pkg, sessionStart);
        if (existing != null) return existing.state == DiaryReminderState.PENDING ? existing : null;
        try (Cursor c = db.readable().rawQuery(
                "SELECT 1 FROM diary_reminders WHERE pkg=? AND day_key=? LIMIT 1",
                new String[]{pkg, dayKey})) {
            if (c.moveToFirst()) return null;
        }
        ContentValues cv = new ContentValues();
        cv.put("pkg", pkg);
        cv.put("session_start_ms", sessionStart);
        cv.put("session_end_ms", sessionEnd);
        cv.put("due_at", dueAt);
        cv.put("day_key", dayKey);
        cv.put("state", DiaryReminderState.PENDING);
        cv.put("created_at", now);
        cv.put("updated_at", now);
        long row = db.writable().insertWithOnConflict("diary_reminders", null, cv,
                SQLiteDatabase.CONFLICT_IGNORE);
        return row > 0 ? diaryReminder(pkg, sessionStart) : null;
    }

    public DiaryReminderState diaryReminder(String pkg, long sessionStart) {
        if (pkg == null || pkg.isEmpty() || sessionStart <= 0) return null;
        try (Cursor c = db.readable().rawQuery(
                "SELECT pkg,session_start_ms,session_end_ms,due_at,day_key,state,created_at,updated_at "
                        + "FROM diary_reminders WHERE pkg=? AND session_start_ms=? LIMIT 1",
                new String[]{pkg, String.valueOf(sessionStart)})) {
            return c.moveToFirst() ? readDiaryReminder(c) : null;
        }
    }

    public List<DiaryReminderState> pendingDiaryReminders() {
        return diaryRemindersInState(DiaryReminderState.PENDING);
    }

    public List<DiaryReminderState> diaryRemindersInState(int state) {
        ArrayList<DiaryReminderState> out = new ArrayList<>();
        try (Cursor c = db.readable().rawQuery(
                "SELECT pkg,session_start_ms,session_end_ms,due_at,day_key,state,created_at,updated_at "
                        + "FROM diary_reminders WHERE state=? ORDER BY due_at",
                new String[]{String.valueOf(state)})) {
            while (c.moveToNext()) out.add(readDiaryReminder(c));
        }
        return out;
    }

    private static DiaryReminderState readDiaryReminder(Cursor c) {
        return new DiaryReminderState(c.getString(0), c.getLong(1), c.getLong(2), c.getLong(3),
                c.getString(4), c.getInt(5), c.getLong(6), c.getLong(7));
    }

    public synchronized void setDiaryReminderState(String pkg, long sessionStart,
                                                   int state, long now) {
        if (pkg == null || pkg.isEmpty() || sessionStart <= 0) return;
        ContentValues cv = new ContentValues();
        cv.put("state", state);
        cv.put("updated_at", now);
        db.writable().update("diary_reminders", cv,
                "pkg=? AND session_start_ms=?",
                new String[]{pkg, String.valueOf(sessionStart)});
    }

    /** 更新状态并把记账日期改到处置当天（跨午夜划掉/写完时用）。 */
    public synchronized void setDiaryReminderStateAndDay(String pkg, long sessionStart,
                                                         int state, String dayKey, long now) {
        if (pkg == null || pkg.isEmpty() || sessionStart <= 0 || dayKey == null) return;
        ContentValues cv = new ContentValues();
        cv.put("state", state);
        cv.put("day_key", dayKey);
        cv.put("updated_at", now);
        db.writable().update("diary_reminders", cv,
                "pkg=? AND session_start_ms=?",
                new String[]{pkg, String.valueOf(sessionStart)});
    }

    /** 取消尚未发出的提醒并释放当天名额（回到游戏、手动写完、关闭开关时用）。 */
    public synchronized List<DiaryReminderState> cancelPendingDiaryReminders(String pkg) {
        ArrayList<DiaryReminderState> out = new ArrayList<>();
        String sql = "SELECT pkg,session_start_ms,session_end_ms,due_at,day_key,state,created_at,updated_at "
                + "FROM diary_reminders WHERE state=?";
        String[] args;
        if (pkg == null || pkg.isEmpty()) {
            args = new String[]{String.valueOf(DiaryReminderState.PENDING)};
        } else {
            sql += " AND pkg=?";
            args = new String[]{String.valueOf(DiaryReminderState.PENDING), pkg};
        }
        try (Cursor c = db.readable().rawQuery(sql, args)) {
            while (c.moveToNext()) out.add(readDiaryReminder(c));
        }
        if (pkg == null || pkg.isEmpty()) {
            db.writable().delete("diary_reminders", "state=?",
                    new String[]{String.valueOf(DiaryReminderState.PENDING)});
        } else {
            db.writable().delete("diary_reminders", "state=? AND pkg=?",
                    new String[]{String.valueOf(DiaryReminderState.PENDING), pkg});
        }
        return out;
    }

    public synchronized void deleteDiaryReminder(String pkg, long sessionStart) {
        if (pkg == null || pkg.isEmpty() || sessionStart <= 0) return;
        db.writable().delete("diary_reminders",
                "pkg=? AND session_start_ms=?",
                new String[]{pkg, String.valueOf(sessionStart)});
    }

    /** 清掉很旧的提醒状态，避免表无限增长；保留最近 90 天足够覆盖“每天一次”判断。 */
    public synchronized void pruneDiaryReminders(long before) {
        db.writable().delete("diary_reminders", "updated_at>0 AND updated_at<?",
                new String[]{String.valueOf(before)});
    }
}
