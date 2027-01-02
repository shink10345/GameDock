package com.dsh.gamedock.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import com.dsh.gamedock.core.DiaryEntry;
import com.dsh.gamedock.core.DiaryReminderState;
import com.dsh.gamedock.core.Game;
import com.dsh.gamedock.core.SessionRow;
import com.dsh.gamedock.core.UpdateEvent;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Calendar;
import java.util.Locale;

/**
 * 本地 SQLite 存储。
 *
 * <p>表结构刻意保持简单，方便用户用任意 SQLite 工具查看/修改：</p>
 * <ul>
 *   <li>games：游戏库识别结果（隐藏、手动加入、渠道、证据）</li>
 *   <li>sessions：每次前台游玩区间，主键 (pkg, start_ms) 天然去重</li>
 *   <li>launches：启动事件，主键 (pkg, ts)</li>
 *   <li>diary_entries：游戏日记，主键 (pkg, session_start_ms)，与 sessions 分开存，
 *       会话行被 REPLACE/合并时不会冲掉日记</li>
 *   <li>diary_reminders：日记结束提醒的待发/已发/已划掉状态，保证去重与进程重启后可恢复</li>
 * </ul>
 */
public final class Db extends SQLiteOpenHelper {

    private static final String NAME = "gamedock.db";
    private static final int VERSION = 14;
    private static volatile Db instance;

    private static final String GAME_COLS =
            "pkg,title,version_name,channel_id,channel_name,channel_source,evidence,confidence,"
                    + "source,hidden,launchable,installed,system_app,added_at,last_played,size_bytes,install_time,"
                    + "version_code,updated_at,previous_version,update_seen,"
                    + "available_version,available_source,available_checked_at,"
                    + "favorite,pinned,tags,note,title_override,channel_override,not_game,"
                    + "ignored_version,platform,external_id,source_device,external_ms,duration_source";

    private final DiaryDao diaryDao;

    private Db(Context context) {
        super(context.getApplicationContext(), NAME, null, VERSION);
        setWriteAheadLoggingEnabled(true);
        this.diaryDao = new DiaryDao(this);
    }

    public static synchronized void init(Context context) {
        if (instance == null) instance = new Db(context);
    }

    public static Db get(Context context) {
        if (instance == null) init(context);
        return instance;
    }

    private DiaryDao diaryDao() {
        return diaryDao;
    }

    SQLiteDatabase readable() {
        return getReadableDatabase();
    }

    SQLiteDatabase writable() {
        return getWritableDatabase();
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE games ("
                + "pkg TEXT PRIMARY KEY,"
                + "title TEXT NOT NULL DEFAULT '',"
                + "version_name TEXT NOT NULL DEFAULT '',"
                + "channel_id TEXT NOT NULL DEFAULT '',"
                + "channel_name TEXT NOT NULL DEFAULT '',"
                + "channel_source TEXT NOT NULL DEFAULT '',"
                + "evidence TEXT NOT NULL DEFAULT '',"
                + "confidence INTEGER NOT NULL DEFAULT 0,"
                + "source INTEGER NOT NULL DEFAULT 0,"
                + "hidden INTEGER NOT NULL DEFAULT 0,"
                + "launchable INTEGER NOT NULL DEFAULT 1,"
                + "installed INTEGER NOT NULL DEFAULT 1,"
                + "system_app INTEGER NOT NULL DEFAULT 0,"
                + "added_at INTEGER NOT NULL DEFAULT 0,"
                + "last_played INTEGER NOT NULL DEFAULT 0,"
                + "size_bytes INTEGER NOT NULL DEFAULT 0,"
                + "install_time INTEGER NOT NULL DEFAULT 0,"
                + "version_code INTEGER NOT NULL DEFAULT 0,"
                + "updated_at INTEGER NOT NULL DEFAULT 0,"
                + "previous_version TEXT NOT NULL DEFAULT '',"
                + "update_seen INTEGER NOT NULL DEFAULT 1,"
                + "available_version TEXT NOT NULL DEFAULT '',"
                + "available_source TEXT NOT NULL DEFAULT '',"
                + "available_checked_at INTEGER NOT NULL DEFAULT 0,"
                + "favorite INTEGER NOT NULL DEFAULT 0,"
                + "pinned INTEGER NOT NULL DEFAULT 0,"
                + "tags TEXT NOT NULL DEFAULT '',"
                + "note TEXT NOT NULL DEFAULT '',"
                + "title_override INTEGER NOT NULL DEFAULT 0,"
                + "channel_override INTEGER NOT NULL DEFAULT 0,"
                + "not_game INTEGER NOT NULL DEFAULT 0,"
                + "ignored_version TEXT NOT NULL DEFAULT '',"
                + "platform TEXT NOT NULL DEFAULT 'android',"
                + "external_id TEXT NOT NULL DEFAULT '',"
                + "source_device TEXT NOT NULL DEFAULT '',"
                + "external_ms INTEGER NOT NULL DEFAULT 0,"
                + "duration_source INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE sessions ("
                + "pkg TEXT NOT NULL,"
                + "start_ms INTEGER NOT NULL,"
                + "end_ms INTEGER NOT NULL DEFAULT 0,"
                + "heartbeat_ms INTEGER NOT NULL DEFAULT 0,"
                + "source INTEGER NOT NULL DEFAULT 0,"
                + "PRIMARY KEY(pkg,start_ms))");
        db.execSQL("CREATE INDEX idx_sessions_start ON sessions(start_ms)");
        db.execSQL("CREATE INDEX idx_sessions_end ON sessions(end_ms)");
        db.execSQL("CREATE TABLE launches ("
                + "pkg TEXT NOT NULL,"
                + "ts INTEGER NOT NULL,"
                + "source INTEGER NOT NULL DEFAULT 0,"
                + "PRIMARY KEY(pkg,ts))");
        db.execSQL("CREATE INDEX idx_launches_ts ON launches(ts)");
        db.execSQL("CREATE TABLE kv (k TEXT PRIMARY KEY, v TEXT)");
        db.execSQL("CREATE TABLE updates ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "pkg TEXT NOT NULL,"
                + "old_version TEXT NOT NULL DEFAULT '',"
                + "new_version TEXT NOT NULL DEFAULT '',"
                + "old_code INTEGER NOT NULL DEFAULT 0,"
                + "new_code INTEGER NOT NULL DEFAULT 0,"
                + "ts INTEGER NOT NULL DEFAULT 0,"
                + "seen INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE INDEX idx_updates_ts ON updates(ts)");
        createDiaryTables(db);
        createNewsTable(db);
    }

    private static void createDiaryTables(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS diary_entries ("
                + "pkg TEXT NOT NULL,"
                + "session_start_ms INTEGER NOT NULL,"
                + "body TEXT NOT NULL DEFAULT '',"
                + "created_at INTEGER NOT NULL DEFAULT 0,"
                + "updated_at INTEGER NOT NULL DEFAULT 0,"
                + "PRIMARY KEY(pkg,session_start_ms))");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_diary_pkg ON diary_entries(pkg)");
        // state: 0 待发，1 已通知，2 已划掉/不用了，3 已写日记。day_key 是游玩结束当天的本地日期。
        db.execSQL("CREATE TABLE IF NOT EXISTS diary_reminders ("
                + "pkg TEXT NOT NULL,"
                + "session_start_ms INTEGER NOT NULL,"
                + "session_end_ms INTEGER NOT NULL DEFAULT 0,"
                + "due_at INTEGER NOT NULL DEFAULT 0,"
                + "day_key TEXT NOT NULL DEFAULT '',"
                + "state INTEGER NOT NULL DEFAULT 0,"
                + "created_at INTEGER NOT NULL DEFAULT 0,"
                + "updated_at INTEGER NOT NULL DEFAULT 0,"
                + "PRIMARY KEY(pkg,session_start_ms))");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_diary_reminders_pkg_day "
                + "ON diary_reminders(pkg,day_key)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_diary_reminders_state_due "
                + "ON diary_reminders(state,due_at)");
    }

    /** 兼容 427 自研版 v10 的 diary 表：搬到 diary_entries 后删除旧表。 */
    private static void migrateLegacyDiary(SQLiteDatabase db) {
        try {
            db.execSQL("INSERT OR IGNORE INTO diary_entries"
                    + "(pkg,session_start_ms,body,created_at,updated_at) "
                    + "SELECT pkg,session_start,text,created_at,updated_at FROM diary");
        } catch (Throwable ignored) {
            // 没有旧 diary 表：全新 v11 库或从未装过自研版。
        }
        try {
            db.execSQL("DROP TABLE IF EXISTS diary");
        } catch (Throwable ignored) {
        }
    }

    private static void createNewsTable(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS news ("
                + "id TEXT PRIMARY KEY,"
                + "pkg TEXT NOT NULL DEFAULT '',"
                + "game TEXT NOT NULL DEFAULT '',"
                + "source TEXT NOT NULL DEFAULT '',"
                + "title TEXT NOT NULL DEFAULT '',"
                + "url TEXT NOT NULL DEFAULT '',"
                + "published_at INTEGER NOT NULL DEFAULT 0,"
                + "fetched_at INTEGER NOT NULL DEFAULT 0,"
                + "read INTEGER NOT NULL DEFAULT 0,"
                + "image_url TEXT NOT NULL DEFAULT '',"
                + "summary TEXT NOT NULL DEFAULT '',"
                + "ai_title TEXT NOT NULL DEFAULT '',"
                + "ai_summary TEXT NOT NULL DEFAULT '',"
                + "extra_images TEXT NOT NULL DEFAULT '')");
        // 资讯按时间倒序查询是热路径，给排序键和包名建索引。
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_news_published ON news(published_at)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_news_pkg ON news(pkg)");
    }

    private static boolean hasColumn(SQLiteDatabase db, String table, String column) {
        try (Cursor c = db.rawQuery("PRAGMA table_info(" + table + ")", null)) {
            while (c.moveToNext()) {
                if (column.equals(c.getString(1))) return true;
            }
        }
        return false;
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 12) {
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_sessions_end ON sessions(end_ms)");
        }
        if (oldVersion < 11) {
            // v11：游戏日记与结束提醒状态。独立建表，不改 sessions 结构；
            // 若旧库来自 427 自研版（v10 的 diary 表），把它搬到 diary_entries 后删表。
            createDiaryTables(db);
            migrateLegacyDiary(db);
        }
        if (oldVersion < 7) {
            // v7 才有资讯表；必须先建表再补索引/列，否则更老版本升级直接失败。
            createNewsTable(db);
        }
        if (oldVersion < 13) {
            // v13：补齐资讯摘要列，并清理旧版抓取用官网轮播图硬凑给多条不同公告的重复封面。
            if (!hasColumn(db, "news", "summary")) {
                db.execSQL("ALTER TABLE news ADD COLUMN summary TEXT NOT NULL DEFAULT ''");
            }
            if (hasColumn(db, "news", "image_url")) {
                db.execSQL("UPDATE news SET image_url='' WHERE id LIKE 'ak:%' AND image_url IN ("
                        + "SELECT image_url FROM news WHERE id LIKE 'ak:%' AND image_url != '' "
                        + "GROUP BY image_url HAVING COUNT(DISTINCT title) > 1)");
            }
        }
        if (oldVersion < 14) {
            // v14：外接 AI 整理结果（标题/摘要）与多图横滑附加图地址。
            if (!hasColumn(db, "news", "ai_title")) {
                db.execSQL("ALTER TABLE news ADD COLUMN ai_title TEXT NOT NULL DEFAULT ''");
            }
            if (!hasColumn(db, "news", "ai_summary")) {
                db.execSQL("ALTER TABLE news ADD COLUMN ai_summary TEXT NOT NULL DEFAULT ''");
            }
            if (!hasColumn(db, "news", "extra_images")) {
                db.execSQL("ALTER TABLE news ADD COLUMN extra_images TEXT NOT NULL DEFAULT ''");
            }
        }
        if (oldVersion < 8) {
            // v8：资讯表补索引（旧库升级路径）。
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_news_published ON news(published_at)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_news_pkg ON news(pkg)");
        }
        if (oldVersion < 9 && !hasColumn(db, "news", "image_url")) {
            // v9：资讯配图地址（头版封面用）。
            db.execSQL("ALTER TABLE news ADD COLUMN image_url TEXT NOT NULL DEFAULT ''");
        }
        if (oldVersion < 6) {
            // PC 板块：平台、外部来源、聚合时长。旧记录一律视为 Android 会话数据。
            db.execSQL("ALTER TABLE games ADD COLUMN platform TEXT NOT NULL DEFAULT 'android'");
            db.execSQL("ALTER TABLE games ADD COLUMN external_id TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE games ADD COLUMN source_device TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE games ADD COLUMN external_ms INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE games ADD COLUMN duration_source INTEGER NOT NULL DEFAULT 0");
        }
        if (oldVersion < 5) {
            db.execSQL("ALTER TABLE games ADD COLUMN ignored_version TEXT NOT NULL DEFAULT ''");
        }
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE games ADD COLUMN favorite INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE games ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE games ADD COLUMN tags TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE games ADD COLUMN note TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE games ADD COLUMN title_override INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE games ADD COLUMN channel_override INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE games ADD COLUMN not_game INTEGER NOT NULL DEFAULT 0");
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE games ADD COLUMN available_version TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE games ADD COLUMN available_source TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE games ADD COLUMN available_checked_at INTEGER NOT NULL DEFAULT 0");
        }
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE games ADD COLUMN version_code INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE games ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE games ADD COLUMN previous_version TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE games ADD COLUMN update_seen INTEGER NOT NULL DEFAULT 1");
            db.execSQL("CREATE TABLE IF NOT EXISTS updates ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "pkg TEXT NOT NULL,"
                    + "old_version TEXT NOT NULL DEFAULT '',"
                    + "new_version TEXT NOT NULL DEFAULT '',"
                    + "old_code INTEGER NOT NULL DEFAULT 0,"
                    + "new_code INTEGER NOT NULL DEFAULT 0,"
                    + "ts INTEGER NOT NULL DEFAULT 0,"
                    + "seen INTEGER NOT NULL DEFAULT 0)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_updates_ts ON updates(ts)");
        }
    }

    // ---------------------------------------------------------------------
    // games
    // ---------------------------------------------------------------------

    public Game findGame(String pkg) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT " + GAME_COLS + " FROM games WHERE pkg=?", new String[]{pkg})) {
            return c.moveToFirst() ? readGame(c) : null;
        }
    }

    public List<Game> allGames() {
        ArrayList<Game> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT " + GAME_COLS + " FROM games ORDER BY last_played DESC, title COLLATE NOCASE", null)) {
            while (c.moveToNext()) out.add(readGame(c));
        }
        return out;
    }

    public Map<String, Game> gameMap() {
        HashMap<String, Game> map = new HashMap<>();
        for (Game g : allGames()) map.put(g.pkg, g);
        return map;
    }

    /** 扫描结果合并：保留用户收藏、标签、标题/渠道覆盖、隐藏/手动状态。 */
    public synchronized void upsertAutoGame(Game g) {
        if (g == null) return;
        upsertAutoGameLocked(getWritableDatabase(), g, findGame(g.pkg), System.currentTimeMillis());
    }

    /** 批量合并扫描结果：单事务写入 + 预加载旧表，避免每款游戏单独开事务。 */
    public synchronized void upsertAutoGames(List<Game> games) {
        if (games == null || games.isEmpty()) return;
        Map<String, Game> existing = gameMap();
        long now = System.currentTimeMillis();
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (Game g : games) {
                if (g == null || g.pkg == null || g.pkg.isEmpty()) continue;
                upsertAutoGameLocked(db, g, existing.get(g.pkg), now);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private void upsertAutoGameLocked(SQLiteDatabase db, Game g, Game old, long now) {
        // 用户明确标记“不是游戏”后，扫描不再把它恢复。
        if (old != null && old.notGame) return;

        ContentValues cv = new ContentValues();
        if (old == null || !old.titleOverride) cv.put("title", g.title);
        if (old == null || !old.channelOverride) {
            cv.put("channel_id", g.channelId);
            cv.put("channel_name", g.channelName);
            cv.put("channel_source", g.channelSource);
        }
        cv.put("version_name", g.versionName);
        cv.put("evidence", g.evidence);
        cv.put("confidence", g.confidence);
        cv.put("launchable", g.launchable ? 1 : 0);
        cv.put("installed", 1);
        cv.put("system_app", g.systemApp ? 1 : 0);
        cv.put("size_bytes", g.sizeBytes);
        cv.put("install_time", g.installTime);
        if (g.versionCode > 0) cv.put("version_code", g.versionCode);
        boolean versionChanged = old != null && old.versionCode > 0 && g.versionCode > 0
                && old.versionCode != g.versionCode;
        if (versionChanged) {
            cv.put("previous_version", old.versionName);
            cv.put("updated_at", now);
            cv.put("update_seen", 0);
        }
        if (old == null) {
            cv.put("pkg", g.pkg);
            cv.put("source", Game.SOURCE_AUTO);
            cv.put("hidden", 0);
            cv.put("update_seen", 1);
            cv.put("added_at", now);
            db.insertWithOnConflict("games", null, cv, SQLiteDatabase.CONFLICT_IGNORE);
        } else {
            // 手动加入的游戏不会被扫描覆盖来源、隐藏状态、加入时间。
            if (old.source == Game.SOURCE_MANUAL) cv.remove("source");
            db.update("games", cv, "pkg=?", new String[]{g.pkg});
            if (versionChanged) {
                insertUpdate(g.pkg, old.versionName, g.versionName,
                        old.versionCode, g.versionCode, now);
            }
        }
    }

    public synchronized void addManualGame(String pkg, String title, boolean launchable) {
        Game old = findGame(pkg);
        ContentValues cv = new ContentValues();
        cv.put("pkg", pkg);
        cv.put("title", title);
        cv.put("source", Game.SOURCE_MANUAL);
        cv.put("hidden", 0);
        cv.put("not_game", 0);
        cv.put("title_override", 1);
        cv.put("installed", 1);
        cv.put("launchable", launchable ? 1 : 0);
        if (old == null) {
            cv.put("added_at", System.currentTimeMillis());
            getWritableDatabase().insertWithOnConflict("games", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
        } else {
            getWritableDatabase().update("games", cv, "pkg=?", new String[]{pkg});
        }
    }

    public synchronized void setHidden(String pkg, boolean hidden) {
        ContentValues cv = new ContentValues();
        cv.put("hidden", hidden ? 1 : 0);
        // 用户主动恢复过、且不再被自动识别的游戏，转为手动收藏，避免下次扫描再次隐藏。
        if (!hidden) {
            cv.put("source", Game.SOURCE_MANUAL);
            cv.put("not_game", 0);
        }
        getWritableDatabase().update("games", cv, "pkg=?", new String[]{pkg});
    }

    public synchronized void markMissing(ArrayList<String> installedPkgs) {
        // 扫描失败时可能拿到空列表；此时不能把整个游戏库标记为已卸载。
        if (installedPkgs == null || installedPkgs.isEmpty()) return;
        // 不用 NOT IN (?,?...)：已装应用超 999 个时，Android 8-10 的 SQLite 会因变量上限直接崩。
        java.util.HashSet<String> present = new java.util.HashSet<>(installedPkgs);
        SQLiteDatabase db = getWritableDatabase();
        ArrayList<String> missing = new ArrayList<>();
        try (Cursor c = db.rawQuery(
                "SELECT pkg FROM games WHERE platform=? AND installed=1",
                new String[]{Game.PLATFORM_ANDROID})) {
            while (c.moveToNext()) {
                String pkg = c.getString(0);
                if (!present.contains(pkg)) missing.add(pkg);
            }
        }
        if (missing.isEmpty()) return;
        db.beginTransaction();
        try {
            ContentValues cv = new ContentValues();
            cv.put("installed", 0);
            for (String pkg : missing) {
                db.update("games", cv, "pkg=? AND platform=?",
                        new String[]{pkg, Game.PLATFORM_ANDROID});
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public synchronized void touchLastPlayed(String pkg, long ts) {
        getWritableDatabase().execSQL(
                "UPDATE games SET last_played=MAX(last_played,?) WHERE pkg=?", new Object[]{ts, pkg});
    }

    public List<Game> hiddenGames() {
        ArrayList<Game> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT " + GAME_COLS + " FROM games WHERE hidden=1 AND installed=1 ORDER BY title COLLATE NOCASE",
                null)) {
            while (c.moveToNext()) out.add(readGame(c));
        }
        return out;
    }

    private static Game readGame(Cursor c) {
        Game g = new Game(c.getString(0));
        g.title = c.getString(1);
        g.versionName = c.getString(2);
        g.channelId = c.getString(3);
        g.channelName = c.getString(4);
        g.channelSource = c.getString(5);
        g.evidence = c.getString(6);
        g.confidence = c.getInt(7);
        g.source = c.getInt(8);
        g.hidden = c.getInt(9) != 0;
        g.launchable = c.getInt(10) != 0;
        g.installed = c.getInt(11) != 0;
        g.systemApp = c.getInt(12) != 0;
        g.addedAt = c.getLong(13);
        g.lastPlayed = c.getLong(14);
        g.sizeBytes = c.getLong(15);
        g.installTime = c.getLong(16);
        g.versionCode = c.getLong(17);
        g.updatedAt = c.getLong(18);
        g.previousVersionName = c.getString(19);
        g.updateSeen = c.getInt(20) != 0;
        g.availableVersion = c.getString(21);
        g.availableSource = c.getString(22);
        g.availableCheckedAt = c.getLong(23);
        g.favorite = c.getInt(24) != 0;
        g.pinned = c.getInt(25) != 0;
        g.tags = c.getString(26);
        g.note = c.getString(27);
        g.titleOverride = c.getInt(28) != 0;
        g.channelOverride = c.getInt(29) != 0;
        g.notGame = c.getInt(30) != 0;
        g.ignoredVersion = c.getString(31);
        g.platform = c.getString(32);
        g.externalId = c.getString(33);
        g.sourceDevice = c.getString(34);
        g.externalMs = c.getLong(35);
        g.durationSource = c.getInt(36);
        if (g.platform == null || g.platform.isEmpty()) g.platform = Game.PLATFORM_ANDROID;
        return g;
    }

    public synchronized void updateAvailable(String pkg, String version, String source, long checkedAt) {
        ContentValues cv = new ContentValues();
        cv.put("available_version", version == null ? "" : version);
        cv.put("available_source", source == null ? "" : source);
        cv.put("available_checked_at", checkedAt);
        getWritableDatabase().update("games", cv, "pkg=?", new String[]{pkg});
    }

    public synchronized void clearAvailable() {
        ContentValues cv = new ContentValues();
        cv.put("available_version", "");
        cv.put("available_source", "");
        cv.put("available_checked_at", 0);
        getWritableDatabase().update("games", cv, null, null);
    }

    public synchronized void ignoreAvailableVersion(String pkg, String version) {
        ContentValues cv = new ContentValues();
        cv.put("ignored_version", version == null ? "" : version);
        getWritableDatabase().update("games", cv, "pkg=?", new String[]{pkg});
    }

    public synchronized void clearIgnoredVersion(String pkg) {
        ContentValues cv = new ContentValues();
        cv.put("ignored_version", "");
        getWritableDatabase().update("games", cv, "pkg=?", new String[]{pkg});
    }

    public synchronized void setFavorite(String pkg, boolean favorite) {
        ContentValues cv = new ContentValues();
        cv.put("favorite", favorite ? 1 : 0);
        getWritableDatabase().update("games", cv, "pkg=?", new String[]{pkg});
    }

    public synchronized void setFavoriteBatch(Collection<String> pkgs, boolean favorite) {
        if (pkgs == null || pkgs.isEmpty()) return;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues cv = new ContentValues();
            cv.put("favorite", favorite ? 1 : 0);
            for (String pkg : pkgs) db.update("games", cv, "pkg=?", new String[]{pkg});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public synchronized void addTagsBatch(Collection<String> pkgs, String rawTags) {
        if (pkgs == null || pkgs.isEmpty()) return;
        LinkedHashSet<String> add = new LinkedHashSet<>();
        if (rawTags != null) {
            for (String part : rawTags.split("[,，;；]")) {
                String t = part.trim();
                if (!t.isEmpty()) add.add(t);
            }
        }
        if (add.isEmpty()) return;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (String pkg : pkgs) {
                String existing = "";
                try (Cursor c = db.rawQuery("SELECT tags FROM games WHERE pkg=?", new String[]{pkg})) {
                    if (c.moveToFirst()) existing = c.getString(0);
                }
                LinkedHashSet<String> merged = new LinkedHashSet<>();
                if (existing != null) {
                    for (String part : existing.split("[,，;；]")) {
                        String t = part.trim();
                        if (!t.isEmpty()) merged.add(t);
                    }
                }
                merged.addAll(add);
                ContentValues cv = new ContentValues();
                cv.put("tags", String.join(", ", merged));
                db.update("games", cv, "pkg=?", new String[]{pkg});
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public synchronized void hideBatch(Collection<String> pkgs) {
        if (pkgs == null || pkgs.isEmpty()) return;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues cv = new ContentValues();
            cv.put("hidden", 1);
            for (String pkg : pkgs) db.update("games", cv, "pkg=?", new String[]{pkg});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public synchronized void setPinned(String pkg, boolean pinned) {
        ContentValues cv = new ContentValues();
        cv.put("pinned", pinned ? 1 : 0);
        getWritableDatabase().update("games", cv, "pkg=?", new String[]{pkg});
    }

    public synchronized void updateMeta(String pkg, String title, String tags, String note,
                                        String channelName, boolean favorite, boolean pinned,
                                        boolean titleOverride, boolean channelOverride) {
        ContentValues cv = new ContentValues();
        cv.put("title", title == null ? "" : title.trim());
        cv.put("tags", tags == null ? "" : tags.trim());
        cv.put("note", note == null ? "" : note.trim());
        cv.put("favorite", favorite ? 1 : 0);
        cv.put("pinned", pinned ? 1 : 0);
        cv.put("title_override", titleOverride ? 1 : 0);
        if (channelName != null) {
            cv.put("channel_name", channelName.trim());
            cv.put("channel_override", channelOverride ? 1 : 0);
        }
        getWritableDatabase().update("games", cv, "pkg=?", new String[]{pkg});
    }

    public synchronized void resetOverrides(String pkg) {
        ContentValues cv = new ContentValues();
        cv.put("title_override", 0);
        cv.put("channel_override", 0);
        getWritableDatabase().update("games", cv, "pkg=?", new String[]{pkg});
    }

    public synchronized void markNotGame(String pkg) {
        ContentValues cv = new ContentValues();
        cv.put("hidden", 1);
        cv.put("not_game", 1);
        cv.put("source", Game.SOURCE_MANUAL);
        getWritableDatabase().update("games", cv, "pkg=?", new String[]{pkg});
    }

    private void insertUpdate(String pkg, String oldVersion, String newVersion,
                              long oldCode, long newCode, long ts) {
        ContentValues cv = new ContentValues();
        cv.put("pkg", pkg);
        cv.put("old_version", oldVersion == null ? "" : oldVersion);
        cv.put("new_version", newVersion == null ? "" : newVersion);
        cv.put("old_code", oldCode);
        cv.put("new_code", newCode);
        cv.put("ts", ts);
        cv.put("seen", 0);
        getWritableDatabase().insert("updates", null, cv);
    }

    /** 系统包更新/周期校验使用：版本变化时记录事件并返回。 */
    public synchronized UpdateEvent recordVersionChange(String pkg, long newCode, String newName, long now) {
        if (pkg == null || newCode <= 0) return null;
        Game old = findGame(pkg);
        if (old == null) return null;
        long oldCode = old.versionCode;
        ContentValues cv = new ContentValues();
        cv.put("version_code", newCode);
        if (newName != null && !newName.isEmpty()) cv.put("version_name", newName);
        if (oldCode > 0 && oldCode != newCode) {
            cv.put("previous_version", old.versionName);
            cv.put("updated_at", now);
            cv.put("update_seen", 0);
        }
        getWritableDatabase().update("games", cv, "pkg=?", new String[]{pkg});
        if (oldCode > 0 && oldCode != newCode) {
            insertUpdate(pkg, old.versionName, newName, oldCode, newCode, now);
            UpdateEvent event = new UpdateEvent();
            event.pkg = pkg;
            event.oldVersion = old.versionName;
            event.newVersion = newName == null ? "" : newName;
            event.oldCode = oldCode;
            event.newCode = newCode;
            event.ts = now;
            event.seen = false;
            event.game = findGame(pkg);
            return event;
        }
        return null;
    }

    /** QA/演示用：不改变真实安装版本，只生成一条“已更新”提示。 */
    public synchronized UpdateEvent recordSimulatedUpdate(String pkg, long now) {
        Game old = findGame(pkg);
        if (old == null) return null;
        String newName = (old.versionName == null || old.versionName.isEmpty())
                ? "演示版本" : old.versionName + " (演示)";
        ContentValues cv = new ContentValues();
        cv.put("previous_version", old.versionName);
        cv.put("updated_at", now);
        cv.put("update_seen", 0);
        getWritableDatabase().update("games", cv, "pkg=?", new String[]{pkg});
        insertUpdate(pkg, old.versionName, newName, old.versionCode, old.versionCode, now);
        UpdateEvent event = new UpdateEvent();
        event.pkg = pkg;
        event.oldVersion = old.versionName;
        event.newVersion = newName;
        event.oldCode = old.versionCode;
        event.newCode = old.versionCode;
        event.ts = now;
        event.seen = false;
        event.game = findGame(pkg);
        return event;
    }

    public synchronized void markUpdateSeen(String pkg) {
        ContentValues cv = new ContentValues();
        cv.put("update_seen", 1);
        getWritableDatabase().update("games", cv, "pkg=?", new String[]{pkg});
        getWritableDatabase().execSQL("UPDATE updates SET seen=1 WHERE pkg=?", new Object[]{pkg});
    }

    public int pendingUpdateCount() {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(DISTINCT u.pkg) FROM updates u "
                        + "JOIN games g ON g.pkg=u.pkg "
                        + "WHERE u.seen=0 AND g.hidden=0 AND g.installed=1", null)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    public List<UpdateEvent> updates(int limit) {
        ArrayList<UpdateEvent> out = new ArrayList<>();
        Map<String, Game> games = gameMap();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,pkg,old_version,new_version,old_code,new_code,ts,seen "
                        + "FROM updates ORDER BY ts DESC LIMIT ?", new String[]{String.valueOf(limit)})) {
            while (c.moveToNext()) {
                UpdateEvent e = new UpdateEvent();
                e.id = c.getLong(0);
                e.pkg = c.getString(1);
                e.oldVersion = c.getString(2);
                e.newVersion = c.getString(3);
                e.oldCode = c.getLong(4);
                e.newCode = c.getLong(5);
                e.ts = c.getLong(6);
                e.seen = c.getInt(7) != 0;
                e.game = games.get(e.pkg);
                out.add(e);
            }
        }
        return out;
    }

    public synchronized void markAllUpdatesSeen() {
        getWritableDatabase().execSQL("UPDATE games SET update_seen=1 WHERE update_seen=0");
        getWritableDatabase().execSQL("UPDATE updates SET seen=1 WHERE seen=0");
    }

    /** 清空更新历史；不影响游戏库与时长/启动记录。 */
    public synchronized void clearUpdates() {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.execSQL("DELETE FROM updates");
            db.execSQL("UPDATE games SET updated_at=0, previous_version='', update_seen=1");
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public UpdateEvent latestUpdate(String pkg) {
        if (pkg == null || pkg.isEmpty()) return null;
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,pkg,old_version,new_version,old_code,new_code,ts,seen "
                        + "FROM updates WHERE pkg=? ORDER BY ts DESC LIMIT 1",
                new String[]{pkg})) {
            if (!c.moveToFirst()) return null;
            UpdateEvent e = new UpdateEvent();
            e.id = c.getLong(0);
            e.pkg = c.getString(1);
            e.oldVersion = c.getString(2);
            e.newVersion = c.getString(3);
            e.oldCode = c.getLong(4);
            e.newCode = c.getLong(5);
            e.ts = c.getLong(6);
            e.seen = c.getInt(7) != 0;
            e.game = findGame(pkg);
            return e;
        }
    }

    // ---------------------------------------------------------------------
    // sessions
    // ---------------------------------------------------------------------

    /** 开始一段实时游玩；同一开始时间重复写入会覆盖为进行中。 */
    public synchronized void openSession(String pkg, long start, long now) {
        ContentValues cv = new ContentValues();
        cv.put("pkg", pkg);
        cv.put("start_ms", start);
        cv.put("end_ms", 0);
        cv.put("heartbeat_ms", now);
        cv.put("source", 0);
        getWritableDatabase().insertWithOnConflict("sessions", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public synchronized void closeSession(String pkg, long start, long end) {
        if (end <= start) end = start;
        ContentValues cv = new ContentValues();
        cv.put("end_ms", end);
        cv.put("heartbeat_ms", end);
        getWritableDatabase().update("sessions", cv, "pkg=? AND start_ms=?",
                new String[]{pkg, String.valueOf(start)});
    }

    public synchronized void deleteSession(String pkg, long start) {
        SQLiteDatabase db = getWritableDatabase();
        String[] args = new String[]{pkg, String.valueOf(start)};
        db.beginTransaction();
        try {
            db.delete("sessions", "pkg=? AND start_ms=?", args);
            // 会话被丢弃（误触/异常）时，对应日记与待提醒也一起清掉，不留孤儿。
            db.delete("diary_entries", "pkg=? AND session_start_ms=?", args);
            db.delete("diary_reminders", "pkg=? AND session_start_ms=?", args);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public synchronized void heartbeat(String pkg, long start, long now) {
        ContentValues cv = new ContentValues();
        cv.put("heartbeat_ms", now);
        getWritableDatabase().update("sessions", cv, "pkg=? AND start_ms=? AND end_ms=0",
                new String[]{pkg, String.valueOf(start)});
    }

    /** 进程被杀后，把心跳过期的“进行中”记录按最后心跳时间收尾。 */
    public synchronized void closeStale(long now, long staleMs) {
        getWritableDatabase().execSQL(
                "UPDATE sessions SET end_ms=CASE WHEN heartbeat_ms>start_ms THEN heartbeat_ms ELSE start_ms END "
                        + "WHERE end_ms=0 AND heartbeat_ms>0 AND heartbeat_ms < ?",
                new Object[]{now - staleMs});
    }

    /**
     * 历史回填：只有与已有记录不重叠时才插入，避免与实时记录重复计时。
     * 历史数据以 event 时间戳为准，因此可与实时记录主键合并。
     *
     * @return true 表示真正插入了一条新记录
     */
    public synchronized boolean insertBackfillSession(String pkg, long start, long end) {
        // 与实时记录同一套规则：< 30 秒视为误触，不写入历史。
        if (end - start < Prefs.get().ignoreMs()) return false;
        SQLiteDatabase db = getWritableDatabase();
        String startPlus = String.valueOf(start + 2000L);
        try (Cursor c = db.rawQuery(
                "SELECT 1 FROM sessions WHERE pkg=? AND start_ms<? "
                        + "AND ((end_ms>0 AND end_ms>?) OR (end_ms=0 AND heartbeat_ms>?)) LIMIT 1",
                new String[]{pkg, String.valueOf(end - 2000L), startPlus, startPlus})) {
            if (c.moveToFirst()) return false;
        }
        ContentValues cv = new ContentValues();
        cv.put("pkg", pkg);
        cv.put("start_ms", start);
        cv.put("end_ms", end);
        cv.put("heartbeat_ms", end);
        cv.put("source", 1);
        return db.insertWithOnConflict("sessions", null, cv, SQLiteDatabase.CONFLICT_IGNORE) > 0;
    }

    public List<SessionRow> activeSessions() {
        ArrayList<SessionRow> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT pkg,start_ms,end_ms,heartbeat_ms FROM sessions WHERE end_ms=0 ORDER BY start_ms DESC", null)) {
            while (c.moveToNext()) out.add(new SessionRow(c.getString(0), c.getLong(1), c.getLong(2), c.getLong(3)));
        }
        return out;
    }

    /** 最近一次游玩的包名（不限时间窗口，用于「继续游玩」续上）。 */
    public String latestSessionPkg() {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT pkg FROM sessions ORDER BY start_ms DESC LIMIT 1", null)) {
            if (c.moveToNext()) return c.getString(0);
        } catch (Throwable ignored) {
        }
        return null;
    }

    public List<SessionRow> sessionsBetween(long from, long to) {
        ArrayList<SessionRow> out = new ArrayList<>();
        String sql = "SELECT pkg,start_ms,end_ms,heartbeat_ms FROM sessions "
                + "WHERE start_ms<? AND (end_ms>? OR (end_ms=0 AND heartbeat_ms>?)) ORDER BY start_ms";
        try (Cursor c = getReadableDatabase().rawQuery(sql,
                new String[]{String.valueOf(to), String.valueOf(from), String.valueOf(from)})) {
            while (c.moveToNext()) out.add(new SessionRow(c.getString(0), c.getLong(1), c.getLong(2), c.getLong(3)));
        }
        return out;
    }

    /** 某款游戏在时间窗内的会话（详情页 7 天趋势用，走主键前缀 pkg 过滤）。 */
    public List<SessionRow> sessionsBetweenForPkg(String pkg, long from, long to) {
        ArrayList<SessionRow> out = new ArrayList<>();
        if (pkg == null || pkg.isEmpty()) return out;
        String sql = "SELECT pkg,start_ms,end_ms,heartbeat_ms FROM sessions "
                + "WHERE pkg=? AND start_ms<? AND (end_ms>? OR (end_ms=0 AND heartbeat_ms>?)) ORDER BY start_ms";
        try (Cursor c = getReadableDatabase().rawQuery(sql,
                new String[]{pkg, String.valueOf(to), String.valueOf(from), String.valueOf(from)})) {
            while (c.moveToNext()) out.add(new SessionRow(c.getString(0), c.getLong(1), c.getLong(2), c.getLong(3)));
        }
        return out;
    }

    /** 全部游玩区间（含进行中的），截图按时间归组用。 */
    public List<SessionRow> allSessions() {
        ArrayList<SessionRow> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT pkg,start_ms,end_ms,heartbeat_ms FROM sessions "
                        + "WHERE end_ms>0 OR heartbeat_ms>0 ORDER BY start_ms", null)) {
            while (c.moveToNext()) out.add(new SessionRow(c.getString(0), c.getLong(1), c.getLong(2), c.getLong(3)));
        }
        return out;
    }

    public List<SessionRow> recentSessions(String pkg, int limit) {
        ArrayList<SessionRow> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT pkg,start_ms,end_ms,heartbeat_ms FROM sessions WHERE pkg=? ORDER BY start_ms DESC LIMIT ?",
                new String[]{pkg, String.valueOf(limit)})) {
            while (c.moveToNext()) out.add(new SessionRow(c.getString(0), c.getLong(1), c.getLong(2), c.getLong(3)));
        }
        return out;
    }

    public long totalPlayed(String pkg, long now) {
        // 聚合在 SQLite 内完成，避免会话很多时逐行把数据搬到 Java。
        String sql = "SELECT COALESCE(SUM(MAX(0,"
                + " (CASE WHEN end_ms>0 THEN end_ms"
                + " ELSE MIN(MAX(heartbeat_ms,start_ms),?) END) - start_ms)),0)"
                + " FROM sessions WHERE pkg=? AND (end_ms>0 OR heartbeat_ms>0)";
        try (Cursor c = getReadableDatabase().rawQuery(sql,
                new String[]{String.valueOf(now), pkg})) {
            return c.moveToFirst() ? c.getLong(0) : 0L;
        }
    }

    public long todayTotalMs() {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        long dayStart = cal.getTimeInMillis();
        long now = System.currentTimeMillis();
        String effectiveEnd = "(CASE WHEN s.end_ms>0 THEN s.end_ms"
                + " ELSE MIN(MAX(s.heartbeat_ms,s.start_ms),?) END)";
        // 与统计页口径一致：仅统计已安装且未隐藏的 Android 游戏。
        String sql = "SELECT COALESCE(SUM(MAX(0,"
                + " MIN(" + effectiveEnd + ",?) - MAX(s.start_ms,?))),0)"
                + " FROM sessions s JOIN games g ON g.pkg=s.pkg"
                + " WHERE g.installed=1 AND g.hidden=0 AND g.platform<>?"
                + " AND s.start_ms<? AND (s.end_ms>? OR (s.end_ms=0 AND s.heartbeat_ms>?))";
        String dayStr = String.valueOf(dayStart);
        String nowStr = String.valueOf(now);
        try (Cursor c = getReadableDatabase().rawQuery(sql,
                new String[]{nowStr, nowStr, dayStr, Game.PLATFORM_PC, nowStr, dayStr, dayStr})) {
            return c.moveToFirst() ? c.getLong(0) : 0L;
        }
    }

    public long firstRecorded() {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT MIN(start_ms) FROM sessions", null)) {
            return c.moveToFirst() ? c.getLong(0) : 0;
        }
    }

    private static final long MAX_SESSION_MS = 6 * 3600_000L;

    private static final String ANOMALY_WHERE =
            "(end_ms>0 AND (end_ms<=start_ms OR end_ms-start_ms>?))"
                    + " OR (end_ms=0 AND ((heartbeat_ms>0 AND heartbeat_ms<?)"
                    + " OR (heartbeat_ms<=0 AND start_ms<?)))";

    public int anomalyCount() {
        long cutoff = System.currentTimeMillis() - 10 * 60_000L;
        String cut = String.valueOf(cutoff);
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM sessions WHERE " + ANOMALY_WHERE,
                new String[]{String.valueOf(MAX_SESSION_MS), cut, cut})) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    /** 删除异常游玩记录：负时长/超 6 小时/超过 10 分钟无心跳的孤儿记录（不影响仍在游玩的会话）。 */
    public synchronized int deleteAnomalies() {
        long cutoff = System.currentTimeMillis() - 10 * 60_000L;
        String cut = String.valueOf(cutoff);
        String[] args = new String[]{String.valueOf(MAX_SESSION_MS), cut, cut};
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            int deleted = db.delete("sessions", ANOMALY_WHERE, args);
            if (deleted > 0) {
                db.execSQL("DELETE FROM diary_entries WHERE NOT EXISTS ("
                        + "SELECT 1 FROM sessions WHERE sessions.pkg=diary_entries.pkg "
                        + "AND sessions.start_ms=diary_entries.session_start_ms)");
                db.execSQL("DELETE FROM diary_reminders WHERE state=0 AND NOT EXISTS ("
                        + "SELECT 1 FROM sessions WHERE sessions.pkg=diary_reminders.pkg "
                        + "AND sessions.start_ms=diary_reminders.session_start_ms)");
            }
            db.setTransactionSuccessful();
            return deleted;
        } finally {
            db.endTransaction();
        }
    }

    public int gameCount() {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM games", null)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    public int totalSessionCount() {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM sessions", null)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    public int totalLaunchCount() {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM launches", null)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    // ---------------------------------------------------------------------
    // 游戏日记
    // ---------------------------------------------------------------------

    /** 某款游戏的全部会话（升序），日记时间线计算里程碑用。 */
    public List<SessionRow> sessionsForPkg(String pkg) {
        ArrayList<SessionRow> out = new ArrayList<>();
        if (pkg == null || pkg.isEmpty()) return out;
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT pkg,start_ms,end_ms,heartbeat_ms FROM sessions "
                        + "WHERE pkg=? ORDER BY start_ms",
                new String[]{pkg})) {
            while (c.moveToNext()) {
                out.add(new SessionRow(c.getString(0), c.getLong(1), c.getLong(2), c.getLong(3)));
            }
        }
        return out;
    }

    public SessionRow findSession(String pkg, long start) {
        if (pkg == null || pkg.isEmpty() || start <= 0) return null;
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT pkg,start_ms,end_ms,heartbeat_ms FROM sessions "
                        + "WHERE pkg=? AND start_ms=? LIMIT 1",
                new String[]{pkg, String.valueOf(start)})) {
            return c.moveToFirst()
                    ? new SessionRow(c.getString(0), c.getLong(1), c.getLong(2), c.getLong(3))
                    : null;
        }
    }

    // 游戏日记与提醒状态：实现在 DiaryDao，这里保留原有入口。

    public List<DiaryEntry> diaryEntries(String pkg) {
        return diaryDao().diaryEntries(pkg);
    }

    public DiaryEntry diaryEntry(String pkg, long sessionStart) {
        return diaryDao().diaryEntry(pkg, sessionStart);
    }

    public int diaryCount(String pkg) {
        return diaryDao().diaryCount(pkg);
    }

    public synchronized boolean upsertDiaryEntry(String pkg, long sessionStart,
                                                 String body, long now) {
        return diaryDao().upsertDiaryEntry(pkg, sessionStart, body, now);
    }

    public synchronized int deleteDiaryEntry(String pkg, long sessionStart) {
        return diaryDao().deleteDiaryEntry(pkg, sessionStart);
    }

    public synchronized DiaryReminderState reserveDiaryReminder(
            String pkg, long sessionStart, long sessionEnd, long dueAt,
            String dayKey, long now) {
        return diaryDao().reserveDiaryReminder(pkg, sessionStart, sessionEnd, dueAt, dayKey, now);
    }

    public DiaryReminderState diaryReminder(String pkg, long sessionStart) {
        return diaryDao().diaryReminder(pkg, sessionStart);
    }

    public List<DiaryReminderState> pendingDiaryReminders() {
        return diaryDao().pendingDiaryReminders();
    }

    public List<DiaryReminderState> diaryRemindersInState(int state) {
        return diaryDao().diaryRemindersInState(state);
    }

    public synchronized void setDiaryReminderState(String pkg, long sessionStart,
                                                   int state, long now) {
        diaryDao().setDiaryReminderState(pkg, sessionStart, state, now);
    }

    public synchronized void setDiaryReminderStateAndDay(String pkg, long sessionStart,
                                                         int state, String dayKey, long now) {
        diaryDao().setDiaryReminderStateAndDay(pkg, sessionStart, state, dayKey, now);
    }

    public synchronized List<DiaryReminderState> cancelPendingDiaryReminders(String pkg) {
        return diaryDao().cancelPendingDiaryReminders(pkg);
    }

    public synchronized void deleteDiaryReminder(String pkg, long sessionStart) {
        diaryDao().deleteDiaryReminder(pkg, sessionStart);
    }

    public synchronized void pruneDiaryReminders(long before) {
        diaryDao().pruneDiaryReminders(before);
    }


    // ---------------------------------------------------------------------
    // backup / export
    // ---------------------------------------------------------------------

    public String exportJson() {
        try {
            JSONObject root = new JSONObject();
            root.put("app", "GameDock");
            root.put("schema", 7);
            root.put("exported_at", System.currentTimeMillis());
            JSONArray games = new JSONArray();
            try (Cursor c = getReadableDatabase().rawQuery(
                    "SELECT " + GAME_COLS + " FROM games ORDER BY added_at", null)) {
                while (c.moveToNext()) {
                    Game g = readGame(c);
                    JSONObject o = new JSONObject();
                    o.put("pkg", g.pkg);
                    o.put("title", g.title);
                    o.put("version_name", g.versionName);
                    o.put("channel_id", g.channelId);
                    o.put("channel_name", g.channelName);
                    o.put("channel_source", g.channelSource);
                    o.put("evidence", g.evidence);
                    o.put("confidence", g.confidence);
                    o.put("source", g.source);
                    o.put("hidden", g.hidden);
                    o.put("launchable", g.launchable);
                    o.put("installed", g.installed);
                    o.put("system_app", g.systemApp);
                    o.put("added_at", g.addedAt);
                    o.put("last_played", g.lastPlayed);
                    o.put("size_bytes", g.sizeBytes);
                    o.put("install_time", g.installTime);
                    o.put("version_code", g.versionCode);
                    o.put("updated_at", g.updatedAt);
                    o.put("previous_version", g.previousVersionName);
                    o.put("update_seen", g.updateSeen);
                    o.put("available_version", g.availableVersion);
                    o.put("available_source", g.availableSource);
                    o.put("available_checked_at", g.availableCheckedAt);
                    o.put("favorite", g.favorite);
                    o.put("pinned", g.pinned);
                    o.put("tags", g.tags);
                    o.put("note", g.note);
                    o.put("title_override", g.titleOverride);
                    o.put("channel_override", g.channelOverride);
                    o.put("not_game", g.notGame);
                    o.put("ignored_version", g.ignoredVersion);
                    o.put("platform", g.platform);
                    o.put("external_id", g.externalId);
                    o.put("source_device", g.sourceDevice);
                    o.put("external_ms", g.externalMs);
                    o.put("duration_source", g.durationSource);
                    games.put(o);
                }
            }
            root.put("games", games);

            JSONArray sessions = new JSONArray();
            try (Cursor c = getReadableDatabase().rawQuery(
                    "SELECT pkg,start_ms,end_ms,heartbeat_ms,source FROM sessions ORDER BY start_ms", null)) {
                while (c.moveToNext()) {
                    JSONObject o = new JSONObject();
                    o.put("pkg", c.getString(0));
                    o.put("start_ms", c.getLong(1));
                    o.put("end_ms", c.getLong(2));
                    o.put("heartbeat_ms", c.getLong(3));
                    o.put("source", c.getInt(4));
                    sessions.put(o);
                }
            }
            root.put("sessions", sessions);

            JSONArray launches = new JSONArray();
            try (Cursor c = getReadableDatabase().rawQuery(
                    "SELECT pkg,ts,source FROM launches ORDER BY ts", null)) {
                while (c.moveToNext()) {
                    JSONObject o = new JSONObject();
                    o.put("pkg", c.getString(0));
                    o.put("ts", c.getLong(1));
                    o.put("source", c.getInt(2));
                    launches.put(o);
                }
            }
            root.put("launches", launches);

            JSONArray updates = new JSONArray();
            try (Cursor c = getReadableDatabase().rawQuery(
                    "SELECT pkg,old_version,new_version,old_code,new_code,ts,seen "
                            + "FROM updates ORDER BY ts", null)) {
                while (c.moveToNext()) {
                    JSONObject o = new JSONObject();
                    o.put("pkg", c.getString(0));
                    o.put("old_version", c.getString(1));
                    o.put("new_version", c.getString(2));
                    o.put("old_code", c.getLong(3));
                    o.put("new_code", c.getLong(4));
                    o.put("ts", c.getLong(5));
                    o.put("seen", c.getInt(6) != 0);
                    updates.put(o);
                }
            }
            root.put("updates", updates);

            JSONArray diary = new JSONArray();
            try (Cursor c = getReadableDatabase().rawQuery(
                    "SELECT pkg,session_start_ms,body,created_at,updated_at "
                            + "FROM diary_entries ORDER BY pkg,session_start_ms", null)) {
                while (c.moveToNext()) {
                    JSONObject o = new JSONObject();
                    o.put("pkg", c.getString(0));
                    o.put("session_start_ms", c.getLong(1));
                    o.put("body", c.getString(2));
                    o.put("created_at", c.getLong(3));
                    o.put("updated_at", c.getLong(4));
                    diary.put(o);
                }
            }
            root.put("diary_entries", diary);
            return root.toString(2);
        } catch (Throwable t) {
            com.dsh.gamedock.core.ErrorLog.record("Db.exportJson", t);
            return null;
        }
    }

    public synchronized int importJson(String json) throws Exception {
        JSONObject root = new JSONObject(json);
        if (!"GameDock".equals(root.optString("app"))) {
            throw new IllegalArgumentException("不是 GameDock 备份");
        }
        if (root.optInt("schema", 4) > 7) {
            throw new IllegalArgumentException("备份来自更高版本");
        }
        JSONArray games = root.optJSONArray("games");
        JSONArray sessions = root.optJSONArray("sessions");
        JSONArray launches = root.optJSONArray("launches");
        JSONArray updates = root.optJSONArray("updates");
        // schema 7 起才有日记；旧备份没有这个字段时按空日记恢复，不残留当前日记。
        JSONArray diary = root.optJSONArray("diary_entries");
        if (games == null) throw new IllegalArgumentException("备份缺少游戏库");

        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("games", null, null);
            db.delete("sessions", null, null);
            db.delete("launches", null, null);
            db.delete("updates", null, null);
            db.delete("diary_entries", null, null);
            db.delete("diary_reminders", null, null);
            for (int i = 0; i < games.length(); i++) {
                JSONObject o = games.getJSONObject(i);
                ContentValues cv = new ContentValues();
                cv.put("pkg", o.getString("pkg"));
                cv.put("title", o.optString("title"));
                cv.put("version_name", o.optString("version_name"));
                cv.put("channel_id", o.optString("channel_id"));
                cv.put("channel_name", o.optString("channel_name"));
                cv.put("channel_source", o.optString("channel_source"));
                cv.put("evidence", o.optString("evidence"));
                cv.put("confidence", o.optInt("confidence"));
                cv.put("source", o.optInt("source"));
                cv.put("hidden", o.optBoolean("hidden") ? 1 : 0);
                cv.put("launchable", o.optBoolean("launchable", true) ? 1 : 0);
                cv.put("installed", o.optBoolean("installed", true) ? 1 : 0);
                cv.put("system_app", o.optBoolean("system_app") ? 1 : 0);
                cv.put("added_at", o.optLong("added_at"));
                cv.put("last_played", o.optLong("last_played"));
                cv.put("size_bytes", o.optLong("size_bytes"));
                cv.put("install_time", o.optLong("install_time"));
                cv.put("version_code", o.optLong("version_code"));
                cv.put("updated_at", o.optLong("updated_at"));
                cv.put("previous_version", o.optString("previous_version"));
                cv.put("update_seen", o.optBoolean("update_seen", true) ? 1 : 0);
                cv.put("available_version", o.optString("available_version"));
                cv.put("available_source", o.optString("available_source"));
                cv.put("available_checked_at", o.optLong("available_checked_at"));
                cv.put("favorite", o.optBoolean("favorite") ? 1 : 0);
                cv.put("pinned", o.optBoolean("pinned") ? 1 : 0);
                cv.put("tags", o.optString("tags"));
                cv.put("note", o.optString("note"));
                cv.put("title_override", o.optBoolean("title_override") ? 1 : 0);
                cv.put("channel_override", o.optBoolean("channel_override") ? 1 : 0);
                cv.put("not_game", o.optBoolean("not_game") ? 1 : 0);
                cv.put("ignored_version", o.optString("ignored_version"));
                // schema 6 起：平台与外部聚合时长；旧备份缺字段时按 Android 会话处理。
                cv.put("platform", o.optString("platform", Game.PLATFORM_ANDROID));
                cv.put("external_id", o.optString("external_id"));
                cv.put("source_device", o.optString("source_device"));
                cv.put("external_ms", o.optLong("external_ms"));
                cv.put("duration_source", o.optInt("duration_source"));
                db.insertWithOnConflict("games", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
            }
            if (sessions != null) {
                for (int i = 0; i < sessions.length(); i++) {
                    JSONObject o = sessions.getJSONObject(i);
                    ContentValues cv = new ContentValues();
                    cv.put("pkg", o.getString("pkg"));
                    cv.put("start_ms", o.getLong("start_ms"));
                    cv.put("end_ms", o.optLong("end_ms"));
                    cv.put("heartbeat_ms", o.optLong("heartbeat_ms"));
                    cv.put("source", o.optInt("source"));
                    db.insertWithOnConflict("sessions", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
                }
            }
            if (launches != null) {
                for (int i = 0; i < launches.length(); i++) {
                    JSONObject o = launches.getJSONObject(i);
                    ContentValues cv = new ContentValues();
                    cv.put("pkg", o.getString("pkg"));
                    cv.put("ts", o.getLong("ts"));
                    cv.put("source", o.optInt("source"));
                    db.insertWithOnConflict("launches", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
                }
            }
            if (updates != null) {
                for (int i = 0; i < updates.length(); i++) {
                    JSONObject o = updates.getJSONObject(i);
                    ContentValues cv = new ContentValues();
                    cv.put("pkg", o.getString("pkg"));
                    cv.put("old_version", o.optString("old_version"));
                    cv.put("new_version", o.optString("new_version"));
                    cv.put("old_code", o.optLong("old_code"));
                    cv.put("new_code", o.optLong("new_code"));
                    cv.put("ts", o.optLong("ts"));
                    cv.put("seen", o.optBoolean("seen") ? 1 : 0);
                    db.insert("updates", null, cv);
                }
            }
            if (diary != null) {
                for (int i = 0; i < diary.length(); i++) {
                    JSONObject o = diary.getJSONObject(i);
                    String body = o.optString("body").trim();
                    if (body.isEmpty()) continue;
                    body = DiaryDao.truncateDiaryBody(body);
                    ContentValues cv = new ContentValues();
                    cv.put("pkg", o.getString("pkg"));
                    cv.put("session_start_ms", o.getLong("session_start_ms"));
                    cv.put("body", body);
                    cv.put("created_at", o.optLong("created_at"));
                    cv.put("updated_at", o.optLong("updated_at"));
                    db.insertWithOnConflict("diary_entries", null, cv,
                            SQLiteDatabase.CONFLICT_REPLACE);
                }
            }
            // 备份里若有对不上会话的日记（手工改过备份等），不留孤儿，避免篇数与时间线不一致。
            db.execSQL("DELETE FROM diary_entries WHERE NOT EXISTS ("
                    + "SELECT 1 FROM sessions WHERE sessions.pkg=diary_entries.pkg "
                    + "AND sessions.start_ms=diary_entries.session_start_ms)");
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return games.length();
    }

    public String exportCsv() {
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA);
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("包名,游戏,开始时间,结束时间,时长(秒),来源\n");
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT s.pkg,COALESCE(g.title,s.pkg),s.start_ms,s.end_ms,s.heartbeat_ms,s.source "
                        + "FROM sessions s LEFT JOIN games g ON g.pkg=s.pkg ORDER BY s.start_ms", null)) {
            while (c.moveToNext()) {
                long start = c.getLong(2);
                long end = c.getLong(3);
                long hb = c.getLong(4);
                if (end <= 0) end = Math.min(Math.max(hb, start), System.currentTimeMillis());
                long seconds = Math.max(0, end - start) / 1000L;
                sb.append(csv(c.getString(0))).append(',')
                        .append(csv(c.getString(1))).append(',')
                        .append(csv(fmt.format(new Date(start)))).append(',')
                        .append(csv(end > 0 ? fmt.format(new Date(end)) : "")).append(',')
                        .append(seconds).append(',')
                        .append(c.getInt(5)).append('\n');
            }
        }
        return sb.toString();
    }

    private static String csv(String value) {
        if (value == null) return "";
        String v = value.replace("\"", "\"\"");
        if (v.contains(",") || v.contains("\n") || v.contains("\"")) {
            return "\"" + v + "\"";
        }
        return v;
    }

    public synchronized void clearStats() {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("sessions", null, null);
            db.delete("launches", null, null);
            // 日记挂在会话上；统计清掉后日记没有可回看的记录，一并清掉。
            db.delete("diary_entries", null, null);
            db.delete("diary_reminders", null, null);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    // ---------------------------------------------------------------------
    // launches
    // ---------------------------------------------------------------------

    public synchronized void insertLaunch(String pkg, long ts, int source) {
        ContentValues cv = new ContentValues();
        cv.put("pkg", pkg);
        cv.put("ts", ts);
        cv.put("source", source);
        getWritableDatabase().insertWithOnConflict("launches", null, cv, SQLiteDatabase.CONFLICT_IGNORE);
    }

    /** 用于“从本应用启动”去重：10 秒内已有启动事件就不再补写。 */
    public boolean hasLaunchNear(String pkg, long ts, long windowMs) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT 1 FROM launches WHERE pkg=? AND ts BETWEEN ? AND ? LIMIT 1",
                new String[]{pkg, String.valueOf(ts - windowMs), String.valueOf(ts + windowMs)})) {
            return c.moveToFirst();
        }
    }

    public Map<String, Integer> launchCounts(long from, long to) {
        HashMap<String, Integer> out = new HashMap<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT pkg,COUNT(*) FROM launches WHERE ts>=? AND ts<? GROUP BY pkg",
                new String[]{String.valueOf(from), String.valueOf(to)})) {
            while (c.moveToNext()) out.put(c.getString(0), c.getInt(1));
        }
        return out;
    }

    /** 每个游戏的历史总时长（包含进行中的游玩），用于游戏库按时长排序。 */
    public Map<String, Long> totalsByPkg(long now) {
        HashMap<String, Long> out = new HashMap<>();
        String sql = "SELECT pkg,SUM(MAX(0,CASE WHEN end_ms>0 THEN end_ms-start_ms "
                + "ELSE MIN(MAX(heartbeat_ms,start_ms),?)-start_ms END)) "
                + "FROM sessions WHERE end_ms>0 OR heartbeat_ms>0 GROUP BY pkg";
        try (Cursor c = getReadableDatabase().rawQuery(sql, new String[]{String.valueOf(now)})) {
            while (c.moveToNext()) out.put(c.getString(0), c.getLong(1));
        }
        // PC 等外部来源只有聚合值：并进「累计」，不写会话表（避免污染趋势/时段）。
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT pkg,external_ms FROM games WHERE external_ms>0", null)) {
            while (c.moveToNext()) {
                String pkg = c.getString(0);
                Long old = out.get(pkg);
                out.put(pkg, (old == null ? 0L : old) + c.getLong(1));
            }
        }
        return out;
    }

    /** 清空「手动添加」的 PC 记录（不动 Steam 导入的数据）。 */
    public synchronized int deleteManualPcGames() {
        return getWritableDatabase().delete("games",
                "platform=? AND pkg LIKE ?", new String[]{Game.PLATFORM_PC, "pc:manual:%"});
    }

    /** 手动添加的 PC 记录条数。 */
    public int countManualPcGames() {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM games WHERE platform=? AND pkg LIKE ?",
                new String[]{Game.PLATFORM_PC, "pc:manual:%"})) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    /** 删除单条 PC 记录（导入/手动添加的某款游戏）。只认 PC 平台，避免误删手机游戏。 */
    public synchronized int deletePcGame(String pkg) {
        if (pkg == null || pkg.isEmpty()) return 0;
        return getWritableDatabase().delete("games", "pkg=? AND platform=?",
                new String[]{pkg, Game.PLATFORM_PC});
    }

    /** 清空某个平台的记录（PC 板块「清除 PC 数据」用）。 */
    public synchronized int deletePlatform(String platform) {
        return getWritableDatabase().delete("games", "platform=?",
                new String[]{platform == null ? Game.PLATFORM_PC : platform});
    }

    /**
     * 写入/更新一条外部来源（PC）游戏。
     *
     * <p>按 pkg 去重；已存在时只更新外部字段与最后游玩，保留用户的收藏/置顶/标签/标题覆盖。
     * 外部记录没有会话，所以 installed 视为「在库里」，launchable=false。</p>
     */
    public synchronized void upsertExternalGame(Game game) {
        if (game == null || game.pkg == null || game.pkg.isEmpty()) return;
        SQLiteDatabase db = getWritableDatabase();
        Game old = findGame(game.pkg);
        ContentValues cv = new ContentValues();
        cv.put("platform", game.platform == null ? Game.PLATFORM_PC : game.platform);
        cv.put("external_id", game.externalId == null ? "" : game.externalId);
        cv.put("source_device", game.sourceDevice == null ? "" : game.sourceDevice);
        cv.put("external_ms", Math.max(0L, game.externalMs));
        cv.put("duration_source", 1);
        if (old == null) {
            cv.put("pkg", game.pkg);
            cv.put("title", game.title == null ? game.pkg : game.title);
            cv.put("channel_name", game.channelName == null ? "" : game.channelName);
            cv.put("channel_id", game.channelId == null ? "" : game.channelId);
            cv.put("source", Game.SOURCE_MANUAL);
            cv.put("hidden", 0);
            cv.put("launchable", 0);
            cv.put("installed", 1);
            cv.put("added_at", game.addedAt > 0 ? game.addedAt : System.currentTimeMillis());
            cv.put("last_played", game.lastPlayed);
            db.insert("games", null, cv);
            return;
        }
        if (!old.titleOverride && game.title != null && !game.title.isEmpty()) {
            cv.put("title", game.title);
        }
        if (!old.channelOverride && game.channelName != null && !game.channelName.isEmpty()) {
            cv.put("channel_name", game.channelName);
        }
        if (game.lastPlayed > old.lastPlayed) cv.put("last_played", game.lastPlayed);
        db.update("games", cv, "pkg=?", new String[]{game.pkg});
    }

    public int sessionCount(String pkg) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM sessions WHERE pkg=?", new String[]{pkg})) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    public int launchCount(String pkg) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM launches WHERE pkg=?", new String[]{pkg})) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    // ------------------------------------------------------------------
    // 资讯
    // ------------------------------------------------------------------

    /** 未读资讯条数（未按游戏/筛选区分）。 */
    public int unreadNewsCount() {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM news WHERE read=0", null)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    /** 全部资讯 id，插入前用来判断哪些是真正新增的。 */
    public java.util.Set<String> newsIds() {
        java.util.HashSet<String> ids = new java.util.HashSet<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id FROM news", null)) {
            while (c.moveToNext()) ids.add(c.getString(0));
        }
        return ids;
    }

    /** 批量写入资讯；返回真正新增（先前没有）的条数。 */
    public synchronized int insertNews(java.util.List<com.dsh.gamedock.core.NewsItem> items) {
        SQLiteDatabase db = getWritableDatabase();
        int added = 0;
        db.beginTransaction();
        try {
            for (com.dsh.gamedock.core.NewsItem item : items) {
                if (item.id == null || item.id.isEmpty()) continue;
                android.content.ContentValues cv = new android.content.ContentValues();
                cv.put("id", item.id);
                cv.put("pkg", item.pkg);
                cv.put("game", item.game);
                cv.put("source", item.source);
                cv.put("title", item.title);
                cv.put("url", item.url);
                cv.put("published_at", item.publishedAt);
                cv.put("fetched_at", item.fetchedAt);
                cv.put("read", item.read ? 1 : 0);
                cv.put("image_url", item.imageUrl == null ? "" : item.imageUrl);
                cv.put("summary", item.summary == null ? "" : item.summary);
                cv.put("ai_title", item.aiTitle == null ? "" : item.aiTitle);
                cv.put("ai_summary", item.aiSummary == null ? "" : item.aiSummary);
                cv.put("extra_images", item.extraImages == null ? "" : item.extraImages);
                long row = db.insertWithOnConflict("news", null, cv,
                        SQLiteDatabase.CONFLICT_IGNORE);
                if (row > 0) {
                    added++;
                } else {
                    // 已有条目：更正标题/链接/时间/头图/摘要/附加图，保留已读状态与已有 AI 整理结果。
                    // image_url 允许写空串，确保清掉旧版用轮播图硬凑的假封面。
                    android.content.ContentValues fix = new android.content.ContentValues();
                    fix.put("pkg", item.pkg);
                    fix.put("game", item.game);
                    fix.put("source", item.source);
                    fix.put("title", item.title);
                    fix.put("url", item.url);
                    fix.put("published_at", item.publishedAt);
                    fix.put("fetched_at", item.fetchedAt);
                    fix.put("image_url", item.imageUrl == null ? "" : item.imageUrl);
                    fix.put("extra_images", item.extraImages == null ? "" : item.extraImages);
                    if (item.summary != null && !item.summary.isEmpty()) {
                        fix.put("summary", item.summary);
                    }
                    db.update("news", fix, "id=?", new String[]{item.id});
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        pruneNews(System.currentTimeMillis() - 60L * 24 * 3600 * 1000);
        return added;
    }

    public java.util.List<com.dsh.gamedock.core.NewsItem> latestNews(int limit) {
        java.util.ArrayList<com.dsh.gamedock.core.NewsItem> out = new java.util.ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,pkg,game,source,title,url,published_at,fetched_at,read,"
                        + "image_url,summary,ai_title,ai_summary,extra_images"
                        + " FROM news ORDER BY published_at DESC, fetched_at DESC LIMIT ?",
                new String[]{String.valueOf(Math.max(1, limit))})) {
            while (c.moveToNext()) {
                out.add(readNewsRow(c));
            }
        }
        return out;
    }

    /** 某款游戏最近几条资讯（详情页用）。 */
    public java.util.List<com.dsh.gamedock.core.NewsItem> latestNewsForPkg(
            String pkg, int limit) {
        java.util.ArrayList<com.dsh.gamedock.core.NewsItem> out = new java.util.ArrayList<>();
        if (pkg == null || pkg.isEmpty()) return out;
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,pkg,game,source,title,url,published_at,fetched_at,read,"
                        + "image_url,summary,ai_title,ai_summary,extra_images"
                        + " FROM news WHERE pkg=? ORDER BY published_at DESC LIMIT ?",
                new String[]{pkg, String.valueOf(Math.max(1, limit))})) {
            while (c.moveToNext()) {
                out.add(readNewsRow(c));
            }
        }
        return out;
    }

    private static com.dsh.gamedock.core.NewsItem readNewsRow(Cursor c) {
        com.dsh.gamedock.core.NewsItem item = new com.dsh.gamedock.core.NewsItem();
        item.id = c.getString(0);
        item.pkg = c.getString(1);
        item.game = c.getString(2);
        item.source = c.getString(3);
        item.title = c.getString(4);
        item.url = c.getString(5);
        item.publishedAt = c.getLong(6);
        item.fetchedAt = c.getLong(7);
        item.read = c.getInt(8) != 0;
        String image = c.getString(9);
        item.imageUrl = image == null ? "" : image;
        String summary = c.getString(10);
        item.summary = summary == null ? "" : summary;
        String aiTitle = c.getString(11);
        item.aiTitle = aiTitle == null ? "" : aiTitle;
        String aiSummary = c.getString(12);
        item.aiSummary = aiSummary == null ? "" : aiSummary;
        String extra = c.getString(13);
        item.extraImages = extra == null ? "" : extra;
        return item;
    }

    /** 批量写入 AI 整理的标题与摘要（支持按组内多条 id 一次落盘）。 */
    public synchronized void updateNewsAi(java.util.List<String> ids, String aiTitle, String aiSummary) {
        if (ids == null || ids.isEmpty()) return;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            android.content.ContentValues cv = new android.content.ContentValues();
            cv.put("ai_title", aiTitle == null ? "" : aiTitle.trim());
            cv.put("ai_summary", aiSummary == null ? "" : aiSummary.trim());
            for (String id : ids) {
                if (id != null && !id.isEmpty()) {
                    db.update("news", cv, "id=?", new String[]{id});
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /** 清空全部 AI 整理缓存（换模型或改提示词后可重新整理）。 */
    public synchronized void clearNewsAi() {
        getWritableDatabase().execSQL("UPDATE news SET ai_title='', ai_summary=''");
    }

    /** 查找最近缺少简介的 B 站视频（按 bvid 去重，返回 {bvid, title}）。 */
    public java.util.List<String[]> recentBiliWithoutSummary(int limit) {
        java.util.ArrayList<String[]> out = new java.util.ArrayList<>();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, title FROM news WHERE id LIKE 'bili:%' AND summary=''"
                        + " ORDER BY published_at DESC LIMIT ?",
                new String[]{String.valueOf(Math.max(1, limit * 3))})) {
            while (c.moveToNext() && out.size() < limit) {
                String id = c.getString(0);
                if (id == null || !id.startsWith("bili:")) continue;
                int at = id.indexOf('@');
                String bvid = at > 5 ? id.substring(5, at) : id.substring(5);
                if (bvid.isEmpty() || !seen.add(bvid)) continue;
                String title = c.getString(1);
                out.add(new String[]{bvid, title == null ? "" : title});
            }
        }
        return out;
    }

    /** 按 bvid 回填视频简介（同时更新同视频关联的官服/B 服多条记录）。 */
    public synchronized void updateNewsSummaryForBvid(String bvid, String summary) {
        if (bvid == null || bvid.isEmpty() || summary == null || summary.isEmpty()) return;
        android.content.ContentValues cv = new android.content.ContentValues();
        cv.put("summary", summary);
        getWritableDatabase().update("news", cv, "id=? OR id LIKE ?",
                new String[]{"bili:" + bvid, "bili:" + bvid + "@%"});
    }

    public int unreadNews() {
        return unreadNewsCount();
    }

    public synchronized void markNewsRead(String id) {
        getWritableDatabase().execSQL("UPDATE news SET read=1 WHERE id=?", new Object[]{id});
    }

    public synchronized java.util.List<String> unreadNewsIds() {
        java.util.ArrayList<String> ids = new java.util.ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id FROM news WHERE read=0", null)) {
            while (c.moveToNext()) ids.add(c.getString(0));
        }
        return ids;
    }

    public synchronized void markNewsUnread(java.util.List<String> ids) {
        if (ids == null || ids.isEmpty()) return;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (String id : ids) {
                if (id != null && !id.isEmpty()) {
                    db.execSQL("UPDATE news SET read=0 WHERE id=?", new Object[]{id});
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public synchronized void markAllNewsRead() {
        getWritableDatabase().execSQL("UPDATE news SET read=1");
    }

    public synchronized void pruneNews(long before) {
        getWritableDatabase().execSQL("DELETE FROM news WHERE published_at>0 AND published_at<?",
                new Object[]{before});
    }
}
