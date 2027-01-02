package com.dsh.gamedock.ui.theme;

import android.content.Context;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.ViewTreeObserver;

import com.dsh.gamedock.ui.M3E;
import com.dsh.gamedock.ui.Ui;

/**
 * Miuix 澎湃柔光玻璃光学引擎（纯 Java 零依赖 1:1 源码级移植）。
 *
 * <p>Adapted from compose-miuix-ui/miuix ({@code MaterialAgsl.kt}, {@code GlassColorBlend.kt},
 * {@code GlassShader.kt}, {@code GlassUniforms.kt}, {@code EdgeStrokeShader.kt},
 * {@code GlassShaderCore.kt}, {@code GlassMaterials.kt}, {@code GlassStyles.kt},
 * {@code EdgeStroke.kt}, {@code GlassShadow.kt}), Apache-2.0 License.</p>
 *
 * <p>Android 13+（API 33+）完整执行 Miuix 四阶段实时 GPU 光学管线：</p>
 * <ol>
 *   <li><b>带越界采样边距（Overspill Padding）的硬件高斯模糊</b>：{@code RenderEffect.createBlurEffect}
 *       配合外扩采样区，彻底杜绝边缘暗环与截断；</li>
 *   <li><b>Miuix 色彩混合着色器（{@code MiuixGlassColorBlendLight/Dark}）</b>：
 *       浅色精确复刻 {@code PuredThinGlassLight}（PlusDarker + SoftLight + HardLight）及可选
 *       {@code ActionBarMaskLight}；深色精确复刻 {@code PuredThinGlassDark}（PlusDarker + Luminosity
 *       + Overlay）及可选 {@code ActionBarMaskDark}，并内置无色三角分布抖动抗色带；</li>
 *   <li><b>可选折射与广域采样着色器（{@code MiuixGlassDither}）</b>：25 点 Vogel 螺旋广域色温采样、
 *       三次亮度曲线、斯涅尔折射/反射与 3 点亚像素梯度超采样；</li>
 *   <li><b>Miuix 双定向半球边缘光着色器（{@code MiuixEdgeStrokeVertical} / 融合版 {@code MiuixGlassEdgeVertical}）</b>：
 *       基于精确超椭圆 SDF 法线，使用 {@code BlendMode.PLUS} 加法光叠加 {@code GlassEdgeStrokes} 边缘高光。</li>
 * </ol>
 */
public final class LiquidGlass {

    /** Miuix 着色器与阴影参数的基准像素密度（3x = 480dpi）。 */
    public static final float SOURCE_DENSITY = 3f;
    /** Miuix 默认抗色带三角抖动系数（{@code GlassDefaults.NoiseCoefficient}）。 */
    public static final float NOISE_COEFFICIENT = 0.0045f;
    /** Miuix 默认材质越界余量（dp，{@code GlassDefaults.Overspill}）。 */
    public static final float OVERSPILL_DP = 3f;

    /** 边缘光照方向参考原点（{@code EdgeStrokeDrawing.kt}）。 */
    private static final float LIGHT_REF_X = 0.5f;
    private static final float LIGHT_REF_Y = 0.7f;

    /** 玻璃材质预设，对应 Miuix 不同层级悬浮组件。 */
    public enum Preset {
        /** 悬浮底栏与常规玻璃胶囊：PuredThinGlass (20dp) + Middle EdgeStroke（shading = false）。 */
        PURE_THIN,
        /** 悬浮顶栏岛：ActionBarMask 垫底 + PuredThinGlass (24dp) + Middle EdgeStroke（高可读性）。 */
        ACTION_BAR,
        /** 顶栏小胶囊/圆形按钮：PuredThinGlass (20dp) + Small EdgeStroke（shading = false）。 */
        SMALL_PILL,
        /** 完整折射玻璃：12dp 模糊 + PuredThinGlass + MiuixGlassDither (CommonMediumRegular) + 融合边缘光。 */
        REFRACTIVE
    }

    private LiquidGlass() {
    }

    /** 是否支持 Android 13+ Miuix AGSL 玻璃管线。 */
    public static boolean supportsAgsl() {
        return Build.VERSION.SDK_INT >= 33 && !agslBroken;
    }

    /** 是否支持 Android 12+ 实时 GPU 背景模糊。 */
    public static boolean supportsHardwareBlur() {
        return Build.VERSION.SDK_INT >= 31;
    }

    /** Miuix 官方纯净页面画布（浅色 #F7F7F7，深色 #000000 纯黑 OLED）。 */
    public static Drawable backdropDrawable(Context context, Theme theme) {
        return new ColorDrawable(theme.surface);
    }

    /** Miuix 官方标准超椭圆卡片（浅色纯白 #FFFFFF，深色 #242424，无生硬描边）。 */
    public static Drawable cardDrawable(Context context, Theme theme, float radiusDp) {
        return new MiuixSquircle.SquircleDrawable(context, theme.surfaceContainer, radiusDp);
    }

    /** 带极轻主题/游戏色融合的 Miuix 超椭圆卡片（保持澎湃干净克制质感）。 */
    public static Drawable tintedCardDrawable(Context context, Theme theme, float radiusDp,
                                              int tintColor, float tintStrength) {
        float blendAmt = Math.max(0f, Math.min(theme.dark ? 0.14f : 0.06f, tintStrength * (theme.dark ? 0.45f : 0.25f)));
        int fill = tintColor != 0 && blendAmt > 0.005f
                ? Theme.blend(theme.surfaceContainer, tintColor, blendAmt)
                : theme.surfaceContainer;
        return new MiuixSquircle.SquircleDrawable(context, fill, radiusDp);
    }

    /** 带克制局部微光晕的旗舰超椭圆卡片（如继续游玩头版卡、统计总览卡）。 */
    public static Drawable auraCardDrawable(Context context, Theme theme, float radiusDp,
                                            int auraColor, float cxFrac, float cyFrac) {
        int accent = auraColor != 0 ? auraColor : theme.primary;
        return new MiuixSquircle.SquircleDrawable(
                context, theme.surfaceContainer, radiusDp,
                0, 0f, false,
                accent, theme.dark ? 0.14f : 0.07f, cxFrac, cyFrac);
    }

    /** Miuix 超椭圆胶囊（非实时模糊时的静态胶囊/次级标签）。 */
    public static Drawable pillDrawable(Context context, Theme theme, float radiusDp) {
        int fill = theme.dark ? theme.surfaceContainerHigh : 0xFFF0F0F0;
        return new MiuixSquircle.SquircleDrawable(context, fill, radiusDp);
    }

    /** Miuix 顶栏圆形按钮背景（{@code GlassTopAppBarDefaults.buttonFill()}）。 */
    public static Drawable circleButtonDrawable(Context context, Theme theme) {
        int fill = theme.dark ? 0xFF292929 : 0xFFFFFFFF;
        int stroke = theme.dark ? Theme.alpha(Color.WHITE, 0.08f) : Theme.alpha(Color.BLACK, 0.05f);
        return new MiuixSquircle.SquircleDrawable(context, fill, M3E.SHAPE_FULL, stroke, 0.6f, false);
    }

    /** Miuix 列表行 34dp 超椭圆图标容器（清透浅色块，匹配澎湃系统设置风格）。 */
    public static Drawable iconTileDrawable(Context context, Theme theme, int accentColor) {
        int accent = accentColor != 0 ? accentColor : theme.primary;
        int fill = theme.dark
                ? Theme.blend(0xFF242424, accent, 0.24f)
                : Theme.blend(0xFFFFFFFF, accent, 0.13f);
        return new MiuixSquircle.SquircleDrawable(context, fill, M3E.SHAPE_M);
    }

    /** Miuix 官方主按钮表面（纯粹超椭圆色块，无塑料渐变高光）。 */
    public static Drawable luminousButtonDrawable(Context context, Theme theme,
                                                  int fillColor, float radiusDp) {
        return new MiuixSquircle.SquircleDrawable(context, fillColor, radiusDp);
    }

    /** Miuix 分段控件轨道（{@code TabRowWithContour} / {@code GlassSegmentedTabRow}）。 */
    public static Drawable trackDrawable(Context context, Theme theme, float radiusDp) {
        int fill = theme.dark ? 0xFF1F1F1F : 0xFFEBEBEB;
        return new MiuixSquircle.SquircleDrawable(context, fill, radiusDp);
    }

    /** Miuix 分段控件滑块指示器（浅色纯白微浮片、深色 #383838 超椭圆块）。 */
    public static Drawable dropletDrawable(Context context, Theme theme, float radiusDp) {
        int fill = theme.dark ? 0xFF383838 : 0xFFFFFFFF;
        int stroke = theme.dark ? Theme.alpha(Color.WHITE, 0.06f) : Theme.alpha(Color.BLACK, 0.04f);
        return new MiuixSquircle.SquircleDrawable(context, fill, radiusDp, stroke, 0.5f, false);
    }

    /** Miuix 悬浮玻璃底栏选中指示胶囊（{@code GlassNavigationBarDefaults.indicatorColor()}）。 */
    public static Drawable navIndicatorDrawable(Context context, Theme theme, boolean pressed) {
        int base = theme.dark ? Color.WHITE : Color.BLACK;
        float alpha = theme.dark ? (pressed ? 0.26f : 0.12f) : (pressed ? 0.16f : 0.06f);
        return new MiuixSquircle.SquircleDrawable(context, Theme.alpha(base, alpha), M3E.SHAPE_FULL);
    }

    /** Miuix 底部抽屉面板（超椭圆顶角 + API 33+ Miuix 边缘高光）。 */
    public static Drawable sheetDrawable(Context context, Theme theme, float topRadiusDp) {
        int fill = theme.dark ? 0xFF242424 : 0xFFF7F7F7;
        return new MiuixGlassChromeDrawable(context, theme, fill, topRadiusDp, true);
    }

    /** Miuix 弹窗卡片（超椭圆 24dp + API 33+ Miuix 边缘高光）。 */
    public static Drawable dialogDrawable(Context context, Theme theme, float radiusDp) {
        int fill = theme.dark ? 0xFF242424 : 0xFFFFFFFF;
        return new MiuixGlassChromeDrawable(context, theme, fill, radiusDp, false);
    }

    /**
     * Miuix 普通内容卡片层级：官方 Miuix Card 在 #F7F7F7 / #000000 画布上为纯平超椭圆（零杂乱阴影），
     * 仅绑定精确超椭圆 Outline 以便子内容完美贴合 G2 曲线。
     */
    public static void applyCardElevation(View view, Theme theme, float radiusDp) {
        if (view == null || theme == null) return;
        view.setElevation(0f);
        view.setOutlineProvider(MiuixSquircle.outlineProvider(radiusDp));
        view.invalidateOutline();
    }

    /**
     * 为悬浮玻璃栏/胶囊挂接 Miuix {@code GlassShadows.Float} 风格极轻柔浮阴影 + 精确超椭圆 Outline。
     */
    public static void applySoftElevation(View view, Theme theme, final float radiusDp, float elevDp) {
        if (view == null || theme == null) return;
        view.setOutlineProvider(MiuixSquircle.outlineProvider(radiusDp));
        view.invalidateOutline();
        view.setElevation(Ui.dpF(view.getContext(), elevDp));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            view.setOutlineAmbientShadowColor(Theme.alpha(Color.BLACK, theme.dark ? 0.34f : 0.06f));
            view.setOutlineSpotShadowColor(Theme.alpha(Color.BLACK, theme.dark ? 0.42f : 0.09f));
        }
    }

    // ------------------------------------------------------------------
    // Miuix 官方 AGSL 着色器源码（1:1 移植自 compose-miuix-ui/miuix）
    // ------------------------------------------------------------------

    /** 若个别设备驱动不支持 AGSL，全局熔断一次并降级到硬件模糊/超椭圆表面，避免重复异常。 */
    private static volatile boolean agslBroken = false;

    /** {@code MaterialAgsl.GlassSilhouetteSdf} */
    private static final String AGSL_GLASS_SILHOUETTE_SDF = ""
            + "uniform float2 in_size;\n"
            + "uniform float4 in_radii;\n"
            + "uniform float in_smoothing;\n"
            + "uniform float4 in_topLeft;\n"
            + "uniform float4 in_topRight;\n"
            + "uniform float4 in_bottomRight;\n"
            + "uniform float4 in_bottomLeft;\n"
            + "float roundedBoxSdf(float2 p, float2 b, float r) {\n"
            + "    float2 d = p - b + r;\n"
            + "    return min(max(d.x, d.y), 0.0) + length(max(d, float2(0.0))) - r;\n"
            + "}\n"
            + "float pickRadius(float2 local, float2 b) {\n"
            + "    float top = (local.x < b.x) ? in_radii.x : in_radii.y;\n"
            + "    float bottom = (local.x < b.x) ? in_radii.w : in_radii.z;\n"
            + "    return min((local.y < b.y) ? top : bottom, min(b.x, b.y));\n"
            + "}\n"
            + "float silhouetteSdf(float2 local) {\n"
            + "    float2 b = in_size * 0.5;\n"
            + "    if (in_smoothing == 0.0) return roundedBoxSdf(abs(local - b), b, pickRadius(local, b));\n"
            + "    bool left = local.x < b.x;\n"
            + "    bool top = local.y < b.y;\n"
            + "    float4 corner = top ? (left ? in_topLeft : in_topRight) : (left ? in_bottomLeft : in_bottomRight);\n"
            + "    float2 edgeDistance = min(local, in_size - local);\n"
            + "    float box = -min(edgeDistance.x, edgeDistance.y);\n"
            + "    if (edgeDistance.x >= corner.x || edgeDistance.y >= corner.y) return box;\n"
            + "    if (max(edgeDistance.x, edgeDistance.y) < 0.0) box = length(edgeDistance);\n"
            + "    if (corner.x <= 0.0) return box;\n"
            + "    float2 q = 1.0 - max(edgeDistance, float2(0.0)) / corner.xy;\n"
            + "    float2 halfExcess = corner.zw * 0.5;\n"
            + "    float2 power = pow(max(q, float2(1e-10)), halfExcess);\n"
            + "    float2 slope = ((1.0 + halfExcess) * power) / corner.xy;\n"
            + "    float2 terms = q * power + max(-edgeDistance, float2(0.0)) * slope;\n"
            + "    float radial = length(terms);\n"
            + "    if (radial == 0.0) return box;\n"
            + "    float d = (radial - 1.0) / length((terms / radial) * slope);\n"
            + "    return max(d, box);\n"
            + "}\n";

    /** {@code MaterialAgsl.RimLighting} */
    private static final String AGSL_RIM_LIGHTING = ""
            + "const float3 kLumaWeights = float3(0.2126, 0.7152, 0.0722);\n"
            + "float luma(float3 color) {\n"
            + "    return dot(color, kLumaWeights);\n"
            + "}\n"
            + "float smooth5Map(float t) {\n"
            + "    t = clamp(mix(0.5, 1.0, t), 0.0, 1.0);\n"
            + "    t = t * t * t * (t * (t * 6.0 - 15.0) + 10.0);\n"
            + "    return (t - 0.5) * 2.0;\n"
            + "}\n"
            + "float edgeCurve(float x, float p) {\n"
            + "    if (x >= 0.85) return 1.0;\n"
            + "    float c = smooth5Map(sqrt(clamp(x, 0.0, 1.0)));\n"
            + "    return 1.0 - pow(1.0 - c, p);\n"
            + "}\n"
            + "float edgeCurveSlope(float x, float p) {\n"
            + "    if (x >= 0.85) return 0.0;\n"
            + "    float t = sqrt(clamp(x, 0.000001, 1.0));\n"
            + "    float u = 0.5 + 0.5 * t;\n"
            + "    float um = u - 1.0;\n"
            + "    float c = smooth5Map(t);\n"
            + "    float slope = 15.0 * u * u * um * um / t;\n"
            + "    return p * pow(max(1.0 - c, 0.0), p - 1.0) * slope;\n"
            + "}\n"
            + "float2 sdfGradient(float2 local) {\n"
            + "    float dx = silhouetteSdf(local + float2(0.5, 0.0)) - silhouetteSdf(local - float2(0.5, 0.0));\n"
            + "    float dy = silhouetteSdf(local + float2(0.0, 0.5)) - silhouetteSdf(local - float2(0.0, 0.5));\n"
            + "    float2 gradient = float2(dx, dy);\n"
            + "    float length2d = length(gradient);\n"
            + "    return (length2d < 0.0001) ? float2(0.0) : gradient / length2d;\n"
            + "}\n"
            + "float3 liftToward(float3 color, float amount) {\n"
            + "    float v = luma(color);\n"
            + "    float w = smoothstep(0.0, 0.5, v);\n"
            + "    float k = mix(1.0 - v, v, w);\n"
            + "    float gain = 1.0 + smoothstep(0.0, 1.0, amount) * mix(0.75, 0.4, w);\n"
            + "    return (color + k) * gain - k;\n"
            + "}\n"
            + "float dynamicAdd(float3 color) {\n"
            + "    float toWhite = smoothstep(0.2, 1.0, distance(float3(1.0), color));\n"
            + "    return mix(0.8, mix(0.2, 1.0, toWhite), luma(color));\n"
            + "}\n"
            + "float lightFalloff(float3 normal, float3 direction, float intensity, float angleRange) {\n"
            + "    float dp = dot(normal, direction);\n"
            + "    float d = clamp(dp, -1.0, 1.0);\n"
            + "    float u = 1.0 - d;\n"
            + "    float positive = sqrt(u) * (u * (u * 0.04587603 + 0.10884186) + 1.41502593);\n"
            + "    float angle = (d < 0.0) ? (3.14159265 - positive) : positive;\n"
            + "    return max(dp, 0.0) * max(intensity * (1.0 - angle / max(angleRange, 0.0001)), 0.0);\n"
            + "}\n"
            + "const float kEdgeAmbient = 0.24;\n"
            + "const float kRimBandFraction = 0.33;\n"
            + "float rimLighten(float3 normal, float4 lightDir, float2 amounts, float3 color) {\n"
            + "    float3 lit = float3(normal.x, -normal.y, normal.z);\n"
            + "    float primary = lightFalloff(lit, lightDir.xyz, amounts.x, lightDir.w);\n"
            + "    float opposite = lightFalloff(lit, lightDir.xyz * float3(-1.0, -1.0, 1.0), amounts.y, lightDir.w);\n"
            + "    float edgeFactor = clamp(length(lit.xy), 0.0, 1.0);\n"
            + "    float raw = clamp(primary + opposite + kEdgeAmbient * edgeFactor, 0.0, 1.0) * dynamicAdd(color);\n"
            + "    raw = pow(clamp(raw, 0.0, 1.0), 0.85);\n"
            + "    float knee = mix(1.0, 0.7, smoothstep(0.0, 0.5, luma(color)));\n"
            + "    return raw / (raw + knee);\n"
            + "}\n"
            + "const float kMaxBevelSlope = 1.7;\n";

    /** {@code MaterialAgsl.HashDither} */
    private static final String AGSL_HASH_DITHER = ""
            + "half4 applyHashDither(half4 color, float2 xy, float coeff) {\n"
            + "    if (color.a > 0.001) {\n"
            + "        float3 p3 = fract(float3(xy.xyx) * float3(0.1031, 0.1030, 0.0973));\n"
            + "        p3 += dot(p3, p3.yxz + 33.33);\n"
            + "        float2 h = fract((p3.xx + p3.yz) * p3.zy);\n"
            + "        half d = half((h.x + h.y - 1.0) * coeff * float(color.a));\n"
            + "        color.rgb = clamp(color.rgb + d, half3(0.0), half3(color.a));\n"
            + "    }\n"
            + "    return color;\n"
            + "}\n";

    /** {@code GlassColorBlend.kt} 亮度辅助函数（Dark 模式 Luminosity 混合使用）。 */
    private static final String AGSL_LUMINANCE = ""
            + "const float3 kLumWeights = float3(0.3, 0.59, 0.11);\n"
            + "float lumOf(float3 c) {\n"
            + "    return dot(c, kLumWeights);\n"
            + "}\n"
            + "float3 clipColor(float3 c) {\n"
            + "    float l = lumOf(c);\n"
            + "    float n = min(min(c.r, c.g), c.b);\n"
            + "    float x = max(max(c.r, c.g), c.b);\n"
            + "    if (n < 0.0) c = l + (c - l) * l / max(l - n, 0.0001);\n"
            + "    if (x > 1.0) c = l + (c - l) * (1.0 - l) / max(x - l, 0.0001);\n"
            + "    return c;\n"
            + "}\n"
            + "float3 setLum(float3 c, float l) {\n"
            + "    return clipColor(c + (l - lumOf(c)));\n"
            + "}\n";

    /** {@code MiuixGlassColorBlendLight}（含可选内联 HashDither）。 */
    private static String buildColorBlendLight(boolean dither) {
        return ""
                + "uniform shader child;\n"
                + "uniform float4 in_blend0;\n"
                + "uniform float4 in_blend1;\n"
                + "uniform float4 in_blend2;\n"
                + "uniform float in_hasUnderlay;\n"
                + (dither ? "uniform float noise_coeff;\n" + AGSL_HASH_DITHER : "")
                + "half4 main(float2 coord) {\n"
                + "    half4 src = child.eval(coord);\n"
                + "    float a = float(src.a);\n"
                + "    if (a <= 0.0) return src;\n"
                + "    float3 d = float3(src.rgb) / a;\n"
                + "    if (in_hasUnderlay > 0.5) {\n"
                + "        d = clamp(d, 0.0, 1.0);\n"
                + "        d = (d + 0.1905882353 * min(d, 1.0 - d)) * (76.0 / 255.0) + (179.0 / 255.0);\n"
                + "    }\n"
                + "    d = clamp(d - in_blend0.a, 0.0, 1.0);\n"
                + "    float3 dd = sqrt(d);\n"
                + "    if (in_hasUnderlay < 0.5) {\n"
                + "        dd = mix(dd, ((16.0 * d - 12.0) * d + 4.0) * d, step(d, float3(0.25)));\n"
                + "    }\n"
                + "    d = clamp(mix(mix(d, dd, in_blend1.a), in_blend2.rgb, in_blend2.a), 0.0, 1.0);\n"
                + "    half4 outColor = half4(half3(d * a), src.a);\n"
                + (dither ? "    outColor = applyHashDither(outColor, coord, noise_coeff);\n" : "")
                + "    return outColor;\n"
                + "}\n";
    }

    /** {@code MiuixGlassColorBlendDark}（含可选内联 HashDither）。 */
    private static String buildColorBlendDark(boolean dither) {
        return ""
                + "uniform shader child;\n"
                + "uniform float4 in_blend0;\n"
                + "uniform float4 in_blend1;\n"
                + "uniform float4 in_blend2;\n"
                + "uniform float in_hasUnderlay;\n"
                + "uniform float in_finishMode;\n"
                + (dither ? "uniform float noise_coeff;\n" : "")
                + AGSL_LUMINANCE
                + (dither ? AGSL_HASH_DITHER : "")
                + "half4 main(float2 coord) {\n"
                + "    half4 src = child.eval(coord);\n"
                + "    float a = float(src.a);\n"
                + "    if (a <= 0.0) return src;\n"
                + "    float3 d = float3(src.rgb) / a;\n"
                + "    if (in_hasUnderlay > 0.5) {\n"
                + "        d = clamp(d, 0.0, 1.0);\n"
                + "        float3 burn = 1.0 - min(float3(1.0), (1.0 - d) / 0.0001);\n"
                + "        d = mix(d, burn, 117.0 / 255.0) * (173.0 / 255.0);\n"
                + "    }\n"
                + "    d = clamp(d - in_blend0.a, 0.0, 1.0);\n"
                + "    d = clamp(mix(d, setLum(d, in_blend1.r), in_blend1.a), 0.0, 1.0);\n"
                + "    if (in_finishMode == 0.0) {\n"
                + "        d = clamp(mix(d, in_blend2.rgb, in_blend2.a), 0.0, 1.0);\n"
                + "    } else {\n"
                + "        float3 contrast = in_finishMode == 3.0 ? d * (1.0 - d) : min(d, 1.0 - d);\n"
                + "        d -= in_blend2.a * (1.0 - 2.0 * in_blend2.r) * contrast;\n"
                + "    }\n"
                + "    half4 outColor = half4(half3(d * a), src.a);\n"
                + (dither ? "    outColor = applyHashDither(outColor, coord, noise_coeff);\n" : "")
                + "    return outColor;\n"
                + "}\n";
    }

    private static final String AGSL_COLOR_BLEND_LIGHT_DITHER = buildColorBlendLight(true);
    private static final String AGSL_COLOR_BLEND_LIGHT_PLAIN = buildColorBlendLight(false);
    private static final String AGSL_COLOR_BLEND_DARK_DITHER = buildColorBlendDark(true);
    private static final String AGSL_COLOR_BLEND_DARK_PLAIN = buildColorBlendDark(false);

    /** {@code GlassShader.kt} 完整折射玻璃着色器（{@code MiuixGlassDither}）。 */
    private static final String AGSL_GLASS_DITHER = ""
            + "uniform shader child;\n"
            + "uniform float2 in_pad;\n"
            + "uniform float2 in_maxCoord;\n"
            + "uniform float4 in_alphaEdge;\n"
            + "uniform float4 in_iorRefl;\n"
            + "uniform float4 in_tint;\n"
            + "uniform float4 in_whiteMixBg;\n"
            + "uniform float4 in_darker;\n"
            + "uniform float2 in_lightAmt;\n"
            + "uniform float4 in_lumCurve;\n"
            + "uniform float4 in_satBri;\n"
            + "uniform float4 in_edgePow;\n"
            + "uniform float noise_coeff;\n"
            + "const float3 kCurveWeights = float3(0.2125, 0.7153, 0.0721);\n"
            + "const float3 kShadowTint = float3(0.07874, 0.02848, 0.09278);\n"
            + AGSL_GLASS_SILHOUETTE_SDF
            + AGSL_RIM_LIGHTING
            + AGSL_HASH_DITHER
            + "float4 tapLayer(float2 local) {\n"
            + "    return float4(child.eval(clamp(local + in_pad, float2(0.5), in_maxCoord)));\n"
            + "}\n"
            + "float4 sampleBackdrop(float2 local) {\n"
            + "    float4 col = tapLayer(local);\n"
            + "    if (col.a < 0.02) {\n"
            + "        col = tapLayer(clamp(local, float2(0.5), in_size - 0.5));\n"
            + "    }\n"
            + "    if (col.a > 0.004) {\n"
            + "        col = float4(col.rgb / col.a, 1.0);\n"
            + "    }\n"
            + "    float t = smoothstep(in_darker.x, in_darker.y, luma(col.rgb)) * in_darker.z;\n"
            + "    col.rgb = mix(col.rgb, kShadowTint, t);\n"
            + "    return col;\n"
            + "}\n"
            + "float4 sampleWide(float2 local) {\n"
            + "    float2 outer = in_edgePow.yz;\n"
            + "    if (outer.x <= 0.5 || outer.y <= 0.5) return sampleBackdrop(local);\n"
            + "    float2 origin = mix(local, in_size * 0.5, in_edgePow.w);\n"
            + "    float4 sum = float4(0.0);\n"
            + "    sum += tapLayer(origin + float2(0.141421, 0.000000) * outer);\n"
            + "    sum += tapLayer(origin + float2(-0.180618, 0.165461) * outer);\n"
            + "    sum += tapLayer(origin + float2(0.027646, -0.315017) * outer);\n"
            + "    sum += tapLayer(origin + float2(0.227657, 0.296938) * outer);\n"
            + "    sum += tapLayer(origin + float2(-0.417779, -0.073899) * outer);\n"
            + "    sum += tapLayer(origin + float2(0.395756, -0.251748) * outer);\n"
            + "    sum += tapLayer(origin + float2(-0.132373, 0.492420) * outer);\n"
            + "    sum += tapLayer(origin + float2(-0.252449, -0.486076) * outer);\n"
            + "    sum += tapLayer(origin + float2(0.547714, 0.200024) * outer);\n"
            + "    sum += tapLayer(origin + float2(-0.569805, 0.235207) * outer);\n"
            + "    sum += tapLayer(origin + float2(0.274684, -0.586983) * outer);\n"
            + "    sum += tapLayer(origin + float2(0.202984, 0.647146) * outer);\n"
            + "    sum += tapLayer(origin + float2(-0.611797, -0.354549) * outer);\n"
            + "    sum += tapLayer(origin + float2(0.717707, -0.157786) * outer);\n"
            + "    sum += tapLayer(origin + float2(-0.438006, 0.623018) * outer);\n"
            + "    sum += tapLayer(origin + float2(-0.101189, -0.780872) * outer);\n"
            + "    sum += tapLayer(origin + float2(0.621204, 0.523551) * outer);\n"
            + "    sum += tapLayer(origin + float2(-0.835946, 0.034569) * outer);\n"
            + "    sum += tapLayer(origin + float2(0.609758, -0.606791) * outer);\n"
            + "    sum += tapLayer(origin + float2(-0.040795, 0.882233) * outer);\n"
            + "    sum += tapLayer(origin + float2(-0.580187, -0.695258) * outer);\n"
            + "    sum += tapLayer(origin + float2(0.919080, 0.123661) * outer);\n"
            + "    sum += tapLayer(origin + float2(-0.778735, 0.541823) * outer);\n"
            + "    sum += tapLayer(origin + float2(0.212795, -0.945895) * outer);\n"
            + "    sum += tapLayer(origin + float2(0.492184, 0.858927) * outer);\n"
            + "    if (sum.a < 0.0001) return sampleBackdrop(local);\n"
            + "    float3 color = sum.rgb / sum.a;\n"
            + "    float t = smoothstep(in_darker.x, in_darker.y, luma(color)) * in_darker.z;\n"
            + "    return float4(mix(color, kShadowTint, t), 1.0);\n"
            + "}\n"
            + "float4 adjustColor(float4 color, float saturation, float brightness) {\n"
            + "    float l = dot(color.rgb, kCurveWeights);\n"
            + "    return float4(mix(float3(l), color.rgb, saturation) + float3(brightness * color.a), color.a);\n"
            + "}\n"
            + "float4 luminanceCurve(float4 color) {\n"
            + "    float a = max(color.a, 0.0001);\n"
            + "    float3 straight = color.rgb / a;\n"
            + "    float l = clamp(dot(straight, kCurveWeights), 0.0, 1.0);\n"
            + "    float adjusted = ((in_lumCurve.x * l + in_lumCurve.y) * l + in_lumCurve.z) * l + in_lumCurve.w;\n"
            + "    adjusted = clamp(adjusted, 0.0, 1.0);\n"
            + "    float scale = adjusted / max(l, 0.01) * smoothstep(0.0, 0.1, l);\n"
            + "    return float4(mix(straight, straight * scale, in_lightAmt.x) * a, color.a);\n"
            + "}\n"
            + "float4 processColor(float4 color) {\n"
            + "    color = luminanceCurve(color);\n"
            + "    color.rgb = adjustColor(color, in_satBri.x, in_satBri.y).rgb;\n"
            + "    return color;\n"
            + "}\n"
            + "float4 computeGlassTint(float2 local) {\n"
            + "    float4 wide = adjustColor(sampleWide(local), in_whiteMixBg.z, in_whiteMixBg.w);\n"
            + "    wide.rgb = mix(wide.rgb, float3(1.0), in_whiteMixBg.x);\n"
            + "    float lumin = clamp(luma(wide.rgb), 0.0, 1.0);\n"
            + "    float burn = pow(lumin, max(in_satBri.z, 0.5)) - 0.5;\n"
            + "    float colorRatio = 0.8 * mix(lumin, 1.0, (1.587 * burn * burn * burn) + 0.5);\n"
            + "    float3 ratio = mix(float3(1.0), wide.rgb, colorRatio);\n"
            + "    float mean = (ratio.r + ratio.g + ratio.b) * 0.33333333;\n"
            + "    ratio = mix(float3(mean), ratio, smoothstep(0.0, 0.4, distance(wide.rgb, float3(mean))));\n"
            + "    ratio = mix(ratio, in_tint.rgb, in_tint.a);\n"
            + "    return float4(ratio, in_whiteMixBg.y * colorRatio);\n"
            + "}\n"
            + "float3 addLight(float3 color, float3 lightColor, float strength) {\n"
            + "    float toWhite = smoothstep(0.2, 1.0, distance(float3(1.0), color));\n"
            + "    return color + lightColor * strength * mix(0.3, 1.0, toWhite);\n"
            + "}\n"
            + "float4 finishMaterial(float4 material, float2 local, float4 glassTint) {\n"
            + "    material = processColor(material);\n"
            + "    material.rgb *= glassTint.rgb;\n"
            + "    material.rgb = mix(material.rgb, glassTint.rgb, glassTint.a);\n"
            + "    float bottom = smoothstep(1.0, 0.0, 1.0 - local.y / max(in_size.y, 1.0));\n"
            + "    material.rgb += bottom * bottom * in_darker.w;\n"
            + "    material = pow(max(material, float4(0.0)), float4(in_iorRefl.w));\n"
            + "    material.rgb = mix(clamp(material.rgb, 0.0, 1.0), in_tint.rgb, in_satBri.w);\n"
            + "    return material;\n"
            + "}\n"
            + "float4 shadeMaterial(float2 local, float d, float2 gradient, float edge, float4 glassTint) {\n"
            + "    float depth = clamp(-d / edge, 0.0, 1.0);\n"
            + "    float shaped = edgeCurve(depth, in_edgePow.x);\n"
            + "    float nmlZ = edgeCurve(min(depth / kRimBandFraction, 1.0), 1.0);\n"
            + "    bool isFlat = shaped >= 1.0;\n"
            + "    float3 normal = isFlat\n"
            + "        ? float3(0.0, 0.0, 1.0)\n"
            + "        : normalize(float3(gradient * edgeCurveSlope(depth, in_edgePow.x), 1.0));\n"
            + "    float2 refractUv = local;\n"
            + "    if (!isFlat) {\n"
            + "        float3 bent = refract(float3(0.0, 0.0, -1.0), normal, 1.0 / max(in_iorRefl.x, 1.0));\n"
            + "        float thickness = in_alphaEdge.z;\n"
            + "        refractUv += bent.xy * mix((thickness - edge) * 2.0, thickness * 2.0, shaped);\n"
            + "    }\n"
            + "    float4 material = sampleBackdrop(refractUv);\n"
            + "    float rimZ = 1.0 - nmlZ;\n"
            + "    float4 mirrored = float4(0.0);\n"
            + "    if (rimZ > 0.000001) {\n"
            + "        float3 bounced = reflect(float3(0.0, 0.0, -1.0), normal);\n"
            + "        mirrored = sampleBackdrop(local + bounced.xy * (in_alphaEdge.w * (1.0 - shaped)));\n"
            + "        material = mix(material, mirrored, clamp(rimZ * in_iorRefl.y, 0.0, 1.0));\n"
            + "    }\n"
            + "    material.rgb = addLight(material.rgb, mirrored.rgb, (1.0 - shaped) * in_iorRefl.z);\n"
            + "    return finishMaterial(material, local, glassTint);\n"
            + "}\n"
            + "half4 main(float2 coord) {\n"
            + "    float2 local = coord - in_pad;\n"
            + "    float d = silhouetteSdf(local);\n"
            + "    if (d >= in_lightAmt.y) return half4(0.0);\n"
            + "    if ((1.0 - in_satBri.w) <= 0.000001) {\n"
            + "        float flatAlpha = in_alphaEdge.x;\n"
            + "        return half4(half3(in_tint.rgb * flatAlpha), half(flatAlpha));\n"
            + "    }\n"
            + "    float edge = max(in_alphaEdge.y, 1.0);\n"
            + "    float4 glassTint = computeGlassTint(local);\n"
            + "    float4 material;\n"
            + "    if (-d < edge) {\n"
            + "        float2 gradient = sdfGradient(local);\n"
            + "        if (length(gradient) > 0.5) {\n"
            + "            material = shadeMaterial(local - gradient * 0.375, d - 0.375, gradient, edge, glassTint) * 0.25;\n"
            + "            material += shadeMaterial(local, d, gradient, edge, glassTint) * 0.5;\n"
            + "            material += shadeMaterial(local + gradient * 0.375, d + 0.375, gradient, edge, glassTint) * 0.25;\n"
            + "        } else {\n"
            + "            material = shadeMaterial(local, d, gradient, edge, glassTint);\n"
            + "        }\n"
            + "    } else {\n"
            + "        material = finishMaterial(sampleBackdrop(local), local, glassTint);\n"
            + "    }\n"
            + "    float alpha = material.a * in_alphaEdge.x;\n"
            + "    half4 outColor = half4(half3(material.rgb * alpha), half(alpha));\n"
            + "    outColor = applyHashDither(outColor, coord, noise_coeff);\n"
            + "    return outColor;\n"
            + "}\n";

    /** {@code EdgeStrokeShader.kt} 边缘法线与 Vertical 双定向高光共享源码。 */
    private static final String AGSL_EDGE_NORMAL_AND_LIGHTS = ""
            + "float3 rimNormal(float2 coord, float2 half2d, float sdf, float radius, float inner) {\n"
            + "    float2 offset = coord - in_halfViewFloor;\n"
            + "    float2 folded = abs(offset);\n"
            + "    float depth = smoothstep(-inner, 0.0, sdf);\n"
            + "    float3 point = float3(folded, -sqrt(max(inner * inner - depth * depth, 0.0)));\n"
            + "    float bevel = max(radius, inner);\n"
            + "    float2 reference = half2d - bevel;\n"
            + "    reference.x = min(reference.x, folded.x);\n"
            + "    reference.y = min(reference.y, folded.y);\n"
            + "    float2 toPoint = point.xy - reference;\n"
            + "    float len = length(toPoint);\n"
            + "    reference += ((len > 0.0001) ? toPoint / len : float2(0.0, 1.0)) * (bevel - inner);\n"
            + "    if (folded.x < reference.x || folded.y < reference.y) return float3(0.0, 0.0, -1.0);\n"
            + "    float3 normal = normalize(point - float3(reference, 0.0));\n"
            + "    normal.xy *= sign(offset);\n"
            + "    return normal;\n"
            + "}\n"
            + "float3 alignRimNormal(float2 p, float3 normal) {\n"
            + "    if (normal.x == 0.0 && normal.y == 0.0) return normal;\n"
            + "    float2 dx = float2(0.25, 0.0);\n"
            + "    float2 dy = float2(0.0, 0.25);\n"
            + "    float2 gradient = float2(silhouetteSdf(p + dx) - silhouetteSdf(p - dx), silhouetteSdf(p + dy) - silhouetteSdf(p - dy));\n"
            + "    float magnitude = length(gradient);\n"
            + "    if (magnitude < 0.000001) return normal;\n"
            + "    return float3(gradient * (length(normal.xy) / magnitude), normal.z);\n"
            + "}\n"
            + "float3 edgeStrokeLights(float3 normal) {\n"
            + "    float3 rgb = float3(0.0);\n"
            + "    float lit1 = clamp(dot(normal, in_light1.xyz) * (-normal.y), 0.0, 1.0);\n"
            + "    rgb += in_light1Color.rgb * (lit1 * lit1 * in_light1.w);\n"
            + "    float lit2 = clamp(dot(normal, in_light2.xyz) * normal.y, 0.0, 1.0);\n"
            + "    rgb += in_light2Color.rgb * (lit2 * lit2 * in_light2.w);\n"
            + "    return rgb;\n"
            + "}\n";

    /** {@code MiuixEdgeStrokeVertical}（对应 {@code EdgeStrokeShader.kt}）。 */
    private static final String AGSL_EDGE_STROKE_VERTICAL = ""
            + AGSL_GLASS_SILHOUETTE_SDF
            + "uniform float2 in_halfViewFloor;\n"
            + "uniform float2 in_strokeBand;\n"
            + "uniform float4 in_strokeColor;\n"
            + "uniform float in_strokeAlpha;\n"
            + "uniform float4 in_light1;\n"
            + "uniform float4 in_light1Color;\n"
            + "uniform float4 in_light2;\n"
            + "uniform float4 in_light2Color;\n"
            + AGSL_EDGE_NORMAL_AND_LIGHTS
            + "half4 main(float2 coord) {\n"
            + "    float2 half2d = in_size * 0.5;\n"
            + "    float2 folded = abs(coord - half2d);\n"
            + "    float radius = pickRadius(coord, half2d);\n"
            + "    float inner = max(in_strokeBand.y, 0.5);\n"
            + "    float bevel = max(radius, inner);\n"
            + "    if (folded.x < half2d.x - bevel && folded.y < half2d.y - bevel) return half4(0.0);\n"
            + "    float sdf = silhouetteSdf(coord);\n"
            + "    float width = max(in_strokeBand.x, 0.75);\n"
            + "    float band = smoothstep(-width, -width + 1.0, sdf);\n"
            + "    float3 rgb = in_strokeColor.rgb * (in_strokeColor.a * band * band);\n"
            + "    float3 normal = rimNormal(coord, half2d, sdf, radius, inner);\n"
            + "    if (in_smoothing > 0.0) normal = alignRimNormal(coord, normal);\n"
            + "    rgb += edgeStrokeLights(normal);\n"
            + "    float coverage = clamp(0.5 - sdf, 0.0, 1.0);\n"
            + "    float3 light = rgb * (in_strokeAlpha * coverage);\n"
            + "    return half4(half3(light), half(clamp(max(max(light.r, light.g), light.b), 0.0, 1.0)));\n"
            + "}\n";

    /** {@code MiuixGlassEdgeVertical}（对应 {@code GlassShaderCore.kt} 融合边缘光 + 折射 Rim）。 */
    private static final String AGSL_GLASS_EDGE_VERTICAL = ""
            + AGSL_GLASS_SILHOUETTE_SDF
            + AGSL_RIM_LIGHTING
            + "uniform float2 in_halfViewFloor;\n"
            + "uniform float2 in_strokeBand;\n"
            + "uniform float4 in_strokeColor;\n"
            + "uniform float in_strokeAlpha;\n"
            + "uniform float4 in_light1;\n"
            + "uniform float4 in_light1Color;\n"
            + "uniform float4 in_light2;\n"
            + "uniform float4 in_light2Color;\n"
            + "uniform float4 in_rimEdge;\n"
            + "uniform float4 in_lightDir;\n"
            + "uniform float4 in_lightAmt;\n"
            + "uniform float4 in_surface;\n"
            + AGSL_EDGE_NORMAL_AND_LIGHTS
            + "half4 main(float2 coord) {\n"
            + "    float2 half2d = in_size * 0.5;\n"
            + "    float2 folded = abs(coord - half2d);\n"
            + "    float radius = pickRadius(coord, half2d);\n"
            + "    float inner = max(in_strokeBand.y, 0.5);\n"
            + "    float bevel = max(radius, inner);\n"
            + "    float edge = max(in_rimEdge.x * kRimBandFraction, 1.0);\n"
            + "    float rimMargin = edge * 0.85;\n"
            + "    bool strokeInterior = folded.x < half2d.x - bevel && folded.y < half2d.y - bevel;\n"
            + "    float2 edgeDist = half2d - folded;\n"
            + "    float safeRim = max(radius * 2.0, rimMargin);\n"
            + "    if (strokeInterior && edgeDist.x >= safeRim && edgeDist.y >= safeRim) return half4(0.0);\n"
            + "    float d = silhouetteSdf(coord);\n"
            + "    bool rimInterior = d > 0.5 || -d >= rimMargin;\n"
            + "    if (strokeInterior && rimInterior) return half4(0.0);\n"
            + "    float cov = clamp(0.5 - d, 0.0, 1.0);\n"
            + "    float3 rgb = float3(0.0);\n"
            + "    float alpha = 0.0;\n"
            + "    if (!strokeInterior) {\n"
            + "        float width = max(in_strokeBand.x, 0.75);\n"
            + "        float band = smoothstep(-width, -width + 1.0, d);\n"
            + "        float3 base = in_strokeColor.rgb * (in_strokeColor.a * band * band);\n"
            + "        float3 normal = rimNormal(coord, half2d, d, radius, inner);\n"
            + "        if (in_smoothing > 0.0) normal = alignRimNormal(coord, normal);\n"
            + "        float3 light = (base + edgeStrokeLights(normal)) * (in_strokeAlpha * cov);\n"
            + "        rgb += light;\n"
            + "        alpha += clamp(max(max(light.r, light.g), light.b), 0.0, 1.0);\n"
            + "    }\n"
            + "    if (!rimInterior) {\n"
            + "        float2 gradient = sdfGradient(coord);\n"
            + "        if (length(gradient) >= 0.5) {\n"
            + "            float depth = clamp(-d / edge, 0.0, 1.0);\n"
            + "            float slope = min(edgeCurveSlope(depth, in_rimEdge.y), kMaxBevelSlope);\n"
            + "            float3 normal = normalize(float3(gradient * slope, 1.0));\n"
            + "            float lighten = rimLighten(normal, in_lightDir, in_lightAmt.xy, in_surface.rgb);\n"
            + "            float3 added = max(liftToward(in_surface.rgb, lighten) - in_surface.rgb, float3(0.0));\n"
            + "            float3 light = added * (in_rimEdge.z * cov);\n"
            + "            rgb += light;\n"
            + "            alpha += clamp(max(max(light.r, light.g), light.b), 0.0, 1.0);\n"
            + "        }\n"
            + "    }\n"
            + "    return half4(half3(rgb), half(clamp(alpha, 0.0, 1.0)));\n"
            + "}\n";

    // ------------------------------------------------------------------
    // 实时背景采样与 Miuix 光学玻璃镜片控制器
    // ------------------------------------------------------------------

    /**
     * 实时背景采样与 Miuix 玻璃渲染控制器：
     * 绑定到悬浮组件（悬浮底栏、悬浮顶栏岛、资讯顶部悬浮胶囊），捕获同级滚动内容 {@code source}，
     * 通过滚动监听按需重绘（静止零耗电）。
     */
    public static final class BackdropLens {
        private final View host;
        private final Theme theme;
        private final Preset preset;
        private View source;
        private float radiusPx;
        private final float blurPx;
        private Drawable fallback;

        private Api33MiuixGlass api33;
        private Api31Blur api31;
        private final int[] hostLoc = new int[2];
        private final int[] srcLoc = new int[2];
        private boolean capturing;
        private boolean listenerAttached;
        private final ViewTreeObserver.OnScrollChangedListener scrollListener;

        public BackdropLens(View host, Theme theme, float radiusDp) {
            this(host, theme, radiusDp, Preset.PURE_THIN);
        }

        public BackdropLens(View host, Theme theme, float radiusDp, Preset preset) {
            this.host = host;
            this.theme = theme;
            this.preset = preset != null ? preset : Preset.PURE_THIN;
            this.radiusPx = Ui.dpF(host.getContext(), radiusDp);
            float blurDp;
            switch (this.preset) {
                case ACTION_BAR:
                    // ActionBarMask + PuredThinGlass：24dp 兼顾 120fps 实时滚动流畅度与醇厚柔光感
                    blurDp = 24f;
                    break;
                case REFRACTIVE:
                    // CommonMediumRegular style.blur.small / SourceDensity = 36 / 3 = 12dp
                    blurDp = 12f;
                    break;
                case SMALL_PILL:
                case PURE_THIN:
                default:
                    // GlassMaterials.PuredThinGlassLight/Dark = 20dp
                    blurDp = 20f;
                    break;
            }
            this.blurPx = Ui.dpF(host.getContext(), blurDp);
            this.fallback = makeFallbackDrawable(host.getContext(), theme, radiusDp);
            this.scrollListener = () -> {
                if (this.host.isAttachedToWindow() && this.host.getVisibility() == View.VISIBLE) {
                    this.host.invalidate();
                }
            };
        }

        private static Drawable makeFallbackDrawable(Context ctx, Theme theme, float radiusDp) {
            int fill = theme.dark ? 0xE6242424 : 0xEBFFFFFF;
            int stroke = theme.dark ? Theme.alpha(Color.WHITE, 0.10f) : Theme.alpha(Color.BLACK, 0.06f);
            return new MiuixSquircle.SquircleDrawable(ctx, fill, radiusDp, stroke, 0.65f, false);
        }

        public void setRadiusDp(float radiusDp) {
            float next = Ui.dpF(host.getContext(), radiusDp);
            if (Math.abs(next - radiusPx) < 0.5f) return;
            radiusPx = next;
            fallback = makeFallbackDrawable(host.getContext(), theme, radiusDp);
            host.invalidate();
        }

        /** 保留触控接口以便平滑过渡（Miuix 触控反馈由指示胶囊压感与微缩放承担）。 */
        public void setTouchLight(float x, float y, float intensity) {
            // Miuix 悬浮栏通过 GlassNavigationIndicator 的按压不透明度变化提供反馈，不在玻璃本体叠加光斑。
        }

        public void setSource(View source) {
            if (this.source == source) return;
            detachListener();
            this.source = source;
            if (host.isAttachedToWindow()) attachListener();
            host.invalidate();
        }

        public void onAttachedToWindow() {
            attachListener();
        }

        public void onDetachedFromWindow() {
            detachListener();
        }

        private void attachListener() {
            if (listenerAttached || source == null) return;
            ViewTreeObserver vto = source.getViewTreeObserver();
            if (vto != null && vto.isAlive()) {
                vto.addOnScrollChangedListener(scrollListener);
                listenerAttached = true;
            }
        }

        private void detachListener() {
            if (!listenerAttached || source == null) return;
            try {
                ViewTreeObserver vto = source.getViewTreeObserver();
                if (vto != null && vto.isAlive()) {
                    vto.removeOnScrollChangedListener(scrollListener);
                }
            } catch (Throwable ignored) {
            }
            listenerAttached = false;
        }

        /** 在 host.onDraw(canvas) 最开始调用。 */
        public void draw(Canvas canvas) {
            int w = host.getWidth();
            int h = host.getHeight();
            if (w <= 0 || h <= 0) return;

            if (source == null || capturing || !canvas.isHardwareAccelerated()
                    || Build.VERSION.SDK_INT < 31 || !source.isLaidOut()
                    || source.getWidth() <= 0 || source.getHeight() <= 0) {
                drawFallback(canvas, w, h);
                return;
            }

            host.getLocationInWindow(hostLoc);
            source.getLocationInWindow(srcLoc);
            float dx = hostLoc[0] - srcLoc[0];
            float dy = hostLoc[1] - srcLoc[1];

            capturing = true;
            try {
                if (Build.VERSION.SDK_INT >= 33 && !agslBroken) {
                    if (api33 == null) {
                        api33 = new Api33MiuixGlass(host.getContext(), theme, preset, blurPx);
                    }
                    if (api33.draw(canvas, source, dx, dy, w, h, radiusPx)) {
                        return;
                    }
                }
                if (api31 == null) api31 = new Api31Blur(theme, blurPx);
                if (api31.draw(canvas, source, fallback, dx, dy, w, h, radiusPx)) {
                    return;
                }
            } catch (Throwable ignored) {
            } finally {
                capturing = false;
            }
            drawFallback(canvas, w, h);
        }

        private void drawFallback(Canvas canvas, int w, int h) {
            fallback.setBounds(0, 0, w, h);
            fallback.draw(canvas);
        }
    }

    /**
     * API 33+ Miuix 完整 GPU 光学管线（仅在 API 33+ 首次加载，避免旧版 ART 校验引用 RuntimeShader）。
     */
    private static final class Api33MiuixGlass {
        private final Context context;
        private final Theme theme;
        private final Preset preset;
        private final float blurPx;
        private final int padPx;
        private final boolean useShading;
        private final boolean hasUnderlay;
        private final boolean smallStroke;

        private RenderNode node;
        private RuntimeShader blendShader;
        private RuntimeShader glassShader;
        private RuntimeShader edgeShader;
        private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clipPath = new Path();
        private int lastW = -1;
        private int lastH = -1;
        private float lastRadius = -1f;

        Api33MiuixGlass(Context context, Theme theme, Preset preset, float blurPx) {
            this.context = context;
            this.theme = theme;
            this.preset = preset;
            this.blurPx = blurPx;
            // 外扩采样余量：让模糊核与广域采样能读取到组件边界之外的真实内容，杜绝边缘发黑
            this.padPx = Math.max(8, Math.min(Math.round(blurPx * 1.4f), Ui.dp(context, 42)));
            this.useShading = (preset == Preset.REFRACTIVE);
            this.hasUnderlay = (preset == Preset.ACTION_BAR);
            this.smallStroke = (preset == Preset.SMALL_PILL);
            this.edgePaint.setBlendMode(BlendMode.PLUS);
        }

        boolean draw(Canvas canvas, View source, float dx, float dy, int w, int h, float radiusPx) {
            try {
                if (node == null) node = new RenderNode("MiuixGlassNode");
                if (blendShader == null) {
                    String src = theme.dark
                            ? (useShading ? AGSL_COLOR_BLEND_DARK_PLAIN : AGSL_COLOR_BLEND_DARK_DITHER)
                            : (useShading ? AGSL_COLOR_BLEND_LIGHT_PLAIN : AGSL_COLOR_BLEND_LIGHT_DITHER);
                    blendShader = new RuntimeShader(src);
                    bindPuredThinColorBlend(blendShader, theme.dark, hasUnderlay, !useShading);
                }
                if (useShading && glassShader == null) {
                    glassShader = new RuntimeShader(AGSL_GLASS_DITHER);
                }
                if (edgeShader == null) {
                    edgeShader = new RuntimeShader(useShading ? AGSL_GLASS_EDGE_VERTICAL : AGSL_EDGE_STROKE_VERTICAL);
                }

                int recW = w + padPx * 2;
                int recH = h + padPx * 2;
                boolean geomChanged = (w != lastW || h != lastH || Math.abs(radiusPx - lastRadius) > 0.5f);
                if (geomChanged) {
                    lastW = w;
                    lastH = h;
                    lastRadius = radiusPx;

                    float r = Math.min(radiusPx, Math.min(w, h) * 0.5f);
                    MiuixSquircle.buildPath(clipPath, w, h, r);
                    node.setPosition(0, 0, recW, recH);

                    RenderEffect blurEffect = RenderEffect.createBlurEffect(
                            blurPx, blurPx, Shader.TileMode.CLAMP);
                    RenderEffect blendEffect = RenderEffect.createRuntimeShaderEffect(blendShader, "child");
                    RenderEffect chain = RenderEffect.createChainEffect(blendEffect, blurEffect);

                    float density = context.getResources().getDisplayMetrics().density;
                    if (useShading) {
                        bindGlassRefractionUniforms(glassShader, theme.dark, density, w, h, r, padPx, recW, recH);
                        RenderEffect glassEffect = RenderEffect.createRuntimeShaderEffect(glassShader, "child");
                        chain = RenderEffect.createChainEffect(glassEffect, chain);
                    }
                    node.setRenderEffect(chain);

                    bindSilhouetteUniforms(edgeShader, w, h, r, r, r, r, MiuixSquircle.DEFAULT_EXTENSION);
                    bindEdgeStrokeUniforms(edgeShader, theme.dark, smallStroke, density, w, h, 1f);
                    if (useShading) {
                        bindGlassRimUniforms(edgeShader, theme.dark, density, 1f);
                    }
                    edgePaint.setShader(edgeShader);
                }

                Canvas rec = node.beginRecording(recW, recH);
                try {
                    // 先铺满 Miuix 页面底色，确保越界 pad 区域绝不露出透明黑
                    rec.drawColor(theme.surface);
                    rec.translate(padPx - dx, padPx - dy);
                    source.draw(rec);
                } finally {
                    node.endRecording();
                }

                canvas.save();
                canvas.clipPath(clipPath);
                canvas.translate(-padPx, -padPx);
                canvas.drawRenderNode(node);
                canvas.restore();

                // Stage 4: Miuix 双定向半球边缘高光（BlendMode.PLUS）
                canvas.drawRect(0f, 0f, w, h, edgePaint);
                return true;
            } catch (Throwable t) {
                agslBroken = true;
                blendShader = null;
                glassShader = null;
                edgeShader = null;
                return false;
            }
        }
    }

    /**
     * API 33+ 静态 Miuix 超椭圆卡片/弹窗/抽屉背景：精确 G2 超椭圆填充 + Miuix 边缘光高光。
     */
    private static final class MiuixGlassChromeDrawable extends Drawable {
        private final Context context;
        private final Theme theme;
        private final float radiusPx;
        private final boolean topOnly;
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fallbackStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path fillPath = new Path();
        private final Path strokePath = new Path();
        private Api33EdgeOverlay edgeOverlay;
        private int cachedW = -1;
        private int cachedH = -1;

        MiuixGlassChromeDrawable(Context context, Theme theme, int fillColor,
                                 float radiusDp, boolean topOnly) {
            this.context = context;
            this.theme = theme;
            this.radiusPx = Ui.dpF(context, radiusDp);
            this.topOnly = topOnly;
            this.fillPaint.setStyle(Paint.Style.FILL);
            this.fillPaint.setColor(fillColor);
            this.fallbackStroke.setStyle(Paint.Style.STROKE);
            this.fallbackStroke.setStrokeWidth(Math.max(1f, Ui.dpF(context, 0.7f)));
            this.fallbackStroke.setColor(Theme.alpha(Color.WHITE, theme.dark ? 0.10f : 0.65f));
        }

        private void ensureGeometry(int w, int h) {
            if (w <= 0 || h <= 0 || (w == cachedW && h == cachedH)) return;
            cachedW = w;
            cachedH = h;
            float r = Math.min(radiusPx, Math.min(w, h) * 0.5f);
            float br = topOnly ? 0f : r;
            MiuixSquircle.buildPath(fillPath, w, h, r, r, br, br, MiuixSquircle.DEFAULT_EXTENSION);
            float half = fallbackStroke.getStrokeWidth() * 0.5f;
            float sw = Math.max(1f, w - fallbackStroke.getStrokeWidth());
            float sh = topOnly ? (h + fallbackStroke.getStrokeWidth()) : Math.max(1f, h - fallbackStroke.getStrokeWidth());
            float sr = Math.max(0f, r - half);
            MiuixSquircle.buildPath(strokePath, sw, sh, sr, sr, topOnly ? 0f : sr, topOnly ? 0f : sr,
                    MiuixSquircle.DEFAULT_EXTENSION);
            strokePath.offset(half, half);
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            int w = b.width();
            int h = b.height();
            if (w <= 0 || h <= 0) return;
            ensureGeometry(w, h);
            float r = Math.min(radiusPx, Math.min(w, h) * 0.5f);
            float br = topOnly ? 0f : r;
            canvas.save();
            canvas.translate(b.left, b.top);
            canvas.drawPath(fillPath, fillPaint);
            if (Build.VERSION.SDK_INT >= 33 && !agslBroken && canvas.isHardwareAccelerated()) {
                if (edgeOverlay == null) edgeOverlay = new Api33EdgeOverlay(context, theme);
                if (!edgeOverlay.draw(canvas, w, h, r, r, br, br)) {
                    canvas.drawPath(strokePath, fallbackStroke);
                }
            } else {
                canvas.drawPath(strokePath, fallbackStroke);
            }
            canvas.restore();
        }

        @Override
        public void getOutline(Outline outline) {
            Rect b = getBounds();
            int w = b.width();
            int h = b.height();
            if (w <= 0 || h <= 0) {
                outline.setEmpty();
                return;
            }
            float r = Math.min(radiusPx, Math.min(w, h) * 0.5f);
            if (topOnly) {
                outline.setRoundRect(b.left, b.top, b.right, b.bottom + Math.round(r), r);
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                ensureGeometry(w, h);
                if (b.left == 0 && b.top == 0) {
                    outline.setPath(fillPath);
                } else {
                    Path shifted = new Path(fillPath);
                    shifted.offset(b.left, b.top);
                    outline.setPath(shifted);
                }
            } else {
                outline.setRoundRect(b, r);
            }
            outline.setAlpha(1f);
        }

        @Override
        public void setAlpha(int alpha) {
            fillPaint.setAlpha(alpha);
            fallbackStroke.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            fillPaint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** API 33+ 独立 Miuix 边缘高光绘制器（用于 Dialog / Sheet）。 */
    private static final class Api33EdgeOverlay {
        private final Context context;
        private final Theme theme;
        private RuntimeShader shader;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int lastW = -1;
        private int lastH = -1;
        private float lastTl = -1f;
        private float lastBr = -1f;

        Api33EdgeOverlay(Context context, Theme theme) {
            this.context = context;
            this.theme = theme;
            this.paint.setBlendMode(BlendMode.PLUS);
        }

        boolean draw(Canvas canvas, int w, int h, float tl, float tr, float br, float bl) {
            try {
                if (shader == null) shader = new RuntimeShader(AGSL_EDGE_STROKE_VERTICAL);
                if (w != lastW || h != lastH || Math.abs(tl - lastTl) > 0.5f || Math.abs(br - lastBr) > 0.5f) {
                    lastW = w;
                    lastH = h;
                    lastTl = tl;
                    lastBr = br;
                    float density = context.getResources().getDisplayMetrics().density;
                    bindSilhouetteUniforms(shader, w, h, tl, tr, br, bl, MiuixSquircle.DEFAULT_EXTENSION);
                    bindEdgeStrokeUniforms(shader, theme.dark, false, density, w, h, theme.dark ? 0.85f : 0.70f);
                    paint.setShader(shader);
                }
                canvas.drawRect(0f, 0f, w, h, paint);
                return true;
            } catch (Throwable t) {
                agslBroken = true;
                shader = null;
                return false;
            }
        }
    }

    /** API 31/32 实时 GPU 高斯模糊 + Miuix 超椭圆裁剪降级路径。 */
    private static final class Api31Blur {
        private final Theme theme;
        private final float blurPx;
        private RenderNode node;
        private final Path clipPath = new Path();
        private int lastW = -1;
        private int lastH = -1;
        private float lastRadius = -1f;

        Api31Blur(Theme theme, float blurPx) {
            this.theme = theme;
            this.blurPx = blurPx;
        }

        boolean draw(Canvas canvas, View source, Drawable overlay,
                     float dx, float dy, int w, int h, float radiusPx) {
            try {
                if (node == null) node = new RenderNode("MiuixBlur31");
                if (w != lastW || h != lastH || Math.abs(radiusPx - lastRadius) > 0.5f) {
                    lastW = w;
                    lastH = h;
                    lastRadius = radiusPx;
                    float r = Math.min(radiusPx, Math.min(w, h) * 0.5f);
                    MiuixSquircle.buildPath(clipPath, w, h, r);
                    node.setPosition(0, 0, w, h);
                    node.setRenderEffect(RenderEffect.createBlurEffect(
                            blurPx, blurPx, Shader.TileMode.CLAMP));
                }
                Canvas rec = node.beginRecording(w, h);
                try {
                    rec.drawColor(theme.surface);
                    rec.translate(-dx, -dy);
                    source.draw(rec);
                } finally {
                    node.endRecording();
                }
                canvas.save();
                canvas.clipPath(clipPath);
                canvas.drawRenderNode(node);
                canvas.restore();
                overlay.setBounds(0, 0, w, h);
                overlay.draw(canvas);
                return true;
            } catch (Throwable ignored) {
                return false;
            }
        }
    }

    // ------------------------------------------------------------------
    // API 33+ Uniform 绑定辅助方法（与 Miuix Kotlin 源码 1:1 一致）
    // ------------------------------------------------------------------

    /** 绑定 {@code GlassMaterials.PuredThinGlassLight/Dark} 色彩混合参数。 */
    private static void bindPuredThinColorBlend(RuntimeShader shader, boolean dark,
                                                boolean hasUnderlay, boolean dither) {
        if (dark) {
            // PuredThinGlassDark:
            //   first  = 0x1A000000 (PlusDarker)
            //   second = 0x66565656 (Luminosity)
            //   third  = 0x993F3F3F (Overlay, id = 5.0)
            shader.setFloatUniform("in_blend0", 0f, 0f, 0f, 0x1A / 255f);
            float c1 = 0x56 / 255f;
            shader.setFloatUniform("in_blend1", c1, c1, c1, 0x66 / 255f);
            float c2 = 0x3F / 255f;
            shader.setFloatUniform("in_blend2", c2, c2, c2, 0x99 / 255f);
            shader.setFloatUniform("in_hasUnderlay", hasUnderlay ? 1f : 0f);
            shader.setFloatUniform("in_finishMode", 5f);
        } else {
            // PuredThinGlassLight:
            //   first  = 0x05000000 (PlusDarker)
            //   second = 0x99FFFFFF (SoftLight)
            //   third  = 0x66FFFFFF (HardLight)
            shader.setFloatUniform("in_blend0", 0f, 0f, 0f, 0x05 / 255f);
            shader.setFloatUniform("in_blend1", 1f, 1f, 1f, 0x99 / 255f);
            shader.setFloatUniform("in_blend2", 1f, 1f, 1f, 0x66 / 255f);
            shader.setFloatUniform("in_hasUnderlay", hasUnderlay ? 1f : 0f);
        }
        if (dither) {
            shader.setFloatUniform("noise_coeff", NOISE_COEFFICIENT);
        }
    }

    /** 绑定 {@code MaterialAgsl.GlassSilhouetteSdf} 超椭圆轮廓 Uniforms。 */
    private static void bindSilhouetteUniforms(RuntimeShader shader, float width, float height,
                                               float tl, float tr, float br, float bl,
                                               float extension) {
        float[] norm = new float[4];
        MiuixSquircle.normalizeRadii(width, height, tl, tr, br, bl, norm);
        shader.setFloatUniform("in_size", width, height);
        shader.setFloatUniform("in_radii", norm[0], norm[1], norm[2], norm[3]);
        if (extension <= 1f || !MiuixSquircle.hasExtendedCorners(width, height, norm[0], norm[1], norm[2], norm[3])) {
            shader.setFloatUniform("in_smoothing", 0f);
            shader.setFloatUniform("in_topLeft", 0f, 0f, 0f, 0f);
            shader.setFloatUniform("in_topRight", 0f, 0f, 0f, 0f);
            shader.setFloatUniform("in_bottomRight", 0f, 0f, 0f, 0f);
            shader.setFloatUniform("in_bottomLeft", 0f, 0f, 0f, 0f);
        } else {
            shader.setFloatUniform("in_smoothing", 1f);
            float halfW = width * 0.5f;
            float halfH = height * 0.5f;
            float smoothing = MiuixSquircle.smoothingForExtension(extension);
            float[] c = new float[4];
            MiuixSquircle.computeCorner(halfW, halfH, norm[0], extension, smoothing, c);
            shader.setFloatUniform("in_topLeft", c[0], c[1], c[2], c[3]);
            MiuixSquircle.computeCorner(halfW, halfH, norm[1], extension, smoothing, c);
            shader.setFloatUniform("in_topRight", c[0], c[1], c[2], c[3]);
            MiuixSquircle.computeCorner(halfW, halfH, norm[2], extension, smoothing, c);
            shader.setFloatUniform("in_bottomRight", c[0], c[1], c[2], c[3]);
            MiuixSquircle.computeCorner(halfW, halfH, norm[3], extension, smoothing, c);
            shader.setFloatUniform("in_bottomLeft", c[0], c[1], c[2], c[3]);
        }
    }

    /** 绑定 {@code GlassEdgeStrokes.MiddleLight/MiddleDark/SmallLight/SmallDark} 边缘高光参数。 */
    private static void bindEdgeStrokeUniforms(RuntimeShader shader, boolean dark, boolean small,
                                               float density, float widthPx, float heightPx, float alpha) {
        float maxRadius = Math.min(widthPx * 0.5f, heightPx * 0.5f);
        shader.setFloatUniform("in_halfViewFloor",
                (float) Math.floor(widthPx * 0.5f), (float) Math.floor(heightPx * 0.5f));
        float bandPx = 0.8f * density;
        float bevelPx = 1.2f * density;
        shader.setFloatUniform("in_strokeBand",
                Math.min(bandPx + 0.5f, maxRadius), bevelPx + 0.5f);
        float baseStrokeAlpha = small ? 0.05f : 0.10f;
        shader.setFloatUniform("in_strokeColor", 1f, 1f, 1f, baseStrokeAlpha);
        shader.setFloatUniform("in_strokeAlpha", alpha);

        if (small) {
            // SmallLight / SmallDark
            bindEdgeLight(shader, "in_light1", "in_light1Color", 0.2f, 0.5f, 0f, 0.60f);
            bindEdgeLight(shader, "in_light2", "in_light2Color",
                    0.5f, 0.95f, dark ? -0.36f : -0.5f, dark ? 0.25f : 0.35f);
        } else {
            // MiddleLight / MiddleDark
            bindEdgeLight(shader, "in_light1", "in_light1Color", 0.2f, 0.5f, 0f, dark ? 0.40f : 0.50f);
            bindEdgeLight(shader, "in_light2", "in_light2Color", 0.7f, 0.8f, 0f, dark ? 0.20f : 0.30f);
        }
    }

    private static void bindEdgeLight(RuntimeShader shader, String dirName, String colorName,
                                      float lx, float ly, float lz, float intensity) {
        float dx = lx - LIGHT_REF_X;
        float dy = ly - LIGHT_REF_Y;
        float dz = lz;
        float len = Math.max((float) Math.sqrt(dx * dx + dy * dy + dz * dz), 1e-6f);
        shader.setFloatUniform(dirName, dx / len, dy / len, dz / len, intensity);
        shader.setFloatUniform(colorName, 1f, 1f, 1f, 0f);
    }

    /** 绑定 {@code GlassStyles.CommonMediumRegularLowLight/Dark} 完整折射玻璃 Uniforms。 */
    private static void bindGlassRefractionUniforms(RuntimeShader shader, boolean dark,
                                                    float density, float w, float h, float r,
                                                    int padPx, int recW, int recH) {
        bindSilhouetteUniforms(shader, w, h, r, r, r, r, MiuixSquircle.DEFAULT_EXTENSION);
        float sourceScale = density / SOURCE_DENSITY;
        float edgeFullPx = Math.max(60f * sourceScale, 1f);
        float wideReach = 500f * sourceScale;
        float wideRadiusX = Math.min(wideReach, recW * 0.5f);
        float wideRadiusY = Math.min(wideReach, recH * 0.5f);
        float wideCollapse = Math.max(0f, Math.min(1f,
                wideReach / Math.max(Math.max(w, h) * 0.5f, 1f)));

        shader.setFloatUniform("in_pad", (float) padPx, (float) padPx);
        shader.setFloatUniform("in_maxCoord", recW - 0.5f, recH - 0.5f);
        shader.setFloatUniform("in_alphaEdge",
                1.0f, edgeFullPx, 80f * sourceScale, 600f * sourceScale);
        shader.setFloatUniform("in_iorRefl",
                3.0f, 0.8f, 1.0f, dark ? 1.5f : 1.0f);
        if (dark) {
            shader.setFloatUniform("in_tint", 0.06f, 0.06f, 0.06f, 0.4f);
            shader.setFloatUniform("in_whiteMixBg", 0.0f, 0.8f, 0.0f, 0.0f);
            shader.setFloatUniform("in_satBri", 3.0f, 0.2f, 0.0f, 0.0f);
        } else {
            shader.setFloatUniform("in_tint", 0.9f, 0.9f, 0.9f, 1.0f);
            shader.setFloatUniform("in_whiteMixBg", 0.0f, 1.0f, 0.0f, 0.0f);
            shader.setFloatUniform("in_satBri", 2.0f, 0.2f, 0.0f, 0.0f);
        }
        shader.setFloatUniform("in_darker", 0.6f, 0.8f, 0.0f, 0.04f);
        shader.setFloatUniform("in_lightAmt", 0.2f, OVERSPILL_DP * density);
        shader.setFloatUniform("in_lumCurve", 0.5f, 1.0f, 0.0f, 1.0f);
        shader.setFloatUniform("in_edgePow", 4.0f, wideRadiusX, wideRadiusY, wideCollapse);
        shader.setFloatUniform("noise_coeff", NOISE_COEFFICIENT);
    }

    /** 绑定 {@code GlassShaderCore} 融合边缘光 Rim 部分 Uniforms（{@code CommonMediumRegular}）。 */
    private static void bindGlassRimUniforms(RuntimeShader shader, boolean dark,
                                             float density, float alpha) {
        float edgePx = Math.max(60f * (density / SOURCE_DENSITY), 1f);
        shader.setFloatUniform("in_rimEdge", edgePx, 4.0f, alpha, 0f);
        shader.setFloatUniform("in_lightDir", -0.4f, 0.6f, -0.8f, 1.4f * (float) Math.PI);
        shader.setFloatUniform("in_lightAmt", dark ? 2.4f : 1.4f, dark ? 1.6f : 0.8f, 0f, 0f);
        float s = dark ? 0.06f : 0.9f;
        shader.setFloatUniform("in_surface", s, s, s, 1f);
    }

    // ------------------------------------------------------------------
    // 悬浮玻璃顶栏岛（对齐 Miuix GlassTopAppBar：ActionBarMask + PuredThinGlass）
    // ------------------------------------------------------------------

    /**
     * Miuix 悬浮玻璃顶栏岛：
     * 实时捕获同级下方全屏滚动内容并执行 Miuix {@code ActionBarMask + PuredThinGlass}
     * 硬件高斯模糊、色彩混合、超椭圆裁剪及 {@code BlendMode.PLUS} 双定向边缘高光。
     */
    public static final class GlassHeaderDock extends android.widget.FrameLayout {
        private final BackdropLens lens;

        public GlassHeaderDock(Context context, Theme theme, float radiusDp) {
            super(context);
            this.lens = new BackdropLens(this, theme, radiusDp, Preset.ACTION_BAR);
            applySoftElevation(this, theme, radiusDp, 3f);
            setWillNotDraw(false);
        }

        public void attachBackdrop(View source) {
            lens.setSource(source);
            invalidate();
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            lens.onAttachedToWindow();
        }

        @Override
        protected void onDetachedFromWindow() {
            lens.onDetachedFromWindow();
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            lens.draw(canvas);
            super.onDraw(canvas);
        }
    }
}
