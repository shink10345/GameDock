package com.dsh.gamedock.ui.widget;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.dsh.gamedock.R;
import com.dsh.gamedock.ui.Motion;
import com.dsh.gamedock.ui.Ui;
import com.dsh.gamedock.ui.theme.Theme;

/** 底部弹出面板（MD3 bottom sheet 的自绘实现）。 */
public final class Sheet extends Dialog {

    private final Context context;
    private final Theme theme;
    private final LinearLayout content;
    private final TextView titleView;
    private final MaxScrollView scroll;
    private final LinearLayout panel;
    private FrameLayout root;
    private int lastIme = -1;
    private int statusTop;
    private boolean closing;
    private float dragStartY;
    private float lastDragY;
    private long lastDragAt;
    private float dragVelocityY;

    public Sheet(Context context, Theme theme, String title) {
        super(context, R.style.Theme_GameDock_Sheet);
        this.context = context;
        this.theme = theme;

        root = new FrameLayout(context);
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        panel = Ui.column(context);
        if (theme.liquidGlass) {
            panel.setBackground(com.dsh.gamedock.ui.theme.LiquidGlass.sheetDrawable(
                    context, theme, com.dsh.gamedock.ui.M3E.SHAPE_XL));
        } else {
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(theme.surfaceContainerLow);
            float r = Ui.dpF(context, com.dsh.gamedock.ui.M3E.SHAPE_XL);
            bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
            panel.setBackground(bg);
        }
        panel.setPadding(Ui.dp(context, 20), 0, Ui.dp(context, 20), Ui.dp(context, 12));

        LinearLayout dragHeader = Ui.column(context);
        dragHeader.setMinimumHeight(Ui.dp(context, 36));
        View handle = new View(context);
        handle.setBackground(Ui.rounded(context, Theme.alpha(theme.onSurfaceVariant, 0.4f), 2));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(Ui.dp(context, 32), Ui.dp(context, 4));
        hlp.topMargin = Ui.dp(context, 10);
        hlp.bottomMargin = title == null ? Ui.dp(context, 10) : 0;
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        dragHeader.addView(handle, hlp);

        titleView = Ui.text(context, title == null ? "" : title,
                com.dsh.gamedock.ui.M3E.TITLE_LARGE, theme.onSurface, Typeface.BOLD);
        titleView.setVisibility(title == null ? View.GONE : View.VISIBLE);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(context, 14);
        tlp.bottomMargin = Ui.dp(context, 6);
        dragHeader.addView(titleView, tlp);
        attachDragDismiss(dragHeader);
        panel.addView(dragHeader, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        content = Ui.column(context);
        content.setPadding(0, Ui.dp(context, 4), 0, Ui.dp(context, 12));
        scroll = new MaxScrollView(context);
        scroll.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int screenW = context.getResources().getDisplayMetrics().widthPixels;
        int maxPanelW = Ui.dp(context, 560);
        int panelW = screenW > Ui.dp(context, 600) ? maxPanelW : ViewGroup.LayoutParams.MATCH_PARENT;
        root.addView(panel, new FrameLayout.LayoutParams(
                panelW, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        // 窗口铺满全屏后，系统的「点外部关闭」不再生效，这里自己实现；
        // 面板本身要吃掉点击，避免面板内空白处误关。
        panel.setClickable(true);
        root.setClickable(true);
        root.setOnClickListener(v -> dismiss());
        setContentView(root);

        Window window = getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            // 高度必须撑满窗口：否则弹出键盘时窗口不会被 resize，面板下半截（输入框、按钮）
            // 会被压在键盘底下。配合 ADJUST_RESIZE，面板会整体抬到键盘上方。
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            window.setGravity(Gravity.BOTTOM);
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.22f);
            // 自带窗口动画是固定 280ms，不会跟随"动画速率"，改由 show/dismiss 里的代码动画驱动。
            window.setWindowAnimations(0);
        }
        setCanceledOnTouchOutside(true);
        applyInsets();
    }

    /** 顶部把手与标题区支持下拉关闭：跟手下滑，超阈值或快速下滑即收起，否则弹性回位。 */
    private void attachDragDismiss(View target) {
        target.setOnTouchListener((v, event) -> {
            if (closing) return true;
            switch (event.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    panel.animate().cancel();
                    dragStartY = event.getRawY();
                    lastDragY = dragStartY;
                    lastDragAt = event.getEventTime();
                    dragVelocityY = 0f;
                    return true;
                case android.view.MotionEvent.ACTION_MOVE: {
                    float nowY = event.getRawY();
                    long dt = Math.max(1L, event.getEventTime() - lastDragAt);
                    dragVelocityY = (nowY - lastDragY) / dt;
                    lastDragY = nowY;
                    lastDragAt = event.getEventTime();
                    float dy = Math.max(0f, nowY - dragStartY);
                    panel.setTranslationY(dy);
                    float h = Math.max(1f, panel.getHeight());
                    panel.setAlpha(1f - Math.min(0.35f, (dy / h) * 0.45f));
                    return true;
                }
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL: {
                    float dy = Math.max(0f, event.getRawY() - dragStartY);
                    float threshold = Math.min(Ui.dpF(context, 120), Math.max(Ui.dpF(context, 64), panel.getHeight() * 0.28f));
                    boolean flick = dy > Ui.dpF(context, 24) && dragVelocityY > 0.65f;
                    if (dy >= threshold || flick) {
                        dismiss();
                    } else {
                        panel.animate().translationY(0f).alpha(1f)
                                .setDuration(Motion.duration(220))
                                .setInterpolator(Motion.EMPHASIZED).start();
                    }
                    return true;
                }
                default:
                    return false;
            }
        });
    }

    /**
     * 键盘处理：Dialog 窗口在部分 ROM 上不会随 IME 缩小（adjustResize 无效），
     * 所以关掉系统自动 fit，自己读 IME inset 把面板抬上去并限制高度。
     */
    private void applyInsets() {
        Window window = getWindow();
        if (window == null) return;
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false);
        }
        window.getDecorView().setOnApplyWindowInsetsListener((v, insets) -> {
            int nav;
            int ime = 0;
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                nav = insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom;
                ime = insets.getInsets(android.view.WindowInsets.Type.ime()).bottom;
                statusTop = insets.getInsets(android.view.WindowInsets.Type.statusBars()).top;
            } else {
                nav = insets.getSystemWindowInsetBottom();
                statusTop = insets.getSystemWindowInsetTop();
            }
            if (ime <= 0) {
                // 有的第三方输入法（例如悬浮式/自带候选栏的）不走标准 ime inset，
                // 退回用「窗口可见区域被吃掉多少」估算。
                ime = detectImeFallback();
            }
            applyKeyboardOffset(nav, ime);
            return insets;
        });
    }

    /** 兜底估算键盘高度：窗口可见区域底部被顶掉的高度。 */
    private int detectImeFallback() {
        if (root == null || root.getRootView() == null) return 0;
        android.graphics.Rect visible = new android.graphics.Rect();
        root.getRootView().getWindowVisibleDisplayFrame(visible);
        int windowH = root.getRootView().getHeight();
        if (windowH <= 0) return 0;
        int hidden = windowH - visible.bottom;
        return hidden > Ui.dp(context, 100) ? hidden : 0;
    }

    private void applyKeyboardOffset(int nav, int ime) {
        int bottomPad = Ui.dp(context, 12) + (ime > 0 ? 0 : nav);
        panel.setPadding(panel.getPaddingLeft(), 0, panel.getPaddingRight(), bottomPad);

        if (!(panel.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) panel.getLayoutParams();
        if (lp.bottomMargin == ime && lastIme == ime) return;
        // 候选栏展开/收起这类小变化直接生效，别每次都跑一遍过渡（否则会抖）。
        boolean big = Math.abs(ime - lastIme) > Ui.dp(context, 40)
                || (ime > 0) != (lastIme > 0);
        lastIme = ime;

        int rootH = root.getHeight() > 0 ? root.getHeight()
                : getContext().getResources().getDisplayMetrics().heightPixels;
        int topInset = statusTop;
        int scrollMax = 0;
        if (ime > 0) {
            // 面板顶部不能顶到状态栏：可用高度 = 窗口高 - 键盘 - 状态栏 - 一点留白。
            int fixed = Math.max(0, panel.getHeight() - scroll.getHeight());
            int avail = rootH - ime - topInset - Ui.dp(context, 8);
            scrollMax = Math.max(Ui.dp(context, 120), avail - fixed);
        }

        if (big) {
            android.transition.AutoTransition transition = new android.transition.AutoTransition();
            transition.setDuration(Motion.duration(220));
            transition.setInterpolator(Motion.SHEET);
            android.transition.TransitionManager.beginDelayedTransition(root, transition);
        }
        scroll.setMaxHeightOverride(scrollMax);
        lp.bottomMargin = ime;
        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        panel.setLayoutParams(lp);
    }

    public LinearLayout content() {
        return content;
    }

    /** 面板动作行：与设置页状态行共用 {@link ListRow}，尺寸与配色一致。 */
    public void addAction(int iconRes, String label, String subtitle, Runnable action) {
        addAction(iconRes, label, subtitle, action, false);
    }

    /**
     * @param alignIcon true 时即使本行没有图标也留出图标位，用于「只有选中项带勾」的选择列表，
     *                  否则未选中项的文字会比选中项左移一截。
     */
    public void addAction(int iconRes, String label, String subtitle, Runnable action,
                          boolean alignIcon) {
        ListRow base = new ListRow(context, theme);
        if (iconRes != 0) base.icon(iconRes);
        else if (alignIcon) base.iconSlot();
        ListRow row = base
                .title(label)
                .subtitle(subtitle)
                .clickable(() -> {
                    dismiss();
                    if (action == null) return;
                    // 面板收起有 200ms 动画（这段期间遮罩还在），立刻执行动作会让
                    // 背后的页面变化发生在"半暗"的画面上，看起来像闪一下黑。
                    content.postDelayed(action, Motion.duration(200) + 40);
                });
        content.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    @Override
    public void show() {
        super.show();
        Window window = getWindow();
        if (window != null) {
            // 必须保持 MATCH_PARENT：写成 WRAP_CONTENT 会让窗口不随键盘缩小，
            // 面板下半截（输入框/按钮）会被压在键盘下面。
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            window.getDecorView().requestApplyInsets();
        }
        setHostBlur(true);
        panel.animate().cancel();
        panel.setTranslationY(Ui.dpF(context, 64));
        panel.setAlpha(0f);
        panel.animate().translationY(0f).alpha(1f)
                .setDuration(Motion.duration(280))
                .setInterpolator(Motion.EMPHASIZED).start();
    }

    @Override
    public void dismiss() {
        if (closing) {
            super.dismiss();
            return;
        }
        closing = true;
        try {
            // 关闭时先把遮罩清掉，避免退出动画期间留下一层压暗/黑边。
            if (getWindow() != null) getWindow().setDimAmount(0f);
        } catch (Throwable ignored) {
        }
        setHostBlur(false);
        panel.animate().cancel();
        float curY = panel.getTranslationY();
        float endY = curY > 0f
                ? Math.max(curY + Ui.dpF(context, 80), panel.getHeight())
                : Ui.dpF(context, 48);
        panel.animate().translationY(endY).alpha(0f)
                .setDuration(Motion.duration(200))
                .setInterpolator(Motion.STANDARD)
                .withEndAction(() -> {
                    if (!isShowing()) return;
                    Sheet.super.dismiss();
                }).start();
        panel.postDelayed(() -> {
            if (!isShowing()) return;
            Sheet.super.dismiss();
        }, Motion.duration(200) + 60);
    }

    /** 面板打开时把宿主窗口内容做磨砂模糊（Android 12+，关掉会立刻还原）。 */
    private boolean blurEnabled = true;

    /** 高面板（如报告）关掉宿主模糊：开销大，且会把点击涟漪糊成一团怪影。 */
    public void disableHostBlur() {
        blurEnabled = false;
        setHostBlur(false);
    }

    @Override
    protected void onStop() {
        // 切后台/锁屏时清掉宿主模糊：否则回来后整页仍是模糊的，看起来像卡屏。
        setHostBlur(false);
        super.onStop();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (isShowing() && blurEnabled) setHostBlur(true);
    }

    private void setHostBlur(boolean on) {
        if (!blurEnabled) on = false;
        if (android.os.Build.VERSION.SDK_INT < 31) return;
        if (!(context instanceof android.app.Activity)) return;
        android.view.View decor = ((android.app.Activity) context).getWindow().getDecorView();
        if (decor == null) return;
        try {
            boolean apply = on && (theme.liquidGlass || com.dsh.gamedock.data.Prefs.get().frostedGlass());
            decor.setRenderEffect(apply
                    ? android.graphics.RenderEffect.createBlurEffect(
                            Ui.dpF(context, 18), Ui.dpF(context, 18),
                            android.graphics.Shader.TileMode.CLAMP)
                    : null);
        } catch (Throwable ignored) {
            // 个别机型/省电模式不支持 GPU 模糊，降级为原来的半透明遮罩。
        }
    }

    private static final class MaxScrollView extends ScrollView {
        private int maxOverride;

        MaxScrollView(Context context) {
            super(context);
            setVerticalScrollBarEnabled(false);
        }

        /** 键盘弹出时把可用高度压进来；0 表示不额外限制。 */
        void setMaxHeightOverride(int px) {
            if (maxOverride != px) {
                maxOverride = px;
                requestLayout();
            }
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int max = Math.round(getResources().getDisplayMetrics().heightPixels * 0.68f);
            if (maxOverride > 0) max = Math.min(max, maxOverride);
            int heightMode = MeasureSpec.getMode(heightMeasureSpec);
            int heightSize = MeasureSpec.getSize(heightMeasureSpec);
            int spec;
            if (heightMode == MeasureSpec.UNSPECIFIED || heightSize > max) {
                spec = MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST);
            } else {
                spec = heightMeasureSpec;
            }
            super.onMeasure(widthMeasureSpec, spec);
        }
    }
}
