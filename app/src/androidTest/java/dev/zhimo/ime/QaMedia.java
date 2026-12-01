package dev.zhimo.ime;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;

/** Synthetic media fixture, present only in the separate editor APK. */
public final class QaMedia extends ContentProvider {
    static Uri uri(String leaf) { return new Uri.Builder().scheme("content").authority("dev.zhimo.ime.test.files").appendPath(leaf).build(); }
    static final byte[] GIF = android.util.Base64.decode("R0lGODlhBAAEAIEAAP8AAAAAAAAAAAAAACH/C05FVFNDQVBFMi4wAwEAAAAh+QQACwAAACwAAAAABAAEAAAICQABCBxIsCCAgAAh+QQBCwABACwAAAAABAAEAIEAAP8AAAAAAAAAAAAICQABCBxIsCCAgAA7",android.util.Base64.DEFAULT);
    private File file(Uri u) throws FileNotFoundException {
        int uid=android.os.Binder.getCallingUid();
        if(uid!=android.os.Process.SYSTEM_UID && getContext().getPackageManager().checkSignatures(uid,android.os.Process.myUid())
                !=android.content.pm.PackageManager.SIGNATURE_MATCH) throw new FileNotFoundException();
        String n=u.getLastPathSegment();
        if(!("fixture.gif".equals(n)||"stickers.zip".equals(n))) throw new FileNotFoundException();
        return new File(getContext().getExternalFilesDir(null),n);
    }
    @Override public boolean onCreate(){return true;}
    @Override public String getType(Uri u){return "fixture.gif".equals(u.getLastPathSegment())?"image/gif":"application/zip";}
    @Override public Cursor query(Uri u,String[] p,String s,String[] args,String order) {
        MatrixCursor c=new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME});c.addRow(new Object[]{u.getLastPathSegment()});return c;
    }
    @Override public ParcelFileDescriptor openFile(Uri u,String mode) throws FileNotFoundException {
        File f=file(u);
        if("fixture.gif".equals(f.getName()) && !f.isFile()) try(FileOutputStream out=new FileOutputStream(f)){out.write(GIF);} catch(IOException e){throw new FileNotFoundException();}
        return ParcelFileDescriptor.open(f,ParcelFileDescriptor.parseMode(mode));
    }
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] args){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[] args){throw new UnsupportedOperationException();}
}
