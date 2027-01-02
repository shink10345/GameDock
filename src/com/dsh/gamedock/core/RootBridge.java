package com.dsh.gamedock.core;

import android.content.Context;
import android.os.Build;
import android.os.SystemClock;

import com.dsh.gamedock.track.UsageAccess;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.regex.Pattern;

/**
 * Root 探测与实用提权通道（默认关闭，仅在用户主动开启「Root 增强」后按需调用）。
 *
 * <p>实际用途：
 * 1) 无 LSPosed 模块时为计时服务提供进程存活/前台可见性兜底探测；
 * 2) 一键授予「使用情况访问」「后台保活/电池白名单」与通知权限；
 * 3) 系统进程调试页的 {@code ps} 备用通道与 UsagePlus 真实时长对照读取。</p>
 */
public final class RootBridge {

    public static final class GrantResult {
        public final boolean suOk;
        public final boolean usageGranted;
        public final boolean batteryExempt;
        public final boolean notificationsGranted;

        GrantResult(boolean suOk, boolean usageGranted,
                    boolean batteryExempt, boolean notificationsGranted) {
            this.suOk = suOk;
            this.usageGranted = usageGranted;
            this.batteryExempt = batteryExempt;
            this.notificationsGranted = notificationsGranted;
        }
    }

    private static final Pattern SAFE_PKG = Pattern.compile("^[A-Za-z0-9._]+$");
    /** 失败结果短暂冷却 60 秒，避免后台轮询高频反复拉起 su；手动 probe() 不受限制。 */
    private static final long NEGATIVE_TTL_MS = 60_000L;

    private static volatile Boolean cached;
    private static volatile long cachedAt;

    /** 是否已至少探测过一次（主线程安全）。 */
    public static boolean isKnown() {
        return cached != null;
    }

    /** 只读缓存，不触发 su（主线程安全）。 */
    public static boolean cached() {
        Boolean v = cached;
        return v != null && v;
    }

    /** 清空探测缓存（关闭 Root 增强时调用）。 */
    public static void resetCache() {
        cached = null;
        cachedAt = 0L;
    }

    /** 是否已获取 root（带缓存；失败结果 60 秒后自动重测，防止临时超时后永久卡在未授权）。 */
    public static boolean available() {
        Boolean v = cached;
        if (v != null) {
            if (v) return true;
            if (SystemClock.elapsedRealtime() - cachedAt < NEGATIVE_TTL_MS) return false;
        }
        return probe();
    }

    /** 强制重新探测（用户刚授权 root 时调用）。 */
    public static boolean probe() {
        String out = exec("id", 3);
        boolean ok = out != null && out.contains("uid=0");
        cached = ok;
        cachedAt = SystemClock.elapsedRealtime();
        return ok;
    }

    /**
     * 一键授予游戏坞后台计时与保活所需的系统权限：
     * 1) 使用情况访问（GET_USAGE_STATS）；
     * 2) 允许后台运行（RUN_ANY_IN_BACKGROUND）与忽略电池优化白名单；
     * 3) Android 13+ 通知权限（POST_NOTIFICATIONS，供实时游玩通知与提醒使用）。
     */
    public static GrantResult grantTrackingPermissions(Context context) {
        if (context == null) return new GrantResult(false, false, false, false);
        String pkg = context.getPackageName();
        if (pkg == null || !SAFE_PKG.matcher(pkg).matches()) {
            return new GrantResult(false, false, false, false);
        }
        if (!probe()) {
            return new GrantResult(false, UsageAccess.has(context),
                    UsageAccess.ignoringBatteryOptimization(context),
                    UsageAccess.notificationsEnabled(context));
        }
        StringBuilder cmd = new StringBuilder();
        cmd.append("appops set ").append(pkg).append(" GET_USAGE_STATS allow 2>/dev/null; ");
        cmd.append("appops set ").append(pkg).append(" RUN_ANY_IN_BACKGROUND allow 2>/dev/null; ");
        cmd.append("dumpsys deviceidle whitelist +").append(pkg).append(" >/dev/null 2>&1; ");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            cmd.append("pm grant ").append(pkg)
                    .append(" android.permission.POST_NOTIFICATIONS 2>/dev/null; ");
        }
        cmd.append("echo GD_GRANT_OK");
        String out = exec(cmd.toString(), 6);
        boolean suOk = out != null && out.contains("GD_GRANT_OK");
        return new GrantResult(
                suOk,
                UsageAccess.has(context),
                UsageAccess.ignoringBatteryOptimization(context),
                UsageAccess.notificationsEnabled(context));
    }

    /** 以 root 执行单条受控命令，超时强制销毁并返回 null。 */
    public static String exec(String command, int timeoutSec) {
        Process p = null;
        try {
            p = new ProcessBuilder("su", "-c", command)
                    .redirectErrorStream(true)
                    .start();
            final Process proc = p;
            final StringBuilder sb = new StringBuilder();
            Thread reader = new Thread(() -> {
                try (BufferedReader r = new BufferedReader(new InputStreamReader(proc.getInputStream()))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        sb.append(line).append('\n');
                        if (sb.length() > 8192) break;
                    }
                } catch (Throwable ignored) {
                }
            }, "root-exec");
            reader.setDaemon(true);
            reader.start();
            boolean done = p.waitFor(Math.max(1, timeoutSec), java.util.concurrent.TimeUnit.SECONDS);
            if (!done) {
                p.destroyForcibly();
                return null;
            }
            reader.join(300);
            return sb.toString();
        } catch (Throwable t) {
            return null;
        } finally {
            if (p != null) {
                try {
                    p.destroy();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /** 供设置页显示：探测结果。 */
    public static String describe() {
        return available() ? "已授权 root" : "未检测到 root";
    }
}
