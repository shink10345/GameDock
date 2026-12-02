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
import com.dsh.gamedock.track.UpdateCenter;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.ui.widget.Sheet;

import java.util.List;

/** “可更新游戏”面板：商店最新版本高于已安装版本。 */
public final class StoreUpdatesSheet {

    private StoreUpdatesSheet() {
    }

    public static void show(Activity activity, Theme theme, Host host) {
        Sheet sheet = new Sheet(activity, theme, "可更新游戏");
        LinearLayout content = sheet.content();
        List<Game> games = host.repo().storeUpdates();
        long now = System.currentTimeMillis();

        if (!games.isEmpty()) {
            LinearLayout head = Ui.row(activity);
            TextView count = Ui.text(activity, games.size() + " 款可更新", 12f,
                    theme.primary, Typeface.BOLD);
            head.addView(count, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView recheck = Ui.text(activity, "重新检查", 12.5f, theme.primary, Typeface.BOLD);
            recheck.setGravity(Gravity.END);
            recheck.setPadding(Ui.dp(activity, 8), Ui.dp(activity, 6),
                    Ui.dp(activity, 8), Ui.dp(activity, 6));
            recheck.setClickable(true);
            recheck.setForeground(Ui.circleRipple(theme, theme.primary));
            recheck.setOnClickListener(v -> {
                sheet.dismiss();
                host.checkUpdates();
            });
            head.addView(recheck);
            content.addView(head, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        if (games.isEmpty()) {
            TextView none = Ui.text(activity,
                    "暂未发现商店新版\n打开应用或点“检查游戏更新”可重新联网检查",
                    12f, theme.onSurfaceVariant, Typeface.NORMAL);
            none.setGravity(Gravity.CENTER);
            none.setLineSpacing(Ui.dp(activity, 3), 1f);
            none.setPadding(0, Ui.dp(activity, 26), 0, Ui.dp(activity, 26));
            content.addView(none, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            for (Game game : games) {
                content.addView(row(activity, theme, host, sheet, game, now),
                        new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                content.addView(Ui.divider(activity, theme));
            }
        }

        TextView note = Ui.text(activity,
                "版本来自应用宝 / Google Play 公开页面；Android 不允许第三方应用静默安装其他应用，"
                        + "点击后会打开商店由你确认更新。",
                11f, theme.onSurfaceVariant, Typeface.NORMAL);
        note.setLineSpacing(Ui.dp(activity, 2), 1f);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = Ui.dp(activity, 12);
        nlp.bottomMargin = Ui.dp(activity, 4);
        content.addView(note, nlp);

        sheet.show();
    }

    private static ViewGroup row(Activity activity, Theme theme, Host host, Sheet sheet,
                                 Game game, long now) {
        LinearLayout row = Ui.row(activity);
        row.setMinimumHeight(Ui.dp(activity, 72));
        row.setPadding(Ui.dp(activity, 2), Ui.dp(activity, 8),
                Ui.dp(activity, 2), Ui.dp(activity, 8));
        row.setClickable(true);
        row.setFocusable(true);
        Ui.setRipple(row, theme, 16);
        row.setOnClickListener(v -> {
            try {
                activity.startActivity(UpdateCenter.storeIntent(activity, game.pkg));
            } catch (Throwable t) {
                host.snack("无法打开商店");
            }
        });

        int size = Ui.dp(activity, 42);
        FrameLayout iconBox = new FrameLayout(activity);
        iconBox.setBackground(Ui.rounded(activity, theme.surfaceContainerLowest,12));
        iconBox.setClipToOutline(true);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(size, size);
        ilp.rightMargin = Ui.dp(activity, 12);
        row.addView(iconBox, ilp);
        android.graphics.Bitmap bitmap = com.dsh.gamedock.util.AppIcons.load(activity, game.pkg, size);
        if (bitmap != null) {
            ImageView icon = new ImageView(activity);
            icon.setImageBitmap(bitmap);
            icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iconBox.addView(icon, new FrameLayout.LayoutParams(size, size));
        }

        LinearLayout texts = Ui.column(activity);
        TextView name = Ui.text(activity, game.title, 14f, theme.onSurface, Typeface.BOLD);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(name);
        TextView versions = Ui.text(activity,
                "当前 " + game.versionName + "  →  商店 " + game.availableVersion,
                12f, theme.primary, Typeface.NORMAL);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = Ui.dp(activity, 2);
        texts.addView(versions, vlp);
        TextView source = Ui.text(activity,
                (game.availableSource.isEmpty() ? "商店" : game.availableSource)
                        + " · " + TimeText.relative(game.availableCheckedAt, now),
                11f, theme.onSurfaceVariant, Typeface.NORMAL);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(activity, 2);
        texts.addView(source, slp);
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout right = Ui.column(activity);
        right.setGravity(Gravity.END);
        TextView action = Ui.text(activity, "更新", 12.5f, theme.primary, Typeface.BOLD);
        action.setPadding(Ui.dp(activity, 10), Ui.dp(activity, 4),
                Ui.dp(activity, 10), Ui.dp(activity, 2));
        right.addView(action);
        TextView ignore = Ui.text(activity, "忽略", 11f, theme.onSurfaceVariant, Typeface.NORMAL);
        ignore.setPadding(Ui.dp(activity, 10), Ui.dp(activity, 2),
                Ui.dp(activity, 10), Ui.dp(activity, 4));
        ignore.setClickable(true);
        ignore.setOnClickListener(v -> {
            host.repo().ignoreAvailableVersion(game.pkg, game.availableVersion);
            host.snack("已忽略 " + game.title + " 的 " + game.availableVersion);
            host.reloadLibrary();
            sheet.dismiss();
        });
        right.addView(ignore);
        row.addView(right);
        return row;
    }
}
