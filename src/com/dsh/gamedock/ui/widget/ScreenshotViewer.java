package com.dsh.gamedock.ui.widget;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.dsh.gamedock.data.Screenshots;
import com.dsh.gamedock.ui.Motion;
import com.dsh.gamedock.ui.Ui;
import com.dsh.gamedock.util.ShotThumbs;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 应用内截图查看层：只显示当前游戏的截图，左右滑动用系统滚动（HorizontalScrollView）。
 * 单击切换工具栏，返回关闭。
 */
public final class ScreenshotViewer extends FrameLayout {

    public interface Listener {
        void onClosed();
    }

    private final ExecutorService io = Executors.newFixedThreadPool(2);
    private final LinearLayout row;
    private final HorizontalScrollView pager;
    private final TextView counter;
    private final LinearLayout topBar;
    private final LinearLayout bottomBar;
    private final TextView infoTime;
    private final TextView infoMeta;
    private final TextView infoName;
    private final int pageWidth;
    private final com.dsh.gamedock.ui.theme.Theme theme;
    private final int maxPx;
    private final int lowPx;
    private Listener listener;
    private Runnable shareAction;
    private Runnable deleteAction;
    private List<Screenshots.Shot> items;
    private int index;
    private int total;
    private boolean closing;
    private volatile int bindToken;
    private final java.util.HashSet<Long> activeLoadIds = new java.util.HashSet<>();

    public ScreenshotViewer(Activity activity, int pageWidth) {
        super(activity);
        this.pageWidth = pageWidth;
        this.theme = com.dsh.gamedock.ui.theme.Theme.get(activity);
        this.maxPx = Math.max(pageWidth, activity.getResources()
                .getDisplayMetrics().heightPixels);
        this.lowPx = Math.max(480, maxPx / 3);
        setBackgroundColor(Color.BLACK);
        setVisibility(View.GONE);

        // 分页吸附：松手按位移 + 甩动速度决定翻页或回弹，而不是只看最近页。
        pager = new HorizontalScrollView(activity) {
            private android.view.VelocityTracker tracker;
            private int downPage;

            @Override
            public void fling(int velocityX) {
                // 分页模式不用系统 fling：统一在松手时按位移/速度决定目标页，
                // 否则 fling 动画会把吸附目标覆盖掉，第二页起会回弹。
            }

            @Override
            public boolean onInterceptTouchEvent(android.view.MotionEvent ev) {
                // 页面的 ImageView 带点击监听会消费 DOWN，父容器的 onTouchEvent
                // 可能在整次手势里都不被调用，所以起点必须在拦截阶段记录。
                if (ev.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                    downPage = pageWidth > 0
                            ? Math.round(getScrollX() / (float) pageWidth) : 0;
                    if (tracker == null) tracker = android.view.VelocityTracker.obtain();
                    else tracker.clear();
                    tracker.addMovement(ev);
                }
                return super.onInterceptTouchEvent(ev);
            }

            @Override
            public boolean onTouchEvent(android.view.MotionEvent ev) {
                if (tracker == null) tracker = android.view.VelocityTracker.obtain();
                tracker.addMovement(ev);
                boolean handled = super.onTouchEvent(ev);
                int action = ev.getActionMasked();
                if (action == android.view.MotionEvent.ACTION_UP
                        || action == android.view.MotionEvent.ACTION_CANCEL) {
                    tracker.computeCurrentVelocity(1000);
                    float velocity = tracker.getXVelocity();
                    tracker.recycle();
                    tracker = null;
                    snapAfterRelease(downPage, velocity);
                }
                return handled;
            }
        };
        pager.setHorizontalScrollBarEnabled(false);
        pager.setOverScrollMode(OVER_SCROLL_NEVER);
        row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        pager.addView(row, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        addView(pager, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        topBar = new LinearLayout(activity);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(Ui.dp(activity, 12), Ui.dp(activity, 8),
                Ui.dp(activity, 12), Ui.dp(activity, 8));
        topBar.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x99000000, 0x00000000}));
        View back = Ui.iconButton(activity, com.dsh.gamedock.ui.theme.Theme.get(activity),
                com.dsh.gamedock.ui.Icons.of("back"), 22, Color.WHITE, v -> dismiss());
        topBar.addView(back, new LinearLayout.LayoutParams(
                Ui.dp(activity, 42), Ui.dp(activity, 42)));
        counter = Ui.text(activity, "", 13f, Color.WHITE, Typeface.BOLD);
        counter.setGravity(Gravity.CENTER);
        counter.setPadding(Ui.dp(activity, 14), Ui.dp(activity, 5),
                Ui.dp(activity, 14), Ui.dp(activity, 5));
        counter.setBackground(Ui.rounded(activity, 0x59000000, 999));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = Ui.dp(activity, 12);
        topBar.addView(counter, clp);

        View share = Ui.iconButton(activity, com.dsh.gamedock.ui.theme.Theme.get(activity),
                com.dsh.gamedock.ui.Icons.of("share"), 20, Color.WHITE,
                v -> {
                    if (shareAction != null) shareAction.run();
                });
        topBar.addView(share, new LinearLayout.LayoutParams(
                Ui.dp(activity, 42), Ui.dp(activity, 42)));
        View delete = Ui.iconButton(activity, com.dsh.gamedock.ui.theme.Theme.get(activity),
                com.dsh.gamedock.ui.Icons.of("delete"), 20, Color.WHITE,
                v -> {
                    if (deleteAction != null) deleteAction.run();
                });
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                Ui.dp(activity, 42), Ui.dp(activity, 42));
        dlp.leftMargin = Ui.dp(activity, 8);
        topBar.addView(delete, dlp);
        addView(topBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP));

        // 底部信息：当前图的时间、尺寸、大小与文件名。
        bottomBar = new LinearLayout(activity);
        bottomBar.setOrientation(LinearLayout.VERTICAL);
        bottomBar.setPadding(Ui.dp(activity, 20), Ui.dp(activity, 12),
                Ui.dp(activity, 20), Ui.dp(activity, 16));
        bottomBar.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{0x99000000, 0x00000000}));
        infoTime = Ui.text(activity, "", 13f, Color.WHITE, Typeface.BOLD);
        bottomBar.addView(infoTime);
        infoMeta = Ui.text(activity, "", 11f, 0xCCFFFFFF, Typeface.NORMAL);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = Ui.dp(activity, 3);
        bottomBar.addView(infoMeta, mlp);
        infoName = Ui.text(activity, "", 10.5f, 0x99FFFFFF, Typeface.NORMAL);
        infoName.setSingleLine(true);
        infoName.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = Ui.dp(activity, 2);
        bottomBar.addView(infoName, nlp);
        addView(bottomBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM));

        // 顶栏避开状态栏、底栏避开导航栏。
        Ui.listenInsets(this, (top, bottom) -> {
            topBar.setPadding(Ui.dp(activity, 12), top + Ui.dp(activity, 8),
                    Ui.dp(activity, 12), Ui.dp(activity, 8));
            bottomBar.setPadding(Ui.dp(activity, 20), Ui.dp(activity, 12),
                    Ui.dp(activity, 20), bottom + Ui.dp(activity, 16));
        });
        showBars(false);

        pager.setOnScrollChangeListener((v, scrollX, scrollY, oldX, oldY) -> {
            if (pageWidth <= 0 || total <= 0) return;
            int page = Math.round((float) scrollX / pageWidth);
            page = Math.max(0, Math.min(total - 1, page));
            if (page != index) {
                index = page;
                updateCounter(page, total);
                updateInfo(page);
                updateWindow(page);
            }
        });
    }

    /**
     * 松手判定：拖动超过 1/5 屏宽、或甩动速度超过 900px/s 就翻页，否则回弹。
     * 方向按滚动位移和速度共同决定。
     */
    private void snapAfterRelease(int downPage, float velocity) {
        if (pageWidth <= 0 || total <= 0 || closing) return;
        int scrollX = pager.getScrollX();
        int delta = scrollX - downPage * pageWidth;
        int target = downPage;
        if (delta > pageWidth * 0.2f || velocity < -900f) target = downPage + 1;
        else if (delta < -pageWidth * 0.2f || velocity > 900f) target = downPage - 1;
        target = Math.max(0, Math.min(total - 1, target));
        int to = target * pageWidth;
        if (scrollX != to) pager.smoothScrollTo(to, 0);
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void setActions(Runnable share, Runnable delete) {
        shareAction = share;
        deleteAction = delete;
    }

    /**
     * 移除当前页并滑到相邻一张（删的是最后一张就退到前一张）。
     * 返回 false 表示没有剩余图片，由调用方处理关闭。
     */
    public boolean removeCurrent() {
        if (items == null || index < 0 || index >= items.size()) return false;
        Screenshots.Shot removed = items.remove(index);
        if (removed != null) activeLoadIds.remove(removed.id);
        try {
            row.removeViewAt(index);
        } catch (Throwable ignored) {
            // 已经移除。
        }
        total = items.size();
        if (total == 0) {
            updateCounter(0, 0);
            return false;
        }
        int next = Math.min(index, total - 1);
        index = next;
        updateCounter(next, total);
        updateInfo(next);
        updateWindow(next);
        pager.post(() -> {
            pager.scrollTo(next * pageWidth, 0);
            updateCounter(next, total);
            updateInfo(next);
        });
        return true;
    }

    public Screenshots.Shot currentShot() {
        if (items == null || index < 0 || index >= items.size()) return null;
        return items.get(index);
    }

    public void bind(List<Screenshots.Shot> shots, int start) {
        bindToken++;
        activeLoadIds.clear();
        items = shots;
        row.removeAllViews();
        if (shots.isEmpty()) return;
        total = shots.size();
        index = Math.max(0, Math.min(shots.size() - 1, start));
        for (int i = 0; i < shots.size(); i++) {
            final ImageView page = new ImageView(getContext());
            page.setScaleType(ImageView.ScaleType.FIT_CENTER);
            page.setOnClickListener(v -> toggleBars());
            page.setOnLongClickListener(v -> {
                showActionsDialog();
                return true;
            });
            row.addView(page, new LinearLayout.LayoutParams(
                    pageWidth, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        updateCounter(index, shots.size());
        updateInfo(index);
        updateWindow(index);
        pager.post(() -> scrollToPage(index, false));
    }

    /** 只解码并持有当前页前后相邻页（滑动窗口），避免上百张截图一次全解码引发 OOM。 */
    private void updateWindow(int center) {
        if (items == null || items.isEmpty()) return;
        int keepMin = Math.max(0, center - 2);
        int keepMax = Math.min(items.size() - 1, center + 2);
        for (int i = 0; i < row.getChildCount() && i < items.size(); i++) {
            if (i < keepMin || i > keepMax) {
                View child = row.getChildAt(i);
                if (child instanceof ImageView) {
                    ImageView iv = (ImageView) child;
                    if (iv.getDrawable() != null) {
                        iv.setImageDrawable(null);
                        iv.setTag(null);
                    }
                }
                activeLoadIds.remove(items.get(i).id);
            }
        }
        // 优先加载当前页，再预加载左右相邻页。
        int[] order = {center, center + 1, center - 1};
        for (int p : order) {
            if (p >= 0 && p < items.size() && p < row.getChildCount()) {
                loadPage(p);
            }
        }
    }

    private void loadPage(int pageIndex) {
        View child = row.getChildAt(pageIndex);
        if (!(child instanceof ImageView)) return;
        final ImageView page = (ImageView) child;
        final Screenshots.Shot shot = items.get(pageIndex);
        final Long tag = shot.id;
        if (tag.equals(page.getTag()) && page.getDrawable() != null) return;

        Bitmap cachedHd = ShotThumbs.peek(shot.id, maxPx);
        if (cachedHd != null && !cachedHd.isRecycled()) {
            page.setTag(tag);
            page.setImageBitmap(cachedHd);
            return;
        }
        if (!activeLoadIds.add(shot.id)) return;
        page.setTag(tag);
        final int token = bindToken;
        final Context app = getContext().getApplicationContext();
        io.execute(() -> {
            try {
                if (token != bindToken) return;
                Bitmap low = ShotThumbs.getFull(app, shot, lowPx);
                if (token != bindToken) return;
                if (low != null) {
                    page.post(() -> {
                        if (token == bindToken && tag.equals(page.getTag()) && !closing) {
                            page.setImageBitmap(low);
                        }
                    });
                }
                Bitmap hd = ShotThumbs.getFull(app, shot, maxPx);
                if (token != bindToken) return;
                if (hd != null) {
                    page.post(() -> {
                        if (token == bindToken && tag.equals(page.getTag()) && !closing) {
                            page.setImageBitmap(hd);
                        }
                    });
                }
            } finally {
                page.post(() -> activeLoadIds.remove(shot.id));
            }
        });
    }

    private void clearPageBitmaps() {
        bindToken++;
        activeLoadIds.clear();
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (child instanceof ImageView) {
                ((ImageView) child).setImageDrawable(null);
                child.setTag(null);
            }
        }
    }

    private void scrollToPage(int page, boolean animate) {
        int x = page * pageWidth;
        if (animate) pager.smoothScrollTo(x, 0);
        else pager.scrollTo(x, 0);
    }

    /** 长按图片：弹出分享 / 删除。 */
    private void showActionsDialog() {
        final Screenshots.Shot shot = currentShot();
        if (shot == null) return;
        final android.app.Dialog dialog = new android.app.Dialog(getContext(),
                com.dsh.gamedock.R.style.Theme_GameDock_Dialog);
        // 紧凑的双按钮卡片：固定 260dp 宽、居中，两个按钮各占一半。
        LinearLayout card = new LinearLayout(getContext());
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.rounded(getContext(), theme.surfaceContainerHigh,
                com.dsh.gamedock.ui.M3E.SHAPE_XL));
        card.setPadding(Ui.dp(getContext(), 6), Ui.dp(getContext(), 6),
                Ui.dp(getContext(), 6), Ui.dp(getContext(), 6));

        LinearLayout actions = new LinearLayout(getContext());
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER);
        card.addView(actions, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView share = dialogButton("分享", theme.primary, () -> {
            dialog.dismiss();
            if (shareAction != null) shareAction.run();
        });
        actions.addView(share, new LinearLayout.LayoutParams(
                0, Ui.dp(getContext(), 52), 1f));
        TextView delete = dialogButton("删除", theme.error, () -> {
            dialog.dismiss();
            if (deleteAction != null) deleteAction.run();
        });
        actions.addView(delete, new LinearLayout.LayoutParams(
                0, Ui.dp(getContext(), 52), 1f));

        dialog.setContentView(card);
        android.view.Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.34f);
            window.setGravity(Gravity.CENTER);
            window.setWindowAnimations(0);
            window.setLayout(Ui.dp(getContext(), 260),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
    }

    private TextView dialogButton(String text, int color, Runnable action) {
        TextView view = Ui.text(getContext(), text, 14f, color, Typeface.BOLD);
        view.setGravity(Gravity.CENTER);
        view.setPadding(Ui.dp(getContext(), 16), 0, Ui.dp(getContext(), 16), 0);
        view.setClickable(true);
        view.setFocusable(true);
        view.setBackground(Ui.circleRipple(theme, color));
        view.setOnClickListener(v -> action.run());
        return view;
    }

    private void updateCounter(int page, int total) {
        counter.setText((page + 1) + " / " + total);
    }

    private void updateInfo(int page) {
        if (items == null || page < 0 || page >= items.size()) return;
        Screenshots.Shot shot = items.get(page);
        infoTime.setText(com.dsh.gamedock.core.TimeText.dateTime(shot.date));
        infoMeta.setText((shot.width > 0 && shot.height > 0
                ? shot.width + "×" + shot.height + " · " : "")
                + com.dsh.gamedock.core.TimeText.bytes(shot.size));
        infoName.setText(shot.name);
    }

    private boolean barsVisible;

    /** 单击任意位置显示/隐藏页数与图片详情。 */
    private void toggleBars() {
        showBars(!barsVisible);
    }

    private void showBars(boolean visible) {
        barsVisible = visible;
        float alpha = visible ? 1f : 0f;
        topBar.animate().alpha(alpha).setDuration(Motion.duration(180))
                .withEndAction(() -> topBar.setVisibility(visible ? View.VISIBLE : View.INVISIBLE))
                .start();
        bottomBar.animate().alpha(alpha).setDuration(Motion.duration(180))
                .withEndAction(() -> bottomBar.setVisibility(visible ? View.VISIBLE : View.INVISIBLE))
                .start();
        if (visible) {
            topBar.setVisibility(View.VISIBLE);
            bottomBar.setVisibility(View.VISIBLE);
        }
    }

    public void show() {
        closing = false;
        setVisibility(View.VISIBLE);
        setAlpha(0f);
        animate().alpha(1f).setDuration(Motion.duration(160)).start();
    }

    /** 释放解码线程池；Activity 销毁时调用。 */
    public void dispose() {
        clearPageBitmaps();
        io.shutdownNow();
    }

    public void dismiss() {
        if (closing) return;
        closing = true;
        animate().alpha(0f).setDuration(Motion.duration(160))
                .withEndAction(() -> {
                    setVisibility(View.GONE);
                    clearPageBitmaps();
                    if (listener != null) listener.onClosed();
                }).start();
    }
}
