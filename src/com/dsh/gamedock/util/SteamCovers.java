package com.dsh.gamedock.util;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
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
 * Steam 图片：按 AppID 从 Steam 官方 CDN 取图并缓存。
 *
 * <p>两种规格：卡片用的宽幅大图 {@code header.jpg}（2.14:1），详情用的竖版封面
 * {@code library_600x900.jpg}。内存 6MB LRU + 私有目录 30MB 上限，404 记 7 天空标记；
 * 删除 PC 记录或「清除 PC 数据」时清缓存。取不到就由调用方回落 PC 图标。</p>
 */
public final class SteamCovers {

    public interface Callback {
        void onCover(Bitmap bitmap);
    }

    private static final String DIR = "steam_covers";
    private static final String CDN = "https://cdn.cloudflare.steamstatic.com/steam/apps/%s/";
    private static final long MAX_CACHE_BYTES = 30L * 1024 * 1024;
    private static final long MISSING_TTL_MS = 24L * 3600 * 1000;
    private static final int MAX_DOWNLOAD_BYTES = 3 * 1024 * 1024;

    private static final ExecutorService POOL = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "steam-cover");
        t.setDaemon(true);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Set<String> IN_FLIGHT = Collections.synchronizedSet(new HashSet<>());
    private static final LruCache<String, Integer> TINTS = new LruCache<>(128);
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

    /** 卡片用宽幅大图（header.jpg）。 */
    public static void loadHeader(Context context, String appId, int sizePx, Callback callback) {
        load(context, appId, "header.jpg", "h", sizePx, callback);
    }

    /** 详情用竖版封面（library_600x900.jpg）。 */
    public static void load(Context context, String appId, int sizePx, Callback callback) {
        load(context, appId, "library_600x900.jpg", "p", sizePx, callback);
    }

    private static void load(Context context, String appId, String asset, String prefix,
                             int sizePx, Callback callback) {
        if (appId == null || appId.isEmpty() || callback == null) return;
        Context app = context.getApplicationContext();
        String key = prefix + appId + "@" + sizePx;
        Bitmap cached = MEMORY.get(key);
        if (cached != null) {
            callback.onCover(cached);
            return;
        }
        String jobKey = prefix + appId;
        if (!IN_FLIGHT.add(jobKey)) return;
        POOL.execute(() -> {
            Bitmap bitmap = null;
            try {
                File file = new File(dir(app), prefix + appId + ".jpg");
                if (file.exists() && file.length() > 0) {
                    bitmap = decode(file, sizePx);
                } else {
                    File missing = new File(dir(app), prefix + appId + ".none");
                    boolean recentlyMissing = missing.exists()
                            && System.currentTimeMillis() - missing.lastModified() < MISSING_TTL_MS;
                    if (!recentlyMissing) {
                        bitmap = download(app, appId, file, sizePx, prefix);
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                IN_FLIGHT.remove(jobKey);
            }
            Bitmap result = bitmap;
            MAIN.post(() -> {
                if (result != null) MEMORY.put(key, result);
                callback.onCover(result);
            });
        });
    }

    /** 从封面里取一个平均色，用于卡片底色（同一 AppID 只算一次）。 */
    public static int colorOf(String appId, Bitmap bitmap) {
        Integer cached = TINTS.get(appId);
        if (cached != null) return cached;
        long r = 0, g = 0, b = 0;
        int count = 0;
        int stepX = Math.max(1, bitmap.getWidth() / 12);
        int stepY = Math.max(1, bitmap.getHeight() / 12);
        for (int y = stepY / 2; y < bitmap.getHeight(); y += stepY) {
            for (int x = stepX / 2; x < bitmap.getWidth(); x += stepX) {
                int pixel = bitmap.getPixel(x, y);
                if ((pixel >>> 24) < 200) continue;
                r += (pixel >> 16) & 0xFF;
                g += (pixel >> 8) & 0xFF;
                b += pixel & 0xFF;
                count++;
            }
        }
        if (count == 0) return 0xFF2A2A2E;
        int color = Color.rgb((int) (r / count), (int) (g / count), (int) (b / count));
        TINTS.put(appId, color);
        return color;
    }

    /** 删除一条记录时清掉它的两种图片与空标记。 */
    public static void evict(Context context, String appId) {
        if (appId == null || appId.isEmpty()) return;
        Context app = context.getApplicationContext();
        for (String key : MEMORY.snapshot().keySet()) {
            if (key.contains(appId + "@")) MEMORY.remove(key);
        }
        for (String prefix : new String[]{"h", "p"}) {
            new File(dir(app), prefix + appId + ".jpg").delete();
            new File(dir(app), prefix + appId + ".none").delete();
        }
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
        Bitmap bitmap = BitmapFactory.decodeFile(file.getPath(), options);
        if (bitmap == null) return null;
        int shortestNow = Math.min(bitmap.getWidth(), bitmap.getHeight());
        // 卡片/详情实际显示尺寸远小于原图，解码后按短边缩一档，省内存也少一次绘制缩放。
        if (sizePx > 0 && shortestNow > sizePx) {
            float scale = sizePx / (float) shortestNow;
            int w = Math.max(1, Math.round(bitmap.getWidth() * scale));
            int h = Math.max(1, Math.round(bitmap.getHeight() * scale));
            Bitmap scaled = Bitmap.createScaledBitmap(bitmap, w, h, true);
            if (scaled != bitmap) bitmap.recycle();
            bitmap = scaled;
        }
        return bitmap;
    }

    /** 同一个 AppID 依次尝试几种素材：宽幅大图优先，再退到小胶囊图/竖版封面。 */
    private static Bitmap download(Context context, String appId, File target,
                                   int sizePx, String prefix) {
        String[] candidates = "h".equals(prefix)
                ? new String[]{"header.jpg", "capsule_231x87.jpg", "library_600x900.jpg"}
                : new String[]{"library_600x900.jpg", "header.jpg", "capsule_231x87.jpg"};
        for (String asset : candidates) {
            Bitmap bitmap = tryDownload(context, asset, appId, target, sizePx);
            if (bitmap != null) return bitmap;
        }
        markMissing(context, appId, prefix);
        return null;
    }

    private static Bitmap tryDownload(Context context, String asset, String appId, File target,
                                      int sizePx) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(String.format(CDN, appId) + asset).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(9000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "GameDock/1.0");
            int code = conn.getResponseCode();
            if (code != 200) return null;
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

    private static void markMissing(Context context, String appId, String prefix) {
        try {
            File marker = new File(dir(context), prefix + appId + ".none");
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
