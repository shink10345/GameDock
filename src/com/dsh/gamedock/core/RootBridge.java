package com.dsh.gamedock.core;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/**
 * Root 探测与提权通道。
 *
 * <p>只做能力探测：能通过 {@code su -c id} 拿到 root 才算可用。
 * 增强功能（预测性返回的整页位移/圆角）默认关闭，需用户在设置里手动开启。</p>
 */
public final class RootBridge {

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
        Process p = null;
        try {
            p = new ProcessBuilder("su", "-c", "id")
                    .redirectErrorStream(true)
                    .start();
            final Process proc = p;
            final StringBuilder sb = new StringBuilder();
            Thread reader = new Thread(() -> {
                try (BufferedReader r = new BufferedReader(new InputStreamReader(proc.getInputStream()))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        sb.append(line);
                        if (sb.length() > 4096) break;
                    }
                } catch (Throwable ignored) {
                }
            }, "root-probe");
            reader.setDaemon(true);
            reader.start();
            boolean done = p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS);
            if (!done) {
                p.destroyForcibly();
                cached = false;
                return false;
            }
            reader.join(300);
            boolean ok = sb.toString().contains("uid=0");
            cached = ok;
            return ok;
        } catch (Throwable t) {
            cached = false;
            return false;
        } finally {
            if (p != null) {
                try {
                    p.destroy();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /** 供设置页显示：探测失败原因/最后结果。 */
    public static String describe() {
        return available() ? "已授权 root" : "未检测到 root";
    }
}
