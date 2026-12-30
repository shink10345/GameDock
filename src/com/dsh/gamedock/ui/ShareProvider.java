package com.dsh.gamedock.ui;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.Arrays;

/** 只读分享提供者：把 cache 目录里的报告长图以 content:// 暴露给系统分享。 */
public final class ShareProvider extends ContentProvider {

    private static final String[] DEFAULT_COLUMNS = {
            OpenableColumns.DISPLAY_NAME,
            OpenableColumns.SIZE
    };

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        File file;
        try {
            file = resolveFile(uri);
        } catch (FileNotFoundException e) {
            return null;
        }
        if (!file.isFile()) return null;
        String[] req = (projection == null || projection.length == 0)
                ? DEFAULT_COLUMNS : projection;
        String[] cols = new String[req.length];
        Object[] vals = new Object[req.length];
        int count = 0;
        for (String col : req) {
            if (OpenableColumns.DISPLAY_NAME.equals(col)) {
                cols[count] = OpenableColumns.DISPLAY_NAME;
                vals[count] = file.getName();
                count++;
            } else if (OpenableColumns.SIZE.equals(col)) {
                cols[count] = OpenableColumns.SIZE;
                vals[count] = file.length();
                count++;
            }
        }
        MatrixCursor cursor = new MatrixCursor(Arrays.copyOf(cols, count), 1);
        cursor.addRow(Arrays.copyOf(vals, count));
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        String name = uri == null ? null : uri.getLastPathSegment();
        if (name != null && (name.toLowerCase(java.util.Locale.ROOT).endsWith(".jpg")
                || name.toLowerCase(java.util.Locale.ROOT).endsWith(".jpeg"))) {
            return "image/jpeg";
        }
        return "image/png";
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (mode != null && (mode.contains("w") || mode.contains("t"))) {
            throw new SecurityException("ShareProvider is read-only");
        }
        File file = resolveFile(uri);
        if (!file.isFile()) throw new FileNotFoundException(uri.getLastPathSegment());
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    private File resolveFile(Uri uri) throws FileNotFoundException {
        if (uri == null || getContext() == null) throw new FileNotFoundException();
        String name = uri.getLastPathSegment();
        if (name == null || name.isEmpty() || name.contains("/") || name.contains("\\")
                || name.contains("..")) {
            throw new FileNotFoundException("invalid segment");
        }
        File cacheDir = getContext().getCacheDir();
        File file = new File(cacheDir, name);
        try {
            String base = cacheDir.getCanonicalPath();
            String target = file.getCanonicalPath();
            if (!target.startsWith(base + File.separator)) {
                throw new FileNotFoundException("path outside cache");
            }
        } catch (IOException e) {
            throw new FileNotFoundException(name);
        }
        return file;
    }
}
