package com.dsh.gamedock.core;

import android.app.ActivityManager;
import android.app.ActivityManager.RunningAppProcessInfo;
import android.content.Context;
import android.os.Debug;

import com.dsh.gamedock.data.Prefs;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 系统级运行进程桥。
 *
 * <p>两条通道，优先用第一条：</p>
 * <ol>
 *   <li><b>LSPosed 模块</b>（UsagePlus / {@code com.dsh.usageplus}，作用域「系统框架」）：
 *       进程桥已合并进 UsagePlus，模块在 ActivityManagerService 里把游戏坞的调用临时提升到
 *       系统身份，所以这里仍然只调用公开的 {@link ActivityManager#getRunningAppProcesses()}
 *       与 {@link ActivityManager#getProcessMemoryInfo(int[])}，不需要隐藏 API，也不需要
 *       root。模块会在列表里放一个 {@code dsh:sysproc} 标记，用来确认在线。</li>
 *   <li><b>root 备用</b>（隐藏功能「root 增强」开启时）：用 {@code su -c ps} 直读内核
 *       进程表。没有模块、或者模块还没在 LSPosed 里启用时仍能看进程。</li>
 * </ol>
 *
 * <p>本类所有方法都可能阻塞（binder / su），必须在后台线程调用。</p>
 */
public final class ProcBridge {

    public static final int SOURCE_NONE = 0;
    public static final int SOURCE_MODULE = 1;
    public static final int SOURCE_ROOT = 2;

    /** 进程桥已并入 UsagePlus（1.3.0 起），标记与协议沿用旧值以便兼容。 */
    public static final String MODULE_PKG = "com.dsh.usageplus";
    public static final int MODULE_MIN_VERSION_CODE = 4;
    public static final String MODULE_MARKER = "dsh:sysproc";
    /** 与模块 AmsHook.PROTOCOL 对应。 */
    public static final int MODULE_PROTOCOL = 1;

    private ProcBridge() {
    }

    /** 一次快照。list 已按「系统在前、内存大的在前」排序。 */
    public static final class Snapshot {
        public int source = SOURCE_NONE;
        public long at;
        public long costMs;
        public String error = "";
        public final List<ProcInfo> list = new ArrayList<>();
        public int systemCount;
        public int appCount;
        /** 模块 1.4.0 进程快照的时间；0=没拿到（模块旧版本或钩子没跑）。 */
        public long procsAt;

        public boolean available() {
            return source != SOURCE_NONE;
        }

        public String sourceLabel() {
            switch (source) {
                case SOURCE_MODULE: return "LSPosed · 系统框架";
                case SOURCE_ROOT: return "root 备用通道";
                default: return "未连接";
            }
        }
    }

    public static Snapshot load(Context context) {
        long t0 = System.currentTimeMillis();
        Snapshot s = new Snapshot();
        try {
            loadModule(context, s);
        } catch (Throwable t) {
            s.error = "模块通道失败：" + shortError(t);
        }
        boolean rootEnhance = false;
        try {
            rootEnhance = Prefs.get().rootEnhance();
        } catch (Throwable ignored) {
            // Prefs 还没初始化时只走模块通道。
        }
        if (!s.available() && rootEnhance) {
            try {
                loadRoot(context, s);
            } catch (Throwable t) {
                if (s.error.isEmpty()) s.error = "root 通道失败：" + shortError(t);
            }
        }
        s.at = System.currentTimeMillis();
        s.costMs = s.at - t0;
        if (s.available()) {
            sort(s.list);
            s.systemCount = 0;
            s.appCount = 0;
            for (ProcInfo p : s.list) {
                if (p.system()) s.systemCount++; else s.appCount++;
            }
            s.error = "";
        }
        return s;
    }

    /** 进程状态：只用来做「进程还在不在」的判断，不参与界面展示。 */
    public static final int PROC_GONE = -1;
    public static final int PROC_UNKNOWN = -2;

    /**
     * 轻量查询某个包是否有进程在跑（不取内存，比 {@link #load} 便宜得多）。
     *
     * @return 进程的 importance（&gt;0），或 0（存在但拿不到 importance，root 通道），
     *         {@link #PROC_GONE} 明确不在，{@link #PROC_UNKNOWN} 通道不可用/模块未启用。
     */
    public static int importanceOf(Context context, String pkg) {
        if (pkg == null || pkg.isEmpty()) return PROC_UNKNOWN;
        List<RunningAppProcessInfo> raws;
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return PROC_UNKNOWN;
            raws = am.getRunningAppProcesses();
        } catch (Throwable t) {
            return PROC_UNKNOWN;
        }
        if (raws == null || raws.isEmpty()) return PROC_UNKNOWN;
        boolean moduleOnline = false;
        for (RunningAppProcessInfo p : raws) {
            if (p != null && MODULE_MARKER.equals(p.processName) && p.pid == 0) {
                moduleOnline = true;
                break;
            }
        }
        if (!moduleOnline) {
            return probeRootImportance(pkg);
        }
        int best = Integer.MAX_VALUE;
        boolean found = false;
        for (RunningAppProcessInfo p : raws) {
            if (p == null || p.pid <= 0) continue;
            boolean match = pkg.equals(p.processName);
            if (!match && p.processName != null && p.processName.startsWith(pkg + ":")) {
                match = true;   // 子进程（如 pkg:remote）同样说明应用还活着
            }
            if (!match && p.pkgList != null) {
                for (String name : p.pkgList) {
                    if (pkg.equals(name)) {
                        match = true;
                        break;
                    }
                }
            }
            if (match) {
                found = true;
                if (p.importance > 0 && p.importance < best) {
                    best = p.importance;
                }
            }
        }
        if (!found) return PROC_GONE;
        return best == Integer.MAX_VALUE ? 0 : best;
    }

    private static final Pattern SAFE_PKG = Pattern.compile("^[A-Za-z0-9._]+$");
    private static final long ROOT_PROBE_CACHE_MS = 2000L;
    private static volatile String lastProbePkg = "";
    private static volatile int lastProbeResult = PROC_UNKNOWN;
    private static volatile long lastProbeAt;

    /** 快速判断 UsagePlus（LSPosed）系统框架进程桥当前是否在线（不拉起 su）。 */
    public static boolean isModuleOnline(Context context) {
        if (context == null) return false;
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return false;
            List<RunningAppProcessInfo> raws = am.getRunningAppProcesses();
            if (raws == null) return false;
            for (RunningAppProcessInfo p : raws) {
                if (p != null && MODULE_MARKER.equals(p.processName) && p.pid == 0) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /**
     * Root 增强兜底探测（仅在开启 Root 增强且 LSPosed 模块未在线时触发）：
     * 仅在游戏失焦 20 秒宽限到期后调用，带 2 秒去重缓存；先用 {@code pidof} 快路径，
     * 未命中时兜底扫描 {@code /proc/<pid>/cmdline}（兼容子进程），再读 {@code oom_score_adj}
     * 判断进程是否已被杀或仍在可见前台，避免小窗误停与杀进程漏停。
     */
    private static int probeRootImportance(String pkg) {
        if (pkg == null || !SAFE_PKG.matcher(pkg).matches()) return PROC_UNKNOWN;
        boolean enabled = false;
        try {
            enabled = Prefs.get().rootEnhance();
        } catch (Throwable ignored) {
        }
        if (!enabled || !RootBridge.available()) return PROC_UNKNOWN;
        long now = android.os.SystemClock.elapsedRealtime();
        if (pkg.equals(lastProbePkg) && now - lastProbeAt < ROOT_PROBE_CACHE_MS) {
            return lastProbeResult;
        }
        String cmd = "echo GD_OK; P=$(pidof " + pkg + " 2>/dev/null); "
                + "if [ -z \"$P\" ]; then "
                + "for d in /proc/[0-9]*; do "
                + "c=$(tr '\\0' ' ' < \"$d/cmdline\" 2>/dev/null); "
                + "case \"$c\" in \"" + pkg + "\"|\"" + pkg + " \"*|\"" + pkg + ":\"*) P=\"$P ${d#/proc/}\" ;; esac; "
                + "done; fi; "
                + "if [ -z \"$P\" ]; then echo GONE; else "
                + "for id in $P; do a=$(cat /proc/$id/oom_score_adj 2>/dev/null); "
                + "[ -n \"$a\" ] && echo \"ADJ:$a\"; done; fi";
        String out = RootBridge.exec(cmd, 3);
        int res;
        if (out == null || !out.contains("GD_OK")) {
            res = PROC_UNKNOWN;
        } else if (out.contains("GONE")) {
            res = PROC_GONE;
        } else {
            int minAdj = Integer.MAX_VALUE;
            for (String line : out.split("\n")) {
                if (!line.startsWith("ADJ:")) continue;
                try {
                    int adj = Integer.parseInt(line.substring(4).trim());
                    if (adj < minAdj) minAdj = adj;
                } catch (Throwable ignored) {
                }
            }
            if (minAdj == Integer.MAX_VALUE) {
                res = 0;
            } else {
                // oom_score_adj <= 100（FOREGROUND_APP_ADJ=0 / VISIBLE_APP_ADJ=100）说明仍在可见前台
                res = minAdj <= 100
                        ? RunningAppProcessInfo.IMPORTANCE_VISIBLE
                        : RunningAppProcessInfo.IMPORTANCE_CACHED;
            }
        }
        lastProbePkg = pkg;
        lastProbeResult = res;
        lastProbeAt = now;
        return res;
    }

    /**
     * 模块没给出标记时，补一句能落地的话：是没装、版本太老，还是装了没启用。
     * 合并进 UsagePlus 之后，「未连接」有两种完全不同的原因，不能只报一种。
     */
    public static String moduleHint(Context context, String base) {
        try {
            android.content.pm.PackageInfo info = context.getPackageManager()
                    .getPackageInfo(MODULE_PKG, 0);
            if (info.getLongVersionCode() < MODULE_MIN_VERSION_CODE) {
                return base + "：UsagePlus 版本过低（需 1.3.0+），当前 "
                        + info.versionName;
            }
            return base + "：请在 LSPosed 里启用 UsagePlus 并勾选「系统框架」，重启系统框架后生效";
        } catch (Throwable ignored) {
            return base + "：未安装 UsagePlus（真实使用时长）";
        }
    }

    // ------------------------------------------------------------------
    // 通道 1：LSPosed 模块（公开 API，模块在系统侧提权）
    // ------------------------------------------------------------------

    private static void loadModule(Context context, Snapshot s) {
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) {
            s.error = "系统没有 ActivityManager";
            return;
        }
        List<RunningAppProcessInfo> raws = am.getRunningAppProcesses();
        if (raws == null || raws.isEmpty()) {
            s.error = moduleHint(context, "模块未启用（系统只返回本进程）");
            return;
        }
        boolean online = false;
        int protocol = -1;
        for (RunningAppProcessInfo p : raws) {
            if (p != null && MODULE_MARKER.equals(p.processName) && p.pid == 0) {
                online = true;
                protocol = p.lru;
                break;
            }
        }
        if (!online) {
            s.error = moduleHint(context, "模块未启用（系统只返回本进程）");
            return;
        }
        if (protocol != MODULE_PROTOCOL) {
            s.error = "模块协议不匹配（" + protocol + "），请升级 UsagePlus";
            return;
        }

        Map<Integer, Integer> mem = new HashMap<>();
        List<Integer> pids = new ArrayList<>();
        for (RunningAppProcessInfo p : raws) {
            if (p == null || p.pid <= 0 || MODULE_MARKER.equals(p.processName)) continue;
            ProcInfo info = new ProcInfo();
            info.pid = p.pid;
            info.uid = p.uid;
            info.name = clean(p.processName);
            info.pkg = firstPackage(p.pkgList);
            info.importance = p.importance;
            s.list.add(info);
            pids.add(p.pid);
        }
        if (s.list.isEmpty()) {
            s.error = "模块返回空进程列表";
            return;
        }
        // 每批 200 个 pid，避免 binder 事务过大。
        for (int i = 0; i < pids.size(); i += 200) {
            int end = Math.min(pids.size(), i + 200);
            int[] batch = new int[end - i];
            for (int k = i; k < end; k++) batch[k - i] = pids.get(k);
            try {
                Debug.MemoryInfo[] infos = am.getProcessMemoryInfo(batch);
                if (infos == null) continue;
                for (int k = 0; k < batch.length && k < infos.length; k++) {
                    if (infos[k] == null) continue;
                    int kb = infos[k].getTotalPss();
                    if (kb > 0) mem.put(batch[k], kb);
                }
            } catch (Throwable ignored) {
                // 个别 pid 已退出时系统可能整体报错，下一批继续。
            }
        }
        for (ProcInfo p : s.list) {
            Integer kb = mem.get(p.pid);
            if (kb != null) p.memKb = kb;
        }
        // UsagePlus 1.4.0：模块每 3 秒在 system_server 里采 /proc，能补 AMS 没有的
        // ppid / 线程数 / 进程状态 / 启动时间 / oom_score_adj。快照过旧就忽略，
        // 不影响旧版模块和 root 通道。
        ModuleProcs.Snapshot extra = ModuleProcs.snapshot(context);
        if (extra.usable()) {
            for (ProcInfo p : s.list) {
                ProcInfo e = extra.byPid.get(p.pid);
                if (e == null) continue;
                if (p.ppid <= 0) p.ppid = e.ppid;
                if (p.threads <= 0) p.threads = e.threads;
                if (p.state == null || p.state.isEmpty()) p.state = e.state;
                p.startedAt = e.startedAt;
                p.oomAdj = e.oomAdj;
                if (p.memKb <= 0 && e.memKb > 0) {
                    p.memKb = e.memKb;
                    p.memIsRss = true;
                }
            }
            s.procsAt = extra.at;
        }
        s.source = SOURCE_MODULE;
    }

    // ------------------------------------------------------------------
    // 通道 2：root 备用（ps 直读）
    // ------------------------------------------------------------------

    private static final Pattern PS_ROW = Pattern.compile(
            "^\\s*(\\d+)\\s+(\\d+)\\s+(\\d+)\\s+(\\S+)\\s+(\\d+)\\s+(.+)$");

    private static void loadRoot(Context context, Snapshot s) {
        if (!RootBridge.cached() && !RootBridge.probe()) {
            s.error = "未授权 root";
            return;
        }
        String out = execPs();
        if (out == null || out.trim().isEmpty()) {
            s.error = "root 通道没有输出";
            return;
        }
        Map<Integer, String[]> pkgCache = new HashMap<>();
        String[] lines = out.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (i == 0 || line.trim().isEmpty()) continue;
            Matcher m = PS_ROW.matcher(line);
            if (!m.matches()) continue;
            ProcInfo p = new ProcInfo();
            try {
                p.pid = Integer.parseInt(m.group(1));
                p.ppid = Integer.parseInt(m.group(2));
                p.uid = Integer.parseInt(m.group(3));
                p.state = m.group(4);
                p.memKb = Integer.parseInt(m.group(5));
            } catch (Throwable t) {
                continue;
            }
            String args = m.group(6).trim();
            if (args.isEmpty() || args.charAt(0) == '[') continue; // 内核线程
            if (args.startsWith("ps -A") || args.contains("PID,PPID,UID")) continue;
            p.name = clean(args);
            String[] pkgs = packagesForUid(context, p.uid, pkgCache);
            p.pkg = pickPackage(p.name, pkgs);
            s.list.add(p);
        }
        if (s.list.isEmpty()) {
            s.error = "root 通道解析为空";
            return;
        }
        s.source = SOURCE_ROOT;
    }

    private static String execPs() {
        Process p = null;
        try {
            p = new ProcessBuilder("su", "-c", "ps -A -o PID,PPID,UID,STAT,RSS,ARGS -w")
                    .redirectErrorStream(true)
                    .start();
            final Process proc = p;
            final StringBuilder sb = new StringBuilder(64 * 1024);
            Thread reader = new Thread(() -> {
                try (BufferedReader r = new BufferedReader(new InputStreamReader(proc.getInputStream()))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        sb.append(line).append('\n');
                        if (sb.length() > 1024 * 1024) break;
                    }
                } catch (Throwable ignored) {
                }
            }, "proc-ps");
            reader.setDaemon(true);
            reader.start();
            if (!p.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) {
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

    private static String[] packagesForUid(Context context, int uid, Map<Integer, String[]> cache) {
        if (uid < 0) return null;
        if (cache.containsKey(uid)) return cache.get(uid);
        String[] pkgs = null;
        try {
            pkgs = context.getPackageManager().getPackagesForUid(uid);
        } catch (Throwable ignored) {
        }
        cache.put(uid, pkgs);
        return pkgs;
    }

    /**
     * uid 常对应多个包（uid 1000 下挂了几十个系统包），不能盲取第一个；
     * 先按进程名匹配包名，匹配不到且只有一个包时才用它。
     */
    private static String pickPackage(String procName, String[] pkgs) {
        if (pkgs == null || pkgs.length == 0 || procName == null) return "";
        String base = procName;
        int slash = base.lastIndexOf('/');
        if (slash >= 0) base = base.substring(slash + 1);
        int colon = base.indexOf(':');
        if (colon > 0) base = base.substring(0, colon);
        for (String p : pkgs) {
            if (p != null && p.equals(base)) return p;
        }
        for (String p : pkgs) {
            if (p != null && base.startsWith(p + ":")) return p;
        }
        return pkgs.length == 1 && pkgs[0] != null ? pkgs[0] : "";
    }

    // ------------------------------------------------------------------

    private static void sort(List<ProcInfo> list) {
        Collections.sort(list, (a, b) -> {
            if (a.system() != b.system()) return a.system() ? -1 : 1;
            if (a.memKb != b.memKb) return b.memKb - a.memKb;
            return a.pid - b.pid;
        });
    }

    private static String firstPackage(String[] pkgs) {
        return pkgs != null && pkgs.length > 0 && pkgs[0] != null ? pkgs[0] : "";
    }

    private static String clean(String s) {
        if (s == null) return "";
        s = s.trim();
        return s.length() > 120 ? s.substring(0, 120) + "…" : s;
    }

    private static String shortError(Throwable t) {
        String m = t.getClass().getSimpleName();
        if (t.getMessage() != null && !t.getMessage().isEmpty()) {
            String msg = t.getMessage();
            m += ": " + (msg.length() > 90 ? msg.substring(0, 90) : msg);
        }
        return m;
    }
}
