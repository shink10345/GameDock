package com.dsh.gamedock.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;

import com.dsh.gamedock.data.Prefs;

/** Material 3 动效时长与曲线。修改这里即可整体调整应用手感。 */
public final class Motion {

    public static final long SHORT = 150L;
    public static final long MEDIUM = 240L;
    public static final long LONG = 420L;

    /** 标准减速曲线（元素进入）。 */
    public static final Interpolator STANDARD = new PathInterpolator(0.2f, 0f, 0f, 1f);
    /** Emphasized decelerate：更大位移的进入。 */
    public static final Interpolator EMPHASIZED = new PathInterpolator(0.05f, 0.7f, 0.1f, 1f);
    /** Emphasized accelerate：元素退出。 */
    public static final Interpolator ACCELERATE = new PathInterpolator(0.3f, 0f, 0.8f, 0.15f);
    /**
     * 选中滑块滑动曲线：纯减速、**无过冲**，滑块不会先冲过头再弹回。
     * 分段控件与底栏胶囊都用它；需要弹跳的是图标（见 {@link #ELASTIC}）。
     */
    public static final Interpolator SLIDE = new PathInterpolator(0.2f, 0f, 0f, 1f);
    /** 轻微过冲的弹性曲线，只用于图标弹跳，不要再用在滑块位移上。 */
    public static final Interpolator ELASTIC = new PathInterpolator(0.34f, 1.5f, 0.64f, 1f);
    /**
     * 面板随键盘抬起/落下的曲线：轻微过冲（约 12%），到位时不硬停。
     * 过冲幅度比 ELASTIC 小得多——大面积视图用 1.5 的回弹会像弹窗失控。
     */
    public static final Interpolator SHEET = new PathInterpolator(0.22f, 1.12f, 0.36f, 1f);

    /** 当前动画速率（0.5 快速 ~ 2.0 舒缓）。 */
    public static float animSpeed() {
        try {
            return Prefs.get().animSpeed();
        } catch (Throwable ignored) {
            return 1f;
        }
    }

    /** 按“动画速率”设置缩放时长；所有可见动效都应走这里。 */
    public static long duration(long base) {
        float speed = animSpeed();
        // 自适应模式下系统关掉动画（缩放为 0）：直接跳变，不播。
        if (speed <= 0f) return 0L;
        return Math.max(40L, Math.round(base * speed));
    }

    /** 错落入场/延迟同样跟随速率：快速档更紧、舒缓档更松，关掉动画时归零。 */
    public static long delay(long base) {
        float speed = animSpeed();
        return speed <= 0f ? 0L : Math.round(base * speed);
    }

    /** 弹簧逐帧回调。 */
    public interface FloatSink {
        void set(float value);
    }

    /**
     * M3 Expressive 式物理弹簧：阻尼比越小越"弹"，越大越顺。
     * 时长上限按动画速率缩放，弹簧停稳后直接落到目标值。
     * <p>滑块/胶囊位移**不要**用它（会过冲），那两处沿用 {@link #SLIDE}。</p>
     */
    public static ValueAnimator spring(float from, float to, float dampingRatio, float stiffness,
                                       FloatSink sink, Runnable end) {
        // 速率也参与弹簧。注意语义：speed 是"时长倍数"（0.5=快速），
        // 所以刚度要按 1/speed² 放大，快速档才会更"脆"。
        float speed = Math.max(0.25f, animSpeed());
        float stiffnessScaled = Math.max(1f, stiffness) / (speed * speed);
        final float w0 = (float) Math.sqrt(stiffnessScaled);
        final float[] x = {from};
        final float[] v = {0f};
        final float[] elapsed = {0f};
        final boolean[] cancelled = {false};
        long cap = Math.max(240L, Math.min(900L, (long) (1500f / Math.max(0.4f, dampingRatio))));
        ValueAnimator clock = ValueAnimator.ofFloat(0f, 1f);
        clock.setDuration(duration(cap));
        clock.addUpdateListener(a -> {
            float t = clock.getCurrentPlayTime() / 1000f;
            float dt = t - elapsed[0];
            elapsed[0] = t;
            if (dt <= 0f) return;
            if (dt > 0.032f) dt = 0.032f;
            int steps = Math.max(1, (int) Math.ceil(dt / 0.008f));
            float h = dt / steps;
            for (int i = 0; i < steps; i++) {
                float accel = -stiffnessScaled * (x[0] - to) - 2f * dampingRatio * w0 * v[0];
                v[0] += accel * h;
                x[0] += v[0] * h;
            }
            sink.set(x[0]);
        });
        clock.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled[0] = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (cancelled[0]) return;
                sink.set(to);
                if (end != null) end.run();
            }
        });
        clock.start();
        return clock;
    }

    private Motion() {
    }
}
