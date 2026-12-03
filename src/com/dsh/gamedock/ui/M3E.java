package com.dsh.gamedock.ui;

/**
 * Material 3 Expressive 视觉令牌（自绘 UI，不依赖 AndroidX Compose）。
 *
 * <p>M3E 的差异集中在：更大的标题字号与更紧的字距、更大的圆角、胶囊形按钮、
 * 以及阻尼弹簧动效。这里把三类令牌集中起来，组件只引用常量，方便后续继续替换。</p>
 */
public final class M3E {

    // ---- 字体：M3 类型比例（expressive 用偏大字阶） ----
    public static final float DISPLAY_SMALL = 36f;
    public static final float HEADLINE_LARGE = 32f;
    public static final float HEADLINE_MEDIUM = 28f;
    public static final float HEADLINE_SMALL = 24f;
    public static final float TITLE_LARGE = 22f;
    public static final float TITLE_MEDIUM = 16f;
    public static final float TITLE_SMALL = 14f;
    public static final float BODY_LARGE = 16f;
    public static final float BODY_MEDIUM = 14f;
    public static final float BODY_SMALL = 12f;
    public static final float LABEL_LARGE = 14f;
    public static final float LABEL_MEDIUM = 12f;
    public static final float LABEL_SMALL = 11f;
    /** 大标题字距（M3E 用 -0.5dp 收紧版面感）。 */
    public static final float HEADLINE_TRACKING = -0.5f;

    // ---- 形状 ----
    public static final int SHAPE_XS = 8;
    public static final int SHAPE_S = 12;
    public static final int SHAPE_M = 16;
    public static final int SHAPE_L = 20;
    public static final int SHAPE_XL = 28;
    /** 胶囊形：取一个足够大的圆角即可（自绘 GradientDrawable 用 px 半径）。 */
    public static final int SHAPE_FULL = 999;

    // ---- 动效：弹簧（阻尼比 / 刚度） ----
    /** 空间性位移（页面、卡片）：略有回弹。 */
    public static final float SPRING_SPATIAL = 0.7f;
    public static final float SPRING_SPATIAL_STIFFNESS = 380f;
    /** 淡入淡出、颜色等"效果性"动画：不过冲。 */
    public static final float SPRING_EFFECTS = 1.0f;
    public static final float SPRING_EFFECTS_STIFFNESS = 600f;

    private M3E() {
    }
}
