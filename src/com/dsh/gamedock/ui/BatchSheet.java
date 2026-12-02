package com.dsh.gamedock.ui;

import android.app.Activity;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.gamedock.core.Game;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.ui.widget.M3Button;
import com.dsh.gamedock.ui.widget.M3Dialog;
import com.dsh.gamedock.ui.widget.Sheet;

import java.util.LinkedHashSet;
import java.util.List;

/** 批量管理：选择多款游戏后统一收藏、加标签或移出库。 */
public final class BatchSheet {

    private BatchSheet() {
    }

    public static void show(Activity activity, Theme theme, Host host) {
        Sheet sheet = new Sheet(activity, theme, "批量管理");
        LinearLayout content = sheet.content();
        List<Game> games = host.repo().visibleGames(0);
        LinkedHashSet<String> selected = new LinkedHashSet<>();

        LinearLayout list = Ui.column(activity);
        content.addView(list);

        LinearLayout head = Ui.row(activity);
        TextView count = Ui.text(activity, "已选 0 款", 12f, theme.primary, Typeface.BOLD);
        head.addView(count, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView all = Ui.text(activity, "全选", 12f, theme.primary, Typeface.BOLD);
        all.setPadding(Ui.dp(activity, 8), Ui.dp(activity, 6), Ui.dp(activity, 8), Ui.dp(activity, 6));
        all.setClickable(true);
        all.setOnClickListener(v -> {
            if (selected.size() == games.size()) selected.clear();
            else for (Game g : games) selected.add(g.pkg);
            renderRows(activity, theme, list, games, selected, count);
        });
        head.addView(all);
        LinearLayout.LayoutParams headLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        headLp.bottomMargin = Ui.dp(activity, 6);
        content.addView(head, headLp);

        renderRows(activity, theme, list, games, selected, count);

        EditText tagInput = new EditText(activity);
        tagInput.setBackground(Ui.rounded(activity, theme.surfaceContainerHigh,12));
        tagInput.setHint("批量标签，用逗号分隔");
        tagInput.setHintTextColor(theme.onSurfaceVariant);
        tagInput.setTextColor(theme.onSurface);
        tagInput.setTextSize(13.5f);
        tagInput.setSingleLine(true);
        tagInput.setInputType(InputType.TYPE_CLASS_TEXT);
        tagInput.setPadding(Ui.dp(activity, 12), Ui.dp(activity, 8),
                Ui.dp(activity, 12), Ui.dp(activity, 8));
        LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(activity, 42));
        tagLp.topMargin = Ui.dp(activity, 10);
        content.addView(tagInput, tagLp);

        LinearLayout actions = Ui.row(activity);
        M3Button favorite = new M3Button(activity, theme, "收藏", Icons.of("star"), M3Button.TONAL);
        favorite.setOnClickListener(v -> {
            if (selected.isEmpty()) {
                host.snack("先选择游戏");
                return;
            }
            host.repo().setFavoriteBatch(selected, true);
            host.reloadLibrary();
            host.snack("已收藏 " + selected.size() + " 款游戏");
            sheet.dismiss();
        });
        M3Button tag = new M3Button(activity, theme, "加标签", Icons.of("edit"), M3Button.TONAL);
        tag.setOnClickListener(v -> {
            if (selected.isEmpty()) {
                host.snack("先选择游戏");
                return;
            }
            String tags = tagInput.getText().toString().trim();
            if (tags.isEmpty()) {
                host.snack("请输入标签");
                tagInput.requestFocus();
                return;
            }
            host.repo().addTagsBatch(selected, tags);
            host.reloadLibrary();
            host.snack("已为 " + selected.size() + " 款游戏添加标签");
            sheet.dismiss();
        });
        M3Button hide = new M3Button(activity, theme, "移出库", Icons.of("hide"), M3Button.TEXT);
        hide.label().setTextColor(theme.error);
        hide.setOnClickListener(v -> {
            if (selected.isEmpty()) {
                host.snack("先选择游戏");
                return;
            }
            new M3Dialog(activity, theme, "移出 " + selected.size() + " 款游戏？",
                    "只隐藏，不卸载游戏；可在设置的“已隐藏的游戏”中恢复。",
                    "取消", "移出", theme.error, () -> {
                host.repo().hideBatch(selected);
                host.reloadLibrary();
                host.snack("已移出 " + selected.size() + " 款游戏");
                sheet.dismiss();
            }).show();
        });
        compact(favorite, activity, theme);
        compact(tag, activity, theme);
        compact(hide, activity, theme);
        hide.label().setTextColor(theme.error);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                0, Ui.dp(activity, 48), 1f);
        flp.rightMargin = Ui.dp(activity, 8);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, Ui.dp(activity, 48), 1f);
        tlp.rightMargin = Ui.dp(activity, 8);
        actions.addView(favorite, flp);
        actions.addView(tag, tlp);
        actions.addView(hide, new LinearLayout.LayoutParams(0, Ui.dp(activity, 48), 1f));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = Ui.dp(activity, 6);
        content.addView(actions, alp);

        sheet.show();
    }

    private static void compact(M3Button button, Activity activity, Theme theme) {
        button.setMinimumHeight(Ui.dp(activity, 48));
        button.setPadding(Ui.dp(activity, 10), 0, Ui.dp(activity, 10), 0);
        button.label().setTextSize(14f);
    }

    private static void renderRows(Activity activity, Theme theme, LinearLayout list,
                                   List<Game> games, LinkedHashSet<String> selected,
                                   TextView count) {
        list.removeAllViews();
        count.setText("已选 " + selected.size() + " 款");
        for (Game game : games) {
            boolean on = selected.contains(game.pkg);
            LinearLayout row = Ui.row(activity);
            row.setMinimumHeight(Ui.dp(activity, 48));
            row.setPadding(Ui.dp(activity, 8), Ui.dp(activity, 4),
                    Ui.dp(activity, 8), Ui.dp(activity, 4));
            row.setBackground(Ui.rounded(activity,
                    on ? Theme.alpha(theme.secondaryContainer, 0.55f)
                            : theme.surfaceContainerHigh, Ui.RADIUS_CARD));
            row.setClickable(true);
            row.setFocusable(true);
            Ui.setRipple(row, theme, Ui.RADIUS_CARD);

            FrameLayout check = new FrameLayout(activity);
            check.setBackground(on
                    ? Ui.rounded(activity, theme.primary, 12)
                    : Ui.roundedStroke(activity, 0x00000000, 12, theme.outline, 1.2f));
            int size = Ui.dp(activity, 22);
            if (on) {
                ImageView icon = new ImageView(activity);
                icon.setImageResource(Icons.of("check"));
                icon.setColorFilter(theme.onPrimary);
                int inner = Ui.dp(activity, 14);
                check.addView(icon, new FrameLayout.LayoutParams(inner, inner, Gravity.CENTER));
            }
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(size, size);
            clp.rightMargin = Ui.dp(activity, 10);
            row.addView(check, clp);

            LinearLayout texts = Ui.column(activity);
            texts.addView(Ui.text(activity, game.title, 13f, theme.onSurface, Typeface.BOLD));
            StringBuilder sub = new StringBuilder();
            if (!game.channelName.isEmpty()) sub.append(game.channelName);
            if (!game.tags.isEmpty()) {
                if (sub.length() > 0) sub.append(" · ");
                sub.append(game.tags);
            }
            if (sub.length() > 0) {
                texts.addView(Ui.text(activity, sub.toString(), 11f,
                        theme.onSurfaceVariant, Typeface.NORMAL));
            }
            row.addView(texts, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.setOnClickListener(v -> {
                if (selected.contains(game.pkg)) selected.remove(game.pkg);
                else selected.add(game.pkg);
                renderRows(activity, theme, list, games, selected, count);
            });
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (list.getChildCount() > 0) rowLp.topMargin = Ui.dp(activity, 6);
            list.addView(row, rowLp);
        }
    }
}
