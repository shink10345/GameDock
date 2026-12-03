package de.robv.android.xposed;
/** 编译期占位：运行时由 LSPosed 框架提供。 */
public abstract class XC_MethodHook {
    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {}
    protected void afterHookedMethod(MethodHookParam param) throws Throwable {}

    public static final class Unhook {
        public void unhook() {}
    }

    public static final class MethodHookParam {
        public Object thisObject;
        public Object[] args;
        private Object result;
        private Throwable throwable;
        private java.util.HashMap<String, Object> extras;

        public Object getResult() { return result; }
        public void setResult(Object result) { this.result = result; }
        public Throwable getThrowable() { return throwable; }
        public void setThrowable(Throwable throwable) { this.throwable = throwable; }
        public boolean hasThrowable() { return throwable != null; }

        public Object getObjectExtra(String key) {
            return extras == null ? null : extras.get(key);
        }

        public void setObjectExtra(String key, Object value) {
            if (extras == null) extras = new java.util.HashMap<>();
            if (value == null) extras.remove(key); else extras.put(key, value);
        }
    }
}
