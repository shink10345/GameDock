package de.robv.android.xposed;
/** 编译期占位。 */
public final class XposedHelpers {
    public static Class<?> findClass(String name, ClassLoader loader) { return null; }
    public static XC_MethodHook.Unhook findAndHookMethod(Class<?> clazz, String method,
            Object... args) { return null; }
    public static XC_MethodHook.Unhook findAndHookMethod(String clazz, ClassLoader loader,
            String method, Object... args) { return null; }
}
