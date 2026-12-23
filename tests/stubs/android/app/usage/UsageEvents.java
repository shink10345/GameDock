package android.app.usage;

/** 桌面 JVM 测试桩：只提供 TrackingEngine 用到的常量与 Event 形状。 */
public class UsageEvents {
    public static class Event {
        public static final int SCREEN_NON_INTERACTIVE = 16;
        public static final int SCREEN_INTERACTIVE = 15;
        public static final int KEYGUARD_SHOWN = 17;
        public static final int KEYGUARD_HIDDEN = 18;
        public static final int ACTIVITY_RESUMED = 1;
        public static final int ACTIVITY_PAUSED = 2;
        public static final int ACTIVITY_STOPPED = 23;
        public static final int DEVICE_SHUTDOWN = 26;

        public long getTimeStamp() { return 0; }
        public int getEventType() { return 0; }
        public String getPackageName() { return null; }
    }

    public boolean getNextEvent(Event event) { return false; }
}
