package com.rootterm.fm;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.util.Locale;

/**
 * 极简 FileProvider（不依赖 AndroidX），给「分享文件」用。
 *
 * <p>Android 7+ 直接分享 {@code file://} 会抛 FileUriExposedException，
 * 所以要用 content:// 并给目标 App 授予读权限。</p>
 *
 * <p>URI 形如 {@code content://com.rootterm.fm.share/f?p=<encode 过的绝对路径>}：
 * 路径编码在 query 里，进程被杀了也能解析（不依赖内存表）。</p>
 */
public class ShareProvider extends ContentProvider {

    public static final String AUTHORITY = "com.rootterm.fm.share";

    /** 构造一个可分享的 content:// URI。 */
    public static Uri uriFor(File f) {
        return Uri.parse("content://" + AUTHORITY + "/f?p=" + Uri.encode(f.getAbsolutePath()));
    }

    /** 按扩展名猜 MIME，猜不到给 application/octet-stream。 */
    public static String mimeOf(String name) {
        try {
            if (name != null) {
                int dot = name.lastIndexOf('.');
                if (dot >= 0 && dot < name.length() - 1) {
                    String ext = name.substring(dot + 1).toLowerCase(Locale.ROOT);
                    String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
                    if (m != null && m.length() > 0) {
                        return m;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return "application/octet-stream";
    }

    private File resolve(Uri uri) {
        if (uri == null) {
            return null;
        }
        String p = null;
        try {
            p = uri.getQueryParameter("p");
        } catch (Throwable ignored) {
        }
        if (p == null || p.length() == 0) {
            return null;
        }
        File f = new File(p);
        return f.exists() ? f : null;
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode)
            throws java.io.FileNotFoundException {
        File f = resolve(uri);
        if (f == null) {
            throw new java.io.FileNotFoundException(String.valueOf(uri));
        }
        int m = ParcelFileDescriptor.MODE_READ_ONLY;
        if (mode != null && mode.contains("w")) {
            m = ParcelFileDescriptor.MODE_READ_WRITE;
        }
        return ParcelFileDescriptor.open(f, m);
    }

    @Override
    public String getType(Uri uri) {
        File f = resolve(uri);
        return mimeOf(f == null ? null : f.getName());
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        File f = resolve(uri);
        if (f == null) {
            return null;
        }
        String[] cols = projection != null ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor c = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) {
                row[i] = f.getName();
            } else if (OpenableColumns.SIZE.equals(cols[i])) {
                row[i] = f.length();
            } else {
                row[i] = null;
            }
        }
        c.addRow(row);
        return c;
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
}
