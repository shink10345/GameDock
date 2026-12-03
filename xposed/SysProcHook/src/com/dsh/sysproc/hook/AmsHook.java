package com.dsh.sysproc.hook;

import android.app.ActivityManager;
import android.app.ActivityManager.RunningAppProcessInfo;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Binder;

import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 在 ActivityManagerService 上做两件事：
 *
 * <ol>
 *   <li>{@code getRunningAppProcesses()}：把调用方临时换成系统身份（uid 1000），
 *       AMS 的 {@code isGetTasksAllowed()} 就会返回 true，于是返回全部进程，
 *       而不是只返回调用方自己的进程；</li>
 *   <li>{@code getProcessMemoryInfo(int[])}：同样临时换身份，让游戏坞能读到
 *       其它进程的 PSS（否则非本进程的 pid 全是 0）。</li>
 * </ol>
 *
 * <p>只对 {@code com.dsh.gamedock} 生效，其它应用看到的仍是系统原本的过滤结果。
 * {@link Binder#clearCallingIdentity()} 只影响当前 binder 线程，after 钩子里立即还原。</p>
 */
public final class AmsHook {

    /** 与游戏坞约定的标记：列表第一个元素的 processName，用于确认模块在线。 */
    public static final String MARKER = "dsh:sysproc";
    /** 协议版本，放在标记项的 lru 字段里。 */
    public static final int PROTOCOL = 1;

    private static final String AMS = "com.android.server.am.ActivityManagerService";
    private static final String TARGET_PKG = "com.dsh.gamedock";
    private static final String EXTRA = "sysproc_identity";
    private static final String TAG = Entry.TAG;

    private static volatile boolean installed;
    /** -1 未解析；-2 解析失败（下次继续重试，避免启动早期永久关闭）。 */
    private static volatile int targetUid = -1;

    private AmsHook() {
    }

    public static synchronized void install(ClassLoader cl) {
        if (installed) return;
        installed = true;
        int ok = 0;
        try {
            Class<?> ams = XposedHelpers.findClass(AMS, cl);
            ok += hookRunning(ams);
            ok += hookMemory(ams);
            XposedBridge.log("[" + TAG + "] hooks installed: " + ok + "/2");
        } catch (Throwable t) {
            XposedBridge.log("[" + TAG + "] install failed: " + t);
        }
    }

    private static int hookRunning(Class<?> ams) {
        try {
            XposedHelpers.findAndHookMethod(ams, "getRunningAppProcesses", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (isTargetCaller()) {
                        try {
                            param.setObjectExtra(EXTRA, Binder.clearCallingIdentity());
                        } catch (Throwable t) {
                            XposedBridge.log("[" + TAG + "] clear identity failed: " + t);
                        }
                    }
                }

                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    Object token = param.getObjectExtra(EXTRA);
                    if (token == null) return;
                    Binder.restoreCallingIdentity(((Long) token).longValue());
                    param.setObjectExtra(EXTRA, null);
                    try {
                        decorate(param);
                    } catch (Throwable t) {
                        XposedBridge.log("[" + TAG + "] decorate failed: " + t);
                    }
                }
            });
            return 1;
        } catch (Throwable t) {
            XposedBridge.log("[" + TAG + "] hook getRunningAppProcesses failed: " + t);
            return 0;
        }
    }

    private static int hookMemory(Class<?> ams) {
        try {
            XposedHelpers.findAndHookMethod(ams, "getProcessMemoryInfo", int[].class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (isTargetCaller()) {
                        try {
                            param.setObjectExtra(EXTRA, Binder.clearCallingIdentity());
                        } catch (Throwable t) {
                            XposedBridge.log("[" + TAG + "] clear identity failed: " + t);
                        }
                    }
                }

                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    Object token = param.getObjectExtra(EXTRA);
                    if (token != null) {
                        Binder.restoreCallingIdentity(((Long) token).longValue());
                        param.setObjectExtra(EXTRA, null);
                    }
                }
            });
            return 1;
        } catch (Throwable t) {
            XposedBridge.log("[" + TAG + "] hook getProcessMemoryInfo failed: " + t);
            return 0;
        }
    }

    // ------------------------------------------------------------------
    // 数据装饰：补 /proc 里的原生系统进程 + 在线标记
    // ------------------------------------------------------------------

    private static void decorate(XC_MethodHook.MethodHookParam param) {
        Object raw = param.getResult();
        List<RunningAppProcessInfo> list = new ArrayList<>();
        if (raw instanceof List) {
            for (Object o : (List<?>) raw) {
                if (o instanceof RunningAppProcessInfo) list.add((RunningAppProcessInfo) o);
            }
        }

        Set<Integer> known = new HashSet<>();
        for (RunningAppProcessInfo p : list) known.add(p.pid);

        // AMS 只管理应用进程；/proc 能补上 surfaceflinger、logd、zygote 这类原生系统进程。
        // system_server 属于 readproc 组（gid 3009），可以看全；读不到就安静跳过。
        try {
            list.addAll(scanProc(known));
        } catch (Throwable t) {
            XposedBridge.log("[" + TAG + "] /proc scan skipped: " + t);
        }

        RunningAppProcessInfo marker = new RunningAppProcessInfo(MARKER, 0, null);
        marker.uid = 0;
        marker.importance = RunningAppProcessInfo.IMPORTANCE_GONE;
        marker.lru = PROTOCOL;
        list.add(marker);
        param.setResult(list);
    }

    private static final class PkgCache {
        long at;
        String[] pkgs;
    }

    private static final Map<Integer, PkgCache> PKG_CACHE = new HashMap<>();
    private static final long PKG_TTL_MS = 60_000L;

    private static String[] packagesForUid(int uid) {
        Context ctx = systemContext();
        if (ctx == null) return null;
        synchronized (PKG_CACHE) {
            PkgCache c = PKG_CACHE.get(uid);
            long now = System.currentTimeMillis();
            if (c != null && now - c.at < PKG_TTL_MS) return c.pkgs;
            String[] pkgs = null;
            try {
                pkgs = ctx.getPackageManager().getPackagesForUid(uid);
            } catch (Throwable ignored) {
            }
            PkgCache nc = new PkgCache();
            nc.at = now;
            nc.pkgs = pkgs;
            PKG_CACHE.put(uid, nc);
            return pkgs;
        }
    }

    private static ArrayList<RunningAppProcessInfo> scanProc(Set<Integer> known) {
        ArrayList<RunningAppProcessInfo> out = new ArrayList<>();
        File[] dirs = new File("/proc").listFiles();
        if (dirs == null) return out;
        int limit = 0;
        for (File dir : dirs) {
            if (limit >= 700) break;
            String name = dir.getName();
            if (name.isEmpty() || !Character.isDigit(name.charAt(0))) continue;
            int pid;
            try {
                pid = Integer.parseInt(name);
            } catch (Throwable t) {
                continue;
            }
            if (pid <= 0 || known.contains(pid)) continue;
            try {
                String cmd = readCmdline(dir);
                if (cmd == null || cmd.isEmpty()) continue; // 内核线程没有 cmdline
                if (cmd.length() > 180) cmd = cmd.substring(0, 180);
                int uid = readUid(dir);
                if (uid < 0) continue;
                RunningAppProcessInfo info = new RunningAppProcessInfo(
                        cmd, pid, matchPackages(cmd, packagesForUid(uid)));
                info.uid = uid;
                // 原生进程没有 AMS importance，留 -1，避免界面显示成「缓存」。
                info.importance = -1;
                out.add(info);
                limit++;
            } catch (Throwable ignored) {
                // 进程可能刚好退出
            }
        }
        return out;
    }

    /** uid 常挂多个包（uid 1000 下几十个），按进程名匹配；失败时不上报包名。 */
    private static String[] matchPackages(String procName, String[] pkgs) {
        if (pkgs == null || pkgs.length == 0 || procName == null) return null;
        String base = procName;
        int slash = base.lastIndexOf('/');
        if (slash >= 0) base = base.substring(slash + 1);
        int colon = base.indexOf(':');
        if (colon > 0) base = base.substring(0, colon);
        for (String p : pkgs) {
            if (p != null && p.equals(base)) return new String[]{p};
        }
        for (String p : pkgs) {
            if (p != null && base.startsWith(p + ":")) return new String[]{p};
        }
        return pkgs.length == 1 && pkgs[0] != null ? new String[]{pkgs[0]} : null;
    }

    private static String readCmdline(File dir) throws Exception {
        byte[] buf = new byte[512];
        int r;
        try (FileInputStream in = new FileInputStream(new File(dir, "cmdline"))) {
            r = in.read(buf);
        }
        if (r <= 0) return "";
        StringBuilder sb = new StringBuilder(r);
        for (int i = 0; i < r; i++) {
            int b = buf[i] & 0xff;
            if (b == 0) {
                if (sb.length() > 0) sb.append(' ');
            } else if (b >= 0x20 && b < 0x7f) {
                sb.append((char) b);
            } else {
                sb.append('?');
            }
        }
        return sb.toString().trim();
    }

    private static int readUid(File dir) throws Exception {
        try (FileInputStream in = new FileInputStream(new File(dir, "status"))) {
            byte[] buf = new byte[2048];
            int r = in.read(buf);
            String s = new String(buf, 0, Math.max(0, r), "UTF-8");
            int i = s.indexOf("\nUid:");
            if (i >= 0) {
                String line = s.substring(i + 1);
                int nl = line.indexOf('\n');
                if (nl >= 0) line = line.substring(0, nl);
                String[] parts = line.substring(4).trim().split("\\s+");
                if (parts.length > 0) return Integer.parseInt(parts[0]);
            }
        }
        return -1;
    }

    private static volatile Context sContext;

    private static Context systemContext() {
        Context cached = sContext;
        if (cached != null) return cached;
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object thread = method(at, "currentActivityThread").invoke(null);
            if (thread != null) {
                Object ctx = method(at, "getSystemContext").invoke(thread);
                if (ctx instanceof Context) {
                    sContext = (Context) ctx;
                    return sContext;
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            Class<?> ag = Class.forName("android.app.AppGlobals");
            Object app = method(ag, "getInitialApplication").invoke(null);
            if (app instanceof Context) {
                sContext = (Context) app;
                return sContext;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** 系统类里的方法多为 @hide，优先找 public，找不到再找 declared 并放开访问。 */
    private static java.lang.reflect.Method method(Class<?> cls, String name, Class<?>... args)
            throws NoSuchMethodException {
        try {
            return cls.getMethod(name, args);
        } catch (NoSuchMethodException e) {
            java.lang.reflect.Method m = cls.getDeclaredMethod(name, args);
            m.setAccessible(true);
            return m;
        }
    }

    private static boolean isTargetCaller() {
        try {
            int uid = Binder.getCallingUid();
            // 系统/root 调用直接跳过：既不是目标，也避免在启动早期就去解析包名。
            if (uid < 10000) return false;
            return uid == targetUid();
        } catch (Throwable t) {
            return false;
        }
    }

    private static int targetUid() {
        int cached = targetUid;
        if (cached >= 0) return cached;
        int uid = -2;
        try {
            Context ctx = systemContext();
            if (ctx != null) {
                uid = ctx.getPackageManager()
                        .getApplicationInfo(TARGET_PKG, 0).uid;
                if (uid >= 0) XposedBridge.log("[" + TAG + "] target uid=" + uid);
            }
        } catch (PackageManager.NameNotFoundException e) {
            XposedBridge.log("[" + TAG + "] target package missing");
        } catch (Throwable t) {
            XposedBridge.log("[" + TAG + "] resolve target uid failed: " + t);
        }
        targetUid = uid;
        return uid;
    }
}
