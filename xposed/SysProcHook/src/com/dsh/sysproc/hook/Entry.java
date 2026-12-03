package com.dsh.sysproc.hook;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 系统进程桥（LSPosed 模块）。
 *
 * <p>只在 {@code system_server} 中加载：把游戏坞的公开 {@code ActivityManager} 调用
 * 临时提升为系统身份，从而拿到「全部用户进程 + 真实内存」。</p>
 */
public final class Entry implements IXposedHookLoadPackage {

    static final String TAG = "SysProcBridge";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!"android".equals(lpparam.packageName)) return;
        XposedBridge.log("[" + TAG + "] attached to system_server");
        AmsHook.install(lpparam.classLoader);
    }
}
