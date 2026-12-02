package dev.zhimo.ime;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;
import android.os.Process;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import java.io.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/** Two local, read-only passes over the tree picked for this comparison. */
final class StickerPathProbe {
    private static final long FILE_LIMIT = 32L << 20, SCAN_LIMIT = 256L << 20;
    private static final int ENTRY_LIMIT = 4096, DEPTH_LIMIT = 24;
    private static final String[] COLUMNS = {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE, Document.COLUMN_FLAGS, Document.COLUMN_SIZE};

    static final class Snapshot {
        private final Uri tree;
        private final Map<String, byte[]> digests = new HashMap<>();
        private Snapshot(Uri tree) { this.tree = tree; }
    }

    static final class Match {
        final String path, format, sha256;
        final Uri folder, document;
        final java.nio.file.Path file;
        Match(String path, String format, String sha256, Uri folder, Uri document) {
            this(path, format, sha256, folder, document, null);
        }
        Match(java.nio.file.Path file, String format, String sha256, Uri folder) {
            this(file.toString(), format, sha256, folder, null, file);
        }
        private Match(String path, String format, String sha256, Uri folder, Uri document, java.nio.file.Path file) {
            this.path = path;
            this.format = format;
            this.sha256 = sha256;
            this.folder = folder;
            this.document = document;
            this.file = file;
        }
    }

    static Snapshot scan(Context context, Uri tree) throws IOException {
        return scan(context, tree, new CancellationSignal());
    }
    static Snapshot scan(Context context, Uri tree, CancellationSignal cancel) throws IOException {
        StickerPathProbe probe = new StickerPathProbe(context, tree, cancel);
        Snapshot snapshot = new Snapshot(tree);
        probe.walk(snapshot, null, null);
        return snapshot;
    }
    static List<Match> changes(Context context, Uri tree, Snapshot before) throws IOException {
        return changes(context, tree, before, new CancellationSignal());
    }
    static List<Match> changes(Context context, Uri tree, Snapshot before, CancellationSignal cancel) throws IOException {
        if (before == null || !before.tree.equals(tree)) throw new IOException("请选择与记录时相同的目录");
        StickerPathProbe probe = new StickerPathProbe(context, tree, cancel);
        List<Match> result = new ArrayList<>();
        File tmp = File.createTempFile("sticker-probe-", ".tmp", context.getCacheDir());
        try (RandomAccessFile scratch = new RandomAccessFile(tmp, "rw")) {
            if (!tmp.delete()) throw new IOException("无法创建临时校验文件");
            probe.walk(before, result, scratch);
        } finally { if (tmp.exists()) tmp.delete(); }
        result.sort(Comparator.comparing(m -> m.path));
        return result;
    }

    private final Context context;
    private final Uri tree;
    private final CancellationSignal cancel;
    private final Prefs prefs;
    private final KeyguardManager lock;
    private final Set<String> visited = new HashSet<>();
    private final byte[] head = new byte[32], buffer = new byte[32768];
    private int entries;
    private long bytes;

    private StickerPathProbe(Context c, Uri tree, CancellationSignal cancel) throws IOException {
        MediaUris.external(c, tree);
        if (!DocumentsContract.isTreeUri(tree) || tree.getPathSegments().size() != 2)
            throw new IOException("请通过系统文件选择器选择目录");
        this.context = c; this.tree = tree; this.cancel = cancel;
        prefs = new Prefs(c); lock = c.getSystemService(KeyguardManager.class);
        if (MediaUris.privateExternalDirectory(tree,DocumentsContract.getTreeDocumentId(tree))) throw new IOException("请选择共享目录");
        if (c.checkUriPermission(tree, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION)
                != PackageManager.PERMISSION_GRANTED) throw new IOException("目录读取授权已失效，请重新选择");
        check();
    }

    private void check() throws IOException {
        if (Thread.currentThread().isInterrupted() || cancel.isCanceled()) throw new InterruptedIOException("已取消目录比较");
        if (prefs.incognito() || lock == null || lock.isDeviceLocked()) throw new IOException("隐身或锁屏期间无法比较目录");
    }
    private void walk(Snapshot snapshot, List<Match> matches, RandomAccessFile scratch) throws IOException {
        try {
            String id = DocumentsContract.getTreeDocumentId(tree);
            Uri root = DocumentsContract.buildDocumentUriUsingTree(tree, id);
            String name = MediaUris.name(context, root, "所选目录");
            visit(id, name, 0, snapshot, matches, scratch);
            check();
        } catch (OperationCanceledException e) {
            throw new InterruptedIOException("已取消目录比较");
        } catch (SecurityException e) {
            throw new IOException("目录读取授权已失效，请重新选择", e);
        } catch (RuntimeException e) {
            throw new IOException("文件提供方无法完成目录比较，请稍后重试", e);
        }
    }
    private void visit(String id, String folderPath, int depth, Snapshot snapshot, List<Match> matches,
                       RandomAccessFile scratch) throws IOException {
        if (!visited.add(id)) return;
        if (depth > DEPTH_LIMIT) throw new IOException("目录层级较深，请选择更小的子目录");
        check();
        Uri folder = DocumentsContract.buildDocumentUriUsingTree(tree, id);
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id);
        try (Cursor row = context.getContentResolver().query(children, COLUMNS, null, null, null, cancel)) {
            if (row == null || row.getExtras().getBoolean(DocumentsContract.EXTRA_LOADING) ||
                    row.getExtras().getString(DocumentsContract.EXTRA_ERROR) != null)
                throw new IOException("文件提供方尚未列完整个目录，请稍后重试");
            while (row.moveToNext()) {
                if (++entries > ENTRY_LIMIT) throw new IOException("目录超过 4096 项，请选择更小的子目录");
                check();
                String child = row.getString(0);
                if (child == null || child.isEmpty()) throw new IOException("文件提供方返回的条目无法定位");
                if (MediaUris.privateExternalDirectory(tree,child)) continue;
                String path = folderPath + "/" + MediaUris.clean(row.getString(1), "未命名");
                if (Document.MIME_TYPE_DIR.equals(row.getString(2))) {
                    visit(child, path, depth + 1, snapshot, matches, scratch);
                } else if ((row.getInt(3) & Document.FLAG_VIRTUAL_DOCUMENT) == 0) {
                    if ((row.getInt(3) & Document.FLAG_PARTIAL) != 0) {
                        if (matches != null) throw new IOException("目录里有文件仍在写入，请完成后再比较");
                        continue;
                    }
                    long size = row.isNull(4) ? -1 : row.getLong(4);
                    inspect(child, folder, path, size, snapshot, matches, scratch);
                }
            }
        }
    }
    private void inspect(String id, Uri folder, String path, long size, Snapshot snapshot, List<Match> matches,
                         RandomAccessFile scratch) throws IOException {
        Uri doc = DocumentsContract.buildDocumentUriUsingTree(tree, id);
        byte[] digest;
        String format;
        try (AssetFileDescriptor fd = context.getContentResolver().openAssetFileDescriptor(doc, "r", cancel)) {
            if (fd == null) throw new IOException("有文件无法读取，请缩小比较目录");
            try (InputStream in = fd.createInputStream()) {
                int n = 0;
                while (n < head.length) {
                    int count = in.read(head, n, head.length - n);
                    if (count < 0) break;
                    n += count;
                }
                bytes += n;
                if (!StickerFileFormat.supportedHeader(head, n) || head[0] == (byte)0xff) return;
                if (size > FILE_LIMIT) throw new IOException("目录含超过 32 MiB 的候选图片，请选择更小的目录");
                format = head[0] == 'G' ? "GIF" : head[0] == 'R' ? "WebP" : "APNG";
                MessageDigest sha;
                try { sha = MessageDigest.getInstance("SHA-256"); }
                catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
                sha.update(head, 0, n);
                if (scratch != null) { scratch.setLength(0); scratch.seek(0); scratch.write(head, 0, n); }
                long count = n;
                while ((n = in.read(buffer)) != -1) {
                    count += n; bytes += n;
                    if (count > FILE_LIMIT || bytes > SCAN_LIMIT)
                        throw new IOException("候选图片超过比较容量（单张 32 MiB、合计 256 MiB），请选择子目录");
                    check();
                    sha.update(buffer, 0, n);
                    if (scratch != null) scratch.write(buffer, 0, n);
                }
                if (size >= 0 && size != count) throw new IOException("文件正在变化，请稍后重试");
                digest = sha.digest();
            }
        }
        if (matches == null) {
            snapshot.digests.put(id, digest);
        } else if (!Arrays.equals(snapshot.digests.get(id), digest)) {
            int frames = StickerFileFormat.frameCount(scratch);
            if (frames == 0) throw new IOException("有变化的图片尚未写完或格式无效，请稍后重试或缩小目录");
            if (frames >= 2) {
                StringBuilder hex = new StringBuilder(64);
                for (byte b : digest) hex.append(Character.forDigit(b >>> 4 & 15, 16)).append(Character.forDigit(b & 15, 16));
                matches.add(new Match(displayPath(tree,id,path), format, hex.toString(), folder, doc));
            }
        }
    }

    // Android's primary ExternalStorageProvider uses "primary:<volume-relative path>".
    // Other providers may use opaque IDs. All actual reads continue through the granted URI.
    static String displayPath(Uri tree,String documentId,String breadcrumb) {
        if (!"com.android.externalstorage.documents".equals(tree.getAuthority())
                || !documentId.startsWith("primary:")) return breadcrumb;
        String relative=documentId.substring("primary:".length());
        for (String segment : relative.split("/",-1)) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")
                    || segment.chars().anyMatch(Character::isISOControl)) return breadcrumb;
        }
        return new File(android.os.Environment.getExternalStorageDirectory(),relative).getPath();
    }
}
