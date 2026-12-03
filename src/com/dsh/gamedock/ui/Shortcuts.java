package com.dsh.gamedock.ui;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;

import com.dsh.gamedock.core.Game;
import com.dsh.gamedock.data.LibraryRepository;
import com.dsh.gamedock.util.AppIcons;

import java.util.ArrayList;
import java.util.List;

/** 桌面长按图标的动态快捷方式：最近游戏直达详情。 */
public final class Shortcuts {

    private Shortcuts() {
    }

    public static void update(Context context) {
        try {
            ShortcutManager sm = context.getSystemService(ShortcutManager.class);
            if (sm == null) return;
            List<Game> games = LibraryRepository.get(context).visibleGames(0);
            int max = Math.min(4, sm.getMaxShortcutCountPerActivity());
            List<ShortcutInfo> shortcuts = new ArrayList<>();
            for (int i = 0; i < games.size() && shortcuts.size() < max; i++) {
                Game game = games.get(i);
                if (game.isPc() || !game.launchable) continue;   // PC / 不可启动的记录不做桌面快捷方式
                Intent intent = new Intent(context, DetailActivity.class)
                        .setAction("com.dsh.gamedock.SHORTCUT_" + game.pkg)
                        .putExtra(DetailActivity.EXTRA_PKG, game.pkg)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                ShortcutInfo.Builder builder = new ShortcutInfo.Builder(context, game.pkg)
                        .setShortLabel(game.title)
                        .setLongLabel("打开 " + game.title)
                        .setIntent(intent)
                        .setRank(i);
                android.graphics.Bitmap bitmap = AppIcons.load(context, game.pkg, 96);
                if (bitmap != null) builder.setIcon(Icon.createWithBitmap(bitmap));
                shortcuts.add(builder.build());
            }
            sm.setDynamicShortcuts(shortcuts);
        } catch (Throwable ignored) {
        }
    }
}
