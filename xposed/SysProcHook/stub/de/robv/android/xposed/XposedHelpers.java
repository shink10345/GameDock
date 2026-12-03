package de.robv.android.xposed;
/** 编译期占位：运行时由 LSPosed 框架提供。 */
public final class XposedHelpers {
    public static Class<?> findClass(String name, ClassLoader loader) { return null; }

    public static XC_MethodHook.Unhook findAndHookMethod(Class<?> clazz, String method,
            Object... args) { return null; }

    public static XC_MethodHook.Unhook findAndHookMethod(String clazz, ClassLoader loader,
            String method, Object... args) { return null; }

    public static Object callStaticMethod(Class<?> clazz, String method, Object... args) { return null; }
    public static Object callMethod(Object obj, String method, Object... args) { return null; }
    public static Object getObjectField(Object obj, String field) { return null; }
    public static void setObjectField(Object obj, String field, Object value) { }
    public static Object getStaticObjectField(Class<?> clazz, String field) { return null; }
}
