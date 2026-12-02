package com.dsh.gamedock.ui;

import android.app.Activity;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.gamedock.core.Game;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.ui.widget.ListRow;
import com.dsh.gamedock.ui.widget.Sheet;

import java.util.List;

/** 已隐藏游戏列表，可恢复。 */
public final class HiddenSheet {

    private HiddenSheet() {
    }

    public static void show(Activity activity, Theme theme, Host host) {
        Sheet sheet = new Sheet(activity, theme, "已隐藏的游戏");
        LinearLayout content = sheet.content();
        List<Game> games = host.repo().hiddenGames();
        if (games.isEmpty()) {
            TextView none = Ui.text(activity, "没有隐藏的游戏", 12f, theme.onSurfaceVariant, Typeface.NORMAL);
            none.setGravity(Gravity.CENTER);
            none.setPadding(0, Ui.dp(activity, 24), 0, Ui.dp(activity, 24));
            content.addView(none);
        } else {
            for (Game game : games) {
                ListRow row = new ListRow(activity, theme)
                        .appIcon(com.dsh.gamedock.util.AppIcons.load(activity, game.pkg,
                                Ui.dp(activity, 38)), game.title)
                        .title(game.title)
                        .subtitle(game.channelName.isEmpty() ? "未知渠道" : game.channelName)
                        .status("恢复", theme.primary)
                        .clickable(() -> {
                            host.repo().setHidden(game.pkg, false);
                            host.reloadLibrary();
                            host.snack("已恢复 " + game.title);
                            sheet.dismiss();
                        });
                content.addView(row, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
        }
        sheet.show();
    }
}
