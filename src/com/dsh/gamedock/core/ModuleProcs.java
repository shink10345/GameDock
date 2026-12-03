package com.dsh.gamedock.core;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * UsagePlus 1.4.0 起的两个只读接口：进程快照与进程行为事件。
 *
 * <p>模块在 system_server 里每 3 秒采一次 AMS 进程表并用 /proc 补全字段（ppid、状态、
 * 线程数、RSS、oom_score_adj、启动时间），把最近一次快照和启动/退出/importance 变化
 * 事件开在自家 ContentProvider 上。游戏坞是同工作区应用，属于可信读取方（不需要 root）。</p>
 *
 * <p>接口不存在（模块旧版本或 system_server 还没重启）时返回空结果，不抛异常；
 * 所有方法都可能走 binder，必须在后台线程调用。</p>
 */
public final class ModuleProcs {

    public static final String URI = "content://com.dsh.usageplus.provider";
    /** 快照超过这个时间就不再采信：模块每 3 秒更新一次，太久说明钩子没在跑。 */
    public static final long SNAPSHOT_MAX_AGE_MS = 15_000L;

    private ModuleProcs() {
    }

    /** 最近一次进程快照：pid → 进程信息（只带模块独有的 /proc 字段）。 */
    public static final class Snapshot {
        public long at;
        public int count;
        public final Map<Integer, ProcInfo> byPid = new HashMap<>();

        public boolean usable() {
            return !byPid.isEmpty()
                    && at > 0
                    && System.currentTimeMillis() - at <= SNAPSHOT_MAX_AGE_MS;
        }
    }

    /** 一条进程行为事件：启动 / 退出 / importance 类别变化。 */
    public static final class Event {
        public static final int TYPE_START = 1;
        public static final int TYPE_DIED = 2;
        public static final int TYPE_STATE = 3;

        public int type;
        public long ts;
        public int pid;
        public int uid;
        public int importance = -1;
        public int oldImportance = -1;
        public String pkg = "";
        public String name = "";

        public String kindLabel() {
            switch (type) {
                case TYPE_START: return "启动";
                case TYPE_DIED: return "退出";
                case TYPE_STATE: return "状态变化";
                default: return "事件";
            }
        }
    }

    public static Snapshot snapshot(Context context) {
        Snapshot out = new Snapshot();
        Bundle result = call(context, "procs", null);
        if (result == null) return out;
        out.at = result.getLong("at", 0L);
        String raw = result.getString("procs");
        if (raw == null || raw.isEmpty()) return out;
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null) continue;
                ProcInfo info = new ProcInfo();
                info.pid = item.optInt("pid", 0);
                info.uid = item.optInt("u", 0);
                info.pkg = item.optString("p", "");
                info.name = item.optString("n", "");
                info.importance = item.optInt("imp", -1);
                info.ppid = item.optInt("ppid", -1);
                info.threads = item.optInt("th", -1);
                info.startedAt = item.optLong("st", 0L);
                info.state = item.optString("state", "");
                info.oomAdj = item.optInt("oom", 0);
                int rss = item.optInt("rss", -1);
                if (rss > 0) info.memKb = rss; // RSS，AMS 的 PSS 缺失时才用
                info.memIsRss = true;
                if (info.pid > 0) out.byPid.put(info.pid, info);
            }
            out.count = out.byPid.size();
        } catch (Throwable ignored) {
        }
        return out;
    }

    /** 最近进程行为事件，按时间倒序（模块侧已排好）。 */
    public static List<Event> events(Context context, int limit) {
        List<Event> out = new ArrayList<>();
        Bundle result = call(context, "events", String.valueOf(Math.max(1, limit)));
        if (result == null) return out;
        String raw = result.getString("events");
        if (raw == null || raw.isEmpty()) return out;
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null) continue;
                Event event = new Event();
                event.type = item.optInt("t", 0);
                event.ts = item.optLong("ts", 0L);
                event.pid = item.optInt("pid", 0);
                event.uid = item.optInt("u", 0);
                event.pkg = item.optString("p", "");
                event.name = item.optString("n", "");
                event.importance = item.optInt("imp", -1);
                event.oldImportance = item.optInt("oimp", -1);
                out.add(event);
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /** 调模块只读接口；模块没装、版本旧、没权限时返回 null。 */
    private static Bundle call(Context context, String method, String arg) {
        if (context == null) return null;
        try {
            ContentResolver resolver = context.getContentResolver();
            Bundle result = resolver.call(Uri.parse(URI), method, arg, null);
            if (result == null) return null;
            if (!result.getBoolean("ok", true)) return null;
            return result;
        } catch (Throwable t) {
            return null;
        }
    }
}
