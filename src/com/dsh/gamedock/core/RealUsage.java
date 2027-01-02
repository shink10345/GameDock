package com.dsh.gamedock.core;

import android.content.Context;
import android.content.pm.PackageManager;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 读取 UsagePlus（com.dsh.usageplus）记录的真实使用时长。
 *
 * <p>UsagePlus 是同一套工作区里的 LSPosed 模块，在 system_server 里统计「亮屏 + 已解锁 + 前台」
 * 的真实片段。它把这个只读汇总开在自家 ContentProvider 的 {@code summary} 方法上，
 * 仅允许 system / root / 自身 UID 调用。游迹以 root 身份发起调用，因此需要「root 增强」已开启。</p>
 *
 * <p>返回值是 {@code pkg:ms} 用竖线拼的紧凑串，避免在 shell 输出里解析 JSON。结果缓存 60 秒。</p>
 */
public final class RealUsage {

    public static final String MODULE_PKG = "com.dsh.usageplus";
    private static final String URI = "content://com.dsh.usageplus.provider";
    private static final long CACHE_MS = 60_000L;

    private static Map<String, Long> cache;
    private static long cacheFrom;
    private static long cacheTo;
    private static long cacheAt;
    private static String lastError = "";

    private RealUsage() {
    }

    public static boolean installed(Context context) {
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
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.set(java.util.Calendar.HOUR_OF_DAY, 0);
        c.set(java.util.Calendar.MINUTE, 0);
        c.set(java.util.Calendar.SECOND, 0);
        c.set(java.util.Calendar.MILLISECOND, 0);
        return range(context, c.getTimeInMillis(), System.currentTimeMillis());
    }

    public static synchronized Map<String, Long> range(Context context, long from, long to) {
        long now = System.currentTimeMillis();
        if (cache != null && cacheFrom == from && Math.abs(to - cacheTo) < CACHE_MS
                && now - cacheAt < CACHE_MS) {
            return cache;
        }
        Map<String, Long> result = new LinkedHashMap<>();
        if (!RootBridge.available()) {
            lastError = "未获得 root";
            cache = result;
            cacheFrom = from;
            cacheTo = to;
            cacheAt = now;
            return result;
        }
        if (!installed(context)) {
            lastError = "未安装 UsagePlus";
            cache = result;
            cacheFrom = from;
            cacheTo = to;
            cacheAt = now;
            return result;
        }
        String raw = callSummary(from, to);
        if (raw == null) {
            cache = result;
            cacheFrom = from;
            cacheTo = to;
            cacheAt = now;
            return result;
        }
        for (String part : raw.split("\\|")) {
            int i = part.lastIndexOf(':');
            if (i <= 0 || i == part.length() - 1) continue;
            try {
                result.put(part.substring(0, i),
                        Math.max(0L, Long.parseLong(part.substring(i + 1).trim())));
            } catch (Throwable ignored) {
            }
        }
        lastError = result.isEmpty() ? "UsagePlus 暂无数据" : "";
        cache = result;
        cacheFrom = from;
        cacheTo = to;
        cacheAt = now;
        return result;
    }

    public static synchronized void invalidate() {
        cache = null;
        cacheAt = 0;
    }

    /** 以 root 调模块的只读汇总；拿不到返回 null。 */
    private static String callSummary(long from, long to) {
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
                lastError = "UsagePlus 读取超时";
                return null;
            }
            reader.join(300);
            String out = sb.toString();
            int key = out.indexOf("summary=");
            if (key < 0) {
                // 调用被拒（未授权 root / 模块未响应）时也走这里，给出可读原因。
                if (out.contains("SecurityException")) lastError = "UsagePlus 拒绝调用";
                else lastError = "UsagePlus 无响应";
                return null;
            }
            int start = key + "summary=".length();
            int end = out.indexOf(", ok=", start);
            if (end < 0) end = out.indexOf(']', start);
            if (end < 0) end = out.length();
            return out.substring(start, end);
        } catch (Throwable t) {
            lastError = "读取失败：" + t.getClass().getSimpleName();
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
}
