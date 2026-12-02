package com.dsh.gamedock.core;

/** 版本号比较：按数字段逐级比较，忽略前导 v 和非数字后缀。 */
public final class VersionText {

    private VersionText() {
    }

    public static boolean isNewer(String remote, String local) {
        if (remote == null || local == null) return false;
        String r = remote.trim();
        String l = local.trim();
        if (r.isEmpty() || l.isEmpty()) return false;
        int[] a = parts(r);
        int[] b = parts(l);
        if (a.length == 0 || b.length == 0) return false;
        int n = Math.max(a.length, b.length);
        for (int i = 0; i < n; i++) {
            int x = i < a.length ? a[i] : 0;
            int y = i < b.length ? b[i] : 0;
            if (x != y) return x > y;
        }
        return false;
    }

    public static int[] parts(String version) {
        String cleaned = version.toLowerCase().replaceFirst("^v", "");
        String[] tokens = cleaned.split("[^0-9]+");
        int count = 0;
        for (String t : tokens) if (!t.isEmpty()) count++;
        int[] out = new int[count];
        int i = 0;
        for (String t : tokens) {
            if (t.isEmpty()) continue;
            try {
                out[i++] = Integer.parseInt(t);
            } catch (NumberFormatException e) {
                out[i++] = 0;
            }
        }
        return out;
    }

    public static String display(String version) {
        return version == null || version.isEmpty() ? "—" : version;
    }
}
