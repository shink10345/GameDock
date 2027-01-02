package com.dsh.gamedock.ui.widget;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.gamedock.ui.Ui;
import com.dsh.gamedock.ui.theme.Theme;

/** Material 3 按钮：filled / tonal / outlined / text。 */
public final class M3Button extends FrameLayout {

    public static final int FILLED = 0;
    public static final int TONAL = 1;
    public static final int OUTLINED = 2;
    public static final int TEXT = 3;
    public static final int DANGER = 4;

    private final TextView label;
    private final ImageView icon;
    private int style;
    private final Theme theme;

    public M3Button(Context context, Theme theme, String text, int iconRes, int style) {
        super(context);
        this.theme = theme;
        this.style = style;

        LinearLayout row = Ui.row(context);
        row.setGravity(Gravity.CENTER);
        int iconColor = textColor();
        if (iconRes != 0) {
            icon = Ui.icon(context, iconRes, 20, iconColor);
            row.addView(icon);
            View gap = new View(context);
            gap.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(context, 8), 1));
            row.addView(gap);
        } else {
            icon = null;
        }
        label = Ui.text(context, text, 15f, iconColor, Typeface.BOLD);
        label.setSingleLine(true);
        row.addView(label);
        addView(row, new FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        applyBackground();
        setClickable(true);
        setFocusable(true);
        Ui.setRipple(this, iconColor, theme.liquidGlass
                ? com.dsh.gamedock.ui.M3E.SHAPE_L
                : com.dsh.gamedock.ui.M3E.SHAPE_FULL);
        setMinimumHeight(Ui.dp(context, theme.liquidGlass ? 48 : 52));
        setPadding(Ui.dp(context, 20), 0, Ui.dp(context, 20), 0);
        setContentDescription(text);
        Ui.pressScale(this);
    }

    public M3Button setStyle(int newStyle) {
        if (this.style == newStyle) return this;
        this.style = newStyle;
        int c = textColor();
        label.setTextColor(c);
        if (icon != null) icon.setColorFilter(c);
        applyBackground();
        Ui.setRipple(this, c, theme.liquidGlass
                ? com.dsh.gamedock.ui.M3E.SHAPE_L
                : com.dsh.gamedock.ui.M3E.SHAPE_FULL);
        return this;
    }

    private int textColor() {
        switch (style) {
            case FILLED:
                return theme.onPrimary;
            case TONAL:
                return theme.onSecondaryContainer;
            case DANGER:
                return theme.onError;
            case OUTLINED:
                return theme.liquidGlass ? theme.onSecondaryContainer : theme.primary;
            case TEXT:
            default:
                return theme.primary;
        }
    }

    private void applyBackground() {
        if (theme.liquidGlass) {
            // 官方 compose-miuix-ui/miuix Button.kt：16dp 超椭圆，primary / secondaryVariant 纯色
            int r = com.dsh.gamedock.ui.M3E.SHAPE_L;
            switch (style) {
                case FILLED:
                    setBackground(com.dsh.gamedock.ui.theme.LiquidGlass.luminousButtonDrawable(
                            getContext(), theme, theme.primary, r));
                    com.dsh.gamedock.ui.theme.LiquidGlass.applyCardElevation(this, theme, r);
                    break;
                case TONAL:
                case OUTLINED:
                    setBackground(com.dsh.gamedock.ui.theme.LiquidGlass.luminousButtonDrawable(
                            getContext(), theme, theme.dark ? 0xFF434343 : 0xFFF0F0F0, r));
                    com.dsh.gamedock.ui.theme.LiquidGlass.applyCardElevation(this, theme, r);
                    break;
                case DANGER:
                    setBackground(com.dsh.gamedock.ui.theme.LiquidGlass.luminousButtonDrawable(
                            getContext(), theme, theme.error, r));
                    com.dsh.gamedock.ui.theme.LiquidGlass.applyCardElevation(this, theme, r);
                    break;
                case TEXT:
                default:
                    setBackgroundColor(Color.TRANSPARENT);
                    setElevation(0f);
                    break;
            }
            return;
        }
        int r = com.dsh.gamedock.ui.M3E.SHAPE_FULL;
        switch (style) {
            case FILLED:
                setBackground(Ui.rounded(getContext(), theme.primary, r));
                break;
            case TONAL:
                setBackground(Ui.rounded(getContext(), theme.secondaryContainer, r));
                break;
            case DANGER:
                setBackground(Ui.rounded(getContext(), theme.error, r));
                break;
            case OUTLINED:
                setBackground(Ui.roundedStroke(getContext(), Color.TRANSPARENT, r, theme.outline, 1));
                break;
            case TEXT:
            default:
                setBackgroundColor(Color.TRANSPARENT);
                break;
        }
    }

    public M3Button setText(String text) {
        label.setText(text);
        setContentDescription(text);
        return this;
    }

    public TextView label() {
        return label;
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        setAlpha(enabled ? 1f : 0.38f);
        setClickable(enabled);
    }

    @Override
    public void setOnClickListener(OnClickListener l) {
        super.setOnClickListener(l);
        setClickable(true);
    }
}
