package com.dsh.gamedock.util;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.util.LruCache;
import android.util.Size;
import android.widget.ImageView;

import com.dsh.gamedock.data.Screenshots;

import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 本地截图缩略图与全屏大图：内存 LRU 缓存 + 后台线程解码。 */
public final class ShotThumbs {

    private static final Object LOCK = new Object();
    private static final ExecutorService IO = Executors.newFixedThreadPool(2);
    private static LruCache<String, Bitmap> cache;

    private ShotThumbs() {
    }

    private static LruCache<String, Bitmap> cache() {
        synchronized (LOCK) {
            if (cache == null) {
                int maxKb = (int) (Runtime.getRuntime().maxMemory() / 1024 / 8);
                cache = new LruCache<String, Bitmap>(maxKb) {
                    @Override
                    protected int sizeOf(String key, Bitmap value) {
                        return Math.max(1, value.getByteCount() / 1024);
                    }
                };
            }
            return cache;
        }
    }

    public static void clear() {
        synchronized (LOCK) {
            cache().evictAll();
        }
    }

    /** 只查缓存，不触发解码；翻页交接时用。 */
    public static Bitmap peek(long id, int maxPx) {
        return cache().get(id + "@full" + maxPx);
    }

    /** 同步取缩略图（后台线程调用）。 */
    public static Bitmap get(Context context, Screenshots.Shot shot, int px) {
        String key = shot.id + "@" + px;
        Bitmap cached = cache().get(key);
        if (cached != null) return cached;
        Bitmap bitmap = null;
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                bitmap = context.getContentResolver().loadThumbnail(shot.uri(), new Size(px, px), null);
            } else {
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(shot.path, options);
                int sample = 1;
                while (options.outWidth / (sample * 2) >= px) sample *= 2;
                options.inJustDecodeBounds = false;
                options.inSampleSize = sample;
                bitmap = BitmapFactory.decodeFile(shot.path, options);
            }
        } catch (Throwable ignored) {
            bitmap = null;
        }
        if (bitmap != null) cache().put(key, bitmap);
        return bitmap;
    }

    /** 全屏大图：按最长边采样（后台线程调用）。 */
    public static Bitmap getFull(Context context, Screenshots.Shot shot, int maxPx) {
        String key = shot.id + "@full" + maxPx;
        Bitmap cached = cache().get(key);
        if (cached != null) return cached;
        Bitmap bitmap = null;
        try (InputStream in = context.getContentResolver().openInputStream(shot.uri())) {
            if (in != null) {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeStream(in, null, bounds);
                int sample = 1;
                while (bounds.outWidth / (sample * 2) >= maxPx
                        || bounds.outHeight / (sample * 2) >= maxPx) {
                    sample *= 2;
                }
                try (InputStream in2 = context.getContentResolver().openInputStream(shot.uri())) {
                    BitmapFactory.Options options = new BitmapFactory.Options();
                    options.inSampleSize = sample;
                    bitmap = BitmapFactory.decodeStream(in2, null, options);
                }
            }
        } catch (Throwable ignored) {
            bitmap = null;
        }
        if (bitmap != null) cache().put(key, bitmap);
        return bitmap;
    }

    /** 异步加载缩略图；仅当 ImageView 仍挂着同一任务时才解码并显示，避免快速滚动浪费解码与视图泄漏。 */
    public static void load(ImageView view, Screenshots.Shot shot, int px) {
        final String key = shot.id + "@" + px;
        view.setTag(key);
        Bitmap cached = cache().get(key);
        if (cached != null) {
            view.setImageBitmap(cached);
            return;
        }
        view.setImageDrawable(null);
        final Context app = view.getContext().getApplicationContext();
        final java.lang.ref.WeakReference<ImageView> ref = new java.lang.ref.WeakReference<>(view);
        IO.execute(() -> {
            ImageView target = ref.get();
            if (target == null || !key.equals(target.getTag())) return;
            final Bitmap bitmap = get(app, shot, px);
            if (bitmap == null) return;
            target = ref.get();
            if (target == null || !key.equals(target.getTag())) return;
            final ImageView viewRef = target;
            viewRef.post(() -> {
                if (key.equals(viewRef.getTag())) viewRef.setImageBitmap(bitmap);
            });
        });
    }
}
