package com.dsh.gamedock.ui.widget;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.gamedock.R;
import com.dsh.gamedock.ui.Motion;
import com.dsh.gamedock.ui.Ui;
import com.dsh.gamedock.ui.theme.Theme;

/** MD3 基础对话框：标题 + 说明 + 两个文字按钮。 */
public final class M3Dialog extends Dialog {

    private boolean closing;

    public M3Dialog(Context context, Theme theme, String title, String message,
                    String negative, String positive, Runnable onPositive) {
        this(context, theme, title, message, negative, positive, theme.primary, onPositive);
    }

    /** 允许指定确认按钮颜色；删除类操作用 theme.error。 */
    public M3Dialog(Context context, Theme theme, String title, String message,
                    String negative, String positive, int positiveColor, Runnable onPositive) {
        super(context, R.style.Theme_GameDock_Dialog);
        LinearLayout card = Ui.column(context);
        card.setBackground(theme.liquidGlass
                ? com.dsh.gamedock.ui.theme.LiquidGlass.dialogDrawable(
                        context, theme, com.dsh.gamedock.ui.M3E.SHAPE_XL)
                : Ui.rounded(context, theme.surfaceContainerHigh, com.dsh.gamedock.ui.M3E.SHAPE_XL));
        card.setPadding(Ui.dp(context, 24), Ui.dp(context, 24), Ui.dp(context, 16), Ui.dp(context, 12));

        TextView t = Ui.text(context, title, com.dsh.gamedock.ui.M3E.TITLE_LARGE,
                theme.onSurface, Typeface.BOLD);
        card.addView(t);
        if (message != null && !message.isEmpty()) {
            TextView m = Ui.text(context, message, com.dsh.gamedock.ui.M3E.BODY_MEDIUM,
                    theme.onSurfaceVariant, Typeface.NORMAL);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mlp.topMargin = Ui.dp(context, 12);
            card.addView(m, mlp);
        }

        LinearLayout actions = Ui.row(context);
        actions.setGravity(Gravity.END);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = Ui.dp(context, 18);
        card.addView(actions, alp);

        if (negative != null) {
            actions.addView(textButton(context, theme, negative, theme.primary, () -> {
                dismiss();
            }), new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(context, 44)));
        }
        actions.addView(textButton(context, theme, positive, positiveColor, () -> {
            dismiss();
            if (onPositive != null) onPositive.run();
        }), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(context, 44)));

        setContentView(card);
        Window window = getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.34f);
            window.setGravity(Gravity.CENTER);
            window.setWindowAnimations(0);
        }
        setCanceledOnTouchOutside(true);
    }

    private TextView textButton(Context context, Theme theme, String text, int color, Runnable action) {
        TextView tv = Ui.text(context, text, com.dsh.gamedock.ui.M3E.LABEL_LARGE,
                color, Typeface.BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(Ui.dp(context, 16), 0, Ui.dp(context, 16), 0);
        tv.setClickable(true);
        tv.setFocusable(true);
        Ui.setRipple(tv, color, com.dsh.gamedock.ui.M3E.SHAPE_FULL);
        Ui.pressScale(tv);
        tv.setOnClickListener(v -> action.run());
        return tv;
    }

    @Override
    public void show() {
        super.show();
        Window window = getWindow();
        if (window != null) {
            int width = Math.min(
                    getContext().getResources().getDisplayMetrics().widthPixels - Ui.dp(getContext(), 56),
                    Ui.dp(getContext(), 380));
            window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        android.view.View root = getWindow() == null ? null : getWindow().getDecorView();
        if (root != null) {
            root.setScaleX(0.92f);
            root.setScaleY(0.92f);
            root.setAlpha(0f);
            root.animate().scaleX(1f).scaleY(1f).alpha(1f)
                    .setDuration(Motion.duration(220))
                    .setInterpolator(Motion.EMPHASIZED).start();
        }
    }

    @Override
    public void dismiss() {
        if (closing) {
            super.dismiss();
            return;
        }
        closing = true;
        android.view.View root = getWindow() == null ? null : getWindow().getDecorView();
        if (root == null) {
            super.dismiss();
            return;
        }
        root.animate().scaleX(0.94f).scaleY(0.94f).alpha(0f)
                .setDuration(Motion.duration(160))
                .setInterpolator(Motion.STANDARD)
                .withEndAction(() -> {
                    if (isShowing()) M3Dialog.super.dismiss();
                }).start();
        root.postDelayed(() -> {
            if (isShowing()) M3Dialog.super.dismiss();
        }, Motion.duration(160) + 60);
    }
}
