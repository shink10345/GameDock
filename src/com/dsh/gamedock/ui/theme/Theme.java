package com.dsh.gamedock.ui.theme;

import android.content.Context;
import android.content.res.Configuration;

import com.dsh.gamedock.data.Prefs;

/**
 * 纯 Miuix 通知与后台组件配色令牌（供系统通知、小组件等纯 Java 模块读取，不含原生 Material 3 主题逻辑）。
 */
public final class Theme {

    private static final int[] SEED_LIGHT = {
            0xFF3482FF, // 澎湃蓝（默认）
            0xFF2EB85C, // 森林绿
            0xFF7C4DFF, // 星云紫
            0xFFE59900, // 琥珀金
            0xFFFF5722, // 珊瑚橙
            0xFFE91E63, // 蔷薇粉
            0xFF00A8C6, // 海蓝青
    };

    private static final int[] SEED_DARK = {
            0xFF277AF7, // 澎湃蓝
            0xFF36D167, // 森林绿
            0xFF9E7BFF, // 星云紫
            0xFFFFB21D, // 琥珀金
            0xFFFF7043, // 珊瑚橙
            0xFFF06292, // 蔷薇粉
            0xFF26C6DA, // 海蓝青
    };

    public final boolean dark;
    public final int primary;

    private static Theme cached;
    private static int cachedMode = -1;
    private static int cachedSeed = -1;
    private static boolean cachedDark;

    private Theme(boolean dark, int primary) {
        this.dark = dark;
        this.primary = primary;
    }

    public boolean isDark() {
        return dark;
    }

    public static synchronized Theme get(Context context) {
        int mode = Prefs.get().themeMode();
        int seed = Prefs.get().colorSeed();
        boolean dark = isDarkMode(context, mode);
        if (cached != null && cachedMode == mode && cachedSeed == seed && cachedDark == dark) {
            return cached;
        }
        int[] palette = dark ? SEED_DARK : SEED_LIGHT;
        int idx = (seed >= 0 && seed < palette.length) ? seed : 0;
        cached = new Theme(dark, palette[idx]);
        cachedMode = mode;
        cachedSeed = seed;
        cachedDark = dark;
        return cached;
    }

    public static synchronized void invalidate() {
        cached = null;
    }

    public static boolean isDarkMode(Context context, int mode) {
        if (mode == 1) return false;
        if (mode == 2) return true;
        int mask = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mask == Configuration.UI_MODE_NIGHT_YES;
    }
}
