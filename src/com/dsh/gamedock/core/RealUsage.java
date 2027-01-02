package com.dsh.gamedock.core;

import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 读取 UsagePlus（com.dsh.usageplus）记录的真实使用时长。
 *
 * <p>两条读取通道：
 * <ol>
 *   <li>优先尝试直接通过 {@link ContentResolver#call} 访问模块 ContentProvider（毫秒级、不拉起 su）；</li>
 *   <li>若模块只放行 system/root UID，则自动回退到 {@code su -c content call} 读取并严格解析。</li>
 * </ol>
 * 按时间窗口独立缓存成功结果（30 秒有效），失败结果不缓存，确保切换周期与手动刷新都能立即拿到最新数据。</p>
 */
public final class RealUsage {

    public static final String MODULE_PKG = "com.dsh.usageplus";
    private static final String URI = "content://com.dsh.usageplus.provider";
    private static final long CACHE_MS = 30_000L;
    private static final int MAX_CACHED_RANGES = 6;

    public static final class QueryResult {
        public final boolean ok;
        public final Map<String, Long> data;
        public final String error;
        public final boolean viaBinder;
        public final long fetchedAt;

        QueryResult(boolean ok, Map<String, Long> data, String error,
                    boolean viaBinder, long fetchedAt) {
            this.ok = ok;
            this.data = data;
            this.error = error == null ? "" : error;
            this.viaBinder = viaBinder;
            this.fetchedAt = fetchedAt;
        }
    }

    private static final class CacheEntry {
        final long to;
        final long atElapsed;
        final QueryResult result;

        CacheEntry(long to, long atElapsed, QueryResult result) {
            this.to = to;
            this.atElapsed = atElapsed;
            this.result = result;
        }
    }

    private static final LinkedHashMap<Long, CacheEntry> RANGE_CACHE =
            new LinkedHashMap<Long, CacheEntry>(8, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Long, CacheEntry> eldest) {
                    return size() > MAX_CACHED_RANGES;
                }
            };
    private static volatile String lastError = "";

    private RealUsage() {
    }

    public static boolean installed(Context context) {
        if (context == null) return false;
        try {
            context.getPackageManager().getPackageInfo(MODULE_PKG, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    public static String lastError() {
        return lastError;
    }

    /** 今日各应用的真实使用时长（毫秒）。读不到时返回空表，不抛异常。 */
    public static Map<String, Long> today(Context context) {
        return queryToday(context, false).data;
    }

    public static QueryResult queryToday(Context context, boolean forceRefresh) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.set(java.util.Calendar.HOUR_OF_DAY, 0);
        c.set(java.util.Calendar.MINUTE, 0);
        c.set(java.util.Calendar.SECOND, 0);
        c.set(java.util.Calendar.MILLISECOND, 0);
        return query(context, c.getTimeInMillis(), System.currentTimeMillis(), forceRefresh);
    }

    public static Map<String, Long> range(Context context, long from, long to) {
        return query(context, from, to, false).data;
    }

    /**
     * 查询指定时间窗口内 UsagePlus 的各包名使用时长。
     * 仅缓存成功响应；遇到未授权/超时/异常不缓存，确保下次切换或点按重试立刻生效。
     */
    public static synchronized QueryResult query(Context context, long from, long to,
                                                 boolean forceRefresh) {
        long nowElapsed = SystemClock.elapsedRealtime();
        if (!forceRefresh) {
            CacheEntry hit = RANGE_CACHE.get(from);
            if (hit != null && Math.abs(to - hit.to) < CACHE_MS
                    && nowElapsed - hit.atElapsed < CACHE_MS) {
                lastError = hit.result.error;
                return hit.result;
            }
        }
        if (context == null || !installed(context)) {
            lastError = "未安装 UsagePlus";
            return new QueryResult(false, Collections.emptyMap(), lastError, false,
                    System.currentTimeMillis());
        }

        // 1. 优先尝试直接 Binder 调用（同工作区可信 UID 放行时零 su 开销、秒返）
        String binderRaw = callDirectBinder(context, from, to);
        if (binderRaw != null) {
            Map<String, Long> parsed = parseSummary(binderRaw);
            lastError = "";
            QueryResult res = new QueryResult(true, parsed, "", true, System.currentTimeMillis());
            RANGE_CACHE.put(from, new CacheEntry(to, nowElapsed, res));
            return res;
        }

        // 2. 回退 Root shell 通道
        if (!RootBridge.available()) {
            lastError = "未获得 root";
            return new QueryResult(false, Collections.emptyMap(), lastError, false,
                    System.currentTimeMillis());
        }
        String[] errOut = new String[]{""};
        String raw = callSummaryViaSu(from, to, errOut);
        if (raw == null) {
            lastError = errOut[0].isEmpty() ? "UsagePlus 无响应" : errOut[0];
            return new QueryResult(false, Collections.emptyMap(), lastError, false,
                    System.currentTimeMillis());
        }
        Map<String, Long> parsed = parseSummary(raw);
        lastError = "";
        QueryResult res = new QueryResult(true, parsed, "", false, System.currentTimeMillis());
        RANGE_CACHE.put(from, new CacheEntry(to, nowElapsed, res));
        return res;
    }

    public static synchronized void invalidate() {
        RANGE_CACHE.clear();
        lastError = "";
    }

    private static String callDirectBinder(Context context, long from, long to) {
        try {
            ContentResolver resolver = context.getContentResolver();
            Bundle b = resolver.call(Uri.parse(URI), "summary", from + ":" + to, null);
            if (b == null) return null;
            if (!b.getBoolean("ok", true)) return null;
            return b.getString("summary");
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 以 root 调模块的只读汇总；拿不到返回 null 并填充错误原因。 */
    private static String callSummaryViaSu(long from, long to, String[] errOut) {
        String cmd = "content call --uri " + URI + " --method summary --arg '" + from + ":" + to + "'";
        Process process = null;
        try {
            process = new ProcessBuilder("su", "-c", cmd)
                    .redirectErrorStream(true)
                    .start();
            final Process proc = process;
            final StringBuilder sb = new StringBuilder();
            Thread reader = new Thread(() -> {
                try (BufferedReader r = new BufferedReader(new InputStreamReader(proc.getInputStream()))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        sb.append(line).append('\n');
                        if (sb.length() > 512 * 1024) break;
                    }
                } catch (Throwable ignored) {
                }
            }, "real-usage");
            reader.setDaemon(true);
            reader.start();
            if (!process.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) {
                process.destroyForcibly();
                errOut[0] = "UsagePlus 读取超时";
                return null;
            }
            reader.join(300);
            String out = sb.toString();
            if (out.contains("ok=false")) {
                errOut[0] = "UsagePlus 返回失败";
                return null;
            }
            int key = out.indexOf("summary=");
            if (key < 0) {
                if (out.contains("SecurityException")) errOut[0] = "UsagePlus 拒绝调用";
                else if (out.contains("Could not find provider")) errOut[0] = "UsagePlus 未启用";
                else errOut[0] = "UsagePlus 无响应";
                return null;
            }
            int start = key + "summary=".length();
            int end = findSummaryEnd(out, start);
            return out.substring(start, end).trim();
        } catch (Throwable t) {
            errOut[0] = "读取失败：" + t.getClass().getSimpleName();
            return null;
        } finally {
            if (process != null) {
                try {
                    process.destroy();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /**
     * 精确截断 Android {@code Bundle.toString()} 里的 {@code summary=...} 值：
     * 无论字段在 Bundle 里排在最前、中间还是末尾（后接 {@code , key=}、{@code }} 或 {@code ]}），
     * 都不会把尾部 {@code }} 粘到最后一个包名的毫秒数里导致解析丢失。
     */
    static int findSummaryEnd(String out, int start) {
        int end = out.length();
        int comma = out.indexOf(", ", start);
        if (comma >= 0 && comma < end) end = comma;
        int brace = out.indexOf('}', start);
        if (brace >= 0 && brace < end) end = brace;
        int bracket = out.indexOf(']', start);
        if (bracket >= 0 && bracket < end) end = bracket;
        int nl = out.indexOf('\n', start);
        if (nl >= 0 && nl < end) end = nl;
        int cr = out.indexOf('\r', start);
        if (cr >= 0 && cr < end) end = cr;
        return end;
    }

    static Map<String, Long> parseSummary(String raw) {
        Map<String, Long> result = new LinkedHashMap<>();
        if (raw == null || raw.trim().isEmpty()) return result;
        for (String part : raw.split("\\|")) {
            int i = part.lastIndexOf(':');
            if (i <= 0 || i == part.length() - 1) continue;
            String pkg = part.substring(0, i).trim();
            String msStr = part.substring(i + 1).trim();
            if (pkg.isEmpty() || msStr.isEmpty()) continue;
            try {
                long ms = Math.max(0L, Long.parseLong(msStr));
                if (ms > 0L) result.put(pkg, ms);
            } catch (Throwable ignored) {
            }
        }
        return result;
    }
}
