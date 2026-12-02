package com.dsh.gamedock.ui;

import android.app.Activity;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.gamedock.core.Game;
import com.dsh.gamedock.core.TimeText;
import com.dsh.gamedock.core.UpdateEvent;
import com.dsh.gamedock.track.UpdateCenter;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.ui.widget.M3Dialog;
import com.dsh.gamedock.ui.widget.Sheet;

import java.util.List;

/** 更新记录底部面板：旧版本 → 新版本、时间、打开详情。 */
public final class UpdatesSheet {

    private UpdatesSheet() {
    }

    public static void show(Activity activity, Theme theme, Host host) {
        Sheet sheet = new Sheet(activity, theme, "游戏更新");
        LinearLayout content = sheet.content();
        List<UpdateEvent> events = host.repo().recentUpdates(50);
        int pending = host.repo().pendingUpdates();

        if (!events.isEmpty()) {
            LinearLayout head = Ui.row(activity);
            TextView count = Ui.text(activity,
                    pending > 0 ? pending + " 条未读" : "全部已读", 12f,
                    pending > 0 ? theme.success : theme.onSurfaceVariant, Typeface.BOLD);
            head.addView(count, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView clear = Ui.text(activity, "清除记录", 12.5f, theme.error, Typeface.BOLD);
            clear.setGravity(Gravity.END);
            clear.setPadding(Ui.dp(activity, 8), Ui.dp(activity, 6),
                    Ui.dp(activity, 8), Ui.dp(activity, 6));
            clear.setClickable(true);
            clear.setForeground(Ui.circleRipple(theme, theme.error));
            clear.setOnClickListener(v -> new M3Dialog(activity, theme, "清除更新记录？",
                    "只清空更新历史，不影响游戏库、时长与启动记录。", "取消", "清除",
                    theme.error, () -> {
                        for (UpdateEvent e : events) UpdateCenter.cancelNotification(activity, e.pkg);
                        host.repo().clearUpdates();
                        host.reloadLibrary();
                        host.snack("更新记录已清除");
                        sheet.dismiss();
                    }).show());
            if (pending > 0) {
                TextView readAll = Ui.text(activity, "全部标为已读", 12.5f, theme.primary, Typeface.BOLD);
                readAll.setGravity(Gravity.END);
                readAll.setPadding(Ui.dp(activity, 8), Ui.dp(activity, 6),
                        Ui.dp(activity, 8), Ui.dp(activity, 6));
                readAll.setClickable(true);
                readAll.setForeground(Ui.circleRipple(theme, theme.primary));
                readAll.setOnClickListener(v -> {
                    for (UpdateEvent e : events) UpdateCenter.cancelNotification(activity, e.pkg);
                    host.repo().markAllUpdatesSeen();
                    host.reloadLibrary();
                    host.snack("已全部标为已读");
                    sheet.dismiss();
                });
                head.addView(readAll);
            }
            head.addView(clear);
            content.addView(head, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        if (events.isEmpty()) {
            TextView none = Ui.text(activity, "还没有检测到游戏更新\n版本变化后会自动出现在这里",
                    12f, theme.onSurfaceVariant, Typeface.NORMAL);
            none.setGravity(Gravity.CENTER);
            none.setLineSpacing(Ui.dp(activity, 3), 1f);
            none.setPadding(0, Ui.dp(activity, 26), 0, Ui.dp(activity, 26));
            content.addView(none, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            long now = System.currentTimeMillis();
            for (UpdateEvent event : events) {
                content.addView(row(activity, theme, host, sheet, event, now),
                        new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                content.addView(Ui.divider(activity, theme));
            }
        }

        LinearLayout footer = Ui.row(activity);
        footer.setPadding(0, Ui.dp(activity, 12), 0, Ui.dp(activity, 4));
        TextView note = Ui.text(activity,
                "系统包更新会实时检测；商店是否可用更新请打开详情页检查。",
                11f, theme.onSurfaceVariant, Typeface.NORMAL);
        note.setLineSpacing(Ui.dp(activity, 2), 1f);
        footer.addView(note);
        content.addView(footer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        sheet.show();
    }

    private static ViewGroup row(Activity activity, Theme theme, Host host, Sheet sheet,
                                 UpdateEvent event, long now) {
        Game game = event.game;
        String title = game != null ? game.title
                : (event.pkg == null ? "未知应用" : event.pkg);
        LinearLayout row = Ui.row(activity);
        row.setMinimumHeight(Ui.dp(activity, 64));
        row.setPadding(Ui.dp(activity, 2), Ui.dp(activity, 8),
                Ui.dp(activity, 2), Ui.dp(activity, 8));
        row.setClickable(true);
        row.setFocusable(true);
        Ui.setRipple(row, theme, 16);
        row.setOnClickListener(v -> {
            host.repo().markUpdateSeen(event.pkg);
            sheet.dismiss();
            if (game != null) {
                host.openDetail(game);
            } else {
                host.snack("应用已不在游戏库中");
            }
        });

        int size = Ui.dp(activity, 40);
        FrameLayout iconBox = new FrameLayout(activity);
        iconBox.setBackground(Ui.rounded(activity, theme.surfaceContainerLowest,12));
        iconBox.setClipToOutline(true);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(size, size);
        ilp.rightMargin = Ui.dp(activity, 12);
        row.addView(iconBox, ilp);
        android.graphics.Bitmap bitmap = com.dsh.gamedock.util.AppIcons.load(activity,
                game != null ? game.pkg : event.pkg, size);
        if (bitmap != null) {
            ImageView icon = new ImageView(activity);
            icon.setImageBitmap(bitmap);
            icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iconBox.addView(icon, new FrameLayout.LayoutParams(size, size));
        }

        LinearLayout texts = Ui.column(activity);
        TextView name = Ui.text(activity, title, 14f, theme.onSurface, Typeface.BOLD);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(name);
        TextView version = Ui.text(activity, event.versionLine(), 12f,
                theme.primary, Typeface.NORMAL);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = Ui.dp(activity, 2);
        texts.addView(version, vlp);
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout right = Ui.column(activity);
        right.setGravity(Gravity.END);
        TextView time = Ui.text(activity, TimeText.relative(event.ts, now), 11f,
                theme.onSurfaceVariant, Typeface.NORMAL);
        time.setGravity(Gravity.END);
        right.addView(time);
        if (!event.seen) {
            TextView dot = Ui.text(activity, "未读", 9.5f, theme.success, Typeface.BOLD);
            dot.setGravity(Gravity.END);
            right.addView(dot);
        }
        row.addView(right);
        return row;
    }
}
