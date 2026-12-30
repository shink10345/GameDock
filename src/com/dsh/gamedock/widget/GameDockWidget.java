package com.dsh.gamedock.widget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.widget.RemoteViews;

import com.dsh.gamedock.R;
import com.dsh.gamedock.core.Game;
import com.dsh.gamedock.core.TimeText;
import com.dsh.gamedock.data.Db;
import com.dsh.gamedock.data.LibraryRepository;
import com.dsh.gamedock.ui.MainActivity;

import java.util.List;

/** 桌面小组件：今日游戏时长 + 最近游戏。 */
public final class GameDockWidget extends AppWidgetProvider {

    private static final java.util.concurrent.ExecutorService IO =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "gamedock-widget");
                t.setDaemon(true);
                return t;
            });

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        if (ids == null || ids.length == 0) return;
        final PendingResult pending = goAsync();
        final Context app = context.getApplicationContext();
        final int[] copy = ids.clone();
        IO.execute(() -> {
            try {
                for (int id : copy) render(app, manager, id);
            } catch (Throwable ignored) {
            } finally {
                if (pending != null) pending.finish();
            }
        });
    }

    public static void update(Context context) {
        try {
            Context app = context.getApplicationContext();
            AppWidgetManager manager = AppWidgetManager.getInstance(app);
            int[] ids = manager.getAppWidgetIds(new ComponentName(app, GameDockWidget.class));
            for (int id : ids) render(app, manager, id);
        } catch (Throwable ignored) {
        }
    }

    private static void render(Context context, AppWidgetManager manager, int id) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.game_widget);

        // RemoteViews 用不了主题属性，按深浅色各给一套背景/文字色，免得深色卡片贴在浅色桌面上。
        boolean dark = (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        views.setInt(R.id.widget_root, "setBackgroundResource",
                dark ? R.drawable.widget_bg : R.drawable.widget_bg_light);
        views.setImageViewResource(R.id.widget_icon,
                dark ? R.drawable.ic_widget_gamepad_dark : R.drawable.ic_widget_gamepad_light);
        views.setTextColor(R.id.widget_title, dark ? 0xFFCAC4D0 : 0xFF5A4A50);
        views.setTextColor(R.id.widget_today, dark ? 0xFFE8B8B8 : 0xFF8A5A5A);
        views.setTextColor(R.id.widget_game, dark ? 0xFFF6EEFF : 0xFF1C1B1F);
        views.setTextColor(R.id.widget_hint, dark ? 0xFFCAC4D0 : 0xFF5A4A50);

        Db db = Db.get(context);
        long today = db.todayTotalMs();
        views.setTextViewText(R.id.widget_today,
                today <= 0 ? "今日 —" : "今日 " + TimeText.compact(today));

        // 优先取真实最近一次游玩的游戏，不让置顶顺序盖掉「最近游玩」。
        Game recent = null;
        String latestPkg = db.latestSessionPkg();
        if (latestPkg != null) {
            Game candidate = db.findGame(latestPkg);
            if (candidate != null && candidate.installed && !candidate.hidden && !candidate.isPc()) {
                recent = candidate;
            }
        }
        if (recent == null) {
            List<Game> games = LibraryRepository.get(context).visibleGames(0);
            for (Game g : games) {
                if (g.lastPlayed > 0 && (recent == null || g.lastPlayed > recent.lastPlayed)) {
                    recent = g;
                }
            }
        }
        views.setTextViewText(R.id.widget_game,
                recent == null ? "还没有游玩记录" : recent.title);
        views.setTextViewText(R.id.widget_hint,
                recent == null ? "打开游迹开始记录" : "最近 " + TimeText.relative(recent.lastPlayed,
                        System.currentTimeMillis()) + " · 点按继续");

        Intent open = new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pending = PendingIntent.getActivity(context, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(R.id.widget_root, pending);
        manager.updateAppWidget(id, views);
    }
}
