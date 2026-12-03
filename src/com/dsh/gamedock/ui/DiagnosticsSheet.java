package com.dsh.gamedock.ui;

import android.app.Activity;
import android.graphics.Typeface;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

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
}
