package com.dsh.gamedock.ui;

import android.app.Activity;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.gamedock.core.Game;
import com.dsh.gamedock.data.LibraryRepository;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.ui.widget.M3Button;
import com.dsh.gamedock.ui.widget.M3Switch;
import com.dsh.gamedock.ui.widget.Sheet;

import java.util.LinkedHashSet;

/** 编辑游戏库元数据：标题、标签、备注、渠道、收藏、置顶。 */
public final class GameEditSheet {

    public interface OnSaved {
        void onSaved();
    }

    private GameEditSheet() {
    }

    /** 没有封面参数时的简单入口（详情页等）。 */
    public static void show(Activity activity, Theme theme, Game game, OnSaved onSaved) {
        show(activity, theme, game, onSaved, null, false, null);
    }

    public static void show(Activity activity, Theme theme, Game game, OnSaved onSaved,
                            Runnable onPickCover, boolean hasCover, Runnable onClearCover) {
        Sheet sheet = new Sheet(activity, theme, "编辑游戏信息");
        LinearLayout content = sheet.content();

        TextView hint = Ui.text(activity,
                "标题与渠道保存后会被标记为用户覆盖，后续扫描不会自动改回。",
                11f, theme.onSurfaceVariant, Typeface.NORMAL);
        hint.setLineSpacing(Ui.dp(activity, 2), 1f);
        content.addView(hint);

        EditText title = field(activity, theme, "标题", game.title, false);
        content.addView(label(activity, theme, "标题"), top(activity, 12));
        content.addView(title, inputLp(activity));

        EditText channel = field(activity, theme, "渠道，例如 B服 / TapTap / 官服",
                game.channelName, false);
        content.addView(label(activity, theme, "渠道"), top(activity, 12));
        content.addView(channel, inputLp(activity));

        EditText tags = field(activity, theme, "用逗号分隔，例如 二次元, 常玩, 待通关",
                game.tags, false);
        content.addView(label(activity, theme, "标签"), top(activity, 12));
        content.addView(tags, inputLp(activity));

        EditText note = field(activity, theme, "账号、区服、通关目标等备注",
                game.note, true);
        note.setMinLines(2);
        note.setGravity(Gravity.TOP | Gravity.START);
        content.addView(label(activity, theme, "备注"), top(activity, 12));
        content.addView(note, inputLp(activity));

        M3Switch favorite = new M3Switch(activity, theme, game.favorite);
        content.addView(toggleRow(activity, theme, "收藏", "显示在“收藏”筛选中", favorite),
                top(activity, 14));
        M3Switch pinned = new M3Switch(activity, theme, game.pinned);
        content.addView(toggleRow(activity, theme, "置顶", "始终排在游戏库最前", pinned),
                top(activity, 8));

        // 封面也属于"编辑游戏信息"：手动指定或恢复自动。
        com.dsh.gamedock.ui.widget.ListRow coverRow =
                new com.dsh.gamedock.ui.widget.ListRow(activity, theme)
                        .title("指定封面")
                        .subtitle(hasCover ? "当前使用手动指定的封面" : "当前使用自动选取的封面")
                        .chevron()
                        .clickable(() -> {
                            sheet.dismiss();
                            if (onPickCover != null) onPickCover.run();
                        });
        content.addView(coverRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (hasCover) {
            com.dsh.gamedock.ui.widget.ListRow clearRow =
                    new com.dsh.gamedock.ui.widget.ListRow(activity, theme)
                            .title("清除指定封面")
                            .subtitle("恢复自动选取的封面")
                            .clickable(() -> {
                                sheet.dismiss();
                                if (onClearCover != null) onClearCover.run();
                            });
            content.addView(clearRow, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        M3Button save = new M3Button(activity, theme, "保存", Icons.of("check"), M3Button.FILLED);
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(activity, 52));
        saveLp.topMargin = Ui.dp(activity, 20);
        content.addView(save, saveLp);

        save.setOnClickListener(v -> {
            String newTitle = title.getText().toString().trim();
            if (newTitle.isEmpty()) newTitle = game.title;
            String newChannel = channel.getText().toString().trim();
            if (newChannel.isEmpty()) newChannel = game.channelName;
            String cleanTags = normalizeTags(tags.getText().toString());
            String cleanNote = note.getText().toString().trim();

            boolean titleOverride = game.titleOverride || !newTitle.equals(game.title);
            boolean channelOverride = game.channelOverride || !newChannel.equals(game.channelName);
            LibraryRepository.get(activity).updateMeta(game.pkg, newTitle, cleanTags, cleanNote,
                    newChannel, favorite.isChecked(), pinned.isChecked(),
                    titleOverride, channelOverride);
            sheet.dismiss();
            if (onSaved != null) onSaved.onSaved();
        });

        sheet.show();
    }

    private static String normalizeTags(String raw) {
        if (raw == null) return "";
        LinkedHashSet<String> set = new LinkedHashSet<>();
        for (String part : raw.split("[,，;；]")) {
            String t = part.trim();
            if (!t.isEmpty()) set.add(t);
        }
        return String.join(", ", set);
    }

    private static TextView label(Activity activity, Theme theme, String text) {
        return Ui.text(activity, text, 12f, theme.primary, Typeface.BOLD);
    }

    private static EditText field(Activity activity, Theme theme, String hint,
                                  String value, boolean multiline) {
        EditText input = new EditText(activity);
        input.setBackground(Ui.rounded(activity, theme.surfaceContainerHigh,12));
        input.setHint(hint);
        input.setHintTextColor(theme.onSurfaceVariant);
        input.setTextColor(theme.onSurface);
        input.setTextSize(14f);
        input.setText(value == null ? "" : value);
        input.setSingleLine(!multiline);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | (multiline ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
        // 多行框给两行起步高度，否则空内容时和单行框一样高，用户看不出能换行。
        input.setMinLines(multiline ? 2 : 1);
        input.setGravity(multiline ? (Gravity.TOP | Gravity.START) : Gravity.CENTER_VERTICAL);
        input.setPadding(Ui.dp(activity, 14), Ui.dp(activity, 11),
                Ui.dp(activity, 14), Ui.dp(activity, 11));
        return input;
    }

    private static LinearLayout.LayoutParams inputLp(Activity activity) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(activity, 6);
        return lp;
    }

    private static LinearLayout.LayoutParams top(Activity activity, int dp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(activity, dp);
        return lp;
    }

    private static LinearLayout toggleRow(Activity activity, Theme theme, String title,
                                          String subtitle, M3Switch toggle) {
        LinearLayout row = Ui.row(activity);
        row.setBackground(Ui.rounded(activity, theme.surfaceContainerHigh,12));
        row.setPadding(Ui.dp(activity, 14), Ui.dp(activity, 8),
                Ui.dp(activity, 10), Ui.dp(activity, 8));
        LinearLayout texts = Ui.column(activity);
        texts.addView(Ui.text(activity, title, 13.5f, theme.onSurface, Typeface.BOLD));
        texts.addView(Ui.text(activity, subtitle, 11f, theme.onSurfaceVariant, Typeface.NORMAL));
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(toggle);
        row.setClickable(true);
        row.setOnClickListener(v -> toggle.setChecked(!toggle.isChecked(), true));
        toggle.setOnCheckedChange(checked -> {
            // 状态由开关自身维护；保存时读取。
        });
        return row;
    }
}
