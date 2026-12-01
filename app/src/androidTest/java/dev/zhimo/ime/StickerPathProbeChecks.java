package dev.zhimo.ime;

import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import java.io.*;
import java.util.*;

/** Distinct-provider fixture for generic MIME, opaque document IDs and constant metadata. */
public final class StickerPathProbeChecks {
    private static final String AUTHORITY = "dev.zhimo.ime.test.pathprobe";
    private static final Uri TREE = DocumentsContract.buildTreeDocumentUri(AUTHORITY, "root");
    private static final String[] COLS = {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE, Document.COLUMN_FLAGS, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED};
    public static final class Fixture extends ContentProvider {
        private int phase;
        @Override public boolean onCreate() { return true; }
        private void trusted() {
            if (getContext().getPackageManager().checkSignatures(Binder.getCallingUid(), android.os.Process.myUid())
                    != PackageManager.SIGNATURE_MATCH) throw new SecurityException();
        }
        @Override public synchronized Bundle call(String method, String arg, Bundle extras) {
            trusted();
            long caller = Binder.clearCallingIdentity();
            try {
                if ("start".equals(method)) {
                    phase = 0;
                    getContext().grantUriPermission("dev.zhimo.ime", TREE, Intent.FLAG_GRANT_READ_URI_PERMISSION
                            | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                } else if ("advance".equals(method)) phase++;
                else if ("end".equals(method)) getContext().revokeUriPermission(TREE, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                else throw new IllegalArgumentException();
            } finally { Binder.restoreCallingIdentity(caller); }
            return Bundle.EMPTY;
        }
        private String name(String id) {
            switch (id) {
                case "root": return "已选的目录";
                case "sub": return "聊天图片";
                case "old": return "原有文件";
                case "new": return "未知后缀.dat";
                case "apng": return "图片.bin";
                case "static": return "static.gif";
                default: return "非图片";
            }
        }
        private byte[] bytes(String id) {
            switch (id) {
                case "old": {
                    byte[] b = QaMedia.GIF.clone();
                    if (phase >= 2) b[13] ^= 2;
                    return b;
                }
                case "new": return QaMedia.WEBP;
                case "apng": return QaMedia.APNG;
                case "static":
                    return Base64Holder.STATIC;
                default: return new byte[]{'t','e','x','t'};
            }
        }
        private void add(MatrixCursor cursor, String id) {
            boolean dir = "root".equals(id) || "sub".equals(id);
            Map<String, Object> values = new HashMap<>();
            values.put(COLS[0],id); values.put(COLS[1], name(id));
            values.put(COLS[2], dir ? Document.MIME_TYPE_DIR : "application/octet-stream");
            values.put(COLS[3],0); values.put(COLS[4], dir ? null : bytes(id).length); values.put(COLS[5], null);
            MatrixCursor.RowBuilder row = cursor.newRow();
            for (String column : cursor.getColumnNames()) row.add(values.get(column));
        }
        @Override public synchronized Cursor query(Uri uri, String[] projection, String s, String[] args, String order) {
            trusted();
            MatrixCursor cursor = new MatrixCursor(projection == null ? COLS : projection);
            String id = DocumentsContract.getDocumentId(uri);
            if (!"children".equals(uri.getLastPathSegment())) add(cursor,id);
            else if ("root".equals(id)) { add(cursor,"sub"); add(cursor,"text"); }
            else if ("sub".equals(id)) {
                add(cursor, "old");
                if (phase >= 1) { add(cursor,"new"); add(cursor,"apng"); add(cursor,"static"); }
                if (phase >= 3) {
                    Bundle extra = new Bundle(); extra.putBoolean(DocumentsContract.EXTRA_LOADING,true);
                    cursor.setExtras(extra);
                }
            }
            return cursor;
        }
        @Override public synchronized ParcelFileDescriptor openFile(Uri uri,String mode) throws FileNotFoundException {
            trusted(); if (!"r".equals(mode)) throw new FileNotFoundException();
            String id = DocumentsContract.getDocumentId(uri);
            File dest;
            try {
                dest = File.createTempFile("qa-probe-", ".bin", getContext().getCacheDir());
                try {
                    try (OutputStream out = new FileOutputStream(dest)) { out.write(bytes(id)); }
                    return ParcelFileDescriptor.open(dest, ParcelFileDescriptor.MODE_READ_ONLY);
                } finally { dest.delete(); }
            } catch(IOException e) { throw new FileNotFoundException(); }
        }
        @Override public String getType(Uri uri) { return "application/octet-stream"; }
        @Override public Uri insert(Uri uri, ContentValues v) { throw new UnsupportedOperationException(); }
        @Override public int update(Uri uri,ContentValues v,String s,String[] args) { throw new UnsupportedOperationException(); }
        @Override public int delete(Uri uri,String s,String[] args) { throw new UnsupportedOperationException(); }
    }
    private static final class Base64Holder {
        static final byte[] STATIC = android.util.Base64.decode("R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==",0);
    }

    private static void check(boolean ok,String message) { if (!ok) throw new AssertionError(message); }
    static String run(Context target) throws Exception {
        Uri primary=Uri.parse("content://com.android.externalstorage.documents/tree/primary%3APictures");
        String physical=StickerPathProbe.displayPath(primary,"primary:Pictures/表情/无后缀","选择的目录/无后缀");
        check(physical.equals(new File(android.os.Environment.getExternalStorageDirectory(),"Pictures/表情/无后缀").getPath()),
                "platform primary provider shows the full path");
        check(StickerPathProbe.displayPath(TREE,"primary:Pictures/other","选中/文件").equals("选中/文件")
                && StickerPathProbe.displayPath(primary,"primary:Pictures/../x","选中/文件").equals("选中/文件"),
                "only platform volume-relative IDs are rendered as paths");
        ContentResolver resolver = target.getContentResolver();
        resolver.call(TREE, "start", null, null);
        try {
            for (UriPermission grant : resolver.getPersistedUriPermissions())
                check(!TREE.equals(grant.getUri()),"transient picker grant only");
            StickerPathProbe.Snapshot initial = StickerPathProbe.scan(target,TREE);
            check(StickerPathProbe.changes(target,TREE,initial).isEmpty(), "unchanged animated file excluded");
            Context hidden = new ContextWrapper(target) {
                @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                    return target.getSharedPreferences("path-probe-private-qa", mode);
                }
            };
            new Prefs(hidden).put("incognito",true);
            try { StickerPathProbe.scan(hidden,TREE); throw new AssertionError("incognito ignored"); }
            catch(IOException expected) { check(expected.getMessage().contains("隐身"),"incognito blocked"); }
            finally { target.deleteSharedPreferences("path-probe-private-qa"); }
            resolver.call(TREE,"advance",null,null);
            List<StickerPathProbe.Match> added = StickerPathProbe.changes(target,TREE,initial);
            check(added.size()==2, "exactly two new animations, no static GIF");
            Set<String> formats = new HashSet<>();
            for (StickerPathProbe.Match m : added) {
                formats.add(m.format);
                check(m.path.startsWith("已选的目录/聊天图片/"), "labels from provider, not doc IDs");
                check("sub".equals(DocumentsContract.getDocumentId(m.folder)), "actual parent");
                byte[] src = "APNG".equals(m.format) ? QaMedia.APNG : QaMedia.WEBP;
                byte[] hash = java.security.MessageDigest.getInstance("SHA-256").digest(src);
                StringBuilder hex = new StringBuilder();
                for (byte b : hash) hex.append(String.format(Locale.ROOT,"%02x",b & 255));
                check(m.sha256.equals(hex.toString()), "source byte identity");
            }
            check(formats.equals(new HashSet<>(Arrays.asList("APNG","WebP"))), "wrong names and MIME ignored");
            StickerPathProbe.Snapshot second = StickerPathProbe.scan(target,TREE);
            resolver.call(TREE,"advance",null,null);
            List<StickerPathProbe.Match> changed = StickerPathProbe.changes(target,TREE,second);
            check(changed.size()==1 && "GIF".equals(changed.get(0).format)
                    && "old".equals(DocumentsContract.getDocumentId(changed.get(0).document)), "same-size rewrite without mtime");
            CancellationSignal canceled = new CancellationSignal(); canceled.cancel();
            try { StickerPathProbe.scan(target,TREE,canceled); throw new AssertionError("cancel ignored"); }
            catch(InterruptedIOException expected) { }
            resolver.call(TREE,"advance",null,null);
            try { StickerPathProbe.changes(target,TREE,initial); throw new AssertionError("incomplete listing treated as final"); }
            catch(IOException expected) { check(expected.getMessage().contains("完整"),"reported partial listing"); }
            resolver.call(TREE, "end", null, null);
            try { StickerPathProbe.scan(target,TREE); throw new AssertionError("revoked grant ignored"); }
            catch(IOException expected) { check(expected.getMessage().contains("授权"),"revoked grant blocked"); }
            return "PASS transient tree, nested display paths, original digest, generic GIF/WebP/APNG, "
                    + "unchanged and static exclusions, same-size overwrite, incognito, cancellation, revocation and partial listing";
        } finally { resolver.call(TREE, "end", null, null); }
    }
}
