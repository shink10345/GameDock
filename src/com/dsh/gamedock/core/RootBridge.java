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

    private static Boolean cached;

    /** 只读缓存，不触发 su（主线程安全）。 */
    public static boolean cached() {
        return cached != null && cached;
    }

    /** 是否已获取 root（带缓存，探测有开销）。 */
    public static boolean available() {
        if (cached == null) cached = probe();
        return cached;
    }

    /** 强制重新探测（用户刚授权 root 时可以调）。 */
    public static boolean probe() {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", "id"});
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
            }
            p.waitFor();
            return sb.toString().contains("uid=0");
        } catch (Throwable t) {
            return false;
        }
    }

    /** 供设置页显示：探测失败原因/最后结果。 */
    public static String describe() {
        return available() ? "已授权 root" : "未检测到 root";
    }
}
