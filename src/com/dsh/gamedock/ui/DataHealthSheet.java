package com.dsh.gamedock.ui;

import android.app.Activity;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.ui.widget.M3Button;
import com.dsh.gamedock.ui.widget.M3Dialog;
import com.dsh.gamedock.ui.widget.Sheet;

/** 数据体检：展示规模与异常游玩记录，提供清理、备份、CSV 入口。 */
public final class DataHealthSheet {

    private DataHealthSheet() {
    }

    public static void show(Activity activity, Theme theme, Host host) {
        Sheet sheet = new Sheet(activity, theme, "数据体检");
        LinearLayout content = sheet.content();

        int games = host.repo().gameCount();
        int sessions = host.repo().totalSessionCount();
        int launches = host.repo().totalLaunchCount();
        int anomalies = host.repo().anomalyCount();

        LinearLayout stats = Ui.row(activity);
        stats.setBackground(Ui.card(activity, theme));
        stats.setPadding(Ui.dp(activity, 8), Ui.dp(activity, 14),
                Ui.dp(activity, 8), Ui.dp(activity, 14));
        stats.addView(stat(activity, theme, "游戏", String.valueOf(games)), weight());
        stats.addView(stat(activity, theme, "游玩记录", String.valueOf(sessions)), weight());
        stats.addView(stat(activity, theme, "启动", String.valueOf(launches)), weight());
        stats.addView(stat(activity, theme, "异常", String.valueOf(anomalies)), weight());
        content.addView(stats);

        TextView hint = Ui.text(activity,
                "异常游玩：负时长、单次超过 6 小时、或超过 10 分钟仍未收尾的记录。"
                        + "清理会删除这些记录及挂在上面的日记，不影响游戏库。",
                11f, theme.onSurfaceVariant, Typeface.NORMAL);
        hint.setLineSpacing(Ui.dp(activity, 2), 1f);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = Ui.dp(activity, 14);
        content.addView(hint, hlp);

        M3Button clean = new M3Button(activity, theme,
                anomalies > 0 ? "清理 " + anomalies + " 条异常游玩" : "没有异常游玩",
                Icons.of("clean"), M3Button.TONAL);
        clean.setEnabled(anomalies > 0);
        clean.setOnClickListener(v -> new M3Dialog(activity, theme, "清理异常游玩？",
                "只删除负时长、超长或未收尾的异常记录，无法恢复。",
                "取消", "清理", theme.error, () -> {
                    int deleted = host.repo().deleteAnomalies();
                    host.snack("已清理 " + deleted + " 条异常游玩");
                    host.reloadLibrary();
                    sheet.dismiss();
                }).show());
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(activity, 52));
        clp.topMargin = Ui.dp(activity, 16);
        content.addView(clean, clp);

        M3Button backup = new M3Button(activity, theme, "备份全部数据",
                Icons.of("upload"), M3Button.TEXT);
        backup.setOnClickListener(v -> {
            sheet.dismiss();
            host.backupData();
        });
        M3Button csv = new M3Button(activity, theme, "导出 CSV",
                Icons.of("download"), M3Button.TEXT);
        csv.setOnClickListener(v -> {
            sheet.dismiss();
            host.exportCsv();
        });
        LinearLayout actions = Ui.row(activity);
        actions.addView(backup, new LinearLayout.LayoutParams(
                0, Ui.dp(activity, 52), 1f));
        actions.addView(csv, new LinearLayout.LayoutParams(
                0, Ui.dp(activity, 52), 1f));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = Ui.dp(activity, 4);
        content.addView(actions, alp);

        // 新增/改动图文后点一次：扫当前页面，列出被裁的文字与越界子视图。
        M3Button audit = new M3Button(activity, theme, "检查图文裁切", Icons.of("bug"),
                M3Button.TEXT);
        audit.setOnClickListener(v -> showAuditResult(activity, theme));
        LinearLayout.LayoutParams audlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(activity, 48));
        audlp.topMargin = Ui.dp(activity, 6);
        content.addView(audit, audlp);

        sheet.show();
    }

    private static void showAuditResult(Activity activity, Theme theme) {
        java.util.List<String> issues = LayoutAudit.check(activity.findViewById(android.R.id.content));
        String message;
        if (issues.isEmpty()) {
            message = "当前页面没有发现文字或图标被裁切。";
        } else {
            StringBuilder builder = new StringBuilder();
            int show = Math.min(issues.size(), 6);
            for (int i = 0; i < show; i++) builder.append("· ").append(issues.get(i)).append('\n');
            if (issues.size() > show) {
                builder.append("…还有 ").append(issues.size() - show).append(" 条");
            }
            message = builder.toString().trim();
        }
        new M3Dialog(activity, theme, "图文自检", message, null, "好", null).show();
    }

    /** 数值列：数字 20sp 粗体、标签 10.5sp，两行都按列宽居中（LinearLayout 的 CENTER 对
     *  WRAP 子 View 不一定生效，所以用 MATCH_PARENT + TextView 自身居中兜住）。 */
    private static LinearLayout stat(Activity activity, Theme theme, String label, String value) {
        LinearLayout col = Ui.column(activity);
        col.setGravity(Gravity.CENTER);
        TextView number = Ui.text(activity, value, 20f, theme.onSurface, Typeface.BOLD);
        number.setGravity(Gravity.CENTER);
        col.addView(number, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView name = Ui.text(activity, label, 11f, theme.onSurfaceVariant, Typeface.NORMAL);
        name.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = Ui.dp(activity, 4);
        col.addView(name, nlp);
        return col;
    }

    private static LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }
}
