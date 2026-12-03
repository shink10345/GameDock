package com.dsh.gamedock.ui.theme;

import android.graphics.Color;

/**
 * 背景取色：把图标主色规整成 M3 容器色，而不是直接混色。
 *
 * <p>做法：转到 HSV，保留色相；饱和度限幅（深色 0.16–0.34、浅色 0.10–0.26）；
 * 明度按主题锁定（深色 ≈ 0.24、浅色 ≈ 0.90）；最后向容器色混 18% 保持同族。</p>
 */
public final class Tint {

    private Tint() {
    }

    public static int of(int argb, Theme theme) {
        float[] hsv = new float[3];
        Color.colorToHSV(argb, hsv);
        boolean dark = theme.dark;
        float sat = hsv[1];
        sat = Math.max(dark ? 0.16f : 0.10f, Math.min(dark ? 0.34f : 0.26f, sat * 0.55f));
        float val = dark ? 0.24f : 0.90f;
        int base = Color.HSVToColor(new float[]{hsv[0], sat, val});
        int container = dark ? theme.surfaceContainerHigh : theme.surfaceContainerLowest;
        return Theme.blend(container, base, dark ? 0.80f : 0.72f);
    }
}
