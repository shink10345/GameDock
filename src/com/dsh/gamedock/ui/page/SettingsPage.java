package com.dsh.gamedock.ui.page;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.dsh.gamedock.core.TimeText;
import com.dsh.gamedock.data.Prefs;
import com.dsh.gamedock.track.AutoBackup;
import com.dsh.gamedock.track.StoreUpdateChecker;
import com.dsh.gamedock.track.UsageAccess;
import com.dsh.gamedock.ui.Host;
import com.dsh.gamedock.ui.Icons;
import com.dsh.gamedock.ui.Motion;
import com.dsh.gamedock.ui.Ui;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.ui.theme.ThemeColor;
import com.dsh.gamedock.ui.widget.ListRow;
import com.dsh.gamedock.ui.widget.M3Dialog;
import com.dsh.gamedock.ui.widget.M3Switch;
import com.dsh.gamedock.ui.widget.SegmentedControl;
import com.dsh.gamedock.ui.widget.ValueBar;
import java.util.Locale;

/** 设置页：权限、记录开关、外观、数据与关于。 */
public final class SettingsPage extends FrameLayout {

    private static final int MENU_PAGES = 5;
    /** 0–4 为一级菜单的二级页，5 为「外观 → 底栏」的三级子页。 */
    private static final int PAGE_COUNT = 8;
    private static final int NAV_PAGE = 5;
    private static final int CARD_PAGE = 6;
    private static final int ANIM_PAGE = 7;
    private static final String[] PAGE_TITLES = {"记录", "外观", "更新", "数据", "关于", "底栏", "卡片", "动画"};
    private static final String[] PAGE_SUBS = {
            "电池优化、后台记录与实时通知", "配色、页面动效与卡片",
            "更新提醒、商店检查与历史", "备份、恢复、导出与数据体检", "版本、更新历史与许可",
            "悬浮样式、高度、宽度与圆角", "继续游玩卡片与全部游戏卡片的背景取色", "页面切换与动画速率（全局生效）"};

    private final Host host;
    private LinearLayout rootSection;
    private TextView rootStatusText;
    private TextView rootProbeStatusText;
    private TextView rootGrantStatusText;
    private TextView usagePlusStatusText;
    private M3Switch realUsageSwitch;
    private int rootRefreshToken;
    private int archTaps;
    private long archTapAt;
    private final Theme theme;
    private final LinearLayout header;
    private final TextView headerTitle;
    private final TextView headerSubtitle;
    private final View backButton;
    private final FrameLayout body;
    private final ScrollView menuScroll;
    private final ScrollView[] sectionScrolls;
    private final boolean[] sectionBuilt;
    private final LinearLayout[] sectionContents;
    /** 构建目标：buildXxx 把内容加到当前页。 */
    private LinearLayout content;
    private int subPage = -1;
    /** 重建场景前的主题模式；-1 表示不需要播放滑块过渡。 */
    private final int themeModeFrom;
    private boolean themeSlidePending;
    /** 用户最近一次点按主题分段前的模式（监听器触发时 selected 已经是新值，必须提前抓）。 */
    private int themeModeFromTap = -1;
    /** 从统计页右上角“记录”进入：返回时回统计页而不是设置菜单。 */
    private boolean fromStats;
    /** 子页导航栈：逐级返回，而不是直接跳回设置菜单。 */
    private final java.util.ArrayDeque<Integer> pageHistory = new java.util.ArrayDeque<>();
    /** 正在执行"返回"，此时不再把上一页压栈（否则会来回跳）。 */
    private boolean navigatingBack;

    private static final java.util.concurrent.ExecutorService IO =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "settings-io");
                t.setDaemon(true);
                return t;
            });

    /** 「系统进程」入口默认隐藏：点「数据」标题才出现。 */
    private ListRow sysProcRow;
    private View sysProcDivider;
    private TextView newsUnreadStatus;
    private RowRef biliAccountRow;
    private TextView usageStatus;
    private TextView notificationStatus;
    private TextView batteryStatus;
    private TextView updateStatus;
    private TextView availableStatus;
    private TextView healthStatus;
    private M3Switch autoSwitch;
    private M3Switch liveSwitch;
    private SegmentedControl autoSegmented;
    private TextView backupDirStatus;
    private TextView backupTimeStatus;
    private TextView backupTimeSubtitle;
    private SegmentedControl themeSegmented;
    private int refreshToken;
    private com.dsh.gamedock.ui.theme.LiquidGlass.GlassHeaderDock glassHeaderDock;
    private int topInset;
    private int bottomInset;

    public SettingsPage(Context context, Host host) {
        this(context, host, -1);
    }

    /**
     * @param themeModeFrom 重建场景前的主题模式；>=0 时主题分段先显示旧选项，
     *                      等场景揭示开始时再滑到当前选项（避免“切浅深后滑块没有动画”）。
     */
    public SettingsPage(Context context, Host host, int themeModeFrom) {
        super(context);
        this.host = host;
        this.theme = host.theme();
        this.themeModeFrom = themeModeFrom;
        this.themeSlidePending = themeModeFrom >= 0 && themeModeFrom != Prefs.get().themeMode();
        setBackgroundColor(theme.liquidGlass ? Color.TRANSPARENT : theme.surface);

        header = Ui.row(context);
        if (!theme.liquidGlass) header.setBackgroundColor(theme.surface);
        header.setPadding(Ui.dp(context, theme.liquidGlass ? 14 : 12),
                Ui.dp(context, 12),
                Ui.dp(context, theme.liquidGlass ? 16 : 20),
                Ui.dp(context, theme.liquidGlass ? 12 : 10));
        // 菜单与子页标题同字号、头部同高：进出子页时列表不会上下跳。
        header.setMinimumHeight(Ui.dp(context, theme.liquidGlass ? 76 : 100));
        backButton = Ui.iconButton(context, theme, Icons.of("back"), 22, theme.onSurface,
                v -> goBack());
        backButton.setContentDescription("返回设置");
        backButton.setVisibility(View.GONE);
        int backDim = Ui.dp(context, theme.liquidGlass ? 38 : 44);
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(backDim, backDim);
        backLp.rightMargin = Ui.dp(context, theme.liquidGlass ? 10 : 4);
        backLp.gravity = Gravity.CENTER_VERTICAL;
        header.addView(backButton, backLp);
        LinearLayout titles = Ui.column(context);
        headerTitle = Ui.text(context, "设置",
                com.dsh.gamedock.ui.M3E.HEADLINE_LARGE, theme.onSurface, Typeface.BOLD);
        headerSubtitle = Ui.text(context, "外观、记录与数据", 12f,
                theme.onSurfaceVariant, Typeface.NORMAL);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(context, 3);
        titles.addView(headerTitle);
        titles.addView(headerSubtitle, slp);
        // 隐藏入口：「数据」页里点标题显示/隐藏「系统进程」。
        titles.setOnClickListener(v -> toggleSysProcEntry());
        headerTitle.setOnClickListener(v -> toggleSysProcEntry());
        header.addView(titles, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        body = new FrameLayout(context);

        if (theme.liquidGlass) {
            addView(body, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            glassHeaderDock = new com.dsh.gamedock.ui.theme.LiquidGlass.GlassHeaderDock(
                    context, theme, Ui.RADIUS_SECTION);
            glassHeaderDock.addView(header, new LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            glassHeaderDock.attachBackdrop(body);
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
            root.addView(body, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }

        menuScroll = new ScrollView(context);
        menuScroll.setClipToPadding(false);
        menuScroll.setVerticalScrollBarEnabled(false);
        LinearLayout menuContent = Ui.column(context);
        menuContent.setPadding(Ui.dp(context, 16), 0, Ui.dp(context, 16), Ui.dp(context, 32));
        menuScroll.addView(menuContent, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        body.addView(menuScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        buildMenu(menuContent);

        sectionScrolls = new ScrollView[PAGE_COUNT];
        sectionContents = new LinearLayout[PAGE_COUNT];
        sectionBuilt = new boolean[PAGE_COUNT];
        for (int i = 0; i < PAGE_COUNT; i++) {
            ScrollView sv = new ScrollView(context);
            sv.setClipToPadding(false);
            sv.setVerticalScrollBarEnabled(false);
            LinearLayout column = Ui.column(context);
            column.setPadding(Ui.dp(context, 16), 0, Ui.dp(context, 16), Ui.dp(context, 32));
            sv.addView(column, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            sv.setVisibility(View.GONE);
            body.addView(sv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            sectionScrolls[i] = sv;
            sectionContents[i] = column;
        }
        // 二级页按需构建：冷启动与切主题都要重建整页，先建菜单即可；
        // 真正打开某个二级页时再拼内容（首次打开会多几十毫秒，之后复用）。
        showPage(-1, false);
    }

    /** 首次进入某个二级页时构建它的内容；重复调用无副作用。 */
    private void buildSection(int index) {
        if (index < 0 || index >= PAGE_COUNT || sectionBuilt[index]) return;
        sectionBuilt[index] = true;
        content = sectionContents[index];
        try {
            switch (index) {
                case 0: buildRecording(getContext()); break;
                case 1: buildAppearance(getContext()); break;
                case 2: buildUpdates(getContext()); break;
                case 3: buildData(getContext()); break;
                case 4: buildAbout(getContext()); break;
                case NAV_PAGE: buildNavPage(getContext()); break;
                case CARD_PAGE: buildCardPage(getContext()); break;
                case ANIM_PAGE: buildAnimationPage(getContext()); break;
                default: break;
            }
        } finally {
            content = null;
        }
        refreshState();
    }

    private void buildMenu(LinearLayout parent) {
        buildCommon(parent);
        LinearLayout card = Ui.column(getContext());
        Ui.applyCard(card, theme);
        card.setPadding(Ui.dp(getContext(), 6), Ui.dp(getContext(), 4),
                Ui.dp(getContext(), 6), Ui.dp(getContext(), 4));
        LinearLayout.LayoutParams menuLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        menuLp.topMargin = Ui.dp(getContext(), 12);
        parent.addView(card, menuLp);
        int[] icons = {Icons.of("timer"), Icons.of("dark"), Icons.of("download"),
                Icons.of("upload"), Icons.of("info")};
        // 重要级：外观（最常改）/ 记录（核心功能）；资讯已独立到底栏
        int[] primary = {1, 0};
        boolean first = true;
        for (int index : primary) {
            if (!first) addDivider(card);
            first = false;
            statusRow(card, icons[index], PAGE_TITLES[index], PAGE_SUBS[index], "", true,
                    () -> showPage(index));
        }

        LinearLayout more = Ui.column(getContext());
        Ui.applyCard(more, theme);
        more.setPadding(Ui.dp(getContext(), 6), Ui.dp(getContext(), 4),
                Ui.dp(getContext(), 6), Ui.dp(getContext(), 4));
        LinearLayout.LayoutParams moreLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        moreLp.topMargin = Ui.dp(getContext(), 12);
        parent.addView(more, moreLp);
        // 低频但重要：数据（备份/账号）；最低：关于
        statusRow(more, icons[3], PAGE_TITLES[3], PAGE_SUBS[3], "", true, () -> showPage(3));
        addDivider(more);
        statusRow(more, icons[4], PAGE_TITLES[4], PAGE_SUBS[4], "", true, () -> showPage(4));
    }

    /** 一级菜单/二级页切换；返回 true 表示当前在二级页。 */
    public boolean goBack() {
        if (subPage < 0) return false;
        if (fromStats && subPage == 0) {
            fromStats = false;
            host.openStats();
            return true;
        }
        if (!pageHistory.isEmpty()) {
            int back = pageHistory.pop();
            navigatingBack = true;
            showPage(back);
            navigatingBack = false;
            return true;
        }
        showPage(-1);
        return true;
    }

    public int subPage() {
        return subPage;
    }

    public void setSubPage(int index) {
        showPage(index, false);
    }

    private void showPage(int index) {
        showPage(index, true);
    }

    private void showPage(int index, boolean animate) {
        if (index == 2 && !com.dsh.gamedock.core.Features.UPDATES) index = -1;
        if (index < -1 || index >= PAGE_COUNT) index = -1;
        if (index != 0) fromStats = false;
        int previous = subPage;
        if (!navigatingBack && index >= 0 && previous >= 0 && previous != index) {
            pageHistory.push(previous);
        }
        subPage = index;
        boolean wasBuilt = index >= 0 && index < PAGE_COUNT && sectionBuilt[index];
        if (index >= 0) buildSection(index);
        if (index == 4 && wasBuilt && Prefs.get().rootEnhance()) refreshRootState(false);
        headerTitle.setText(index < 0 ? "设置" : PAGE_TITLES[index]);
        headerTitle.setTextSize(com.dsh.gamedock.ui.M3E.HEADLINE_LARGE);
        headerSubtitle.setText(index < 0 ? "外观、记录与数据" : PAGE_SUBS[index]);
        backButton.setVisibility(index < 0 ? View.GONE : View.VISIBLE);
        View target = index < 0 ? menuScroll : sectionScrolls[index];
        for (int i = 0; i < PAGE_COUNT; i++) {
            if (sectionScrolls[i] != target) sectionScrolls[i].setVisibility(View.GONE);
        }
        if (menuScroll != target) menuScroll.setVisibility(View.GONE);
        target.setVisibility(View.VISIBLE);
        target.animate().cancel();
        if (animate && previous != index) {
            boolean back = index < 0 || (previous >= 0 && index < previous);
            // 只做淡入+轻微缩放，不做纵向位移，避免打开子页时“上跳”。
            target.setAlpha(0f);
            target.setTranslationY(0f);
            target.setScaleX(back ? 1.02f : 0.98f);
            target.setScaleY(back ? 1.02f : 0.98f);
            target.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                    .setDuration(Motion.duration(back ? 220 : 260))
                    .setInterpolator(Motion.EMPHASIZED).start();
        } else {
            target.setAlpha(1f);
            target.setTranslationY(0f);
            target.setScaleX(1f);
            target.setScaleY(1f);
        }
        if (glassHeaderDock != null) glassHeaderDock.invalidate();
    }

    private ScrollView activeScroll() {
        return subPage < 0 ? menuScroll : sectionScrolls[subPage];
    }

    private LinearLayout section(String label) {
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (label != null && !label.isEmpty()) {
            TextView title = Ui.text(getContext(), label, 12f, theme.primary, Typeface.BOLD);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.leftMargin = Ui.dp(getContext(), 6);
            tlp.topMargin = Ui.dp(getContext(), 18);
            tlp.bottomMargin = Ui.dp(getContext(), 7);
            content.addView(title, tlp);
        } else {
            cardLp.topMargin = Ui.dp(getContext(), 12);
        }
        LinearLayout card = Ui.column(getContext());
        Ui.applyCard(card, theme);
        card.setPadding(Ui.dp(getContext(), 6), Ui.dp(getContext(), 4),
                Ui.dp(getContext(), 6), Ui.dp(getContext(), 4));
        content.addView(card, cardLp);
        return card;
    }

    private View addDivider(LinearLayout card) {
        View divider = Ui.divider(getContext(), theme);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(getContext(), 0.5f)));
        dlp.leftMargin = Ui.dp(getContext(), theme.liquidGlass ? 56 : 43);
        dlp.rightMargin = Ui.dp(getContext(), 14);
        card.addView(divider, dlp);
        return divider;
    }

    private static final class RowRef {
        ListRow row;
        TextView title;
        TextView subtitle;
        TextView status;
    }

    /** 状态行：图标 + 标题 + 副标题 + 尾部状态文字（可选箭头）。 */
    private RowRef statusRow(LinearLayout card, int iconRes, String title, String subtitle,
                             String statusText, boolean chevron, Runnable click) {
        ListRow row = new ListRow(getContext(), theme)
                .icon(iconRes)
                .title(title)
                .subtitle(subtitle)
                .status(statusText == null ? "" : statusText)
                .clickable(click);
        if (chevron) row.chevron();
        card.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        RowRef ref = new RowRef();
        ref.row = row;
        ref.title = row.titleView();
        ref.subtitle = row.subtitleView();
        ref.status = row.statusView();
        return ref;
    }

    /** 开关行：行内自带 M3Switch，点整行等同点开关。 */
    private void switchRow(LinearLayout card, int iconRes, String title, String subtitle,
                           boolean checked, M3Switch.OnCheckedChange onChange) {
        M3Switch sw = new M3Switch(getContext(), theme, checked);
        sw.setContentDescription(title);
        sw.setOnCheckedChange(onChange);
        card.addView(toggleRow(getContext(), iconRes, title, subtitle, sw),
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** 用已创建好的开关拼一行（供 refreshState 复用同一个开关）。 */
    private LinearLayout toggleRow(Context context, int icon, String title, String subtitle,
                                   M3Switch sw) {
        sw.setContentDescription(title);
        return new ListRow(context, theme)
                .icon(icon)
                .title(title)
                .subtitle(subtitle)
                .trailing(sw)
                .tap(() -> {
                    if (sw.isEnabled()) sw.performClick();
                });
    }

    /** 一级页外露的常用项：双体系界面风格预览切换 + 深浅模式 + 两个基础权限。 */
    private void buildCommon(LinearLayout parent) {
        Context context = getContext();
        LinearLayout card = Ui.column(context);
        Ui.applyCard(card, theme);
        card.setPadding(Ui.dp(context, 6), Ui.dp(context, 4),
                Ui.dp(context, 6), Ui.dp(context, 4));
        parent.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout themeBlock = Ui.column(context);
        themeBlock.setPadding(Ui.dp(context, 10), Ui.dp(context, 12),
                Ui.dp(context, 10), Ui.dp(context, 12));
        themeBlock.addView(Ui.text(context, "界面风格",
                com.dsh.gamedock.ui.M3E.TITLE_MEDIUM, theme.onSurface, Typeface.BOLD));

        LinearLayout.LayoutParams showLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        showLp.topMargin = Ui.dp(context, 10);
        themeBlock.addView(buildStyleShowcase(context), showLp);

        TextView modeLabel = Ui.text(context, "深浅外观", 12f,
                theme.onSurfaceVariant, Typeface.BOLD);
        LinearLayout.LayoutParams modeLabelLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        modeLabelLp.topMargin = Ui.dp(context, 14);
        themeBlock.addView(modeLabel, modeLabelLp);

        int themeInitial = themeModeFrom >= 0 ? themeModeFrom : Prefs.get().themeMode();
        themeSegmented = new SegmentedControl(context, theme,
                new String[]{"跟随系统", "浅色", "深色"}, themeInitial, index -> {
                    if (Prefs.get().themeMode() == index) return;
                    themeModeFromTap = Prefs.get().themeMode();
                    Prefs.get().setThemeMode(index);
                    Theme.invalidate();
                    host.onThemeChanged();
                });
        LinearLayout.LayoutParams segLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 44));
        segLp.topMargin = Ui.dp(context, 8);
        themeBlock.addView(themeSegmented, segLp);
        card.addView(themeBlock, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 权限单独成组，不与主题混在一张卡里。
        LinearLayout perm = Ui.column(context);
        Ui.applyCard(perm, theme);
        perm.setPadding(Ui.dp(context, 6), Ui.dp(context, 4),
                Ui.dp(context, 6), Ui.dp(context, 4));
        LinearLayout.LayoutParams permLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        permLp.topMargin = Ui.dp(context, 12);
        parent.addView(perm, permLp);
        card = perm;

        RowRef usage = statusRow(card, Icons.of("history"), "使用情况访问", null,
                "", true, host::requestUsageAccess);
        usageStatus = usage.status;
        addDivider(card);

        RowRef notif = statusRow(card, Icons.of("verified"), "通知权限", null,
                "", true, host::requestNotifications);
        notificationStatus = notif.status;
    }

    /** 双设计体系可视化切换卡片：左「Material 3」、右「Miuix 澎湃玻璃」，点选即整套界面体系切换。 */
    private View buildStyleShowcase(Context context) {
        boolean isGlass = Prefs.get().liquidGlass();
        LinearLayout row = Ui.row(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        View m3Card = stylePreviewCard(context, false, !isGlass, "Material 3", "莫奈扁平材质");
        View glassCard = stylePreviewCard(context, true, isGlass, "Miuix 澎湃玻璃", "超椭圆 · 实时柔光");
        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        leftLp.rightMargin = Ui.dp(context, 6);
        LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rightLp.leftMargin = Ui.dp(context, 6);
        row.addView(m3Card, leftLp);
        row.addView(glassCard, rightLp);
        return row;
    }

    private View stylePreviewCard(Context context, boolean glassOption, boolean selected,
                                  String title, String caption) {
        LinearLayout box = Ui.column(context);
        box.setPadding(Ui.dp(context, 8), Ui.dp(context, 8), Ui.dp(context, 8), Ui.dp(context, 10));
        int bg = selected
                ? Theme.alpha(theme.primary, theme.dark ? 0.16f : 0.10f)
                : Theme.alpha(theme.surfaceContainerHighest, theme.dark ? 0.36f : 0.50f);
        int stroke = selected
                ? theme.primary
                : Theme.alpha(theme.outlineVariant, theme.dark ? 0.28f : 0.42f);
        box.setBackground(Ui.roundedStroke(context, bg, com.dsh.gamedock.ui.M3E.SHAPE_L,
                stroke, selected ? 1.5f : 0.75f));
        box.setClickable(true);
        box.setFocusable(true);
        Ui.setRipple(box, theme, com.dsh.gamedock.ui.M3E.SHAPE_L);
        Ui.pressScale(box);
        box.setOnClickListener(v -> {
            if (Prefs.get().liquidGlass() == glassOption) return;
            Prefs.get().setLiquidGlass(glassOption);
            Theme.invalidate();
            host.onThemeChanged();
        });

        ThemeStylePreview preview = new ThemeStylePreview(context, theme, glassOption);
        box.addView(preview, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 88)));

        LinearLayout metaRow = Ui.row(context);
        metaRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = Ui.dp(context, 8);
        TextView titleTv = Ui.text(context, title, 13f,
                selected ? theme.primary : theme.onSurface, Typeface.BOLD);
        metaRow.addView(titleTv, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (selected) {
            View dot = new View(context);
            dot.setBackground(Ui.rounded(context, theme.primary, com.dsh.gamedock.ui.M3E.SHAPE_FULL));
            metaRow.addView(dot, new LinearLayout.LayoutParams(Ui.dp(context, 7), Ui.dp(context, 7)));
        }
        box.addView(metaRow, mlp);

        TextView capTv = Ui.text(context, caption, 11f, theme.onSurfaceVariant, Typeface.NORMAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = Ui.dp(context, 2);
        box.addView(capTv, clp);
        return box;
    }

    private void buildRecording(Context context) {
        LinearLayout card = section(null);

        autoSwitch = new M3Switch(context, theme, Prefs.get().autoTrack());
        autoSwitch.setOnCheckedChange(checked -> {
            Prefs.get().setAutoTrack(checked);
            if (!checked) {
                com.dsh.gamedock.track.GameWatchService.stop(context);
            } else if (UsageAccess.has(context)) {
                com.dsh.gamedock.track.GameWatchService.start(context);
            }
        });
        LinearLayout autoRow = toggleRow(context, Icons.of("sync"), "后台记录", null, autoSwitch);
        card.addView(autoRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addDivider(card);

        RowRef battery = statusRow(card, Icons.of("battery"), "电池优化", null,
                "", true, host::grantBatteryExemption);
        batteryStatus = battery.status;
        addDivider(card);

        liveSwitch = new M3Switch(context, theme, Prefs.get().liveNotification());
        liveSwitch.setOnCheckedChange(checked -> Prefs.get().setLiveNotification(checked));
        LinearLayout liveRow = toggleRow(context, Icons.of("timer"), "实时通知", null, liveSwitch);
        card.addView(liveRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addDivider(card);

        M3Switch diarySwitch = new M3Switch(context, theme, Prefs.get().diaryReminder());
        diarySwitch.setOnCheckedChange(checked -> {
            Prefs.get().setDiaryReminder(checked);
            final Context app = context.getApplicationContext();
            IO.execute(() -> {
                if (!checked) {
                    com.dsh.gamedock.track.DiaryReminder.cancelAll(app);
                } else {
                    com.dsh.gamedock.track.DiaryReminder.reschedulePending(app);
                }
            });
        });
        LinearLayout diaryRow = toggleRow(context, Icons.of("diary"), "游戏日记提醒",
                "游玩满 45 分钟，退出游戏时轻轻提醒写一句", diarySwitch);
        card.addView(diaryRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addDivider(card);

        LinearLayout pauseBlock = Ui.column(context);
        pauseBlock.setPadding(Ui.dp(context, 10), Ui.dp(context, 12),
                Ui.dp(context, 10), Ui.dp(context, 12));
        pauseBlock.addView(Ui.text(context, "通知暂停时长", 14f, theme.onSurface,
                Typeface.NORMAL));
        SegmentedControl pauseControl = pauseControl(context);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 44));
        plp.topMargin = Ui.dp(context, 8);
        pauseBlock.addView(pauseControl, plp);
        card.addView(pauseBlock, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addDivider(card);
        LinearLayout ignoreBlock = Ui.column(context);
        // 与上面的「通知暂停时长」保持同样的左右内缩，分段控件才不会贴着卡片边缘。
        ignoreBlock.setPadding(Ui.dp(context, 10), Ui.dp(context, 14),
                Ui.dp(context, 10), Ui.dp(context, 14));

        // 标题行：左边标题，右边当前生效阈值（选 10/20/30 秒时也有得看）。
        LinearLayout ignoreHead = Ui.row(context);
        ignoreHead.setGravity(Gravity.CENTER_VERTICAL);
        ignoreHead.addView(Ui.text(context, "忽略过短记录", 15.0f,
                        this.theme.onSurface, Typeface.BOLD),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView ignoreValue = Ui.text(context, ignoreLabel(Prefs.get().ignorePreset()),
                13.0f, this.theme.primary, Typeface.BOLD);
        ignoreHead.addView(ignoreValue, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        ignoreBlock.addView(ignoreHead);

        TextView ignoreHint = Ui.text(context, "短于此时长的误触不计入记录",
                12.0f, this.theme.onSurfaceVariant, Typeface.NORMAL);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hintLp.topMargin = Ui.dp(context, 3.0f);
        ignoreBlock.addView(ignoreHint, hintLp);

        SegmentedControl ignoreControl = new SegmentedControl(context, theme,
                new String[]{"10 秒", "20 秒", "30 秒", "自定义"},
                Prefs.get().ignorePreset(), index -> {
                    Prefs.get().setIgnorePreset(index);
                    host.reloadLibrary();
                });
        LinearLayout.LayoutParams ignoreLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 44.0f));
        ignoreLp.topMargin = Ui.dp(context, 10.0f);
        ignoreBlock.addView(ignoreControl, ignoreLp);

        // 自定义秒数：仅当选择「自定义」时显示。滑杆两端标出范围，当前值只在上方标题行显示，
        // 避免拖动时右侧数字宽度变化把滑杆挤来挤去。
        final LinearLayout customRow = Ui.row(context);
        customRow.setGravity(Gravity.CENTER_VERTICAL);
        final ValueBar customBar = new ValueBar(context,
                this.theme, 1f, 120f, 1f, Prefs.get().ignoreCustomSeconds());
        customBar.setOnValue(value -> {
            int v = Math.round(value);
            Prefs.get().setIgnoreCustomSeconds(v);
            ignoreValue.setText(v + " 秒");
        });
        customRow.addView(Ui.text(context, "1 秒", 11.0f,
                this.theme.onSurfaceVariant, Typeface.NORMAL));
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                0, Ui.dp(context, 34.0f), 1f);
        barLp.leftMargin = Ui.dp(context, 10.0f);
        barLp.rightMargin = Ui.dp(context, 10.0f);
        customRow.addView(customBar, barLp);
        customRow.addView(Ui.text(context, "120 秒", 11.0f,
                this.theme.onSurfaceVariant, Typeface.NORMAL));
        LinearLayout.LayoutParams crLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        crLp.topMargin = Ui.dp(context, 6.0f);
        customRow.setVisibility(Prefs.get().ignorePreset() == 3 ? View.VISIBLE : View.GONE);
        ignoreBlock.addView(customRow, crLp);
        ignoreControl.setOnSelect(index -> {
            boolean show = index == 3;
            ignoreValue.setText(ignoreLabel(index));
            if (show) {
                // 淡入 + 轻微上浮，避免卡片突然长高一块。
                customRow.setAlpha(0f);
                customRow.setTranslationY(Ui.dp(context, 6));
                customRow.setVisibility(View.VISIBLE);
                customRow.animate().alpha(1f).translationY(0f)
                        .setDuration(Motion.duration(Motion.SHORT)).start();
            } else {
                customRow.animate().cancel();
                customRow.setVisibility(View.GONE);
            }
        });
        card.addView(ignoreBlock, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** 「忽略过短记录」标题右侧显示的当前阈值。 */
    private static String ignoreLabel(int preset) {
        switch (preset) {
            case 0: return "10 秒";
            case 1: return "20 秒";
            case 3: return Prefs.get().ignoreCustomSeconds() + " 秒";
            default: return "30 秒";
        }
    }

    /** 通知栏“暂停”的时长：15 / 30 / 60 / 120 分钟。 */
    private SegmentedControl pauseControl(Context context) {
        int[] values = {15, 30, 60, 120};
        String[] labels = {"15 分钟", "30 分钟", "1 小时", "2 小时"};
        int index = 2;
        for (int i = 0; i < values.length; i++) {
            if (values[i] == Prefs.get().pauseMinutes()) index = i;
        }
        return new SegmentedControl(context, theme, labels, index,
                i -> Prefs.get().setPauseMinutes(values[i]));
    }

    /** 由统计页进入时设置：返回键先回统计页。 */
    public void setFromStats(boolean value) {
        this.fromStats = value;
    }

    private void buildAppearance(Context context) {
        LinearLayout section = section(null);
        section.setPadding(Ui.dp(context, 14), Ui.dp(context, 4),
                Ui.dp(context, 14), Ui.dp(context, 4));
        LinearLayout styleBlock = Ui.column(context);
        styleBlock.setPadding(0, Ui.dp(context, 14), 0, Ui.dp(context, 14));
        styleBlock.addView(Ui.text(context, "界面风格", 14f, theme.onSurface, Typeface.BOLD));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = Ui.dp(context, 10);
        styleBlock.addView(buildStyleShowcase(context), sLp);
        section.addView(styleBlock, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addDivider(section);

        LinearLayout colorBlock = Ui.column(context);
        colorBlock.setPadding(0, Ui.dp(context, 14), 0, Ui.dp(context, 14));
        colorBlock.addView(Ui.text(context, theme.liquidGlass ? "专属色彩" : "配色",
                14f, theme.onSurface, Typeface.NORMAL));
        LinearLayout.LayoutParams cgLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cgLp.topMargin = Ui.dp(context, 8);
        colorBlock.addView(theme.liquidGlass
                ? buildGlassPaletteCard(context) : buildColorGrid(context), cgLp);
        section.addView(colorBlock, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addDivider(section);

        statusRow(section, Icons.of("cardstyle"), "卡片",
                "继续游玩卡片与全部游戏卡片的背景取色", "", true, () -> showPage(CARD_PAGE));
        addDivider(section);
        statusRow(section, Icons.of("grid"), "底栏", PAGE_SUBS[NAV_PAGE], "", true, () -> showPage(NAV_PAGE));
        addDivider(section);
        statusRow(section, Icons.of("bolt"), "动画",
                "页面切换与动画速率（全局生效）", "", true, () -> showPage(ANIM_PAGE));
        addDivider(section);
        switchRow(section, Icons.of("play"), "显示继续游玩卡片", null,
                Prefs.get().heroEnabled(), host::setHeroEnabled);
        addDivider(section);
        switchRow(section, Icons.of("apps"), "磨砂面板", "面板与弹窗背后的模糊效果",
                Prefs.get().frostedGlass(), checked -> Prefs.get().setFrostedGlass(checked));
    }

    /** 动画页：页面切换与动画速率（全局生效），入口在外观页底栏下方。 */
    private void buildAnimationPage(Context context) {
        LinearLayout page = section(null);
        page.setPadding(Ui.dp(context, 14), Ui.dp(context, 4),
                Ui.dp(context, 14), Ui.dp(context, 4));

        LinearLayout motionBlock = Ui.column(context);
        motionBlock.setPadding(Ui.dp(context, 10), Ui.dp(context, 10),
                Ui.dp(context, 10), Ui.dp(context, 10));
        motionBlock.addView(Ui.text(context, "页面切换", 14f, theme.onSurface, Typeface.NORMAL));
        SegmentedControl motionControl = new SegmentedControl(context, theme,
                new String[]{"滑动", "淡入", "缩放", "扩散"},
                Prefs.get().pageMotion(), index -> Prefs.get().setPageMotion(index));
        LinearLayout.LayoutParams motionLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 44));
        motionLp.topMargin = Ui.dp(context, 8);
        motionBlock.addView(motionControl, motionLp);
        page.addView(motionBlock, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addDivider(page);

        LinearLayout speedBlock = Ui.column(context);
        speedBlock.setPadding(0, Ui.dp(context, 14), 0, Ui.dp(context, 14));
        speedBlock.addView(Ui.text(context, "动画速率", 14f, theme.onSurface, Typeface.NORMAL));
        final ValueBar speedBar = new ValueBar(context, theme, 0.5f, 2.0f, 0.05f,
                Prefs.get().animCustomSpeed());
        final TextView speedText = Ui.text(context,
                String.format(Locale.ROOT, "%.2f×", Prefs.get().animCustomSpeed()),
                12f, theme.primary, Typeface.BOLD);
        SegmentedControl speedPreset = new SegmentedControl(context, theme,
                new String[]{"快速", "标准", "舒缓", "自定义"},
                Prefs.get().animPreset(), index -> {
                    Prefs.get().setAnimPreset(index);
                    boolean custom = index == 3;
                    speedBar.setVisibility(custom ? View.VISIBLE : View.GONE);
                    speedText.setVisibility(custom ? View.VISIBLE : View.GONE);
                    if (custom) {
                        float speed = Prefs.get().animCustomSpeed();
                        speedBar.setValue(speed);
                        speedText.setText(String.format(Locale.ROOT, "%.2f×", speed));
                    }
                });
        LinearLayout.LayoutParams presetLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 44));
        presetLp.topMargin = Ui.dp(context, 8);
        speedBlock.addView(speedPreset, presetLp);

        LinearLayout sliderRow = Ui.row(context);
        LinearLayout.LayoutParams sliderLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sliderLp.topMargin = Ui.dp(context, 4);
        sliderRow.addView(speedBar, new LinearLayout.LayoutParams(0, Ui.dp(context, 34), 1f));
        speedText.setGravity(Gravity.END);
        sliderRow.addView(speedText, new LinearLayout.LayoutParams(
                Ui.dp(context, 54), ViewGroup.LayoutParams.WRAP_CONTENT));
        speedBlock.addView(sliderRow, sliderLp);

        boolean customSpeed = Prefs.get().animPreset() == 3;
        speedBar.setVisibility(customSpeed ? View.VISIBLE : View.GONE);
        speedText.setVisibility(customSpeed ? View.VISIBLE : View.GONE);
        speedBar.setLabel("动画速率");
        speedBar.setFormat(v -> String.format(Locale.ROOT, "%.2f×", v));
        speedBar.setOnValue(v -> {
            Prefs.get().setAnimCustomSpeed(v);
            Prefs.get().setAnimPreset(3);
            speedText.setText(String.format(Locale.ROOT, "%.2f×", v));
        });
        page.addView(speedBlock, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 自适应：动画跟随系统缩放；系统关掉动画（缩放 0）时本应用也直接跳过。
        addDivider(page);
        LinearLayout followBlock = Ui.column(context);
        followBlock.setPadding(0, Ui.dp(context, 2), 0, Ui.dp(context, 2));
        M3Switch followSwitch = new M3Switch(context, theme, Prefs.get().animFollowSystem());
        followSwitch.setOnCheckedChange(checked -> Prefs.get().setAnimFollowSystem(checked));
        followBlock.addView(toggleRow(context, Icons.of("bolt"), "跟随系统（自适应）", "", followSwitch));
        page.addView(followBlock, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void buildCardPage(Context context) {
        LinearLayout section = section(null);
        LinearLayout block = Ui.column(context);
        // 与「动画」页一致：14dp 内缩，分段控件不贴着卡片边缘。
        block.setPadding(Ui.dp(context, 14.0f), Ui.dp(context, 12.0f),
                Ui.dp(context, 14.0f), Ui.dp(context, 12.0f));
        TextView heroLabel = Ui.text(context, "继续游玩卡片背景", 15.0f, this.theme.onSurface, 1);
        block.addView(heroLabel);
        SegmentedControl hero = new SegmentedControl(context, this.theme,
                new String[]{"图标取色", "跟随主题", "描边", "渐变"}, Prefs.get().heroStyle(),
                index -> {
                    host.setHeroStyle(index);
                    host.reloadLibrary();
                });
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, Ui.dp(context, 44.0f));
        hlp.topMargin = Ui.dp(context, 8.0f);
        block.addView(hero, hlp);
        section.addView(block, new LinearLayout.LayoutParams(-1, -2));
        addDivider(section);

        LinearLayout block2 = Ui.column(context);
        block2.setPadding(Ui.dp(context, 14.0f), Ui.dp(context, 12.0f),
                Ui.dp(context, 14.0f), Ui.dp(context, 12.0f));
        TextView gridLabel = Ui.text(context, "全部游戏卡片背景", 15.0f, this.theme.onSurface, 1);
        block2.addView(gridLabel);
        SegmentedControl grid = new SegmentedControl(context, this.theme,
                new String[]{"图标取色", "跟随主题", "描边", "渐变"}, Prefs.get().cardTint(),
                index -> {
                    Prefs.get().setCardTint(index);
                    // 立刻重绘游戏库卡片，不必等下次刷新。
                    host.reloadLibrary();
                });
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-1, Ui.dp(context, 44.0f));
        glp.topMargin = Ui.dp(context, 8.0f);
        block2.addView(grid, glp);
        section.addView(block2, new LinearLayout.LayoutParams(-1, -2));

    }

    private void buildNavPage(Context context) {
        LinearLayout card = section(null);
        switchRow(card, Icons.of("grid"), "悬浮底栏", null,
                Prefs.get().floatingNav(), host::setFloatingNav);
        addDivider(card);

        LinearLayout block = Ui.column(context);
        block.setPadding(Ui.dp(context, 10), Ui.dp(context, 10),
                Ui.dp(context, 10), Ui.dp(context, 12));
        block.addView(valueSlider(context, "上侧高度", null,
                0f, 26f, 1f, Prefs.get().navTopPadDp(),
                value -> {
                    int v = Math.round(value);
                    Prefs.get().setNavTopPadDp(v);
                    host.refreshNavStyle();
                    return v + "dp";
                }));
        block.addView(valueSlider(context, "下侧高度", null,
                0f, 40f, 1f, Prefs.get().navBottomGapDp(),
                value -> {
                    int v = Math.round(value);
                    Prefs.get().setNavBottomGapDp(v);
                    host.refreshNavStyle();
                    return v + "dp";
                }));
        block.addView(valueSlider(context, "宽度", null,
                0f, 48f, 1f, Prefs.get().navSideMarginDp(),
                value -> {
                    int v = Math.round(value);
                    Prefs.get().setNavSideMarginDp(v);
                    host.refreshNavStyle();
                    return v + "dp";
                }));
        block.addView(valueSlider(context, "圆角", null,
                0f, 38f, 1f, Prefs.get().navRadiusDp(),
                value -> {
                    int v = Math.round(value);
                    Prefs.get().setNavRadiusDp(v);
                    host.refreshNavStyle();
                    return v + "dp";
                }));
        card.addView(block, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

    }

    private interface ValueFormat {
        /** 应用数值并返回右侧显示文本。 */
        String apply(float value);
    }

    /** 一行“标题 + 数值 + 滑杆”，拖动时实时回调（高度/圆角这类即时生效的样式用）。 */
    private View valueSlider(Context context, String title, String subtitle,
                             float min, float max, float step, float initial,
                             ValueFormat format) {
        LinearLayout block = Ui.column(context);
        LinearLayout head = Ui.row(context);
        head.addView(Ui.text(context, title, 13f, theme.onSurface, Typeface.NORMAL),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView value = Ui.text(context, format.apply(initial), 12f, theme.primary,
                Typeface.BOLD);
        value.setGravity(Gravity.END);
        head.addView(value, new LinearLayout.LayoutParams(Ui.dp(context, 64),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        block.addView(head, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (subtitle != null && !subtitle.isEmpty()) {
            block.addView(Ui.text(context, subtitle, 11f, theme.onSurfaceVariant,
                    Typeface.NORMAL));
        }
        ValueBar bar = new ValueBar(context, theme, min, max, step, initial);
        // 读屏念“标题，当前值”，与右侧数值文字同一套格式化。
        bar.setLabel(title);
        bar.setFormat(v -> format.apply(v));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 34));
        blp.topMargin = Ui.dp(context, 2);
        bar.setOnValue(v -> value.setText(format.apply(v)));
        block.addView(bar, blp);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(context, 4);
        block.setLayoutParams(lp);
        return block;
    }

    private View buildColorGrid(Context context) {
        LinearLayout grid = Ui.column(context);
        java.util.List<ThemeColor> normalPresets = new java.util.ArrayList<>();
        for (ThemeColor c : ThemeColor.values()) {
            if (!c.isGlass()) normalPresets.add(c);
        }
        boolean monetSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S;
        boolean monetSelected = Prefs.get().dynamicColor() && monetSupported;
        int colorIndex = Prefs.get().colorSeed();
        if (ThemeColor.of(colorIndex).isGlass()) colorIndex = ThemeColor.PURPLE.index();
        int total = normalPresets.size() + 1;
        int columns = 3;
        for (int row = 0; row < (total + columns - 1) / columns; row++) {
            LinearLayout rowView = Ui.row(context);
            for (int col = 0; col < columns; col++) {
                int index = row * columns + col;
                View chip;
                if (index >= total) {
                    chip = new View(context);
                } else if (index == 0) {
                    chip = colorChip(context, null, monetSelected, monetSupported);
                } else {
                    ThemeColor preset = normalPresets.get(index - 1);
                    chip = colorChip(context, preset,
                            !monetSelected && colorIndex == preset.index(), true);
                }
                rowView.addView(chip, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (row > 0) rlp.topMargin = Ui.dp(context, 4);
            grid.addView(rowView, rlp);
        }
        return grid;
    }

    /** Miuix 澎湃玻璃模式下的官方色板说明卡：切回 Material 3 即恢复自定义莫奈配色。 */
    private View buildGlassPaletteCard(Context context) {
        LinearLayout tile = Ui.row(context);
        tile.setGravity(Gravity.CENTER_VERTICAL);
        tile.setPadding(Ui.dp(context, 12), Ui.dp(context, 12),
                Ui.dp(context, 14), Ui.dp(context, 12));
        tile.setBackground(com.dsh.gamedock.ui.theme.LiquidGlass.pillDrawable(
                context, theme, com.dsh.gamedock.ui.M3E.SHAPE_L));

        View orb = new View(context);
        GradientDrawable orbBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                theme.dark
                        ? new int[]{0xFF4788FF, 0xFF277AF7, 0xFF1A2A44}
                        : new int[]{0xFF6BA6FF, 0xFF3482FF, 0xFFDCEBFF});
        orbBg.setShape(GradientDrawable.OVAL);
        orbBg.setStroke(Math.max(1, Ui.dp(context, 0.75f)), Theme.alpha(Color.WHITE, theme.dark ? 0.35f : 0.85f));
        orb.setBackground(orbBg);
        tile.addView(orb, new LinearLayout.LayoutParams(Ui.dp(context, 30), Ui.dp(context, 30)));

        LinearLayout texts = Ui.column(context);
        texts.addView(Ui.text(context, theme.dark ? "Miuix 澎湃深色" : "Miuix 澎湃浅色",
                13.5f, theme.onSurface, Typeface.BOLD));
        TextView sub = Ui.text(context, "Miuix 官方 HyperOS 色板 · 切回 Material 3 可选 9 种配色",
                11f, theme.onSurfaceVariant, Typeface.NORMAL);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(context, 2);
        texts.addView(sub, slp);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = Ui.dp(context, 12);
        tile.addView(texts, tlp);
        return tile;
    }

    private View colorChip(Context context, ThemeColor preset, boolean selected, boolean enabled) {
        boolean monet = preset == null;
        LinearLayout chip = Ui.column(context);
        chip.setGravity(Gravity.CENTER_HORIZONTAL);
        chip.setMinimumHeight(Ui.dp(context, 62));
        chip.setPadding(Ui.dp(context, 2), Ui.dp(context, 4),
                Ui.dp(context, 2), Ui.dp(context, 4));
        chip.setClickable(enabled);
        chip.setFocusable(enabled);
        if (enabled) {
            Ui.setRipple(chip, theme, 12);
            Ui.pressScale(chip);
            chip.setOnClickListener(v -> {
                if (monet) {
                    if (!Prefs.get().dynamicColor() || Prefs.get().liquidGlass()) {
                        Prefs.get().setDynamicColor(true);
                        Prefs.get().setLiquidGlass(false);
                        Theme.invalidate();
                        int[] loc = new int[2];
                        v.getLocationOnScreen(loc);
                        host.switchIconColor(true, Prefs.get().colorSeed(),
                                loc[0] + v.getWidth() / 2f, loc[1] + v.getHeight() / 2f);
                    }
                } else {
                    boolean wasDynamic = Prefs.get().dynamicColor();
                    boolean wasGlass = Prefs.get().liquidGlass();
                    int current = Prefs.get().colorSeed();
                    if (wasDynamic || wasGlass || current != preset.index()) {
                        Prefs.get().setDynamicColor(false);
                        Prefs.get().setColorSeed(preset.index());
                        Prefs.get().setLiquidGlass(false);
                        Theme.invalidate();
                        int[] loc = new int[2];
                        v.getLocationOnScreen(loc);
                        host.switchIconColor(false, preset.index(),
                                loc[0] + v.getWidth() / 2f, loc[1] + v.getHeight() / 2f);
                    }
                }
            });
        } else {
            chip.setAlpha(0.38f);
        }

        FrameLayout ring = new FrameLayout(context);
        int ringSize = Ui.dp(context, 36);
        int dotSize = Ui.dp(context, 26);
        ring.setBackground(selected
                ? Ui.roundedStroke(context, Color.TRANSPARENT, com.dsh.gamedock.ui.M3E.SHAPE_FULL, theme.primary, 2)
                : Ui.rounded(context, Color.TRANSPARENT, com.dsh.gamedock.ui.M3E.SHAPE_FULL));
        View dot = new View(context);
        if (monet) {
            GradientDrawable gradient = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{0xFF8E7CFF, 0xFF00B8A9, 0xFFFFB300, 0xFFE85D75});
            gradient.setShape(GradientDrawable.OVAL);
            dot.setBackground(gradient);
        } else {
            dot.setBackground(Ui.rounded(context, Theme.swatch(preset, theme.dark),
                    com.dsh.gamedock.ui.M3E.SHAPE_FULL));
        }
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(dotSize, dotSize, Gravity.CENTER);
        ring.addView(dot, dlp);
        chip.addView(ring, new LinearLayout.LayoutParams(ringSize, ringSize));

        TextView label = Ui.text(context, monet ? "莫奈取色" : preset.label, 11f,
                selected ? theme.primary : theme.onSurfaceVariant,
                selected ? Typeface.BOLD : Typeface.NORMAL);
        label.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = Ui.dp(context, 3);
        chip.addView(label, llp);
        return chip;
    }

    private void buildUpdates(Context context) {
        LinearLayout card = section(null);

        M3Switch notify = new M3Switch(context, theme, Prefs.get().updateNotify());
        notify.setOnCheckedChange(checked -> Prefs.get().setUpdateNotify(checked));
        card.addView(toggleRow(context, Icons.of("bell"), "更新提醒", null, notify),
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addDivider(card);

        M3Switch storeSwitch = new M3Switch(context, theme, Prefs.get().storeCheck());
        storeSwitch.setOnCheckedChange(checked -> {
            Prefs.get().setStoreCheck(checked);
            if (!checked) StoreUpdateChecker.clear(context);
            host.reloadLibrary();
            refreshState();
            if (checked) host.checkUpdates();
        });
        card.addView(toggleRow(context, Icons.of("download"), "联网检查商店更新", null, storeSwitch),
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addDivider(card);

        RowRef check = statusRow(card, Icons.of("sync"), "检查游戏更新", null,
                "", true, host::checkUpdates);
        updateStatus = check.status;
        // QA：长按“检查游戏更新”可模拟一条“可更新”结果，便于验证提示链路。
        check.row.setOnLongClickListener(v -> {
            host.simulateStoreUpdate();
            return true;
        });
        addDivider(card);

        RowRef available = statusRow(card, Icons.of("download"), "可更新游戏", null,
                "", true, host::openStoreUpdates);
        availableStatus = available.status;
        addDivider(card);

        statusRow(card, Icons.of("history"), "更新记录", null, "", true, host::openUpdates);
    }

    private void buildData(Context context) {
        LinearLayout card = section(null);
        // 登录 B 站：抓资讯不再被匿名风控限制（扫码或手机号都行）。
        biliAccountRow = statusRow(card, Icons.of("verified"), "B 站账号",
                "扫码或手机号登录", "", true,
                () -> {
                    if (Prefs.get().biliCookie().isEmpty()) {
                        com.dsh.gamedock.ui.BiliLoginActivity.open(getContext());
                        return;
                    }
                    new M3Dialog(context, theme, "退出 B 站登录？",
                            "退出后将回到匿名抓取，部分资讯可能被风控限制。",
                            "取消", "退出", theme.error, () -> {
                                Prefs.get().setBiliCookie("");
                                try {
                                    android.webkit.CookieManager cm =
                                            android.webkit.CookieManager.getInstance();
                                    cm.removeAllCookies(null);
                                    cm.flush();
                                } catch (Throwable ignored) {
                                }
                                refreshBiliRow();
                                host.snack("已退出 B 站登录");
                            }).show();
                });
        refreshBiliRow();
        addDivider(card);
        switchRow(card, Icons.of("sync"), "新游戏自动获取资讯",
                "连接 Wi-Fi 时抓取资讯与封面", Prefs.get().newsAutoNewGames(), value -> {
                    Prefs.get().setNewsAutoNewGames(value);
                });
        addDivider(card);
        switchRow(card, Icons.of("phone"), "移动网络下也获取",
                "默认只在 Wi-Fi 下自动抓取", Prefs.get().newsAutoMobile(),
                Prefs.get()::setNewsAutoMobile);
        addDivider(card);
        statusRow(card, Icons.of("upload"), "备份数据", null, "", true, host::backupData);
        addDivider(card);

        LinearLayout autoBlock = Ui.column(context);
        autoBlock.setPadding(Ui.dp(context, 10), Ui.dp(context, 12),
                Ui.dp(context, 10), Ui.dp(context, 12));
        autoBlock.addView(Ui.text(context, "自动备份", 14f, theme.onSurface, Typeface.NORMAL));
        autoSegmented = new SegmentedControl(context, theme,
                new String[]{"关闭", "每天", "每周"}, Prefs.get().autoBackupMode(),
                host::setAutoBackupMode);
        LinearLayout.LayoutParams aslp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 44));
        aslp.topMargin = Ui.dp(context, 8);
        autoBlock.addView(autoSegmented, aslp);
        card.addView(autoBlock, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addDivider(card);

        RowRef dir = statusRow(card, Icons.of("download"), "备份位置", null,
                "", true, host::chooseBackupFolder);
        backupDirStatus = dir.status;
        addDivider(card);

        statusRow(card, Icons.of("sync"), "立即备份", null, "", true, host::backupNow);
        addDivider(card);

        RowRef last = statusRow(card, Icons.of("clock"), "上次备份", null,
                "", false, this::showBackupInfo);
        backupTimeStatus = last.status;
        addDivider(card);
        statusRow(card, Icons.of("history"), "恢复数据", null, "", true, host::restoreData);
        addDivider(card);
        statusRow(card, Icons.of("download"), "导出 CSV", null, "", true, host::exportCsv);
        addDivider(card);
        statusRow(card, Icons.of("refresh"), "重新导入历史", null, "", true, host::syncHistory);
        addDivider(card);
        RowRef health = statusRow(card, Icons.of("verified"), "数据体检", null,
                "", true, host::openDataHealth);
        healthStatus = health.status;
        addDivider(card);
        statusRow(card, Icons.of("bug"), "识别诊断", null, "", true, host::openDiagnostics);
        sysProcDivider = addDivider(card);
        sysProcRow = statusRow(card, Icons.of("grid"), "系统进程",
                "LSPosed 模块读取系统级运行进程", "", true, host::openSysProc).row;
        addDivider(card);
        applySysProcVisibility();
        statusRow(card, Icons.of("hide"), "已隐藏的游戏", null, "", true, host::openHiddenGames);
        addDivider(card);
        RowRef clear = statusRow(card, Icons.of("delete"), "清除统计数据", null,
                "", true, () -> new M3Dialog(context, theme, "清除统计数据？",
                        "将删除本机记录的全部游玩记录、游戏日记与启动历史，无法恢复。",
                        "取消", "清除", theme.error, host::clearStats).show());
        clear.row.accent(theme.error);
    }

    /** 「数据」页标题点击：显示/隐藏系统进程入口（状态记在 Prefs）。 */
    private void toggleSysProcEntry() {
        if (subPage != 3) return;   // 3 = 数据页
        boolean next = !Prefs.get().sysProcEntry();
        Prefs.get().setSysProcEntry(next);
        applySysProcVisibility();
        if (host != null) host.snack(next ? "系统进程入口已显示" : "系统进程入口已隐藏");
    }

    private void applySysProcVisibility() {
        boolean show = Prefs.get().sysProcEntry();
        int visibility = show ? View.VISIBLE : View.GONE;
        if (sysProcRow != null) sysProcRow.setVisibility(visibility);
        if (sysProcDivider != null) sysProcDivider.setVisibility(visibility);
    }

    /** 上次备份详情：失败时展示原因并提供“重新选择目录”。 */
    private void showBackupInfo() {
        String error = Prefs.get().backupError();
        if (error != null && !error.isEmpty()) {
            new M3Dialog(getContext(), theme, "备份失败", error,
                    "知道了", "重新选择目录", theme.error, host::chooseBackupFolder).show();
        } else {
            long last = Prefs.get().lastAutoBackup();
            host.snack(last <= 0 ? "还没有备份过" : "上次备份："
                    + TimeText.relative(last, System.currentTimeMillis()) + "前");
        }
    }

    /** 关于页点击版本：检查一次 GitHub Release，有更新就跳浏览器。 */
    private void checkGithubUpdate(Context context) {
        host.snack("正在检查更新…");
        com.dsh.gamedock.core.GithubUpdates.check(context.getApplicationContext(),
                (release, error) -> {
            if (error != null) {
                host.snack("检查失败：" + error);
                return;
            }
            if (release == null) {
                host.snack("已是最新版本 " + com.dsh.gamedock.core.GithubUpdates.currentVersion(context));
                return;
            }
            new M3Dialog(context, theme, "发现新版本 " + release.version,
                    summarize(release.body), "稍后", "去下载", theme.primary,
                    () -> com.dsh.gamedock.core.GithubUpdates.openRelease(context, release.url)).show();
        });
    }

    /** 把 Release 说明压成弹窗正文：取每条要点，最多 6 行。 */
    public static String summarize(String body) {
        if (body == null || body.trim().isEmpty()) return "查看详情并下载最新版本。";
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (String line : body.split("\n")) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("#") || t.startsWith("发布日期")) continue;
            if (t.startsWith("- ") || t.startsWith("* ")) t = t.substring(2);
            if (sb.length() > 0) sb.append('\n');
            sb.append("· ").append(t);
            if (++count >= 6) break;
        }
        return sb.length() == 0 ? "查看详情并下载最新版本。" : sb.toString();
    }

    private static String versionLabel(Context context) {
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            long code = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? info.getLongVersionCode() : info.versionCode;
            return "手机板块 " + (info.versionName == null ? "—" : info.versionName)
                    + "（" + code + "）";
        } catch (Throwable t) {
            return "手机板块 · 版本信息不可用";
        }
    }

    private void buildAbout(Context context) {
        LinearLayout card = section(null);
        RowRef version = statusRow(card, Icons.of("info"), "游迹 · GameTrace",
                versionLabel(context), "点击检查更新", true, () -> checkGithubUpdate(context));
        version.row.setOnLongClickListener(v -> {
            host.simulateUpdate();
            return true;
        });
        addDivider(card);
        statusRow(card, Icons.of("history"), "更新历史", "查看历代版本与主要变化",
                "", true, host::openChangelog);
        addDivider(card);
        statusRow(card, Icons.of("phone"), "全平台架构",
                "专注移动板块；PC 板块暂未启用", "", false, this::onArchTap);
        addDivider(card);
        statusRow(card, Icons.of("verified"), "Material Symbols", "Apache License 2.0 · Google LLC", "", false, null);

        buildRootSection(context);

        TextView footer = Ui.text(context, "Material 3 设计 · 本地优先 · 联网仅检查更新", 11f,
                theme.onSurfaceVariant, Typeface.NORMAL);
        footer.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = Ui.dp(context, 16);
        content.addView(footer, flp);
    }

    private void refreshBiliRow() {
        if (biliAccountRow == null) return;
        boolean loggedIn = !Prefs.get().biliCookie().isEmpty();
        if (biliAccountRow.subtitle != null) {
            biliAccountRow.subtitle.setText(loggedIn ? "已登录 · 点按退出" : "扫码或手机号登录");
        }
        if (biliAccountRow.status != null) {
            biliAccountRow.status.setText(loggedIn ? "已登录" : "");
        }
    }

    // ------------------------------------------------------------------
    // Root 增强（隐藏）：关于页「全平台架构」连点 5 次开启
    // ------------------------------------------------------------------

    private void onArchTap() {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - archTapAt > 3000L) archTaps = 0;
        archTapAt = now;

        if (Prefs.get().rootEnhance()) {
            showRootEnabled();
            return;
        }
        archTaps++;
        if (archTaps < 5) return;
        archTaps = 0;

        host.snack("正在检测 root 权限…");
        IO.execute(() -> {
            boolean rooted = com.dsh.gamedock.core.RootBridge.probe();
            post(() -> {
                if (!isAttachedToWindow()) return;
                if (!rooted) {
                    host.snack("未检测到 root，无法开启增强");
                    return;
                }
                Prefs.get().setRootEnhance(true);
                if (rootSection != null) {
                    rootSection.setVisibility(View.VISIBLE);
                    rootSection.setAlpha(0f);
                    rootSection.setTranslationY(Ui.dp(getContext(), 8));
                    rootSection.animate().alpha(1f).translationY(0f)
                            .setDuration(Motion.duration(220)).start();
                }
                host.refreshStats();
                refreshRootState(false);
                host.snack("已开启 root 增强");
            });
        });
    }

    private void showRootEnabled() {
        boolean known = com.dsh.gamedock.core.RootBridge.isKnown();
        boolean rooted = com.dsh.gamedock.core.RootBridge.cached();
        boolean real = Prefs.get().realUsage();
        String rootLabel = !known ? "检测中" : (rooted ? "已授权" : "未授权");
        String body = "Root 状态：" + rootLabel
                + "\n• 后台进程探测：优先 UsagePlus 系统模块，未在线时走 Root 兜底"
                + "\n• 统计页 UsagePlus 对照：" + (real ? "已开启" : "未开启")
                + "\n• 支持一键授予追踪/保活/通知权限，以及系统进程 Root 备用通道"
                + "\n\n在下方「Root 增强」卡片中可以查看实时状态、直达系统进程或随时关闭。";
        new M3Dialog((Activity) getContext(), theme, "已开启 Root 增强", body, "关闭", "好", null).show();
    }

    private void buildRootSection(Context context) {
        LinearLayout wrap = Ui.column(context);
        TextView label = Ui.text(context, "Root 增强", 12f, theme.primary, Typeface.BOLD);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.leftMargin = Ui.dp(context, 6);
        llp.topMargin = Ui.dp(context, 18);
        llp.bottomMargin = Ui.dp(context, 7);
        wrap.addView(label, llp);

        LinearLayout card = Ui.column(context);
        card.setBackground(Ui.card(context, theme));
        card.setPadding(Ui.dp(context, 6), Ui.dp(context, 4),
                Ui.dp(context, 6), Ui.dp(context, 4));

        RowRef root = statusRow(card, Icons.of("verified"), "Root 权限",
                "进程兜底探测、一键授权与 UsagePlus 对照 · 点按重测", "", false, () -> {
                    if (rootStatusText != null) {
                        rootStatusText.setText("检测中…");
                        rootStatusText.setTextColor(theme.onSurfaceVariant);
                    }
                    IO.execute(() -> {
                        com.dsh.gamedock.core.RootBridge.probe();
                        post(() -> {
                            if (!isAttachedToWindow()) return;
                            host.refreshStats();
                            refreshRootState(true);
                        });
                    });
                });
        rootStatusText = root.status;
        addDivider(card);

        RowRef probe = statusRow(card, Icons.of("bolt"), "后台进程探测",
                "优先 UsagePlus 系统模块，未在线时走 Root 判进程存活与小窗可见性", "", false, null);
        rootProbeStatusText = probe.status;
        addDivider(card);

        statusRow(card, Icons.of("grid"), "系统进程",
                "查看系统级运行进程（模块优先 / Root ps 备用）", "", true, host::openSysProc);
        addDivider(card);

        RowRef grant = statusRow(card, Icons.of("lock"), "一键授予追踪与保活权限",
                "授予使用情况访问、后台保活/电池白名单与通知权限", "", false,
                this::grantPermissionsWithRoot);
        rootGrantStatusText = grant.status;
        addDivider(card);

        realUsageSwitch = new M3Switch(context, theme, Prefs.get().realUsage());
        realUsageSwitch.setOnCheckedChange(on -> {
            Prefs.get().setRealUsage(on);
            com.dsh.gamedock.core.RealUsage.invalidate();
            host.refreshStats();
            refreshRootState(on);
        });
        card.addView(toggleRow(context, Icons.of("timer"), "统计页 UsagePlus 对照",
                "在统计页总时长卡片下展示 UsagePlus 同期时长与逐游戏明细对照", realUsageSwitch),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
        addDivider(card);

        RowRef up = statusRow(card, Icons.of("sync"), "UsagePlus 状态",
                "com.dsh.usageplus · 点按强制刷新今日读数并同步统计页", "", false, () -> {
                    com.dsh.gamedock.core.RealUsage.invalidate();
                    host.refreshStats();
                    refreshRootState(true);
                });
        usagePlusStatusText = up.status;
        addDivider(card);

        statusRow(card, Icons.of("close"), "关闭 Root 增强",
                "关闭后不再触发 su 探测，恢复纯非 Root 模式", "", false, this::confirmDisableRoot);

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wrap.addView(card, clp);
        wrap.setVisibility(Prefs.get().rootEnhance() ? View.VISIBLE : View.GONE);
        rootSection = wrap;
        content.addView(wrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void grantPermissionsWithRoot() {
        final Context context = getContext();
        final Context app = context.getApplicationContext();
        if (rootGrantStatusText != null) {
            rootGrantStatusText.setText("授权中…");
            rootGrantStatusText.setTextColor(theme.onSurfaceVariant);
        }
        IO.execute(() -> {
            com.dsh.gamedock.core.RootBridge.GrantResult r =
                    com.dsh.gamedock.core.RootBridge.grantTrackingPermissions(app);
            post(() -> {
                if (!isAttachedToWindow()) return;
                refreshState();
                if (r.usageGranted && Prefs.get().autoTrack()) {
                    com.dsh.gamedock.track.GameWatchService.start(app);
                }
                if (!r.suOk) {
                    host.snack("Root 授权未生效，请确认已给游戏坞 Root 权限");
                } else if (r.usageGranted && r.batteryExempt && r.notificationsGranted) {
                    host.snack("已通过 Root 授予使用情况、后台保活与通知权限");
                } else if (r.usageGranted && r.batteryExempt) {
                    host.snack("已授予使用情况与电池白名单，通知权限可按需开启");
                } else if (r.usageGranted) {
                    host.snack("已授予使用情况访问，电池白名单可再确认");
                } else {
                    host.snack("Root 命令已执行，请检查系统是否拦截了使用情况权限");
                }
            });
        });
    }

    private void confirmDisableRoot() {
        new M3Dialog((Activity) getContext(), theme, "关闭 Root 增强？",
                "关闭后将停止启动期 su 探测、后台进程 Root 兜底、系统进程 Root 通道以及统计页 UsagePlus 对照。",
                "取消", "关闭", () -> {
                    Prefs.get().setRootEnhance(false);
                    Prefs.get().setRealUsage(false);
                    com.dsh.gamedock.core.RootBridge.resetCache();
                    com.dsh.gamedock.core.RealUsage.invalidate();
                    host.refreshStats();
                    if (realUsageSwitch != null) realUsageSwitch.setChecked(false, false);
                    if (rootSection != null) rootSection.setVisibility(View.GONE);
                    host.snack("已关闭 Root 增强");
                }).show();
    }

    /** Root 状态、进程探测通道、权限状态与 UsagePlus 数据放后台查询，算完回主线程。 */
    private void refreshRootState(final boolean forceUsage) {
        if (rootStatusText == null) return;
        final int token = ++rootRefreshToken;
        final Context context = getContext();
        final boolean known = com.dsh.gamedock.core.RootBridge.isKnown();
        final boolean rootedCached = com.dsh.gamedock.core.RootBridge.cached();
        final boolean installed = com.dsh.gamedock.core.RealUsage.installed(context);
        final boolean enabled = Prefs.get().realUsage();

        if (!known) {
            rootStatusText.setText("检测中…");
            rootStatusText.setTextColor(theme.onSurfaceVariant);
        } else {
            rootStatusText.setText(rootedCached ? "已授权" : "未授权");
            rootStatusText.setTextColor(rootedCached ? theme.success : theme.error);
        }
        if (rootGrantStatusText != null) {
            boolean allGranted = UsageAccess.has(context)
                    && UsageAccess.ignoringBatteryOptimization(context)
                    && UsageAccess.notificationsEnabled(context);
            rootGrantStatusText.setText(allGranted ? "已就绪"
                    : (!known ? "检测中…" : (rootedCached ? "点按授权" : "需要 root")));
            rootGrantStatusText.setTextColor(allGranted ? theme.success
                    : (known && rootedCached ? theme.primary : theme.onSurfaceVariant));
        }
        if (realUsageSwitch != null) {
            realUsageSwitch.setChecked(enabled, false);
            realUsageSwitch.setEnabled(installed || enabled);
        }
        if (usagePlusStatusText != null) {
            if (!installed) {
                usagePlusStatusText.setText("未安装");
                usagePlusStatusText.setTextColor(theme.onSurfaceVariant);
            } else if (!enabled) {
                usagePlusStatusText.setText("已关闭");
                usagePlusStatusText.setTextColor(theme.onSurfaceVariant);
            } else {
                usagePlusStatusText.setText("读取中…");
                usagePlusStatusText.setTextColor(theme.onSurfaceVariant);
            }
        }

        final Context app = context.getApplicationContext();
        IO.execute(() -> {
            final boolean rooted = com.dsh.gamedock.core.RootBridge.available();
            final boolean moduleOnline = com.dsh.gamedock.core.ProcBridge.isModuleOnline(app);
            final com.dsh.gamedock.core.RealUsage.QueryResult usageRes =
                    (installed && enabled)
                            ? com.dsh.gamedock.core.RealUsage.queryToday(app, forceUsage)
                            : null;
            post(() -> {
                if (token != rootRefreshToken) return;
                if (context instanceof Activity) {
                    Activity a = (Activity) context;
                    if (a.isFinishing() || a.isDestroyed()) return;
                }
                if (rootStatusText == null) return;
                rootStatusText.setText(rooted ? "已授权" : "未授权");
                rootStatusText.setTextColor(rooted ? theme.success : theme.error);
                if (rootProbeStatusText != null) {
                    if (moduleOnline) {
                        rootProbeStatusText.setText(rooted ? "模块在线 · Root 待命" : "模块在线");
                        rootProbeStatusText.setTextColor(theme.success);
                    } else if (rooted) {
                        rootProbeStatusText.setText("Root 兜底");
                        rootProbeStatusText.setTextColor(theme.success);
                    } else {
                        rootProbeStatusText.setText("需要 root");
                        rootProbeStatusText.setTextColor(theme.onSurfaceVariant);
                    }
                }
                if (rootGrantStatusText != null) {
                    boolean all = UsageAccess.has(context)
                            && UsageAccess.ignoringBatteryOptimization(context)
                            && UsageAccess.notificationsEnabled(context);
                    rootGrantStatusText.setText(all ? "已就绪" : (rooted ? "点按授权" : "需要 root"));
                    rootGrantStatusText.setTextColor(all ? theme.success
                            : (rooted ? theme.primary : theme.onSurfaceVariant));
                }
                if (realUsageSwitch != null) {
                    realUsageSwitch.setEnabled(installed || enabled);
                }
                if (usagePlusStatusText == null) return;
                if (!installed) {
                    usagePlusStatusText.setText("未安装");
                    usagePlusStatusText.setTextColor(theme.onSurfaceVariant);
                } else if (!enabled) {
                    usagePlusStatusText.setText("已关闭");
                    usagePlusStatusText.setTextColor(theme.onSurfaceVariant);
                } else if (usageRes != null && usageRes.ok) {
                    long total = 0L;
                    for (Long v : usageRes.data.values()) total += v == null ? 0L : v;
                    String via = usageRes.viaBinder ? " · 直连" : "";
                    usagePlusStatusText.setText(total > 0L
                            ? "今日 " + TimeText.compact(total) + via
                            : "今日暂无记录" + via);
                    usagePlusStatusText.setTextColor(total > 0L ? theme.success : theme.onSurfaceVariant);
                } else {
                    String err = usageRes == null || usageRes.error.isEmpty() ? "读取失败" : usageRes.error;
                    usagePlusStatusText.setText(err);
                    usagePlusStatusText.setTextColor(theme.error);
                }
            });
        });
    }

    public int scrollY() {
        return activeScroll().getScrollY();
    }

    public void scrollToTop() {
        ScrollView target = activeScroll();
        if (target != null) target.smoothScrollTo(0, 0);
    }

    public void restoreScroll(int y) {
        if (y <= 0) return;
        ScrollView target = activeScroll();
        target.post(() -> target.scrollTo(0, y));
    }

    private void syncGlassContentPadding() {
        if (glassHeaderDock == null) return;
        int dockH = glassHeaderDock.getHeight();
        int topPad = dockH > 0
                ? (topInset + Ui.dp(getContext(), 6) + dockH + Ui.dp(getContext(), 10))
                : (topInset + Ui.dp(getContext(), 92));
        int padBottom = bottomInset + Ui.dp(getContext(), 32);
        int padSide = Ui.dp(getContext(), 16);
        View menuContent = menuScroll.getChildAt(0);
        if (menuContent != null && (Math.abs(menuContent.getPaddingTop() - topPad) > 2
                || menuContent.getPaddingBottom() != padBottom)) {
            menuContent.setPadding(padSide, topPad, padSide, padBottom);
        }
        for (LinearLayout column : sectionContents) {
            if (Math.abs(column.getPaddingTop() - topPad) > 2
                    || column.getPaddingBottom() != padBottom) {
                column.setPadding(padSide, topPad, padSide, padBottom);
            }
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
        header.setPadding(Ui.dp(getContext(), 12), top + Ui.dp(getContext(), 14),
                Ui.dp(getContext(), 20), Ui.dp(getContext(), 8));
        int padBottom = bottom + Ui.dp(getContext(), 32);
        int padSide = Ui.dp(getContext(), 16);
        View menuContent = menuScroll.getChildAt(0);
        if (menuContent != null) menuContent.setPadding(padSide, 0, padSide, padBottom);
        for (LinearLayout column : sectionContents) {
            column.setPadding(padSide, 0, padSide, padBottom);
        }
    }

    private int dp(int value) {
        return Ui.dp(getContext(), value);
    }

    public void refreshState() {
        final Context context = getContext();
        boolean usage = UsageAccess.has(context);
        refreshBiliRow();
        if (autoSegmented != null) autoSegmented.setSelected(Prefs.get().autoBackupMode());
        if (backupTimeStatus != null) {
            long last = Prefs.get().lastAutoBackup();
            String error = Prefs.get().backupError();
            if (error != null && !error.isEmpty()) {
                // 自动备份失败（目录权限失效、写入被拒）必须让用户看到，点开有详细原因。
                backupTimeStatus.setText("失败");
                backupTimeStatus.setTextColor(theme.error);
            } else {
                backupTimeStatus.setText(last <= 0 ? "尚未备份"
                        : TimeText.relative(last, System.currentTimeMillis()) + " 备份");
                backupTimeStatus.setTextColor(theme.onSurfaceVariant);
            }
        }
        if (usageStatus != null) {
            usageStatus.setText(usage ? "已开启" : "未开启");
            usageStatus.setTextColor(usage ? theme.success : theme.error);
        }
        if (notificationStatus != null) {
            boolean enabled = UsageAccess.notificationsEnabled(context);
            notificationStatus.setText(enabled ? "已开启" : "未开启");
            notificationStatus.setTextColor(enabled ? theme.success : theme.onSurfaceVariant);
        }
        if (batteryStatus != null) {
            boolean ignored = UsageAccess.ignoringBatteryOptimization(context);
            batteryStatus.setText(ignored ? "已忽略" : "受限制");
            batteryStatus.setTextColor(ignored ? theme.success : theme.onSurfaceVariant);
        }
        if (autoSwitch != null) autoSwitch.setChecked(Prefs.get().autoTrack(), false);
        if (liveSwitch != null) liveSwitch.setChecked(Prefs.get().liveNotification(), false);
        if (themeSegmented != null && !themeSlidePending) {
            themeSegmented.setSelected(Prefs.get().themeMode());
        }
        if (subPage == 4 && Prefs.get().rootEnhance()) {
            refreshRootState(false);
        }

        final boolean needNews = newsUnreadStatus != null;
        final boolean needDir = backupDirStatus != null;
        final boolean needUpdates = updateStatus != null || availableStatus != null;
        final boolean needHealth = healthStatus != null;
        if (!needNews && !needDir && !needUpdates && !needHealth) return;

        final int token = ++refreshToken;
        final Context app = context.getApplicationContext();
        IO.execute(() -> {
            final int unreadNews = needNews ? com.dsh.gamedock.data.Db.get(app).unreadNewsCount() : 0;
            final String folder = needDir ? AutoBackup.folderName(app) : null;
            final int available = needUpdates && com.dsh.gamedock.core.Features.UPDATES
                    ? host.repo().storeUpdateCount() : 0;
            final int pending = needUpdates && com.dsh.gamedock.core.Features.UPDATES
                    ? host.repo().pendingUpdates() : 0;
            final int anomalies = needHealth ? host.repo().anomalyCount() : 0;
            post(() -> {
                if (token != refreshToken) return;
                if (context instanceof Activity) {
                    Activity a = (Activity) context;
                    if (a.isFinishing() || a.isDestroyed()) return;
                }
                if (newsUnreadStatus != null) {
                    newsUnreadStatus.setText(unreadNews > 0 ? unreadNews + " 条未读" : "");
                }
                if (backupDirStatus != null && folder != null) {
                    backupDirStatus.setText(folder);
                }
                if (updateStatus != null) {
                    long last = Prefs.get().lastStoreCheck();
                    if (available > 0) {
                        updateStatus.setText(available + " 可更新");
                        updateStatus.setTextColor(theme.primary);
                    } else if (pending > 0) {
                        updateStatus.setText(pending + " 条未读");
                        updateStatus.setTextColor(theme.success);
                    } else {
                        updateStatus.setText(last <= 0 ? "未检查"
                                : TimeText.relative(last, System.currentTimeMillis()));
                        updateStatus.setTextColor(theme.onSurfaceVariant);
                    }
                }
                if (availableStatus != null) {
                    availableStatus.setText(available > 0 ? available + " 款" : "无");
                    availableStatus.setTextColor(available > 0 ? theme.primary : theme.onSurfaceVariant);
                }
                if (healthStatus != null) {
                    healthStatus.setText(anomalies > 0 ? anomalies + " 异常" : "正常");
                    healthStatus.setTextColor(anomalies > 0 ? theme.error : theme.success);
                }
            });
        });
    }

    public void onShown() {
        refreshState();
    }

    /** 当前分段控件显示的主题模式（重建场景前用它作为新场景的起点）。 */
    public int themeMode() {
        return themeSegmented != null ? themeSegmented.selected() : Prefs.get().themeMode();
    }

    /** 取出并清空“本次点按前的主题模式”，供场景重建时做滑块过渡。 */
    public int consumeThemeModeFrom() {
        int from = themeModeFromTap;
        themeModeFromTap = -1;
        return from;
    }

    /** 场景揭示开始时调用：主题滑块从旧选项滑到当前选项。 */
    public void startThemeSlide() {
        if (!themeSlidePending) return;
        themeSlidePending = false;
        if (themeSegmented != null) themeSegmented.setSelected(Prefs.get().themeMode());
    }

    /** 供“清除统计”后刷新界面。 */
    public void afterClear() {
        refreshState();
    }

    /** 双风格缩略预览画布：直观对比 Material 3 扁平卡片架构与柔光玻璃悬浮模糊架构。 */
    private static final class ThemeStylePreview extends View {
        private final boolean dark;
        private final boolean glass;
        private final android.graphics.Paint p = new android.graphics.Paint(
                android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF r = new android.graphics.RectF();
        private final android.graphics.Path clip = new android.graphics.Path();

        ThemeStylePreview(Context context, Theme theme, boolean glass) {
            super(context);
            this.dark = theme.dark;
            this.glass = glass;
        }

        @Override
        protected void onDraw(android.graphics.Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            float cr = Ui.dpF(getContext(), com.dsh.gamedock.ui.M3E.SHAPE_M);
            clip.reset();
            r.set(0f, 0f, w, h);
            clip.addRoundRect(r, cr, cr, android.graphics.Path.Direction.CW);
            canvas.save();
            canvas.clipPath(clip);

            if (glass) {
                // Miuix 澎湃玻璃微缩预览：纯净中性画布（#F7F7F7 / #000000）+ 超椭圆卡片 + 澎湃蓝 + 悬浮玻璃顶/底栏
                p.setShader(null);
                p.setColor(dark ? 0xFF000000 : 0xFFF7F7F7);
                canvas.drawRect(0f, 0f, w, h, p);

                // 顶部悬浮玻璃岛（PuredThinGlass + EdgeStroke 高光）
                float pad = Ui.dpF(getContext(), 7f);
                float topH = Ui.dpF(getContext(), 16f);
                r.set(pad, Ui.dpF(getContext(), 6f), w - pad, Ui.dpF(getContext(), 6f) + topH);
                p.setColor(dark ? Theme.alpha(0xFF292929, 0.88f) : Theme.alpha(Color.WHITE, 0.90f));
                canvas.drawRoundRect(r, Ui.dpF(getContext(), 8f), Ui.dpF(getContext(), 8f), p);
                p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(1f, Ui.dpF(getContext(), 0.7f)));
                p.setColor(Theme.alpha(Color.WHITE, dark ? 0.20f : 0.95f));
                canvas.drawRoundRect(r, Ui.dpF(getContext(), 8f), Ui.dpF(getContext(), 8f), p);
                p.setStyle(android.graphics.Paint.Style.FILL);
                p.setColor(dark ? 0xFF277AF7 : 0xFF3482FF);
                canvas.drawCircle(r.right - Ui.dpF(getContext(), 7f), r.centerY(), Ui.dpF(getContext(), 3.2f), p);
                p.setColor(dark ? 0xFFF2F2F2 : 0xFF000000);
                r.set(pad + Ui.dpF(getContext(), 6f), r.centerY() - Ui.dpF(getContext(), 2f),
                        pad + Ui.dpF(getContext(), 28f), r.centerY() + Ui.dpF(getContext(), 2f));
                canvas.drawRoundRect(r, Ui.dpF(getContext(), 2f), Ui.dpF(getContext(), 2f), p);

                // 中间两张 Miuix 超椭圆卡片（#FFFFFF / #242424 + 澎湃蓝微底图标块）
                float cardTop = Ui.dpF(getContext(), 27f);
                float cardH = Ui.dpF(getContext(), 32f);
                float midGap = Ui.dpF(getContext(), 6f);
                float cardW = (w - pad * 2f - midGap) * 0.5f;
                for (int i = 0; i < 2; i++) {
                    float left = pad + i * (cardW + midGap);
                    r.set(left, cardTop, left + cardW, cardTop + cardH);
                    p.setColor(dark ? 0xFF242424 : 0xFFFFFFFF);
                    canvas.drawRoundRect(r, Ui.dpF(getContext(), 8f), Ui.dpF(getContext(), 8f), p);
                    float sq = Ui.dpF(getContext(), 10f);
                    r.set(left + Ui.dpF(getContext(), 6f), cardTop + Ui.dpF(getContext(), 6f),
                            left + Ui.dpF(getContext(), 6f) + sq, cardTop + Ui.dpF(getContext(), 6f) + sq);
                    p.setColor(i == 0
                            ? (dark ? 0xFF2B3B54 : 0xFFEAF2FF)
                            : (dark ? 0xFF333333 : 0xFFF0F0F0));
                    canvas.drawRoundRect(r, Ui.dpF(getContext(), 4f), Ui.dpF(getContext(), 4f), p);
                    if (i == 0) {
                        p.setColor(dark ? 0xFF277AF7 : 0xFF3482FF);
                        canvas.drawCircle(r.centerX(), r.centerY(), Ui.dpF(getContext(), 2.2f), p);
                    }
                }

                // 底部 Miuix GlassNavigationBar 悬浮玻璃胶囊 + 半透指示胶囊
                float navW = w * 0.74f;
                float navL = (w - navW) * 0.5f;
                float navH = Ui.dpF(getContext(), 15f);
                float navTop = h - navH - Ui.dpF(getContext(), 5f);
                r.set(navL, navTop, navL + navW, navTop + navH);
                p.setColor(dark ? Theme.alpha(0xFF262626, 0.90f) : Theme.alpha(Color.WHITE, 0.92f));
                canvas.drawRoundRect(r, navH / 2f, navH / 2f, p);
                p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(1f, Ui.dpF(getContext(), 0.7f)));
                p.setColor(Theme.alpha(Color.WHITE, dark ? 0.22f : 0.95f));
                canvas.drawRoundRect(r, navH / 2f, navH / 2f, p);
                p.setStyle(android.graphics.Paint.Style.FILL);
                r.set(navL + Ui.dpF(getContext(), 2.5f), navTop + Ui.dpF(getContext(), 2f),
                        navL + navW * 0.36f, navTop + navH - Ui.dpF(getContext(), 2f));
                p.setColor(dark ? Theme.alpha(Color.WHITE, 0.14f) : Theme.alpha(Color.BLACK, 0.08f));
                canvas.drawRoundRect(r, navH / 2f, navH / 2f, p);
                p.setColor(dark ? 0xFF277AF7 : 0xFF3482FF);
                canvas.drawCircle(r.centerX(), r.centerY(), Ui.dpF(getContext(), 2.3f), p);
            } else {
                // Material 3 微缩预览：实色表面 + 扁平色调卡 + 贴底实色底栏
                p.setShader(null);
                p.setColor(dark ? 0xFF141218 : 0xFFFAF7FD);
                canvas.drawRect(0f, 0f, w, h, p);

                float pad = Ui.dpF(getContext(), 8f);
                // 顶部扁平标题条
                p.setColor(dark ? Theme.alpha(0xFFE6E0E9, 0.75f) : Theme.alpha(0xFF1D1B20, 0.70f));
                r.set(pad, Ui.dpF(getContext(), 10f), pad + Ui.dpF(getContext(), 26f), Ui.dpF(getContext(), 15f));
                canvas.drawRoundRect(r, Ui.dpF(getContext(), 2f), Ui.dpF(getContext(), 2f), p);

                // 扁平 M3 色调主卡
                r.set(pad, Ui.dpF(getContext(), 22f), w - pad, Ui.dpF(getContext(), 44f));
                p.setColor(dark ? 0xFF2B2834 : 0xFFEBE4F5);
                canvas.drawRoundRect(r, Ui.dpF(getContext(), 8f), Ui.dpF(getContext(), 8f), p);
                r.set(pad + Ui.dpF(getContext(), 7f), Ui.dpF(getContext(), 29f),
                        pad + Ui.dpF(getContext(), 36f), Ui.dpF(getContext(), 37f));
                p.setColor(dark ? 0xFFD0BCFF : 0xFF6750A4);
                canvas.drawRoundRect(r, Ui.dpF(getContext(), 4f), Ui.dpF(getContext(), 4f), p);

                // 下方两张扁平卡
                float y2 = Ui.dpF(getContext(), 49f);
                float cw = (w - pad * 2f - Ui.dpF(getContext(), 6f)) * 0.5f;
                for (int i = 0; i < 2; i++) {
                    float left = pad + i * (cw + Ui.dpF(getContext(), 6f));
                    r.set(left, y2, left + cw, y2 + Ui.dpF(getContext(), 17f));
                    p.setColor(dark ? 0xFF23202A : 0xFFF2ECF8);
                    canvas.drawRoundRect(r, Ui.dpF(getContext(), 8f), Ui.dpF(getContext(), 8f), p);
                }

                // 贴底 M3 导航栏
                float navH = Ui.dpF(getContext(), 15f);
                p.setColor(dark ? 0xFF1F1C26 : 0xFFF3EDF7);
                canvas.drawRect(0f, h - navH, w, h, p);
                r.set(pad + Ui.dpF(getContext(), 4f), h - navH + Ui.dpF(getContext(), 3.5f),
                        pad + Ui.dpF(getContext(), 26f), h - Ui.dpF(getContext(), 3.5f));
                p.setColor(dark ? 0xFF4A4458 : 0xFFE8DEF8);
                canvas.drawRoundRect(r, navH / 2f, navH / 2f, p);
            }
            canvas.restore();
        }
    }
}
