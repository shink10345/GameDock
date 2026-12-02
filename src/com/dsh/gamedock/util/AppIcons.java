package com.dsh.gamedock.util;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.util.LruCache;

/** 应用图标加载与内存缓存。 */
public final class AppIcons {

    private static final LruCache<String, Bitmap> CACHE = new LruCache<>(96);

    private AppIcons() {
    }

    public static Bitmap load(Context context, String pkg, int sizePx) {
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

    public static void clear() {
        CACHE.evictAll();
    }
}
