package dev.zhimo.ime;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import java.io.*;

/** Synthetic cross-UID writer. The host installs two test-only packages on disposable AVDs. */
public final class CacheWriteSource extends ContentProvider {
    static final String WX = "com.tencent.mm", DY = "com.ss.android.ugc.aweme", QA = "dev.zhimo.ime.test";
    @Override public boolean onCreate() { return true; }

    @Override public Bundle call(String method, String name, Bundle args) {
        if (getContext().getPackageManager().checkSignatures(Binder.getCallingUid(), android.os.Process.myUid())
                != android.content.pm.PackageManager.SIGNATURE_MATCH) throw new SecurityException();
        String run = args.getString("run", "");
        if (!run.matches("[0-9a-f]{32}") || name == null || !name.matches("[a-z]+"))
            throw new IllegalArgumentException("expected fixture name");
        long identity = Binder.clearCallingIdentity();
        try {
            if (Build.VERSION.SDK_INT >= 29) return sharedRow(method, name, run, args);
            return legacyFile(method, name, run, args);
        } catch (IOException ex) { throw new IllegalStateException(ex); }
        finally { Binder.restoreCallingIdentity(identity); }
    }

    private Bundle sharedRow(String method, String name, String run, Bundle args) throws IOException {
        Context c = getContext();
        ContentResolver resolver = c.getContentResolver();
        SharedPreferences refs = c.getSharedPreferences("fixture-rows", 0);
        String key = run + name;
        String previous = refs.getString(key, null);
        Uri row = previous == null ? null : Uri.parse(previous);
        if ("remove".equals(method)) {
            if (row != null) resolver.delete(row, null, null);
            refs.edit().remove(key).commit();
            return Bundle.EMPTY;
        }
        if (!"write".equals(method)) throw new IllegalArgumentException(method);
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.IS_PENDING, 1);
        if (row == null) {
            // The control publishes in a known directory, and the genuine source publishes in a neutral one.
            values.put(MediaStore.Images.Media.RELATIVE_PATH, QA.equals(c.getPackageName())
                    ? "Pictures/WeiXin/" : "Pictures/ZhimoCacheWriteQA/");
            values.put(MediaStore.Images.Media.DISPLAY_NAME, "zhimo-" + run + "-" + name + ".jpg");
            values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            row = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
            if (row == null) throw new IOException("cannot create media fixture row");
            refs.edit().putString(key, row.toString()).commit();
        } else if (resolver.update(row, values, null, null) != 1) throw new IOException("missing fixture row");
        try (OutputStream out = resolver.openOutputStream(row, "rwt")) {
            out.write(args.getByteArray("bytes"));
        }
        if (!args.getBoolean("pending")) {
            values.clear();
            values.put(MediaStore.Images.Media.IS_PENDING, 0);
            if (resolver.update(row, values, null, null) != 1) throw new IOException("publishing media fixture");
        }
        Bundle result = new Bundle();
        result.putString("location", row.toString());
        return result;
    }

    private Bundle legacyFile(String method, String name, String run, Bundle args) throws IOException {
        Context c = getContext();
        File ext = Environment.getExternalStorageDirectory();
        File dir;
        if (WX.equals(c.getPackageName())) dir = new File(ext, "tencent/MicroMsg/" + run + "/emoji");
        else if (DY.equals(c.getPackageName())) dir = new File(c.getExternalCacheDir(), "picture/im_fresco_cache/" + run);
        else dir = new File(c.getExternalFilesDir(null), "unrelated/" + run);
        File file = new File(dir, name + ".cnt");
        if ("remove".equals(method)) {
            if (file.exists() && !file.delete()) throw new IOException("removing fixture");
            if (dir.delete() && WX.equals(c.getPackageName())) dir.getParentFile().delete();
            return Bundle.EMPTY;
        }
        if (!"write".equals(method)) throw new IllegalArgumentException(method);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("creating fixture directory");
        try (FileOutputStream output = new FileOutputStream(file)) { output.write(args.getByteArray("bytes")); }
        Bundle result = new Bundle();
        result.putString("location", file.getAbsolutePath());
        return result;
    }

    @Override public Cursor query(Uri u,String[] p,String s,String[] a,String o){throw new UnsupportedOperationException();}
    @Override public String getType(Uri u){throw new UnsupportedOperationException();}
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
}
