package com.dsh.gamedock.ui;

import android.app.Activity;
import android.graphics.Typeface;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.gamedock.core.Game;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.ui.widget.Sheet;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;

/** 标签合集筛选：从游戏库中收集标签，选中后只显示该标签下的游戏。 */
public final class TagFilterSheet {

    public interface OnTag {
        void onTag(String tag);
    }

    private TagFilterSheet() {
    }

    public static void show(Activity activity, Theme theme, List<Game> games,
                            String selected, OnTag onTag) {
        Sheet sheet = new Sheet(activity, theme, "按标签筛选");
        LinearLayout content = sheet.content();

        LinkedHashSet<String> set = new LinkedHashSet<>();
        for (Game game : games) {
            if (game.tags == null) continue;
            for (String part : game.tags.split("[,，;；]")) {
                String tag = part.trim();
                if (!tag.isEmpty()) set.add(tag);
            }
        }
        List<String> tags = new ArrayList<>(set);
        Collections.sort(tags, String.CASE_INSENSITIVE_ORDER);

        sheet.addAction(selected == null || selected.isEmpty() ? Icons.of("check") : 0,
                "全部标签", tags.isEmpty() ? "还没有标签" : tags.size() + " 个标签", () -> onTag.onTag(""));

        if (tags.isEmpty()) {
            TextView none = Ui.text(activity,
                    "长按游戏卡片 → 编辑信息，给游戏添加标签后即可在这里筛选。",
                    12f, theme.onSurfaceVariant, Typeface.NORMAL);
            none.setLineSpacing(Ui.dp(activity, 2), 1f);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = Ui.dp(activity, 10);
            content.addView(none, nlp);
        } else {
            for (String tag : tags) {
                int count = 0;
                for (Game game : games) {
                    if (game.tags == null) continue;
                    for (String part : game.tags.split("[,，;；]")) {
                        if (part.trim().equals(tag)) {
                            count++;
                            break;
                        }
                    }
                }
                int icon = tag.equals(selected) ? Icons.of("check") : 0;
                sheet.addAction(icon, tag, count + " 款游戏", () -> onTag.onTag(tag));
            }
        }
        sheet.show();
    }
}
