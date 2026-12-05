package com.dsh.gamedock.util;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/** 用户手动指定的封面：存在 App 私有目录，优先级高于自动检索的封面。 */
public final class CoverStore {

    private CoverStore() {
    }

    private static File file(Context context, String pkg) {
        File dir = new File(context.getFilesDir(), "covers");
        if (!dir.exists() && !dir.mkdirs()) {
            return new File(context.getFilesDir(), "covers.bin");
        }
        return new File(dir, pkg + ".jpg");
    }

    public static boolean has(Context context, String pkg) {
        return pkg != null && !pkg.isEmpty() && file(context, pkg).isFile();
    }

    public static Bitmap load(Context context, String pkg) {
        if (!has(context, pkg)) return null;
        try {
            String path = file(context, pkg).getAbsolutePath();
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, bounds);
            int sample = 1;
            while (bounds.outWidth / (sample * 2) >= 720
                    && bounds.outHeight / (sample * 2) >= 720) {
                sample *= 2;
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            return BitmapFactory.decodeFile(path, options);
        } catch (Throwable t) {
            return null;
        }
    }

    public static boolean save(Context context, String pkg, Uri uri) {
        if (pkg == null || pkg.isEmpty() || uri == null) return false;
        try (InputStream in = context.getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(file(context, pkg))) {
            if (in == null) return false;
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static void clear(Context context, String pkg) {
        if (pkg != null && !pkg.isEmpty()) {
            //noinspection ResultOfMethodCallIgnored
            file(context, pkg).delete();
        }
    }
}
