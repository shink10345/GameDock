package com.dsh.gamedock.core;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * 最近异常留痕：关键路径的 catch 不再无声吞掉。
 *
 * <p>只保留最近 {@link #MAX_ENTRIES} 条、只存位置/类型/简短信息/时间，
 * 不存堆栈与用户数据；相同位置+类型在短时间内重复出现只合并计数，
 * 避免轮询类异常刷屏。</p>
 *
 * <p>{@link #init(File)} 后记录落盘到 App 私有目录，进程被强杀 /
 * 崩溃重启后仍能在诊断页看到；未 init 时（如桌面纯逻辑测试）退化为
 * 纯内存行为。落盘失败一律静默，绝不反过来影响业务路径。</p>
 *
 * <p>线程假定：{@link #record} 可在任意线程调用，包括主线程——非崩溃
 * 路径的落盘在单线程执行器上异步完成，调用方不做文件 IO。取舍是进程
 * 在异步写完成前被强杀时，最多丢最近一条尚未落盘的记录（窗口通常为
 * 毫秒级）。崩溃路径是例外：handler 里同步落盘后再链式调用原处理器，
 * 保证崩溃记录先于进程退出写完。</p>
 */
public final class ErrorLog {

    public static final int MAX_ENTRIES = 50;
    private static final long DEDUPE_MS = 60_000L;
    /** 合并计数时落盘节流：轮询类异常每秒重复时不必每秒写文件。 */
    private static final long PERSIST_THROTTLE_MS = 30_000L;
    private static final int MAX_MESSAGE = 160;

    public static final class Entry {
        public final String where;
        public final String type;
        public final String message;
        public final long at;
        public int count;

        Entry(String where, String type, String message, long at) {
            this.where = where;
            this.type = type;
            this.message = message;
            this.at = at;
            this.count = 1;
        }
    }

    private static final ArrayDeque<Entry> ENTRIES = new ArrayDeque<>();
    /** 非崩溃落盘的单线程执行器；守护线程，不拖住进程退出。 */
    private static final ExecutorService PERSIST_EXECUTOR =
            Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "ErrorLog-persist");
                thread.setDaemon(true);
                return thread;
            });
    /** 串行化实际写文件，防异步旧快照覆盖崩溃同步写的新内容。 */
    private static final Object WRITE_LOCK = new Object();
    private static File storeFile;
    private static long lastPersistAt;
    private static boolean crashHandlerInstalled;
    /** 状态序号（ENTRIES 锁内递增）：每次记录/清空 +1。 */
    private static long stateSeq;
    /** 是否已有一个异步落盘任务在队列中（合并突发记录）。 */
    private static boolean persistQueued;
    /** 已落盘的最大状态序号（WRITE_LOCK 内读写）。 */
    private static long writtenSeq;

    private ErrorLog() {
    }

    /**
     * 绑定落盘文件并载入历史记录。App.onCreate 尽早调用一次；
     * 重复调用只更新文件位置、不重复载入。
     */
    public static void init(File file) {
        if (file == null) return;
        synchronized (ENTRIES) {
            boolean first = storeFile == null;
            storeFile = file;
            if (!first) return;
            List<Entry> loaded = decode(readQuietly(file));
            // 历史记录在前、本进程已产生的（理论上为空）在后，整体封顶。
            ArrayDeque<Entry> merged = new ArrayDeque<>(loaded);
            merged.addAll(ENTRIES);
            while (merged.size() > MAX_ENTRIES) merged.removeFirst();
            ENTRIES.clear();
            ENTRIES.addAll(merged);
        }
    }

    /**
     * 安装未捕获异常处理器：崩溃时先把这一条落盘，再链式调用原默认
     * 处理器，系统崩溃行为（弹窗 / 进程退出）保持不变，不吞崩溃。
     */
    public static void installCrashHandler() {
        synchronized (ENTRIES) {
            if (crashHandlerInstalled) return;
            crashHandlerInstalled = true;
        }
        final Thread.UncaughtExceptionHandler previous =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                // 崩溃路径必须同步落盘后再退出，不能走异步队列。
                recordSync("Crash." + thread.getName(), error);
            } catch (Throwable ignored) {
                // 留痕失败也不能挡住崩溃本身。
            }
            if (previous != null) {
                previous.uncaughtException(thread, error);
            } else {
                // 没有原处理器时也不能让进程假死，主动退出。
                Runtime.getRuntime().exit(10);
            }
        });
    }

    /**
     * 记录一条异常。任意线程可调用（含主线程）：只更新内存并排队异步
     * 落盘，不在调用线程做文件 IO。进程随即被强杀时最多丢这一条。
     */
    public static void record(String where, Throwable t) {
        recordInternal(where, t, false);
    }

    /** 崩溃专用：同步落盘完成才返回，确保记录先于进程退出写完。 */
    private static void recordSync(String where, Throwable t) {
        recordInternal(where, t, true);
    }

    private static void recordInternal(String where, Throwable t, boolean syncPersist) {
        if (t == null) return;
        String type = t.getClass().getSimpleName();
        String message = t.getMessage() == null ? "" : t.getMessage();
        if (message.isEmpty() || syncPersist) {
            String loc = topAppFrame(t);
            if (!loc.isEmpty()) {
                message = message.isEmpty() ? loc : (message + " @" + loc);
            }
        }
        if (message.length() > MAX_MESSAGE) message = message.substring(0, MAX_MESSAGE);
        long now = System.currentTimeMillis();
        String snapshot = null;
        File target = null;
        long seq = 0;
        synchronized (ENTRIES) {
            Entry last = ENTRIES.peekLast();
            if (last != null && last.where.equals(where) && last.type.equals(type)
                    && now - last.at < DEDUPE_MS) {
                last.count++;
                stateSeq++;
                if (syncPersist) {
                    snapshot = encode(new ArrayList<>(ENTRIES));
                    target = storeFile;
                    seq = stateSeq;
                    lastPersistAt = now;
                } else if (now - lastPersistAt >= PERSIST_THROTTLE_MS) {
                    schedulePersistLocked(now);
                }
            } else {
                ENTRIES.addLast(new Entry(where, type, message, now));
                while (ENTRIES.size() > MAX_ENTRIES) ENTRIES.removeFirst();
                stateSeq++;
                if (syncPersist) {
                    snapshot = encode(new ArrayList<>(ENTRIES));
                    target = storeFile;
                    seq = stateSeq;
                    lastPersistAt = now;
                } else {
                    schedulePersistLocked(now);
                }
            }
        }
        // 同步写在 ENTRIES 锁外做，避免持锁 IO 堵住其他线程的 record。
        if (snapshot != null) writeIfNewer(target, snapshot, seq);
    }

    /** 提取首个应用内堆栈帧（SimpleClass:line）；无应用帧时回退首个堆栈帧。 */
    private static String topAppFrame(Throwable t) {
        StackTraceElement[] trace = t.getStackTrace();
        if (trace == null || trace.length == 0) return "";
        StackTraceElement chosen = null;
        for (StackTraceElement el : trace) {
            if (el == null || el.getClassName() == null) continue;
            if (el.getClassName().startsWith("com.dsh.gamedock.")) {
                chosen = el;
                break;
            }
        }
        if (chosen == null) chosen = trace[0];
        if (chosen == null || chosen.getClassName() == null) return "";
        String cls = chosen.getClassName();
        int dot = cls.lastIndexOf('.');
        String simple = dot >= 0 ? cls.substring(dot + 1) : cls;
        int line = chosen.getLineNumber();
        return line > 0 ? (simple + ":" + line) : (simple + "." + chosen.getMethodName());
    }

    /** 最近异常，新的在前。 */
    public static List<Entry> recent() {
        synchronized (ENTRIES) {
            ArrayList<Entry> out = new ArrayList<>(ENTRIES);
            java.util.Collections.reverse(out);
            return out;
        }
    }

    public static int size() {
        synchronized (ENTRIES) {
            return ENTRIES.size();
        }
    }

    /** 清空内存与落盘记录（异步落盘，语义同 {@link #record}）。 */
    public static void clear() {
        synchronized (ENTRIES) {
            ENTRIES.clear();
            stateSeq++;
            schedulePersistLocked(System.currentTimeMillis());
        }
    }

    /** 等待已排队的异步落盘完成。仅供桌面测试断言落盘结果。 */
    public static void flushPersistForTest() {
        CountDownLatch done = new CountDownLatch(1);
        PERSIST_EXECUTOR.execute(done::countDown);
        try {
            //noinspection ResultOfMethodCallIgnored
            done.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ---- 持久化：每行一条，at \t count \t where \t type \t message ----

    /**
     * 排队一次异步落盘（调用时须持有 ENTRIES 锁）。已有任务在队列时
     * 直接合并：任务执行时才取快照，天然包含之后新增的记录。快照序号
     * 保证旧快照不会覆盖崩溃同步写的新内容；clear 同理，最终落盘状态
     * 与内存一致，只是可能晚毫秒级。
     */
    private static void schedulePersistLocked(long now) {
        if (storeFile == null || persistQueued) return;
        persistQueued = true;
        lastPersistAt = now;
        PERSIST_EXECUTOR.execute(() -> {
            String snapshot;
            File target;
            long seq;
            synchronized (ENTRIES) {
                persistQueued = false;
                snapshot = encode(new ArrayList<>(ENTRIES));
                target = storeFile;
                seq = stateSeq;
            }
            writeIfNewer(target, snapshot, seq);
        });
    }

    /** 原子写（临时文件 fsync 后改名）；序号不比已落盘新则跳过。 */
    private static void writeIfNewer(File target, String text, long seq) {
        if (target == null) return;
        synchronized (WRITE_LOCK) {
            if (seq <= writtenSeq) return;
            try {
                byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
                // 先写临时文件再改名，强杀发生在写一半时不毁掉旧记录。
                File tmp = new File(target.getParentFile(), target.getName() + ".tmp");
                try (FileOutputStream out = new FileOutputStream(tmp)) {
                    out.write(bytes);
                    out.getFD().sync();
                }
                if (!tmp.renameTo(target)) {
                    // 个别文件系统改名失败时退回直接覆盖写。
                    try (FileOutputStream out = new FileOutputStream(target)) {
                        out.write(bytes);
                        out.getFD().sync();
                    }
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                }
                writtenSeq = seq;
            } catch (Throwable ignored) {
                // 落盘失败静默：留痕是辅助，绝不能拖垮调用方。
            }
        }
    }

    /**
     * 读取落盘记录，只读文件头 64KB。正常文件远小于此上限（最多
     * {@link #MAX_ENTRIES} 条、消息截断 160 字，约 10KB 量级），超限
     * 只可能来自文件损坏或外部写入。截断语义：只解码头部 64KB，
     * {@link #decode} 再封顶保留其中最后 {@link #MAX_ENTRIES} 条（头部内
     * 最旧的被丢弃，末行若被截断会作为坏行跳过）；64KB 之后的内容不
     * 读。这是防异常大文件拖慢启动的兜底，不是正常路径行为。
     */
    private static String readQuietly(File file) {
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            int total = 0;
            int read;
            while (total < buffer.length
                    && (read = in.read(buffer, total, buffer.length - total)) > 0) {
                total += read;
            }
            return new String(buffer, 0, total, StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            return "";
        }
    }

    /** 序列化（旧→新顺序）。纯逻辑，桌面测试可覆盖。 */
    public static String encode(List<Entry> entries) {
        StringBuilder sb = new StringBuilder();
        for (Entry e : entries) {
            sb.append(e.at).append('\t')
                    .append(e.count).append('\t')
                    .append(escape(e.where)).append('\t')
                    .append(escape(e.type)).append('\t')
                    .append(escape(e.message)).append('\n');
        }
        return sb.toString();
    }

    /** 反序列化：坏行跳过、超量只保留最后 {@link #MAX_ENTRIES} 条。 */
    public static List<Entry> decode(String text) {
        ArrayList<Entry> out = new ArrayList<>();
        if (text == null || text.isEmpty()) return out;
        for (String line : text.split("\n")) {
            if (line.isEmpty()) continue;
            String[] parts = line.split("\t", -1);
            if (parts.length != 5) continue;
            try {
                long at = Long.parseLong(parts[0]);
                int count = Integer.parseInt(parts[1]);
                Entry e = new Entry(unescape(parts[2]), unescape(parts[3]),
                        unescape(parts[4]), at);
                e.count = Math.max(1, count);
                out.add(e);
            } catch (Throwable ignored) {
                // 坏行跳过，不让一条损坏记录毁掉全部历史。
            }
        }
        while (out.size() > MAX_ENTRIES) out.remove(0);
        return out;
    }

    private static String escape(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("\t", "\\t")
                .replace("\n", "\\n")
                .replace("\r", "\\r");
    }

    private static String unescape(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char next = s.charAt(++i);
                if (next == 't') sb.append('\t');
                else if (next == 'n') sb.append('\n');
                else if (next == 'r') sb.append('\r');
                else sb.append(next);
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
