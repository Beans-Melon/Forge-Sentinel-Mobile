package com.codelinecore.forgesentinel;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Minimal ContentProvider for serving downloaded update APKs to the Android package installer
 * without requiring external AndroidX dependencies.
 */
public final class ApkFileProvider extends ContentProvider {
    static final String AUTHORITY_SUFFIX = ".apkprovider";
    private static final String APK_MIME = "application/vnd.android.package-archive";

    static Uri uriForUpdateApk(String packageName, String fileName) {
        return new Uri.Builder()
                .scheme("content")
                .authority(packageName + AUTHORITY_SUFFIX)
                .appendPath("updates")
                .appendPath(fileName)
                .build();
    }

    static Uri uriForEvidenceFile(String packageName, String eventFolder, String fileName) {
        return new Uri.Builder()
                .scheme("content")
                .authority(packageName + AUTHORITY_SUFFIX)
                .appendPath("intruder_evidence")
                .appendPath(eventFolder)
                .appendPath(fileName)
                .build();
    }

    static Uri uriForScanFile(String packageName, String fileName) {
        return new Uri.Builder()
                .scheme("content")
                .authority(packageName + AUTHORITY_SUFFIX)
                .appendPath("scans")
                .appendPath(fileName)
                .build();
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        File file = resolveApkFile(uri);
        String[] cols = projection != null ? projection : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor cursor = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) {
                row[i] = file != null ? file.getName() : "update.apk";
            } else if (OpenableColumns.SIZE.equals(cols[i])) {
                row[i] = file != null && file.exists() ? file.length() : 0L;
            }
        }
        cursor.addRow(row);
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        String path = uri != null ? uri.getPath() : null;
        if (path != null) {
            if (path.endsWith(".pdf")) return "application/pdf";
            if (path.endsWith(".jpg") || path.endsWith(".jpeg")) return "image/jpeg";
            if (path.endsWith(".png")) return "image/png";
            if (path.endsWith(".mp4")) return "video/mp4";
            if (path.endsWith(".txt")) return "text/plain";
        }
        return APK_MIME;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        java.util.List<String> segs = uri != null ? uri.getPathSegments() : null;
        boolean isScan = segs != null && segs.size() == 2 && "scans".equals(segs.get(0));
        if (!isScan && !"r".equals(mode)) {
            throw new SecurityException("Read-only provider");
        }
        File file = resolveApkFile(uri);
        if (file == null) {
            throw new FileNotFoundException("File not found");
        }
        if (isScan && mode != null && mode.contains("w")) {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode));
        }
        if (!file.exists()) {
            throw new FileNotFoundException("File not found");
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    private File resolveApkFile(Uri uri) {
        if (getContext() == null || uri == null) return null;
        java.util.List<String> segs = uri.getPathSegments();
        if (segs == null || segs.isEmpty()) return null;
        for (String s : segs) {
            if (s.contains("..") || s.contains("/")) return null;
        }
        if (segs.size() == 2 && "updates".equals(segs.get(0)) && segs.get(1).endsWith(".apk")) {
            return new File(new File(getContext().getCacheDir(), "updates"), segs.get(1));
        }
        if (segs.size() == 3 && "intruder_evidence".equals(segs.get(0))) {
            File base = new File(new File(getContext().getFilesDir(), "intruder_evidence"), segs.get(1));
            return new File(base, segs.get(2));
        }
        if (segs.size() == 2 && "scans".equals(segs.get(0))) {
            return new File(new File(getContext().getFilesDir(), "scans"), segs.get(1));
        }
        return null;
    }
}
