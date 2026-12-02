package com.dsh.gamedock.core;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * 统计时间跨度。UI 与查询共用同一个 Frame，避免“列表范围”和“图表范围”不一致。
 * 全部使用 java.time（minSdk 26），保证跨时区/夏令时正确。
 */
public enum StatRange {

    WEEK("一周", "过去 7 天"),
    MONTH("一个月", "过去 30 天"),
    HALF_YEAR("半年", "过去 6 个月"),
    YEAR("一年", "过去 12 个月");

    private static final DateTimeFormatter MONTH_DAY = DateTimeFormatter.ofPattern("M/d", Locale.CHINA);
    private static final DateTimeFormatter MONTH_FMT = DateTimeFormatter.ofPattern("M月", Locale.CHINA);
    private static final DateTimeFormatter FULL = DateTimeFormatter.ofPattern("yyyy/M/d", Locale.CHINA);

    public final String label;
    public final String caption;

    StatRange(String label, String caption) {
        this.label = label;
        this.caption = caption;
    }

    public Frame frame(long nowMillis) {
        ZoneId zone = ZoneId.systemDefault();
        LocalDate today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate();
        switch (this) {
            case WEEK: {
                LocalDate first = today.minusDays(6);
                Frame f = new Frame(this, caption, atStart(first, zone), nowMillis);
                for (int i = 0; i < 7; i++) {
                    LocalDate d = first.plusDays(i);
                    f.add(atStart(d, zone), atStart(d.plusDays(1), zone),
                            i == 6 ? "今天" : WEEKDAYS[d.getDayOfWeek().getValue() - 1]);
                }
                f.span = first.format(FULL) + " – " + today.format(FULL);
                return f;
            }
            case MONTH: {
                LocalDate first = today.minusDays(29);
                Frame f = new Frame(this, caption, atStart(first, zone), nowMillis);
                for (int i = 0; i < 6; i++) {
                    LocalDate a = first.plusDays(i * 5L);
                    LocalDate b = a.plusDays(5);
                    f.add(atStart(a, zone), atStart(b, zone), a.format(MONTH_DAY));
                }
                f.span = first.format(FULL) + " – " + today.format(FULL);
                return f;
            }
            case HALF_YEAR: {
                YearMonth first = YearMonth.from(today).minusMonths(5);
                Frame f = new Frame(this, caption, atStart(first.atDay(1), zone), nowMillis);
                for (int i = 0; i < 6; i++) {
                    YearMonth m = first.plusMonths(i);
                    f.add(atStart(m.atDay(1), zone), atStart(m.plusMonths(1).atDay(1), zone),
                            m.atDay(1).format(MONTH_FMT));
                }
                f.span = first.atDay(1).format(FULL) + " – " + today.format(FULL);
                return f;
            }
            case YEAR:
            default: {
                YearMonth first = YearMonth.from(today).minusMonths(11);
                Frame f = new Frame(this, caption, atStart(first.atDay(1), zone), nowMillis);
                for (int i = 0; i < 12; i++) {
                    YearMonth m = first.plusMonths(i);
                    f.add(atStart(m.atDay(1), zone), atStart(m.plusMonths(1).atDay(1), zone),
                            i == 11 ? "本月" : m.atDay(1).format(MONTH_FMT));
                }
                f.span = first.atDay(1).format(FULL) + " – " + today.format(FULL);
                return f;
            }
        }
    }

    private static final String[] WEEKDAYS = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};

    private static long atStart(LocalDate date, ZoneId zone) {
        ZonedDateTime z = date.atStartOfDay(zone);
        return z.toInstant().toEpochMilli();
    }

    /** 一个已经展开好的统计窗口，包含分桶边界和标签。 */
    public static final class Frame {

        public final StatRange range;
        public final String caption;
        public final long start;
        public final long end;
        public String span = "";
        public long[] bucketStart = new long[0];
        public long[] bucketEnd = new long[0];
        public String[] labels = new String[0];

        Frame(StatRange range, String caption, long start, long end) {
            this.range = range;
            this.caption = caption;
            this.start = start;
            this.end = end;
        }

        void add(long from, long to, String label) {
            int n = bucketStart.length;
            long[] ns = new long[n + 1];
            long[] ne = new long[n + 1];
            String[] nl = new String[n + 1];
            System.arraycopy(bucketStart, 0, ns, 0, n);
            System.arraycopy(bucketEnd, 0, ne, 0, n);
            System.arraycopy(labels, 0, nl, 0, n);
            ns[n] = from;
            ne[n] = to;
            nl[n] = label;
            bucketStart = ns;
            bucketEnd = ne;
            labels = nl;
        }

        public int bucketCount() {
            return bucketStart.length;
        }

        public int indexOf(long ts) {
            for (int i = 0; i < bucketStart.length; i++) {
                if (ts >= bucketStart[i] && ts < bucketEnd[i]) return i;
            }
            return -1;
        }

        /** 把 [from, to) 按桶切分，用于把一段游玩计入对应的时间桶。 */
        public void distribute(long from, long to, long[] out) {
            if (to <= from) return;
            for (int i = 0; i < bucketStart.length; i++) {
                long a = Math.max(from, Math.max(start, bucketStart[i]));
                long b = Math.min(to, Math.min(end, bucketEnd[i]));
                if (b > a) out[i] += b - a;
            }
        }
    }
}
