package com.contour.router;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/** Serves files from the app's external files dir so they can be shared with a content:// URI. */
public class FileShareProvider extends ContentProvider {

    public static final String AUTHORITY = "com.contour.router.files";

    public static Uri uriFor(File f) {
        return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(f.getName()).build();
    }

    private File fileFor(Uri u) {
        String name = u.getLastPathSegment();
        if (name == null || name.isEmpty() || name.equals(".") || name.equals("..")) {
            return null;
        }
        File base = getContext().getExternalFilesDir(null);
        if (base == null) return null;
        File file = new File(base, name);
        if (!name.equals(file.getName())) return null;
        return file;
    }

    @Override public boolean onCreate() { return true; }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File file = fileFor(uri);
        if (file == null || !file.isFile()) throw new FileNotFoundException("Invalid file");
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        File f = fileFor(uri);
        MatrixCursor c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        if (f != null && f.isFile()) c.addRow(new Object[]{f.getName(), f.length()});
        return c;
    }

    @Override public String getType(Uri uri) {
        File f = fileFor(uri);
        if (f == null) return null;
        String n = f.getName().toLowerCase(java.util.Locale.US);
        if (n.endsWith(".txt")) return "text/plain";
        if (n.endsWith(".log")) return "text/plain";
        return "application/zip";
    }

    @Override public Uri insert(Uri uri, ContentValues values) { return null; }

    @Override public int delete(Uri uri, String selection, String[] args) { return 0; }

    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { return 0; }
}
