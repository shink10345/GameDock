package com.dsh.gamedock.util;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.util.LruCache;

import java.util.Collection;

/** 应用图标加载与内存缓存。 */
public final class AppIcons {

    /**
     * 缓存上限按字节算，而不是按条数。
     *
     * <p>同一张图标会以多种尺寸被请求（卡片 50dp、大卡 64dp、紧凑 42dp、取色 96dp），
     * 按条数限制在游戏一多时会互相挤掉，导致每次绑定重新解码；按 8 MB 计能装下
     * 几百款游戏的常用尺寸，也不会无限增长。</p>
     */
    private static final int MAX_BYTES = 8 * 1024 * 1024;

    private static final LruCache<String, Bitmap> CACHE =
            new LruCache<String, Bitmap>(MAX_BYTES) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return value.getByteCount();
                }
            };

    private AppIcons() {
    }

    public static Bitmap load(Context context, String pkg, int sizePx) {
        if (pkg == null || pkg.isEmpty() || sizePx <= 0) return null;
        String key = pkg + "@" + sizePx;
        Bitmap cached = CACHE.get(key);
        if (cached != null && !cached.isRecycled()) return cached;
        try {
            PackageManager pm = context.getPackageManager();
            Drawable drawable = pm.getApplicationIcon(pkg);
            if (drawable == null) return null;
            Bitmap bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            drawable.setBounds(0, 0, sizePx, sizePx);
            drawable.draw(canvas);
            CACHE.put(key, bitmap);
            return bitmap;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 预热图标缓存。放在构建界面的后台线程里调用，避免第一帧在主线程逐款解码
     * （PackageManager.getApplicationIcon 对未缓存的包会读磁盘）。
     */
    public static void prefetch(Context context, Collection<String> pkgs, int... sizesPx) {
        if (context == null || pkgs == null || sizesPx == null) return;
        for (String pkg : pkgs) {
            if (pkg == null || pkg.isEmpty()) continue;
            for (int size : sizesPx) {
                if (size <= 0) continue;
                load(context, pkg, size);
            }
        }
    }

    public static void clear() {
        CACHE.evictAll();
    }
}
