package com.dsh.gamedock.ui.theme;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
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
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;

import com.dsh.gamedock.ui.Ui;

/**
 * 纯 Java 零依赖「柔光玻璃（Soft Light Glass）」视觉与光学引擎（澎湃OS 4 柔光玻璃风格）。
 *
 * <p>摒弃生硬的彩虹色散与刺眼亮线，聚焦四个核心质感维度：</p>
 * <ol>
 *   <li><b>静谧弥散氛围画布（AmbientBackdropDrawable）</b>：大尺度低饱和环境色漫反射，
 *       浅色如雾面柔瓷、深色如微光暗琉璃，不抢占前景内容注意力；</li>
 *   <li><b>温润柔光磨砂材质（GlassSurfaceDrawable）</b>：高可读半透明雾面玻璃体 + 轻柔顶部漫射内光
 *       + 羽化发丝级柔边，120fps 满帧滚动零卡顿；</li>
 *   <li><b>深层奶油模糊与自适应通透（BackdropLens）</b>：Android 13+（API 33+）采用 32dp 级深层硬件模糊
 *       + AGSL 逐像素亮度自适应柔光着色（零色散、微幅柔化边缘折射、无硬边白线）+「点按有光」触摸柔光晕；
 *       Android 12 走实时硬件深层模糊；旧系统平滑降级至温润磨砂材质。</li>
 * </ol>
 */
public final class LiquidGlass {

    private LiquidGlass() {
    }

    /** 是否支持 Android 13+ AGSL 柔光玻璃管线。 */
    public static boolean supportsAgsl() {
        return Build.VERSION.SDK_INT >= 33 && !agslBroken;
    }

    /** 是否支持 Android 12+ 实时 GPU 背景柔雾模糊。 */
    public static boolean supportsHardwareBlur() {
        return Build.VERSION.SDK_INT >= 31;
    }

    /** 静谧弥散环境光晕背景：挂在窗口 / 独立 Activity 根容器上，为柔光玻璃提供柔和环境色。 */
    public static Drawable backdropDrawable(Context context, Theme theme) {
        return new AmbientBackdropDrawable(theme);
    }

    /** 柔光玻璃标准卡片（区块卡片 / 内容卡）。 */
    public static Drawable cardDrawable(Context context, Theme theme, float radiusDp) {
        return new GlassSurfaceDrawable(context, theme, radiusDp, 0, 0f, false, false);
    }

    /** 带轻微环境色融合的柔光玻璃卡片（用于按游戏图标取色的卡片，克制不发脏）。 */
    public static Drawable tintedCardDrawable(Context context, Theme theme, float radiusDp,
                                              int tintColor, float tintStrength) {
        return new GlassSurfaceDrawable(context, theme, radiusDp, tintColor,
                Math.min(0.22f, tintStrength), false, false);
    }

    /** 柔光玻璃胶囊（顶部悬浮按钮、筛选芯片与低版本底栏底色）。 */
    public static Drawable pillDrawable(Context context, Theme theme, float radiusDp) {
        return new GlassSurfaceDrawable(context, theme, radiusDp, 0, 0f, false, true);
    }

    /** 柔光分段控件内凹磨砂轨道（比浮起选中块略暗/略收敛，浅色模式下对比度依然清晰）。 */
    public static Drawable trackDrawable(Context context, Theme theme, float radiusDp) {
        return new SoftTrackDrawable(context, theme, radiusDp);
    }

    /** 柔光胶囊选中指示器（浅色温润雾白浮片、深色柔光琉璃胶囊）。 */
    public static Drawable dropletDrawable(Context context, Theme theme, float radiusDp) {
        return new SoftIndicatorDrawable(context, theme, radiusDp);
    }

    /** 底部抽屉面板柔光玻璃背景（仅顶部圆角 + 柔和顶缘柔光）。 */
    public static Drawable sheetDrawable(Context context, Theme theme, float topRadiusDp) {
        return new GlassSurfaceDrawable(context, theme, topRadiusDp, 0, 0f, true, false);
    }

    /** 弹窗柔光玻璃卡片（更高雾度，确保正文与按钮清晰易读）。 */
    public static Drawable dialogDrawable(Context context, Theme theme, float radiusDp) {
        return new GlassSurfaceDrawable(context, theme, radiusDp, theme.surfaceContainerHigh,
                theme.dark ? 0.42f : 0.48f, false, false);
    }

    /** 为悬浮柔光组件挂接柔和的圆角悬浮微阴影（避免黑重硬阴影，突出轻盈悬浮感）。 */
    public static void applySoftElevation(View view, Theme theme, final float radiusDp, float elevDp) {
        if (view == null || theme == null) return;
        view.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline outline) {
                int w = v.getWidth();
                int h = v.getHeight();
                if (w <= 0 || h <= 0) return;
                float r = Math.min(Ui.dpF(v.getContext(), radiusDp), Math.min(w, h) * 0.5f);
                outline.setRoundRect(0, 0, w, h, r);
                outline.setAlpha(1f);
            }
        });
        view.invalidateOutline();
        view.setElevation(Ui.dpF(view.getContext(), elevDp));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            int shadowBase = theme.dark
                    ? Color.BLACK
                    : Theme.blend(theme.primary, Color.BLACK, 0.72f);
            view.setOutlineAmbientShadowColor(Theme.alpha(shadowBase, theme.dark ? 0.48f : 0.14f));
            view.setOutlineSpotShadowColor(Theme.alpha(shadowBase, theme.dark ? 0.56f : 0.18f));
        }
    }

    // ------------------------------------------------------------------
    // Layer 1: 静谧弥散环境画布（低饱和大范围柔和光晕，绝不花哨）
    // ------------------------------------------------------------------

    private static final class AmbientBackdropDrawable extends Drawable {
        private final Theme theme;
        private final Paint basePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint wash1Paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint wash2Paint = new Paint(Paint.ANTI_ALIAS_FLAG);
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
                    ? Theme.blend(theme.surface, theme.primaryContainer, 0.14f)
                    : Theme.blend(theme.surface, Color.WHITE, 0.36f);
            int mid = theme.surface;
            int bot = theme.dark
                    ? Theme.blend(theme.surfaceDim, theme.secondaryContainer, 0.12f)
                    : Theme.blend(theme.surface, theme.secondaryContainer, 0.18f);
            basePaint.setShader(new LinearGradient(0f, 0f, 0f, h,
                    new int[]{top, mid, bot}, new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP));

            // 超大半径漫反射环境色带：像柔和的自然天光洒在雾面玻璃背后，没有生硬的圆形光斑感
            float r1 = Math.max(w, h) * 0.88f;
            int softPrimary = Theme.blend(theme.primary, theme.secondary, 0.35f);
            wash1Paint.setShader(new RadialGradient(w * 0.82f, h * 0.04f, r1,
                    new int[]{
                            Theme.alpha(softPrimary, theme.dark ? 0.14f : 0.11f),
                            Theme.alpha(softPrimary, theme.dark ? 0.05f : 0.04f),
                            Color.TRANSPARENT
                    },
                    new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP));

            float r2 = Math.max(w, h) * 0.92f;
            int softAccent = Theme.blend(theme.tertiary, theme.primary, 0.45f);
            wash2Paint.setShader(new RadialGradient(w * 0.12f, h * 0.88f, r2,
                    new int[]{
                            Theme.alpha(softAccent, theme.dark ? 0.12f : 0.10f),
                            Theme.alpha(softAccent, theme.dark ? 0.04f : 0.03f),
                            Color.TRANSPARENT
                    },
                    new float[]{0f, 0.50f, 1f}, Shader.TileMode.CLAMP));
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
            canvas.drawRect(0f, 0f, w, h, wash1Paint);
            canvas.drawRect(0f, 0f, w, h, wash2Paint);
            canvas.restore();
        }

        @Override
        public void setAlpha(int alpha) {
            basePaint.setAlpha(alpha);
            wash1Paint.setAlpha(alpha);
            wash2Paint.setAlpha(alpha);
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
    // Layer 2: 温润柔光磨砂玻璃材质（雾面柔白/暗琉璃 + 柔和顶光 + 羽化微描边）
    // ------------------------------------------------------------------

    private static final class GlassSurfaceDrawable extends Drawable {
        private final Theme theme;
        private final float radiusPx;
        private final float strokePx;
        private final float topVeilH;
        private final int tintColor;
        private final float tintStrength;
        private final boolean topOnly;
        private final boolean pill;

        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint veilPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final Path clipPath = new Path();
        private int cachedW = -1;
        private int cachedH = -1;

        GlassSurfaceDrawable(Context context, Theme theme, float radiusDp,
                             int tintColor, float tintStrength, boolean topOnly, boolean pill) {
            this.theme = theme;
            this.radiusPx = Ui.dpF(context, radiusDp);
            this.strokePx = Math.max(1f, Ui.dpF(context, 0.85f));
            this.topVeilH = Ui.dpF(context, pill ? 16f : 26f);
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
            boolean dense = topOnly || tintStrength >= 0.38f;
            if (theme.dark) {
                int cTop = Theme.blend(theme.surfaceContainerHigh, theme.primaryContainer, 0.08f);
                int cBot = Theme.blend(theme.surfaceContainer, theme.surface, 0.18f);
                if (tintColor != 0 && tintStrength > 0.01f) {
                    cTop = Theme.blend(cTop, tintColor, tintStrength * 0.55f);
                    cBot = Theme.blend(cBot, tintColor, tintStrength * 0.45f);
                }
                baseTop = Theme.alpha(cTop, pill ? 0.72f : (dense ? 0.84f : 0.68f));
                baseBot = Theme.alpha(cBot, pill ? 0.64f : (dense ? 0.78f : 0.58f));
            } else {
                int cTop = Theme.blend(Color.WHITE, theme.surfaceContainerLowest, 0.20f);
                int cBot = Theme.blend(Color.WHITE, theme.surfaceContainer, 0.42f);
                if (tintColor != 0 && tintStrength > 0.01f) {
                    cTop = Theme.blend(cTop, tintColor, tintStrength * 0.24f);
                    cBot = Theme.blend(cBot, tintColor, tintStrength * 0.30f);
                }
                baseTop = Theme.alpha(cTop, pill ? 0.84f : (dense ? 0.92f : 0.80f));
                baseBot = Theme.alpha(cBot, pill ? 0.74f : (dense ? 0.86f : 0.70f));
            }
            fillPaint.setShader(new LinearGradient(0f, 0f, 0f, h,
                    baseTop, baseBot, Shader.TileMode.CLAMP));

            // 澎湃OS 柔光玻璃精髓：只在上缘铺一层柔和漫射天光，平滑淡出，绝不拉刺眼的斜向白光条
            float veilEnd = Math.min(h * 0.48f, topVeilH);
            int veilTop = Theme.alpha(Color.WHITE, theme.dark ? 0.065f : 0.32f);
            veilPaint.setShader(new LinearGradient(0f, 0f, 0f, Math.max(1f, veilEnd),
                    veilTop, Color.TRANSPARENT, Shader.TileMode.CLAMP));

            // 柔和发丝级外轮廓：顶部微亮、底部温和融进底色，细腻不塑料
            int rimTop = theme.dark
                    ? Theme.alpha(Color.WHITE, 0.16f)
                    : Theme.alpha(Color.WHITE, 0.82f);
            int rimMid = theme.dark
                    ? Theme.alpha(Color.WHITE, 0.07f)
                    : Theme.alpha(theme.outlineVariant, 0.28f);
            int rimBot = theme.dark
                    ? Theme.alpha(Color.WHITE, 0.04f)
                    : Theme.alpha(theme.outlineVariant, 0.22f);
            rimPaint.setShader(new LinearGradient(0f, 0f, 0f, h,
                    new int[]{rimTop, rimMid, rimBot},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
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
                canvas.drawPath(clipPath, veilPaint);
                clipPath.reset();
                rect.set(half, half, w - half, h + strokePx);
                clipPath.addRoundRect(rect, new float[]{r, r, r, r, 0f, 0f, 0f, 0f}, Path.Direction.CW);
                canvas.drawPath(clipPath, rimPaint);
            } else {
                rect.set(0f, 0f, w, h);
                canvas.drawRoundRect(rect, r, r, fillPaint);
                canvas.drawRoundRect(rect, r, r, veilPaint);
                rect.set(half, half, w - half, h - half);
                float sr = Math.max(0f, r - half);
                canvas.drawRoundRect(rect, sr, sr, rimPaint);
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
            } else {
                outline.setRoundRect(b, r);
            }
            outline.setAlpha(0.9f);
        }

        @Override
        public void setAlpha(int alpha) {
            fillPaint.setAlpha(alpha);
            veilPaint.setAlpha(alpha);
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

    /** 柔光分段控件内凹磨砂轨道：柔和沉降一层，让浮起的柔白/琉璃选中块清晰跳脱。 */
    private static final class SoftTrackDrawable extends Drawable {
        private final Theme theme;
        private final float radiusPx;
        private final float strokePx;
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private int cachedW = -1;
        private int cachedH = -1;

        SoftTrackDrawable(Context context, Theme theme, float radiusDp) {
            this.theme = theme;
            this.radiusPx = Ui.dpF(context, radiusDp);
            this.strokePx = Math.max(1f, Ui.dpF(context, 0.8f));
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(strokePx);
        }

        private void ensureShaders(int w, int h) {
            if (w <= 0 || h <= 0 || (w == cachedW && h == cachedH)) return;
            cachedW = w;
            cachedH = h;
            if (theme.dark) {
                int cTop = Theme.blend(theme.surfaceContainer, Color.BLACK, 0.24f);
                int cBot = Theme.blend(theme.surfaceContainer, Color.BLACK, 0.14f);
                fillPaint.setShader(new LinearGradient(0f, 0f, 0f, h,
                        Theme.alpha(cTop, 0.72f), Theme.alpha(cBot, 0.62f), Shader.TileMode.CLAMP));
                rimPaint.setShader(new LinearGradient(0f, 0f, 0f, h,
                        Theme.alpha(Color.WHITE, 0.06f), Theme.alpha(Color.WHITE, 0.12f),
                        Shader.TileMode.CLAMP));
            } else {
                int cTop = Theme.blend(theme.surfaceContainerHigh, theme.onSurface, 0.065f);
                int cBot = Theme.blend(theme.surfaceContainerHigh, theme.onSurface, 0.035f);
                fillPaint.setShader(new LinearGradient(0f, 0f, 0f, h,
                        Theme.alpha(cTop, 0.72f), Theme.alpha(cBot, 0.62f), Shader.TileMode.CLAMP));
                rimPaint.setShader(new LinearGradient(0f, 0f, 0f, h,
                        Theme.alpha(theme.outlineVariant, 0.34f), Theme.alpha(Color.WHITE, 0.62f),
                        Shader.TileMode.CLAMP));
            }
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
        public void getOutline(Outline outline) {
            Rect b = getBounds();
            int w = b.width();
            int h = b.height();
            if (w <= 0 || h <= 0) {
                outline.setEmpty();
                return;
            }
            outline.setRoundRect(b, Math.min(radiusPx, Math.min(w, h) * 0.5f));
            outline.setAlpha(0.8f);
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

    /** 柔光悬浮选中胶囊（浅色温润纯白柔片、深色柔光微亮胶囊，精致耐看）。 */
    private static final class SoftIndicatorDrawable extends Drawable {
        private final Theme theme;
        private final float radiusPx;
        private final float strokePx;
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private int cachedW = -1;
        private int cachedH = -1;

        SoftIndicatorDrawable(Context context, Theme theme, float radiusDp) {
            this.theme = theme;
            this.radiusPx = Ui.dpF(context, radiusDp);
            this.strokePx = Math.max(1f, Ui.dpF(context, 0.8f));
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(strokePx);
        }

        private void ensureShaders(int w, int h) {
            if (w <= 0 || h <= 0 || (w == cachedW && h == cachedH)) return;
            cachedW = w;
            cachedH = h;
            int top;
            int bot;
            if (theme.dark) {
                int cTop = Theme.blend(theme.surfaceContainerHighest, theme.primary, 0.24f);
                int cBot = Theme.blend(theme.surfaceContainerHigh, theme.primaryContainer, 0.30f);
                top = Theme.alpha(cTop, 0.82f);
                bot = Theme.alpha(cBot, 0.68f);
            } else {
                int cTop = Color.WHITE;
                int cBot = Theme.blend(Color.WHITE, theme.primaryContainer, 0.16f);
                top = Theme.alpha(cTop, 0.98f);
                bot = Theme.alpha(cBot, 0.92f);
            }
            fillPaint.setShader(new LinearGradient(0f, 0f, 0f, h, top, bot, Shader.TileMode.CLAMP));

            int rimTop = Theme.alpha(Color.WHITE, theme.dark ? 0.24f : 0.98f);
            int rimBot = Theme.alpha(theme.dark ? Color.WHITE : theme.outlineVariant,
                    theme.dark ? 0.06f : 0.30f);
            rimPaint.setShader(new LinearGradient(0f, 0f, 0f, h, rimTop, rimBot, Shader.TileMode.CLAMP));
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
        public void getOutline(Outline outline) {
            Rect b = getBounds();
            int w = b.width();
            int h = b.height();
            if (w <= 0 || h <= 0) {
                outline.setEmpty();
                return;
            }
            outline.setRoundRect(b, Math.min(radiusPx, Math.min(w, h) * 0.5f));
            outline.setAlpha(0.95f);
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
    // Layer 3: 实时 GPU 柔光玻璃镜片（API 33+ 深层模糊 + 自适应通透 + 点按柔光 / API 31+ 模糊）
    // ------------------------------------------------------------------

    /** 若个别设备驱动不支持该 AGSL，全局熔断一次并降级到磨砂/材质路径，避免重复报错。 */
    private static volatile boolean agslBroken = false;

    /**
     * 澎湃OS 4 风格「柔光玻璃（Soft Light Glass）」AGSL 着色器（Android 13+ / API 33+）。
     * 核心特性：
     * 1) 接在 32dp 奶油级高斯模糊之后，无彩虹色散、无剧烈边缘畸变，只保留约 3.5dp 的温润微边缘收敛；
     * 2) 感知局部背景亮度，在浅/深底色上自动调节通透度与雾感，文字与图标始终清晰可读；
     * 3) 温和提鲜环境色（非线性 vibrancy），让滑过底栏的游戏封面色彩像柔和光雾般若隐若现；
     * 4) 柔和顶缘漫射柔光 + 发丝级羽化轮廓 + 「点按有光」触摸径向柔光晕。
     */
    private static final String SOFT_GLASS_AGSL = ""
            + "uniform shader content;\n"
            + "uniform float2 size;\n"
            + "uniform float radius;\n"
            + "uniform float bevel;\n"
            + "uniform float refractPx;\n"
            + "uniform float isDark;\n"
            + "uniform float4 tintColor;\n"
            + "uniform float2 touchPos;\n"
            + "uniform float touchGlow;\n"
            + "float sdRoundedBox(float2 p, float2 b, float r) {\n"
            + "    float2 q = abs(p) - b + r;\n"
            + "    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;\n"
            + "}\n"
            + "half4 main(float2 coord) {\n"
            + "    float2 halfSize = size * 0.5;\n"
            + "    float r = min(radius, min(halfSize.x, halfSize.y));\n"
            + "    float2 p = coord - halfSize;\n"
            + "    float d = sdRoundedBox(p, halfSize, r);\n"
            + "    float cov = clamp(0.5 - d / 1.4, 0.0, 1.0);\n"
            + "    if (cov <= 0.004) return half4(0.0);\n"
            + "    float2 n = float2(\n"
            + "        sdRoundedBox(p + float2(1.0, 0.0), halfSize, r) - sdRoundedBox(p - float2(1.0, 0.0), halfSize, r),\n"
            + "        sdRoundedBox(p + float2(0.0, 1.0), halfSize, r) - sdRoundedBox(p - float2(0.0, 1.0), halfSize, r)\n"
            + "    );\n"
            + "    float nLen = length(n);\n"
            + "    n = nLen > 0.0001 ? (n / nLen) : float2(0.0, -1.0);\n"
            + "    float t = clamp(-d / max(bevel, 1.0), 0.0, 1.0);\n"
            + "    float edge = 1.0 - t;\n"
            + "    float2 lo = float2(1.0, 1.0);\n"
            + "    float2 hi = max(lo, size - float2(1.0, 1.0));\n"
            + "    float2 samplePt = clamp(coord - n * (edge * edge * refractPx), lo, hi);\n"
            + "    float3 col = content.eval(samplePt).rgb;\n"
            + "    float lum = dot(col, float3(0.2126, 0.7152, 0.0722));\n"
            + "    float satNow = max(col.r, max(col.g, col.b)) - min(col.r, min(col.g, col.b));\n"
            + "    float room = 1.0 - smoothstep(0.18, 0.80, satNow);\n"
            + "    float hl = 1.0 - smoothstep(0.76, 0.96, lum);\n"
            + "    float satAmt = 1.0 + 0.16 * mix(0.25, 1.0, room * hl);\n"
            + "    col = clamp(mix(float3(lum), col, satAmt), float3(0.0), float3(1.0));\n"
            + "    float adapt;\n"
            + "    if (isDark > 0.5) {\n"
            + "        adapt = clamp(tintColor.a + smoothstep(0.45, 0.90, lum) * 0.16, 0.52, 0.78);\n"
            + "    } else {\n"
            + "        adapt = clamp(tintColor.a + (1.0 - smoothstep(0.18, 0.65, lum)) * 0.14, 0.58, 0.82);\n"
            + "    }\n"
            + "    col = mix(col, tintColor.rgb, adapt);\n"
            + "    float yNorm = clamp(coord.y / max(size.y, 1.0), 0.0, 1.0);\n"
            + "    float topVeil = pow(1.0 - clamp(yNorm / 0.52, 0.0, 1.0), 1.8);\n"
            + "    col += float3(topVeil * (isDark > 0.5 ? 0.055 : 0.14));\n"
            + "    float topBias = mix(0.35, 1.0, clamp((-n.y) * 0.5 + 0.5, 0.0, 1.0));\n"
            + "    float softRim = clamp(1.0 - abs(d + 0.9) / 1.5, 0.0, 1.0) * cov;\n"
            + "    float rimAlpha = (isDark > 0.5 ? 0.16 : 0.56) * topBias;\n"
            + "    col = mix(col, float3(1.0), softRim * rimAlpha);\n"
            + "    if (touchGlow > 0.002) {\n"
            + "        float dist = length(coord - touchPos);\n"
            + "        float spread = max(size.y * 1.15, 48.0);\n"
            + "        float halo = exp(-(dist * dist) / (spread * spread)) * touchGlow;\n"
            + "        col += float3(halo * (isDark > 0.5 ? 0.18 : 0.22));\n"
            + "    }\n"
            + "    col = clamp(col, float3(0.0), float3(1.0));\n"
            + "    return half4(half3(col * cov), half(cov));\n"
            + "}\n";

    /**
     * 实时背景采样与柔光玻璃镜片控制器。
     * 仅绑定到悬浮组件（悬浮底栏、资讯顶部悬浮胶囊），捕获同级滚动内容 {@code source}，
     * 通过滚动监听按需重绘（静止时零耗电），支持「点按有光」触摸柔光晕。
     */
    public static final class BackdropLens {
        private final View host;
        private final Theme theme;
        private View source;
        private float radiusPx;
        private final float blurPx;
        private Drawable fallback;
        private final Drawable ambientBackdrop;

        private Api33SoftLens api33;
        private Api31Blur api31;
        private final int[] hostLoc = new int[2];
        private final int[] srcLoc = new int[2];
        private boolean capturing;
        private boolean listenerAttached;
        private float touchX;
        private float touchY;
        private float touchGlow;
        private final ViewTreeObserver.OnScrollChangedListener scrollListener;

        public BackdropLens(View host, Theme theme, float radiusDp) {
            this.host = host;
            this.theme = theme;
            this.radiusPx = Ui.dpF(host.getContext(), radiusDp);
            // 澎湃OS 风格深层奶油柔雾：30–32dp 大半径彻底柔化底层杂讯，呈现温润色彩云雾
            this.blurPx = Ui.dpF(host.getContext(), theme.dark ? 32f : 30f);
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

        /** 驱动「点按有光」：传入局部坐标与光效强度（0..1）。 */
        public void setTouchLight(float x, float y, float intensity) {
            this.touchX = x;
            this.touchY = y;
            this.touchGlow = Math.max(0f, Math.min(1f, intensity));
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
                    if (api33 == null) api33 = new Api33SoftLens(host.getContext(), theme, blurPx);
                    if (api33.draw(canvas, source, ambientBackdrop, dx, dy, w, h, radiusPx,
                            touchX, touchY, touchGlow)) {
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
    private static final class Api33SoftLens {
        private final Context context;
        private final Theme theme;
        private final float blurPx;
        private RenderNode node;
        private RuntimeShader shader;
        private RenderEffect cachedBlur;
        private int lastW;
        private int lastH;
        private float lastRadius = -1f;
        private float lastGlow = -1f;
        private float lastTx = -1f;
        private float lastTy = -1f;

        Api33SoftLens(Context context, Theme theme, float blurPx) {
            this.context = context;
            this.theme = theme;
            this.blurPx = blurPx;
        }

        boolean draw(Canvas canvas, View source, Drawable ambientBackdrop,
                     float dx, float dy, int w, int h, float radiusPx,
                     float tx, float ty, float glow) {
            try {
                if (node == null) node = new RenderNode("GameDockSoftGlass");
                if (shader == null) shader = new RuntimeShader(SOFT_GLASS_AGSL);
                boolean sizeChanged = (w != lastW || h != lastH || Math.abs(radiusPx - lastRadius) > 0.5f);
                boolean glowChanged = (Math.abs(glow - lastGlow) > 0.005f
                        || (glow > 0.002f && (Math.abs(tx - lastTx) > 1f || Math.abs(ty - lastTy) > 1f)));
                if (sizeChanged || glowChanged || cachedBlur == null) {
                    lastW = w;
                    lastH = h;
                    lastRadius = radiusPx;
                    lastGlow = glow;
                    lastTx = tx;
                    lastTy = ty;
                    node.setPosition(0, 0, w, h);

                    float shortSide = Math.min(w, h);
                    float r = Math.min(radiusPx, shortSide * 0.5f);
                    float bevel = Math.min(Ui.dpF(context, 16f), shortSide * 0.34f);
                    // 仅保留 3.5dp 温润微折射，绝不拉扯变形底层画面
                    float refract = Math.min(Ui.dpF(context, 3.5f), shortSide * 0.09f);

                    shader.setFloatUniform("size", (float) w, (float) h);
                    shader.setFloatUniform("radius", r);
                    shader.setFloatUniform("bevel", bevel);
                    shader.setFloatUniform("refractPx", refract);
                    shader.setFloatUniform("isDark", theme.dark ? 1f : 0f);

                    int tintBase = theme.dark
                            ? Theme.blend(theme.surfaceContainerHigh, theme.primaryContainer, 0.12f)
                            : Theme.blend(Color.WHITE, theme.surfaceContainerLowest, 0.18f);
                    float tintAlpha = theme.dark ? 0.56f : 0.64f;
                    shader.setFloatUniform("tintColor",
                            Color.red(tintBase) / 255f,
                            Color.green(tintBase) / 255f,
                            Color.blue(tintBase) / 255f,
                            tintAlpha);
                    shader.setFloatUniform("touchPos", tx, ty);
                    shader.setFloatUniform("touchGlow", glow);

                    if (cachedBlur == null) {
                        cachedBlur = RenderEffect.createBlurEffect(
                                blurPx, blurPx, Shader.TileMode.CLAMP);
                    }
                    RenderEffect lens = RenderEffect.createRuntimeShaderEffect(shader, "content");
                    node.setRenderEffect(RenderEffect.createChainEffect(lens, cachedBlur));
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

    /** 仅在 API 31+ 首次加载：提供深层硬件高斯模糊 + 柔光磨砂叠层。 */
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
                if (node == null) node = new RenderNode("GameDockSoftBlur");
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
