package com.dsh.gamedock.ui;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.os.Build;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.gamedock.ui.theme.Theme;

/** 视图构建工具。所有尺寸、圆角、涟漪、按压动效统一从这里来。 */
public final class Ui {

    private Ui() {
    }

    public static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    public static float dpF(Context context, float value) {
        return value * context.getResources().getDisplayMetrics().density;
    }

    public static TextView text(Context context, CharSequence text, float sizeSp, int color, int style) {
        TextView v = new TextView(context);
        v.setText(text);
        v.setTextSize(sizeSp);
        v.setTextColor(color);
        v.setTypeface(Typeface.create("sans-serif", style));
        v.setIncludeFontPadding(false);
        v.setLineSpacing(dp(context, 2), 1f);
        v.setGravity(Gravity.CENTER_VERTICAL);
        // 单行 TextView 不设省略号会直接裁字；多行未限高时该设置不生效。
        v.setEllipsize(TextUtils.TruncateAt.END);
        return v;
    }

    public static ImageView icon(Context context, int res, int sizeDp, int color) {
        ImageView iv = new ImageView(context);
        iv.setImageResource(res);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setColorFilter(color);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(context, sizeDp), dp(context, sizeDp));
        iv.setLayoutParams(lp);
        return iv;
    }

    public static FrameLayout iconButton(Context context, Theme theme, int res, int sizeDp,
                                         int color, View.OnClickListener listener) {
        return iconButton(context, theme, res, sizeDp, color, listener, 11);
    }

    /**
     * 带内边距的图标按钮。默认 11dp padding + 44dp 最小尺寸适合 44×44 的按钮；
     * 40×32 这类小按钮要用更小的 padding，否则 20dp 图标只剩十几 dp 的可用区、会被裁掉。
     */
    public static FrameLayout iconButton(Context context, Theme theme, int res, int sizeDp,
                                         int color, View.OnClickListener listener, int padDp) {
        FrameLayout box = new FrameLayout(context);
        boolean glassCircle = theme != null && theme.liquidGlass && padDp >= 10;
        if (glassCircle) {
            int circlePad = Math.max(8, padDp - 2);
            box.setPadding(dp(context, circlePad), dp(context, circlePad),
                    dp(context, circlePad), dp(context, circlePad));
            int dim = dp(context, 38);
            box.setMinimumWidth(dim);
            box.setMinimumHeight(dim);
            box.setBackground(com.dsh.gamedock.ui.theme.LiquidGlass.circleButtonDrawable(context, theme));
        } else {
            box.setPadding(dp(context, padDp), dp(context, padDp), dp(context, padDp), dp(context, padDp));
            box.setMinimumWidth(dp(context, Math.max(44, sizeDp + padDp * 2)));
            box.setMinimumHeight(dp(context, Math.max(44, sizeDp + padDp * 2)));
        }
        ImageView iv = new ImageView(context);
        iv.setImageResource(res);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setColorFilter(color);
        int iconPx = dp(context, glassCircle ? Math.min(sizeDp, 19) : sizeDp);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(iconPx, iconPx, Gravity.CENTER);
        box.addView(iv, ilp);
        box.setForeground(circleRipple(theme, color));
        box.setClickable(true);
        box.setFocusable(true);
        box.setOnClickListener(listener);
        pressScale(box);
        return box;
    }

    public static Drawable rounded(Context context, int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dpF(context, radiusDp));
        return d;
    }

    /** 大卡片圆角（区块卡片、面板卡片）。 */
    public static final float RADIUS_SECTION = 24f;
    /** 小卡片圆角（网格卡片、图标块、标签块）。 */
    public static final float RADIUS_CARD = 16f;

    /** Miuix 区块超椭圆卡片圆角（对齐 GlassCardDefaults.CornerRadius = 20.dp）。 */
    private static final float MIUIX_SECTION_CORNER = 20f;

    /**
     * 区块卡片统一底色与圆角：Material 3 下为 surfaceContainerHigh 实心块，
     * Miuix 澎湃玻璃下为官方 20dp G2 超椭圆卡片（#FFFFFF / #242424）。
     */
    public static Drawable card(Context context, Theme theme) {
        if (theme != null && theme.liquidGlass) {
            return com.dsh.gamedock.ui.theme.LiquidGlass.cardDrawable(context, theme, MIUIX_SECTION_CORNER);
        }
        return rounded(context, theme.surfaceContainerHigh, RADIUS_SECTION);
    }

    /** 为区块卡片一次性套用背景与 Miuix 超椭圆轮廓。 */
    public static void applyCard(View view, Theme theme) {
        if (view == null || theme == null) return;
        view.setBackground(card(view.getContext(), theme));
        if (theme.liquidGlass) {
            com.dsh.gamedock.ui.theme.LiquidGlass.applyCardElevation(view, theme, MIUIX_SECTION_CORNER);
        }
    }

    /** 窗口/独立 Activity 根画布背景：Miuix 下为纯净 #F7F7F7 / #000000 画布，M3 下为实色 surface。 */
    public static void applyWindowBackdrop(View view, Theme theme) {
        if (view == null || theme == null) return;
        if (theme.liquidGlass) {
            view.setBackground(com.dsh.gamedock.ui.theme.LiquidGlass.backdropDrawable(view.getContext(), theme));
        } else {
            view.setBackgroundColor(theme.surface);
        }
    }

    /** 页内固定顶栏背景：Miuix 玻璃下使用顶部平滑淡出（TopAppBarBandBrush），消除水平截断线。 */
    public static void applyHeaderSurface(View view, Theme theme) {
        if (view == null || theme == null) return;
        if (theme.liquidGlass) {
            GradientDrawable fade = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{
                            Theme.alpha(theme.surface, 0.90f),
                            Theme.alpha(theme.surface, 0.45f),
                            Color.TRANSPARENT
                    });
            view.setBackground(fade);
        } else {
            view.setBackgroundColor(theme.surface);
        }
    }

    public static Drawable roundedStroke(Context context, int color, float radiusDp, int strokeColor, float strokeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dpF(context, radiusDp));
        if (strokeDp > 0) d.setStroke(dp(context, strokeDp), strokeColor);
        return d;
    }

    /** 圆形涟漪，用于 icon button（Miuix 对齐 GlassTopAppBarDefaults.buttonPressedOverlay）。 */
    public static Drawable circleRipple(Theme theme, int contentColor) {
        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.OVAL);
        int tint = (theme != null && theme.liquidGlass)
                ? Theme.alpha(theme.dark ? Color.WHITE : Color.BLACK, theme.dark ? 0.14f : 0.10f)
                : Theme.alpha(contentColor, 0.14f);
        return new RippleDrawable(ColorStateList.valueOf(tint), null, mask);
    }

    public static LinearLayout column(Context context) {
        LinearLayout v = new LinearLayout(context);
        v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }

    public static LinearLayout row(Context context) {
        LinearLayout v = new LinearLayout(context);
        v.setOrientation(LinearLayout.HORIZONTAL);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }

    public static View divider(Context context, Theme theme) {
        View v = new View(context);
        float alpha = (theme != null && theme.liquidGlass)
                ? (theme.dark ? 0.65f : 0.72f)
                : 0.7f;
        v.setBackgroundColor(Theme.alpha(theme.outlineVariant, alpha));
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(context, 0.5f))));
        return v;
    }

    /** 按下 0.97 缩放的 Material 状态动效；不拦截点击。 */
    public static void pressScale(View view) {
        view.setOnTouchListener((v, event) -> {
            if (!v.isEnabled()) return false;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(Motion.duration(90)).start();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.animate().scaleX(1f).scaleY(1f).setDuration(Motion.duration(180))
                            .setInterpolator(Motion.STANDARD).start();
                    break;
                default:
                    break;
            }
            return false;
        });
    }

    public static void setRipple(View view, Theme theme, float radiusDp) {
        if (theme != null && theme.liquidGlass) {
            int press = theme.dark
                    ? Theme.alpha(Color.WHITE, 0.14f)
                    : Theme.alpha(Color.BLACK, 0.06f);
            view.setForeground(new RippleDrawable(
                    ColorStateList.valueOf(press), null,
                    shapeMask(radiusDp, view.getContext())));
            return;
        }
        setRipple(view, theme.onSurface, radiusDp);
    }

    public static void setRipple(View view, int rippleColor, float radiusDp) {
        view.setForeground(new RippleDrawable(
                ColorStateList.valueOf(Theme.alpha(rippleColor, 0.14f)), null,
                shapeMask(radiusDp, view.getContext())));
    }

    private static Drawable shapeMask(float radiusDp, Context context) {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dpF(context, radiusDp));
        return mask;
    }

    // ------------------------------------------------------------------
    // 系统栏 / 边到边
    // ------------------------------------------------------------------

    /**
     * 单行文字需要的安全高度（含系统字体缩放、1.32 行高）。
     * 给固定高度的文字控件兜底：高度不要小于它，否则系统字体放大后文字会被上下裁掉。
     */
    public static int textHeight(Context context, float sp) {
        float px = sp * context.getResources().getDisplayMetrics().scaledDensity;
        return (int) Math.ceil(px * 1.32f);
    }

    public static void edgeToEdge(Activity activity, Theme theme) {
        Window window = activity.getWindow();
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.setStatusBarContrastEnforced(false);
            window.setNavigationBarContrastEnforced(false);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false);
            try {
                WindowInsetsController controller = window.getDecorView().getWindowInsetsController();
                if (controller != null) {
                    int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    controller.setSystemBarsAppearance(theme.dark ? 0 : light, light);
                }
            } catch (Throwable ignored) {
                // 部分 ROM 在 DecorView 创建前会抛 NPE，状态栏图标退化为默认即可。
            }
        } else {
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
            if (!theme.dark) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !theme.dark) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            window.getDecorView().setSystemUiVisibility(flags);
            window.setNavigationBarColor(theme.surface);
        }
    }

    public interface InsetsListener {
        void onInsets(int top, int bottom);
    }

    public static void listenInsets(View root, InsetsListener listener) {
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top;
            int bottom;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
                top = bars.top;
                bottom = bars.bottom;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
            }
            listener.onInsets(top, bottom);
            return insets;
        });
        root.requestApplyInsets();
    }

}
