package com.dsh.gamedock.core;

import android.content.Context;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.regex.Pattern;

/**
 * Root 探测与实用提权通道（默认关闭，仅在用户主动开启「Root 增强」后按需调用）。
 *
 * <p>实际用途：
 * 1) 无 LSPosed 模块时为计时服务提供进程存活/前台可见性兜底探测；
 * 2) 一键授予「使用情况访问」与「忽略电池优化」后台权限；
 * 3) 系统进程调试页的 {@code ps} 备用通道与 UsagePlus 真实时长对照读取。</p>
 */
public final class RootBridge {

    private static final Pattern SAFE_PKG = Pattern.compile("^[A-Za-z0-9._]+$");
    private static volatile Boolean cached;

    /** 只读缓存，不触发 su（主线程安全）。 */
    public static boolean cached() {
        Boolean v = cached;
        return v != null && v;
    }

    /** 是否已获取 root（带缓存，探测有开销）。 */
    public static boolean available() {
        Boolean v = cached;
        if (v == null) return probe();
        return v;
    }

    /** 强制重新探测（用户刚授权 root 时可以调）。 */
    public static boolean probe() {
        String out = exec("id", 3);
        boolean ok = out != null && out.contains("uid=0");
        cached = ok;
        return ok;
    }

    /**
     * 一键授予游戏坞后台计时所需的两项系统权限：
     * 1) 使用情况访问（GET_USAGE_STATS）；
     * 2) 忽略电池优化白名单（deviceidle whitelist）。
     *
     * @return true 表示 su 执行成功（调用方应再以系统 API 复核生效状态）
     */
    public static boolean grantTrackingPermissions(Context context) {
        if (context == null) return false;
        String pkg = context.getPackageName();
        if (pkg == null || !SAFE_PKG.matcher(pkg).matches()) return false;
        if (!available()) return false;
        String cmd = "appops set " + pkg + " GET_USAGE_STATS allow"
                + " && dumpsys deviceidle whitelist +" + pkg
                + " && echo GD_GRANT_OK";
        String out = exec(cmd, 5);
        return out != null && out.contains("GD_GRANT_OK");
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
