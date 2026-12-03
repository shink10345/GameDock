package com.dsh.gamedock.ui;

import android.app.Activity;
import android.graphics.Typeface;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.gamedock.core.ProcBridge;
import com.dsh.gamedock.core.ProcInfo;
import com.dsh.gamedock.core.TimeText;
import com.dsh.gamedock.data.Prefs;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.ui.widget.ListRow;
import com.dsh.gamedock.ui.widget.M3Dialog;
import com.dsh.gamedock.ui.widget.SegmentedControl;
import com.dsh.gamedock.ui.widget.Sheet;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 系统进程：展示 LSPosed 模块（或 root 备用通道）读到的全部运行进程。 */
public final class SysProcSheet {

    private static final int MAX_ROWS = 80;

    private SysProcSheet() {
    }

    public static void show(Activity activity, Theme theme) {
        Sheet sheet = new Sheet(activity, theme, "系统进程");
        LinearLayout content = sheet.content();

        boolean rootPath = false;
        try {
            rootPath = com.dsh.gamedock.data.Prefs.get().rootEnhance();
        } catch (Throwable ignored) {
        }
        // 「root 增强」是隐藏功能，未开启时不能在这里点名，否则等于把它写在明面上。
        String noteText = "数据来自 LSPosed 模块 UsagePlus（真实使用时长）内置的进程桥："
                + "在系统框架里读取 /proc 与 AMS，不需要 root。"
                + (rootPath ? "模块未生效时，会走 root 备用通道。" : "");
        TextView note = Ui.text(activity, noteText,
                11f, theme.onSurfaceVariant, Typeface.NORMAL);
        note.setLineSpacing(Ui.dp(activity, 2), 1f);
        note.setPadding(0, 0, 0, Ui.dp(activity, 10));
        content.addView(note);

        LinearLayout card = Ui.column(activity);
        card.setBackground(Ui.card(activity, theme));
        card.setPadding(Ui.dp(activity, 14), Ui.dp(activity, 12),
                Ui.dp(activity, 14), Ui.dp(activity, 12));

        TextView summary = Ui.text(activity, "读取中…", 13f, theme.onSurface, Typeface.BOLD);
        card.addView(summary, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView source = Ui.text(activity, "", 10.5f, theme.onSurfaceVariant, Typeface.NORMAL);
        source.setLineSpacing(Ui.dp(activity, 2), 1f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(activity, 4);
        card.addView(source, slp);
        content.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final int[] filter = {0};
        final Runnable[] renderRef = new Runnable[1];
        SegmentedControl seg = new SegmentedControl(activity, theme,
                new String[]{"系统", "应用", "全部"}, 0, index -> {
                    filter[0] = index;
                    if (renderRef[0] != null) renderRef[0].run();
                });
        LinearLayout.LayoutParams seglp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(activity, 44));
        seglp.topMargin = Ui.dp(activity, 10);
        content.addView(seg, seglp);

        ListRow refresh = new ListRow(activity, theme)
                .icon(Icons.of("refresh"), theme.primary)
                .title("刷新")
                .subtitle("进程表是一次快照；点按重新读取")
                .status("点按", theme.primary);
        content.addView(refresh, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout listBox = Ui.column(activity);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = Ui.dp(activity, 4);
        content.addView(listBox, llp);

        final ProcBridge.Snapshot[] snap = {null};
        final boolean[] loading = {false};
        final String[] lastSig = {""};
        final int[] renderGen = {0};
        final SimpleDateFormat clock = new SimpleDateFormat("HH:mm:ss", Locale.CHINA);

        final Runnable render = () -> {
            listBox.removeAllViews();
            ProcBridge.Snapshot s = snap[0];
            if (s == null) return;
            if (!s.available()) {
                TextView empty = Ui.text(activity, hint(s.error), 11.5f,
                        theme.onSurfaceVariant, Typeface.NORMAL);
                empty.setLineSpacing(Ui.dp(activity, 2), 1f);
                empty.setPadding(Ui.dp(activity, 4), Ui.dp(activity, 10),
                        Ui.dp(activity, 4), Ui.dp(activity, 10));
                listBox.addView(empty);
                return;
            }
            List<ProcInfo> rows = new ArrayList<>();
            for (ProcInfo p : s.list) {
                boolean sys = p.system();
                if (filter[0] == 0 && !sys) continue;
                if (filter[0] == 1 && sys) continue;
                rows.add(p);
            }
            if (rows.isEmpty()) {
                TextView none = Ui.text(activity, "这个筛选下没有进程", 11.5f,
                        theme.onSurfaceVariant, Typeface.NORMAL);
                none.setPadding(Ui.dp(activity, 6), Ui.dp(activity, 12),
                        Ui.dp(activity, 6), Ui.dp(activity, 12));
                listBox.addView(none);
                return;
            }
            // 分帧插入：一次 add 80 行会让主线程掉帧，撞上开场动画就是「卡半页再闪」。
            final int gen = ++renderGen[0];
            final int total = Math.min(rows.size(), MAX_ROWS);
            final int[] next = {0};
            final Runnable step = new Runnable() {
                @Override
                public void run() {
                    if (gen != renderGen[0]) return; // 有更新的渲染，放弃这批
                    int budget = 10;
                    while (budget-- > 0 && next[0] < total) {
                        ProcInfo p = rows.get(next[0]++);
                        listBox.addView(row(activity, theme, s, p), new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT));
                    }
                    if (next[0] < total) {
                        listBox.post(this);
                    } else if (rows.size() > MAX_ROWS) {
                        TextView more = Ui.text(activity,
                                "还有 " + (rows.size() - MAX_ROWS) + " 个进程未显示；切换筛选或刷新查看。",
                                10f, theme.onSurfaceVariant, Typeface.NORMAL);
                        more.setPadding(Ui.dp(activity, 6), Ui.dp(activity, 8),
                                Ui.dp(activity, 6), Ui.dp(activity, 8));
                        listBox.addView(more);
                    }
                }
            };
            listBox.post(step);
        };
        renderRef[0] = render;
        // 开场动画约 280ms；这期间别去改内容，否则动画帧被挤掉就是"卡半页"。

        final Runnable[] reloadRef = new Runnable[1];
        final Runnable reload = () -> {
            if (loading[0]) return;
            loading[0] = true;
            new Thread(() -> {
                ProcBridge.Snapshot s = null;
                try {
                    s = ProcBridge.load(activity);
                } catch (Throwable ignored) {
                }
                final ProcBridge.Snapshot result = s;
                activity.runOnUiThread(() -> {
                    loading[0] = false;
                    if (result == null) return;
                    snap[0] = result;
                    if (result.available()) {
                        summary.setText("共 " + result.list.size() + " 个进程 · 系统 "
                                + result.systemCount + " · 应用 " + result.appCount);
                        summary.setTextColor(theme.onSurface);
                        source.setText("来源 " + result.sourceLabel()
                                + " · 用时 " + result.costMs + "ms · " + clock.format(new Date(result.at)));
                        source.setTextColor(theme.success);
                    } else {
                        summary.setText("系统进程模块未连接");
                        summary.setTextColor(theme.error);
                        source.setText(hint(result.error));
                        source.setTextColor(theme.onSurfaceVariant);
                    }
                    String sig = signature(result);
                    if (!sig.equals(lastSig[0])) {
                        lastSig[0] = sig;
                        render.run();
                    }
                });
            }, "sysproc").start();
        };
        reloadRef[0] = reload;
        refresh.clickable(() -> reloadRef[0].run());

        render.run();
        sheet.show();
        // 开场位移/透明度动画约 280ms。这期间插入 80 行会抢帧（表现为卡半页再跳），
        // 所以等动画结束再开始读取，数据回来时页面已经稳定。
        content.postDelayed(() -> {
            if (content.isAttachedToWindow()) reloadRef[0].run();
        }, com.dsh.gamedock.ui.Motion.duration(280) + 80);
    }

    private static ListRow row(Activity activity, Theme theme, ProcBridge.Snapshot s, ProcInfo p) {
        String subtitle = "pid " + p.pid + " · uid " + p.uid
                + (p.pkg.isEmpty() ? "" : " · " + p.pkg)
                + (p.threads > 0 ? " · " + p.threads + " 线程" : "");
        ListRow row = new ListRow(activity, theme)
                .icon(p.system() ? Icons.of("grid") : Icons.of("apps"),
                        p.system() ? theme.primary : theme.onSurfaceVariant)
                .title(p.name)
                .subtitle(subtitle);
        if (p.memKb > 0) {
            row.status(TimeText.bytes(p.memKb * 1024L),
                    p.system() ? theme.primary : theme.onSurfaceVariant);
        } else {
            row.status(p.stateLabel(), theme.onSurfaceVariant);
        }
        row.clickable(() -> {
            StringBuilder sb = new StringBuilder();
            sb.append("进程名：").append(p.name).append('\n');
            if (!p.pkg.isEmpty()) sb.append("包名：").append(p.pkg).append('\n');
            sb.append("PID：").append(p.pid).append("   UID：").append(p.uid).append('\n');
            if (p.ppid > 0) sb.append("父进程 PID：").append(p.ppid).append('\n');
            if (p.threads > 0) sb.append("线程数：").append(p.threads).append('\n');
            if (p.memKb > 0) {
                sb.append("内存：").append(TimeText.bytes(p.memKb * 1024L))
                        .append(s.source == ProcBridge.SOURCE_MODULE ? "（PSS）" : "（RSS）").append('\n');
            }
            String state = p.stateLabel();
            if (!state.isEmpty()) sb.append("状态：").append(state).append('\n');
            sb.append("来源：").append(s.sourceLabel());
            new M3Dialog(activity, theme, "进程详情", sb.toString(), null, "好", null).show();
        });
        return row;
    }

    private static String signature(ProcBridge.Snapshot s) {
        StringBuilder sb = new StringBuilder();
        if (s == null) return "";
        if (!s.available()) return "off:" + s.error;
        for (ProcInfo p : s.list) sb.append(p.pid).append(',');
        return sb.toString();
    }

    private static String hint(String error) {
        StringBuilder sb = new StringBuilder();
        if (error != null && !error.isEmpty()) sb.append(error).append('\n');
        sb.append("启用方式：LSPosed → 模块 →「真实使用时长」（UsagePlus）→ 作用域勾选「系统框架」，重启系统框架生效。");
        if (!Prefs.get().rootEnhance()) {
            sb.append("\n或者在「关于」页连点「全平台架构」5 次开启 root 增强，用 ps 备用通道先看。");
        }
        return sb.toString();
    }
}
