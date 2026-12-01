package dev.zhimo.ime;

import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.provider.MediaStore;
import java.io.*;
import java.security.SecureRandom;
import java.util.Arrays;

/** Synthetic document trees, run by the separate QA APK under its own UID. */
public final class StickerFolderFixture extends ContentProvider {
    static final String AUTH = "dev.zhimo.ime.test.stickerfolder";
    private final byte[] palette = new byte[6];
    private int phase, reads;
    private int mediaLists, mediaGeneration;
    private long mediaCreated;
    private Uri media;
    static Uri tree(String id) { return DocumentsContract.buildTreeDocumentUri(AUTH, id); }
    @Override public boolean onCreate() { return true; }

    private void checkCaller() {
        if (getContext().getPackageManager().checkSignatures(Binder.getCallingUid(), android.os.Process.myUid())
                != PackageManager.SIGNATURE_MATCH) throw new SecurityException();
    }

    @Override public synchronized Bundle call(String method, String arg, Bundle extra) {
        checkCaller();
        Bundle result = new Bundle();
        switch (method) {
            case "reset":
                new SecureRandom().nextBytes(palette); phase = 0; reads = 0; break;
            case "advance": phase++; break;
            case "reads": result.putInt("reads", reads); break;
            case "grant":
                if (!"A".equals(arg) && !"B".equals(arg) && !"M".equals(arg)) throw new IllegalArgumentException();
                long identity = Binder.clearCallingIdentity();
                try {
                    getContext().grantUriPermission("dev.zhimo.ime", tree(arg), Intent.FLAG_GRANT_READ_URI_PERMISSION
                            | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
                } finally { Binder.restoreCallingIdentity(identity); }
                break;
            case "save-media": {
                long token = Binder.clearCallingIdentity();
                ContentResolver resolver = getContext().getContentResolver();
                try {
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Images.Media.DISPLAY_NAME, "zhimo-folder-qa-" + (++mediaGeneration) + ".gif");
                    if (media != null) {
                        if (resolver.update(media, values, null, null) != 1) throw new IOException("no media row");
                    } else {
                        mediaCreated = System.currentTimeMillis();
                        new SecureRandom().nextBytes(palette);
                        values.put(MediaStore.Images.Media.MIME_TYPE, "image/gif");
                        values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/ZhimoFolderQA");
                        values.put(MediaStore.Images.Media.IS_PENDING, 1);
                        media = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
                        if (media == null) throw new IOException("no inserted URI");
                        try (OutputStream out = resolver.openOutputStream(media)) { out.write(image("saved")); }
                        values.clear();
                        values.put(MediaStore.Images.Media.IS_PENDING, 0);
                        if (resolver.update(media, values, null, null) != 1) throw new IOException("row stayed pending");
                    }
                    result.putString("source", media.toString());
                } catch (IOException e) { throw new IllegalStateException(e); }
                finally { Binder.restoreCallingIdentity(token); }
                break;
            }
            case "media-lists": result.putInt("count", mediaLists); break;
            case "clean-media": {
                long token = Binder.clearCallingIdentity();
                try { if (media != null) getContext().getContentResolver().delete(media, null, null); }
                finally { Binder.restoreCallingIdentity(token); media = null; mediaLists = 0; }
                break;
            }
            default: throw new IllegalArgumentException();
        }
        return result;
    }

    private byte[] image(String id) {
        byte[] gif = QaMedia.GIF.clone();
        System.arraycopy(palette, 0, gif, 13, palette.length);
        gif[13] ^= switch (id) {
            case "a", "renamed" -> (byte)("a".equals(id) && phase >= 2 ? 4 : 1);
            case "b" -> (byte)2;
            case "partial" -> (byte)3;
            case "saved" -> (byte)5;
            default -> throw new IllegalArgumentException();
        };
        return "partial".equals(id) && phase == 0 ? Arrays.copyOf(gif, gif.length - 1) : gif;
    }

    private void row(MatrixCursor result, String id) {
        boolean dir = "sub".equals(id);
        result.newRow().add(Document.COLUMN_DOCUMENT_ID, id).add(Document.COLUMN_DISPLAY_NAME, dir ? id : id + ".gif")
                .add(Document.COLUMN_MIME_TYPE, dir ? Document.MIME_TYPE_DIR : "image/gif")
                .add(Document.COLUMN_FLAGS, 0).add(Document.COLUMN_SIZE, dir ? null : image(id).length)
                .add(Document.COLUMN_LAST_MODIFIED, "saved".equals(id) ? mediaCreated : 100 + ("a".equals(id) && phase >= 2 ? 1 : 0));
    }

    @Override public synchronized Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
        checkCaller();
        MatrixCursor result = new MatrixCursor(projection);
        String id = DocumentsContract.getDocumentId(uri);
        if (!"children".equals(uri.getLastPathSegment())) row(result, id);
        else if ("M".equals(id)) { mediaLists++; if (media != null) row(result, "saved"); }
        else if ("A".equals(id)) row(result, "sub");
        else if ("sub".equals(id)) { row(result, "a"); row(result, "partial"); }
        else if ("B".equals(id)) { row(result, "b"); if (phase >= 1) row(result, "renamed"); }
        return result;
    }

    @Override public synchronized ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        checkCaller();
        if (!"r".equals(mode)) throw new FileNotFoundException();
        String id = DocumentsContract.getDocumentId(uri);
        if ("saved".equals(id)) {
            long token = Binder.clearCallingIdentity();
            try { return getContext().getContentResolver().openFileDescriptor(media, "r"); }
            finally { Binder.restoreCallingIdentity(token); }
        }
        byte[] bytes = image(id);
        File file = new File(getContext().getCacheDir(), "fixture-folder-" + id);
        try (OutputStream stream = new FileOutputStream(file)) { stream.write(bytes); }
        catch (IOException exception) { throw new FileNotFoundException(); }
        reads++;
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public String getType(Uri uri) { return "image/gif"; }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String where, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String where, String[] args) { throw new UnsupportedOperationException(); }
}
