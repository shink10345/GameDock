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
import com.dsh.gamedock.ui.widget.M3Button;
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
 * 支持长按/顶栏「选择」进入批量模式，批量分享与删除。
 */
public final class ScreenshotsPage extends FrameLayout {

    /** 相册权限请求码，MainActivity 的回调里按它刷新本页。 */
    public static final int REQ_SHOTS = 1005;

    private static final int COLUMNS = 3;
    private static final int MAX_PREVIEW = 9;

    private final Host host;
    private final Theme theme;
    private final ScrollView scroll;
    private final LinearLayout content;
    private final TextView subtitle;
    private final TextView selectButton;
    private final LinearLayout selectionBar;
    private TextView selectAllButton;
    private M3Button shareButton;
    private M3Button deleteButton;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final android.os.Handler mainHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private final android.database.ContentObserver albumObserver;
    private final LinkedHashSet<Long> selected = new LinkedHashSet<>();
    private final HashMap<Long, View> markers = new HashMap<>();
    private List<Screenshots.Group> groupsCache = new ArrayList<>();
    private int bottomInset;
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
        selectButton = Ui.text(context, "选择", 13f, theme.primary, Typeface.BOLD);
        selectButton.setPadding(Ui.dp(context, 10), Ui.dp(context, 6),
                Ui.dp(context, 10), Ui.dp(context, 6));
        selectButton.setClickable(true);
        selectButton.setFocusable(true);
        selectButton.setBackground(Ui.circleRipple(theme, theme.primary));
        selectButton.setOnClickListener(v -> setSelecting(!selecting));
        titleRow.addView(selectButton);
        View refresh = Ui.iconButton(context, theme, Icons.of("refresh"), 22,
                theme.onSurfaceVariant, v -> load(true));
        refresh.setContentDescription("刷新截图");
        titleRow.addView(refresh);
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

        shareButton = new M3Button(context, theme, "分享", Icons.of("share"), M3Button.TONAL);
        shareButton.setOnClickListener(v -> shareSelected());
        LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(
                0, Ui.dp(context, 44), 1f);
        shLp.leftMargin = Ui.dp(context, 6);
        bar.addView(shareButton, shLp);

        deleteButton = new M3Button(context, theme, "删除", Icons.of("delete"), M3Button.TONAL);
        deleteButton.setOnClickListener(v -> confirmDeleteSelected());
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                0, Ui.dp(context, 44), 1f);
        dlp.leftMargin = Ui.dp(context, 6);
        bar.addView(deleteButton, dlp);
        updateSelectionUi();
        return bar;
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
        bottomInset = bottom;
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
        M3Button grant = new M3Button(getContext(), theme, "授权查看截图",
                Icons.of("lock"), M3Button.TONAL);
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

    /** 强制重建内容（多选状态切换时用）。 */
    private void rebuild() {
        int keepScroll = scroll.getScrollY();
        content.removeAllViews();
        markers.clear();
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
            subtitle.setText("共 " + total + " 张 · " + groupCount + " 个游戏");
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

    private void addGroup(Screenshots.Group group) {
        LinearLayout card = Ui.column(getContext());
        card.setBackground(Ui.card(getContext(), theme));
        card.setPadding(Ui.dp(getContext(), 14), Ui.dp(getContext(), 12),
                Ui.dp(getContext(), 14), Ui.dp(getContext(), 12));

        LinearLayout head = Ui.row(getContext());
        head.setGravity(Gravity.CENTER_VERTICAL);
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
        card.addView(head);

        int count = Math.min(group.shots.size(), MAX_PREVIEW);
        int size = thumbSize();
        int gap = Ui.dp(getContext(), 6);
        for (int start = 0; start < count; start += COLUMNS) {
            LinearLayout row = Ui.row(getContext());
            row.setPadding(0, Ui.dp(getContext(), 10), 0, 0);
            int end = Math.min(count, start + COLUMNS);
            for (int i = start; i < end; i++) {
                final Screenshots.Shot shot = group.shots.get(i);
                View cell = thumbCell(group, shot, size);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
                if (i > start) lp.leftMargin = gap;
                row.addView(cell, lp);
            }
            card.addView(row);
        }

        if (!selecting && group.shots.size() > count) {
            LinearLayout.LayoutParams moreLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            moreLp.topMargin = Ui.dp(getContext(), 10);
            card.addView(moreRow(group), moreLp);
        }

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = Ui.dp(getContext(), 12);
        content.addView(card, clp);
    }

    private View moreRow(Screenshots.Group group) {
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
        return row;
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
        if (selected.isEmpty() && !selecting) setSelecting(false);
    }

    private int totalShots() {
        int total = 0;
        for (Screenshots.Group group : groupsCache) total += group.shots.size();
        return total;
    }

    private void setSelecting(boolean on) {
        selecting = on;
        selectButton.setText(on ? "取消" : "选择");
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
        shareButton.setEnabled(enabled);
        deleteButton.setEnabled(enabled);
        shareButton.setAlpha(enabled ? 1f : 0.4f);
        deleteButton.setAlpha(enabled ? 1f : 0.4f);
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

    private void deleteSelectedNow() {
        int removed = 0;
        for (long id : new ArrayList<>(selected)) {
            Screenshots.Shot shot = findShot(id);
            if (shot == null) continue;
            try {
                if (getContext().getContentResolver().delete(shot.uri(), null, null) > 0) removed++;
            } catch (Throwable ignored) {
                // 单张失败不影响其它。
            }
        }
        int total = selected.size();
        selected.clear();
        setSelecting(false);
        Screenshots.invalidate();
        lastSignature = "";
        load(false);
        if (removed > 0) host.snack("已删除 " + removed + " 张截图");
        else if (total > 0) host.snack("删除失败：没有文件访问权限");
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
