package com.dsh.gamedock.track;

import android.content.Context;

import com.dsh.gamedock.core.Game;
import com.dsh.gamedock.core.VersionText;
import com.dsh.gamedock.data.Db;
import com.dsh.gamedock.data.Prefs;

import java.util.ArrayList;
import java.util.List;

/**
 * 联网检查商店最新版本。只在打开应用/手动检查时执行，15 分钟节流；
 * 结果写入 games，游戏库据此显示“可更新”。
 */
public final class StoreUpdateChecker {

    private static final long THROTTLE = 15 * 60_000L;

    private StoreUpdateChecker() {
    }

    public static int check(Context context, boolean force) {
        if (!Prefs.get().storeCheck()) return 0;
        long now = System.currentTimeMillis();
        if (!force && now - Prefs.get().lastStoreCheck() < THROTTLE) {
            return cachedCount(context);
        }
        Db db = Db.get(context);
        int available = 0;
        for (Game game : db.allGames()) {
            if (!game.installed || game.hidden) continue;
            if (game.versionName == null || game.versionName.isEmpty()) continue;
            StoreVersionSource.Result result = StoreVersionSource.fetch(game.pkg);
            if (result == null) continue;
            db.updateAvailable(game.pkg, result.version, result.source, now);
            if (VersionText.isNewer(result.version, game.versionName)) available++;
        }
        Prefs.get().setLastStoreCheck(now);
        return available;
    }

    public static int cachedCount(Context context) {
        int count = 0;
        for (Game game : Db.get(context).allGames()) {
            if (game.installed && !game.hidden && game.hasStoreUpdate()) count++;
        }
        return count;
    }

    public static List<Game> availableGames(Context context) {
        ArrayList<Game> out = new ArrayList<>();
        for (Game game : Db.get(context).allGames()) {
            if (game.installed && !game.hidden && game.hasStoreUpdate()) out.add(game);
        }
        return out;
    }

    /** QA/演示：把第一款游戏标记为“商店可更新”，不联网。 */
    public static Game simulate(Context context) {
        for (Game game : Db.get(context).allGames()) {
            if (!game.installed || game.hidden || game.versionName.isEmpty()) continue;
            String fake = game.versionName + ".1";
            Db.get(context).updateAvailable(game.pkg, fake, "演示", System.currentTimeMillis());
            game.availableVersion = fake;
            game.availableSource = "演示";
            game.availableCheckedAt = System.currentTimeMillis();
            return game;
        }
        return null;
    }

    public static void clear(Context context) {
        Db.get(context).clearAvailable();
        Prefs.get().setLastStoreCheck(0);
    }
}
