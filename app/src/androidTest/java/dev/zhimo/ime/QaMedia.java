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
    static final byte[] WEBP = android.util.Base64.decode("UklGRoQAAABXRUJQVlA4WAoAAAACAAAAAwAAAwAAQU5JTQYAAAAAAAAAAABBTk1GKAAAAAAAAAAAAAMAAAMAAGQAAAJWUDhMDwAAAC8DwAAABxD9j/4HIqL/AQBBTk1GKAAAAAAAAAAAAAMAAAMAAGQAAABWUDhMDwAAAC8DwAAABxDR//4HIqL/AQA=",android.util.Base64.DEFAULT);
    static final byte[] APNG = android.util.Base64.decode("iVBORw0KGgoAAAANSUhEUgAAAAQAAAAECAYAAACp8Z5+AAAACGFjVEwAAAACAAAAAPONk3AAAAAaZmNUTAAAAAAAAAAEAAAABAAAAAAAAAAAAAEACgAAV3ID4QAAABVJREFUeJxj/M/A8J8BCTAhc4gTAACD0QIGBLwkRwAAABpmY1RMAAAAAQAAAAQAAAAEAAAAAAAAAAAAAQAKAADMAek1AAAAGWZkQVQAAAACeJxjZGD4/58BCTAhc4gTAACB0wIGSo/wYAAAAABJRU5ErkJggg==",android.util.Base64.DEFAULT);
    static final byte[] STILL_PNG = android.util.Base64.decode("iVBORw0KGgoAAAANSUhEUgAAAAMAAAADCAIAAADZSiLoAAAAE0lEQVR4nGOUj65nAAMmCIXCAgAbVAD/aSlhfwAAAABJRU5ErkJggg==", android.util.Base64.DEFAULT);
    static byte[] contents(String name) {
        if (name.matches("batch-(0[1-9]|10)\\.gif")) {
            byte[] variant=GIF.clone();
            variant[13]=Byte.parseByte(name.substring(6,8));
            return variant;
        }
        switch (name) {
            case "fixture.bin": case "fixture.gif": return GIF;
            case "longer.gif": return java.util.Arrays.copyOf(GIF, GIF.length + 1);
            case "shorter.gif": return java.util.Arrays.copyOf(GIF, GIF.length - 1);
            case "different.gif": byte[] other = GIF.clone(); other[13] ^= 1; return other;
            case "motion.jpg": return WEBP;
            case "animated": return APNG;
            case "paper.pdf": return "%PDF-1.4\nsynthetic forward fixture\n%%EOF".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            case "payload.qz": return new byte[]{0,(byte)0xff,1,2,0,13,10};
            case "empty.dat": return new byte[0];
            case "tap-still.png": return STILL_PNG;
            case "not-an-image.gif": return new byte[]{'G','I','F','?','?'};
            default: return null;
        }
    }
    private File file(Uri u) throws FileNotFoundException {
        int uid=android.os.Binder.getCallingUid();
        if(uid!=android.os.Process.SYSTEM_UID && getContext().getPackageManager().checkSignatures(uid,android.os.Process.myUid())
                !=android.content.pm.PackageManager.SIGNATURE_MATCH) throw new FileNotFoundException();
        String n=u.getLastPathSegment();
        if ("stickers.zip".equals(n)) return new File(getContext().getExternalFilesDir(null), n);
        if (contents(n) == null) throw new FileNotFoundException();
        // Only the ZIP is exchanged with the host. Shared storage can retain fixture files owned by a previous install.
        return new File(getContext().getCacheDir(), n);
    }
    @Override public boolean onCreate(){return true;}
    @Override public String getType(Uri u){
        String name=u.getLastPathSegment();
        if ("payload.qz".equals(name)) return "application/vnd.zhimo.qa";
        if ("fixture.gif".equals(name)) return "image/gif";
        return "stickers.zip".equals(name)?"application/zip":"application/octet-stream";
    }
    @Override public Cursor query(Uri u,String[] p,String s,String[] args,String order) {
        MatrixCursor c=new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME});c.addRow(new Object[]{u.getLastPathSegment()});return c;
    }
    @Override public ParcelFileDescriptor openFile(Uri u,String mode) throws FileNotFoundException {
        File f=file(u);
        byte[] contents=contents(f.getName());
        if(contents!=null && !f.isFile()) try(FileOutputStream out=new FileOutputStream(f)){out.write(contents);} catch(IOException e){throw new FileNotFoundException();}
        return ParcelFileDescriptor.open(f,ParcelFileDescriptor.parseMode(mode));
    }
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] args){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[] args){throw new UnsupportedOperationException();}
}
