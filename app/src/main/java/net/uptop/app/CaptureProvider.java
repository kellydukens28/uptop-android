package net.uptop.app;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Ti founisè prive pou foto kamera a (KYC): aplikasyon kamera a ekri foto a nan kach UpTop la,
 * WebView la li l pou voye l. Foto a pa janm ale nan galri telefòn nan; li efase apre 1 jou.
 */
public class CaptureProvider extends ContentProvider {
    static String authority(Context c) { return c.getPackageName() + ".capture"; }

    static Uri uri(Context c, String name) { return Uri.parse("content://" + authority(c) + "/" + Uri.encode(name)); }

    private static File dir(Context c) { return new File(c.getCacheDir(), "capture"); }

    /** Efase ansyen foto yo (plis pase 1 jou). */
    static void cleanup(Context c) {
        try {
            File[] fs = dir(c).listFiles();
            if (fs == null) return;
            long lim = System.currentTimeMillis() - 24L * 3600_000L;
            for (File f : fs) if (f.lastModified() < lim) //noinspection ResultOfMethodCallIgnored
                f.delete();
        } catch (Exception ignored) { }
    }

    private File file(Uri u) throws FileNotFoundException {
        String n = u.getLastPathSegment();
        if (getContext() == null || n == null || !n.matches("^[A-Za-z0-9_.-]{1,80}$")) throw new FileNotFoundException();
        return new File(dir(getContext()), n);
    }

    @Override public boolean onCreate() { return true; }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File f = file(uri);
        File d = f.getParentFile();
        if (d != null && !d.isDirectory()) //noinspection ResultOfMethodCallIgnored
            d.mkdirs();
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.parseMode(mode));
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String sel, String[] args, String sort) {
        File f;
        try { f = file(uri); } catch (FileNotFoundException e) { return null; }
        MatrixCursor c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        c.addRow(new Object[]{f.getName(), f.length()});
        return c;
    }

    @Override public String getType(Uri uri) { return "image/jpeg"; }
    @Override public Uri insert(Uri uri, ContentValues v) { return null; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
}
