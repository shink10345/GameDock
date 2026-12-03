package com.dsh.gamedock.ui;

import android.app.Activity;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.gamedock.core.Game;
import com.dsh.gamedock.data.LibraryRepository;
import com.dsh.gamedock.scan.GameScanner;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.ui.widget.ListRow;
import com.dsh.gamedock.ui.widget.Sheet;
import com.dsh.gamedock.util.AppIcons;
import com.dsh.gamedock.util.Pinyin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 手动把未识别的应用加入游戏库。 */
public final class AddGamesSheet {

    private AddGamesSheet() {
    }

    public static void show(Activity activity, Theme theme, Host host) {
        Sheet sheet = new Sheet(activity, theme, "添加游戏");
        LinearLayout content = sheet.content();

        FrameLayout searchBox = new FrameLayout(activity);
        searchBox.setBackground(Ui.rounded(activity, theme.surfaceContainerHigh, 22));
        LinearLayout.LayoutParams boxLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(activity, 46));
        boxLp.bottomMargin = Ui.dp(activity, 10);
        content.addView(searchBox, boxLp);

        ImageView icon = Ui.icon(activity, Icons.of("search"), 19, theme.onSurfaceVariant);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(
                Ui.dp(activity, 19), Ui.dp(activity, 19), Gravity.START | Gravity.CENTER_VERTICAL);
        ilp.leftMargin = Ui.dp(activity, 14);
        searchBox.addView(icon, ilp);

        EditText input = new EditText(activity);
        input.setBackground(null);
        input.setHint("搜索应用、包名或拼音");
        input.setHintTextColor(theme.onSurfaceVariant);
        input.setTextColor(theme.onSurface);
        input.setTextSize(14f);
        input.setSingleLine(true);
        input.setPadding(Ui.dp(activity, 42), 0, Ui.dp(activity, 14), 0);
        input.setHighlightColor(Theme.alpha(theme.primary, 0.24f));
        searchBox.addView(input, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView hint = Ui.text(activity, "正在读取已安装应用…", 12f, theme.onSurfaceVariant, Typeface.NORMAL);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, Ui.dp(activity, 20), 0, Ui.dp(activity, 20));
        content.addView(hint, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout list = Ui.column(activity);
        content.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ExecutorService io = Executors.newSingleThreadExecutor();
        @SuppressWarnings("unchecked")
        final List<GameScanner.AppEntry>[] holder = new List[]{new ArrayList<>()};
        final Map<String, String[]>[] pinyinHolder = new Map[]{new HashMap<String, String[]>()};
        io.execute(() -> {
            try {
                List<GameScanner.AppEntry> apps = new GameScanner(activity).listLaunchableApps();
                Set<String> existing = new HashSet<>();
                for (Game g : host.repo().allGames()) existing.add(g.pkg);
                List<GameScanner.AppEntry> filtered = new ArrayList<>();
                for (GameScanner.AppEntry entry : apps) {
                    if (!existing.contains(entry.pkg)) filtered.add(entry);
                }
                holder[0] = filtered;
                // 拼音转写走 ICU，别放在按键回调里跑：先把索引算好。
                final Map<String, String[]> pinyin = new HashMap<>();
                for (GameScanner.AppEntry entry : filtered) {
                    pinyin.put(entry.pkg, Pinyin.index(entry.label));
                }
                pinyinHolder[0] = pinyin;
                activity.runOnUiThread(() -> {
                    hint.setText(filtered.isEmpty() ? "所有可启动应用都已收录" : "");
                    hint.setVisibility(filtered.isEmpty() ? View.VISIBLE : View.GONE);
                    render(activity, theme, host, sheet, list, filtered, "", pinyin);
                });
            } finally {
                // 读列表抛异常时也要回收线程，避免每开一次面板漏一个线程。
                io.shutdown();
            }
        });

        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                render(activity, theme, host, sheet, list, holder[0],
                        s == null ? "" : s.toString().trim(), pinyinHolder[0]);
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        sheet.show();
    }

    private static void render(Activity activity, Theme theme, Host host, Sheet sheet,
                               LinearLayout list, List<GameScanner.AppEntry> apps, String query,
                               Map<String, String[]> pinyin) {
        list.removeAllViews();
        String q = query.toLowerCase(Locale.ROOT);
        int shown = 0;
        for (GameScanner.AppEntry entry : apps) {
            // 与游戏库搜索一致：支持拼音首字母/全拼，不只按字面匹配。
            if (!q.isEmpty() && !matchesQuery(entry, q, pinyin)) {
                continue;
            }
            if (shown >= 60) break;
            shown++;
            list.addView(row(activity, theme, host, sheet, entry), new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        if (shown == 0 && !apps.isEmpty()) {
            TextView none = Ui.text(activity, "没有匹配的应用", 12f, theme.onSurfaceVariant, Typeface.NORMAL);
            none.setGravity(Gravity.CENTER);
            none.setPadding(0, Ui.dp(activity, 24), 0, Ui.dp(activity, 24));
            list.addView(none);
        }
        if (shown >= 60) {
            TextView more = Ui.text(activity, "仅显示前 60 个，输入关键词继续筛选", 11f,
                    theme.onSurfaceVariant, Typeface.NORMAL);
            more.setGravity(Gravity.CENTER);
            more.setPadding(0, Ui.dp(activity, 10), 0, Ui.dp(activity, 10));
            list.addView(more);
        }
    }

    /** 名称/包名/拼音命中。拼音索引已预计算，这里只做字符串包含。 */
    private static boolean matchesQuery(GameScanner.AppEntry entry, String q,
                                        Map<String, String[]> pinyin) {
        if (entry.label.toLowerCase(Locale.ROOT).contains(q)) return true;
        if (entry.pkg.toLowerCase(Locale.ROOT).contains(q)) return true;
        String[] index = pinyin == null ? null : pinyin.get(entry.pkg);
        if (index == null) return false;
        return index[0].contains(q) || index[1].contains(q);
    }

    private static View row(Activity activity, Theme theme, Host host, Sheet sheet,
                            GameScanner.AppEntry entry) {
        return new ListRow(activity, theme)
                .appIcon(AppIcons.load(activity, entry.pkg, Ui.dp(activity, 38)), entry.label)
                .title(entry.label)
                .subtitle(entry.pkg)
                .trailingIcon(Icons.of("add"), theme.primary, 20)
                .clickable(() -> {
                    LibraryRepository.get(activity).addManual(entry.pkg, entry.label, true);
                    sheet.dismiss();
                    host.reloadLibrary();
                    host.snack("已加入游戏库：" + entry.label);
                });
    }
}
