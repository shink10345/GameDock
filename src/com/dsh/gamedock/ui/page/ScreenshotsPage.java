package com.dsh.gamedock.ui.page;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.net.Uri;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.dsh.gamedock.data.Screenshots;
import com.dsh.gamedock.ui.Host;
import com.dsh.gamedock.ui.Icons;
import com.dsh.gamedock.ui.M3E;
import com.dsh.gamedock.ui.Motion;
import com.dsh.gamedock.ui.ScreenshotsActivity;
import com.dsh.gamedock.ui.Ui;
import com.dsh.gamedock.ui.widget.M3Dialog;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.util.AppIcons;
import com.dsh.gamedock.util.ShotThumbs;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 截图页：相册里的系统截屏与游戏截图，按游戏归组展示。
 *
 * <p>每组默认只显示最近三天的一条（折叠）；点组头或底部行展开全部。
 * 长按缩略图进入批量模式（顶栏「选择」平时不显示），批量分享与删除。</p>
 */
public final class ScreenshotsPage extends FrameLayout {

    /** 相册权限请求码，MainActivity 的回调里按它刷新本页。 */
    public static final int REQ_SHOTS = 1005;

    private static final int COLUMNS = 3;
    private static final int MAX_PREVIEW = 9;
    private static final long RECENT_MS = 3L * 24 * 60 * 60 * 1000;

    private final Host host;
    private final Theme theme;
    private final ScrollView scroll;
    private final LinearLayout content;
    private final TextView subtitle;
    private final TextView cancelButton;
    private final View refreshButton;
    private final LinearLayout selectionBar;
    private TextView selectAllButton;
    private TextView shareButton;
    private TextView deleteButton;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final android.os.Handler mainHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private final android.database.ContentObserver albumObserver;
    private final LinkedHashSet<Long> selected = new LinkedHashSet<>();
    private final HashMap<Long, View> markers = new HashMap<>();
    private final HashMap<Long, View> cells = new HashMap<>();
    private final HashMap<String, Boolean> expandedGroups = new HashMap<>();
    private List<Screenshots.Group> groupsCache = new ArrayList<>();
    private int loadToken;
    private boolean requesting;
    private boolean refreshQueued;
    /** 上次渲染的内容签名：没变化就不重建，避免切页/刷新时闪烁和滚动位置丢失。 */
    private String lastSignature = "";
    private boolean selecting;

    public ScreenshotsPage(Context context, Host host) {
        super(context);
        this.host = host;
        this.theme = host.theme();
        setBackgroundColor(theme.surface);

        LinearLayout root = Ui.column(context);
        addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        LinearLayout header = Ui.column(context);
        header.setBackgroundColor(theme.surface);
        header.setPadding(Ui.dp(context, 20), Ui.dp(context, 12), Ui.dp(context, 20), Ui.dp(context, 10));
        LinearLayout titleRow = Ui.row(context);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = Ui.text(context, "截图",
                M3E.HEADLINE_LARGE, theme.onSurface, Typeface.BOLD);
        titleRow.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        // 「取消」只在批量模式出现；平时没有「选择」按钮，长按缩略图进入。
        cancelButton = Ui.text(context, "取消", 13f, theme.primary, Typeface.BOLD);
        cancelButton.setPadding(Ui.dp(context, 12), Ui.dp(context, 6),
                Ui.dp(context, 12), Ui.dp(context, 6));
        cancelButton.setClickable(true);
        cancelButton.setFocusable(true);
        cancelButton.setBackground(Ui.circleRipple(theme, theme.primary));
        cancelButton.setOnClickListener(v -> setSelecting(false));
        cancelButton.setVisibility(View.GONE);
        titleRow.addView(cancelButton);
        refreshButton = Ui.iconButton(context, theme, Icons.of("refresh"), 22,
                theme.onSurfaceVariant, v -> load(true));
        refreshButton.setContentDescription("刷新截图");
        titleRow.addView(refreshButton);
        header.addView(titleRow);

        subtitle = Ui.text(context, "相册里的截屏与游戏截图，按游戏归组", 12f,
                theme.onSurfaceVariant, Typeface.NORMAL);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(context, 3);
        header.addView(subtitle, slp);
        root.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        scroll = new ScrollView(context);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        content = Ui.column(context);
        content.setPadding(Ui.dp(context, 16), Ui.dp(context, 4),
                Ui.dp(context, 16), Ui.dp(context, 28));
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        selectionBar = buildSelectionBar(context);
        selectionBar.setVisibility(View.GONE);
        root.addView(selectionBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 相册有增删（截屏、删图、回收站清空）时清缓存并刷新，别等 30 秒缓存过期。
        albumObserver = new android.database.ContentObserver(mainHandler) {
            @Override
            public void onChange(boolean selfChange) {
                Screenshots.invalidate();
                scheduleRefresh();
            }
        };
        try {
            context.getContentResolver().registerContentObserver(
                    android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    true, albumObserver);
        } catch (Throwable ignored) {
            // 注册失败时退化为 30 秒缓存 / 手动刷新。
        }
    }

    private LinearLayout buildSelectionBar(Context context) {
        LinearLayout bar = Ui.row(context);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(theme.surfaceContainer);

        selectAllButton = Ui.text(context, "全选", 13f, theme.primary, Typeface.BOLD);
        selectAllButton.setPadding(Ui.dp(context, 10), Ui.dp(context, 8),
                Ui.dp(context, 10), Ui.dp(context, 8));
        selectAllButton.setClickable(true);
        selectAllButton.setFocusable(true);
        selectAllButton.setBackground(Ui.circleRipple(theme, theme.primary));
        selectAllButton.setOnClickListener(v -> toggleSelectAll());
        bar.addView(selectAllButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View spacer = new View(context);
        bar.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        shareButton = pillButton(context, Icons.of("share"), "分享",
                theme.primaryContainer, theme.onPrimaryContainer, this::shareSelected);
        LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(context, 40));
        shLp.leftMargin = Ui.dp(context, 6);
        bar.addView(shareButton, shLp);

        deleteButton = pillButton(context, Icons.of("delete"), "删除",
                theme.errorContainer, theme.onErrorContainer, this::confirmDeleteSelected);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(context, 40));
        dlp.leftMargin = Ui.dp(context, 8);
        bar.addView(deleteButton, dlp);

        updateSelectionUi();
        return bar;
    }

    /** 紧凑胶囊按钮：图标 + 文字，宽度随内容。 */
    private TextView pillButton(Context context, int iconRes, String text,
                                int background, int foreground, Runnable action) {
        TextView pill = Ui.text(context, text, 13f, foreground, Typeface.BOLD);
        pill.setGravity(Gravity.CENTER);
        pill.setCompoundDrawablePadding(Ui.dp(context, 6));
        android.graphics.drawable.Drawable icon = context.getDrawable(iconRes);
        if (icon != null) {
            icon = icon.mutate();
            icon.setTint(foreground);
            icon.setBounds(0, 0, Ui.dp(context, 18), Ui.dp(context, 18));
            pill.setCompoundDrawables(icon, null, null, null);
        }
        pill.setPadding(Ui.dp(context, 16), 0, Ui.dp(context, 16), 0);
        pill.setBackground(Ui.rounded(context, background, M3E.SHAPE_FULL));
        pill.setClickable(true);
        pill.setFocusable(true);
        pill.setOnClickListener(v -> action.run());
        return pill;
    }

    public void onShown() {
        load(false);
    }

    /** 权限弹窗有结果后重新读取。 */
    public void onPermissionChanged() {
        requesting = false;
        load(true);
    }

    public int scrollY() {
        return scroll.getScrollY();
    }

    public void restoreScroll(int y) {
        if (y <= 0) return;
        scroll.post(() -> scroll.scrollTo(0, y));
    }

    public void dispose() {
        try {
            getContext().getContentResolver().unregisterContentObserver(albumObserver);
        } catch (Throwable ignored) {
            // 已经注销过就忽略。
        }
        executor.shutdownNow();
    }

    public void setInsets(int top, int bottom) {
        View header = ((LinearLayout) getChildAt(0)).getChildAt(0);
        header.setPadding(Ui.dp(getContext(), 20), top + Ui.dp(getContext(), 14),
                Ui.dp(getContext(), 20), Ui.dp(getContext(), 10));
        content.setPadding(Ui.dp(getContext(), 16), Ui.dp(getContext(), 4),
                Ui.dp(getContext(), 16), bottom + Ui.dp(getContext(), 28));
        selectionBar.setPadding(Ui.dp(getContext(), 16), Ui.dp(getContext(), 8),
                Ui.dp(getContext(), 16), bottom + Ui.dp(getContext(), 8));
    }

    private void scheduleRefresh() {
        if (refreshQueued) return;
        refreshQueued = true;
        mainHandler.postDelayed(() -> {
            refreshQueued = false;
            if (isShown()) load(false);
        }, 500);
    }

    private void load(boolean refresh) {
        if (!Screenshots.hasPermission(getContext())) {
            renderPermission();
            return;
        }
        final int token = ++loadToken;
        executor.execute(() -> {
            final List<Screenshots.Group> groups = Screenshots.load(getContext(), refresh);
            post(() -> {
                if (token != loadToken) return;
                render(groups);
            });
        });
    }

    private void renderPermission() {
        lastSignature = "";
        content.removeAllViews();
        subtitle.setText("相册里的截屏与游戏截图，按游戏归组");
        LinearLayout card = Ui.column(getContext());
        card.setBackground(Ui.card(getContext(), theme));
        card.setPadding(Ui.dp(getContext(), 18), Ui.dp(getContext(), 18),
                Ui.dp(getContext(), 18), Ui.dp(getContext(), 18));
        card.addView(Ui.text(getContext(), "需要相册权限",
                15f, theme.onSurface, Typeface.BOLD));
        TextView body = Ui.text(getContext(),
                "读相册是为了找出游戏截屏和游戏保存的图片；不会上传，也不读取照片以外的内容。",
                13f, theme.onSurfaceVariant, Typeface.NORMAL);
        body.setLineSpacing(Ui.dp(getContext(), 3), 1f);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Ui.dp(getContext(), 8);
        card.addView(body, blp);
        com.dsh.gamedock.ui.widget.M3Button grant = new com.dsh.gamedock.ui.widget.M3Button(
                getContext(), theme, "授权查看截图", Icons.of("lock"),
                com.dsh.gamedock.ui.widget.M3Button.TONAL);
        grant.setOnClickListener(v -> requestPermission());
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(getContext(), 52));
        glp.topMargin = Ui.dp(getContext(), 16);
        card.addView(grant, glp);
        content.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void requestPermission() {
        if (requesting) return;
        Context context = getContext();
        if (!(context instanceof Activity)) return;
        requesting = true;
        Screenshots.request((Activity) context, REQ_SHOTS);
    }

    private void render(List<Screenshots.Group> groups) {
        groupsCache = groups;
        int total = 0;
        StringBuilder signature = new StringBuilder();
        for (Screenshots.Group group : groups) {
            total += group.shots.size();
            signature.append(group.pkg).append(':').append(group.shots.size()).append('|');
        }
        String next = signature.toString();
        updateSubtitle(total, groups.size());
        if (next.equals(lastSignature) && content.getChildCount() > 0) return;
        lastSignature = next;
        rebuild();
    }

    /** 强制重建内容（多选/展开状态切换时用）。 */
    private void rebuild() {
        int keepScroll = scroll.getScrollY();
        content.removeAllViews();
        markers.clear();
        cells.clear();
        int total = 0;
        for (Screenshots.Group group : groupsCache) total += group.shots.size();
        if (total == 0) {
            renderEmpty();
            return;
        }
        for (Screenshots.Group group : groupsCache) addGroup(group);
        if (keepScroll > 0) scroll.post(() -> scroll.scrollTo(0, keepScroll));
    }

    private void updateSubtitle(int total, int groupCount) {
        if (selecting) {
            subtitle.setText("已选 " + selected.size() + " 张");
        } else if (total > 0) {
            subtitle.setText("共 " + total + " 张 · " + groupCount + " 个游戏 · 长按可批量选择");
        } else {
            subtitle.setText("相册里的截屏与游戏截图，按游戏归组");
        }
    }

    private void renderEmpty() {
        LinearLayout card = Ui.column(getContext());
        card.setBackground(Ui.card(getContext(), theme));
        card.setPadding(Ui.dp(getContext(), 18), Ui.dp(getContext(), 18),
                Ui.dp(getContext(), 18), Ui.dp(getContext(), 18));
        card.addView(Ui.text(getContext(), "没有找到游戏截图",
                15f, theme.onSurface, Typeface.BOLD));
        TextView body = Ui.text(getContext(),
                "相册里还没有能确认属于游戏的截图：系统截屏要么文件名带游戏包名，"
                        + "要么时间落在游玩区间；游戏自己保存到相册的图片也会显示。",
                13f, theme.onSurfaceVariant, Typeface.NORMAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Ui.dp(getContext(), 8);
        card.addView(body, blp);
        content.addView(card);
    }

    private String groupKey(Screenshots.Group group) {
        return group.pkg != null ? group.pkg : group.title;
    }

    private void addGroup(Screenshots.Group group) {
        final String key = groupKey(group);
        final boolean expanded = Boolean.TRUE.equals(expandedGroups.get(key));

        LinearLayout card = Ui.column(getContext());
        card.setBackground(Ui.card(getContext(), theme));
        card.setPadding(Ui.dp(getContext(), 14), Ui.dp(getContext(), 10),
                Ui.dp(getContext(), 14), Ui.dp(getContext(), 12));

        LinearLayout head = Ui.row(getContext());
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setClickable(true);
        head.setFocusable(true);
        head.setPadding(0, Ui.dp(getContext(), 2), 0, 0);
        head.setOnClickListener(v -> toggleGroup(key));
        Bitmap icon = AppIcons.load(getContext(), group.pkg, Ui.dp(getContext(), 40));
        if (icon != null) {
            ImageView iconView = new ImageView(getContext());
            iconView.setImageBitmap(icon);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                    Ui.dp(getContext(), 18), Ui.dp(getContext(), 18));
            ilp.rightMargin = Ui.dp(getContext(), 8);
            head.addView(iconView, ilp);
        }
        TextView title = Ui.text(getContext(), group.title, 15f, theme.onSurface, Typeface.BOLD);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(Ui.text(getContext(), group.shots.size() + " 张", 12f,
                theme.onSurfaceVariant, Typeface.NORMAL));
        ImageView chevron = Ui.icon(getContext(), Icons.of("expand"), 18,
                theme.onSurfaceVariant);
        chevron.setRotation(expanded ? 180f : 0f);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                Ui.dp(getContext(), 18), Ui.dp(getContext(), 18));
        clp.leftMargin = Ui.dp(getContext(), 6);
        head.addView(chevron, clp);
        card.addView(head);

        List<Screenshots.Shot> shown = expanded ? group.shots.subList(0,
                Math.min(MAX_PREVIEW, group.shots.size())) : foldShots(group);
        addGrid(card, group, shown);

        if (!selecting) {
            boolean hasMore = group.shots.size() > shown.size();
            if (expanded && group.shots.size() > MAX_PREVIEW) {
                addMoreRow(card, group);
            } else if (!expanded && hasMore) {
                addExpandRow(card, key, group);
            }
        } else if (!expanded && group.shots.size() > shown.size()) {
            addExpandRow(card, key, group);
        }

        LinearLayout.LayoutParams clp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp2.topMargin = Ui.dp(getContext(), 12);
        content.addView(card, clp2);
    }

    /** 折叠时只看最近三天的截图；三天内没有就退回最近三张，避免整组空着。 */
    private List<Screenshots.Shot> foldShots(Screenshots.Group group) {
        long cutoff = System.currentTimeMillis() - RECENT_MS;
        ArrayList<Screenshots.Shot> recent = new ArrayList<>();
        for (Screenshots.Shot shot : group.shots) {
            if (shot.date >= cutoff) recent.add(shot);
        }
        if (recent.isEmpty()) {
            return group.shots.subList(0, Math.min(COLUMNS, group.shots.size()));
        }
        return recent.subList(0, Math.min(COLUMNS, recent.size()));
    }

    private void addGrid(LinearLayout card, Screenshots.Group group, List<Screenshots.Shot> shown) {
        int size = thumbSize();
        int gap = Ui.dp(getContext(), 6);
        for (int start = 0; start < shown.size(); start += COLUMNS) {
            LinearLayout row = Ui.row(getContext());
            row.setPadding(0, Ui.dp(getContext(), 10), 0, 0);
            int end = Math.min(shown.size(), start + COLUMNS);
            for (int i = start; i < end; i++) {
                final Screenshots.Shot shot = shown.get(i);
                View cell = thumbCell(group, shot, size);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
                if (i > start) lp.leftMargin = gap;
                row.addView(cell, lp);
            }
            card.addView(row);
        }
    }

    private void addExpandRow(LinearLayout card, String key, Screenshots.Group group) {
        LinearLayout row = Ui.row(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(getContext(), 10), 0, Ui.dp(getContext(), 2));
        row.setClickable(true);
        row.setFocusable(true);
        Ui.setRipple(row, theme, M3E.SHAPE_M);
        row.addView(Ui.icon(getContext(), Icons.of("expand"), 18, theme.primary));
        TextView label = Ui.text(getContext(), "展开全部 " + group.shots.size() + " 张", 13f,
                theme.primary, Typeface.BOLD);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        llp.leftMargin = Ui.dp(getContext(), 8);
        row.addView(label, llp);
        row.setOnClickListener(v -> toggleGroup(key));
        card.addView(row);
    }

    private void addMoreRow(LinearLayout card, Screenshots.Group group) {
        LinearLayout row = Ui.row(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(getContext(), 8), 0, Ui.dp(getContext(), 2));
        row.setClickable(true);
        row.setFocusable(true);
        Ui.setRipple(row, theme, M3E.SHAPE_M);
        row.addView(Ui.icon(getContext(), Icons.of("chevron"), 18, theme.primary));
        TextView label = Ui.text(getContext(), "查看全部 " + group.shots.size() + " 张", 13f,
                theme.primary, Typeface.BOLD);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        llp.leftMargin = Ui.dp(getContext(), 8);
        row.addView(label, llp);
        row.setOnClickListener(v -> {
            long first = group.shots.isEmpty() ? -1L : group.shots.get(0).id;
            ScreenshotsActivity.open(getContext(), group.pkg, first, row);
        });
        card.addView(row);
    }

    private void toggleGroup(String key) {
        boolean expanded = Boolean.TRUE.equals(expandedGroups.get(key));
        expandedGroups.put(key, !expanded);
        rebuild();
    }

    private View thumbCell(Screenshots.Group group, Screenshots.Shot shot, int size) {
        FrameLayout cell = new FrameLayout(getContext());
        cell.setBackground(Ui.rounded(getContext(), theme.surfaceContainerHighest, M3E.SHAPE_S));
        cell.setClipToOutline(true);
        ImageView image = new ImageView(getContext());
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cell.addView(image, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ShotThumbs.load(image, shot, size);

        View marker = selectionMarker();
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(
                Ui.dp(getContext(), 24), Ui.dp(getContext(), 24), Gravity.TOP | Gravity.END);
        mlp.topMargin = Ui.dp(getContext(), 6);
        mlp.rightMargin = Ui.dp(getContext(), 6);
        cell.addView(marker, mlp);
        markers.put(shot.id, marker);
        cells.put(shot.id, cell);
        applyMarker(shot.id, selected.contains(shot.id));

        cell.setClickable(true);
        cell.setFocusable(true);
        cell.setContentDescription("查看截图");
        cell.setOnClickListener(v -> {
            if (selecting) toggleSelect(shot.id);
            else ScreenshotsActivity.open(getContext(), group.pkg, shot.id, cell);
        });
        cell.setOnLongClickListener(v -> {
            if (!selecting) {
                setSelecting(true);
                toggleSelect(shot.id);
            }
            return true;
        });
        return cell;
    }

    private View selectionMarker() {
        FrameLayout mark = new FrameLayout(getContext());
        ImageView check = new ImageView(getContext());
        check.setImageResource(com.dsh.gamedock.R.drawable.ic_check_circle);
        check.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                Ui.dp(getContext(), 16), Ui.dp(getContext(), 16), Gravity.CENTER);
        mark.addView(check, clp);
        return mark;
    }

    private void applyMarker(long id, boolean checked) {
        View marker = markers.get(id);
        if (marker == null) return;
        FrameLayout mark = (FrameLayout) marker;
        ImageView check = (ImageView) mark.getChildAt(0);
        mark.setBackground(Ui.rounded(getContext(),
                checked ? theme.primary : 0x66000000, M3E.SHAPE_FULL));
        check.setColorFilter(checked ? theme.onPrimary : 0x00FFFFFF);
    }

    private void toggleSelect(long id) {
        if (selected.contains(id)) selected.remove(id);
        else selected.add(id);
        applyMarker(id, selected.contains(id));
        updateSelectionUi();
        updateSubtitle(totalShots(), groupsCache.size());
    }

    private int totalShots() {
        int total = 0;
        for (Screenshots.Group group : groupsCache) total += group.shots.size();
        return total;
    }

    private void setSelecting(boolean on) {
        selecting = on;
        cancelButton.setVisibility(on ? View.VISIBLE : View.GONE);
        refreshButton.setVisibility(on ? View.GONE : View.VISIBLE);
        if (!on) selected.clear();
        selectionBar.setVisibility(on ? View.VISIBLE : View.GONE);
        rebuild();
        updateSelectionUi();
        updateSubtitle(totalShots(), groupsCache.size());
    }

    private void updateSelectionUi() {
        int count = selected.size();
        shareButton.setText(count > 0 ? "分享 " + count : "分享");
        deleteButton.setText(count > 0 ? "删除 " + count : "删除");
        boolean enabled = count > 0;
        shareButton.setAlpha(enabled ? 1f : 0.4f);
        deleteButton.setAlpha(enabled ? 1f : 0.4f);
        shareButton.setEnabled(enabled);
        deleteButton.setEnabled(enabled);
        int total = totalShots();
        selectAllButton.setText(count >= total && total > 0 ? "取消全选" : "全选");
        selectAllButton.setAlpha(total > 0 ? 1f : 0.4f);
    }

    private void toggleSelectAll() {
        int total = totalShots();
        if (total == 0) return;
        if (selected.size() >= total) {
            selected.clear();
        } else {
            for (Screenshots.Group group : groupsCache) {
                for (Screenshots.Shot shot : group.shots) selected.add(shot.id);
            }
        }
        for (Screenshots.Group group : groupsCache) {
            for (Screenshots.Shot shot : group.shots) {
                applyMarker(shot.id, selected.contains(shot.id));
            }
        }
        updateSelectionUi();
        updateSubtitle(totalShots(), groupsCache.size());
    }

    private boolean hasFileAccess() {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            return android.os.Environment.isExternalStorageManager();
        }
        return true;
    }

    private void confirmDeleteSelected() {
        if (selected.isEmpty()) return;
        if (!hasFileAccess()) {
            new M3Dialog(getContext(), theme, "需要文件访问权限",
                    "允许游迹访问手机文件后，删除截图只需在这里确认一次，不会再弹出系统确认框。",
                    "取消", "去开启", theme.primary, () -> {
                        try {
                            getContext().startActivity(new Intent(
                                    android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                    Uri.parse("package:" + getContext().getPackageName())));
                        } catch (Throwable t) {
                            try {
                                getContext().startActivity(new Intent(android.provider.Settings
                                        .ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                            } catch (Throwable ignored) {
                                host.snack("无法打开权限设置");
                            }
                        }
                    }).show();
            return;
        }
        new M3Dialog(getContext(), theme, "删除 " + selected.size() + " 张截图？",
                "将从相册中永久删除，无法恢复。", "取消", "删除", theme.error,
                this::deleteSelectedNow).show();
    }

    /** 先让选中的缩略图缩小淡出，再真正删除并刷新，避免列表瞬间跳变。 */
    private void deleteSelectedNow() {
        final ArrayList<Long> ids = new ArrayList<>(selected);
        boolean animated = false;
        for (long id : ids) {
            View cell = cells.get(id);
            if (cell == null) continue;
            animated = true;
            cell.animate().scaleX(0.72f).scaleY(0.72f).alpha(0f)
                    .setDuration(Motion.duration(170)).setInterpolator(Motion.ACCELERATE)
                    .start();
        }
        mainHandler.postDelayed(() -> doDeleteSelected(ids),
                animated ? Motion.duration(190) : 0);
    }

    private void doDeleteSelected(List<Long> ids) {
        int removed = 0;
        for (long id : ids) {
            Screenshots.Shot shot = findShot(id);
            if (shot == null) continue;
            try {
                if (getContext().getContentResolver().delete(shot.uri(), null, null) > 0) removed++;
            } catch (Throwable ignored) {
                // 单张失败不影响其它。
            }
        }
        selected.clear();
        setSelecting(false);
        Screenshots.invalidate();
        lastSignature = "";
        load(false);
        if (removed > 0) host.snack("已删除 " + removed + " 张截图");
        else if (!ids.isEmpty()) host.snack("删除失败：没有文件访问权限");
    }

    private void shareSelected() {
        if (selected.isEmpty()) return;
        ArrayList<Uri> uris = new ArrayList<>();
        for (long id : selected) {
            Screenshots.Shot shot = findShot(id);
            if (shot != null) uris.add(shot.uri());
        }
        if (uris.isEmpty()) return;
        Intent send = new Intent(Intent.ACTION_SEND_MULTIPLE)
                .setType("image/*")
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            getContext().startActivity(Intent.createChooser(send, "分享截图"));
        } catch (Throwable t) {
            host.snack("没有可以分享的应用");
        }
    }

    private Screenshots.Shot findShot(long id) {
        for (Screenshots.Group group : groupsCache) {
            for (Screenshots.Shot shot : group.shots) {
                if (shot.id == id) return shot;
            }
        }
        return null;
    }

    private int thumbSize() {
        Context context = getContext();
        int screen = getResources().getDisplayMetrics().widthPixels;
        int padding = Ui.dp(context, 16) * 2 + Ui.dp(context, 14) * 2;
        int gap = Ui.dp(context, 6) * 2;
        return Math.max(Ui.dp(context, 72), (screen - padding - gap) / COLUMNS);
    }
}
