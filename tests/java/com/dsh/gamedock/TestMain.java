package com.dsh.gamedock;

import android.app.usage.UsageEvents;

import com.dsh.gamedock.core.ErrorLog;
import com.dsh.gamedock.core.SessionIndex;
import com.dsh.gamedock.core.SessionRow;
import com.dsh.gamedock.track.TrackingEngine;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;

/** 纯逻辑自动化测试：桌面 JVM 直接跑，不需要 Android SDK。 */
public final class TestMain {

    private static int checks;

    public static void main(String[] args) {
        trackingBasicSession();
        trackingShortSessionDiscarded();
        trackingMergeWithinGap();
        trackingHardExitDoesNotMerge();
        trackingScreenOffClosesAndOnResumes();
        trackingOtherAppResumeDoesNotStop();
        sessionIndexMatchesBruteForce();
        errorLogRingAndDedupe();
        errorLogPersistenceRoundTrip();
        System.out.println("全部测试通过（" + checks + " 项检查）");
    }

    private static final class Recorder implements TrackingEngine.Listener {
        final List<String> events = new ArrayList<>();

        @Override public void onSessionStart(String pkg, long start) {
            events.add("start:" + pkg + "@" + start);
        }

        @Override public void onSessionEnd(String pkg, long start, long end) {
            events.add("end:" + pkg + "@" + start + "-" + end);
        }

        @Override public void onSessionDiscard(String pkg, long start) {
            events.add("discard:" + pkg + "@" + start);
        }

        @Override public void onLaunch(String pkg, long ts) {
            events.add("launch:" + pkg + "@" + ts);
        }
    }

    private static TrackingEngine engine(Recorder recorder) {
        HashSet<String> games = new HashSet<>();
        games.add("com.game.a");
        games.add("com.game.b");
        return new TrackingEngine(games, recorder, () -> 30_000L);
    }

    private static void trackingBasicSession() {
        Recorder r = new Recorder();
        TrackingEngine e = engine(r);
        e.handleEvent(UsageEvents.Event.ACTIVITY_RESUMED, "com.game.a", 1_000);
        e.handleEvent(UsageEvents.Event.ACTIVITY_STOPPED, "com.game.a", 121_000);
        e.sync(123_000);
        eq(r.events.toString(),
                "[start:com.game.a@1000, launch:com.game.a@1000, end:com.game.a@1000-121000]",
                "基本会话");
    }

    private static void trackingShortSessionDiscarded() {
        Recorder r = new Recorder();
        TrackingEngine e = engine(r);
        e.handleEvent(UsageEvents.Event.ACTIVITY_RESUMED, "com.game.a", 1_000);
        e.handleEvent(UsageEvents.Event.ACTIVITY_STOPPED, "com.game.a", 11_000);
        e.sync(13_000);
        check(r.events.contains("discard:com.game.a@1000"), "短会话应丢弃: " + r.events);
        check(r.events.stream().noneMatch(s -> s.startsWith("end:")), "短会话不应记 end");
    }

    private static void trackingMergeWithinGap() {
        Recorder r = new Recorder();
        TrackingEngine e = engine(r);
        e.setProbe(pkg -> 0); // 在跑但不可见：失焦宽限到期后收尾，且不算真实退出
        e.handleEvent(UsageEvents.Event.ACTIVITY_RESUMED, "com.game.a", 1_000);
        e.handleEvent(UsageEvents.Event.ACTIVITY_PAUSED, "com.game.a", 121_000);
        e.sync(200_000);
        e.handleEvent(UsageEvents.Event.ACTIVITY_RESUMED, "com.game.a", 181_000);
        e.finish(301_000);
        check(r.events.contains("end:com.game.a@1000-121000"), "失焦应先收尾: " + r.events);
        check(r.events.contains("start:com.game.a@1000"), "合并应沿用原起点: " + r.events);
        check(r.events.contains("end:com.game.a@1000-301000"), "合并后整段收尾: " + r.events);
    }

    private static void trackingHardExitDoesNotMerge() {
        Recorder r = new Recorder();
        TrackingEngine e = engine(r);
        e.handleEvent(UsageEvents.Event.ACTIVITY_RESUMED, "com.game.a", 1_000);
        e.handleEvent(UsageEvents.Event.ACTIVITY_STOPPED, "com.game.a", 121_000);
        e.sync(123_000);
        e.handleEvent(UsageEvents.Event.ACTIVITY_RESUMED, "com.game.a", 181_000);
        e.finish(301_000);
        check(r.events.contains("start:com.game.a@181000"), "真实退出后再进应开新段: " + r.events);
        check(r.events.contains("end:com.game.a@181000-301000"), "新段独立收尾: " + r.events);
    }

    private static void trackingScreenOffClosesAndOnResumes() {
        Recorder r = new Recorder();
        TrackingEngine e = engine(r);
        e.handleEvent(UsageEvents.Event.ACTIVITY_RESUMED, "com.game.a", 1_000);
        e.screenOff(61_000);
        check(!e.hasActive(), "息屏后不应继续计时");
        e.screenOn(91_000);
        check(e.hasActive(), "亮屏后应恢复计时");
        e.finish(151_000);
    }

    private static void trackingOtherAppResumeDoesNotStop() {
        Recorder r = new Recorder();
        TrackingEngine e = engine(r);
        e.handleEvent(UsageEvents.Event.ACTIVITY_RESUMED, "com.game.a", 1_000);
        e.handleEvent(UsageEvents.Event.ACTIVITY_RESUMED, "com.chat", 61_000);
        e.handleEvent(UsageEvents.Event.ACTIVITY_PAUSED, "com.game.a", 62_000);
        e.sync(200_000);
        check(e.hasActive(), "小窗/别的应用盖上来不应停表");
        e.finish(301_000);
        check(r.events.contains("end:com.game.a@1000-301000"), "整段应完整记录: " + r.events);
    }

    private static void sessionIndexMatchesBruteForce() {
        Random random = new Random(42);
        ArrayList<SessionRow> sessions = new ArrayList<>();
        long cursor = 0;
        for (int i = 0; i < 2_000; i++) {
            long start = cursor + random.nextInt(600_000);
            long end = start + 60_000 + random.nextInt(3_600_000);
            sessions.add(new SessionRow("com.game." + (i % 7), start, end));
            cursor = start + random.nextInt(300_000);
        }
        long grace = 120_000L;
        SessionIndex index = new SessionIndex(sessions, grace);
        for (int i = 0; i < 5_000; i++) {
            long date = random.nextInt((int) Math.min(Integer.MAX_VALUE, cursor + 600_000));
            eq(index.pkgAt(date), bruteForce(sessions, date, grace), "SessionIndex @" + date);
        }
    }

    private static String bruteForce(List<SessionRow> sessions, long date, long grace) {
        String best = null;
        long bestDistance = Long.MAX_VALUE;
        for (SessionRow s : sessions) {
            if (date < s.start - grace || date > s.end + grace) continue;
            long distance = Math.min(Math.abs(date - s.start), Math.abs(s.end - date));
            if (distance < bestDistance) {
                bestDistance = distance;
                best = s.pkg;
            }
        }
        return best;
    }

    private static void errorLogRingAndDedupe() {
        ErrorLog.clear();
        ErrorLog.record("A.poll", new IllegalStateException("boom"));
        ErrorLog.record("A.poll", new IllegalStateException("boom again"));
        eq(ErrorLog.size(), 1, "同位置同类型短时重复应合并");
        eq(ErrorLog.recent().get(0).count, 2, "合并应计数");
        for (int i = 0; i < ErrorLog.MAX_ENTRIES + 10; i++) {
            ErrorLog.record("B." + i, new RuntimeException("x" + i));
        }
        eq(ErrorLog.size(), ErrorLog.MAX_ENTRIES, "环形缓冲应封顶");
        eq(ErrorLog.recent().get(0).where, "B." + (ErrorLog.MAX_ENTRIES + 9),
                "最新一条应在最前");
        ErrorLog.clear();
        eq(ErrorLog.size(), 0, "clear 后应为空");
    }

    private static void errorLogPersistenceRoundTrip() {
        // 序列化往返：含制表符/换行/反斜杠的消息不能串行。
        ErrorLog.clear();
        ErrorLog.record("Crash.main", new RuntimeException("a\tb\nc\\d"));
        ErrorLog.record("NewsFetcher.httpGet", new java.io.IOException("timeout"));
        List<ErrorLog.Entry> decoded = ErrorLog.decode(ErrorLog.encode(ErrorLog.recent()));
        // encode 输入是 recent()（新→旧），decode 保持输入顺序。
        eq(decoded.size(), 2, "序列化往返条数");
        eq(decoded.get(1).where, "Crash.main", "往返 where");
        eq(decoded.get(1).message, "a\tb\nc\\d", "往返 message 转义");
        eq(decoded.get(0).type, "IOException", "往返 type");
        check(decoded.get(0).at > 0, "往返时间戳");

        // 坏行跳过、超量截断到最后 50 条。
        StringBuilder many = new StringBuilder("not-a-valid-line\n1\t2\tonly-three\n");
        for (int i = 0; i < ErrorLog.MAX_ENTRIES + 5; i++) {
            many.append(1000L + i).append('\t').append(1).append('\t')
                    .append("W.").append(i).append('\t').append("E").append('\t')
                    .append("m").append(i).append('\n');
        }
        List<ErrorLog.Entry> capped = ErrorLog.decode(many.toString());
        eq(capped.size(), ErrorLog.MAX_ENTRIES, "decode 超量应截断");
        eq(capped.get(0).where, "W.5", "decode 应保留最后 50 条");
        eq(ErrorLog.decode("").size(), 0, "空文本 decode 为空");
        eq(ErrorLog.decode(null).size(), 0, "null decode 为空");

        // 落盘往返：init 后 record 写文件，文件内容可 decode 回来。
        try {
            java.io.File tmp = java.io.File.createTempFile("errorlog-test", ".tsv");
            tmp.deleteOnExit();
            ErrorLog.clear();
            ErrorLog.init(tmp);
            ErrorLog.record("GameScanner.scan", new IllegalStateException("pm died"));
            ErrorLog.flushPersistForTest(); // 非崩溃落盘是异步的，断言前等它写完
            String onDisk = new String(java.nio.file.Files.readAllBytes(tmp.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            List<ErrorLog.Entry> fromDisk = ErrorLog.decode(onDisk);
            eq(fromDisk.size(), 1, "落盘条数");
            eq(fromDisk.get(0).where, "GameScanner.scan", "落盘 where");
            ErrorLog.clear();
            ErrorLog.flushPersistForTest();
            eq(new String(java.nio.file.Files.readAllBytes(tmp.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8), "", "clear 应清空落盘");
        } catch (java.io.IOException e) {
            throw new AssertionError("落盘测试 IO 失败", e);
        }
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private static void eq(Object actual, Object expected, String message) {
        checks++;
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError(message + " expected=" + expected + " actual=" + actual);
        }
    }
}
