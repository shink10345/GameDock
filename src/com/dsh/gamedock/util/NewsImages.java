package com.dsh.gamedock.util;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.LruCache;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 资讯封面图加载管线：下载 + 降采样 + 内存 LRU + 磁盘 LRU + 并发去重 + 失败冷却。
 *
 * <p>线程与 I/O 边界：</p>
 * <ul>
 *   <li>主线程只查内存 LRU（{@link #peekMemory}）与失败冷却表（{@link #isRecentlyFailed}），
 *       绝不在主线程读磁盘或发起网络请求。</li>
 *   <li>磁盘解码（{@link #DISK_IO}，固定 2 线程）与网络下载（{@link #NET_IO}，固定 3 线程）分离：
 *       已落盘的封面不排队等弱网下载。</li>
 *   <li>单图下载上限 {@link #MAX_DOWNLOAD_BYTES}（4 MB），解码最大边 {@link #MAX_DECODE_EDGE_PX}（1440 px），
 *       目标宽度夹在 [{@link #MIN_DECODE_WIDTH_PX}, {@link #MAX_DECODE_WIDTH_PX}] 之间。</li>
 *   <li>内存缓存上限为堆内存 1/10，夹在 8–24 MB；磁盘目录 {@code cacheDir/news_covers} 上限
 *       32 MB，超限时按文件 {@code lastModified} 从旧到新淘汰至 24 MB。</li>
 *   <li>下载或解码失败的 URL 冷却 {@link #FAIL_COOLDOWN_MS}（3 分钟），避免滚动反复刷流量；
 *       用户手动刷新时可调用 {@link #clearFailures()} 立即解除冷却。</li>
 * </ul>
 */
public final class NewsImages {

    public interface Callback {
        /** @param fromMemory true 表示同步命中内存缓存，可直接显示无需淡入动画。 */
        void onLoaded(Bitmap bitmap, boolean fromMemory);

        void onFailed();
    }

    public interface Request {
        void cancel();
    }

    private static final Request NOOP = () -> {};

    private static final String DISK_DIR = "news_covers";
    /** 单图最大下载体积：防止异常大图打爆流量与磁盘。 */
    private static final int MAX_DOWNLOAD_BYTES = 4 * 1024 * 1024;
    /** 磁盘缓存硬上限与淘汰水位（按 lastModified 淘汰最旧文件）。 */
    private static final long MAX_DISK_BYTES = 32L * 1024 * 1024;
    private static final long DISK_TRIM_TARGET_BYTES = 24L * 1024 * 1024;
    /** 每累计写入 8 次检查一次磁盘容量，避免每张图都全目录 stat。 */
    private static final int TRIM_EVERY_N_WRITES = 8;
    private static final long STALE_TMP_MS = 5L * 60 * 1000;

    /** 降采样与头图适配边界：目标宽度 240–960px，任意边硬上限 1440px；仅接受清晰的横幅头图。 */
    private static final int MIN_DECODE_WIDTH_PX = 240;
    private static final int MAX_DECODE_WIDTH_PX = 960;
    private static final int MAX_DECODE_EDGE_PX = 1440;
    /** 符合资讯头图条件的最低分辨率与宽高比范围（排除小图标、方图、竖版海报与超细条）。 */
    private static final int MIN_COVER_WIDTH_PX = 240;
    private static final int MIN_COVER_HEIGHT_PX = 120;
    private static final float MIN_COVER_ASPECT = 1.15f;
    private static final float MAX_COVER_ASPECT = 3.6f;

    /** 并发边界：本地磁盘解码最多 2 并发，网络下载最多 3 并发。 */
    private static final int DISK_DECODE_THREADS = 2;
    private static final int MAX_CONCURRENT_DOWNLOADS = 3;
    private static final int CONNECT_TIMEOUT_MS = 8000;
    private static final int READ_TIMEOUT_MS = 10000;
    private static final int MAX_REDIRECTS = 3;

    /** 失败冷却：3 分钟内不再重下同一条失效地址，冷却表最多记 256 条防止常驻增长。 */
    private static final long FAIL_COOLDOWN_MS = 3L * 60 * 1000;
    private static final int MAX_FAILED_ENTRIES = 256;

    private static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/122.0 Mobile Safari/537.36";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Object CACHE_LOCK = new Object();
    private static final Object IN_FLIGHT_LOCK = new Object();
    private static final Object DISK_TRIM_LOCK = new Object();

    private static final ExecutorService DISK_IO = Executors.newFixedThreadPool(
            DISK_DECODE_THREADS, namedFactory("news-img-disk-"));
    private static final ExecutorService NET_IO = Executors.newFixedThreadPool(
            MAX_CONCURRENT_DOWNLOADS, namedFactory("news-img-net-"));

    private static LruCache<String, Bitmap> memCache;
    /** 正在进行的请求，按 cacheKey 去重（同一张图并发只下一次/解一次）。 */
    private static final Map<String, InFlight> IN_FLIGHT = new HashMap<>();
    /** 失败冷却表：normalizedUrl -> 冷却截止的 elapsedRealtime。 */
    private static final ConcurrentHashMap<String, Long> FAILED_UNTIL = new ConcurrentHashMap<>();
    private static final AtomicInteger WRITE_COUNT = new AtomicInteger(0);
    private static final AtomicInteger TMP_SEQ = new AtomicInteger(0);

    private NewsImages() {
    }

    private static ThreadFactory namedFactory(final String prefix) {
        final AtomicInteger idx = new AtomicInteger(1);
        return r -> {
            Thread t = new Thread(r, prefix + idx.getAndIncrement());
            t.setDaemon(true);
            return t;
        };
    }

    private static LruCache<String, Bitmap> cache() {
        synchronized (CACHE_LOCK) {
            if (memCache == null) {
                int heapTenthKb = (int) (Runtime.getRuntime().maxMemory() / 1024 / 10);
                int maxKb = Math.min(24 * 1024, Math.max(8 * 1024, heapTenthKb));
                memCache = new LruCache<String, Bitmap>(maxKb) {
                    @Override
                    protected int sizeOf(String key, Bitmap value) {
                        return Math.max(1, value.getByteCount() / 1024);
                    }
                };
            }
            return memCache;
        }
    }

    /** 规范化封面地址：补全 //、升级明文 http:// 为 https://，非法地址返回空串。 */
    public static String normalizeUrl(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.isEmpty()) return "";
        if (s.startsWith("//")) s = "https:" + s;
        else if (s.startsWith("http://")) s = "https://" + s.substring("http://".length());
        if (!s.startsWith("https://")) return "";
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c <= ' ' || c == '"' || c == '<' || c == '>') return "";
        }
        return s;
    }

    /** 仅在内存检查某地址是否处于失败冷却期（主线程安全，无 I/O）。 */
    public static boolean isRecentlyFailed(String rawUrl) {
        String url = normalizeUrl(rawUrl);
        if (url.isEmpty()) return true;
        Long until = FAILED_UNTIL.get(url);
        if (until == null) return false;
        if (SystemClock.elapsedRealtime() < until) return true;
        FAILED_UNTIL.remove(url, until);
        return false;
    }

    /** 仅查内存缓存，不触发磁盘与网络（主线程安全）。 */
    public static Bitmap peekMemory(String rawUrl, int targetWidthPx) {
        String url = normalizeUrl(rawUrl);
        if (url.isEmpty()) return null;
        Bitmap bmp = cache().get(cacheKey(url, bucketWidth(targetWidthPx)));
        return (bmp != null && !bmp.isRecycled()) ? bmp : null;
    }

    /** 清理内存缓存（供 Application 内存紧张回调调用）。 */
    public static void clearMemory() {
        synchronized (CACHE_LOCK) {
            if (memCache != null) memCache.evictAll();
        }
    }

    /** 解除失败冷却（用户手动刷新资讯时调用，让断网失败的封面重新尝试）。 */
    public static void clearFailures() {
        FAILED_UNTIL.clear();
    }

    /**
     * 异步加载封面图。
     *
     * <p>命中内存缓存或处于失败冷却期时同步回调并返回空句柄；否则按「磁盘缓存 → 网络下载」
     * 两阶段在后台执行。调用返回句柄的 {@link Request#cancel()} 可在滚出可视范围时取消排队请求。</p>
     */
    public static Request load(Context context, String rawUrl, int targetWidthPx, Callback callback) {
        return loadInternal(context, rawUrl, targetWidthPx, false, callback);
    }

    /** 多图横滑图块加载：在保持清晰度门槛的前提下允许方图/近方图（如 1:1 专辑封面）。 */
    public static Request loadTile(Context context, String rawUrl, int targetWidthPx, Callback callback) {
        return loadInternal(context, rawUrl, targetWidthPx, true, callback);
    }

    private static Request loadInternal(Context context, String rawUrl, int targetWidthPx,
                                        boolean allowSquare, Callback callback) {
        if (context == null || callback == null) return NOOP;
        final String url = normalizeUrl(rawUrl);
        if (url.isEmpty() || isRecentlyFailed(url)) {
            callback.onFailed();
            return NOOP;
        }
        final int widthPx = bucketWidth(targetWidthPx);
        final String key = cacheKey(url, widthPx, allowSquare);
        Bitmap mem = cache().get(key);
        if (mem != null && !mem.isRecycled()) {
            callback.onLoaded(mem, true);
            return NOOP;
        }

        final Context app = context.getApplicationContext();
        final Listener listener = new Listener(callback);
        final InFlight flight;
        final boolean startNew;
        synchronized (IN_FLIGHT_LOCK) {
            InFlight existing = IN_FLIGHT.get(key);
            if (existing != null) {
                existing.listeners.add(listener);
                flight = existing;
                startNew = false;
            } else {
                flight = new InFlight(key, url, widthPx, allowSquare);
                flight.listeners.add(listener);
                IN_FLIGHT.put(key, flight);
                startNew = true;
            }
        }

        if (startNew) {
            DISK_IO.execute(() -> runDiskStage(app, flight));
        }

        return () -> {
            listener.cancelled = true;
            synchronized (IN_FLIGHT_LOCK) {
                flight.listeners.remove(listener);
            }
        };
    }

    // ------------------------------------------------------------------
    // 两阶段后台管线：磁盘解码 -> 必要时网络下载
    // ------------------------------------------------------------------

    private static void runDiskStage(Context app, InFlight flight) {
        if (abortIfNoListeners(flight)) return;
        File dir = diskDir(app);
        File file = cacheFile(dir, flight.url);
        if (file.isFile() && file.length() > 0) {
            int check = checkCoverBounds(file, flight.allowSquare);
            if (check == BOUNDS_UNSUITABLE) {
                // 图片本身完好但不符合展示规范：直接拒绝并进入冷却，避免重下。
                file.delete();
                markFailed(flight.url);
                deliverFailure(flight);
                return;
            }
            if (check == BOUNDS_OK) {
                Bitmap bmp = decodeFile(file, flight.widthPx, flight.allowSquare);
                if (bmp != null) {
                    // 更新修改时间作为磁盘 LRU 访问标记（尽力而为，忽略文件系统不支持的情况）。
                    file.setLastModified(System.currentTimeMillis());
                    cache().put(flight.key, bmp);
                    deliverSuccess(flight, bmp);
                    return;
                }
            }
            // 磁盘文件损坏：删掉重下。
            file.delete();
        }
        if (abortIfNoListeners(flight)) return;
        NET_IO.execute(() -> runNetworkStage(app, flight));
    }

    private static void runNetworkStage(Context app, InFlight flight) {
        if (abortIfNoListeners(flight)) return;
        File dir = diskDir(app);
        File file = cacheFile(dir, flight.url);
        if (!file.isFile() || file.length() <= 0) {
            if (!downloadToDisk(dir, file, flight.url)) {
                markFailed(flight.url);
                deliverFailure(flight);
                return;
            }
            maybeTrimDisk(dir);
        }
        if (checkCoverBounds(file, flight.allowSquare) != BOUNDS_OK) {
            file.delete();
            markFailed(flight.url);
            deliverFailure(flight);
            return;
        }
        // 已落盘则保留文件供回滚复用，但若调用方都已滚走就跳过解码省内存。
        if (abortIfNoListeners(flight)) return;
        Bitmap bmp = decodeFile(file, flight.widthPx, flight.allowSquare);
        if (bmp == null) {
            file.delete();
            markFailed(flight.url);
            deliverFailure(flight);
            return;
        }
        cache().put(flight.key, bmp);
        deliverSuccess(flight, bmp);
    }

    private static boolean abortIfNoListeners(InFlight flight) {
        synchronized (IN_FLIGHT_LOCK) {
            if (flight.listeners.isEmpty()) {
                IN_FLIGHT.remove(flight.key, flight);
                return true;
            }
            return false;
        }
    }

    private static void deliverSuccess(InFlight flight, Bitmap bitmap) {
        final List<Listener> targets;
        synchronized (IN_FLIGHT_LOCK) {
            IN_FLIGHT.remove(flight.key, flight);
            targets = new ArrayList<>(flight.listeners);
            flight.listeners.clear();
        }
        if (targets.isEmpty()) return;
        MAIN.post(() -> {
            for (Listener l : targets) {
                if (!l.cancelled) l.callback.onLoaded(bitmap, false);
            }
        });
    }

    private static void deliverFailure(InFlight flight) {
        final List<Listener> targets;
        synchronized (IN_FLIGHT_LOCK) {
            IN_FLIGHT.remove(flight.key, flight);
            targets = new ArrayList<>(flight.listeners);
            flight.listeners.clear();
        }
        if (targets.isEmpty()) return;
        MAIN.post(() -> {
            for (Listener l : targets) {
                if (!l.cancelled) l.callback.onFailed();
            }
        });
    }

    // ------------------------------------------------------------------
    // 下载与降采样解码
    // ------------------------------------------------------------------

    private static boolean downloadToDisk(File dir, File target, String url) {
        if (!dir.exists() && !dir.mkdirs() && !dir.isDirectory()) return false;
        File tmp = new File(dir, target.getName() + "." + TMP_SEQ.incrementAndGet() + ".tmp");
        HttpURLConnection conn = null;
        try {
            String current = url;
            for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
                conn = openConnection(current);
                int code = conn.getResponseCode();
                if (code == HttpURLConnection.HTTP_MOVED_PERM
                        || code == HttpURLConnection.HTTP_MOVED_TEMP
                        || code == HttpURLConnection.HTTP_SEE_OTHER
                        || code == 307 || code == 308) {
                    String loc = conn.getHeaderField("Location");
                    conn.disconnect();
                    conn = null;
                    if (loc == null || loc.isEmpty()) return false;
                    URL resolved = new URL(new URL(current), loc);
                    current = normalizeUrl(resolved.toString());
                    if (current.isEmpty()) return false;
                    continue;
                }
                if (code < 200 || code >= 300) return false;
                long contentLen = conn.getContentLengthLong();
                if (contentLen > MAX_DOWNLOAD_BYTES) return false;
                try (InputStream in = conn.getInputStream();
                     FileOutputStream out = new FileOutputStream(tmp)) {
                    byte[] buf = new byte[16384];
                    int read;
                    int total = 0;
                    while ((read = in.read(buf)) > 0) {
                        total += read;
                        if (total > MAX_DOWNLOAD_BYTES) return false;
                        out.write(buf, 0, read);
                    }
                    if (total <= 0) return false;
                    out.flush();
                }
                if (target.exists() && !target.delete()) {
                    // 并发写同一文件且已存在：以现有文件为准。
                    tmp.delete();
                    return target.length() > 0;
                }
                if (!tmp.renameTo(target)) {
                    tmp.delete();
                    return false;
                }
                return true;
            }
            return false;
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
            if (tmp.exists()) tmp.delete();
        }
    }

    private static HttpURLConnection openConnection(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        // 自行处理跳转，兼容 http <-> https 跨协议重定向。
        conn.setInstanceFollowRedirects(false);
        conn.setRequestProperty("User-Agent", USER_AGENT);
        conn.setRequestProperty("Accept", "image/webp,image/avif,image/*,*/*;q=0.8");
        String lower = url.toLowerCase(Locale.US);
        if (lower.contains("hdslb.com") || lower.contains("bilibili.com")
                || lower.contains("biligame.com")) {
            conn.setRequestProperty("Referer", "https://www.bilibili.com/");
        }
        return conn;
    }

    private static final int BOUNDS_CORRUPT = 0;
    private static final int BOUNDS_UNSUITABLE = 1;
    private static final int BOUNDS_OK = 2;

    /**
     * 校验图片是否适合作为资讯配图：
     * 横幅模式排除小图标/方图/竖版海报/超细条；多图横滑模式允许清晰方图（>= 0.72 比例）。
     */
    private static int checkCoverBounds(File file, boolean allowSquare) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            int w = bounds.outWidth;
            int h = bounds.outHeight;
            if (w <= 0 || h <= 0) return BOUNDS_CORRUPT;
            int minW = allowSquare ? 200 : MIN_COVER_WIDTH_PX;
            int minH = allowSquare ? 160 : MIN_COVER_HEIGHT_PX;
            float minAspect = allowSquare ? 0.72f : MIN_COVER_ASPECT;
            if (w < minW || h < minH) return BOUNDS_UNSUITABLE;
            float aspect = (float) w / h;
            if (aspect < minAspect || aspect > MAX_COVER_ASPECT) return BOUNDS_UNSUITABLE;
            return BOUNDS_OK;
        } catch (Throwable ignored) {
            return BOUNDS_CORRUPT;
        }
    }

    private static Bitmap decodeFile(File file, int targetWidthPx, boolean allowSquare) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            int outW = bounds.outWidth;
            int outH = bounds.outHeight;
            int minW = allowSquare ? 200 : MIN_COVER_WIDTH_PX;
            int minH = allowSquare ? 160 : MIN_COVER_HEIGHT_PX;
            float minAspect = allowSquare ? 0.72f : MIN_COVER_ASPECT;
            if (outW < minW || outH < minH) return null;
            float aspect = (float) outW / outH;
            if (aspect < minAspect || aspect > MAX_COVER_ASPECT) return null;

            int targetHeightPx = allowSquare
                    ? Math.max(1, targetWidthPx)
                    : Math.max(1, Math.round(targetWidthPx * 9f / 16f));
            int sample = 1;
            while ((outW / (sample * 2)) >= targetWidthPx
                    && (outH / (sample * 2)) >= targetHeightPx) {
                sample *= 2;
            }
            // 硬帽：即便极端长图也要继续降采样，防止解码后单张图撑爆堆内存。
            while ((outW / sample) > MAX_DECODE_EDGE_PX || (outH / sample) > MAX_DECODE_EDGE_PX) {
                sample *= 2;
            }

            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            return BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        } catch (OutOfMemoryError oom) {
            clearMemory();
            return null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    // ------------------------------------------------------------------
    // 磁盘淘汰与工具
    // ------------------------------------------------------------------

    private static File diskDir(Context app) {
        return new File(app.getCacheDir(), DISK_DIR);
    }

    private static File cacheFile(File dir, String url) {
        return new File(dir, sha256Prefix(url));
    }

    private static void maybeTrimDisk(File dir) {
        int n = WRITE_COUNT.incrementAndGet();
        if (n != 1 && (n % TRIM_EVERY_N_WRITES) != 0) return;
        synchronized (DISK_TRIM_LOCK) {
            File[] files = dir.listFiles();
            if (files == null || files.length == 0) return;
            long now = System.currentTimeMillis();
            long total = 0L;
            List<File> cached = new ArrayList<>(files.length);
            for (File f : files) {
                if (!f.isFile()) continue;
                if (f.getName().endsWith(".tmp")) {
                    if (now - f.lastModified() > STALE_TMP_MS) f.delete();
                    continue;
                }
                total += f.length();
                cached.add(f);
            }
            if (total <= MAX_DISK_BYTES) return;
            File[] sorted = cached.toArray(new File[0]);
            Arrays.sort(sorted, Comparator.comparingLong(File::lastModified));
            for (File f : sorted) {
                if (total <= DISK_TRIM_TARGET_BYTES) break;
                long len = f.length();
                if (f.delete()) total -= len;
            }
        }
    }

    private static void markFailed(String url) {
        long now = SystemClock.elapsedRealtime();
        if (FAILED_UNTIL.size() >= MAX_FAILED_ENTRIES) {
            for (Map.Entry<String, Long> e : FAILED_UNTIL.entrySet()) {
                if (now >= e.getValue()) FAILED_UNTIL.remove(e.getKey(), e.getValue());
            }
            if (FAILED_UNTIL.size() >= MAX_FAILED_ENTRIES) FAILED_UNTIL.clear();
        }
        FAILED_UNTIL.put(url, now + FAIL_COOLDOWN_MS);
    }

    private static int bucketWidth(int px) {
        int clamped = Math.max(MIN_DECODE_WIDTH_PX, Math.min(MAX_DECODE_WIDTH_PX, px));
        return ((clamped + 63) / 64) * 64;
    }

    private static String cacheKey(String url, int widthPx) {
        return cacheKey(url, widthPx, false);
    }

    private static String cacheKey(String url, int widthPx, boolean allowSquare) {
        return url + "@" + widthPx + (allowSquare ? "t" : "");
    }

    private static String sha256Prefix(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(32);
            for (int i = 0; i < 16 && i < digest.length; i++) {
                int b = digest[i] & 0xff;
                if (b < 16) sb.append('0');
                sb.append(Integer.toHexString(b));
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return Integer.toHexString(text.hashCode());
        }
    }

    private static final class Listener {
        final Callback callback;
        volatile boolean cancelled;

        Listener(Callback callback) {
            this.callback = callback;
        }
    }

    private static final class InFlight {
        final String key;
        final String url;
        final int widthPx;
        final boolean allowSquare;
        final List<Listener> listeners = new ArrayList<>(2);

        InFlight(String key, String url, int widthPx, boolean allowSquare) {
            this.key = key;
            this.url = url;
            this.widthPx = widthPx;
            this.allowSquare = allowSquare;
        }
    }
}
