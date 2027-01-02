package com.dsh.gamedock.ui.widget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.gamedock.ui.Icons;
import com.dsh.gamedock.ui.Ui;
import com.dsh.gamedock.ui.theme.Theme;

/**
 * 统一列表行：设置项、面板动作、游戏列表共用同一套尺寸与配色。
 *
 * <pre>
 * [前置图标 / 图标块 / 序号] [标题 + 副标题] ......... [状态文字][尾部控件][箭头]
 * </pre>
 *
 * 行高 58dp，左右内边距 10dp、上下 8dp；标题 14sp、副标题 11sp、状态 11.5sp 粗体。
 * 可点行默认带 18dp 圆角涟漪 + 0.97 按压回弹；需要行内开关时用 {@link #tap(Runnable)}。
 */
public final class ListRow extends LinearLayout {

    public static final float RADIUS = com.dsh.gamedock.ui.M3E.SHAPE_M;
    private static final int ICON_DP = 21;
    private static final int MIN_HEIGHT_DP = 58;

    private final Context context;
    private final Theme theme;
    private LinearLayout texts;
    private TextView titleView;
    private TextView subtitleView;
    private TextView statusView;
    private ImageView iconView;
    private FrameLayout iconTile;
    private int leadingCount;

    public ListRow(Context context, Theme theme) {
        super(context);
        this.context = context;
        this.theme = theme;
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setMinimumHeight(Ui.dp(context, MIN_HEIGHT_DP));
        setPadding(Ui.dp(context, 10), Ui.dp(context, 8),
                Ui.dp(context, 10), Ui.dp(context, 8));
    }

    public ListRow icon(int res) {
        return icon(res, theme.liquidGlass ? theme.primary : theme.onSurfaceVariant, ICON_DP);
    }

    public ListRow icon(int res, int color) {
        return icon(res, color, ICON_DP);
    }

    public ListRow icon(int res, int color, int sizeDp) {
        if (res == 0) return this;
        if (theme.liquidGlass) {
            int tileTint = (color == theme.onSurfaceVariant || color == theme.onSurface)
                    ? theme.primary : color;
            int tileSize = Ui.dp(context, 34);
            FrameLayout tile = new FrameLayout(context);
            tile.setBackground(com.dsh.gamedock.ui.theme.LiquidGlass.iconTileDrawable(
                    context, theme, tileTint));
            int innerDp = Math.min(sizeDp, 18);
            iconView = Ui.icon(context, res, innerDp, tileTint);
            tile.addView(iconView, new FrameLayout.LayoutParams(
                    Ui.dp(context, innerDp), Ui.dp(context, innerDp), Gravity.CENTER));
            iconTile = tile;
            addLeading(tile, new LinearLayout.LayoutParams(tileSize, tileSize));
            return this;
        }
        iconView = Ui.icon(context, res, sizeDp, color);
        addLeading(iconView);
        return this;
    }

    /** 占位：与左侧图标等宽的透明空白，让「选中行有勾、未选中行没图标」的文字仍然左对齐。 */
    public ListRow iconSlot() {
        if (iconView != null) return this;
        int size = Ui.dp(context, theme.liquidGlass ? 34 : ICON_DP);
        addLeading(new View(context), new LinearLayout.LayoutParams(size, size));
        return this;
    }

    /** 38dp 圆角色块 + 应用图标，取不到图标时用标题首字母。 */
    public ListRow appIcon(Bitmap bitmap, String fallbackText) {
        int size = Ui.dp(context, 38);
        FrameLayout box = new FrameLayout(context);
        box.setBackground(Ui.rounded(context, theme.surfaceContainerLowest,12));
        box.setClipToOutline(true);
        if (bitmap != null) {
            ImageView image = new ImageView(context);
            image.setImageBitmap(bitmap);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            box.addView(image, new FrameLayout.LayoutParams(size, size));
        } else {
            TextView letter = Ui.text(context, firstLetter(fallbackText), 16f,
                    theme.onSurfaceVariant, Typeface.BOLD);
            letter.setGravity(Gravity.CENTER);
            box.addView(letter, new FrameLayout.LayoutParams(size, size));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.rightMargin = Ui.dp(context, 12);
        addLeading(box, lp);
        return this;
    }

    public ListRow title(CharSequence text) {
        return title(text, com.dsh.gamedock.ui.M3E.TITLE_MEDIUM, theme.onSurface, Typeface.NORMAL);
    }

    public ListRow title(CharSequence text, float sizeSp, int color, int style) {
        if (titleView == null) {
            titleView = Ui.text(context, text, sizeSp, color, style);
            titleView.setSingleLine(true);
            titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            textsColumn().addView(titleView);
        } else {
            titleView.setText(text);
            titleView.setTextSize(sizeSp);
            titleView.setTextColor(color);
            titleView.setTypeface(Typeface.create("sans-serif", style));
        }
        return this;
    }

    public ListRow subtitle(CharSequence text) {
        if (text == null || text.length() == 0) {
            if (subtitleView != null) subtitleView.setVisibility(GONE);
            return this;
        }
        if (subtitleView == null) {
            subtitleView = Ui.text(context, text, com.dsh.gamedock.ui.M3E.LABEL_MEDIUM,
                    theme.onSurfaceVariant, Typeface.NORMAL);
            subtitleView.setSingleLine(true);
            subtitleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(context, 1);
            textsColumn().addView(subtitleView, lp);
        } else {
            subtitleView.setText(text);
            subtitleView.setVisibility(VISIBLE);
        }
        return this;
    }

    public ListRow status(CharSequence text) {
        return status(text, theme.onSurfaceVariant);
    }

    public ListRow status(CharSequence text, int color) {
        if (statusView == null) {
            statusView = Ui.text(context, text, com.dsh.gamedock.ui.M3E.LABEL_MEDIUM,
                    color, Typeface.BOLD);
            statusView.setGravity(Gravity.END);
            statusView.setSingleLine(true);
            addView(statusView);
        } else {
            statusView.setText(text);
            statusView.setTextColor(color);
        }
        return this;
    }

    /** 尾部图标（如“添加”“恢复”前的箭头）。 */
    public ListRow trailingIcon(int res, int color, int sizeDp) {
        if (res == 0) return this;
        addView(Ui.icon(context, res, sizeDp, color));
        return this;
    }

    /** 尾部控件（开关、按钮、图标），加在状态文字后面。 */
    public ListRow trailing(View view) {
        if (view != null) addView(view);
        return this;
    }

    public ListRow chevron() {
        int chevronColor = theme.liquidGlass
                ? Theme.alpha(theme.onSurfaceVariant, 0.55f)
                : theme.onSurfaceVariant;
        ImageView chevron = Ui.icon(context, Icons.of("chevron"), 18, chevronColor);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Ui.dp(context, 18), Ui.dp(context, 18));
        lp.leftMargin = Ui.dp(context, 4);
        addView(chevron, lp);
        return this;
    }

    /** 图标 + 标题 + 状态文字统一改成强调色（如危险操作）。 */
    public ListRow accent(int color) {
        if (titleView != null) titleView.setTextColor(color);
        if (iconView != null) iconView.setColorFilter(color);
        if (iconTile != null && theme.liquidGlass) {
            iconTile.setBackground(com.dsh.gamedock.ui.theme.LiquidGlass.iconTileDrawable(
                    context, theme, color));
        }
        if (statusView != null) statusView.setTextColor(color);
        return this;
    }

    /** 可点行：涟漪 + 按压回弹 + 点击回调。 */
    public ListRow clickable(Runnable run) {
        setClickable(true);
        setFocusable(true);
        Ui.setRipple(this, theme, RADIUS);
        Ui.pressScale(this);
        setOnClickListener(v -> {
            if (run != null) run.run();
        });
        return this;
    }

    /** 可点但不要涟漪/回弹（行内已有开关时用）。 */
    public ListRow tap(Runnable run) {
        setClickable(true);
        setFocusable(true);
        setOnClickListener(v -> {
            if (run != null) run.run();
        });
        return this;
    }

    public TextView titleView() {
        return titleView;
    }

    public TextView subtitleView() {
        return subtitleView;
    }

    public TextView statusView() {
        return statusView;
    }

    private LinearLayout textsColumn() {
        if (texts == null) {
            texts = Ui.column(context);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = leadingCount > 0 ? Ui.dp(context, 12) : 0;
            addView(texts, leadingCount, lp);
        }
        return texts;
    }

    private void addLeading(View view) {
        addLeading(view, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void addLeading(View view, LinearLayout.LayoutParams lp) {
        addView(view, leadingCount, lp);
        leadingCount++;
    }

    private static String firstLetter(String title) {
        if (title == null || title.isEmpty()) return "?";
        return title.substring(0, 1).toUpperCase();
    }
}
