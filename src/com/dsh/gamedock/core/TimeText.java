package com.dsh.gamedock.core;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** 时长 / 日期文本。统一放在这里，UI 层不重复实现格式化逻辑。 */
public final class TimeText {

    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA);
    private static final DateTimeFormatter MD = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA);
    private static final DateTimeFormatter MDHM = DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.CHINA);
    private static final DateTimeFormatter YMD = DateTimeFormatter.ofPattern("yyyy/M/d", Locale.CHINA);

    private TimeText() {
    }

    /** 2 小时 34 分 / 34 分钟 / 48 秒 */
    public static String duration(long ms) {
        if (ms <= 0) return "0 分钟";
        long totalSec = Math.max(1, ms / 1000);
        long h = totalSec / 3600;
        long m = (totalSec % 3600) / 60;
        long s = totalSec % 60;
        if (h > 0) {
            if (s > 0) return h + " 小时 " + m + " 分 " + s + " 秒";
            return m > 0 ? h + " 小时 " + m + " 分" : h + " 小时";
        }
        if (m > 0) return m + " 分钟";
        return s + " 秒";
    }

    /** 2时34分 / 34分 / 48秒，卡片和图表用。 */
    public static String compact(long ms) {
        if (ms <= 0) return "0分";
        long totalSec = Math.max(1, ms / 1000);
        long h = totalSec / 3600;
        long m = (totalSec % 3600) / 60;
        long s = totalSec % 60;
        if (h > 0) {
            if (s > 0) return h + " 小时 " + m + " 分 " + s + " 秒";
            return m > 0 ? h + " 小时 " + m + " 分" : h + " 小时";
        }
        if (m > 0) return m + " 分钟";
        return s + "秒";
    }

    /**
     * 秒级精确时长：`X 小时 Y 分` / `X 分 Y 秒` / `Y 秒`。
     * 统计页用，比 compact 多一层秒，避免"1 分钟"掩盖 20 秒和 59 秒的差别。
     */
    public static String precise(long ms) {
        if (ms <= 0) return "—";
        long total = Math.max(1, ms / 1000);
        long h = total / 3600;
        long m = (total % 3600) / 60;
        long s = total % 60;
        if (h > 0) {
            if (s > 0) return h + " 小时 " + m + " 分 " + s + " 秒";
            return m > 0 ? h + " 小时 " + m + " 分" : h + " 小时";
        }
        if (m > 0) return s > 0 ? m + " 分钟 " + s + " 秒" : m + " 分钟";
        return s + " 秒";
    }

    /** 简要时长（到分钟）：`X 小时 Y 分` / `Y 分钟` / `S 秒`，空值 `—`。大号数字和窄列用。 */
    public static String brief(long ms) {
        if (ms <= 0) return "—";
        long total = Math.max(1, ms / 1000);
        long h = total / 3600;
        long m = (total % 3600) / 60;
        if (h > 0) return m > 0 ? h + " 小时 " + m + " 分" : h + " 小时";
        if (m > 0) return m + " 分钟";
        return total + " 秒";
    }

    /** Steam 风格：统一按小时显示，保留一位小数（65 分钟 → 1.1 小时）。 */
    public static String steam(long ms) {
        if (ms <= 0) return "0 小时";
        float hours = ms / 3600000f;
        if (hours < 0.1f) hours = 0.1f;
        return String.format(java.util.Locale.ROOT, "%.1f 小时", hours);
    }

    /** 01:23:45，用于实时计时。 */
    public static String clock(long ms) {
        long total = Math.max(0, ms) / 1000;
        long h = total / 3600;
        long m = (total % 3600) / 60;
        long s = total % 60;
        return String.format(Locale.CHINA, "%02d:%02d:%02d", h, m, s);
    }

    /** 刚刚 / 5 分钟前 / 3 小时前 / 昨天 21:30 / 11月24日 */
    public static String relative(long ts, long now) {
        if (ts <= 0) return "从未游玩";
        long diff = Math.max(0, now - ts);
        if (diff < 60_000L) return "刚刚";
        if (diff < 3_600_000L) return (diff / 60_000L) + " 分钟前";
        ZoneId zone = ZoneId.systemDefault();
        LocalDate today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        LocalDate day = Instant.ofEpochMilli(ts).atZone(zone).toLocalDate();
        if (day.equals(today)) {
            if (diff < 6 * 3_600_000L) return (diff / 3_600_000L) + " 小时前";
            return "今天 " + HM.format(Instant.ofEpochMilli(ts).atZone(zone));
        }
        if (day.equals(today.minusDays(1))) {
            return "昨天 " + HM.format(Instant.ofEpochMilli(ts).atZone(zone));
        }
        if (today.toEpochDay() - day.toEpochDay() < 7) {
            return (today.toEpochDay() - day.toEpochDay()) + " 天前";
        }
        return MD.format(Instant.ofEpochMilli(ts).atZone(zone));
    }

    public static String dateTime(long ts) {
        if (ts <= 0) return "—";
        ZonedDateTime t = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault());
        return MDHM.format(t);
    }

    public static String fullDate(long ts) {
        if (ts <= 0) return "—";
        return YMD.format(Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()));
    }

    /** 1.2 GB / 350 MB / 820 KB / 640 B */
    public static String bytes(long bytes) {
        if (bytes <= 0) return "—";
        double gb = bytes / 1024.0 / 1024.0 / 1024.0;
        if (gb >= 1) return String.format(Locale.CHINA, "%.1f GB", gb);
        double mb = bytes / 1024.0 / 1024.0;
        if (mb >= 1) return String.format(Locale.CHINA, "%.0f MB", mb);
        double kb = bytes / 1024.0;
        if (kb >= 1) return String.format(Locale.CHINA, "%.0f KB", kb);
        return bytes + " B";
    }

    public static String todayOrDate(long ts, long now) {
        ZoneId zone = ZoneId.systemDefault();
        LocalDate today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        LocalDate day = Instant.ofEpochMilli(ts).atZone(zone).toLocalDate();
        if (day.equals(today)) return "今天";
        if (day.equals(today.minusDays(1))) return "昨天";
        return MD.format(Instant.ofEpochMilli(ts).atZone(zone));
    }

    /** 21:05 */
    public static String hm(long ts) {
        if (ts <= 0) return "—";
        return HM.format(Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()));
    }

    /** 21:05 – 21:40 / 21:05 开始 · 进行中 */
    public static String span(long start, long end, boolean open) {
        if (start <= 0) return "—";
        if (open) return hm(start) + " 开始 · 进行中";
        long safeEnd = Math.max(start, end);
        String a = hm(start);
        String b = hm(safeEnd);
        return a.equals(b) ? a : (a + " – " + b);
    }
}
