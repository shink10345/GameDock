package com.dsh.gamedock;

import android.app.usage.UsageEvents;

import com.dsh.gamedock.core.ErrorLog;
import com.dsh.gamedock.core.SessionIndex;
import com.dsh.gamedock.core.SessionRow;
import com.dsh.gamedock.core.StatRange;
import com.dsh.gamedock.core.TimeText;
import com.dsh.gamedock.core.VersionText;
import com.dsh.gamedock.track.TrackingEngine;

import java.time.LocalDate;
import java.time.ZoneId;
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
        trackingDuplicateEventsIgnored();
        trackingPendingStopFlushedByLaterEvent();
        trackingFinishFlushesPendingStopAtStopTime();
        trackingStaleScreenOffIgnored();
        sessionIndexMatchesBruteForce();
        sessionIndexPrefersContainingSession();
        errorLogRingAndDedupe();
        errorLogPersistenceRoundTrip();
        errorLogEmptyMessageIncludesFrame();
        statRangeDistributeAndCrossMidnight();
        timeTextFormatting();
        versionTextComparison();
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

    private static void trackingDuplicateEventsIgnored() {
        Recorder r = new Recorder();
        TrackingEngine e = engine(r);
        e.handleEvent(UsageEvents.Event.ACTIVITY_RESUMED, "com.game.a", 1_000);
        e.handleEvent(UsageEvents.Event.ACTIVITY_RESUMED, "com.game.a", 60_500);
        e.handleEvent(UsageEvents.Event.ACTIVITY_STOPPED, "com.game.a", 61_000);
        // 1) 1.5s 重叠回看窗口把 60_500 的 RESUMED 再次喂进来（命中 10s 去重窗口）
        e.handleEvent(UsageEvents.Event.ACTIVITY_RESUMED, "com.game.a", 60_500);
        // 2) 更早的迟到 RESUMED（超出 10s 去重窗口但早于 pendingStopAt）也不能冲掉 pendingStopAt
        e.handleEvent(UsageEvents.Event.ACTIVITY_RESUMED, "com.game.a", 1_000);
        // 3) 重复 STOPPED 也不应推迟或重复触发
        e.handleEvent(UsageEvents.Event.ACTIVITY_STOPPED, "com.game.a", 61_000);
        e.sync(63_000);
        check(!e.hasActive(), "重复回放的旧 RESUMED 不应阻止 STOPPED 收尾: " + r.events);
        check(r.events.contains("end:com.game.a@1000-61000"), "应按 STOPPED 时刻正常收尾: " + r.events);
    }

    private static void trackingPendingStopFlushedByLaterEvent() {
        Recorder r = new Recorder();
        TrackingEngine e = engine(r);
        e.handleEvent(UsageEvents.Event.ACTIVITY_RESUMED, "com.game.a", 1_000);
        e.handleEvent(UsageEvents.Event.ACTIVITY_STOPPED, "com.game.a", 61_000);
        // 历史回填流里没有显式 sync()：超过 1.5s 后游戏 B 启动应先收尾游戏 A，再记录游戏 B。
        e.handleEvent(UsageEvents.Event.ACTIVITY_RESUMED, "com.game.b", 70_000);
        e.handleEvent(UsageEvents.Event.ACTIVITY_STOPPED, "com.game.b", 140_000);
        e.finish(145_000);
        eq(r.events.toString(),
                "[start:com.game.a@1000, launch:com.game.a@1000, end:com.game.a@1000-61000, "
                        + "start:com.game.b@70000, launch:com.game.b@70000, end:com.game.b@70000-140000]",
                "跨事件流自动收尾 pendingStopAt");
    }

    private static void trackingFinishFlushesPendingStopAtStopTime() {
        Recorder r = new Recorder();
        TrackingEngine e = engine(r);
        e.handleEvent(UsageEvents.Event.ACTIVITY_RESUMED, "com.game.a", 1_000);
        e.handleEvent(UsageEvents.Event.ACTIVITY_STOPPED, "com.game.a", 61_000);
        e.finish(120_000);
        eq(r.events.toString(),
                "[start:com.game.a@1000, launch:com.game.a@1000, end:com.game.a@1000-61000]",
                "finish 应优先按 pendingStopAt 收尾而不是窗口末尾");
    }

    private static void trackingStaleScreenOffIgnored() {
        Recorder r = new Recorder();
        TrackingEngine e = engine(r);
        e.handleEvent(UsageEvents.Event.ACTIVITY_RESUMED, "com.game.a", 1_000);
        e.screenOff(50_000);
        e.screenOn(60_000);
        check(e.hasActive(), "亮屏后应恢复活跃");
        // UsageEvents 晚到的息屏事件（时间戳早于 screenOn(60_000)）必须被忽略。
        e.handleEvent(UsageEvents.Event.SCREEN_NON_INTERACTIVE, null, 50_000);
        check(e.hasActive(), "早于当前屏幕状态的 SCREEN_NON_INTERACTIVE 不应停表");
        e.finish(120_000);
        check(r.events.contains("end:com.game.a@60000-120000"), "亮屏后的段应完整记到 finish: " + r.events);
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

    private static void sessionIndexPrefersContainingSession() {
        ArrayList<SessionRow> sessions = new ArrayList<>();
        sessions.add(new SessionRow("com.game.a", 0L, 1_000_000L));
        sessions.add(new SessionRow("com.game.b", 990_000L, 1_200_000L));
        SessionIndex index = new SessionIndex(sessions, 120_000L);
        // 1_010_000 严格在 B 内部（distance=0），离已结束的 A 只有 10s；必须归属 B 而非 A。
        eq(index.pkgAt(1_010_000L), "com.game.b", "会话内部截图应优先归属包含它的会话");
        // 1_205_000 在 B 结束后 5s（宽限内）应归属 B；超宽限则 null。
        eq(index.pkgAt(1_205_000L), "com.game.b", "宽限内应归属最近会话");
        eq(index.pkgAt(1_400_000L), null, "超出宽限应返回 null");
    }

    private static String bruteForce(List<SessionRow> sessions, long date, long grace) {
        String best = null;
        long bestDistance = Long.MAX_VALUE;
        int bestIndex = -1;
        for (int i = 0; i < sessions.size(); i++) {
            SessionRow s = sessions.get(i);
            if (date < s.start - grace || date > s.end + grace) continue;
            long distance = date < s.start ? s.start - date : (date > s.end ? date - s.end : 0L);
            if (distance < bestDistance || (distance == bestDistance && i > bestIndex)) {
                bestDistance = distance;
                bestIndex = i;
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

    private static void errorLogEmptyMessageIncludesFrame() {
        ErrorLog.clear();
        ErrorLog.record("Unit.npe", new NullPointerException());
        eq(ErrorLog.size(), 1, "空消息异常应记录");
        String msg = ErrorLog.recent().get(0).message;
        check(msg.startsWith("TestMain:"), "空消息异常应附带应用内堆栈定位: " + msg);
        ErrorLog.clear();
    }

    private static void statRangeDistributeAndCrossMidnight() {
        ZoneId zone = ZoneId.systemDefault();
        LocalDate day = LocalDate.of(2026, 5, 15);
        long midnight = day.atStartOfDay(zone).toInstant().toEpochMilli();
        long now = midnight + 12L * 3_600_000L;

        StatRange.Frame week = StatRange.WEEK.frame(now);
        eq(week.bucketCount(), 7, "WEEK 应有 7 桶");
        eq(week.labels[6], "今天", "WEEK 末桶标签为今天");
        long[] buckets = new long[7];
        long min = 60_000L;
        week.distribute(midnight - 30 * min, midnight + 45 * min, buckets);
        eq(buckets[5], 30 * min, "跨午夜前半段应落入昨天桶");
        eq(buckets[6], 45 * min, "跨午夜后半段应落入今天桶");

        // 超出窗口右边界（> now）的部分应被截断。
        long[] clamped = new long[7];
        week.distribute(now - 10 * min, now + 20 * min, clamped);
        eq(clamped[6], 10 * min, "超过 frame.end 的时长应截断");

        eq(StatRange.MONTH.frame(now).bucketCount(), 6, "MONTH 应有 6 桶");
        eq(StatRange.HALF_YEAR.frame(now).bucketCount(), 6, "HALF_YEAR 应有 6 桶");
        StatRange.Frame year = StatRange.YEAR.frame(now);
        eq(year.bucketCount(), 12, "YEAR 应有 12 桶");
        eq(year.labels[11], "本月", "YEAR 末桶标签为本月");
    }

    private static void timeTextFormatting() {
        eq(TimeText.duration(0), "0 分钟", "duration(0)");
        eq(TimeText.duration(45_000), "45 秒", "duration(45s)");
        eq(TimeText.duration(34 * 60_000L), "34 分钟", "duration(34m)");
        eq(TimeText.duration(2 * 3_600_000L), "2 小时", "duration(2h)");
        eq(TimeText.duration(2 * 3_600_000L + 5 * 60_000L), "2 小时 5 分", "duration(2h5m)");
        eq(TimeText.precise(0), "—", "precise(0)");
        eq(TimeText.precise(90_000), "1 分钟 30 秒", "precise(90s)");
        eq(TimeText.brief(0), "—", "brief(0)");
        eq(TimeText.brief(45_000), "45 秒", "brief(45s)");
        eq(TimeText.brief(16 * 60_000L + 22_000L), "16 分钟", "brief(16m22s)");
        eq(TimeText.brief(2 * 3_600_000L), "2 小时", "brief(2h)");
        eq(TimeText.brief(39 * 3_600_000L + 50 * 60_000L + 53_000L), "39 小时 50 分", "brief(39h50m53s)");
        eq(TimeText.steam(0), "0 小时", "steam(0)");
        eq(TimeText.steam(60_000), "0.1 小时", "steam 最小下限 0.1");
        eq(TimeText.steam(66 * 60_000L), "1.1 小时", "steam(66m)");
        eq(TimeText.bytes(0), "—", "bytes(0)");
        eq(TimeText.bytes(512), "512 B", "bytes(512)");
        eq(TimeText.bytes(2048), "2 KB", "bytes(2KB)");
        eq(TimeText.bytes(5L * 1024 * 1024), "5 MB", "bytes(5MB)");
        eq(TimeText.relative(0, 1_000_000), "从未游玩", "relative(0)");
        eq(TimeText.relative(1_000_000 - 30_000, 1_000_000), "刚刚", "relative(<1m)");
        eq(TimeText.relative(1_000_000 - 5 * 60_000L, 1_000_000), "5 分钟前", "relative(5m)");
    }

    private static void versionTextComparison() {
        check(VersionText.isNewer("1.10.0", "1.9.9"), "1.10.0 > 1.9.9");
        check(VersionText.isNewer("v2.0.0-beta1", "1.99.9"), "忽略前缀 v 与非数字后缀");
        check(!VersionText.isNewer("1.0", "1.0.0"), "缺省段按 0 视为相等");
        check(!VersionText.isNewer("0.47.8", "0.47.8"), "相同版本不应算更新");
        check(!VersionText.isNewer("0.47.7", "0.47.8"), "旧版本不应算更新");
        check(!VersionText.isNewer(null, "1.0.0"), "null 远端版本返回 false");
        check(!VersionText.isNewer("", "1.0.0"), "空远端版本返回 false");
        eq(VersionText.display(""), "—", "空版本显示破折号");
        eq(VersionText.display("0.47.8"), "0.47.8", "正常版本显示原串");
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
