package com.dsh.gamedock.data;

import android.app.Activity;
import android.content.ContentUris;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Process;
import android.provider.MediaStore;

import com.dsh.gamedock.core.Game;
import com.dsh.gamedock.core.SessionIndex;
import com.dsh.gamedock.core.SessionRow;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 相册里的游戏截图：系统截屏（Screenshots 等目录）与游戏保存到相册的图片。
 *
 * <p>只看游戏截图：目录名命中游戏名的（如 Pictures/某游戏/）直接归该游戏；文件名带包名的
 * 系统截屏按包名归组（不是游戏就丢弃）；无包名的系统截屏按截屏时间落在哪次游玩区间归组。
 * 普通相册照片与别的应用的截屏都不展示。</p>
 */
public final class Screenshots {

    private static final long CACHE_MS = 30_000L;
    /** 匹配文件名里的包名 token（至少三段，如 com.taobao.taobao）。 */
    private static final java.util.regex.Pattern PACKAGE_TOKEN = java.util.regex.Pattern.compile(
            "(?:^|[^A-Za-z0-9.])([A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+){2,})(?:[^A-Za-z0-9_]|$)");
    private static final long SESSION_GRACE_MS = 120_000L;
    private static List<Group> cache;
    private static long cachedAt;
    private static String cachedToken;
    private static int cacheUid = -1;

    private Screenshots() {
    }

    public static final class Shot {
        public final long id;
        public final String name;
        /** Android 10+ 是相对路径（Pictures/xxx/），之前是绝对路径。 */
        public final String path;
        public final long date;
        public final long size;
        public final int width;
        public final int height;

        Shot(long id, String name, String path, long date, long size, int width, int height) {
            this.id = id;
            this.name = name;
            this.path = path;
            this.date = date;
            this.size = size;
            this.width = width;
            this.height = height;
        }

        public Uri uri() {
            return ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id);
        }
    }

    public static final class Group {
        /** null 表示「其他截图」。 */
        public final String pkg;
        public final String title;
        public final List<Shot> shots = new ArrayList<>();

        Group(String pkg, String title) {
            this.pkg = pkg;
            this.title = title;
        }
    }

    public static boolean hasPermission(Context context) {
        String permission = Build.VERSION.SDK_INT >= 33
                ? android.Manifest.permission.READ_MEDIA_IMAGES
                : android.Manifest.permission.READ_EXTERNAL_STORAGE;
        return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    public static String[] permissions() {
        return new String[]{Build.VERSION.SDK_INT >= 33
                ? android.Manifest.permission.READ_MEDIA_IMAGES
                : android.Manifest.permission.READ_EXTERNAL_STORAGE};
    }

    public static void request(Activity activity, int requestCode) {
        activity.requestPermissions(permissions(), requestCode);
    }

    /** 相册有增删时调用：清掉缓存，下一次 load 重新扫描。 */
    public static synchronized void invalidate() {
        cache = null;
        cachedAt = 0;
        cachedToken = null;
    }

    /** 后台线程调用：按游戏归组后的截图，组内按时间倒序。 */
    public static synchronized List<Group> load(Context context, boolean refresh) {
        int uid = Process.myUid();
        long now = System.currentTimeMillis();
        if (!refresh && cache != null && cacheUid == uid && now - cachedAt < CACHE_MS) {
            return cache;
        }
        if (!hasPermission(context)) {
            cache = new ArrayList<>();
            cachedAt = now;
            cachedToken = null;
            cacheUid = uid;
            return cache;
        }
        String token = snapshotToken(context);
        if (cache != null && cacheUid == uid && token != null && token.equals(cachedToken)) {
            cachedAt = now;
            return cache;
        }
        ArrayList<Group> result = new ArrayList<>(scan(context));
        cache = result;
        cachedAt = System.currentTimeMillis();
        cachedToken = token;
        cacheUid = uid;
        return result;
    }

    /** 轻量级变更签名：MediaStore 代数 + 游戏数/会话数，相册和记录均无变化时跳过全表扫描。 */
    private static String snapshotToken(Context context) {
        try {
            Db db = Db.get(context);
            String media;
            if (Build.VERSION.SDK_INT >= 30) {
                media = MediaStore.getVersion(context) + ":"
                        + MediaStore.getGeneration(context, MediaStore.VOLUME_EXTERNAL);
            } else if (Build.VERSION.SDK_INT >= 29) {
                media = MediaStore.getVersion(context) + ":" + queryLegacyMediaTag(context);
            } else {
                media = queryLegacyMediaTag(context);
            }
            if (media == null) return null;
            return media + "|" + db.gameCount() + "|" + db.totalSessionCount();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String queryLegacyMediaTag(Context context) {
        try (Cursor c = context.getContentResolver().query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_MODIFIED},
                null, null, MediaStore.Images.Media.DATE_MODIFIED + " DESC")) {
            if (c == null) return null;
            int count = c.getCount();
            if (count == 0 || !c.moveToFirst()) return "0";
            return count + ":" + c.getLong(0) + ":" + c.getLong(1);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static List<Group> scan(Context context) {
        List<Game> games = Db.get(context).allGames();
        List<SessionRow> sessions = Db.get(context).allSessions();
        Map<String, Game> byPkg = new HashMap<>();
        ArrayList<Game> visibleGames = new ArrayList<>();
        ArrayList<String> normalizedTitles = new ArrayList<>();
        for (Game g : games) {
            if (g.hidden || g.isPc()) continue;
            byPkg.put(g.pkg, g);
            visibleGames.add(g);
            normalizedTitles.add(normalize(g.title));
        }
        if (visibleGames.isEmpty()) return new ArrayList<>();
        Map<String, Game> directoryCache = new HashMap<>();
        SessionIndex sessionIndex = new SessionIndex(sessions, SESSION_GRACE_MS);

        Map<String, Group> groups = new HashMap<>();
        final boolean hasRelativePath = Build.VERSION.SDK_INT >= 29;
        String[] projection = hasRelativePath
                ? new String[]{MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.RELATIVE_PATH, MediaStore.Images.Media.DATE_TAKEN,
                MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media.SIZE,
                MediaStore.Images.Media.WIDTH, MediaStore.Images.Media.HEIGHT}
                : new String[]{MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.DATA, MediaStore.Images.Media.DATE_TAKEN,
                MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media.SIZE,
                MediaStore.Images.Media.WIDTH, MediaStore.Images.Media.HEIGHT};
        try (Cursor c = context.getContentResolver().query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection, null, null,
                MediaStore.Images.Media.DATE_ADDED + " DESC")) {
            if (c != null) {
                while (c.moveToNext()) {
                    String rawName = c.getString(1);
                    String rawPath = c.getString(2);
                    String name = rawName == null ? "" : rawName;
                    String path = rawPath == null ? "" : rawPath;
                    String dirKey = hasRelativePath ? path : parentDir(path);

                    Game game;
                    if (directoryCache.containsKey(dirKey)) {
                        game = directoryCache.get(dirKey);
                    } else {
                        game = matchDirectory(dirKey, visibleGames, normalizedTitles);
                        directoryCache.put(dirKey, game);
                    }
                    long date = 0L;
                    if (game == null) {
                        // 先做低成本字符预判（至少含两个点才可能是三段包名），跳过普通照片的正则开销。
                        String stem = stripExtension(name);
                        String token = hasAtLeastTwoDots(stem) ? packageToken(stem) : null;
                        if (token != null) {
                            game = matchPackageToken(token, byPkg);
                            if (game == null) continue;
                        }
                    }
                    if (game == null) {
                        if (!isSystemShot(name, path)) continue;
                        long taken = c.getLong(3);
                        date = taken > 0 ? taken : c.getLong(4) * 1000L;
                        String pkg = sessionIndex.pkgAt(date);
                        if (pkg == null) continue;
                        game = byPkg.get(pkg);
                        if (game == null) continue;
                    }
                    if (date == 0L) {
                        long taken = c.getLong(3);
                        date = taken > 0 ? taken : c.getLong(4) * 1000L;
                    }
                    Shot shot = new Shot(c.getLong(0), name, path, date,
                            c.getLong(5), c.getInt(6), c.getInt(7));
                    Group group = groups.get(game.pkg);
                    if (group == null) {
                        group = new Group(game.pkg, game.title);
                        groups.put(game.pkg, group);
                    }
                    group.shots.add(shot);
                }
            }
        } catch (Throwable t) {
            // 相册暂时不可读（权限刚被撤销等）时按无截图处理，但要留痕。
            com.dsh.gamedock.core.ErrorLog.record("Screenshots.scan", t);
        }

        ArrayList<Group> out = new ArrayList<>(groups.values());
        out.sort((a, b) -> Long.compare(latest(b), latest(a)));
        return out;
    }

    private static boolean hasAtLeastTwoDots(String s) {
        if (s == null || s.length() < 5) return false;
        int first = s.indexOf('.');
        return first > 0 && s.indexOf('.', first + 1) > 0;
    }

    private static String parentDir(String filePath) {
        if (filePath == null || filePath.isEmpty()) return "";
        String clean = filePath.replace('\\', '/');
        int slash = clean.lastIndexOf('/');
        return slash <= 0 ? "" : clean.substring(0, slash);
    }

    private static long latest(Group group) {
        long max = 0;
        for (Shot s : group.shots) max = Math.max(max, s.date);
        return max;
    }

    /** 部分系统截图的文件名带包名（如 Screenshot_…_com.game.pkg.jpg），比时间匹配可靠。 */
    private static Game matchPackageToken(String token, Map<String, Game> byPkg) {
        Game exact = byPkg.get(token);
        if (exact != null) return exact;
        // 官服 / B 服这类同一游戏的多包名：按前缀认成同一个游戏。
        Game best = null;
        int bestLength = 0;
        for (Map.Entry<String, Game> entry : byPkg.entrySet()) {
            String pkg = entry.getKey();
            if ((pkg.startsWith(token + ".") || token.startsWith(pkg + "."))
                    && pkg.length() > bestLength) {
                best = entry.getValue();
                bestLength = pkg.length();
            }
        }
        return best;
    }

    /** 从文件名里取出形如 com.game.pkg 的包名 token；没有则返回 null。 */
    private static String packageToken(String name) {
        if (name == null || name.isEmpty()) return null;
        java.util.regex.Matcher matcher = PACKAGE_TOKEN.matcher(name);
        return matcher.find() ? matcher.group(1).toLowerCase(Locale.ROOT) : null;
    }

    private static String stripExtension(String name) {
        if (name == null) return "";
        int dot = name.lastIndexOf('.');
        if (dot > 0 && name.length() - dot <= 6) return name.substring(0, dot);
        return name;
    }

    private static Game matchDirectory(String path, List<Game> games,
                                       List<String> normalizedTitles) {
        String dir = directoryName(path);
        if (dir.isEmpty()) return null;
        String needle = normalize(dir);
        if (needle.length() < 2 || isGenericDirectory(needle)) return null;
        Game best = null;
        int bestLength = 0;
        for (int i = 0; i < games.size(); i++) {
            String title = normalizedTitles.get(i);
            if (title.length() < 2) continue;
            if ((needle.equals(title) || needle.contains(title)) && title.length() > bestLength) {
                best = games.get(i);
                bestLength = title.length();
            }
        }
        return best;
    }

    private static String directoryName(String path) {
        if (path == null || path.isEmpty()) return "";
        String clean = path.replace('\\', '/');
        while (clean.endsWith("/")) clean = clean.substring(0, clean.length() - 1);
        int slash = clean.lastIndexOf('/');
        return slash < 0 ? clean : clean.substring(slash + 1);
    }

    private static boolean isSystemShot(String name, String path) {
        String lowerName = name.toLowerCase(Locale.ROOT);
        if (containsShotKeyword(lowerName)) return true;
        return containsShotKeyword(path.toLowerCase(Locale.ROOT));
    }

    private static boolean containsShotKeyword(String lower) {
        return lower.contains("screenshot") || lower.contains("screen_shot")
                || lower.contains("screen-shot") || lower.contains("截屏") || lower.contains("截图");
    }

    private static boolean isGenericDirectory(String name) {
        return name.equals("pictures") || name.equals("picture") || name.equals("dcim")
                || name.equals("camera") || name.equals("screenshots") || name.equals("screenshot")
                || name.equals("download") || name.equals("downloads") || name.equals("movies")
                || name.equals("files") || name.equals("images") || name.equals("image");
    }

    /** 只留中英文与数字，用于宽松匹配游戏名。 */
    private static String normalize(String text) {
        if (text == null) return "";
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (Character.isLetterOrDigit(ch)) out.append(Character.toLowerCase(ch));
        }
        return out.toString();
    }
}
