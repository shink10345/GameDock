package com.dsh.gamedock.ui;

import android.app.Activity;
import android.graphics.Typeface;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.gamedock.core.ErrorLog;
import com.dsh.gamedock.core.Game;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.ui.widget.Sheet;

import java.util.List;

/** 识别诊断：展示每款游戏的置信度、渠道与命中证据。 */
public final class DiagnosticsSheet {

    private DiagnosticsSheet() {
    }

    public static void show(Activity activity, Theme theme, Host host) {
        Sheet sheet = new Sheet(activity, theme, "识别诊断");
        LinearLayout content = sheet.content();

        TextView note = Ui.text(activity,
                "自动识别规则位于 scan/GameScanner.java，渠道映射位于 scan/ChannelResolver.java，可直接修改后重新编译。",
                11f, theme.onSurfaceVariant, Typeface.NORMAL);
        note.setPadding(0, 0, 0, Ui.dp(activity, 10));
        content.addView(note);

        addErrorSection(activity, theme, content);

        List<Game> games = host.repo().allGames();
        if (games.isEmpty()) {
            TextView none = Ui.text(activity, "游戏库为空，先执行一次扫描", 12f,
                    theme.onSurfaceVariant, Typeface.NORMAL);
            none.setPadding(0, Ui.dp(activity, 20), 0, Ui.dp(activity, 20));
            content.addView(none);
            sheet.show();
            return;
        }

        for (Game game : games) {
            LinearLayout block = Ui.column(activity);
            block.setPadding(0, Ui.dp(activity, 8), 0, Ui.dp(activity, 8));
            LinearLayout head = Ui.row(activity);
            head.addView(Ui.text(activity, game.title, 13.5f, theme.onSurface, Typeface.BOLD),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            String channel = game.channelName.isEmpty() ? "未知渠道" : game.channelName;
            head.addView(Ui.text(activity, channel + " · " + game.confidence + "分", 11f,
                    game.channelName.isEmpty() ? theme.onSurfaceVariant : theme.primary, Typeface.BOLD));
            block.addView(head, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            TextView pkg = Ui.text(activity, game.pkg
                    + (game.source == Game.SOURCE_MANUAL ? " · 手动加入" : ""), 10f,
                    theme.onSurfaceVariant, Typeface.NORMAL);
            block.addView(pkg);
            TextView evidence = Ui.text(activity,
                    (game.evidence.isEmpty() ? "无命中证据" : game.evidence)
                            + (game.channelSource.isEmpty() ? "" : "；渠道：" + game.channelSource),
                    10f, theme.onSurfaceVariant, Typeface.NORMAL);
            evidence.setLineSpacing(Ui.dp(activity, 2), 1f);
            LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            elp.topMargin = Ui.dp(activity, 2);
            block.addView(evidence, elp);
            content.addView(block, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            content.addView(Ui.divider(activity, theme));
        }
        sheet.show();
    }

    /** 最近异常留痕：关键路径 catch 不再无声吞掉，这里能看到发生了什么。 */
    private static void addErrorSection(Activity activity, Theme theme,
                                        LinearLayout content) {
        java.util.List<ErrorLog.Entry> errors = ErrorLog.recent();
        TextView head = Ui.text(activity,
                errors.isEmpty() ? "最近异常：无" : "最近异常（" + errors.size() + " 条）",
                13.5f, theme.onSurface, Typeface.BOLD);
        head.setPadding(0, Ui.dp(activity, 4), 0, Ui.dp(activity, 6));
        content.addView(head);
        java.text.SimpleDateFormat fmt =
                new java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.CHINA);
        StringBuilder copyText = new StringBuilder();
        copyText.append("GameDock 最近异常（").append(errors.size()).append(" 条）\n");
        for (ErrorLog.Entry e : errors) {
            String line = fmt.format(new java.util.Date(e.at)) + " · " + e.where
                    + " · " + e.type
                    + (e.count > 1 ? " ×" + e.count : "")
                    + (e.message.isEmpty() ? "" : " · " + e.message);
            copyText.append(line).append('\n');
            TextView row = Ui.text(activity, line, 10.5f,
                    theme.onSurfaceVariant, Typeface.NORMAL);
            row.setLineSpacing(Ui.dp(activity, 2), 1f);
            row.setPadding(0, Ui.dp(activity, 2), 0, Ui.dp(activity, 2));
            content.addView(row);
        }
        if (!errors.isEmpty()) {
            // 一键复制：粘贴即可发给协作者对账，不用截屏逐条抄。
            TextView copy = Ui.text(activity, "复制最近异常", 12.5f,
                    theme.primary, Typeface.BOLD);
            copy.setPadding(0, Ui.dp(activity, 8), 0, Ui.dp(activity, 8));
            copy.setOnClickListener(v -> {
                try {
                    android.content.ClipboardManager clipboard =
                            (android.content.ClipboardManager) activity.getSystemService(
                                    android.content.Context.CLIPBOARD_SERVICE);
                    if (clipboard != null) {
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText(
                                "GameDock 最近异常", copyText.toString()));
                        android.widget.Toast.makeText(activity, "已复制最近异常",
                                android.widget.Toast.LENGTH_SHORT).show();
                    }
                } catch (Throwable t) {
                    ErrorLog.record("DiagnosticsSheet.copyErrors", t);
                }
            });
            Ui.pressScale(copy);
            content.addView(copy);
        }
        content.addView(Ui.divider(activity, theme));
    }
}
