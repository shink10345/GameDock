package com.dsh.gamedock.core;

/** 一条运行进程记录。字段按数据来源留空：AMS 通道没有 ppid/线程数，root 通道没有 importance；
 * UsagePlus 1.4.0 起可由模块快照补全 ppid/线程数/启动时间/oom_score_adj。 */
public final class ProcInfo {

    public int pid;
    public int ppid = -1;
    public int uid;
    public int threads = -1;
    /** 内存占用（KB）。模块通道是 PSS，root 通道是 RSS。 */
    public int memKb = -1;
    /** 进程名：应用进程通常是包名/子进程名，原生进程是命令行。 */
    public String name = "";
    /** uid 对应的第一个包名，没有则为空。 */
    public String pkg = "";
    /** 进程状态字母（root 通道有：S/R/D…）。 */
    public String state = "";
    /** AMS importance（模块通道有）。 */
    public int importance = -1;
    /** 进程启动时间（epoch ms）。UsagePlus 1.4.0 的 /proc 采样补全；0=未知。 */
    public long startedAt;
    /** oom_score_adj。UsagePlus 1.4.0 快照提供；0=未知。 */
    public int oomAdj;
    /** memKb 是否来自 RSS（模块快照补全）而不是 PSS。 */
    public boolean memIsRss;

    public boolean system() {
        return uid >= 0 && uid < 10000;
    }

    /** 供界面显示的状态：模块通道给前台/可见…，root 通道给进程状态字母。 */
    public String stateLabel() {
        if (importance > 0) return importanceLabel(importance);
        return state == null ? "" : state;
    }

    public static String importanceLabel(int importance) {
        switch (importance) {
            case android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND:
                return "前台";
            case android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE:
                return "前台服务";
            case android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE:
                return "可见";
            case android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_PERCEPTIBLE:
                return "可感知";
            case android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_SERVICE:
                return "服务";
            case android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED:
                return "缓存";
            case android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_TOP_SLEEPING:
                return "睡眠";
            case android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_GONE:
                return "退出";
            case android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_EMPTY:
                return "空";
            default:
                return "运行";
        }
    }
}
