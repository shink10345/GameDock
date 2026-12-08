package com.dsh.gamedock.ui.page;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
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
import com.dsh.gamedock.ui.ScreenshotsActivity;
import com.dsh.gamedock.ui.Ui;
import com.dsh.gamedock.ui.widget.M3Button;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.util.ShotThumbs;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 截图页：相册里的系统截屏与游戏截图，按游戏归组展示。 */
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
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private int loadToken;
    private boolean requesting;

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
                com.dsh.gamedock.ui.M3E.HEADLINE_LARGE, theme.onSurface, Typeface.BOLD);
        titleRow.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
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
        executor.shutdownNow();
    }

    public void setInsets(int top, int bottom) {
        View header = ((LinearLayout) getChildAt(0)).getChildAt(0);
        header.setPadding(Ui.dp(getContext(), 20), top + Ui.dp(getContext(), 14),
                Ui.dp(getContext(), 20), Ui.dp(getContext(), 10));
        content.setPadding(Ui.dp(getContext(), 16), Ui.dp(getContext(), 4),
                Ui.dp(getContext(), 16), bottom + Ui.dp(getContext(), 28));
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
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        content.addView(card, clp);
    }

    private void requestPermission() {
        if (requesting) return;
        Context context = getContext();
        if (!(context instanceof Activity)) return;
        requesting = true;
        Screenshots.request((Activity) context, REQ_SHOTS);
    }

    private void render(List<Screenshots.Group> groups) {
        content.removeAllViews();
        int total = 0;
        for (Screenshots.Group group : groups) total += group.shots.size();
        if (total == 0) {
            subtitle.setText("相册里的截屏与游戏截图，按游戏归组");
            renderEmpty();
            return;
        }
        subtitle.setText("共 " + total + " 张 · " + (groups.size() - (hasOthers(groups) ? 1 : 0))
                + " 个游戏");
        for (Screenshots.Group group : groups) addGroup(group);
    }

    private boolean hasOthers(List<Screenshots.Group> groups) {
        for (Screenshots.Group group : groups) {
            if (group.pkg == null) return true;
        }
        return false;
    }

    private void renderEmpty() {
        LinearLayout card = Ui.column(getContext());
        card.setBackground(Ui.card(getContext(), theme));
        card.setPadding(Ui.dp(getContext(), 18), Ui.dp(getContext(), 18),
                Ui.dp(getContext(), 18), Ui.dp(getContext(), 18));
        card.addView(Ui.text(getContext(), "没有找到游戏截图",
                15f, theme.onSurface, Typeface.BOLD));
        TextView body = Ui.text(getContext(),
                "相册里还没有系统截屏，也没有游戏保存到相册的图片。",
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

        if (group.shots.size() > count) {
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
        Ui.setRipple(row, theme, com.dsh.gamedock.ui.M3E.SHAPE_M);
        row.addView(Ui.icon(getContext(), Icons.of("chevron"), 18, theme.primary));
        TextView label = Ui.text(getContext(), "查看全部 " + group.shots.size() + " 张", 13f,
                theme.primary, Typeface.BOLD);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        llp.leftMargin = Ui.dp(getContext(), 8);
        row.addView(label, llp);
        row.setOnClickListener(v -> {
            long first = group.shots.isEmpty() ? -1L : group.shots.get(0).id;
            ScreenshotsActivity.open(getContext(), group.pkg, first);
        });
        return row;
    }

    private View thumbCell(Screenshots.Group group, Screenshots.Shot shot, int size) {
        FrameLayout cell = new FrameLayout(getContext());
        cell.setBackground(Ui.rounded(getContext(), theme.surfaceContainerHighest,
                com.dsh.gamedock.ui.M3E.SHAPE_S));
        cell.setClipToOutline(true);
        ImageView image = new ImageView(getContext());
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cell.addView(image, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ShotThumbs.load(image, shot, size);
        cell.setClickable(true);
        cell.setFocusable(true);
        cell.setContentDescription("查看截图");
        cell.setOnClickListener(v -> ScreenshotsActivity.open(getContext(), group.pkg, shot.id));
        return cell;
    }

    private int thumbSize() {
        Context context = getContext();
        int screen = getResources().getDisplayMetrics().widthPixels;
        int padding = Ui.dp(context, 16) * 2 + Ui.dp(context, 14) * 2;
        int gap = Ui.dp(context, 6) * 2;
        return Math.max(Ui.dp(context, 72), (screen - padding - gap) / COLUMNS);
    }
}
