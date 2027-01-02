package com.dsh.gamedock.ui.page;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.dsh.gamedock.core.GameStat;
import com.dsh.gamedock.core.StatRange;
import com.dsh.gamedock.core.Stats;
import com.dsh.gamedock.core.TimeText;
import com.dsh.gamedock.ui.Host;
import com.dsh.gamedock.ui.Icons;
import com.dsh.gamedock.ui.Motion;
import com.dsh.gamedock.ui.Ui;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.ui.widget.BarChart;
import com.dsh.gamedock.ui.widget.HeatmapChart;
import com.dsh.gamedock.ui.widget.HourBars;
import com.dsh.gamedock.ui.widget.M3Button;
import com.dsh.gamedock.ui.widget.SegmentedControl;
import com.dsh.gamedock.ui.widget.StatRow;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 统计页：一周 / 一个月 / 半年 / 一年，列表 + 分布图。 */
public final class StatsPage extends FrameLayout {

    private final Host host;
    private final Theme theme;
    private final ScrollView scroll;
    private final LinearLayout content;
    private final SegmentedControl segmented;
    private final TextView totalText;
    private TextView launchText;
    private TextView averageText;
    private final TextView topText;
    private final TextView realUsageBadge;
    private final TextView chartCaption;
    private final TextView bucketText;
    private final TextView listCount;
    private final TextView footer;
    private final BarChart chart;
    private final HeatmapChart heatmapChart;
    private final android.widget.HorizontalScrollView heatmapScroll;
    private final LinearLayout heatLegend;
    private final TextView monthToggle;
    private boolean monthlyMode;
    private boolean monthlyLoaded;
    private String lastCaption = "";
    private final LinearLayout listContainer;
    private final LinearLayout chartCard;
    private final LinearLayout listCard;
    private final LinearLayout insightCard;
    private final TextView streakText;
    private final TextView longestText;
    private final TextView sessionsText;
    private final LinearLayout compareBlock;
    private final com.dsh.gamedock.ui.widget.CompareBar thisBar;
    private final com.dsh.gamedock.ui.widget.CompareBar lastBar;
    private final TextView thisValue;
    private final TextView lastValue;
    private final TextView hourText;
    private final TextView hourLabelView;
    private TextView trendHourPct;
    private long[] lastHourBuckets = new long[24];
    private long lastHourTotal;
    private int lastBestHour;
    private LinearLayout lengthBar;
    private final TextView[] lengthLegend = new TextView[3];
    private final HourBars hourBars;
    private final View emptyState;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final ExecutorService realExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "stats-real-usage");
        t.setDaemon(true);
        return t;
    });

    private StatRange range = StatRange.WEEK;
    private int loadToken;
    private int realLoadToken;
    /** 统计查询缓存：切页/返回时 30 秒内复用，避免每次全量查询。 */
    private static final long CACHE_MS = 30_000L;
    private Stats cached;
    private Stats currentStats;
    private long cachedAt;
    private StatRange cachedRange;
    private com.dsh.gamedock.core.RealUsage.QueryResult lastRealResult;
    private long lastRealSumMs = -1L;
    private StatRange lastRealRange;
    private boolean realLoading;
    private final java.util.List<RealRow> lastRealRows = new java.util.ArrayList<>();
    /** 列表签名：数据没变就不重建行。 */
    private String listSignature = "";
    /** 上一次「游戏排行」的顺序（pkg → 序号），用于切换排序时的位移动画。 */
    private final java.util.Map<String, Integer> lastOrder = new java.util.HashMap<>();
    private final java.util.HashMap<String, StatRow> rowCache = new java.util.HashMap<>();
    private final java.util.Map<String, Integer> flipBefore = new java.util.HashMap<>();
    private final java.util.Map<String, Integer> flipAfter = new java.util.HashMap<>();
    private android.animation.ValueAnimator totalAnimator;
    private final LinearLayout header;
    private com.dsh.gamedock.ui.theme.LiquidGlass.GlassHeaderDock glassHeaderDock;
    private int topInset;
    private int bottomInset;

    public StatsPage(Context context, Host host) {
        super(context);
        this.host = host;
        this.theme = host.theme();
        setBackgroundColor(theme.liquidGlass ? android.graphics.Color.TRANSPARENT : theme.surface);

        header = Ui.column(context);
        if (!theme.liquidGlass) header.setBackgroundColor(theme.surface);
        header.setPadding(Ui.dp(context, theme.liquidGlass ? 16 : 20),
                Ui.dp(context, 12),
                Ui.dp(context, theme.liquidGlass ? 14 : 20),
                Ui.dp(context, theme.liquidGlass ? 12 : 10));
        TextView title = Ui.text(context, "统计",
                com.dsh.gamedock.ui.M3E.HEADLINE_LARGE, theme.onSurface, Typeface.BOLD);
        LinearLayout titleRow = Ui.row(context);
        LinearLayout titleBlock = Ui.column(context);
        titleBlock.addView(title);
        TextView subtitle = Ui.text(context, "亮屏且游戏在前台时计时 · 含小窗与分屏", 12f,
                theme.onSurfaceVariant, Typeface.NORMAL);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(context, 3);
        titleBlock.addView(subtitle, slp);
        titleRow.addView(titleBlock, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        View reportBtn = Ui.iconButton(context, theme, Icons.of("calendar"), 22,
                theme.onSurfaceVariant, v -> host.openReport());
        reportBtn.setContentDescription("月度/年度报告");
        titleRow.addView(reportBtn);
        View record = Ui.iconButton(context, theme, Icons.of("timer"), 22,
                theme.onSurfaceVariant, v -> host.openRecordSettings());
        record.setContentDescription("记录设置");
        LinearLayout.LayoutParams recLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (theme.liquidGlass) recLp.leftMargin = Ui.dp(context, 6);
        titleRow.addView(record, recLp);
        header.addView(titleRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        segmented = new SegmentedControl(context, theme,
                new String[]{"一周", "一个月", "半年", "一年"}, 0, index -> {
                    range = StatRange.values()[index];
                    load(true);
                });
        LinearLayout.LayoutParams segLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 44));
        segLp.topMargin = Ui.dp(context, theme.liquidGlass ? 10 : 14);
        header.addView(segmented, segLp);

        scroll = new ScrollView(context);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);

        content = Ui.column(context);
        content.setPadding(Ui.dp(context, 16), Ui.dp(context, 4), Ui.dp(context, 16), Ui.dp(context, 28));
        scroll.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (theme.liquidGlass) {
            addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            glassHeaderDock = new com.dsh.gamedock.ui.theme.LiquidGlass.GlassHeaderDock(
                    context, theme, Ui.RADIUS_SECTION);
            glassHeaderDock.addView(header, new LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            glassHeaderDock.attachBackdrop(scroll);
            LayoutParams dockLp = new LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP);
            dockLp.leftMargin = Ui.dp(context, 12);
            dockLp.rightMargin = Ui.dp(context, 12);
            dockLp.topMargin = Ui.dp(context, 6);
            addView(glassHeaderDock, dockLp);
            glassHeaderDock.addOnLayoutChangeListener(
                    (v, l, t, r, b, ol, ot, or, ob) -> syncGlassContentPadding());
        } else {
            LinearLayout root = Ui.column(context);
            addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            root.addView(header, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            root.addView(scroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }

        // 总计卡片置顶：首屏第一眼直接看到核心游玩时长，报告入口紧随其后。
        LinearLayout summary = Ui.column(context);
        if (theme.liquidGlass) {
            summary.setBackground(com.dsh.gamedock.ui.theme.LiquidGlass.auraCardDrawable(
                    context, theme, Ui.RADIUS_SECTION, theme.primary, 0.88f, 0.16f));
            com.dsh.gamedock.ui.theme.LiquidGlass.applyCardElevation(summary, theme, Ui.RADIUS_SECTION);
        } else {
            summary.setBackground(Ui.card(context, theme));
        }
        summary.setPadding(Ui.dp(context, 20), Ui.dp(context, 20), Ui.dp(context, 20), Ui.dp(context, 18));
        TextView label = Ui.text(context, "总游玩时长",
                com.dsh.gamedock.ui.M3E.LABEL_MEDIUM, theme.onSurfaceVariant, Typeface.NORMAL);
        summary.addView(label);
        totalText = Ui.text(context, "—", com.dsh.gamedock.ui.M3E.DISPLAY_SMALL,
                theme.onSurface, Typeface.BOLD);
        // 累计过百小时后 36sp 会顶到卡片边缘：宽度撑满 + 自动缩字号，最少 22sp。
        totalText.setSingleLine(true);
        totalText.setAutoSizeTextTypeUniformWithConfiguration(
                22, (int) com.dsh.gamedock.ui.M3E.DISPLAY_SMALL, 1,
                android.util.TypedValue.COMPLEX_UNIT_SP);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(context, 2);
        summary.addView(totalText, tlp);

        LinearLayout miniRow = Ui.row(context);
        LinearLayout.LayoutParams mrlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mrlp.topMargin = Ui.dp(context, 14);
        // 分隔线把"大数字"和"次要指标"分成两层，符合 M3E 的信息层级。
        View divider = Ui.divider(context, theme);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(context, 0.5f)));
        dlp.topMargin = Ui.dp(context, 14);
        summary.addView(divider, dlp);
        mrlp.topMargin = Ui.dp(context, 12);
        summary.addView(miniRow, mrlp);

        LinearLayout launchCol = miniCol(context, "启动次数");
        launchText = (TextView) launchCol.getChildAt(1);
        miniRow.addView(launchCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        View colDivider = new View(context);
        colDivider.setBackgroundColor(Theme.alpha(theme.outlineVariant, theme.liquidGlass ? 0.28f : 0.6f));
        LinearLayout.LayoutParams cdlp = new LinearLayout.LayoutParams(
                Math.max(1, Ui.dp(context, 0.5f)), Ui.dp(context, 30));
        cdlp.leftMargin = Ui.dp(context, 6);
        cdlp.rightMargin = Ui.dp(context, 10);
        cdlp.gravity = Gravity.CENTER_VERTICAL;
        miniRow.addView(colDivider, cdlp);
        LinearLayout avgCol = miniCol(context, "活跃日均");
        averageText = (TextView) avgCol.getChildAt(1);
        miniRow.addView(avgCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        topText = Ui.text(context, "", com.dsh.gamedock.ui.M3E.LABEL_MEDIUM,
                theme.liquidGlass ? theme.primary : theme.onSecondaryContainer, Typeface.BOLD);
        topText.setBackground(theme.liquidGlass
                ? com.dsh.gamedock.ui.theme.LiquidGlass.pillDrawable(
                        context, theme, com.dsh.gamedock.ui.M3E.SHAPE_FULL)
                : Ui.rounded(context, Theme.alpha(theme.secondaryContainer, 0.7f),
                        com.dsh.gamedock.ui.M3E.SHAPE_FULL));
        topText.setPadding(Ui.dp(context, 12), Ui.dp(context, 6),
                Ui.dp(context, 12), Ui.dp(context, 6));
        LinearLayout.LayoutParams topLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        topLp.topMargin = Ui.dp(context, 14);
        summary.addView(topText, topLp);

        realUsageBadge = Ui.text(context, "", com.dsh.gamedock.ui.M3E.LABEL_SMALL,
                theme.onSurfaceVariant, Typeface.NORMAL);
        realUsageBadge.setBackground(Ui.rounded(context,
                Theme.alpha(theme.surfaceContainerHighest, theme.dark ? 0.65f : 0.85f),
                com.dsh.gamedock.ui.M3E.SHAPE_S));
        realUsageBadge.setPadding(Ui.dp(context, 10), Ui.dp(context, 6),
                Ui.dp(context, 10), Ui.dp(context, 6));
        realUsageBadge.setClickable(true);
        realUsageBadge.setFocusable(true);
        Ui.setRipple(realUsageBadge, theme, com.dsh.gamedock.ui.M3E.SHAPE_S);
        Ui.pressScale(realUsageBadge);
        realUsageBadge.setOnClickListener(v -> onRealUsageBadgeTap());
        realUsageBadge.setVisibility(View.GONE);
        LinearLayout.LayoutParams realLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        realLp.topMargin = Ui.dp(context, 10);
        summary.addView(realUsageBadge, realLp);

        content.addView(summary, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 报告入口
        LinearLayout reportCard = Ui.row(context);
        reportCard.setGravity(Gravity.CENTER_VERTICAL);
        Ui.applyCard(reportCard, theme);
        reportCard.setPadding(Ui.dp(context, 16), Ui.dp(context, 14),
                Ui.dp(context, 16), Ui.dp(context, 14));
        reportCard.setClickable(true);
        reportCard.setFocusable(true);
        reportCard.setContentDescription("打开报告");
        Ui.setRipple(reportCard, theme, Ui.RADIUS_SECTION);
        Ui.pressScale(reportCard);
        if (theme.liquidGlass) {
            int tileSz = Ui.dp(context, 34);
            FrameLayout iconTile = new FrameLayout(context);
            iconTile.setBackground(com.dsh.gamedock.ui.theme.LiquidGlass.iconTileDrawable(
                    context, theme, theme.primary));
            iconTile.addView(Ui.icon(context, Icons.of("calendar"), 18, theme.primary),
                    new FrameLayout.LayoutParams(Ui.dp(context, 18), Ui.dp(context, 18), Gravity.CENTER));
            reportCard.addView(iconTile, new LinearLayout.LayoutParams(tileSz, tileSz));
        } else {
            reportCard.addView(Ui.icon(context, Icons.of("calendar"), 22, theme.primary));
        }
        LinearLayout reportTexts = Ui.column(context);
        reportTexts.setPadding(Ui.dp(context, 12), 0, 0, 0);
        reportTexts.addView(Ui.text(context, "报告", com.dsh.gamedock.ui.M3E.TITLE_MEDIUM, theme.onSurface, Typeface.BOLD));
        reportTexts.addView(Ui.text(context, "月度/年度总结，可分享长图",
                11f, theme.onSurfaceVariant, Typeface.NORMAL));
        reportCard.addView(reportTexts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        reportCard.addView(Ui.icon(context, Icons.of("chevron"), 18,
                theme.liquidGlass ? Theme.alpha(theme.onSurfaceVariant, 0.55f) : theme.onSurfaceVariant));
        reportCard.setOnClickListener(v -> host.openReport());
        LinearLayout.LayoutParams reportLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        reportLp.topMargin = Ui.dp(context, 12);
        content.addView(reportCard, reportLp);

        // 洞察卡片
        insightCard = Ui.column(context);
        Ui.applyCard(insightCard, theme);
        insightCard.setPadding(Ui.dp(context, 18), Ui.dp(context, 18),
                Ui.dp(context, 18), Ui.dp(context, 16));
        LinearLayout.LayoutParams iclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        iclp.topMargin = Ui.dp(context, 12);
        content.addView(insightCard, iclp);

        LinearLayout insightHead = Ui.row(context);
        insightHead.addView(Ui.text(context, "时段分析", com.dsh.gamedock.ui.M3E.TITLE_MEDIUM,
                        theme.onSurface, Typeface.BOLD),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        insightCard.addView(insightHead);

        // 卡内分四块：较上期 → 本期概览 → 活跃时段 → 单次游玩。
        // 每块前面加一行小节标题，原来所有内容挤在一起没有层次。
        compareBlock = Ui.column(context);
        compareBlock.addView(sectionTitle(context, "较上期", 14));

        // 「较上期」用两条归一化的横条对比：上期基数很小的时候 +993% 这种数字
        // 既没有参照也看不懂，条长一眼就能比出来。
        thisBar = new com.dsh.gamedock.ui.widget.CompareBar(context, theme);
        thisBar.setBarColor(theme.primary);
        thisValue = compareValue(context);
        compareBlock.addView(compareRow(context, "本期", thisBar, thisValue));

        lastBar = new com.dsh.gamedock.ui.widget.CompareBar(context, theme);
        lastBar.setBarColor(Theme.alpha(theme.onSurfaceVariant, 0.38f));
        lastValue = compareValue(context);
        compareBlock.addView(compareRow(context, "上期", lastBar, lastValue));
        insightCard.addView(compareBlock);

        insightCard.addView(sectionTitle(context, "本期概览", 16));
        LinearLayout insightRow = Ui.row(context);
        LinearLayout.LayoutParams irlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        irlp.topMargin = Ui.dp(context, 8);
        insightCard.addView(insightRow, irlp);
        LinearLayout streakCol = miniCol(context, "连续活跃");
        streakText = (TextView) streakCol.getChildAt(1);
        insightRow.addView(streakCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        insightRow.addView(insightDivider(), insightDividerLp());
        LinearLayout longestCol = miniCol(context, "最长时间");
        longestText = (TextView) longestCol.getChildAt(1);
        insightRow.addView(longestCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        insightRow.addView(insightDivider(), insightDividerLp());
        LinearLayout sessionsCol = miniCol(context, "游玩次数");
        sessionsText = (TextView) sessionsCol.getChildAt(1);
        insightRow.addView(sessionsCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        insightCard.addView(sectionTitle(context, "活跃时段", 16));
        hourBars = new HourBars(context, theme);
        hourBars.setOnSelect(this::updateHourSummary);
        LinearLayout.LayoutParams hblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 84));
        hblp.topMargin = Ui.dp(context, 8);
        insightCard.addView(hourBars, hblp);
        // 「最常玩时段」：点按柱子时切为已选时段详情，再点取消。
        LinearLayout hourRow = Ui.row(context);
        hourRow.setGravity(Gravity.CENTER_VERTICAL);
        hourLabelView = Ui.text(context, "最常玩时段", com.dsh.gamedock.ui.M3E.LABEL_SMALL,
                theme.onSurfaceVariant, Typeface.NORMAL);
        hourRow.addView(hourLabelView);
        hourText = Ui.text(context, "", 12.5f, theme.onSurface, Typeface.BOLD);
        hourText.setSingleLine(true);
        LinearLayout.LayoutParams htlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        htlp.leftMargin = Ui.dp(context, 10);
        hourRow.addView(hourText, htlp);
        trendHourPct = Ui.text(context, "", 12f, theme.primary, Typeface.BOLD);
        trendHourPct.setGravity(Gravity.END);
        hourRow.addView(trendHourPct);
        LinearLayout.LayoutParams hrlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hrlp.topMargin = Ui.dp(context, 6);
        insightCard.addView(hourRow, hrlp);

        // 「单次游玩」：轨道 + 分段条 + 图例（标签与数值分开，不再挤成一句话）。
        insightCard.addView(sectionTitle(context, "单次游玩", 16));
        FrameLayout track = new FrameLayout(context);
        track.setBackground(Ui.rounded(context, Theme.alpha(theme.surfaceVariant, 0.22f), 6));
        track.setPadding(Ui.dp(context, 2), Ui.dp(context, 2),
                Ui.dp(context, 2), Ui.dp(context, 2));
        lengthBar = Ui.row(context);
        track.addView(lengthBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams lblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 10));
        lblp.topMargin = Ui.dp(context, 8);
        insightCard.addView(track, lblp);

        LinearLayout legendRow = Ui.row(context);
        legendRow.setGravity(Gravity.CENTER_VERTICAL);

        String[] legendLabels = {"<5 分", "5–30 分", "30 分+"};
        for (int i = 0; i < 3; i++) {
            LinearLayout item = Ui.row(context);
            item.setGravity(Gravity.CENTER);
            View dot = new View(context);
            dot.setBackground(Ui.rounded(context, lengthColor(i), 3));
            item.addView(dot, new LinearLayout.LayoutParams(Ui.dp(context, 6), Ui.dp(context, 6)));
            TextView rangeLabel = Ui.text(context, legendLabels[i], 12f,
                    theme.onSurfaceVariant, Typeface.NORMAL);
            LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            labelLp.leftMargin = Ui.dp(context, 6);
            item.addView(rangeLabel, labelLp);
            TextView count = Ui.text(context, "0 次", 15f, theme.onSurface, Typeface.BOLD);
            LinearLayout.LayoutParams countLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            countLp.leftMargin = Ui.dp(context, 5);
            item.addView(count, countLp);
            lengthLegend[i] = count;
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            legendRow.addView(item, ilp);
        }
        LinearLayout.LayoutParams lglp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lglp.topMargin = Ui.dp(context, 6);
        insightCard.addView(legendRow, lglp);

        // 分布卡片
        chartCard = Ui.column(context);
        Ui.applyCard(chartCard, theme);
        chartCard.setPadding(Ui.dp(context, 16), Ui.dp(context, 16), Ui.dp(context, 16), Ui.dp(context, 14));
        LinearLayout.LayoutParams cclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cclp.topMargin = Ui.dp(context, 12);
        content.addView(chartCard, cclp);

        LinearLayout chartHead = Ui.row(context);
        TextView chartTitle = Ui.text(context, "时间分布", com.dsh.gamedock.ui.M3E.TITLE_MEDIUM, theme.onSurface, Typeface.BOLD);
        chartHead.addView(chartTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        chartCaption = Ui.text(context, "过去 7 天", 12f, theme.onSurfaceVariant, Typeface.NORMAL);
        chartHead.addView(chartCaption);
        monthToggle = Ui.text(context, "年度热力", 11.5f,
                theme.liquidGlass ? theme.primary : theme.onSecondaryContainer, Typeface.BOLD);
        monthToggle.setPadding(Ui.dp(context, 10), Ui.dp(context, 5), Ui.dp(context, 10), Ui.dp(context, 5));
        monthToggle.setBackground(theme.liquidGlass
                ? com.dsh.gamedock.ui.theme.LiquidGlass.pillDrawable(
                        context, theme, com.dsh.gamedock.ui.M3E.SHAPE_FULL)
                : Ui.rounded(context, theme.secondaryContainer,
                        com.dsh.gamedock.ui.M3E.SHAPE_FULL));
        monthToggle.setClickable(true);
        monthToggle.setFocusable(true);
        Ui.setRipple(monthToggle, theme, com.dsh.gamedock.ui.M3E.SHAPE_FULL);
        Ui.pressScale(monthToggle);
        monthToggle.setOnClickListener(v -> toggleMonthly());
        LinearLayout.LayoutParams toggleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        toggleLp.leftMargin = Ui.dp(context, 8);
        chartHead.addView(monthToggle, toggleLp);
        chartCard.addView(chartHead, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        chart = new BarChart(context, theme);
        heatmapChart = new HeatmapChart(context, theme);
        heatmapScroll = new android.widget.HorizontalScrollView(context);
        heatmapScroll.setHorizontalScrollBarEnabled(false);
        heatmapScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        heatmapScroll.addView(heatmapChart, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        heatmapScroll.setVisibility(View.GONE);

        // 固定高度容器：柱状图与热力图高度不同，切换时容器高度不变，下方列表不会上下来回跳。
        android.widget.FrameLayout chartHolder = new android.widget.FrameLayout(context);
        LinearLayout.LayoutParams holderLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 176));
        holderLp.topMargin = Ui.dp(context, 6);
        chartCard.addView(chartHolder, holderLp);
        chartHolder.addView(chart, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        chartHolder.addView(heatmapScroll, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP));
        // 热力图区域单独判定方向：水平滑动只滚热力图（不切页），纵向仍交给页面滚动。
        final float[] down = new float[4];
        heatmapScroll.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    down[0] = event.getX();
                    down[1] = event.getY();
                    down[2] = 0;
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                    return false;
                case android.view.MotionEvent.ACTION_MOVE:
                    float dx = Math.abs(event.getX() - down[0]);
                    float dy = Math.abs(event.getY() - down[1]);
                    if (dy > dx * 1.2f && down[2] == 0) {
                        down[2] = 1;
                        // 纵向手势：放开父级，让统计页正常上下滑。
                        v.getParent().requestDisallowInterceptTouchEvent(false);
                    }
                    return false;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    v.getParent().requestDisallowInterceptTouchEvent(false);
                    return false;
                default:
                    return false;
            }
        });

        // 图例固定在卡片里，不随热力图横向滚动，右侧文字不会被裁掉。
        heatLegend = Ui.row(context);
        heatLegend.setGravity(android.view.Gravity.CENTER_VERTICAL);
        heatLegend.setPadding(0, Ui.dp(context, 6), 0, 0);
        heatLegend.setVisibility(View.GONE);
        heatLegend.addView(Ui.text(context, "更少", 10f, theme.onSurfaceVariant, Typeface.NORMAL));
        for (int level = 0; level <= 4; level++) {
            View box = new View(context);
            android.graphics.drawable.GradientDrawable shape =
                    new android.graphics.drawable.GradientDrawable();
            shape.setColor(HeatmapChart.levelColor(theme, level));
            shape.setCornerRadius(Ui.dp(context, 2));
            box.setBackground(shape);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    Ui.dp(context, 10), Ui.dp(context, 10));
            blp.leftMargin = Ui.dp(context, 4);
            heatLegend.addView(box, blp);
        }
        TextView more = Ui.text(context, "更多", 10f, theme.onSurfaceVariant, Typeface.NORMAL);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.leftMargin = Ui.dp(context, 6);
        heatLegend.addView(more, mlp);
        android.widget.FrameLayout.LayoutParams legendLp =
                new android.widget.FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        legendLp.bottomMargin = Ui.dp(context, 4);
        chartHolder.addView(heatLegend, legendLp);

        bucketText = Ui.text(context, "点按柱形查看该时段时长", 12f, theme.onSurfaceVariant, Typeface.NORMAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Ui.dp(context, 6);
        chartCard.addView(bucketText, blp);
        chart.setOnSelect(index -> {
            if (index >= 0 && index < chartValues.length) {
                bucketText.setText(labelsCache[index] + " · " + TimeText.duration(chartValues[index]));
                bucketText.setTextColor(theme.onSurface);
            }
        });
        heatmapChart.setOnSelect((date, ms) -> {
            String day = date.getMonthValue() + " 月 " + date.getDayOfMonth() + " 日";
            bucketText.setText(day + " · " + (ms <= 0 ? "无游玩记录" : TimeText.precise(ms)));
            bucketText.setTextColor(ms > 0 ? theme.onSurface : theme.onSurfaceVariant);
        });

        // 列表卡片
        listCard = Ui.column(context);
        Ui.applyCard(listCard, theme);
        listCard.setPadding(Ui.dp(context, 8), Ui.dp(context, 16), Ui.dp(context, 8), Ui.dp(context, 8));
        LinearLayout.LayoutParams lclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lclp.topMargin = Ui.dp(context, 12);
        content.addView(listCard, lclp);

        LinearLayout listHead = Ui.row(context);
        listHead.setGravity(android.view.Gravity.CENTER_VERTICAL);
        listHead.setPadding(Ui.dp(context, 10), 0, Ui.dp(context, 10), Ui.dp(context, 6));
        TextView listTitle = Ui.text(context, "游戏排行", com.dsh.gamedock.ui.M3E.TITLE_MEDIUM, theme.onSurface, Typeface.BOLD);
        listHead.addView(listTitle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        listCount = Ui.text(context, "", 12f, theme.onSurfaceVariant, Typeface.NORMAL);
        LinearLayout.LayoutParams countLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        countLp.leftMargin = Ui.dp(context, 8);
        listHead.addView(listCount, countLp);
        View headSpacer = new View(getContext());
        listHead.addView(headSpacer, new LinearLayout.LayoutParams(0, 1, 1f));
        // 排序：自绘两段滑块（自控尺寸，避免 SegmentedControl 在窄头部被裁切）
        final int segW = Ui.dp(getContext(), 132);
        final int segH = Ui.dp(getContext(), 36);
        final int pad = Ui.dp(getContext(), 4);
        final int segItemW = (segW - pad * 2) / 2;
        final android.widget.FrameLayout sortBox = new android.widget.FrameLayout(getContext());
        sortBox.setBackground(Ui.rounded(getContext(), theme.surfaceContainerHigh,
                com.dsh.gamedock.ui.M3E.SHAPE_FULL));
        final View indicator = new View(getContext());
        indicator.setBackground(Ui.rounded(getContext(), theme.secondaryContainer,
                com.dsh.gamedock.ui.M3E.SHAPE_FULL));
        android.widget.FrameLayout.LayoutParams indLp = new android.widget.FrameLayout.LayoutParams(
                segItemW, segH - pad * 2);
        indLp.leftMargin = pad;
        indLp.topMargin = pad;
        sortBox.addView(indicator, indLp);
        final TextView[] sortLabels = new TextView[2];
        String[] sortNames = {"时长", "次数"};
        final int[] sortIndex = {Math.min(1, com.dsh.gamedock.data.Prefs.get().statsSort())};
        for (int i = 0; i < 2; i++) {
            final int idx = i;
            TextView tv = Ui.text(getContext(), sortNames[i], 12f, theme.onSurfaceVariant, Typeface.BOLD);
            tv.setGravity(android.view.Gravity.CENTER);
            tv.setClickable(true);
            tv.setOnClickListener(v -> {
                if (sortIndex[0] == idx) return;
                sortIndex[0] = idx;
                animateSortIndicator(indicator, sortLabels, idx, pad, segItemW, theme);
                com.dsh.gamedock.data.Prefs.get().setStatsSort(idx);
                listSignature = "";
                load(false);
            });
            android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(
                    segItemW, segH);
            lp.leftMargin = pad + idx * segItemW;
            sortBox.addView(tv, lp);
            sortLabels[i] = tv;
        }
        applySortLabels(sortLabels, theme.onSurfaceVariant, theme.onSecondaryContainer,
                Math.min(1, com.dsh.gamedock.data.Prefs.get().statsSort()));
        indicator.setTranslationX(sortIndex[0] * segItemW);
        LinearLayout.LayoutParams sortLp = new LinearLayout.LayoutParams(segW, segH);
        sortLp.gravity = android.view.Gravity.CENTER_VERTICAL;
        listHead.addView(sortBox, sortLp);
        listCard.addView(listHead, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        listContainer = Ui.column(context);
        listCard.addView(listContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        footer = Ui.text(context, "", 11f, theme.onSurfaceVariant, Typeface.NORMAL);
        footer.setGravity(Gravity.CENTER);
        footer.setLineSpacing(Ui.dp(context, 3), 1f);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = Ui.dp(context, 14);
        content.addView(footer, flp);

        // 空状态
        emptyState = buildEmpty(context);
        content.addView(emptyState, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        emptyState.setVisibility(View.GONE);

        requestInitialLoad();
    }

    private long[] chartValues = new long[0];
    private String[] labelsCache = new String[0];

    private int lengthColor(int index) {
        switch (index) {
            // 三段都取主色、按时长由浅到深：原来 5–30 分和 30 分+ 接近灰色，只有一段时看不出占比。
            case 0:
                return Theme.alpha(theme.primary, 0.38f);
            case 1:
                return Theme.alpha(theme.primary, 0.68f);
            default:
                return theme.primary;
        }
    }

    /** 单次游玩的分段条：按三段数量比例铺开，全为 0 时显示一条灰色底。 */
    private void applySortLabels(TextView[] labels, int idleColor, int activeColor, int active) {
        for (int i = 0; i < labels.length; i++) {
            labels[i].setTextColor(i == active ? activeColor : idleColor);
        }
    }

    private void animateSortIndicator(View indicator, TextView[] labels, int index,
                                      int pad, int itemWidth, com.dsh.gamedock.ui.theme.Theme theme) {
        indicator.animate().cancel();
        indicator.animate().translationX((float) index * itemWidth)
                .setDuration(Motion.duration(220))
                .setInterpolator(Motion.EMPHASIZED).start();
        applySortLabels(labels, theme.onSurfaceVariant, theme.onSecondaryContainer, index);
    }

    /** 排序切换时让排行行从旧位置滑到新位置（FLIP）。 */
    private void animateReorder(java.util.Map<String, Integer> before,
                                 java.util.Map<String, Integer> after) {
        if (before.equals(after)) return;
        final float rowH = Ui.dpF(getContext(), 62);
        listContainer.post(() -> {
            int childCount = listContainer.getChildCount();
            for (java.util.Map.Entry<String, Integer> e : after.entrySet()) {
                Integer oldIdx = before.get(e.getKey());
                if (oldIdx == null || oldIdx == e.getValue()) continue;
                int delta = Math.round((oldIdx - e.getValue()) * rowH);
                if (delta == 0) continue;
                int childIndex = e.getValue() * 2;
                if (childIndex >= childCount) continue;
                View row = listContainer.getChildAt(childIndex);
                if (!(row instanceof StatRow)) continue;
                row.setTranslationY(delta);
                row.animate().translationY(0f)
                        .setDuration(Motion.duration(320))
                        .setInterpolator(Motion.EMPHASIZED).start();
            }
        });
    }

    private void updateLengthBar(int[] buckets) {
        if (lengthBar == null) return;
        lengthBar.removeAllViews();
        int total = buckets[0] + buckets[1] + buckets[2];
        for (int i = 0; i < 3; i++) {
            if (lengthLegend[i] != null) lengthLegend[i].setText(buckets[i] + " 次");
        }
        if (total <= 0) {
            View empty = new View(getContext());
            empty.setBackground(Ui.rounded(getContext(), theme.surfaceVariant, 4));
            lengthBar.addView(empty, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            return;
        }
        for (int i = 0; i < 3; i++) {
            int count = buckets[i];
            if (count <= 0) continue;
            View seg = new View(getContext());
            seg.setBackground(Ui.rounded(getContext(), lengthColor(i), 4));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, count));
            if (lengthBar.getChildCount() > 0) lp.leftMargin = Ui.dp(getContext(), 2);
            lengthBar.addView(seg, lp);
        }
    }

    private View insightDivider() {
        View v = new View(getContext());
        v.setBackgroundColor(Theme.alpha(theme.outlineVariant, 0.55f));
        return v;
    }

    private LinearLayout.LayoutParams insightDividerLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Math.max(1, Ui.dp(getContext(), 0.5f)), Ui.dp(getContext(), 28));
        lp.leftMargin = Ui.dp(getContext(), 4);
        lp.rightMargin = Ui.dp(getContext(), 8);
        lp.gravity = Gravity.CENTER_VERTICAL;
        return lp;
    }

    /** 卡片内小节标题：11sp 粗体、次要色，靠上边距拉开与上一块的距离。 */
    private TextView sectionTitle(Context context, String text, int topMarginDp) {
        TextView tv = Ui.text(context, text, 11f, theme.onSurfaceVariant, Typeface.BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(context, topMarginDp);
        tv.setLayoutParams(lp);
        return tv;
    }

    private LinearLayout miniCol(Context context, String label) {
        LinearLayout col = Ui.column(context);
        TextView l = Ui.text(context, label, com.dsh.gamedock.ui.M3E.LABEL_SMALL,
                theme.onSurfaceVariant, Typeface.NORMAL);
        TextView v = Ui.text(context, "—", 18f, theme.onSurface, Typeface.BOLD);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = Ui.dp(context, 1);
        col.addView(l);
        col.addView(v, vlp);
        return col;
    }

    private View buildEmpty(Context context) {
        LinearLayout card = Ui.column(context);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        Ui.applyCard(card, theme);
        card.setPadding(Ui.dp(context, 20), Ui.dp(context, 28), Ui.dp(context, 20), Ui.dp(context, 20));
        card.addView(Ui.icon(context, Icons.of("stats"), 40, theme.onSurfaceVariant));
        TextView title = Ui.text(context, "还没有可统计的数据", 17f, theme.onSurface, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(context, 12);
        card.addView(title, tlp);
        TextView body = Ui.text(context, "开启使用情况访问后，游戏在前台且屏幕点亮的时间会被自动记录。",
                12f, theme.onSurfaceVariant, Typeface.NORMAL);
        body.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                Ui.dp(context, 300), ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Ui.dp(context, 6);
        card.addView(body, blp);
        M3Button btn = new M3Button(context, theme,
                host.usageGranted() ? "重新扫描游戏" : "开启使用情况访问", 0, M3Button.TONAL);
        btn.setOnClickListener(v -> {
            if (host.usageGranted()) host.requestScan();
            else host.requestUsageAccess();
        });
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(context, 52));
        btnLp.topMargin = Ui.dp(context, 16);
        card.addView(btn, btnLp);
        return card;
    }

    private void requestInitialLoad() {
        post(() -> load(false));
    }

    public void onShown() {
        load(false);
    }

    public int scrollY() {
        return scroll.getScrollY();
    }

    public void scrollToTop() {
        if (scroll != null) scroll.smoothScrollTo(0, 0);
    }

    public void restoreScroll(int y) {
        if (y <= 0) return;
        scroll.post(() -> scroll.scrollTo(0, y));
    }

    public void dispose() {
        executor.shutdownNow();
        realExecutor.shutdownNow();
    }

    private void syncGlassContentPadding() {
        if (glassHeaderDock == null || content == null) return;
        int dockH = glassHeaderDock.getHeight();
        int topPad = dockH > 0
                ? (topInset + Ui.dp(getContext(), 6) + dockH + Ui.dp(getContext(), 10))
                : (topInset + Ui.dp(getContext(), 148));
        int bottomPad = bottomInset + Ui.dp(getContext(), 28);
        int side = Ui.dp(getContext(), 16);
        if (Math.abs(content.getPaddingTop() - topPad) > 2
                || content.getPaddingBottom() != bottomPad) {
            content.setPadding(side, topPad, side, bottomPad);
        }
    }

    public void setInsets(int top, int bottom) {
        topInset = top;
        bottomInset = bottom;
        if (glassHeaderDock != null) {
            LayoutParams lp = (LayoutParams) glassHeaderDock.getLayoutParams();
            lp.topMargin = top + Ui.dp(getContext(), 6);
            glassHeaderDock.setLayoutParams(lp);
            syncGlassContentPadding();
            return;
        }
        header.setPadding(Ui.dp(getContext(), 20), top + Ui.dp(getContext(), 14),
                Ui.dp(getContext(), 20), Ui.dp(getContext(), 10));
        content.setPadding(Ui.dp(getContext(), 16), Ui.dp(getContext(), 4),
                Ui.dp(getContext(), 16), bottom + Ui.dp(getContext(), 28));
    }

    /** 时间分布：柱状图与年度热力图之间带淡入/上浮切换。 */
    private void toggleMonthly() {
        monthlyMode = !monthlyMode;
        monthToggle.setText(monthlyMode ? "柱状分布" : "年度热力");
        chartCaption.setText(monthlyMode ? "最近一年 · 每日时长" : lastCaption);
        bucketText.setText(monthlyMode ? "点按方块查看当日游玩时长" : "点按柱形查看该时段时长");
        bucketText.setTextColor(theme.onSurfaceVariant);
        if (monthlyMode) {
            fadeOut(chart);
            ensureMonthly();
            heatLegend.post(() -> fadeIn(heatLegend));
            heatmapScroll.post(() -> {
                fadeIn(heatmapScroll);
                heatmapScroll.fullScroll(View.FOCUS_RIGHT);
            });
        } else {
            fadeOut(heatmapScroll);
            fadeOut(heatLegend);
            fadeIn(chart);
        }
    }

    private void updateHourSummary(int hour, long ms) {
        if (lastHourTotal <= 0) {
            hourLabelView.setText("最常玩时段");
            hourText.setText("暂无时段数据");
            hourText.setTextColor(theme.onSurfaceVariant);
            trendHourPct.setText("");
            return;
        }
        if (hour < 0 || hour >= 24) {
            int pct = (int) Math.round(lastHourBuckets[lastBestHour] * 100.0 / lastHourTotal);
            hourLabelView.setText("最常玩时段");
            hourText.setText(lastBestHour + ":00 – " + (lastBestHour + 1) + ":00");
            hourText.setTextColor(theme.onSurface);
            trendHourPct.setText(pct + "%");
            return;
        }
        int pct = (int) Math.round(ms * 100.0 / lastHourTotal);
        hourLabelView.setText("已选时段");
        hourText.setText(hour + ":00 – " + (hour + 1) + ":00 · "
                + (ms <= 0 ? "无记录" : TimeText.compact(ms)));
        hourText.setTextColor(ms > 0 ? theme.onSurface : theme.onSurfaceVariant);
        trendHourPct.setText(ms > 0 ? (pct + "%") : "");
    }

    private void fadeOut(View view) {
        view.animate().cancel();
        view.animate().alpha(0f).setDuration(Motion.duration(120))
                .withEndAction(() -> view.setVisibility(View.GONE)).start();
    }

    private void fadeIn(View view) {
        view.animate().cancel();
        view.setAlpha(0f);
        view.setTranslationY(Ui.dpF(getContext(), 6));
        view.setVisibility(View.VISIBLE);
        view.animate().alpha(1f).translationY(0f)
                .setDuration(Motion.duration(220))
                .setInterpolator(Motion.STANDARD).start();
    }

    private void ensureMonthly() {
        if (monthlyLoaded) return;
        monthlyLoaded = true;
        executor.execute(() -> {
            long now = System.currentTimeMillis();
            long[] values = host.repo().dailyTotals(52, now);
            java.time.LocalDate today = java.time.LocalDate.now();
            java.time.LocalDate monday = today.minusDays(today.getDayOfWeek().getValue() - 1);
            java.time.LocalDate first = monday.minusWeeks(51);
            post(() -> {
                heatmapChart.setData(values, first);
                // 默认停在最右（最近），向左滑看历史，左侧才有滑动空间。
                heatmapScroll.post(() -> heatmapScroll.fullScroll(View.FOCUS_RIGHT));
            });
        });
    }

    private static final class RealRow {
        final String title;
        final long localMs;
        final long realMs;

        RealRow(String title, long localMs, long realMs) {
            this.title = title;
            this.localMs = localMs;
            this.realMs = realMs;
        }
    }

    public void invalidateData() {
        cached = null;
        realLoadToken++;
        realLoading = false;
        lastRealResult = null;
        lastRealSumMs = -1L;
        lastRealRange = null;
        lastRealRows.clear();
        com.dsh.gamedock.core.RealUsage.invalidate();
        listSignature = "";
        monthlyLoaded = false;
    }

    private void load(boolean animate) {
        final StatRange target = range;
        Stats hit = cached;
        if (!animate && hit != null && cachedRange == target
                && System.currentTimeMillis() - cachedAt < CACHE_MS) {
            apply(hit, false);
            syncRealUsage(hit, false);
            return;
        }
        final int token = ++loadToken;
        executor.execute(() -> {
            Stats stats;
            try {
                stats = host.repo().stats(target);
            } catch (Throwable t) {
                stats = null;
            }
            final Stats result = stats;
            post(() -> {
                if (token != loadToken || result == null) return;
                cached = result;
                cachedAt = System.currentTimeMillis();
                cachedRange = result.frame.range;
                apply(result, animate);
                syncRealUsage(result, false);
            });
        });
    }

    /** 独立后台线程拉取 UsagePlus 同期对照：不阻塞本地统计渲染，失败可点按重试，永不卡死旧缓存。 */
    private void syncRealUsage(final Stats stats, final boolean forceRefresh) {
        if (stats == null) return;
        currentStats = stats;
        boolean wantReal = com.dsh.gamedock.data.Prefs.get().rootEnhance()
                && com.dsh.gamedock.data.Prefs.get().realUsage();
        if (!wantReal) {
            realLoadToken++;
            realLoading = false;
            lastRealResult = null;
            lastRealSumMs = -1L;
            lastRealRange = null;
            lastRealRows.clear();
            realUsageBadge.setVisibility(View.GONE);
            return;
        }
        if (!forceRefresh && lastRealResult != null && lastRealResult.ok
                && lastRealRange == stats.frame.range
                && System.currentTimeMillis() - lastRealResult.fetchedAt < CACHE_MS) {
            realLoadToken++;
            realLoading = false;
            renderRealUsageBadge(stats, lastRealResult, lastRealSumMs);
            return;
        }
        final int token = ++realLoadToken;
        realLoading = true;
        realUsageBadge.setText("UsagePlus 同期对照 · 读取中…");
        realUsageBadge.setTextColor(theme.onSurfaceVariant);
        realUsageBadge.setVisibility(View.VISIBLE);

        final Context app = getContext().getApplicationContext();
        final StatRange targetRange = stats.frame.range;
        realExecutor.execute(() -> {
            com.dsh.gamedock.core.RealUsage.QueryResult res =
                    com.dsh.gamedock.core.RealUsage.query(app, stats.frame.start, stats.frame.end, forceRefresh);
            long sum = 0L;
            java.util.List<RealRow> rows = new java.util.ArrayList<>();
            if (res.ok && !res.data.isEmpty()) {
                java.util.Map<String, Long> localByPkg = new java.util.HashMap<>();
                java.util.Map<String, String> titleByPkg = new java.util.HashMap<>();
                for (GameStat gs : stats.games) {
                    localByPkg.put(gs.game.pkg, gs.totalMs);
                    titleByPkg.put(gs.game.pkg, gs.game.title);
                }
                // 与 LibraryRepository.stats() 保持完全同口径：所有已安装、未隐藏的移动端游戏。
                java.util.Set<String> pkgs = new java.util.LinkedHashSet<>(localByPkg.keySet());
                for (com.dsh.gamedock.core.Game g : host.repo().allGames()) {
                    if (g.installed && !g.hidden && !g.isPc()) {
                        pkgs.add(g.pkg);
                        titleByPkg.put(g.pkg, g.title);
                    }
                }
                for (String pkg : pkgs) {
                    long local = localByPkg.containsKey(pkg) ? localByPkg.get(pkg) : 0L;
                    long real = res.data.containsKey(pkg) ? res.data.get(pkg) : 0L;
                    if (real > 0L) sum += real;
                    if (local > 0L || real > 0L) {
                        String title = titleByPkg.containsKey(pkg) ? titleByPkg.get(pkg) : pkg;
                        rows.add(new RealRow(title, local, real));
                    }
                }
                java.util.Collections.sort(rows, (a, b) ->
                        Long.compare(Math.max(b.localMs, b.realMs), Math.max(a.localMs, a.realMs)));
            }
            final long finalSum = sum;
            final java.util.List<RealRow> finalRows = rows;
            post(() -> {
                if (token != realLoadToken || range != targetRange) return;
                realLoading = false;
                lastRealResult = res;
                lastRealSumMs = finalSum;
                lastRealRange = targetRange;
                lastRealRows.clear();
                lastRealRows.addAll(finalRows);
                renderRealUsageBadge(stats, res, finalSum);
            });
        });
    }

    private void renderRealUsageBadge(Stats stats, com.dsh.gamedock.core.RealUsage.QueryResult res,
                                      long realSumMs) {
        if (res == null || !res.ok) {
            String err = (res == null || res.error.isEmpty()) ? "无法读取" : res.error;
            realUsageBadge.setText("UsagePlus 对照 · " + err + "（点按重试）");
            realUsageBadge.setTextColor(theme.error);
            realUsageBadge.setVisibility(View.VISIBLE);
            return;
        }
        if (realSumMs <= 0L) {
            realUsageBadge.setText("UsagePlus 同期对照 · 本周期暂无记录（点按刷新）");
            realUsageBadge.setTextColor(theme.onSurfaceVariant);
            realUsageBadge.setVisibility(View.VISIBLE);
            return;
        }
        long delta = realSumMs - stats.totalMs;
        String diff = Math.abs(delta) < 60_000L
                ? "基本一致"
                : (delta > 0 ? "+" : "-") + TimeText.compact(Math.abs(delta));
        realUsageBadge.setText("UsagePlus 同期 · " + TimeText.compact(realSumMs)
                + "（" + diff + "） · 查看明细");
        realUsageBadge.setTextColor(theme.primary);
        realUsageBadge.setVisibility(View.VISIBLE);
    }

    private void onRealUsageBadgeTap() {
        if (realLoading || currentStats == null) return;
        if (lastRealResult == null || !lastRealResult.ok || lastRealSumMs <= 0L) {
            invalidateData();
            load(false);
            return;
        }
        openRealUsageSheet();
    }

    private void openRealUsageSheet() {
        final Stats stats = currentStats;
        final com.dsh.gamedock.core.RealUsage.QueryResult res = lastRealResult;
        if (stats == null || res == null) return;
        Context ctx = getContext();
        com.dsh.gamedock.ui.widget.Sheet sheet =
                new com.dsh.gamedock.ui.widget.Sheet(ctx, theme, "UsagePlus 同期对照");
        LinearLayout box = sheet.content();

        String via = res.viaBinder ? "Binder 直连" : "Root 通道";
        TextView spanTv = Ui.text(ctx, stats.frame.caption + "（" + stats.frame.span + "） · " + via,
                12f, theme.onSurfaceVariant, Typeface.NORMAL);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.bottomMargin = Ui.dp(ctx, 10);
        box.addView(spanTv, slp);

        long delta = lastRealSumMs - stats.totalMs;
        String diffStr = Math.abs(delta) < 60_000L
                ? "与本机基本一致"
                : (delta > 0 ? "UsagePlus 多 " : "本机多 ") + TimeText.compact(Math.abs(delta));
        LinearLayout sumCard = Ui.column(ctx);
        sumCard.setBackground(Ui.rounded(ctx, theme.surfaceContainerHigh, Ui.RADIUS_CARD));
        sumCard.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 12), Ui.dp(ctx, 14), Ui.dp(ctx, 12));
        sumCard.addView(Ui.text(ctx, "本机统计：" + TimeText.precise(stats.totalMs)
                + "   |   UsagePlus：" + TimeText.precise(lastRealSumMs),
                12.5f, theme.onSurface, Typeface.BOLD));
        TextView diffTv = Ui.text(ctx, diffStr + "（小窗覆盖或 30 秒内短启动会造成正常口径差异）",
                11.5f, theme.onSurfaceVariant, Typeface.NORMAL);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = Ui.dp(ctx, 4);
        sumCard.addView(diffTv, dlp);
        LinearLayout.LayoutParams sclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sclp.bottomMargin = Ui.dp(ctx, 10);
        box.addView(sumCard, sclp);

        int limit = Math.min(lastRealRows.size(), 12);
        for (int i = 0; i < limit; i++) {
            RealRow r = lastRealRows.get(i);
            if (i > 0) box.addView(Ui.divider(ctx, theme));
            long d = r.realMs - r.localMs;
            String st = Math.abs(d) < 60_000L ? "一致"
                    : (d > 0 ? "+" : "-") + TimeText.compact(Math.abs(d));
            com.dsh.gamedock.ui.widget.ListRow lr = new com.dsh.gamedock.ui.widget.ListRow(ctx, theme)
                    .title(r.title)
                    .subtitle("本机 " + (r.localMs > 0 ? TimeText.compact(r.localMs) : "0 分")
                            + " · UsagePlus " + (r.realMs > 0 ? TimeText.compact(r.realMs) : "0 分"))
                    .status(st, Math.abs(d) < 60_000L ? theme.success : theme.onSurfaceVariant);
            box.addView(lr, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        M3Button refreshBtn = new M3Button(ctx, theme, "立即刷新对照数据", Icons.of("refresh"), M3Button.TONAL);
        refreshBtn.setOnClickListener(v -> {
            sheet.dismiss();
            invalidateData();
            load(false);
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Ui.dp(ctx, 14);
        box.addView(refreshBtn, blp);

        sheet.show();
    }

    /** 对比行的数值：右对齐、固定宽度，两行数字不会左右乱跳。 */
    private TextView compareValue(Context context) {
        TextView value = Ui.text(context, "", 11f, theme.onSurface, Typeface.BOLD);
        value.setGravity(Gravity.END);
        return value;
    }

    /** 「本期 / 上期」一行：标签 + 对比条 + 数值。 */
    private LinearLayout compareRow(Context context, String label,
                                    com.dsh.gamedock.ui.widget.CompareBar bar, TextView value) {
        LinearLayout row = Ui.row(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = Ui.dp(context, 6);
        row.setLayoutParams(rowLp);

        row.addView(Ui.text(context, label, 10f, theme.onSurfaceVariant, Typeface.NORMAL),
                new LinearLayout.LayoutParams(Ui.dp(context, 28), ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                0, Ui.dp(context, 6), 1f);
        barLp.leftMargin = Ui.dp(context, 8);
        barLp.rightMargin = Ui.dp(context, 8);
        barLp.gravity = Gravity.CENTER_VERTICAL;
        row.addView(bar, barLp);

        row.addView(value, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private void apply(Stats stats, boolean animate) {
        if (stats.frame.range != range) return;
        currentStats = stats;
        long shown = stats.totalMs;
        if (animate) {
            if (totalAnimator != null) totalAnimator.cancel();
            totalAnimator = android.animation.ValueAnimator.ofFloat(0f, 1f);
            totalAnimator.setDuration(Motion.duration(480));
            totalAnimator.addUpdateListener(a -> totalText.setText(TimeText.precise(
                    (long) (shown * (float) a.getAnimatedValue()))));
            totalAnimator.start();
        } else {
            totalText.setText(TimeText.precise(shown));
        }
        launchText.setText(stats.launches + " 次");
        averageText.setText(stats.averagePerActiveDay() <= 0 ? "—" : TimeText.compact(stats.averagePerActiveDay()));
        if (stats.top() != null) {
            topText.setText("最常玩 · " + stats.top().game.title + " · " + TimeText.compact(stats.top().totalMs));
            topText.setVisibility(View.VISIBLE);
        } else {
            topText.setVisibility(View.GONE);
        }

        streakText.setText(stats.currentStreak + " 天");
        longestText.setText(stats.longestSessionMs <= 0 ? "—" : TimeText.brief(stats.longestSessionMs));
        sessionsText.setText(stats.sessions + " 次");
        // 本期 / 上期两条横条：长度按较大值归一，数值精确到秒。
        long previous = stats.previousTotalMs;
        boolean hasCompare = stats.totalMs > 0 || previous > 0;
        compareBlock.setVisibility(hasCompare ? View.VISIBLE : View.GONE);
        if (hasCompare) {
            long max = Math.max(stats.totalMs, previous);
            thisValue.setText(TimeText.precise(stats.totalMs));
            lastValue.setText(previous > 0 ? TimeText.precise(previous) : "无记录");
            // 条长按比例平滑过渡；颜色跟着主题走，不再用固定的绿/红去评判涨跌。
            thisBar.setFraction(max <= 0 ? 0f : (float) (stats.totalMs / (double) max), animate);
            lastBar.setFraction(max <= 0 ? 0f : (float) (previous / (double) max), animate);
        }
        int bestHour = 0;
        long hourTotal = 0;
        for (int i = 0; i < 24; i++) {
            hourTotal += stats.hourBuckets[i];
            if (stats.hourBuckets[i] > stats.hourBuckets[bestHour]) bestHour = i;
        }
        lastHourBuckets = stats.hourBuckets;
        lastHourTotal = hourTotal;
        lastBestHour = bestHour;
        hourBars.setData(stats.hourBuckets);
        updateHourSummary(-1, 0L);
        updateLengthBar(stats.lengthBuckets);

        lastCaption = stats.frame.caption;
        chartCaption.setText(monthlyMode ? "最近一年 · 每日时长" : lastCaption);
        chartValues = stats.buckets;
        labelsCache = stats.frame.labels;
        chart.setData(stats.buckets, stats.frame.labels);
        bucketText.setText(monthlyMode ? "点按方块查看当日游玩时长" : "点按柱形查看该时段时长");
        bucketText.setTextColor(theme.onSurfaceVariant);

        // 排序：0 时长（默认）、1 次数、2 名称
        java.util.List<GameStat> list = new java.util.ArrayList<>(stats.games);
        int sortMode = com.dsh.gamedock.data.Prefs.get().statsSort();
        if (sortMode == 1) {
            java.util.Collections.sort(list, (a, b) -> Integer.compare(b.launches, a.launches));
        }
        int count = list.size();
        listCount.setText(count + " 款");
        StringBuilder signature = new StringBuilder();
        for (int i = 0; i < count; i++) {
            GameStat stat = list.get(i);
            signature.append(stat.game.pkg).append(':').append(stat.totalMs)
                    .append(':').append(stat.launches).append(';');
        }
        signature.append('|').append(stats.totalMs).append('|').append(stats.launches)
                .append('|').append(sortMode);
        boolean changed = !signature.toString().equals(listSignature);
        if (changed) {
            listSignature = signature.toString();
            // FLIP：记录旧顺序，重建后让每行从旧位置滑到新位置。
            flipBefore.clear();
            flipBefore.putAll(lastOrder);
            flipAfter.clear();
            // 复用已有行，只更新内容：切换口径时行不重建、不闪，靠 FLIP 位移做动画。
            java.util.Set<String> alive = new java.util.HashSet<>();
            for (GameStat stat : list) alive.add(stat.game.pkg);
            rowCache.keySet().retainAll(alive);
            listContainer.removeAllViews();
            for (int i = 0; i < count; i++) {
                GameStat stat = list.get(i);
                final int rank = i + 1;
                flipAfter.put(stat.game.pkg, i);
                StatRow row = rowCache.get(stat.game.pkg);
                if (row == null) {
                    row = new StatRow(getContext(), theme, stat, stats.totalMs, stats.launches, rank,
                            () -> host.openDetail(stat.game));
                    rowCache.put(stat.game.pkg, row);
                } else {
                    row.update(stat, stats.totalMs, stats.launches, rank);
                    row.setOnClickListener(v -> host.openDetail(stat.game));
                }
                listContainer.addView(row, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                if (i < count - 1) {
                    View divider = Ui.divider(getContext(), theme);
                    LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            Math.max(1, Ui.dp(getContext(), 0.5f)));
                    dlp.leftMargin = Ui.dp(getContext(), 66);
                    listContainer.addView(divider, dlp);
                }
            }
            if (!flipBefore.isEmpty()) {
                // 行内容原地更新 + FLIP 位移；不整块淡入，避免切换时板块闪现。
                animateReorder(flipBefore, flipAfter);
                listContainer.animate().cancel();
                listContainer.setAlpha(1f);
                listContainer.setTranslationY(0f);
            }
            lastOrder.clear();
            lastOrder.putAll(flipAfter);
        }

        boolean empty = count == 0 && stats.launches == 0;
        insightCard.setVisibility(empty ? View.GONE : View.VISIBLE);
        chartCard.setVisibility(empty ? View.GONE : View.VISIBLE);
        listCard.setVisibility(empty ? View.GONE : View.VISIBLE);
        emptyState.setVisibility(empty ? View.VISIBLE : View.GONE);

        String since = stats.firstRecorded > 0
                ? "统计开始于 " + TimeText.fullDate(stats.firstRecorded) + " · "
                : "";
        footer.setText(since + "亮屏且游戏在前台时计时（含小窗、分屏）；锁屏或切到后台即暂停，"
                + "同一局在 10 分钟内回到前台会合并计算。");
    }
}
