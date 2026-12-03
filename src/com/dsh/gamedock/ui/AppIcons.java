package com.dsh.gamedock.ui;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

import com.dsh.gamedock.data.Prefs;
import com.dsh.gamedock.ui.theme.ThemeColor;

/**
 * 桌面图标跟随配色：8 个内置色 + 莫奈对应 9 个 launcher activity-alias。
 * 只保留一个 alias 处于 enabled，应用内 MainActivity 始终可用。
 */
public final class AppIcons {

    private static final String[] ALIASES = {
            ".ui.LauncherPurple",
            ".ui.LauncherBlue",
            ".ui.LauncherCyan",
            ".ui.LauncherGreen",
            ".ui.LauncherAmber",
            ".ui.LauncherCoral",
            ".ui.LauncherRose",
            ".ui.LauncherIndigo",
            ".ui.LauncherMonet"
    };
    private static final String MONET = ".ui.LauncherMonet";

    private AppIcons() {
    }

    public static void sync(Context context) {
        boolean monet = Prefs.get().dynamicColor()
                && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S;
        apply(context, monet, Prefs.get().colorSeed());
    }

    public static ComponentName componentFor(Context context, boolean monet, int colorIndex) {
        ThemeColor color = ThemeColor.of(colorIndex);
        String selected = monet ? MONET : ALIASES[Math.min(color.index(), ALIASES.length - 2)];
        return component(context.getPackageName(), selected);
    }

    public static void enable(Context context, boolean monet, int colorIndex) {
        ComponentName chosen = componentFor(context, monet, colorIndex);
        PackageManager pm = context.getPackageManager();
        if (pm.getComponentEnabledSetting(chosen) != PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
            pm.setComponentEnabledSetting(chosen,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP);
        }
    }

    public static void apply(Context context, boolean monet, int colorIndex) {
        ThemeColor color = ThemeColor.of(colorIndex);
        String selected = monet ? MONET : ALIASES[Math.min(color.index(), ALIASES.length - 2)];
        PackageManager pm = context.getPackageManager();
        String pkg = context.getPackageName();
        ComponentName chosen = componentFor(context, monet, colorIndex);

        // 先启用目标，再关闭其余，避免桌面短暂没有入口。
        if (pm.getComponentEnabledSetting(chosen) != PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
            pm.setComponentEnabledSetting(chosen,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP);
        }
        for (String name : ALIASES) {
            if (name.equals(selected)) continue;
            ComponentName component = component(pkg, name);
            if (pm.getComponentEnabledSetting(component)
                    != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                pm.setComponentEnabledSetting(component,
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP);
            }
        }
    }

    private static ComponentName component(String pkg, String name) {
        return new ComponentName(pkg, pkg + name);
    }
}
