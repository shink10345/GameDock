package com.dsh.gamedock.ui.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.gamedock.ui.Motion;
import com.dsh.gamedock.ui.Ui;
import com.dsh.gamedock.ui.theme.Theme;

/** Material 3 底部导航栏：共享选中框在三个目的地之间弹性滑动。 */
public final class NavBar extends FrameLayout {

    public interface OnSelect {
        void onSelect(int index);
    }

    private final Theme theme;
    private int rowHeightDp = 62;
    private int radiusDp = 28;
    private int topPadDp = 6;
    /** 标签行高（dp）：随内容缩放与系统字体大小一起变，避免文字被裁。 */
    private int labelHeightDp = 18;
    /** 底栏内部下间距固定 8dp；“下侧高度”是底栏到屏幕底部的距离，由 Activity 控制。 */
    private static final int INNER_BOTTOM_DP = 8;
    /** 内容（胶囊/图标/文字/扩散圆）随高度等比缩放，避免“只有外框变高”。 */
    private float contentScale = 1f;
    private final int[] icons;
    private final String[] labels;
    private final FrameLayout[] pills;
    private final TextView[] labelViews;
    private final LinearLayout row;
    private final View indicator;
    private int selected;
    private OnSelect listener;
    private boolean floating;
    /** 点击扩散圆：自绘，不占布局，圆心与进度由点击动画驱动。 */
    private final Paint pressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private ValueAnimator pressAnimator;
    private float pressCx;
    private float pressCy;
    private float pressProgress = 1f;
    /** 涟漪的裁剪区域（选中胶囊的圆角矩形），在按下时更新。 */
    private android.graphics.Path pressClip;
    /** 液态玻璃主题下的实时光学折射镜片（捕获同级内容层）。 */
    private com.dsh.gamedock.ui.theme.LiquidGlass.BackdropLens glassLens;

    public NavBar(Context context, Theme theme, int[] icons, String[] labels, int initial, OnSelect listener) {
        super(context);
        this.theme = theme;
        this.icons = icons;
        this.labels = labels;
        this.listener = listener;
        this.selected = Math.max(0, Math.min(icons.length - 1, initial));
        if (theme.liquidGlass) {
            glassLens = new com.dsh.gamedock.ui.theme.LiquidGlass.BackdropLens(
                    this, theme, radiusDp, com.dsh.gamedock.ui.theme.LiquidGlass.Preset.PURE_THIN);
            setWillNotDraw(false);
        } else {
            setBackgroundColor(theme.surfaceContainer);
        }
        setPadding(Ui.dp(context, 8), Ui.dp(context, 6), Ui.dp(context, 8), Ui.dp(context, 8));

        indicator = new View(context);
        indicator.setBackground(theme.liquidGlass
                ? com.dsh.gamedock.ui.theme.LiquidGlass.navIndicatorDrawable(context, theme, false)
                : Ui.rounded(context, theme.secondaryContainer, 16));
        A11y.decorative(indicator);
        addView(indicator, new LayoutParams(Ui.dp(context, 62), Ui.dp(context, 32)));



        row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(context, 62)));

        pills = new FrameLayout[icons.length];
        labelViews = new TextView[icons.length];

        for (int i = 0; i < icons.length; i++) {
            final int index = i;
            LinearLayout item = Ui.column(context);
            item.setGravity(Gravity.CENTER);
            item.setClickable(true);
            item.setFocusable(true);
            item.setDefaultFocusHighlightEnabled(false);
            Ui.pressScale(item);
            item.setOnClickListener(v -> select(index, true));
            item.setContentDescription(labels[i]);

            FrameLayout pill = new FrameLayout(context);
            pill.addView(icon(context, i), new LayoutParams(
                    Ui.dp(context, 23), Ui.dp(context, 23), Gravity.CENTER));
            item.addView(pill, new LinearLayout.LayoutParams(
                    Ui.dp(context, 62), Ui.dp(context, 32)));

            TextView label = Ui.text(context, labels[i], 12f, theme.onSurfaceVariant, Typeface.BOLD);
            label.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(context, 18));
            llp.topMargin = Ui.dp(context, 3);
            item.addView(label, llp);

            row.addView(item, new LinearLayout.LayoutParams(0, Ui.dp(context, 62), 1f));
            pills[i] = pill;
            labelViews[i] = label;
        }
        updateColors();
        applyStyle();
        post(() -> positionIndicator(false));
    }

    private static final int PRESS_DIAMETER_DP = 132;

    /**
     * 高度（dp，含上下内边距）与圆角（dp）：只影响悬浮底栏的外观。
     * 内容按 heightDp/76 等比缩放，整条底栏（外框 + 胶囊 + 图标 + 文字）一起变大变小。
     */
    public void setMetrics(int topPadDp, int sideMarginDp, int radiusDp) {
        this.topPadDp = topPadDp;
        // 高度与宽度都参与自适应：上间距越大 → 内容越大；左右留白越多（底栏越窄）→ 内容越小。
        float density = getResources().getDisplayMetrics().density;
        float screenDp = getResources().getDisplayMetrics().widthPixels / Math.max(1f, density);
        float itemDp = (screenDp - sideMarginDp * 2f) / Math.max(1, icons.length);
        float heightScale = (topPadDp + 62 + INNER_BOTTOM_DP) / 76f;
        float idealItemDp = icons.length >= 4 ? 86f : 110f;
        float widthScale = itemDp / idealItemDp;
        float newScale = Math.max(0.82f, Math.min(1.2f, Math.min(heightScale, widthScale)));
        // 标签文字用 sp：系统字体放大时必须给足高度，否则会上下被裁。
        // 注意 textHeight 返回的是 px，这里要换算成 dp 再参与布局（直接当 dp 会把底栏撑高一倍多）。
        int textPx = Ui.textHeight(getContext(), 11.5f * newScale);
        int newLabelH = Math.max(Math.round(18 * newScale), (int) Math.ceil(textPx / density));
        int newRow = Math.max(54, Math.round(32 * newScale) + 3 + newLabelH);
        if (newRow == rowHeightDp && radiusDp == this.radiusDp
                && labelHeightDp == newLabelH
                && Math.abs(newScale - contentScale) < 0.001f) return;
        rowHeightDp = newRow;
        labelHeightDp = newLabelH;
        this.radiusDp = radiusDp;
        contentScale = newScale;
        // row 是 NavBar（FrameLayout）的直接子 View，参数类型是 FrameLayout.LayoutParams，不能当 LinearLayout 用。
        android.view.ViewGroup.LayoutParams rowLp = row.getLayoutParams();
        rowLp.height = Ui.dp(getContext(), rowHeightDp);
        row.setLayoutParams(rowLp);

        int pillW = Math.round(62 * contentScale);
        int pillH = Math.round(32 * contentScale);
        int iconSize = Math.round(23 * contentScale);
        int labelH = labelHeightDp;
        float labelSp = 11.5f * contentScale;
        for (int i = 0; i < row.getChildCount(); i++) {
            View item = row.getChildAt(i);
            LinearLayout.LayoutParams ilp = (LinearLayout.LayoutParams) item.getLayoutParams();
            ilp.height = Ui.dp(getContext(), rowHeightDp);
            item.setLayoutParams(ilp);
            if (!(item instanceof LinearLayout)) continue;
            LinearLayout column = (LinearLayout) item;
            for (int c = 0; c < column.getChildCount(); c++) {
                View child = column.getChildAt(c);
                if (child instanceof FrameLayout) {
                    LinearLayout.LayoutParams plp =
                            (LinearLayout.LayoutParams) child.getLayoutParams();
                    plp.width = Ui.dp(getContext(), pillW);
                    plp.height = Ui.dp(getContext(), pillH);
                    child.setLayoutParams(plp);
                    View icon = ((FrameLayout) child).getChildAt(0);
                    if (icon != null) {
                        FrameLayout.LayoutParams iclp =
                                (FrameLayout.LayoutParams) icon.getLayoutParams();
                        iclp.width = Ui.dp(getContext(), iconSize);
                        iclp.height = Ui.dp(getContext(), iconSize);
                        icon.setLayoutParams(iclp);
                    }
                } else if (child instanceof TextView) {
                    TextView label = (TextView) child;
                    LinearLayout.LayoutParams llp =
                            (LinearLayout.LayoutParams) label.getLayoutParams();
                    llp.height = Ui.dp(getContext(), labelH);
                    label.setLayoutParams(llp);
                    label.setTextSize(labelSp);
                }
            }
        }
        applyStyle();
        requestLayout();
        post(() -> positionIndicator(false));
    }

    /** 底栏整体高度（含上间距与固定的内部下间距），供页面留白计算。 */
    public int barHeightDp() {
        return topPadDp + rowHeightDp + INNER_BOTTOM_DP;
    }

    private void applyStyle() {
        if (theme.liquidGlass) {
            if (glassLens != null) glassLens.setRadiusDp(radiusDp);
            if (floating) {
                setBackground(null);
                setClipToOutline(false);
                com.dsh.gamedock.ui.theme.LiquidGlass.applySoftElevation(this, theme, radiusDp, 5f);
            } else {
                setBackground(com.dsh.gamedock.ui.theme.LiquidGlass.sheetDrawable(getContext(), theme, 0));
                setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);
                setClipToOutline(false);
                setElevation(0f);
            }
            invalidate();
            return;
        }
        if (floating) {
            setBackground(Ui.rounded(getContext(), theme.surfaceContainerHigh, radiusDp));
            setClipToOutline(true);
            setElevation(Ui.dp(getContext(), 8));
        } else {
            setBackgroundColor(theme.surfaceContainer);
            setClipToOutline(false);
            setElevation(0f);
        }
    }

    /** 绑定底栏下方的内容容器（同级 View），用于柔光玻璃实时深层模糊与环境光采样。 */
    public void attachBackdrop(View source) {
        if (glassLens != null) {
            glassLens.setSource(source);
            invalidate();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (glassLens != null) glassLens.onAttachedToWindow();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (glassLens != null) glassLens.onDetachedFromWindow();
        super.onDetachedFromWindow();
    }

    private ImageView icon(Context context, int index) {
        ImageView icon = new ImageView(context);
        icon.setImageResource(icons[index]);
        icon.setColorFilter(theme.onSecondaryContainer);
        return icon;
    }

    public void setOnSelect(OnSelect listener) {
        this.listener = listener;
    }

    /** 悬浮底栏：圆角卡片 + 阴影；关闭时恢复整宽贴底。 */
    public void setFloating(boolean floating) {
        if (this.floating == floating) return;
        this.floating = floating;
        applyStyle();
        requestLayout();
        post(() -> positionIndicator(false));
    }

    /** 只更新选中颜色，不移动选中框（滑动过程中由 showFraction 接管位置）。 */
    public void updateSelection(int index) {
        if (index < 0 || index >= pills.length) return;
        selected = index;
        updateColors();
    }

    /** 指示器跟随 pager 进度连续移动：position 在 0..count-1 之间。 */
    public void showFraction(float position) {
        if (pills.length == 0 || row.getWidth() <= 0) return;
        float clamped = Math.max(0f, Math.min(pills.length - 1, position));
        int first = (int) Math.floor(clamped);
        int second = Math.min(pills.length - 1, first + 1);
        float fraction = clamped - first;
        FrameLayout p0 = pills[first];
        FrameLayout p1 = pills[second];
        LinearLayout i0 = (LinearLayout) p0.getParent();
        LinearLayout i1 = (LinearLayout) p1.getParent();
        int targetW;
        int targetH;
        float x0;
        float x1;
        float y;
        if (theme.liquidGlass) {
            int insetX = Ui.dp(getContext(), 2);
            int insetY = Ui.dp(getContext(), 3);
            targetW = Math.max(1, i0.getWidth() - insetX * 2);
            targetH = Math.max(1, i0.getHeight() - insetY * 2);
            x0 = row.getLeft() + i0.getLeft() + insetX;
            x1 = row.getLeft() + i1.getLeft() + insetX;
            y = row.getTop() + i0.getTop() + insetY;
        } else {
            targetW = p0.getWidth();
            targetH = p0.getHeight();
            x0 = row.getLeft() + i0.getLeft() + p0.getLeft();
            x1 = row.getLeft() + i1.getLeft() + p1.getLeft();
            y = row.getTop() + i0.getTop() + p0.getTop();
        }
        LayoutParams lp = (LayoutParams) indicator.getLayoutParams();
        if (lp.width != targetW || lp.height != targetH) {
            lp.width = targetW;
            lp.height = targetH;
            indicator.setLayoutParams(lp);
            return;
        }
        indicator.animate().cancel();
        indicator.setX(x0 + (x1 - x0) * fraction);
        indicator.setY(y);
        if (glassLens != null) invalidate();
    }

    public void select(int index, boolean notify) {
        if (index < 0 || index >= pills.length) return;
        boolean changed = index != selected;
        selected = index;
        updateColors();
        positionIndicator(changed);
        if (glassLens != null) invalidate();
        if (notify) playPress(index);
        if (notify && listener != null) listener.onSelect(index);
    }

    private void updateColors() {
        for (int i = 0; i < pills.length; i++) {
            boolean on = i == selected;
            // 选中态进无障碍树：读屏念“已选择”，底栏才像一个真正的 Tab 栏。
            ((View) labelViews[i].getParent()).setSelected(on);
            labelViews[i].setTextColor(on
                    ? (theme.liquidGlass ? theme.primary : theme.onSurface)
                    : theme.onSurfaceVariant);
            labelViews[i].setTypeface(Typeface.create("sans-serif",
                    (theme.liquidGlass && !on) ? Typeface.NORMAL : Typeface.BOLD));
            ImageView icon = (ImageView) pills[i].getChildAt(0);
            icon.setImageResource(icons[i]);
            icon.setColorFilter(on ? (theme.liquidGlass ? theme.primary : theme.onSecondaryContainer)
                    : theme.onSurfaceVariant);
        }
    }

    /** 点击时的主题色扩散（M3）或 Miuix 指示胶囊压感与微缩放反馈 + 图标弹跳。 */
    private void playPress(int index) {
        if (index < 0 || index >= pills.length) return;
        FrameLayout pill = pills[index];
        if (pill == null || row.getWidth() <= 0) return;
        LinearLayout item = (LinearLayout) pill.getParent();
        float x = theme.liquidGlass
                ? (row.getLeft() + item.getLeft() + Ui.dp(getContext(), 2))
                : (row.getLeft() + item.getLeft() + pill.getLeft());
        float y = theme.liquidGlass
                ? (row.getTop() + item.getTop() + Ui.dp(getContext(), 3))
                : (row.getTop() + item.getTop() + pill.getTop());
        float w = theme.liquidGlass ? Math.max(1, item.getWidth() - Ui.dp(getContext(), 4)) : pill.getWidth();
        float h = theme.liquidGlass ? Math.max(1, item.getHeight() - Ui.dp(getContext(), 6)) : pill.getHeight();
        pressCx = x + w / 2f;
        pressCy = y + h / 2f;
        android.graphics.Path clip = new android.graphics.Path();
        clip.addRoundRect(new android.graphics.RectF(x, y, x + w, y + h),
                h / 2f, h / 2f, android.graphics.Path.Direction.CW);
        pressClip = clip;
        if (pressAnimator != null) pressAnimator.cancel();
        long pressMs = Motion.duration(380);
        if (pressMs <= 0) {
            pressProgress = 1f;
            invalidate();
        } else {
            pressAnimator = ValueAnimator.ofFloat(0f, 1f);
            pressAnimator.setDuration(pressMs);
            pressAnimator.setInterpolator(Motion.SLIDE);
            pressAnimator.addUpdateListener(a -> {
                pressProgress = (float) a.getAnimatedValue();
                invalidate();
            });
            pressAnimator.start();
        }

        View icon = pill.getChildAt(0);
        if (icon == null) return;
        icon.animate().cancel();
        icon.setScaleX(1f);
        icon.setScaleY(1f);
        icon.animate().scaleX(1.16f).scaleY(1.16f)
                .setDuration(Motion.duration(90))
                .setInterpolator(Motion.STANDARD)
                .withEndAction(() -> icon.animate().scaleX(1f).scaleY(1f)
                        .setDuration(Motion.duration(260))
                        .setInterpolator(Motion.ELASTIC).start())
                .start();
    }

    private void positionIndicator(boolean animate) {
        if (pills[selected] == null || row.getWidth() <= 0) return;
        FrameLayout pill = pills[selected];
        LinearLayout item = (LinearLayout) pill.getParent();
        int targetW;
        int targetH;
        float x;
        float y;
        if (theme.liquidGlass) {
            int insetX = Ui.dp(getContext(), 2);
            int insetY = Ui.dp(getContext(), 3);
            targetW = Math.max(1, item.getWidth() - insetX * 2);
            targetH = Math.max(1, item.getHeight() - insetY * 2);
            x = row.getLeft() + item.getLeft() + insetX;
            y = row.getTop() + item.getTop() + insetY;
        } else {
            targetW = pill.getWidth();
            targetH = pill.getHeight();
            x = row.getLeft() + item.getLeft() + pill.getLeft();
            y = row.getTop() + item.getTop() + pill.getTop();
        }
        LayoutParams lp = (LayoutParams) indicator.getLayoutParams();
        if (lp.width != targetW || lp.height != targetH) {
            lp.width = targetW;
            lp.height = targetH;
            indicator.setLayoutParams(lp);
            return;
        }
        indicator.animate().cancel();
        if (animate && indicator.getWidth() > 0) {
            // 胶囊位移用无过冲曲线：滑过去就停，不再先冲过头再弹回。
            indicator.animate().x(x).y(y).setDuration(Motion.duration(320))
                    .setInterpolator(Motion.SLIDE).start();
        } else {
            indicator.setX(x);
            indicator.setY(y);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (glassLens != null && floating) {
            glassLens.draw(canvas);
        }
        super.onDraw(canvas);
        if (pressProgress >= 1f) return;
        float t = pressProgress;
        float radius = Ui.dpF(getContext(), PRESS_DIAMETER_DP / 2f) * contentScale
                * (0.10f + 0.90f * t);
        // Miuix 玻璃底栏按压仅在全包裹指示胶囊内给出一层极轻按压加深（GlassNavigationIndicator）；M3 保留主题色扩散。
        pressPaint.setColor(theme.liquidGlass ? (theme.dark ? Color.WHITE : Color.BLACK) : theme.primary);
        float maxAlpha = theme.liquidGlass ? (theme.dark ? 0.14f : 0.10f) : 0.16f;
        pressPaint.setAlpha(Math.round(255 * maxAlpha * (1f - t)));
        if (pressClip != null) {
            int save = canvas.save();
            canvas.clipPath(pressClip);
            canvas.drawCircle(pressCx, pressCy, radius, pressPaint);
            canvas.restoreToCount(save);
        } else {
            canvas.drawCircle(pressCx, pressCy, radius, pressPaint);
        }
    }

    @Override
    public CharSequence getAccessibilityClassName() {
        return "android.widget.TabWidget";
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        positionIndicator(false);
    }
}
