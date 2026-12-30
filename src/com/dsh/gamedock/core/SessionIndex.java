package com.dsh.gamedock.core;

import java.util.List;

/**
 * 按开始时间升序的会话索引：截图归属用。
 *
 * <p>二分定位截图时刻附近的会话，再向两侧扩展到宽限范围之外；
 * 前缀最大结束时间保证长会话不会被漏掉，匹配结果与全量扫描一致。</p>
 */
public final class SessionIndex {

    private final List<SessionRow> sessions;
    private final long[] prefixMaxEnd;
    private final long graceMs;

    public SessionIndex(List<SessionRow> sessions, long graceMs) {
        this.sessions = sessions;
        this.graceMs = graceMs;
        this.prefixMaxEnd = new long[sessions.size()];
        long now = System.currentTimeMillis();
        long max = Long.MIN_VALUE;
        for (int i = 0; i < sessions.size(); i++) {
            SessionRow s = sessions.get(i);
            long end = s.end > 0 ? s.end : s.effectiveEnd(now);
            max = Math.max(max, end);
            prefixMaxEnd[i] = max;
        }
    }

    /** 返回截图时刻所属会话的包名；宽限范围内最近的一段优先，没有则 null。 */
    public String pkgAt(long date) {
        int lo = 0;
        int hi = sessions.size() - 1;
        int next = sessions.size();
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (sessions.get(mid).start <= date) {
                lo = mid + 1;
            } else {
                next = mid;
                hi = mid - 1;
            }
        }
        String best = null;
        long bestDistance = Long.MAX_VALUE;
        int bestIndex = -1;
        long now = System.currentTimeMillis();
        for (int i = next - 1; i >= 0; i--) {
            if (prefixMaxEnd[i] < date - graceMs) break;
            SessionRow s = sessions.get(i);
            long end = s.end > 0 ? s.end : s.effectiveEnd(now);
            if (date < s.start - graceMs || date > end + graceMs) continue;
            long distance = date < s.start ? s.start - date : (date > end ? date - end : 0L);
            if (distance < bestDistance || (distance == bestDistance && i > bestIndex)) {
                bestDistance = distance;
                bestIndex = i;
                best = s.pkg;
            }
        }
        for (int i = next; i < sessions.size(); i++) {
            SessionRow s = sessions.get(i);
            if (s.start > date + graceMs) break;
            long end = s.end > 0 ? s.end : s.effectiveEnd(now);
            if (date > end + graceMs) continue;
            long distance = date < s.start ? s.start - date : (date > end ? date - end : 0L);
            if (distance < bestDistance || (distance == bestDistance && i > bestIndex)) {
                bestDistance = distance;
                bestIndex = i;
                best = s.pkg;
            }
        }
        return best;
    }
}
