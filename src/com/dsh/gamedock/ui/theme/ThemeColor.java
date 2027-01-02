package com.dsh.gamedock.ui.theme;

/** 内置 Google Material 3 色调种子；莫奈取色由系统壁纸提供，不在此枚举。 */
public enum ThemeColor {

    PURPLE("品牌紫", 262f, 0.46f, 262f, 0.18f, 322f, 0.32f),
    BLUE("湖蓝", 215f, 0.50f, 215f, 0.18f, 190f, 0.30f),
    CYAN("青绿", 178f, 0.45f, 178f, 0.18f, 202f, 0.30f),
    GREEN("森林", 145f, 0.42f, 145f, 0.16f, 92f, 0.30f),
    AMBER("琥珀", 70f, 0.55f, 70f, 0.20f, 35f, 0.35f),
    CORAL("珊瑚", 25f, 0.58f, 25f, 0.22f, 350f, 0.35f),
    ROSE("玫瑰", 350f, 0.45f, 350f, 0.18f, 315f, 0.32f),
    INDIGO("靛蓝", 242f, 0.45f, 242f, 0.18f, 282f, 0.30f),
    CRYSTAL("Miuix 澎湃玻璃", 217f, 0.85f, 217f, 0.16f, 217f, 0.30f);

    public final String label;
    public final float hue;
    public final float saturation;
    public final float secondaryHue;
    public final float secondarySaturation;
    public final float tertiaryHue;
    public final float tertiarySaturation;

    ThemeColor(String label, float hue, float saturation,
               float secondaryHue, float secondarySaturation,
               float tertiaryHue, float tertiarySaturation) {
        this.label = label;
        this.hue = hue;
        this.saturation = saturation;
        this.secondaryHue = secondaryHue;
        this.secondarySaturation = secondarySaturation;
        this.tertiaryHue = tertiaryHue;
        this.tertiarySaturation = tertiarySaturation;
    }

    public static ThemeColor of(int index) {
        ThemeColor[] values = values();
        if (index < 0 || index >= values.length) return PURPLE;
        return values[index];
    }

    public int index() {
        return ordinal();
    }

    /** 是否为独立的「柔光玻璃」主题色彩。 */
    public boolean isGlass() {
        return this == CRYSTAL;
    }
}
