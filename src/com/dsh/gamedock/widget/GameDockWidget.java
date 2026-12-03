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

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) render(context, manager, id);
    }

    public static void update(Context context) {
        try {
            AppWidgetManager manager = AppWidgetManager.getInstance(context);
            int[] ids = manager.getAppWidgetIds(new ComponentName(context, GameDockWidget.class));
            for (int id : ids) render(context, manager, id);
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

        long today = Db.get(context).todayTotalMs();
        views.setTextViewText(R.id.widget_today,
                today <= 0 ? "今日 —" : "今日 " + TimeText.compact(today));

        List<Game> games = LibraryRepository.get(context).visibleGames(0);
        Game recent = null;
        for (Game g : games) {
            if (g.isPc()) continue;   // PC 记录不能“点按继续”，别拿来当最近游戏
            if (g.lastPlayed > 0) {
                recent = g;
                break;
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
