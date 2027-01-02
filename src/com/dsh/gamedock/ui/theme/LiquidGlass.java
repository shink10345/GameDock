package com.dsh.gamedock.ui.theme;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.ViewTreeObserver;

import com.dsh.gamedock.ui.Ui;

/**
 * 纯 Java 零依赖液态玻璃（Liquid Glass）视觉与光学渲染引擎。
 *
 * <p>设计参考开源 MIT 项目 QmDeve/AndroidLiquidGlassView 与 QWEA0/Liquid-Glass-Android
 * 的 Android View 光学管线，针对 GameDock 纯 Java 无 Gradle 架构重写为三层协同体系：</p>
 * <ol>
 *   <li><b>流体光晕画布（AmbientBackdropDrawable）</b>：基于当前配色/莫奈色生成柔和多光源渐变场，
 *       避免平色背景下玻璃失去折射层次；</li>
 *   <li><b>120fps 轻量液态玻璃材质（GlassSurfaceDrawable）</b>：半透明渐变玻璃体 + 左上内高光扫光
 *       + 左上/右下对称菲涅尔亮边（供滚动卡片、芯片、面板与弹窗稳定满帧渲染）；</li>
 *   <li><b>实时 GPU 光学折射镜片（BackdropLens）</b>：Android 13+（API 33+）使用 {@link RenderNode} +
 *       {@link RenderEffect#createBlurEffect} + AGSL {@link RuntimeShader} 实现实时圆角 SDF 边缘折射、
 *       物理色散、非线性鲜艳度与对称高光；Android 12 走实时硬件模糊；更低版本平滑降级至玻璃材质。</li>
 * </ol>
 */
public final class LiquidGlass {

    private LiquidGlass() {
    }

    /** 是否支持 Android 13+ 实时 AGSL 光学折射。 */
    public static boolean supportsAgsl() {
        return Build.VERSION.SDK_INT >= 33 && !agslBroken;
    }

    /** 是否支持 Android 12+ 实时 GPU 背景模糊。 */
    public static boolean supportsHardwareBlur() {
        return Build.VERSION.SDK_INT >= 31;
    }

    /** 流体环境光晕背景：挂在窗口 / 独立 Activity 根容器上，为所有玻璃控件提供通透底色。 */
    public static Drawable backdropDrawable(Context context, Theme theme) {
        return new AmbientBackdropDrawable(theme);
    }

    /** 标准液态玻璃卡片（大卡片 / 区块卡片）。 */
    public static Drawable cardDrawable(Context context, Theme theme, float radiusDp) {
        return new GlassSurfaceDrawable(context, theme, radiusDp, 0, 0f, false, false);
    }

    /** 带轻微色彩倾向的液态玻璃卡片（用于按游戏图标取色/渐变模式的游戏卡）。 */
    public static Drawable tintedCardDrawable(Context context, Theme theme, float radiusDp,
                                              int tintColor, float tintStrength) {
        return new GlassSurfaceDrawable(context, theme, radiusDp, tintColor, tintStrength, false, false);
    }

    /** 液态玻璃胶囊（顶部悬浮按钮、芯片、分段控件外框、底栏降级底色）。 */
    public static Drawable pillDrawable(Context context, Theme theme, float radiusDp) {
        return new GlassSurfaceDrawable(context, theme, radiusDp, 0, 0f, false, true);
    }

    /** 液态玻璃高亮水滴（底栏选中指示器 / 分段选中滑块）。 */
    public static Drawable dropletDrawable(Context context, Theme theme, float radiusDp) {
        return new DropletDrawable(context, theme, radiusDp);
    }

    /** 底部抽屉面板玻璃背景（仅顶部圆角 + 顶边菲涅尔亮线）。 */
    public static Drawable sheetDrawable(Context context, Theme theme, float topRadiusDp) {
        return new GlassSurfaceDrawable(context, theme, topRadiusDp, 0, 0f, true, false);
    }

    /** 弹窗玻璃卡片（更厚重的磨砂不透明度，确保弹窗文字高可读）。 */
    public static Drawable dialogDrawable(Context context, Theme theme, float radiusDp) {
        return new GlassSurfaceDrawable(context, theme, radiusDp, theme.surfaceContainerHigh,
                theme.dark ? 0.32f : 0.36f, false, false);
    }

    // ------------------------------------------------------------------
    // Layer 1: 流体环境光晕背景
    // ------------------------------------------------------------------

    private static final class AmbientBackdropDrawable extends Drawable {
        private final Theme theme;
        private final Paint basePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint orb1Paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint orb2Paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint orb3Paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int cachedW = -1;
        private int cachedH = -1;

        AmbientBackdropDrawable(Theme theme) {
            this.theme = theme;
        }

        private void ensureShaders(int w, int h) {
            if (w <= 0 || h <= 0 || (w == cachedW && h == cachedH)) return;
            cachedW = w;
            cachedH = h;
            int top = theme.dark
                    ? Theme.blend(theme.surface, theme.primaryContainer, 0.22f)
                    : Theme.blend(theme.surface, Color.WHITE, 0.30f);
            int mid = theme.surface;
            int bot = theme.dark
                    ? Theme.blend(theme.surfaceDim, theme.tertiaryContainer, 0.20f)
                    : Theme.blend(theme.surface, theme.tertiaryContainer, 0.24f);
            basePaint.setShader(new LinearGradient(0f, 0f, w * 0.35f, h,
                    new int[]{top, mid, bot}, new float[]{0f, 0.52f, 1f}, Shader.TileMode.CLAMP));

            float r1 = Math.max(w, h) * 0.58f;
            int c1 = Theme.alpha(theme.primary, theme.dark ? 0.24f : 0.22f);
            orb1Paint.setShader(new RadialGradient(w * 0.88f, h * 0.08f, r1,
                    new int[]{c1, Theme.alpha(theme.primary, theme.dark ? 0.07f : 0.06f), Color.TRANSPARENT},
                    new float[]{0f, 0.52f, 1f}, Shader.TileMode.CLAMP));

            float r2 = Math.max(w, h) * 0.54f;
            int c2 = Theme.alpha(theme.tertiary, theme.dark ? 0.20f : 0.18f);
            orb2Paint.setShader(new RadialGradient(w * 0.08f, h * 0.44f, r2,
                    new int[]{c2, Theme.alpha(theme.tertiary, theme.dark ? 0.05f : 0.05f), Color.TRANSPARENT},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));

            float r3 = Math.max(w, h) * 0.62f;
            int accent3 = Theme.blend(theme.primary, theme.secondary, 0.5f);
            int c3 = Theme.alpha(accent3, theme.dark ? 0.20f : 0.18f);
            orb3Paint.setShader(new RadialGradient(w * 0.78f, h * 0.92f, r3,
                    new int[]{c3, Theme.alpha(accent3, theme.dark ? 0.06f : 0.05f), Color.TRANSPARENT},
                    new float[]{0f, 0.52f, 1f}, Shader.TileMode.CLAMP));
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            int w = b.width();
            int h = b.height();
            if (w <= 0 || h <= 0) return;
            ensureShaders(w, h);
            canvas.save();
            canvas.translate(b.left, b.top);
            canvas.drawRect(0f, 0f, w, h, basePaint);
            canvas.drawRect(0f, 0f, w, h, orb1Paint);
            canvas.drawRect(0f, 0f, w, h, orb2Paint);
            canvas.drawRect(0f, 0f, w, h, orb3Paint);
            canvas.restore();
        }

        @Override
        public void setAlpha(int alpha) {
            basePaint.setAlpha(alpha);
            orb1Paint.setAlpha(alpha);
            orb2Paint.setAlpha(alpha);
            orb3Paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            basePaint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.OPAQUE;
        }
    }

    // ------------------------------------------------------------------
    // Layer 2: 轻量满帧液态玻璃材质（半透玻璃体 + 内反射高光 + 双峰菲涅尔亮边）
    // ------------------------------------------------------------------

    private static final class GlassSurfaceDrawable extends Drawable {
        private final Theme theme;
        private final float radiusPx;
        private final float strokePx;
        private final int tintColor;
        private final float tintStrength;
        private final boolean topOnly;
        private final boolean pill;

        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final Path clipPath = new Path();
        private int cachedW = -1;
        private int cachedH = -1;

        GlassSurfaceDrawable(Context context, Theme theme, float radiusDp,
                             int tintColor, float tintStrength, boolean topOnly, boolean pill) {
            this.theme = theme;
            this.radiusPx = Ui.dpF(context, radiusDp);
            this.strokePx = Math.max(1f, Ui.dpF(context, pill ? 1.0f : 1.1f));
            this.tintColor = tintColor;
            this.tintStrength = Math.max(0f, Math.min(1f, tintStrength));
            this.topOnly = topOnly;
            this.pill = pill;
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(strokePx);
        }

        private void ensureShaders(int w, int h) {
            if (w <= 0 || h <= 0 || (w == cachedW && h == cachedH)) return;
            cachedW = w;
            cachedH = h;

            int baseTop;
            int baseBot;
            if (theme.dark) {
                int cTop = Theme.blend(theme.surfaceContainerHighest, Color.WHITE, 0.08f);
                int cBot = Theme.blend(theme.surfaceContainerLow, theme.surface, 0.25f);
                if (tintColor != 0 && tintStrength > 0.01f) {
                    cTop = Theme.blend(cTop, tintColor, tintStrength * 0.65f);
                    cBot = Theme.blend(cBot, tintColor, tintStrength * 0.55f);
                }
                baseTop = Theme.alpha(cTop, pill ? 0.64f : 0.58f);
                baseBot = Theme.alpha(cBot, pill ? 0.50f : 0.46f);
            } else {
                int cTop = Color.WHITE;
                int cBot = Theme.blend(Color.WHITE, theme.surfaceContainerHigh, 0.55f);
                if (tintColor != 0 && tintStrength > 0.01f) {
                    cTop = Theme.blend(cTop, tintColor, tintStrength * 0.36f);
                    cBot = Theme.blend(cBot, tintColor, tintStrength * 0.45f);
                }
                baseTop = Theme.alpha(cTop, pill ? 0.80f : 0.74f);
                baseBot = Theme.alpha(cBot, pill ? 0.64f : 0.58f);
            }
            fillPaint.setShader(new LinearGradient(0f, 0f, 0f, h,
                    baseTop, baseBot, Shader.TileMode.CLAMP));

            // 左上迎光侧柔和镜面漫反射扫光
            int sheenStart = Theme.alpha(Color.WHITE, theme.dark ? 0.13f : 0.42f);
            int sheenMid = Theme.alpha(Color.WHITE, theme.dark ? 0.03f : 0.10f);
            sheenPaint.setShader(new LinearGradient(0f, 0f, w * 0.55f, h * 0.65f,
                    new int[]{sheenStart, sheenMid, Color.TRANSPARENT},
                    new float[]{0f, 0.36f, 0.78f}, Shader.TileMode.CLAMP));

            // 左上 / 右下双峰对称菲涅尔亮边（侧向法线自然衰减，不画死板白框）
            int peakTL = Theme.alpha(Color.WHITE, theme.dark ? 0.36f : 0.94f);
            int shoulderTL = Theme.alpha(theme.dark ? Color.WHITE : theme.primary,
                    theme.dark ? 0.12f : 0.18f);
            int waist = Theme.alpha(theme.outlineVariant, theme.dark ? 0.10f : 0.22f);
            int shoulderBR = Theme.alpha(Color.WHITE, theme.dark ? 0.10f : 0.32f);
            int peakBR = Theme.alpha(Color.WHITE, theme.dark ? 0.26f : 0.74f);
            rimPaint.setShader(new LinearGradient(0f, 0f, w, h,
                    new int[]{peakTL, shoulderTL, waist, shoulderBR, peakBR},
                    new float[]{0f, 0.24f, 0.50f, 0.78f, 1f}, Shader.TileMode.CLAMP));
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            int w = b.width();
            int h = b.height();
            if (w <= 0 || h <= 0) return;
            ensureShaders(w, h);

            float r = Math.min(radiusPx, Math.min(w, h) * 0.5f);
            float half = strokePx * 0.5f;
            canvas.save();
            canvas.translate(b.left, b.top);
            if (topOnly) {
                clipPath.reset();
                rect.set(0f, 0f, w, h);
                clipPath.addRoundRect(rect, new float[]{r, r, r, r, 0f, 0f, 0f, 0f}, Path.Direction.CW);
                canvas.drawPath(clipPath, fillPaint);
                canvas.drawPath(clipPath, sheenPaint);
                clipPath.reset();
                rect.set(half, half, w - half, h + strokePx);
                clipPath.addRoundRect(rect, new float[]{r, r, r, r, 0f, 0f, 0f, 0f}, Path.Direction.CW);
                canvas.drawPath(clipPath, rimPaint);
            } else {
                rect.set(0f, 0f, w, h);
                canvas.drawRoundRect(rect, r, r, fillPaint);
                canvas.drawRoundRect(rect, r, r, sheenPaint);
                rect.set(half, half, w - half, h - half);
                float sr = Math.max(0f, r - half);
                canvas.drawRoundRect(rect, sr, sr, rimPaint);
            }
            canvas.restore();
        }

        @Override
        public void setAlpha(int alpha) {
            fillPaint.setAlpha(alpha);
            sheenPaint.setAlpha(alpha);
            rimPaint.setAlpha(alpha);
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

    /** 液态玻璃水滴选中胶囊（用于悬浮底栏选中态、分段滑块）。 */
    private static final class DropletDrawable extends Drawable {
        private final Theme theme;
        private final float radiusPx;
        private final float strokePx;
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private int cachedW = -1;
        private int cachedH = -1;

        DropletDrawable(Context context, Theme theme, float radiusDp) {
            this.theme = theme;
            this.radiusPx = Ui.dpF(context, radiusDp);
            this.strokePx = Math.max(1f, Ui.dpF(context, 1f));
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(strokePx);
        }

        private void ensureShaders(int w, int h) {
            if (w <= 0 || h <= 0 || (w == cachedW && h == cachedH)) return;
            cachedW = w;
            cachedH = h;
            int top = theme.dark
                    ? Theme.alpha(Theme.blend(theme.primary, Color.WHITE, 0.22f), 0.36f)
                    : Theme.alpha(Theme.blend(theme.primaryContainer, Color.WHITE, 0.28f), 0.88f);
            int bot = theme.dark
                    ? Theme.alpha(theme.primaryContainer, 0.44f)
                    : Theme.alpha(theme.secondaryContainer, 0.72f);
            fillPaint.setShader(new LinearGradient(0f, 0f, 0f, h, top, bot, Shader.TileMode.CLAMP));

            int rimTop = Theme.alpha(Color.WHITE, theme.dark ? 0.46f : 0.96f);
            int rimMid = Theme.alpha(theme.primary, theme.dark ? 0.14f : 0.20f);
            int rimBot = Theme.alpha(Color.WHITE, theme.dark ? 0.24f : 0.72f);
            rimPaint.setShader(new LinearGradient(0f, 0f, w, h,
                    new int[]{rimTop, rimMid, rimBot}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            int w = b.width();
            int h = b.height();
            if (w <= 0 || h <= 0) return;
            ensureShaders(w, h);
            float r = Math.min(radiusPx, Math.min(w, h) * 0.5f);
            float half = strokePx * 0.5f;
            canvas.save();
            canvas.translate(b.left, b.top);
            rect.set(0f, 0f, w, h);
            canvas.drawRoundRect(rect, r, r, fillPaint);
            rect.set(half, half, w - half, h - half);
            canvas.drawRoundRect(rect, Math.max(0f, r - half), Math.max(0f, r - half), rimPaint);
            canvas.restore();
        }

        @Override
        public void setAlpha(int alpha) {
            fillPaint.setAlpha(alpha);
            rimPaint.setAlpha(alpha);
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

    // ------------------------------------------------------------------
    // Layer 3: 实时 GPU 光学折射镜片（API 33+ AGSL RuntimeShader / API 31+ Blur）
    // ------------------------------------------------------------------

    /** 若个别设备驱动不支持该 AGSL，全局熔断一次并降级到磨砂/材质路径，避免重复报错。 */
    private static volatile boolean agslBroken = false;

    /**
     * 液态玻璃光学折射 AGSL 着色器（Android 13+ / API 33+）。
     * 基于圆角矩形 SDF 法线场，实现：
     * 1) 逆幂衰减的贴边向内折射压缩环（与 iOS 26 玻璃透镜一致，零边缘黑边）；
     * 2) 三通道轻微色散（边缘晶透光学彩边）；
     * 3) 非线性鲜艳度提升与明暗自适应玻璃染色；
     * 4) 左上迎光侧（亮线+内辉光）与右下背光侧（内壁反射亮线）对称菲涅尔高光。
     */
    private static final String LENS_AGSL = ""
            + "uniform shader content;\n"
            + "uniform float2 size;\n"
            + "uniform float radius;\n"
            + "uniform float bevel;\n"
            + "uniform float refractPx;\n"
            + "uniform float dispersion;\n"
            + "uniform float satFactor;\n"
            + "uniform float4 tintColor;\n"
            + "uniform float specStrength;\n"
            + "float sdRoundedBox(float2 p, float2 b, float r) {\n"
            + "    float2 q = abs(p) - b + r;\n"
            + "    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;\n"
            + "}\n"
            + "half4 main(float2 coord) {\n"
            + "    float2 halfSize = size * 0.5;\n"
            + "    float r = min(radius, min(halfSize.x, halfSize.y));\n"
            + "    float2 p = coord - halfSize;\n"
            + "    float d = sdRoundedBox(p, halfSize, r);\n"
            + "    float cov = clamp(0.5 - d / 1.5, 0.0, 1.0);\n"
            + "    if (cov <= 0.004) return half4(0.0);\n"
            + "    float2 n = float2(\n"
            + "        sdRoundedBox(p + float2(1.0, 0.0), halfSize, r) - sdRoundedBox(p - float2(1.0, 0.0), halfSize, r),\n"
            + "        sdRoundedBox(p + float2(0.0, 1.0), halfSize, r) - sdRoundedBox(p - float2(0.0, 1.0), halfSize, r)\n"
            + "    );\n"
            + "    float nLen = length(n);\n"
            + "    n = nLen > 0.0001 ? (n / nLen) : float2(0.0, -1.0);\n"
            + "    float t = clamp(-d / max(bevel, 1.0), 0.0, 1.0);\n"
            + "    float gB = 0.04;\n"
            + "    float slope = (pow(1.0 + 4.0 * t, -2.0) - gB) / (1.0 - gB);\n"
            + "    float2 off = -n * (slope * refractPx);\n"
            + "    float2 lo = float2(1.0, 1.0);\n"
            + "    float2 hi = max(lo, size - float2(1.0, 1.0));\n"
            + "    float2 cR = clamp(coord + off * (1.0 - dispersion * slope), lo, hi);\n"
            + "    float2 cG = clamp(coord + off, lo, hi);\n"
            + "    float2 cB = clamp(coord + off * (1.0 + dispersion * slope), lo, hi);\n"
            + "    float3 col = float3(content.eval(cR).r, content.eval(cG).g, content.eval(cB).b);\n"
            + "    float lum = dot(col, float3(0.2126, 0.7152, 0.0722));\n"
            + "    if (satFactor > 1.0) {\n"
            + "        float satNow = max(col.r, max(col.g, col.b)) - min(col.r, min(col.g, col.b));\n"
            + "        float room = 1.0 - smoothstep(0.2, 0.85, satNow);\n"
            + "        float hl = 1.0 - smoothstep(0.75, 0.98, lum);\n"
            + "        float amt = 1.0 + (satFactor - 1.0) * mix(0.3, 1.0, room * hl);\n"
            + "        col = clamp(mix(float3(lum), col, amt), float3(0.0), float3(1.0));\n"
            + "    }\n"
            + "    col = mix(col, tintColor.rgb, tintColor.a);\n"
            + "    float2 lightDir = normalize(float2(-0.68, -0.73));\n"
            + "    float facing = dot(n, lightDir);\n"
            + "    float lobeF = pow(max(facing, 0.0), 4.2);\n"
            + "    float lobeB = pow(max(-facing, 0.0), 4.2);\n"
            + "    float bandW = clamp(bevel * 0.32, 2.0, 7.0);\n"
            + "    float glowIn = clamp((-d - 1.0) / 2.0, 0.0, 1.0);\n"
            + "    float glow = glowIn * pow(clamp(1.0 - (-d - 3.0) / bandW, 0.0, 1.0), 1.5) * cov;\n"
            + "    float hair = clamp(1.0 - abs(d + 1.0) / 1.9, 0.0, 1.0) * cov;\n"
            + "    float spec = (hair * 0.72 * (lobeF + lobeB) + glow * 0.14 * lobeF) * specStrength;\n"
            + "    col = clamp(col + float3(spec), float3(0.0), float3(1.0));\n"
            + "    return half4(half3(col * cov), half(cov));\n"
            + "}\n";

    /**
     * 实时背景采样与光学折射控制器。
     * 仅绑定到悬浮组件（如悬浮底栏、资讯顶部悬浮条），捕获同级滚动内容 {@code source}，
     * 通过滚动监听按需重绘（静止时零耗电），绝不触发递归重绘。
     */
    public static final class BackdropLens {
        private final View host;
        private final Theme theme;
        private View source;
        private float radiusPx;
        private final float blurPx;
        private Drawable fallback;
        private final Drawable ambientBackdrop;

        private Api33Lens api33;
        private Api31Blur api31;
        private final int[] hostLoc = new int[2];
        private final int[] srcLoc = new int[2];
        private boolean capturing;
        private boolean listenerAttached;
        private final ViewTreeObserver.OnScrollChangedListener scrollListener;

        public BackdropLens(View host, Theme theme, float radiusDp) {
            this.host = host;
            this.theme = theme;
            this.radiusPx = Ui.dpF(host.getContext(), radiusDp);
            this.blurPx = Ui.dpF(host.getContext(), theme.dark ? 18f : 16f);
            this.fallback = pillDrawable(host.getContext(), theme, radiusDp);
            this.ambientBackdrop = backdropDrawable(host.getContext(), theme);
            this.scrollListener = () -> {
                if (this.host.isAttachedToWindow() && this.host.getVisibility() == View.VISIBLE) {
                    this.host.invalidate();
                }
            };
        }

        public void setRadiusDp(float radiusDp) {
            float next = Ui.dpF(host.getContext(), radiusDp);
            if (Math.abs(next - radiusPx) < 0.5f) return;
            radiusPx = next;
            fallback = pillDrawable(host.getContext(), theme, radiusDp);
            host.invalidate();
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

        /** 在 host.onDraw(canvas) 或 dispatchDraw(canvas) 最开始调用。 */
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
                    if (api33 == null) api33 = new Api33Lens(host.getContext(), theme, blurPx);
                    if (api33.draw(canvas, source, ambientBackdrop, dx, dy, w, h, radiusPx)) {
                        return;
                    }
                }
                if (api31 == null) api31 = new Api31Blur(blurPx);
                if (api31.draw(canvas, source, ambientBackdrop, fallback, dx, dy, w, h, radiusPx)) {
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

    /** 仅在 API 33+ 首次加载：避免旧系统 ART 校验引用 RuntimeShader / RenderEffect。 */
    private static final class Api33Lens {
        private final Context context;
        private final Theme theme;
        private final float blurPx;
        private RenderNode node;
        private RuntimeShader shader;
        private int lastW;
        private int lastH;
        private float lastRadius = -1f;

        Api33Lens(Context context, Theme theme, float blurPx) {
            this.context = context;
            this.theme = theme;
            this.blurPx = blurPx;
        }

        boolean draw(Canvas canvas, View source, Drawable ambientBackdrop,
                     float dx, float dy, int w, int h, float radiusPx) {
            try {
                if (node == null) node = new RenderNode("GameDockLiquidGlass");
                if (shader == null) shader = new RuntimeShader(LENS_AGSL);
                if (w != lastW || h != lastH || Math.abs(radiusPx - lastRadius) > 0.5f) {
                    lastW = w;
                    lastH = h;
                    lastRadius = radiusPx;
                    node.setPosition(0, 0, w, h);
                    float shortSide = Math.min(w, h);
                    float r = Math.min(radiusPx, shortSide * 0.5f);
                    float bevel = Math.min(Ui.dpF(context, 22f), shortSide * 0.42f);
                    float refract = Math.min(Ui.dpF(context, 14f), shortSide * 0.24f);

                    shader.setFloatUniform("size", (float) w, (float) h);
                    shader.setFloatUniform("radius", r);
                    shader.setFloatUniform("bevel", bevel);
                    shader.setFloatUniform("refractPx", refract);
                    shader.setFloatUniform("dispersion", 0.09f);
                    shader.setFloatUniform("satFactor", theme.dark ? 1.24f : 1.18f);

                    int tintBase = theme.dark
                            ? Theme.blend(theme.surfaceContainerHigh, theme.primaryContainer, 0.14f)
                            : Theme.blend(Color.WHITE, theme.surfaceContainerLowest, 0.25f);
                    float tintAlpha = theme.dark ? 0.46f : 0.62f;
                    shader.setFloatUniform("tintColor",
                            Color.red(tintBase) / 255f,
                            Color.green(tintBase) / 255f,
                            Color.blue(tintBase) / 255f,
                            tintAlpha);
                    shader.setFloatUniform("specStrength", theme.dark ? 0.58f : 0.92f);

                    RenderEffect blur = RenderEffect.createBlurEffect(
                            blurPx, blurPx, Shader.TileMode.CLAMP);
                    RenderEffect lens = RenderEffect.createRuntimeShaderEffect(shader, "content");
                    node.setRenderEffect(RenderEffect.createChainEffect(lens, blur));
                }
                Canvas rec = node.beginRecording(w, h);
                try {
                    rec.translate(-dx, -dy);
                    if (ambientBackdrop != null) {
                        ambientBackdrop.setBounds(0, 0, source.getWidth(), source.getHeight());
                        ambientBackdrop.draw(rec);
                    }
                    source.draw(rec);
                } finally {
                    node.endRecording();
                }
                canvas.drawRenderNode(node);
                return true;
            } catch (Throwable t) {
                agslBroken = true;
                shader = null;
                return false;
            }
        }
    }

    /** 仅在 API 31+ 首次加载：提供实时硬件高斯模糊 + 玻璃高光叠层。 */
    private static final class Api31Blur {
        private final float blurPx;
        private RenderNode node;
        private final Path clipPath = new Path();
        private final RectF clipRect = new RectF();
        private int lastW;
        private int lastH;

        Api31Blur(float blurPx) {
            this.blurPx = blurPx;
        }

        boolean draw(Canvas canvas, View source, Drawable ambientBackdrop, Drawable overlay,
                     float dx, float dy, int w, int h, float radiusPx) {
            try {
                if (node == null) node = new RenderNode("GameDockGlassBlur");
                if (w != lastW || h != lastH) {
                    lastW = w;
                    lastH = h;
                    node.setPosition(0, 0, w, h);
                    node.setRenderEffect(RenderEffect.createBlurEffect(
                            blurPx, blurPx, Shader.TileMode.CLAMP));
                }
                Canvas rec = node.beginRecording(w, h);
                try {
                    rec.translate(-dx, -dy);
                    if (ambientBackdrop != null) {
                        ambientBackdrop.setBounds(0, 0, source.getWidth(), source.getHeight());
                        ambientBackdrop.draw(rec);
                    }
                    source.draw(rec);
                } finally {
                    node.endRecording();
                }
                float r = Math.min(radiusPx, Math.min(w, h) * 0.5f);
                clipPath.reset();
                clipRect.set(0f, 0f, w, h);
                clipPath.addRoundRect(clipRect, r, r, Path.Direction.CW);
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
}
