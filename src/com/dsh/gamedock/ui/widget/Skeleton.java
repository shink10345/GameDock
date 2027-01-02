package com.dsh.gamedock.ui.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.dsh.gamedock.ui.Motion;
import com.dsh.gamedock.ui.Ui;
import com.dsh.gamedock.ui.theme.Theme;

/** 轻量加载骨架工具：圆角占位块、16:9 封面图位与统一的呼吸脉冲动画。 */
public final class Skeleton {

    private Skeleton() {
    }

    /** 固定宽高比的容器：加载前后高度锁定，避免图片到达时列表跳版。 */
    public static final class AspectFrame extends FrameLayout {
        private final int widthRatio;
        private final int heightRatio;

        public AspectFrame(Context context, int widthRatio, int heightRatio) {
            super(context);
            this.widthRatio = Math.max(1, widthRatio);
            this.heightRatio = Math.max(1, heightRatio);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int w = MeasureSpec.getSize(widthMeasureSpec);
            if (w <= 0) {
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
                return;
            }
            int h = Math.round(w * (float) heightRatio / widthRatio);
            super.onMeasure(
                    MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
        }
    }

    /** 一块圆角骨架占位条（底色取 surfaceContainerHighest）。 */
    public static View block(Context context, Theme theme, float radiusDp) {
        View v = new View(context);
        v.setBackground(Ui.rounded(context, theme.surfaceContainerHighest, radiusDp));
        A11y.decorative(v);
        return v;
    }

    /** 16:9 封面骨架占位框，与资讯动态流大图卡同构。 */
    public static FrameLayout cover16x9(Context context, Theme theme) {
        AspectFrame box = new AspectFrame(context, 16, 9);
        box.addView(block(context, theme, 0), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return box;
    }

    /** 21:9 封面骨架占位框。 */
    public static FrameLayout cover21x9(Context context, Theme theme) {
        AspectFrame box = new AspectFrame(context, 21, 9);
        box.addView(block(context, theme, 0), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return box;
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
