package com.dsh.gamedock.ui.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.view.View;

import com.dsh.gamedock.ui.Motion;
import com.dsh.gamedock.ui.Ui;
import com.dsh.gamedock.ui.theme.Theme;

/** 轻量加载骨架工具：圆角占位块与统一的呼吸脉冲动画。 */
public final class Skeleton {

    private Skeleton() {
    }

    /** 一块圆角骨架占位条（底色取 surfaceContainerHighest）。 */
    public static View block(Context context, Theme theme, float radiusDp) {
        View v = new View(context);
        v.setBackground(Ui.rounded(context, theme.surfaceContainerHighest, radiusDp));
        A11y.decorative(v);
        return v;
    }

    /**
     * 对容器启动缓慢呼吸动画；系统关闭动画时返回 null（保持静态占位）。
     * 调用方在数据到达或销毁时 cancel 返回值即可。
     */
    public static ValueAnimator pulse(final View target) {
        if (target == null) return null;
        long ms = Motion.duration(850);
        if (ms <= 0) {
            target.setAlpha(0.75f);
            return null;
        }
        ValueAnimator anim = ValueAnimator.ofFloat(0.42f, 0.92f);
        anim.setDuration(ms);
        anim.setRepeatMode(ValueAnimator.REVERSE);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.addUpdateListener(a -> target.setAlpha((float) a.getAnimatedValue()));
        anim.start();
        return anim;
    }
}
