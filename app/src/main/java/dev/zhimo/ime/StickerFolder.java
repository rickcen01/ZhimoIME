package dev.zhimo.ime;

import android.app.KeyguardManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Reconciles enrolled document trees and dispatches opted-in cache scans on one worker. */
final class StickerFolder {
    private static final int READ = Intent.FLAG_GRANT_READ_URI_PERMISSION;
    private static final long MAX_BYTES = StickerFileFormat.MAX_BYTES;
    private static final long NEGATIVE_RECHECK_MS = 60L * 60 * 1000;
    private static final String[] COLUMNS = {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS};
    private static final ExecutorService worker = Executors.newSingleThreadExecutor(job -> new Thread(job, "sticker-folders"));
    private static final Set<Runnable> callbacks = new LinkedHashSet<>();
    private static final List<Runnable> completions = new ArrayList<>();
    private static boolean running, requested, foldersRequested;

    static Intent picker() {
        return new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                .addFlags(READ | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("sticker-folders", Context.MODE_PRIVATE);
    }

    static synchronized List<Uri> entries(Context context) {
        List<Uri> uris = new ArrayList<>();
        for (String s : new TreeSet<>(prefs(context).getStringSet("trees", Collections.emptySet()))) uris.add(Uri.parse(s));
        return uris;
    }

    static boolean configured(Context context) { return !entries(context).isEmpty(); }

    static synchronized boolean select(Context context, Intent result) {
        Uri uri = result == null ? null : result.getData();
        try {
            MediaUris.external(context, uri);
            if (!DocumentsContract.isTreeUri(uri) || uri.getPathSegments().size() != 2 || (result.getFlags() & READ) == 0)
                return false;
            if (MediaUris.privateExternalDirectory(uri,DocumentsContract.getTreeDocumentId(uri))) return false;
            context.getContentResolver().takePersistableUriPermission(uri, READ);
            Set<String> next = new HashSet<>(prefs(context).getStringSet("trees", Collections.emptySet()));
            if (!next.add(uri.toString())) return true;
            if (prefs(context).edit().putStringSet("trees", next).commit()) return true;
            context.getContentResolver().releasePersistableUriPermission(uri, READ);
        } catch (IOException | RuntimeException unavailable) { /* Picker grant is missing or invalid. */ }
        return false;
    }

    static synchronized void remove(Context context, Uri uri) {
        Set<String> next = new HashSet<>(prefs(context).getStringSet("trees", Collections.emptySet()));
        if (!next.remove(uri.toString())) return;
        prefs(context).edit().putStringSet("trees", next).apply();
        try { context.getContentResolver().releasePersistableUriPermission(uri, READ); }
        catch (RuntimeException alreadyRevoked) { /* Android may have removed the grant first. */ }
    }

    static synchronized void clear(Context context) {
        for (Uri uri : entries(context)) remove(context, uri);
    }

    private static boolean allowed(Context context) {
        Prefs options = new Prefs(context);
        KeyguardManager lock = context.getSystemService(KeyguardManager.class);
        return options.autoStickerCapture() && !options.incognito() && lock != null && !lock.isDeviceLocked();
    }

    private static boolean active(Context context, Uri tree) {
        return allowed(context) && prefs(context).getStringSet("trees", Collections.emptySet()).contains(tree.toString());
    }

    /** Coalesces overlapping requests from the keyboard and management screen. */
    static void refresh(Context context, Runnable onAdded) { enqueue(context, onAdded, null, true); }

    static void refreshForJob(Context context, Runnable finished) { enqueue(context, null, finished, true); }

    static void refreshCacheForJob(Context context, Runnable finished) { enqueue(context, null, finished, false); }

    private static synchronized void enqueue(Context context, Runnable onAdded, Runnable finished, boolean includeFolders) {
        Context app = context.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        boolean folders = includeFolders && allowed(app) && configured(app);
        if (!folders && !(StickerCacheWrites.enabled(app) && StickerCacheWrites.hasPermission(app))) {
            if (finished != null) main.post(finished);
            return;
        }
        if (finished != null) completions.add(finished);
        if (onAdded != null) callbacks.add(onAdded);
        requested = true;
        foldersRequested |= folders;
        if (running) return;
        running = true;
        worker.execute(() -> {
            boolean changed = false;
            while (true) {
                boolean scanFolders;
                synchronized (StickerFolder.class) {
                    if (!requested) {
                        if (changed) for (Runnable callback : callbacks) main.post(callback);
                        for (Runnable completion : completions) main.post(completion);
                        callbacks.clear();
                        completions.clear();
                        running = false;
                        return;
                    }
                    requested = false;
                    scanFolders = foldersRequested;
                    foldersRequested = false;
                }
                try {
                    StickerCacheObserver.observeMedia(app);
                    changed |= StickerCacheWrites.scan(app) > 0;
                }
                catch (RuntimeException unavailable) { /* A changed media permission can end a scan. */ }
                try { if (scanFolders) changed |= scan(app) > 0; }
                catch (RuntimeException unavailable) { /* A later visit retries storage failures. */ }
            }
        });
    }

    // The two indexes survive removal of a library item. A moved or renamed original stays dismissed.
    static int scan(Context context) {
        if (!allowed(context)) return 0;
        List<Uri> trees = entries(context);
        if (trees.isEmpty()) return 0;
        Set<Uri> readable = new HashSet<>();
        for (UriPermission permission : context.getContentResolver().getPersistedUriPermissions())
            if (permission.isReadPermission()) readable.add(permission.getUri());
        File state = new File(context.getNoBackupFilesDir(), "sticker-folders.db");
        int added = 0;
        try (SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(state, null)) {
            db.execSQL("CREATE TABLE IF NOT EXISTS documents (source TEXT PRIMARY KEY, bytes INTEGER, modified INTEGER)");
            db.execSQL("CREATE TABLE IF NOT EXISTS imported (digest TEXT PRIMARY KEY)");
            db.execSQL("CREATE TABLE IF NOT EXISTS unrecognized (source TEXT PRIMARY KEY, bytes INTEGER, modified INTEGER, checked INTEGER)");
            long now = System.currentTimeMillis();
            db.delete("unrecognized", "checked < ? OR checked > ?",
                    new String[]{Long.toString(now - NEGATIVE_RECHECK_MS), Long.toString(now)});
            for (Uri tree : trees) {
                if (!readable.contains(tree)) {
                    synchronized (StickerFolder.class) {
                        // A new picker result may have renewed the grant since this scan began.
                        boolean renewed = false;
                        for (UriPermission p : context.getContentResolver().getPersistedUriPermissions())
                            if (p.isReadPermission() && p.getUri().equals(tree)) renewed = true;
                        if (!renewed) remove(context, tree);
                    }
                    continue;
                }
                added += scanTree(context, tree, db);
            }
        }
        return added;
    }

    private static int scanTree(Context context, Uri tree, SQLiteDatabase db) {
        ArrayDeque<String> folders = new ArrayDeque<>();
        Set<String> seen = new HashSet<>();
        folders.add(DocumentsContract.getTreeDocumentId(tree));
        ContentResolver resolver = context.getContentResolver();
        int added = 0;
        while (!folders.isEmpty() && active(context, tree)) {
            String folder = folders.removeFirst();
            if (MediaUris.privateExternalDirectory(tree,folder)) continue;
            if (!seen.add(folder)) continue;
            Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, folder);
            try (Cursor row = resolver.query(children, COLUMNS, null, null, null)) {
                while (row != null && row.moveToNext() && active(context, tree)) {
                    String id = row.getString(0), name = row.getString(1), mime = row.getString(2);
                    if (id == null || id.isEmpty()) continue;
                    if (Document.MIME_TYPE_DIR.equals(mime)) { folders.addLast(id); continue; }
                    long size = row.isNull(3) ? -1 : row.getLong(3);
                    if ((size >= 0 && size < StickerFileFormat.HEADER_BYTES) || size > MAX_BYTES ||
                            (row.getInt(5) & (Document.FLAG_PARTIAL | Document.FLAG_VIRTUAL_DOCUMENT)) != 0) continue;
                    long modified = row.isNull(4) ? 0 : row.getLong(4);
                    Uri document = DocumentsContract.buildDocumentUriUsingTree(tree, id);
                    try { added += importDocument(context, tree, document, name, size, modified, db); }
                    catch (Exception incomplete) { /* Never checkpoint a failed, changing or unreadable file. */ }
                }
            } catch (RuntimeException unavailable) { /* A single unavailable folder does not block other trees. */ }
        }
        return added;
    }

    private static boolean exists(SQLiteDatabase db, String query, String... args) {
        try (Cursor row = db.rawQuery(query, args)) { return row.moveToFirst(); }
    }

    private static int importDocument(Context context, Uri tree, Uri document, String name, long size,
                                      long modified, SQLiteDatabase db) throws Exception {
        String key = hex(MessageDigest.getInstance("SHA-256").digest(
                (document.getAuthority() + "\n" + DocumentsContract.getDocumentId(document))
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        long now = System.currentTimeMillis();
        boolean stamped = size > 0 && modified > 0;
        if (stamped && exists(db, "SELECT 1 FROM documents WHERE source=? AND bytes=? AND modified=?", key,
                Long.toString(size), Long.toString(modified))) return 0;
        if (stamped && exists(db, "SELECT 1 FROM unrecognized WHERE source=? AND bytes=? AND modified=? AND checked BETWEEN ? AND ?",
                key, Long.toString(size), Long.toString(modified), Long.toString(now - NEGATIVE_RECHECK_MS), Long.toString(now))) return 0;

        try (InputStream in = context.getContentResolver().openInputStream(document)) {
            if (in == null) return 0;
            byte[] header = new byte[StickerFileFormat.HEADER_BYTES];
            new DataInputStream(in).readFully(header);
            if (!StickerFileFormat.supportedHeader(header, header.length)) {
                if (stamped && active(context, tree))
                    db.execSQL("INSERT OR REPLACE INTO unrecognized(source,bytes,modified,checked) VALUES(?,?,?,?)",
                            new Object[]{key, size, modified, now});
                return 0;
            }
            return importImage(context, tree, document, key, name, size, modified, db, in, header);
        }
    }

    private static int importImage(Context context, Uri tree, Uri document, String key, String name, long size,
                                   long modified, SQLiteDatabase db, InputStream in, byte[] header) throws Exception {
        File copy = File.createTempFile("sticker-folder-", ".part", context.getCacheDir());
        try (RandomAccessFile scratch = new RandomAccessFile(copy, "rw")) {
            if (!copy.delete()) throw new IOException("无法准备私有临时文件");
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            scratch.write(header);
            sha.update(header);
            long count = header.length;
            byte[] buf = new byte[32 * 1024];
            int n;
            while ((n = in.read(buf)) != -1) {
                count += n;
                if (count > MAX_BYTES || !active(context, tree)) return 0;
                scratch.write(buf, 0, n);
                sha.update(buf, 0, n);
            }
            if ((size >= 0 && size != count) || StickerFileFormat.frameCount(scratch) == 0 || !active(context, tree)) return 0;
            String[] verify = {Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS};
            try (Cursor current = context.getContentResolver().query(document, verify, null, null, null)) {
                if (current == null || !current.moveToFirst() || (current.getInt(2) & Document.FLAG_PARTIAL) != 0) return 0;
                if (!current.isNull(0) && current.getLong(0) >= 0 && current.getLong(0) != count) return 0;
                if (modified > 0 && !current.isNull(1) && current.getLong(1) != modified) return 0;
            }
            String digest = hex(sha.digest());
            int added = 0;
            if (!exists(db, "SELECT 1 FROM imported WHERE digest=?", digest)) {
                scratch.seek(0);
                try (InputStream original = new FilterInputStream(java.nio.channels.Channels.newInputStream(scratch.getChannel())) {
                    @Override public int read(byte[] buffer, int offset, int length) throws IOException {
                        if (!active(context, tree)) throw new InterruptedIOException("目录收录已关闭");
                        return super.read(buffer, offset, length);
                    }
                }) {
                    added = StickerLibrary.get(context).importCaptured(original, name, () -> active(context, tree));
                }
            }
            db.beginTransaction();
            try {
                db.execSQL("INSERT OR IGNORE INTO imported(digest) VALUES(?)", new Object[]{digest});
                db.execSQL("INSERT OR REPLACE INTO documents(source,bytes,modified) VALUES(?,?,?)",
                        new Object[]{key, size, modified});
                db.delete("unrecognized", "source=?", new String[]{key});
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
            return added;
        } finally { copy.delete(); }
    }

    private static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) out.append(Character.forDigit((b & 255) >>> 4, 16)).append(Character.forDigit(b & 15, 16));
        return out.toString();
    }
}
