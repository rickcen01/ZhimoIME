package dev.zhimo.ime;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

/** An encrypted body per item, a keyed equality index and paged previews. No expiry or row quota. */
final class PrivateClipboard {
    static final int PAGE_SIZE = 48;
    private static final Object LOCK = new Object();
    private static final OutputStream DISCARD = new OutputStream() {
        @Override public void write(int value) { }
        @Override public void write(byte[] b, int offset, int count) { }
    };
    private static PrivateClipboard instance;
    static synchronized PrivateClipboard get(Context c) {
        if (instance == null) instance = new PrivateClipboard(c.getApplicationContext());
        return instance;
    }
    static final class Problem extends Exception { Problem(String message) { super(message); } }
    static final class Preview {
        final UUID id; final String line; final boolean pinned;
        Preview(UUID id, String line, boolean pinned) { this.id = id; this.line = line; this.pinned = pinned; }
    }
    static final class Page {
        final long offset, count; final List<Preview> rows;
        Page(long offset, long count, List<Preview> rows) { this.offset = offset; this.count = count; this.rows = rows; }
    }
    static final class Entry {
        final UUID id; final String mime, name, line; final boolean attachment;
        Entry(UUID id, JSONObject meta) throws Exception {
            this.id = id; mime = meta.getString("type"); name = meta.getString("name");
            line = meta.getString("line"); attachment = meta.getBoolean("file");
        }
        Uri uri() { return MediaUris.outbound("clip", id.toString()); }
    }
    private final Context context;
    private final File directory, bodies, database;
    private final SealedFile wrapped, legacy;
    PrivateClipboard(Context c) {
        context = c.getApplicationContext(); directory = new File(c.getNoBackupFilesDir(), "private-clips");
        bodies = new File(directory, "items"); database = new File(directory, "index.db");
        wrapped = new SealedFile(c, "clip-keys.zcv", "zhimo.clipboard.v2", "Zhimo clipboard keys v2", 64);
        legacy = new SealedFile(c, "clipboard.zcv", "zhimo.clipboard.v1", "Zhimo private clipboard v1", 2 * 1024 * 1024);
    }
    private File pending(UUID id) { return new File(new File(directory, "pending"), id.toString()); }
    private void mark(UUID id) throws IOException {
        File marker = pending(id);
        if (!marker.getParentFile().isDirectory() && !marker.getParentFile().mkdirs()) throw new IOException();
        if (!marker.createNewFile() && !marker.exists()) throw new IOException();
    }
    private void recover(SQLiteDatabase db) {
        File[] markers = new File(directory, "pending").listFiles();
        if (markers == null) return;
        for (File m : markers) {
            UUID id = UUID.fromString(m.getName());
            if (DatabaseUtils.longForQuery(db,"SELECT count(*) FROM clips WHERE id=?",new String[]{id.toString()}) == 0
                    && body(id).exists() && !body(id).delete()) continue;
            m.delete();
        }
    }
    private void finishFiles(List<File> created, boolean committed) {
        for (File f : created) {
            if (!committed && f.exists() && !f.delete()) continue;
            pending(UUID.fromString(f.getName())).delete();
        }
    }
    private static void syncDirectory(File directory) throws android.system.ErrnoException {
        java.io.FileDescriptor fd = android.system.Os.open(directory.getPath(), android.system.OsConstants.O_RDONLY, 0);
        try { android.system.Os.fsync(fd); } finally { android.system.Os.close(fd); }
    }
    private File body(UUID id) { return new File(bodies, id.toString()); }
    private ClipCipher keys(SQLiteDatabase db) throws Exception {
        byte[] raw = wrapped.read();
        if (raw == null) {
            if (DatabaseUtils.longForQuery(db, "SELECT count(*) FROM clips", null) != 0) throw new IOException("Missing key");
            raw = ClipCipher.random(64); wrapped.writeSnapshot(raw);
        }
        try { return new ClipCipher(raw); } finally { Arrays.fill(raw, (byte) 0); }
    }
    private interface Task<T> { T run(SQLiteDatabase db, ClipCipher keys) throws Exception; }
    private <T> T access(Task<T> task) throws Problem {
        synchronized (LOCK) {
            if (!bodies.isDirectory() && !bodies.mkdirs()) throw new Problem("私人剪贴板空间不可用");
            try (SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(database, null)) {
                if (db.getVersion() == 0) {
                    db.execSQL("CREATE TABLE IF NOT EXISTS clips(seq INTEGER PRIMARY KEY AUTOINCREMENT, id TEXT NOT NULL UNIQUE, digest TEXT NOT NULL UNIQUE, meta BLOB NOT NULL, pinned INTEGER NOT NULL, secret INTEGER NOT NULL)");
                    db.execSQL("CREATE INDEX IF NOT EXISTS display_order ON clips(pinned DESC,seq DESC)");
                }
                recover(db);
                ClipCipher cipher = keys(db);
                if (db.getVersion() == 0) migrate(db, cipher);
                // A crash after a committed migration can leave the old encrypted file behind.
                if (legacy.exists()) legacy.erase();
                return task.run(db, cipher);
            } catch (Problem e) { throw e; }
            catch (Exception e) { throw new Problem("私人剪贴板暂不可用，请检查本机存储或文件权限"); }
        }
    }
    private void migrate(SQLiteDatabase db, ClipCipher keys) throws Exception {
        byte[] old = legacy.read();
        List<File> created = new ArrayList<>(); boolean committed = false;
        try {
            db.beginTransaction();
            try {
                if (old != null) {
                    ByteBuffer b = ByteBuffer.wrap(old); int size = b.getInt();
                    if (size < 0 || size > 200) throw new IOException("Invalid legacy clipboard");
                    List<UUID> ids = new ArrayList<>(); List<String> words = new ArrayList<>(); List<Boolean> pins = new ArrayList<>();
                    for (int i = 0; i < size; i++) {
                        UUID id = new UUID(b.getLong(), b.getLong()); byte pin = b.get(); int n = b.getInt();
                        if (n <= 0 || n > 32768 || b.remaining() < n * 2 || pin < 0 || pin > 1 || ids.contains(id)) throw new IOException();
                        char[] chars = new char[n]; b.asCharBuffer().get(chars); b.position(b.position() + n * 2);
                        ids.add(id); words.add(new String(chars)); pins.add(pin == 1); Arrays.fill(chars, '\0');
                    }
                    if (b.hasRemaining()) throw new IOException();
                    for (int i = size - 1; i >= 0; i--) {
                        put(db, keys, new SystemClipImport.Part(words.get(i), null), false, ids.get(i), pins.get(i), () -> true, created);
                    }
                }
                if (!created.isEmpty()) syncDirectory(bodies);
                db.setVersion(1); db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
            committed = true;
        } finally {
            finishFiles(created, committed);
            if (old != null) Arrays.fill(old, (byte) 0);
        }
    }
    private static byte[] encode(String text) {
        byte[] b = new byte[Math.multiplyExact(2, text.length())]; ByteBuffer.wrap(b).asCharBuffer().put(text); return b;
    }
    private static String preview(String s) {
        int end = Math.min(90, s.length());
        if (end < s.length() && Character.isHighSurrogate(s.charAt(end - 1))) end--;
        return s.substring(0,end).replace('\n',' ').replace('\r',' ').replace('\t',' ') + (end < s.length() ? "…" : "");
    }
    private UUID put(SQLiteDatabase db, ClipCipher keys, SystemClipImport.Part part, boolean secret, UUID id, boolean pinned,
                     BooleanSupplier current, List<File> created) throws Exception {
        boolean attachment = part.uri != null;
        String type = "text/plain", name = "", line; byte[] plain = null;
        InputStream input;
        if (attachment) {
            try {
                MediaUris.external(context, part.uri);
                type = MediaUris.type(context, part.uri);
                name = MediaUris.name(context, part.uri, "附件");
                input = context.getContentResolver().openInputStream(part.uri);
                if (input == null) throw new IOException();
            } catch (IOException | SecurityException | IllegalArgumentException unavailable) {
                throw new UnreadableAttachment(unavailable);
            }
            line = name;
        } else {
            String text = part.text == null || part.text.isEmpty() ? part.html : part.text;
            if (text == null || text.isEmpty()) throw new Problem("请先选中要保存的内容");
            line = preview(text); plain = encode(text); input = new ByteArrayInputStream(plain);
        }
        try (InputStream source = input) {
            return putBody(db, keys, secret, id, pinned, current, created, attachment, type, name, line, source);
        } finally { if (plain != null) Arrays.fill(plain, (byte) 0); }
    }
    private static final class UnreadableAttachment extends IOException {
        UnreadableAttachment(Exception cause) { super(cause); }
    }
    private UUID putBody(SQLiteDatabase db, ClipCipher keys, boolean secret, UUID id, boolean pinned, BooleanSupplier current,
                         List<File> created, boolean attachment, String type, String name, String line, InputStream source) throws Exception {
        File file = body(id); mark(id); created.add(file);
        String digest = keys.write(file, id, (attachment ? "file:" : "text:") + type, source, current);
        ContentValues values = new ContentValues();
        try (Cursor same = db.rawQuery("SELECT id,pinned,secret FROM clips WHERE digest=?", new String[]{digest})) {
            if (same.moveToFirst()) {
                UUID previous = UUID.fromString(same.getString(0)); pinned |= same.getInt(1) != 0; secret |= same.getInt(2) != 0;
                boolean usable = false;
                try (InputStream saved = new FileInputStream(body(previous))) { keys.read(saved, previous, DISCARD); usable = true; }
                catch (IOException | java.security.GeneralSecurityException damaged) { mark(previous); }
                if (usable) {
                    if (!file.delete()) throw new IOException("Cannot discard temporary file");
                    pending(id).delete(); created.remove(file); id = previous;
                }
                db.delete("clips", "digest=?", new String[]{digest});
            }
        }
        JSONObject meta = new JSONObject().put("type", type).put("name", name).put("line", line).put("file", attachment);
        values.put("id", id.toString()); values.put("digest", digest);
        values.put("meta", keys.seal(id, meta.toString().getBytes(StandardCharsets.UTF_8)));
        values.put("pinned", pinned ? 1 : 0); values.put("secret", secret ? 1 : 0);
        db.insertOrThrow("clips", null, values);
        return attachment && !secret ? id : null;
    }
    void save(CharSequence text, BooleanSupplier current) throws Problem {
        if (text == null || text.length() == 0) throw new Problem("请先选中要保存的文字");
        saveText(text.toString(), false, current);
    }
    void saveText(String text, boolean secret, BooleanSupplier current) throws Problem {
        save(new SystemClipImport.Snapshot(Collections.singletonList(new SystemClipImport.Part(text,null)), 0, secret), current);
    }
    List<UUID> save(SystemClipImport.Snapshot clip, BooleanSupplier current) throws Problem {
        Saved saved = capture(clip, current);
        if (!saved.complete) throw new Problem("部分附件暂不可读，系统副本已保留");
        return saved.attachments;
    }
    static final class Saved {
        final List<UUID> attachments = new ArrayList<>();
        boolean complete = true;
        void record(UUID id) { if (id != null && !attachments.contains(id)) attachments.add(id); }
    }
    Saved capture(SystemClipImport.Snapshot clip, BooleanSupplier current) throws Problem {
        Saved saved = new Saved();
        ClipboardImages inline = new ClipboardImages();
        writeItems(current, (db, keys, created) -> {
            for (int i = clip.parts.size() - 1; i >= 0; i--) {
                if (!current.getAsBoolean()) throw new Problem("已取消保存");
                SystemClipImport.Part part = clip.parts.get(i);
                try {
                    saved.record(put(db, keys, part, clip.sensitive, UUID.randomUUID(), false, current, created));
                } catch (UnreadableAttachment unavailable) {
                    saved.complete = false;
                    continue;
                }
                if (part.inspectInline) {
                    ClipboardImages.Contents contents = inline.read(part.text, part.html);
                    try {
                        if (contents.keepHtml && part.text != null && !part.text.isEmpty() && !part.text.equals(part.html)) {
                            put(db, keys, new SystemClipImport.Part(part.html, null), clip.sensitive,
                                    UUID.randomUUID(), false, current, created);
                        }
                        for (ClipboardImages.Image image : contents.images) {
                            String name = "复制图片." + StickerLibrary.extension(image.mime);
                            saved.record(putBody(db, keys, clip.sensitive, UUID.randomUUID(), false, current, created,
                                    true, image.mime, name, name, new ByteArrayInputStream(image.bytes)));
                        }
                    } finally {
                        for (ClipboardImages.Image image : contents.images) Arrays.fill(image.bytes, (byte)0);
                    }
                }
            }
        });
        return saved;
    }

    void saveSharedFile(InputStream source, String mime, String name, BooleanSupplier current) throws Problem {
        writeItems(current, (db, keys, created) ->
                putBody(db, keys, true, UUID.randomUUID(), false, current, created, true, mime, name, name, source));
    }
    private interface WriteItems {
        void run(SQLiteDatabase db, ClipCipher keys, List<File> created) throws Exception;
    }
    private void writeItems(BooleanSupplier current, WriteItems writer) throws Problem {
        access((db, keys) -> {
            List<File> created = new ArrayList<>();
            boolean committed = false;
            try {
                db.beginTransaction();
                try {
                    writer.run(db, keys, created);
                    if (!current.getAsBoolean()) throw new Problem("已取消保存");
                    if (!created.isEmpty()) syncDirectory(bodies);
                    db.setTransactionSuccessful();
                } finally { db.endTransaction(); }
                committed = true;
            } finally { finishFiles(created, committed); }
            return null;
        });
    }
    // Check the exact saved ID under the same lock as delete, clear and sensitivity upgrades.
    Entry stickerSource(UUID id, BooleanSupplier permitted, Runnable publish) throws Problem {
        synchronized (LOCK) {
            if (!database.isFile()) return null;
            return access((db, keys) -> {
                try (Cursor c = db.rawQuery("SELECT id,meta FROM clips WHERE id=? AND secret=0", new String[]{id.toString()})) {
                    if (!c.moveToFirst()) return null;
                    Entry source = entry(keys, c);
                    if (!source.attachment || !permitted.getAsBoolean()) return null;
                    if (publish != null) publish.run();
                    return source;
                }
            });
        }
    }
    private static Entry entry(ClipCipher keys, Cursor c) throws Exception {
        UUID id = UUID.fromString(c.getString(0)); byte[] meta = keys.unseal(id, c.getBlob(1));
        return new Entry(id, new JSONObject(new String(meta, StandardCharsets.UTF_8)));
    }
    Page page(long offset) throws Problem {
        return page(offset, true);
    }
    Page page(long offset, boolean pinnedFirst) throws Problem {
        return access((db, keys) -> {
            long count = DatabaseUtils.longForQuery(db,"SELECT count(*) FROM clips",null);
            long start = Math.max(0,Math.min(offset, (Math.max(1,count)-1) / PAGE_SIZE * PAGE_SIZE));
            List<Preview> rows = new ArrayList<>();
            String order = pinnedFirst ? "pinned DESC,seq DESC" : "seq DESC";
            try (Cursor c = db.rawQuery("SELECT id,meta,pinned,secret FROM clips ORDER BY "+order+" LIMIT "+PAGE_SIZE+" OFFSET "+start, null)) {
                while (c.moveToNext()) {
                    Entry e = entry(keys, c); rows.add(new Preview(e.id, c.getInt(3) != 0 ? "••••  敏感内容" : e.line, c.getInt(2) != 0));
                }
            }
            return new Page(start, count, rows);
        });
    }
    Entry entry(UUID id) throws Problem {
        return access((db,keys) -> {
            try (Cursor c = id == null ? db.rawQuery("SELECT id,meta FROM clips ORDER BY seq DESC LIMIT 1", null)
                    : db.rawQuery("SELECT id,meta FROM clips WHERE id=?", new String[]{id.toString()})) {
                if (!c.moveToFirst()) throw new Problem("私人条目为空或已删除");
                return entry(keys,c);
            }
        });
    }
    void copyBody(UUID id, OutputStream out) throws Problem {
        // A slow receiving app must not hold the vault lock while it drains its granted attachment.
        ClipCipher cipher;
        synchronized (LOCK) {
            if (!database.isFile() || !body(id).isFile()) throw new Problem("条目已删除或内容不可读取");
            cipher = access((db, keys) -> keys);
        }
        try (FileInputStream in = new FileInputStream(body(id))) { cipher.read(in,id,out); }
        catch (Exception e) { throw new Problem("条目已删除或内容不可读取"); }
    }
    String text(UUID id) throws Problem {
        Entry e = entry(id); if (e.attachment) throw new Problem("这是一份附件");
        ByteArrayOutputStream out = new ByteArrayOutputStream(); copyBody(e.id,out);
        byte[] raw=out.toByteArray(); try { return ByteBuffer.wrap(raw).asCharBuffer().toString(); } finally { Arrays.fill(raw,(byte)0); }
    }
    void pin(UUID id) throws Problem {
        access((db,keys) -> { db.execSQL("UPDATE clips SET pinned=1-pinned WHERE id=?",new Object[]{id.toString()}); return null; });
    }
    void remove(UUID id) throws Problem {
        access((db,keys) -> { mark(id); db.delete("clips","id=?",new String[]{id.toString()}); if (body(id).delete() || !body(id).exists()) pending(id).delete(); return null; });
    }
    void clear() throws Problem {
        synchronized (LOCK) {
            try {
                // Wipe the legacy vault first so an interrupted reset cannot re-import it.
                legacy.erase();
                if (database.exists() && !SQLiteDatabase.deleteDatabase(database)) throw new IOException();
                wrapped.erase();
                File[] files = bodies.listFiles(); if (files != null) for (File f : files) if (!f.delete()) throw new IOException();
            } catch (Exception e) { throw new Problem("清空失败，请重试"); }
        }
    }
}
