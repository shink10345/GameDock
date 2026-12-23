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
