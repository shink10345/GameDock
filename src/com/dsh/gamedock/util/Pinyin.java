package com.dsh.gamedock.util;

import android.util.LruCache;

import java.text.Normalizer;
import java.util.Locale;

/**
 * 本地拼音索引：把中文标题转成「首字母」与「全拼」，用于游戏库搜索。
 *
 * <p>不依赖网络、不打包几十 KB 的拼音表：直接用系统自带的 ICU 汉字→拉丁转写
 * （Han-Latin，Android 7+ 内置数据，离线可用）。逐字转写后再去掉声调，
 * 所以「蓝色星原：旅谣」同时得到 {@code lsxyly} 与 {@code lansexingyuanlvyao}，
 * 输入 {@code lsxy}、{@code lanse} 都能命中。</p>
 *
 * <p>结果按标题缓存（{@link LruCache}），搜索时只做字符串包含判断。</p>
 */
public final class Pinyin {

    private static final LruCache<String, String[]> CACHE = new LruCache<>(256);
    private static android.icu.text.Transliterator hanLatin;
    private static boolean iculess;

    private Pinyin() {
    }

    /** 纯 ASCII 关键词才走拼音匹配，中文/符号关键词直接原文匹配。 */
    public static boolean isAsciiQuery(String query) {
        if (query == null || query.isEmpty()) return false;
        for (int i = 0; i < query.length(); i++) {
            char c = query.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
            if (!ok) return false;
        }
        return true;
    }

    /** 文本是否匹配关键词：原文包含，或拼音首字母/全拼包含。 */
    public static boolean matches(CharSequence text, String query) {
        if (text == null || query == null) return false;
        String q = query.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) return true;
        String raw = text.toString();
        if (raw.toLowerCase(Locale.ROOT).contains(q)) return true;
        if (!isAsciiQuery(q)) return false;
        String[] index = index(raw);
        return index[0].contains(q) || index[1].contains(q);
    }

    /** 返回 {首字母, 全拼}，均为小写 ASCII（非汉字原样保留）。 */
    public static String[] index(String text) {
        if (text == null || text.isEmpty()) return new String[]{"", ""};
        String[] cached = CACHE.get(text);
        if (cached != null) return cached;
        StringBuilder initials = new StringBuilder(text.length());
        StringBuilder full = new StringBuilder(text.length() * 3);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (isAsciiLetterOrDigit(c)) {
                initials.append(Character.toLowerCase(c));
                full.append(Character.toLowerCase(c));
                continue;
            }
            String syllable = syllable(c);
            if (syllable.isEmpty()) continue;
            initials.append(syllable.charAt(0));
            full.append(syllable);
        }
        String[] result = new String[]{initials.toString(), full.toString()};
        CACHE.put(text, result);
        return result;
    }

    private static boolean isAsciiLetterOrDigit(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
    }

    /** 单个汉字的无声调拼音；非汉字或转写失败返回空串。 */
    private static String syllable(char c) {
        if (c < 0x2E80) return "";
        android.icu.text.Transliterator t = transliterator();
        if (t == null) return "";
        try {
            String raw = t.transliterate(String.valueOf(c));
            if (raw == null || raw.isEmpty()) return "";
            String folded = Normalizer.normalize(raw, Normalizer.Form.NFD)
                    .replaceAll("\\p{M}+", "")
                    .toLowerCase(Locale.ROOT);
            StringBuilder sb = new StringBuilder(4);
            for (int i = 0; i < folded.length() && sb.length() < 12; i++) {
                char f = folded.charAt(i);
                if (f >= 'a' && f <= 'z') sb.append(f);
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static synchronized android.icu.text.Transliterator transliterator() {
        if (hanLatin == null && !iculess) {
            try {
                hanLatin = android.icu.text.Transliterator.getInstance("Han-Latin");
            } catch (Throwable t) {
                iculess = true;
            }
        }
        return hanLatin;
    }
}
