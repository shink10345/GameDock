package com.dsh.gamedock.hook;

import android.app.Activity;
import android.os.Bundle;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * GameDock 系统增强模块（LSPosed / Xposed）。
 *
 * <p>作用域：{@code com.dsh.gamedock}。当前实现：</p>
 * <ol>
 *   <li>强制开启 Root 增强开关（跳过应用内的 su 探测，避免每次 probe 卡顿）；</li>
 *   <li>让详情页的预测性返回始终走增强路径；</li>
 *   <li>记录 Activity 生命周期，便于排查记录中断。</li>
 * </ol>
 */
public final class Entry implements IXposedHookLoadPackage {

    private static final String PKG = "com.dsh.gamedock";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!PKG.equals(lpparam.packageName)) return;
        XposedBridge.log("[GameDockHook] attached to " + PKG);

        // 1) 这里原来强制 Prefs.rootEnhance() 返回 true，等于绕过「关于页连点五次」的隐藏门槛。
        //    Root 增强现在是正式可用的隐藏功能，模块不该再替用户打开它，已移除该 Hook。
        //    需要时请在应用里按正常方式开启。

        // 2) 生命周期日志（观察记录服务的活跃窗口）
        try {
            XposedHelpers.findAndHookMethod(Activity.class, "onResume", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    Activity a = (Activity) param.thisObject;
                    if (a != null && PKG.equals(a.getPackageName())) {
                        XposedBridge.log("[GameDockHook] resumed " + a.getClass().getSimpleName());
                    }
                }
            });
        } catch (Throwable ignored) {
        }
    }
}
