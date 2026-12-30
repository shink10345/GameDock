package com.dsh.gamedock.track;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;

import com.dsh.gamedock.data.LibraryRepository;
import com.dsh.gamedock.data.Prefs;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 自动备份：把库与统计按周期写到用户选择的 SAF 目录，保留最近 {@link #KEEP} 份。
 * 目录授权由设置页的 ACTION_OPEN_DOCUMENT_TREE 取得，后续所有写入走 DocumentsContract。
 */
public final class AutoBackup {

    public static final int KEEP = 7;
    public static final int JOB_ID = 7411;
    private static final String PREFIX = "gamedock-auto-";

    private AutoBackup() {
    }

    /** 0 关闭，1 每天，2 每周。 */
    public static boolean enabled(Context context) {
        return Prefs.get().autoBackupMode() > 0 && hasFolder(context);
    }

    public static boolean hasFolder(Context context) {
        String raw = Prefs.get().backupTree();
        return raw != null && !raw.isEmpty();
    }

    /** 备份目录的显示名，取不到时返回“已选择”。 */
    public static String folderName(Context context) {
        String raw = Prefs.get().backupTree();
        if (raw == null || raw.isEmpty()) return "未选择";
        try {
            Uri dir = dirUri(Uri.parse(raw));
            String[] projection = {Document.COLUMN_DISPLAY_NAME};
            try (Cursor cursor = context.getContentResolver().query(dir, projection,
                    null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    String name = cursor.getString(0);
                    if (name != null && !name.isEmpty()) return name;
                }
            }
        } catch (Throwable ignored) {
        }
        return "已选择";
    }

    /** 立即写一份备份；返回是否成功。会更新“上次备份”时间并清理旧文件。 */
    public static boolean runNow(Context context) {
        String raw = Prefs.get().backupTree();
        if (raw == null || raw.isEmpty()) return fail("未选择备份位置");
        Uri tree = Uri.parse(raw);
        ContentResolver resolver = context.getContentResolver();
        try {
            String json = LibraryRepository.get(context).exportJson();
            if (json == null || json.isEmpty()) return fail("导出数据为空");
            Uri dir = dirUri(tree);
            String name = PREFIX + new SimpleDateFormat("yyyyMMdd-HHmm", Locale.CHINA)
                    .format(new Date()) + ".json";
            Uri file = DocumentsContract.createDocument(resolver, dir,
                    "application/json", name);
            if (file == null) return fail("无法在所选目录创建文件，请重新选择备份位置");
            try (OutputStream out = resolver.openOutputStream(file, "w")) {
                if (out == null) return fail("无法写入备份文件，请检查目录权限");
                out.write(json.getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
            Prefs.get().setLastAutoBackup(System.currentTimeMillis());
            Prefs.get().setBackupError("");
            prune(context, tree, dir);
            return true;
        } catch (SecurityException e) {
            return fail("备份目录权限已失效，请在设置里重新选择目录");
        } catch (Throwable t) {
            com.dsh.gamedock.core.ErrorLog.record("AutoBackup.runNow", t);
            return fail("备份写入失败（" + t.getClass().getSimpleName() + "），请检查目录权限");
        }
    }

    /** 记录失败原因，供设置页显示；下一次成功会清空。 */
    private static boolean fail(String reason) {
        Prefs.get().setBackupError(reason);
        return false;
    }

    /** 保留最新的 KEEP 份 gamedock-auto-*.json。 */
    private static void prune(Context context, Uri tree, Uri dir) {
        try {
            Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree,
                    DocumentsContract.getTreeDocumentId(tree));
            List<String[]> rows = new ArrayList<>();
            try (Cursor cursor = context.getContentResolver().query(children,
                    new String[]{Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME},
                    null, null, null)) {
                if (cursor == null) return;
                while (cursor.moveToNext()) {
                    String name = cursor.getString(1);
                    if (name == null || !name.startsWith(PREFIX) || !name.endsWith(".json")) continue;
                    rows.add(new String[]{cursor.getString(0), name});
                }
            }
            if (rows.size() <= KEEP) return;
            Collections.sort(rows, (a, b) -> b[1].compareTo(a[1]));
            for (int i = KEEP; i < rows.size(); i++) {
                Uri doc = DocumentsContract.buildDocumentUriUsingTree(tree, rows.get(i)[0]);
                try {
                    DocumentsContract.deleteDocument(context.getContentResolver(), doc);
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static Uri dirUri(Uri tree) {
        return DocumentsContract.buildDocumentUriUsingTree(tree,
                DocumentsContract.getTreeDocumentId(tree));
    }

    /** 按当前模式安排或取消周期任务。 */
    public static void schedule(Context context) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler == null) return;
        int mode = Prefs.get().autoBackupMode();
        if (mode <= 0 || !hasFolder(context)) {
            scheduler.cancel(JOB_ID);
            return;
        }
        long interval = mode == 1 ? 24L * 60 * 60 * 1000 : 7L * 24 * 60 * 60 * 1000;
        JobInfo existing = scheduler.getPendingJob(JOB_ID);
        if (existing != null && existing.isPeriodic() && existing.getIntervalMillis() == interval) {
            // 同周期任务已在队列中，不重复 cancel + schedule，避免每次冷启动把计时重置。
            return;
        }
        scheduler.cancel(JOB_ID);
        JobInfo job = new JobInfo.Builder(JOB_ID,
                new ComponentName(context, BackupJobService.class))
                .setPeriodic(interval)
                .setPersisted(true)
                .build();
        try {
            scheduler.schedule(job);
        } catch (Throwable ignored) {
        }
    }
}
