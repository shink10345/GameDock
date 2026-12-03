package com.dsh.gamedock.util;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Steam 封面：按 AppID 从 Steam 官方 CDN 取竖版封面（library_600x900），本地缓存。
 *
 * <p>只在 PC 板块显示 Steam 记录时联网；拿不到就回落到统一 PC 图标。
 * 封面文件存在应用私有目录，删除 PC 记录或「清除 PC 数据」时一并清掉；
 * 找不到封面的 AppID 记一个 7 天有效期的空标记，避免每次滚动都重试。</p>
 */
public final class SteamCovers {

    public interface Callback {
        void onCover(Bitmap bitmap);
    }

    private static final String DIR = "steam_covers";
    private static final String URL = "https://cdn.cloudflare.steamstatic.com/steam/apps/%s/library_600x900.jpg";
    private static final long MAX_CACHE_BYTES = 30L * 1024 * 1024;
    private static final long MISSING_TTL_MS = 7L * 24 * 3600 * 1000;
    private static final int MAX_DOWNLOAD_BYTES = 3 * 1024 * 1024;

    private static final ExecutorService POOL = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "steam-cover");
        t.setDaemon(true);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Set<String> IN_FLIGHT = Collections.synchronizedSet(new HashSet<>());
    private static final LruCache<String, Bitmap> MEMORY = new LruCache<String, Bitmap>(6 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount() / 1024;
        }
    };

    private SteamCovers() {
    }

    /** 从 PC 记录里取 Steam AppID；手动记录返回 null。 */
    public static String appId(com.dsh.gamedock.core.Game game) {
        if (game == null || !game.isPc() || game.externalId == null || game.externalId.isEmpty()) {
            return null;
        }
        return game.externalId.matches("\\d{1,12}") ? game.externalId : null;
    }

    /** 取封面：内存 → 磁盘 → 网络；回调在主线程，失败回调 null。 */
    public static void load(Context context, String appId, int sizePx, Callback callback) {
        if (appId == null || appId.isEmpty() || callback == null) return;
        Context app = context.getApplicationContext();
        String key = appId + "@" + sizePx;
        Bitmap cached = MEMORY.get(key);
        if (cached != null) {
            callback.onCover(cached);
            return;
        }
        if (!IN_FLIGHT.add(appId)) return;
        POOL.execute(() -> {
            Bitmap bitmap = null;
            try {
                File file = new File(dir(app), appId + ".jpg");
                if (file.exists() && file.length() > 0) {
                    bitmap = decode(file, sizePx);
                } else {
                    File missing = new File(dir(app), appId + ".none");
                    boolean recentlyMissing = missing.exists()
                            && System.currentTimeMillis() - missing.lastModified() < MISSING_TTL_MS;
                    if (!recentlyMissing) {
                        bitmap = download(app, appId, file, sizePx);
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                IN_FLIGHT.remove(appId);
            }
            Bitmap result = bitmap;
            MAIN.post(() -> {
                if (result != null) MEMORY.put(key, result);
                callback.onCover(result);
            });
        });
    }

    /** 删除一条记录时清掉它的封面与空标记。 */
    public static void evict(Context context, String appId) {
        if (appId == null || appId.isEmpty()) return;
        Context app = context.getApplicationContext();
        for (String key : MEMORY.snapshot().keySet()) {
            if (key.startsWith(appId + "@")) MEMORY.remove(key);
        }
        new File(dir(app), appId + ".jpg").delete();
        new File(dir(app), appId + ".none").delete();
    }

    /** 解析 "pc:steam:<id>"；手动记录什么都不做。 */
    public static void evictByPkg(Context context, String pkg) {
        if (pkg == null || !pkg.startsWith("pc:steam:")) return;
        evict(context, pkg.substring("pc:steam:".length()));
    }

    /** 清除全部 PC 数据时连缓存一起清。 */
    public static void clear(Context context) {
        Context app = context.getApplicationContext();
        MEMORY.evictAll();
        File[] files = dir(app).listFiles();
        if (files != null) {
            for (File f : files) f.delete();
        }
    }

    private static File dir(Context context) {
        File dir = new File(context.getFilesDir(), DIR);
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private static Bitmap decode(File file, int sizePx) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getPath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        int sample = 1;
        int shortest = Math.min(bounds.outWidth, bounds.outHeight);
        while (shortest / (sample * 2) >= sizePx) sample *= 2;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        options.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeFile(file.getPath(), options);
    }

    private static Bitmap download(Context context, String appId, File target, int sizePx) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(String.format(URL, appId)).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(9000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "GameDock/1.0");
            int code = conn.getResponseCode();
            if (code != 200) {
                if (code == 404) markMissing(context, appId);
                return null;
            }
            long length = conn.getContentLengthLong();
            if (length > MAX_DOWNLOAD_BYTES) return null;
            File tmp = new File(target.getPath() + ".tmp");
            try (InputStream in = conn.getInputStream();
                 FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buffer = new byte[16 * 1024];
                long total = 0;
                int read;
                while ((read = in.read(buffer)) > 0) {
                    total += read;
                    if (total > MAX_DOWNLOAD_BYTES) {
                        tmp.delete();
                        return null;
                    }
                    out.write(buffer, 0, read);
                }
            }
            if (!tmp.renameTo(target)) {
                tmp.delete();
                return null;
            }
            trim(context);
            return decode(target, sizePx);
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static void markMissing(Context context, String appId) {
        try {
            File marker = new File(dir(context), appId + ".none");
            if (!marker.exists()) marker.createNewFile();
        } catch (Throwable ignored) {
        }
    }

    /** 目录超过 30MB 时按最后访问时间清到 24MB 左右。 */
    private static void trim(Context context) {
        File[] files = dir(context).listFiles();
        if (files == null) return;
        long total = 0;
        for (File f : files) total += f.length();
        if (total <= MAX_CACHE_BYTES) return;
        Arrays.sort(files, Comparator.comparingLong(File::lastModified));
        for (File f : files) {
            if (total <= 24L * 1024 * 1024) break;
            long len = f.length();
            if (f.delete()) total -= len;
        }
    }
}
