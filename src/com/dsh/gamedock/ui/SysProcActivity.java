package com.dsh.gamedock.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.dsh.gamedock.core.ProcBridge;
import com.dsh.gamedock.core.ProcInfo;
import com.dsh.gamedock.core.TimeText;
import com.dsh.gamedock.data.Prefs;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.ui.widget.ListRow;
import com.dsh.gamedock.ui.widget.M3Dialog;
import com.dsh.gamedock.ui.widget.SegmentedControl;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 系统进程：独立页面展示 LSPosed 模块（或 root 备用通道）读到的全部运行进程。
 *
 * <p>以前是底部 Sheet，数据回来后内容一次性变高，整页会往上顶一下（"闪一下"）。换成独立页面后，
 * 标题栏固定，列表在下方按帧填充，加载过程不会触发整页位移。</p>
 */
public final class SysProcActivity extends Activity {

    private static final int MAX_ROWS = 80;

    private Theme theme;
    private LinearLayout content;
    private LinearLayout listBox;
    private TextView summary;
    private TextView source;
    private ListRow refreshRow;

    private final int[] filter = {0};
    private ProcBridge.Snapshot snap;
    /** UsagePlus 1.4.0 的进程行为事件（启动/退出/importance 变化）。 */
    private List<com.dsh.gamedock.core.ModuleProcs.Event> events = new ArrayList<>();
    private LinearLayout eventsBox;
    private boolean loading;
    private String lastSig = "";
    private final SimpleDateFormat clock = new SimpleDateFormat("HH:mm:ss", Locale.CHINA);

    public static void open(Context context) {
        Intent intent = new Intent(context, SysProcActivity.class);
        if (!(context instanceof Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        theme = Theme.get(this);
        buildScene();
        // 页面已经完整可见，这里再读数据；读的过程不会改变标题栏布局。
        content.post(this::reload);
    }

    private void buildScene() {
        FrameLayout windowRoot = new FrameLayout(this);
        windowRoot.setBackgroundColor(theme.surface);

        LinearLayout root = Ui.column(this);
        windowRoot.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(windowRoot);
        Ui.edgeToEdge(this, theme);

        FrameLayout topBar = new FrameLayout(this);
        topBar.setBackgroundColor(theme.surface);
        root.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 56)));

        android.view.View back = Ui.iconButton(this, theme, Icons.of("back"), 22, theme.onSurface,
                v -> finish());
        FrameLayout.LayoutParams backLp = new FrameLayout.LayoutParams(
                Ui.dp(this, 44), Ui.dp(this, 44), Gravity.START | Gravity.CENTER_VERTICAL);
        backLp.leftMargin = Ui.dp(this, 8);
        back.setContentDescription("返回");
        topBar.addView(back, backLp);

        TextView title = Ui.text(this, "系统进程", 18f, theme.onSurface, Typeface.BOLD);
        FrameLayout.LayoutParams titleLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.START | Gravity.CENTER_VERTICAL);
        titleLp.leftMargin = Ui.dp(this, 60);
        titleLp.rightMargin = Ui.dp(this, 60);
        topBar.addView(title, titleLp);

        ScrollView scroll = new com.dsh.gamedock.ui.widget.FadingScrollView(this, theme);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        content = Ui.column(this);
        content.setPadding(Ui.dp(this, 20), Ui.dp(this, 4), Ui.dp(this, 20), Ui.dp(this, 28));
        scroll.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Ui.listenInsets(root, (top, bottom) -> {
            topBar.setPadding(0, top, 0, 0);
            topBar.getLayoutParams().height = Ui.dp(this, 56) + top;
            content.setPadding(Ui.dp(this, 20), Ui.dp(this, 4), Ui.dp(this, 20),
                    bottom + Ui.dp(this, 28));
        });

        boolean rootPath = false;
        try {
            rootPath = Prefs.get().rootEnhance();
        } catch (Throwable ignored) {
        }
        TextView note = Ui.text(this,
                "数据来自 LSPosed 模块 UsagePlus（真实使用时长）内置的进程桥：在系统框架里"
                        + "读取 /proc 与 AMS，不需要 root。"
                        + (rootPath ? "模块未生效时，会走 root 备用通道。" : ""),
                11f, theme.onSurfaceVariant, Typeface.NORMAL);
        note.setLineSpacing(Ui.dp(this, 2), 1f);
        note.setPadding(0, 0, 0, Ui.dp(this, 10));
        content.addView(note);

        LinearLayout card = Ui.column(this);
        card.setBackground(Ui.card(this, theme));
        card.setPadding(Ui.dp(this, 14), Ui.dp(this, 12),
                Ui.dp(this, 14), Ui.dp(this, 12));
        // 固定高度：数据回来后不会把下面的内容顶下去，页面不会"跳"。
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 72));
        content.addView(card, cardLp);

        summary = Ui.text(this, "读取中…", 13f, theme.onSurface, Typeface.BOLD);
        card.addView(summary, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        source = Ui.text(this, "", 10.5f, theme.onSurfaceVariant, Typeface.NORMAL);
        source.setLineSpacing(Ui.dp(this, 2), 1f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(this, 4);
        card.addView(source, slp);

        SegmentedControl seg = new SegmentedControl(this, theme,
                new String[]{"系统", "应用", "全部"}, 0, index -> {
                    filter[0] = index;
                    render();
                });
        LinearLayout.LayoutParams seglp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 44));
        seglp.topMargin = Ui.dp(this, 10);
        content.addView(seg, seglp);

        refreshRow = new ListRow(this, theme)
                .icon(Icons.of("refresh"), theme.primary)
                .title("刷新")
                .subtitle("进程表是一次快照；点按重新读取")
                .status("点按", theme.primary);
        refreshRow.clickable(this::reload);
        // 按下时 ListRow 会浮出一整块圆角背景，紧贴上面的分段控件会显得挤；上下各留一点。
        LinearLayout.LayoutParams refreshLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        refreshLp.topMargin = Ui.dp(this, 10);
        refreshLp.bottomMargin = Ui.dp(this, 6);
        content.addView(refreshRow, refreshLp);

        eventsBox = Ui.column(this);
        LinearLayout.LayoutParams evLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        evLp.topMargin = Ui.dp(this, 2);
        content.addView(eventsBox, evLp);

        listBox = Ui.column(this);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = Ui.dp(this, 4);
        content.addView(listBox, llp);
    }

    private void reload() {
        if (loading) return;
        loading = true;
        new Thread(() -> {
            ProcBridge.Snapshot s = null;
            try {
                s = ProcBridge.load(this);
            } catch (Throwable ignored) {
            }
            List<com.dsh.gamedock.core.ModuleProcs.Event> ev;
            try {
                ev = com.dsh.gamedock.core.ModuleProcs.events(this, 8);
            } catch (Throwable t) {
                ev = new ArrayList<>();
            }
            final ProcBridge.Snapshot result = s;
            final List<com.dsh.gamedock.core.ModuleProcs.Event> eventList = ev;
            runOnUiThread(() -> {
                loading = false;
                if (isFinishing() || isDestroyed() || result == null) return;
                snap = result;
                events = eventList == null ? new ArrayList<>() : eventList;
                if (result.available()) {
                    summary.setText("共 " + result.list.size() + " 个进程 · 系统 "
                            + result.systemCount + " · 应用 " + result.appCount);
                    summary.setTextColor(theme.onSurface);
                    source.setText("来源 " + result.sourceLabel() + " · 用时 "
                            + result.costMs + "ms · " + clock.format(new Date(result.at)));
                    source.setTextColor(theme.success);
                } else {
                    summary.setText("系统进程模块未连接");
                    summary.setTextColor(theme.error);
                    source.setText(hint(result.error));
                    source.setTextColor(theme.onSurfaceVariant);
                }
                String sig = signature(result);
                if (!sig.equals(lastSig)) {
                    lastSig = sig;
                    render();
                }
            });
        }, "sysproc").start();
    }

    /** 「最近动态」：模块 1.4.0 的进程启动/退出/状态变化，最多 8 条。 */
    private void renderEvents() {
        if (eventsBox == null) return;
        eventsBox.removeAllViews();
        if (events.isEmpty()) {
            eventsBox.setVisibility(View.GONE);
            return;
        }
        eventsBox.setVisibility(View.VISIBLE);
        TextView head = Ui.text(this, "最近动态 · " + events.size() + " 条",
                10.5f, theme.onSurfaceVariant, Typeface.NORMAL);
        head.setPadding(Ui.dp(this, 4), Ui.dp(this, 6), Ui.dp(this, 4), Ui.dp(this, 2));
        eventsBox.addView(head);

        LinearLayout card = Ui.column(this);
        card.setBackground(Ui.card(this, theme));
        card.setPadding(Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 4));
        eventsBox.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int shown = Math.min(events.size(), 8);
        for (int i = 0; i < shown; i++) {
            card.addView(eventRow(events.get(i)));
        }
    }

    private View eventRow(com.dsh.gamedock.core.ModuleProcs.Event e) {
        LinearLayout row = Ui.row(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 5), 0, Ui.dp(this, 5));

        TextView time = Ui.text(this, clock.format(new Date(e.ts)), 10.5f,
                theme.onSurfaceVariant, Typeface.NORMAL);
        row.addView(time, new LinearLayout.LayoutParams(
                Ui.dp(this, 62), ViewGroup.LayoutParams.WRAP_CONTENT));

        String name = e.pkg.isEmpty() ? e.name : e.pkg;
        TextView label = Ui.text(this, name, 12f, theme.onSurface, Typeface.NORMAL);
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        llp.leftMargin = Ui.dp(this, 6);
        llp.rightMargin = Ui.dp(this, 6);
        row.addView(label, llp);

        int color = theme.onSurfaceVariant;
        if (e.type == com.dsh.gamedock.core.ModuleProcs.Event.TYPE_START) color = theme.primary;
        else if (e.type == com.dsh.gamedock.core.ModuleProcs.Event.TYPE_STATE) color = theme.tertiary;
        TextView kind = Ui.text(this, eventLabel(e), 10.5f, color, Typeface.BOLD);
        kind.setSingleLine(true);
        row.addView(kind);
        return row;
    }

    private static String eventLabel(com.dsh.gamedock.core.ModuleProcs.Event e) {
        if (e.type == com.dsh.gamedock.core.ModuleProcs.Event.TYPE_STATE) {
            return ProcInfo.importanceLabel(e.oldImportance) + " → "
                    + ProcInfo.importanceLabel(e.importance);
        }
        return e.kindLabel();
    }

    /**
     * 重建列表：先在离屏容器里把行都建好，再一次性换上去。
     *
     * <p>之前是 {@code removeAllViews()} 之后逐帧填：切换筛选时列表会先变空、内容高度坍缩，
     * 滚动位置跳一下，看起来就是"闪一下"。离屏构建不会触发测量/布局，换上去时只有一次
     * onMeasure，既没有空白中间态，也不会掉帧。</p>
     */
    private void render() {
        final ProcBridge.Snapshot s = snap;
        if (s == null) return;
        renderEvents();

        LinearLayout box = Ui.column(this);
        if (!s.available()) {
            TextView empty = Ui.text(this, hint(s.error), 11.5f,
                    theme.onSurfaceVariant, Typeface.NORMAL);
            empty.setLineSpacing(Ui.dp(this, 2), 1f);
            empty.setPadding(Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10));
            box.addView(empty);
        } else {
            List<ProcInfo> rows = new ArrayList<>();
            for (ProcInfo p : s.list) {
                boolean sys = p.system();
                if (filter[0] == 0 && !sys) continue;
                if (filter[0] == 1 && sys) continue;
                rows.add(p);
            }
            if (rows.isEmpty()) {
                TextView none = Ui.text(this, "这个筛选下没有进程", 11.5f,
                        theme.onSurfaceVariant, Typeface.NORMAL);
                none.setPadding(Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12));
                box.addView(none);
            } else {
                int shown = Math.min(rows.size(), MAX_ROWS);
                for (int i = 0; i < shown; i++) {
                    box.addView(row(s, rows.get(i)), new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));
                }
                if (rows.size() > MAX_ROWS) {
                    TextView more = Ui.text(this,
                            "还有 " + (rows.size() - MAX_ROWS) + " 个进程未显示；切换筛选或刷新查看。",
                            10f, theme.onSurfaceVariant, Typeface.NORMAL);
                    more.setPadding(Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8));
                    box.addView(more);
                }
            }
        }

        listBox.removeAllViews();
        if (box.getChildCount() > 0) {
            listBox.addView(box, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    private ListRow row(ProcBridge.Snapshot s, ProcInfo p) {
        String subtitle = "pid " + p.pid + " · uid " + p.uid
                + (p.pkg.isEmpty() ? "" : " · " + p.pkg)
                + (p.threads > 0 ? " · " + p.threads + " 线程" : "");
        ListRow row = new ListRow(this, theme)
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
                        .append(p.memIsRss || s.source == ProcBridge.SOURCE_ROOT ? "（RSS）" : "（PSS）")
                        .append('\n');
            }
            if (p.startedAt > 0) {
                sb.append("启动：").append(TimeText.dateTime(p.startedAt))
                        .append("（").append(TimeText.relative(p.startedAt,
                                System.currentTimeMillis())).append("）\n");
            }
            if (p.oomAdj != 0) sb.append("oom_score_adj：").append(p.oomAdj).append('\n');
            String state = p.stateLabel();
            if (!state.isEmpty()) sb.append("状态：").append(state).append('\n');
            sb.append("来源：").append(s.sourceLabel());
            new M3Dialog(this, theme, "进程详情", sb.toString(), null, "好", null).show();
        });
        return row;
    }

    private String signature(ProcBridge.Snapshot s) {
        StringBuilder sb = new StringBuilder();
        if (s == null) return "";
        if (!s.available()) return "off:" + s.error;
        for (ProcInfo p : s.list) sb.append(p.pid).append(',');
        if (!events.isEmpty()) sb.append("|ev").append(events.size())
                .append('@').append(events.get(0).ts);
        return sb.toString();
    }

    private String hint(String error) {
        StringBuilder sb = new StringBuilder();
        if (error != null && !error.isEmpty()) sb.append(error).append('\n');
        sb.append("启用方式：LSPosed → 模块 →「真实使用时长」（UsagePlus）→ 作用域勾选「系统框架」，"
                + "重启系统框架生效。");
        boolean rootPath = false;
        try {
            rootPath = Prefs.get().rootEnhance();
        } catch (Throwable ignored) {
        }
        // 隐藏功能已开启时才提备用通道；未开启时不写出来，免得把开启方式写在明面上。
        if (rootPath) sb.append("\n模块暂不可用时，会先用 root 备用通道读取。");
        return sb.toString();
    }
}
