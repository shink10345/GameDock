package com.dsh.gamedock.ui;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.gamedock.core.Game;
import com.dsh.gamedock.core.SteamImport;
import com.dsh.gamedock.data.Db;
import com.dsh.gamedock.data.Prefs;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.ui.widget.M3Button;
import com.dsh.gamedock.ui.widget.Sheet;

import java.util.List;

/**
 * 「PC 数据」面板：Steam 导入入口 + 手动添加 + 清除。
 *
 * <p>Steam 只有聚合总时长，导入后只进「累计」，不进每日趋势。
 * 凭据（SteamID64 / API Key）放在单独的面板里，主面板不出现密码框——
 * 平时增删 PC 记录不需要碰凭据。</p>
 */
public final class SteamSheet {

    private SteamSheet() {
    }

    public static void show(Activity activity, Theme theme, Host host) {
        Sheet sheet = new Sheet(activity, theme, "PC 数据");
        LinearLayout content = sheet.content();

        TextView note = Ui.text(activity,
                "PC 记录只保存「累计时长」。Steam 导入读的是已购游戏与总时长（聚合值），"
                        + "不参与每日趋势；手动添加适合没有 Steam 或个别没入库的游戏。",
                11.5f, theme.onSurfaceVariant, Typeface.NORMAL);
        note.setLineSpacing(Ui.dp(activity, 2), 1f);
        content.addView(note);

        TextView owned = Ui.text(activity, ownedText(activity), 12f, theme.onSurface, Typeface.BOLD);
        LinearLayout.LayoutParams ownedLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ownedLp.topMargin = Ui.dp(activity, 8);
        content.addView(owned, ownedLp);

        TextView status = Ui.text(activity, "", 11.5f, theme.onSurfaceVariant, Typeface.NORMAL);
        status.setLineSpacing(Ui.dp(activity, 2), 1f);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusLp.topMargin = Ui.dp(activity, 8);
        content.addView(status, statusLp);

        M3Button steam = new M3Button(activity, theme, "从 Steam 导入…", 0, M3Button.TONAL);
        LinearLayout.LayoutParams steamLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(activity, 48));
        steamLp.topMargin = Ui.dp(activity, 10);
        content.addView(steam, steamLp);
        steam.setOnClickListener(v -> showSteamLogin(activity, theme, host, status,
                () -> owned.setText(ownedText(activity))));

        // 多平台入口：先把位置和交互留出来，后续接 Epic / GOG / PC 助手不用改布局。
        TextView moreTitle = Ui.text(activity, "更多平台（预留）", 12f,
                theme.primary, Typeface.BOLD);
        LinearLayout.LayoutParams mtlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mtlp.topMargin = Ui.dp(activity, 20);
        mtlp.bottomMargin = Ui.dp(activity, 4);
        content.addView(moreTitle, mtlp);

        String[][] reserved = {
                {"apps", "Epic Games", "登录 Epic 账号后导入游戏库"},
                {"grid", "GOG / 其它 PC 商店", "本地库扫描或账号导入"},
                {"download", "Steam 本地文件", "离线导入 localconfig.vdf"},
                {"timer", "PC 助手（自动记录）", "Windows 端逐局记录，局域网同步"},
        };
        for (String[] item : reserved) {
            com.dsh.gamedock.ui.widget.ListRow row =
                    new com.dsh.gamedock.ui.widget.ListRow(activity, theme)
                            .icon(Icons.of(item[0]), theme.onSurfaceVariant)
                            .title(item[1])
                            .subtitle(item[2])
                            .status("预留", theme.onSurfaceVariant)
                            .clickable(() -> host.snack("「" + item[1] + "」入口已预留，后续版本接入"));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = Ui.dp(activity, 2);
            content.addView(row, rlp);
        }

        // 手动添加：没有 Steam 或个别游戏没入库时兜底。
        TextView manualTitle = Ui.text(activity, "手动添加", 12f, theme.primary, Typeface.BOLD);
        LinearLayout.LayoutParams mtLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mtLp.topMargin = Ui.dp(activity, 20);
        mtLp.bottomMargin = Ui.dp(activity, 6);
        content.addView(manualTitle, mtLp);

        EditText name = field(activity, theme, "游戏名称", "", InputType.TYPE_CLASS_TEXT);
        content.addView(name, lp(activity, 56));
        EditText hours = field(activity, theme, "累计小时（可带小数）", "",
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        content.addView(hours, lp(activity, 56));

        M3Button addBtn = new M3Button(activity, theme, "添加这条记录", 0, M3Button.FILLED);
        LinearLayout.LayoutParams addLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(activity, 48));
        addLp.topMargin = Ui.dp(activity, 10);
        content.addView(addBtn, addLp);
        addBtn.setOnClickListener(v -> {
            String title = name.getText().toString().trim();
            double h;
            try {
                h = Double.parseDouble(hours.getText().toString().trim());
            } catch (Throwable t) {
                status.setText("小时数填一个数字，例如 12.5");
                status.setTextColor(theme.error);
                return;
            }
            if (title.isEmpty() || h <= 0) {
                status.setText("需要游戏名称和大于 0 的小时数");
                status.setTextColor(theme.error);
                return;
            }
            Game g = new Game("pc:manual:" + Integer.toHexString(title.hashCode()));
            g.title = title;
            g.platform = Game.PLATFORM_PC;
            g.sourceDevice = "手动";
            g.channelName = "PC";
            g.channelId = "pc";
            g.externalMs = Math.round(h * 3600_000d);
            g.launchable = false;
            g.installed = true;
            g.durationSource = 1;
            Db.get(activity).upsertExternalGame(g);
            status.setText("已添加「" + title + "」");
            status.setTextColor(theme.success);
            name.setText("");
            hours.setText("");
            host.reloadLibrary();
        });

        M3Button clearManual = new M3Button(activity, theme,
                "清除手动添加的 " + Db.get(activity).countManualPcGames() + " 条", 0, M3Button.TEXT);
        LinearLayout.LayoutParams cmLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(activity, 44));
        cmLp.gravity = Gravity.CENTER_HORIZONTAL;
        cmLp.topMargin = Ui.dp(activity, 4);
        content.addView(clearManual, cmLp);
        clearManual.setOnClickListener(v -> {
            int removed = Db.get(activity).deleteManualPcGames();
            status.setText("已清除 " + removed + " 条手动添加的记录（Steam 导入的不受影响）");
            status.setTextColor(theme.onSurfaceVariant);
            host.reloadLibrary();
            sheet.dismiss();
        });

        M3Button clear = new M3Button(activity, theme, "清除 PC 数据", 0, M3Button.TEXT);
        LinearLayout.LayoutParams clearLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(activity, 44));
        clearLp.gravity = Gravity.CENTER_HORIZONTAL;
        clearLp.topMargin = Ui.dp(activity, 10);
        content.addView(clear, clearLp);
        clear.setOnClickListener(v -> {
            int removed = Db.get(activity).deletePlatform(Game.PLATFORM_PC);
            com.dsh.gamedock.util.SteamCovers.clear(activity);
            status.setText("已清除 " + removed + " 条 PC 记录");
            status.setTextColor(theme.onSurfaceVariant);
            host.reloadLibrary();
        });

        sheet.show();
    }

    /** 面板顶部的汇总文案：款数、总时长、上次导入。 */
    private static String ownedText(Activity activity) {
        long[] have = com.dsh.gamedock.data.LibraryRepository.get(activity).pcSummary();
        long lastImport = Prefs.get().steamLastImport();
        String text = "当前 PC 记录：" + have[0] + " 款 · "
                + com.dsh.gamedock.core.TimeText.compact(have[1]);
        if (lastImport > 0) {
            text += "\n上次导入：" + com.dsh.gamedock.core.TimeText.relative(
                    lastImport, System.currentTimeMillis()) + "（Steam）";
        }
        return text;
    }

    /** 凭据面板：只有这里出现密码框；导入成功后关闭并回填状态。 */
    private static void showSteamLogin(Activity activity, Theme theme, Host host, TextView status,
                                       Runnable onImported) {
        Sheet sheet = new Sheet(activity, theme, "从 Steam 导入");
        LinearLayout content = sheet.content();

        TextView note = Ui.text(activity,
                "两种方式：① 用 Steam 登录自动填 SteamID；② 手动填 SteamID64。"
                        + "读取游戏库都需要一个只读 Web API Key（Steam 网页 → 帮助 → Web API Key），"
                        + "凭据只存本机、不写日志、不导出；个人资料的「游戏详情」需要公开。",
                11.5f, theme.onSurfaceVariant, Typeface.NORMAL);
        note.setLineSpacing(Ui.dp(activity, 2), 1f);
        content.addView(note);

        EditText steamId = field(activity, theme, "SteamID64", Prefs.get().steamId(),
                InputType.TYPE_CLASS_NUMBER);

        TextView loginResult = Ui.text(activity, "", 11f,
                theme.onSurfaceVariant, Typeface.NORMAL);
        loginResult.setLineSpacing(Ui.dp(activity, 2), 1f);
        content.addView(loginResult);

        M3Button steamLogin = new M3Button(activity, theme,
                "用 Steam 登录自动填 SteamID64", 0, M3Button.TONAL);
        LinearLayout.LayoutParams loginLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(activity, 46));
        loginLp.topMargin = Ui.dp(activity, 8);
        content.addView(steamLogin, loginLp);
        steamLogin.setOnClickListener(v -> new com.dsh.gamedock.ui.SteamLoginDialog(
                activity, theme, id -> {
            steamId.setText(id);
            Prefs.get().setSteamId(id);
            loginResult.setText("已登录，SteamID64 已填入；还需要 Web API Key 才能读取游戏库。");
            loginResult.setTextColor(theme.success);
        }).show());

        content.addView(steamId, lp(activity, 56));
        EditText key = field(activity, theme, "Web API Key", Prefs.get().steamKey(),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        content.addView(key, lp(activity, 56));

        TextView result = Ui.text(activity, "", 11.5f, theme.onSurfaceVariant, Typeface.NORMAL);
        result.setLineSpacing(Ui.dp(activity, 2), 1f);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.dp(activity, 8);
        content.addView(result, rlp);

        M3Button importBtn = new M3Button(activity, theme, "开始导入", 0, M3Button.FILLED);
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(activity, 48));
        btnLp.topMargin = Ui.dp(activity, 10);
        content.addView(importBtn, btnLp);
        importBtn.setOnClickListener(v -> {
            String id = steamId.getText().toString().trim();
            String apiKey = key.getText().toString().trim();
            Prefs.get().setSteamId(id);
            Prefs.get().setSteamKey(apiKey);
            importBtn.setEnabled(false);
            result.setTextColor(theme.onSurfaceVariant);
            result.setText("正在从 Steam 读取…");
            new Thread(() -> {
                String message;
                int count = 0;
                try {
                    List<Game> games = SteamImport.fetch(id, apiKey);
                    Db db = Db.get(activity);
                    for (Game g : games) db.upsertExternalGame(g);
                    count = games.size();
                    message = count == 0 ? "Steam 库里没有游戏（检查资料是否公开）"
                            : "已导入 " + count + " 款 Steam 游戏";
                } catch (Throwable t) {
                    message = "导入失败：" + (t.getMessage() == null ? "网络不可用" : t.getMessage());
                }
                final String text = message;
                final int imported = count;
                activity.runOnUiThread(() -> {
                    importBtn.setEnabled(true);
                    result.setText(text);
                    result.setTextColor(imported > 0 ? theme.success : theme.error);
                    if (imported > 0) {
                        Prefs.get().setSteamLastImport(System.currentTimeMillis());
                        status.setText(text);
                        status.setTextColor(theme.success);
                        host.reloadLibrary();
                        onImported.run();
                        sheet.dismiss();
                    }
                });
            }, "steam-import").start();
        });
        sheet.show();
    }

    private static EditText field(Activity activity, Theme theme, String hint, String value, int inputType) {
        EditText input = new EditText(activity);
        input.setBackground(Ui.rounded(activity, theme.surfaceContainerHigh, 14));
        input.setHint(hint);
        input.setHintTextColor(theme.onSurfaceVariant);
        input.setTextColor(theme.onSurface);
        input.setTextSize(13.5f);
        input.setSingleLine(true);
        input.setInputType(inputType);
        input.setPadding(Ui.dp(activity, 14), 0, Ui.dp(activity, 14), 0);
        input.setText(value == null ? "" : value);
        return input;
    }

    private static LinearLayout.LayoutParams lp(Context context, int heightDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, heightDp));
        lp.topMargin = Ui.dp(context, 8);
        return lp;
    }
}
