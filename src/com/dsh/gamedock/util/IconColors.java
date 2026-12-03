package com.dsh.gamedock.util;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.util.LruCache;

import com.dsh.gamedock.ui.theme.Theme;

/**
 * 从应用图标提取主题色，用于首页“常玩”大卡背景。
 *
 * <p>取色不追求精确品牌色：按 12 个色相桶累计“饱和度 × 明度”权重，取最强桶的
 * 平均色相/饱和度，再把明度压到适合白字的范围，避免亮色图标导致文字看不清。</p>
 */
public final class IconColors {

    private static final int BUCKETS = 12;
    private static final LruCache<String, int[]> CACHE = new LruCache<>(64);

    private IconColors() {
    }

    /** 返回 {渐变起点, 渐变终点, 前景色}。 */
    public static int[] of(Context context, String pkg, long versionCode, Theme theme) {
        String key = pkg + "@" + versionCode + "@" + theme.dark + "-" + theme.primary;
        int[] cached = CACHE.get(key);
        if (cached != null) return cached;
        int[] colors = null;
        Bitmap bitmap = AppIcons.load(context, pkg, 96);
        if (bitmap != null) colors = extract(bitmap);
        if (colors == null) {
            colors = new int[]{theme.primaryContainer, theme.tertiaryContainer, theme.onPrimaryContainer};
        }
        CACHE.put(key, colors);
        return colors;
    }

    private static int[] extract(Bitmap bitmap) {
        int w = bitmap.getWidth();
        int h = bitmap.getHeight();
        if (w <= 0 || h <= 0) return null;
        int step = Math.max(1, Math.min(w, h) / 32);
        double[] weight = new double[BUCKETS];
        double[] sumCos = new double[BUCKETS];
        double[] sumSin = new double[BUCKETS];
        double[] sumSat = new double[BUCKETS];
        double[] sumVal = new double[BUCKETS];
        double total = 0;
        float[] hsv = new float[3];
        for (int y = 0; y < h; y += step) {
            for (int x = 0; x < w; x += step) {
                int color = bitmap.getPixel(x, y);
                if (Color.alpha(color) < 160) continue;
                Color.colorToHSV(color, hsv);
                // 跳过近白/近黑/灰，图标底色和描边不参与取色。
                if (hsv[1] < 0.18f || hsv[2] < 0.12f) continue;
                int bucket = (int) (hsv[0] / (360f / BUCKETS)) % BUCKETS;
                double wgt = 0.35 + hsv[1] * (0.5 + hsv[2] * 0.5);
                weight[bucket] += wgt;
                double rad = Math.toRadians(hsv[0]);
                sumCos[bucket] += Math.cos(rad) * wgt;
                sumSin[bucket] += Math.sin(rad) * wgt;
                sumSat[bucket] += hsv[1] * wgt;
                sumVal[bucket] += hsv[2] * wgt;
                total += wgt;
            }
        }
        if (total <= 0) return null;
        int best = 0;
        for (int i = 1; i < BUCKETS; i++) {
            if (weight[i] > weight[best]) best = i;
        }
        double hue = Math.toDegrees(Math.atan2(sumSin[best], sumCos[best]));
        if (hue < 0) hue += 360;
        float sat = clamp((float) (sumSat[best] / weight[best]) * 0.95f, 0.42f, 0.90f);
        float val = clamp((float) (sumVal[best] / weight[best]) * 0.62f, 0.30f, 0.52f);
        float startHue = (float) hue;
        float endHue = (float) ((hue + 24) % 360);
        int start = Color.HSVToColor(new float[]{startHue, sat, val});
        int end = Color.HSVToColor(new float[]{endHue, sat * 0.85f, Math.max(0.22f, val * 0.78f)});
        int on = luminance(start) > 0.55f ? 0xFF1B1B1F : 0xFFFFFFFF;
        return new int[]{start, end, on};
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static float luminance(int color) {
        float r = Color.red(color) / 255f;
        float g = Color.green(color) / 255f;
        float b = Color.blue(color) / 255f;
        return 0.2126f * r + 0.7152f * g + 0.0722f * b;
    }
}
