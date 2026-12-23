package com.dsh.gamedock.data;

/** 桌面 JVM 测试桩：TrackingEngine 默认构造引用它，测试实际走注入构造。 */
public final class Prefs {
    private static final Prefs INSTANCE = new Prefs();

    public static Prefs get() { return INSTANCE; }

    public long ignoreMs() { return 30_000L; }
}
