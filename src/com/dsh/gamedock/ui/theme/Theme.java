package com.dsh.gamedock.ui.theme;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Build;

import com.dsh.gamedock.data.Prefs;

import java.util.Locale;

/**
 * Material 3 颜色方案。
 *
 * <p>Android 12+ 使用系统壁纸色（system_accent1/2/3 + neutral1/2），并按
 * CIE L* 目标色调插值，得到与 Material You 一致的明暗层级；旧系统或关闭
 * 动态取色时，用内置种子色生成同一套色调。</p>
 */
public final class Theme {

    public final boolean dark;
    public final boolean dynamic;
    public final boolean liquidGlass;
    public final String colorName;

    public final int primary;
    public final int onPrimary;
    public final int primaryContainer;
    public final int onPrimaryContainer;
    public final int secondary;
    public final int onSecondary;
    public final int secondaryContainer;
    public final int onSecondaryContainer;
    public final int tertiary;
    public final int onTertiary;
    public final int tertiaryContainer;
    public final int onTertiaryContainer;
    public final int error;
    public final int onError;
    public final int errorContainer;
    public final int onErrorContainer;
    public final int success;
    public final int successContainer;
    public final int onSuccessContainer;

    public final int surface;
    public final int onSurface;
    public final int surfaceVariant;
    public final int onSurfaceVariant;
    public final int surfaceDim;
    public final int surfaceBright;
    public final int surfaceContainerLowest;
    public final int surfaceContainerLow;
    public final int surfaceContainer;
    public final int surfaceContainerHigh;
    public final int surfaceContainerHighest;

    public final int outline;
    public final int outlineVariant;
    public final int inverseSurface;
    public final int inverseOnSurface;

    private static Theme cached;
    private static int cachedMode = -1;
    private static boolean cachedDynamic;
    private static boolean cachedDark;
    private static boolean cachedLiquid;
    private static int cachedColor;

    private Theme(boolean dark, boolean dynamic, boolean liquidGlass, String colorName,
                  Palette accent, Palette secondaryPal, Palette tertiaryPal,
                  Palette neutral, Palette neutralVariant, Palette errorPal) {
        this.dark = dark;
        this.dynamic = dynamic;
        this.liquidGlass = liquidGlass;
        this.colorName = colorName;

        if (liquidGlass) {
            // 官方 compose-miuix-ui/miuix lightColorScheme() / darkColorScheme()（Apache-2.0）
            primary = dark ? 0xFF277AF7 : 0xFF3482FF;
            onPrimary = 0xFFFFFFFF;
            primaryContainer = dark ? 0xFF2B3B54 : 0xFFEAF2FF;
            onPrimaryContainer = dark ? 0xFF99C7F1 : 0xFF3482FF;

            secondary = dark ? 0xFF505050 : 0xFFE6E6E6;
            onSecondary = dark ? 0xFFFFFFFF : 0xFF303030;
            secondaryContainer = dark ? 0xFF333333 : 0xFFF0F0F0;
            onSecondaryContainer = dark ? 0xFFD9D9D9 : 0xFF303030;

            tertiary = dark ? 0xFF4788FF : 0xFF3482FF;
            onTertiary = 0xFFFFFFFF;
            tertiaryContainer = dark ? 0xFF2B3B54 : 0xFFEAF2FF;
            onTertiaryContainer = dark ? 0xFF4788FF : 0xFF3482FF;

            error = dark ? 0xFFF12522 : 0xFFE94634;
            onError = 0xFFFFFFFF;
            errorContainer = dark ? 0xFF2E0603 : 0xFFFDF6F4;
            onErrorContainer = dark ? 0xFFFFDAD6 : 0xFF410002;

            success = dark ? 0xFF34C759 : 0xFF1F9D45;
            successContainer = dark ? 0xFF12301C : 0xFFE6F6EC;
            onSuccessContainer = dark ? 0xFFA6F0BA : 0xFF0E5A25;

            surface = dark ? 0xFF000000 : 0xFFF7F7F7;
            onSurface = dark ? 0xFFF2F2F2 : 0xFF000000;
            surfaceVariant = dark ? 0xFF242424 : 0xFFF0F0F0;
            onSurfaceVariant = dark ? 0x80FFFFFF : 0x99000000;
            surfaceDim = dark ? 0xFF000000 : 0xFFE8E8E8;
            surfaceBright = dark ? 0xFF2D2D2D : 0xFFFFFFFF;
            surfaceContainerLowest = dark ? 0xFF141414 : 0xFFFFFFFF;
            surfaceContainerLow = dark ? 0xFF1C1C1C : 0xFFFAFAFA;
            surfaceContainer = dark ? 0xFF242424 : 0xFFFFFFFF;
            surfaceContainerHigh = dark ? 0xFF292929 : 0xFFF0F0F0;
            surfaceContainerHighest = dark ? 0xFF2D2D2D : 0xFFE8E8E8;
            outline = dark ? 0xFF404040 : 0xFFD9D9D9;
            outlineVariant = dark ? 0xFF393939 : 0xFFE0E0E0;
            inverseSurface = dark ? 0xFFF2F2F2 : 0xFF242424;
            inverseOnSurface = dark ? 0xFF000000 : 0xFFFFFFFF;
        } else {
            primary = accent.at(dark ? 80 : 40);
            onPrimary = accent.at(dark ? 20 : 100);
            primaryContainer = accent.at(dark ? 30 : 90);
            onPrimaryContainer = accent.at(dark ? 90 : 10);

            secondary = secondaryPal.at(dark ? 80 : 40);
            onSecondary = secondaryPal.at(dark ? 20 : 100);
            secondaryContainer = secondaryPal.at(dark ? 30 : 90);
            onSecondaryContainer = secondaryPal.at(dark ? 90 : 10);

            tertiary = tertiaryPal.at(dark ? 80 : 40);
            onTertiary = tertiaryPal.at(dark ? 20 : 100);
            tertiaryContainer = tertiaryPal.at(dark ? 30 : 90);
            onTertiaryContainer = tertiaryPal.at(dark ? 90 : 10);

            error = errorPal.at(dark ? 80 : 40);
            onError = errorPal.at(dark ? 20 : 100);
            errorContainer = errorPal.at(dark ? 30 : 90);
            onErrorContainer = errorPal.at(dark ? 90 : 10);

            success = seedTone(148f, 0.55f, dark ? 80 : 40);
            successContainer = seedTone(148f, 0.55f, dark ? 30 : 90);
            onSuccessContainer = seedTone(148f, 0.55f, dark ? 90 : 10);

            surface = neutral.at(dark ? 6 : 98);
            onSurface = neutral.at(dark ? 90 : 10);
            surfaceVariant = neutralVariant.at(dark ? 30 : 90);
            onSurfaceVariant = neutralVariant.at(dark ? 80 : 30);
            surfaceDim = neutral.at(dark ? 6 : 87);
            surfaceBright = neutral.at(dark ? 24 : 98);
            surfaceContainerLowest = neutral.at(dark ? 4 : 100);
            surfaceContainerLow = neutral.at(dark ? 10 : 96);
            surfaceContainer = neutral.at(dark ? 12 : 94);
            surfaceContainerHigh = neutral.at(dark ? 17 : 92);
            surfaceContainerHighest = neutral.at(dark ? 22 : 90);
            outline = neutralVariant.at(dark ? 60 : 50);
            outlineVariant = neutralVariant.at(dark ? 30 : 80);
            inverseSurface = neutral.at(dark ? 90 : 20);
            inverseOnSurface = neutral.at(dark ? 20 : 95);
        }
    }

    public boolean isDark() {
        return dark;
    }

    /**
     * 两套配色在视觉上是否完全相同（逐项比较全部色 token + 明暗 + 柔光玻璃开关）。
     * 用于“同色切换”：例如跟随系统本来就在浅色、用户又点“浅色”，
     * 此时重建场景并播放整屏揭示只会闪一下，应直接跳过。
     */
    public boolean sameScheme(Theme other) {
        if (other == null || dark != other.dark || liquidGlass != other.liquidGlass) return false;
        return java.util.Arrays.equals(tokens(), other.tokens());
    }

    private int[] tokens() {
        return new int[]{
                primary, onPrimary, primaryContainer, onPrimaryContainer,
                secondary, onSecondary, secondaryContainer, onSecondaryContainer,
                tertiary, onTertiary, tertiaryContainer, onTertiaryContainer,
                error, onError, errorContainer, onErrorContainer,
                success, successContainer, onSuccessContainer,
                surface, onSurface, surfaceVariant, onSurfaceVariant, surfaceDim, surfaceBright,
                surfaceContainerLowest, surfaceContainerLow, surfaceContainer,
                surfaceContainerHigh, surfaceContainerHighest,
                outline, outlineVariant, inverseSurface, inverseOnSurface};
    }

    /** 渠道徽标：已知渠道用 secondaryContainer，未知用 surfaceVariant。 */
    public int chipBackground(boolean known) {
        return known ? secondaryContainer : surfaceContainerHighest;
    }

    public int chipText(boolean known) {
        return known ? onSecondaryContainer : onSurfaceVariant;
    }

    public static synchronized Theme get(Context context) {
        int mode = Prefs.get().themeMode();
        int colorSeed = Prefs.get().colorSeed();
        boolean dynamicPref = Prefs.get().dynamicColor();
        boolean liquid = Prefs.get().liquidGlass();
        ThemeColor preset = ThemeColor.of(colorSeed);
        // 若旧版保存的 colorSeed 是 CRYSTAL 且已关闭玻璃主题，回退到默认品牌紫，保持 M3 色板纯净。
        if (!liquid && preset.isGlass()) {
            preset = ThemeColor.PURPLE;
            colorSeed = preset.index();
        }
        boolean dark = isDarkMode(context, mode);
        boolean dynamic = !liquid && dynamicPref && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S;
        if (cached != null && cachedDark == dark && cachedDynamic == dynamic
                && cachedLiquid == liquid
                && cachedMode == mode && cachedColor == colorSeed) {
            return cached;
        }
        Palette accent;
        Palette second;
        Palette tertiary;
        Palette neutral;
        Palette neutralVariant;
        Palette error;
        boolean usedDynamic = false;
        if (dynamic) {
            Palette a = Palette.system(context, "accent1");
            Palette b = Palette.system(context, "accent2");
            Palette c = Palette.system(context, "accent3");
            Palette n = Palette.system(context, "neutral1");
            Palette nv = Palette.system(context, "neutral2");
            if (a != null && b != null && c != null && n != null && nv != null) {
                accent = a;
                second = b;
                tertiary = c;
                neutral = n;
                neutralVariant = nv;
                usedDynamic = true;
            } else {
                accent = Palette.seed(preset.hue, preset.saturation);
                second = Palette.seed(preset.secondaryHue, preset.secondarySaturation);
                tertiary = Palette.seed(preset.tertiaryHue, preset.tertiarySaturation);
                neutral = Palette.seed(preset.hue, 0.035f);
                neutralVariant = Palette.seed(preset.hue, 0.07f);
            }
        } else {
            accent = Palette.seed(preset.hue, preset.saturation);
            second = Palette.seed(preset.secondaryHue, preset.secondarySaturation);
            tertiary = Palette.seed(preset.tertiaryHue, preset.tertiarySaturation);
            neutral = Palette.seed(preset.hue, 0.035f);
            neutralVariant = Palette.seed(preset.hue, 0.07f);
        }
        error = Palette.seed(25f, 0.72f);
        cached = new Theme(dark, usedDynamic, liquid,
                liquid ? ThemeColor.CRYSTAL.label : (usedDynamic ? "莫奈取色" : preset.label),
                accent, second, tertiary, neutral, neutralVariant, error);
        cachedMode = mode;
        cachedDynamic = dynamic;
        cachedDark = dark;
        cachedLiquid = liquid;
        cachedColor = colorSeed;
        return cached;
    }

    public static void invalidate() {
        cached = null;
        cachedMode = -1;
        cachedColor = -1;
        cachedLiquid = false;
    }

    /** 设置页色板预览：用同一套 L* 逻辑生成主色。 */
    public static int swatch(ThemeColor color, boolean dark) {
        return seedTone(color.hue, color.saturation, dark ? 80f : 40f);
    }

    public static boolean isDarkMode(Context context, int mode) {
        if (mode == 1) return false;
        if (mode == 2) return true;
        int night = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return night == Configuration.UI_MODE_NIGHT_YES;
    }

    public static int alpha(int color, float alpha) {
        return Color.argb(Math.round(255 * alpha), Color.red(color), Color.green(color), Color.blue(color));
    }

    public static int blend(int from, int to, float fraction) {
        float f = Math.max(0, Math.min(1, fraction));
        return Color.rgb(
                Math.round(Color.red(from) + (Color.red(to) - Color.red(from)) * f),
                Math.round(Color.green(from) + (Color.green(to) - Color.green(from)) * f),
                Math.round(Color.blue(from) + (Color.blue(to) - Color.blue(from)) * f));
    }

    // ------------------------------------------------------------------
    // 色调板
    // ------------------------------------------------------------------

    private static final class Palette {
        private static final int[] TONES = {0, 10, 50, 100, 200, 300, 400, 500, 600, 700, 800, 900, 1000};
        private final int[] colors;
        private final double[] ls;
        private final float hue;
        private final float saturation;
        private final boolean seeded;

        private Palette(int[] colors, double[] ls, float hue, float saturation, boolean seeded) {
            this.colors = colors;
            this.ls = ls;
            this.hue = hue;
            this.saturation = saturation;
            this.seeded = seeded;
        }

        static Palette system(Context context, String family) {
            int[] found = new int[TONES.length];
            int count = 0;
            for (int tone : TONES) {
                int id = context.getResources().getIdentifier(
                        "system_" + family + "_" + tone, "color", "android");
                if (id == 0) continue;
                try {
                    found[count++] = context.getResources().getColor(id, context.getTheme());
                } catch (Throwable ignored) {
                }
            }
            if (count < 6) return null;
            int[] colors = new int[count];
            double[] ls = new double[count];
            System.arraycopy(found, 0, colors, 0, count);
            for (int i = 0; i < count; i++) ls[i] = lstar(colors[i]);
            // 按亮度排序，便于插值。
            for (int i = 0; i < count - 1; i++) {
                for (int j = i + 1; j < count; j++) {
                    if (ls[j] < ls[i]) {
                        double tl = ls[i];
                        ls[i] = ls[j];
                        ls[j] = tl;
                        int tc = colors[i];
                        colors[i] = colors[j];
                        colors[j] = tc;
                    }
                }
            }
            return new Palette(colors, ls, 0, 0, false);
        }

        static Palette seed(float hue, float saturation) {
            return new Palette(new int[0], new double[0], hue, saturation, true);
        }

        int at(double target) {
            if (seeded) return seedTone(hue, saturation, (float) target);
            if (colors.length == 0) return Color.GRAY;
            if (target <= ls[0]) return colors[0];
            if (target >= ls[ls.length - 1]) return colors[colors.length - 1];
            for (int i = 0; i < ls.length - 1; i++) {
                if (target >= ls[i] && target <= ls[i + 1]) {
                    double span = ls[i + 1] - ls[i];
                    float f = span <= 0.001 ? 0f : (float) ((target - ls[i]) / span);
                    return blend(colors[i], colors[i + 1], f);
                }
            }
            return colors[colors.length - 1];
        }
    }

    /** 用 HSL + L* 二分求解目标色调，生成与 Material 色调板相近的颜色。 */
    private static int seedTone(float hue, float saturation, float targetLstar) {
        double low = 0.0;
        double high = 1.0;
        for (int i = 0; i < 22; i++) {
            double mid = (low + high) / 2.0;
            int rgb = hsl(hue, saturation, (float) mid);
            if (lstar(rgb) < targetLstar) {
                low = mid;
            } else {
                high = mid;
            }
        }
        return hsl(hue, saturation, (float) ((low + high) / 2.0));
    }

    private static int hsl(float hue, float saturation, float lightness) {
        float h = ((hue % 360f) + 360f) % 360f / 360f;
        float s = Math.max(0f, Math.min(1f, saturation));
        float l = Math.max(0f, Math.min(1f, lightness));
        float r;
        float g;
        float b;
        if (s == 0f) {
            r = g = b = l;
        } else {
            float q = l < 0.5f ? l * (1f + s) : l + s - l * s;
            float p = 2f * l - q;
            r = hueToRgb(p, q, h + 1f / 3f);
            g = hueToRgb(p, q, h);
            b = hueToRgb(p, q, h - 1f / 3f);
        }
        return Color.rgb(Math.round(r * 255f), Math.round(g * 255f), Math.round(b * 255f));
    }

    private static float hueToRgb(float p, float q, float t) {
        float tt = t;
        if (tt < 0f) tt += 1f;
        if (tt > 1f) tt -= 1f;
        if (tt < 1f / 6f) return p + (q - p) * 6f * tt;
        if (tt < 1f / 2f) return q;
        if (tt < 2f / 3f) return p + (q - p) * (2f / 3f - tt) * 6f;
        return p;
    }

    static double lstar(int color) {
        double r = linear(Color.red(color) / 255.0);
        double g = linear(Color.green(color) / 255.0);
        double b = linear(Color.blue(color) / 255.0);
        double y = 0.2126 * r + 0.7152 * g + 0.0722 * b;
        if (y > 0.008856) return 116.0 * Math.cbrt(y) - 16.0;
        return 903.3 * y;
    }

    private static double linear(double v) {
        return v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }

    public String describe() {
        return String.format(Locale.CHINA, "%s · %s", dark ? "深色" : "浅色", colorName);
    }
}
