package com.dsh.gamedock.util;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * 资讯配图（官方宣传图 / 公告长图）的下载与缓存。
 *
 * <p>头版封面优先用这类图，其次才回退到游戏图标。图源是 B 站官方账号的视频封面与
 * 专栏横幅，下载要带 Referer，否则会被防盗链拒掉。内存 + 磁盘两级缓存。</p>
 */
public final class ImageCache {

    private static final int MAX_BYTES = 16 * 1024 * 1024;
    private static final String DIR = "news_img";

    private static final LruCache<String, Bitmap> MEM =
            new LruCache<String, Bitmap>(MAX_BYTES) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return value.getByteCount();
                }
            };
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);
    private static final android.os.Handler MAIN =
            new android.os.Handler(android.os.Looper.getMainLooper());

    private ImageCache() {
    }

    /** 只查缓存，不触发下载。 */
    public static Bitmap cached(Context context, String url) {
        if (url == null || url.isEmpty()) return null;
        Bitmap hit = MEM.get(url);
        if (hit != null && !hit.isRecycled()) return hit;
        File file = fileFor(context, url);
        if (file.isFile()) {
            Bitmap bmp = BitmapFactory.decodeFile(file.getPath());
            if (bmp != null) {
                MEM.put(url, bmp);
                return bmp;
            }
        }
        return null;
    }

    /** 后台加载：缓存优先，未命中则下载；结果回到调用线程（主线程）。 */
    public static void load(Context context, String url, int targetPx, Consumer<Bitmap> callback) {
        if (url == null || url.isEmpty()) {
            callback.accept(null);
            return;
        }
        Bitmap hit = MEM.get(url);
        if (hit != null && !hit.isRecycled()) {
            callback.accept(hit);
            return;
        }
        final Context app = context.getApplicationContext();
        POOL.execute(() -> {
            Bitmap bmp = cached(app, url);
            if (bmp == null) bmp = download(app, url, targetPx);
            if (bmp != null) MEM.put(url, bmp);
            android.util.Log.d("GameDock", "img " + (bmp != null ? "ok " : "fail ")
                    + url);
            final Bitmap result = bmp;
            MAIN.post(() -> callback.accept(result));
        });
    }

    private static Bitmap download(Context context, String url, int targetPx) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko)");
            // 防盗链按域名区分：B 站图不带 bilibili Referer 会 403；
            // 鹰角图反过来，带 bilibili Referer 会 403、带官网 Referer 才放行。
            String referer = refererFor(url);
            if (!referer.isEmpty()) conn.setRequestProperty("Referer", referer);
            byte[] data;
            try (InputStream in = conn.getInputStream()) {
                data = readAll(in);
            }
            BitmapFactory.Options probe = new BitmapFactory.Options();
            probe.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, probe);
            BitmapFactory.Options opts = new BitmapFactory.Options();
            int sample = 1;
            if (targetPx > 1) {
                while (probe.outWidth / (sample * 2) >= targetPx) sample *= 2;
            }
            opts.inSampleSize = sample;
            Bitmap bmp = BitmapFactory.decodeByteArray(data, 0, data.length, opts);
            if (bmp != null) {
                File file = fileFor(context, url);
                File dir = file.getParentFile();
                if (dir != null && !dir.isDirectory()) {
                    //noinspection ResultOfMethodCallIgnored
                    dir.mkdirs();
                }
                try (FileOutputStream out = new FileOutputStream(file)) {
                    bmp.compress(Bitmap.CompressFormat.JPEG, 88, out);
                } catch (Throwable ignored) {
                }
            }
            return bmp;
        } catch (Throwable t) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String refererFor(String url) {
        if (url == null) return "";
        String u = url.toLowerCase(java.util.Locale.ROOT);
        if (u.contains("hdslb.com")) return "https://www.bilibili.com/";
        if (u.contains("hycdn.cn")) return "https://ak.hypergryph.com/";
        return "";
    }

    private static byte[] readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toByteArray();
    }

    private static File fileFor(Context context, String url) {
        File dir = new File(context.getCacheDir(), DIR);
        if (!dir.isDirectory()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return new File(dir, hash(url) + ".jpg");
    }

    private static String hash(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Throwable t) {
            return Integer.toHexString(s.hashCode());
        }
    }
}
