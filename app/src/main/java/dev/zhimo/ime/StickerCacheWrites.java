package dev.zhimo.ime;

import android.Manifest;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Build;
import java.io.*;
import java.nio.channels.Channels;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;

/** Opt-in scanner for complete animations written by the two supported sources. */
final class StickerCacheWrites {
    static final String WECHAT = "com.tencent.mm";
    static final String DOUYIN = "com.ss.android.ugc.aweme";
    private static final String SESSION = "session";
    private static final Object SCAN_LOCK = new Object();
    private static final android.os.Handler MAIN = new android.os.Handler(android.os.Looper.getMainLooper());
    private static Runnable catchUp;

    static String[] permissionNames() {
        if (Build.VERSION.SDK_INT >= 34) return new String[]{
                Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED};
        if (Build.VERSION.SDK_INT >= 33) return new String[]{Manifest.permission.READ_MEDIA_IMAGES};
        return new String[]{Manifest.permission.READ_EXTERNAL_STORAGE};
    }

    static boolean hasPermission(Context context) {
        for (String name : permissionNames())
            if (context.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED) return true;
        return false;
    }

    static SharedPreferences settings(Context context) {
        return context.getSharedPreferences("sticker_cache_writes", Context.MODE_PRIVATE);
    }

    static boolean enabled(Context context) { return settings(context).contains(SESSION); }

    static synchronized void setEnabled(Context context, boolean enable) {
        SharedPreferences prefs = settings(context);
        if (enable == prefs.contains(SESSION)) return;
        SharedPreferences.Editor editor = prefs.edit().clear();
        if (enable) {
            long now = System.currentTimeMillis();
            if (!hasPermission(context)) return;
            if (Build.VERSION.SDK_INT >= 29) StickerCacheMedia.baseline(context, editor);
            else {
                // Some emulated/legacy volumes truncate modification times to whole seconds.
                // Activate at a representable boundary so new writes in the first second count
                // without also taking files written before the user enabled collection.
                long waitMs = (1000 - now % 1000) % 1000;
                android.os.SystemClock.sleep(waitMs);
                now += waitMs;
                if (!hasPermission(context)) return;
            }
            editor.putString(SESSION, UUID.randomUUID().toString()).putLong("start", now);
        }
        editor.apply();
        if (!enable) {
            StickerCacheObserver.clear();
            if (catchUp != null) MAIN.removeCallbacks(catchUp);
            catchUp = null;
        }
    }

    static boolean allowed(Context context) {
        if (!enabled(context) || !hasPermission(context) || new Prefs(context).incognito()) return false;
        KeyguardManager lock = context.getSystemService(KeyguardManager.class);
        return lock != null && !lock.isDeviceLocked();
    }

    static int scan(Context context) {
        synchronized (SCAN_LOCK) {
            String session = settings(context).getString(SESSION, null);
            if (session == null || !allowed(context)) return 0;
            File state = new File(context.getNoBackupFilesDir(), "sticker-cache-writes.db");
            try (SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(state, null)) {
                db.execSQL("CREATE TABLE IF NOT EXISTS handled (digest TEXT PRIMARY KEY)");
                // Store a hash of the row key or file path, never an album path or an account identifier.
                db.execSQL("CREATE TABLE IF NOT EXISTS scanned (source TEXT PRIMARY KEY, stamp TEXT, retryAt INTEGER)");
                if (db.getVersion() == 0) {
                    db.beginTransaction();
                    try {
                        db.execSQL("ALTER TABLE scanned ADD COLUMN attempts INTEGER NOT NULL DEFAULT 0");
                        db.setVersion(1);
                        db.setTransactionSuccessful();
                    } finally { db.endTransaction(); }
                }
                db.execSQL("CREATE TABLE IF NOT EXISTS deferred (volume TEXT,id INTEGER,session TEXT,due INTEGER,first INTEGER,PRIMARY KEY(volume,id))");
                db.delete("deferred", "session!=? OR first<?", new String[]{session,
                        Long.toString(System.currentTimeMillis() - 24 * 60 * 60_000L)});
                Batch batch = new Batch(context, db, session);
                if (Build.VERSION.SDK_INT >= 29) StickerCacheMedia.scan(batch);
                else StickerCacheLegacy.scan(batch);
                if (batch.morePages) batch.wakeAfter(1000);
                if (batch.followUpMs != Integer.MAX_VALUE && batch.active())
                    scheduleFollowUp(context, batch.followUpMs);
                return batch.added;
            }
        }
    }

    private static synchronized void scheduleFollowUp(Context context, int delayMs) {
        if (catchUp != null || !enabled(context)) return;
        Context app = context.getApplicationContext();
        catchUp = () -> {
            synchronized (StickerCacheWrites.class) { catchUp = null; }
            StickerFolder.refreshCacheForJob(app, null);
        };
        MAIN.postDelayed(catchUp, delayMs);
    }

    interface Source {
        InputStream open() throws IOException;
        boolean current();
    }

    static final class Batch {
        private static final int[] LEGACY_RETRIES_MS = {1500, 6000, 24000};
        final Context context;
        private final SQLiteDatabase db;
        private final String session;
        final long start;
        boolean morePages;
        private int followUpMs = Integer.MAX_VALUE;
        private long bytes;
        private int inspected;
        private int added;
        private final byte[] buffer = new byte[64 * 1024];

        Batch(Context context, SQLiteDatabase db, String session) {
            this.context = context;
            this.db = db;
            this.session = session;
            start = settings(context).getLong("start", Long.MAX_VALUE);
        }

        boolean active() {
            return session.equals(settings(context).getString(SESSION, null)) && allowed(context);
        }

        boolean space() { return inspected < 96 && bytes < 128L * 1024 * 1024; }

        void wakeAfter(long ms) { followUpMs = Math.min(followUpMs, (int)Math.max(500, Math.min(ms, 30_000))); }

        void checkpoint(String key, long value) {
            checkpoint(settings(context).edit().putLong(key, value));
        }

        void checkpoint(SharedPreferences.Editor editor) {
            synchronized (StickerCacheWrites.class) {
                if (session.equals(settings(context).getString(SESSION, null)))
                    editor.apply();
            }
        }

        Cursor deferred(String volume) {
            return db.rawQuery("SELECT id FROM deferred WHERE volume=? AND session=? AND due<=? ORDER BY due LIMIT 12",
                    new String[]{volume, session, Long.toString(System.currentTimeMillis())});
        }

        void defer(String volume, long id, boolean retry) {
            if (!active()) return;
            if (retry) {
                long now = System.currentTimeMillis();
                db.execSQL("INSERT OR IGNORE INTO deferred(volume,id,session,due,first) VALUES(?,?,?,?,?)",
                        new Object[]{volume, id, session, now, now});
                db.execSQL("UPDATE deferred SET due=? WHERE volume=? AND id=?", new Object[]{now + 30_000L, volume, id});
            } else db.delete("deferred", "volume=? AND id=?", new String[]{volume, Long.toString(id)});
        }

        private boolean seen(String digest) {
            try (Cursor row = db.rawQuery("SELECT 1 FROM handled WHERE digest=?", new String[]{digest})) {
                return row.moveToFirst();
            }
        }

        boolean inspect(String key, String stamp, long size, String name, Source source) {
            if (size > StickerFileFormat.MAX_BYTES) return true;
            String hashed = hex(sha().digest(key.getBytes(StandardCharsets.UTF_8)));
            long now = System.currentTimeMillis();
            boolean legacy = Build.VERSION.SDK_INT <= 28;
            int attempts = 0;
            try (Cursor row = db.rawQuery("SELECT retryAt,attempts FROM scanned WHERE source=? AND stamp=?",
                    new String[]{hashed, stamp})) {
                if (row.moveToFirst()) {
                    long retry = row.getLong(0);
                    attempts = row.getInt(1);
                    if (retry == 0) return true;
                    if (retry > now) {
                        if (legacy && attempts <= LEGACY_RETRIES_MS.length) wakeAfter(retry - now + 200);
                        return false;
                    }
                }
            }
            inspected++;
            long retryAt = 0;
            try (InputStream input = source.open()) {
                if (input == null) return false;
                byte[] header = new byte[StickerFileFormat.HEADER_BYTES];
                new DataInputStream(input).readFully(header);
                bytes += header.length;
                if (StickerFileFormat.supportedHeader(header, header.length) && header[0] != (byte)0xff)
                    copyAnimation(input, header, name, size, source);
            } catch (IOException | RuntimeException incomplete) {
                // A partial or disappearing file must never block the rest of this batch. A new
                // generation, length or modification time bypasses the retry delay immediately.
                attempts++;
                long delay = 30_000L;
                if (legacy && attempts <= LEGACY_RETRIES_MS.length) {
                    // Bounded retries cover lagging cross-UID stat data or a paused writer.
                    delay = LEGACY_RETRIES_MS[attempts - 1];
                    wakeAfter(delay + 200);
                }
                retryAt = now + delay;
            }
            if (!active()) return false;
            if (!source.current()) {
                if (legacy) wakeAfter(1500);
                return false;
            }
            db.execSQL("INSERT OR REPLACE INTO scanned(source,stamp,retryAt,attempts) VALUES(?,?,?,?)",
                    new Object[]{hashed, stamp, retryAt, retryAt == 0 ? 0 : attempts});
            return retryAt == 0;
        }

        private void copyAnimation(InputStream in, byte[] header, String name, long size, Source source) throws IOException {
            File path = File.createTempFile("sticker-cache-", ".part", context.getCacheDir());
            try (RandomAccessFile scratch = new RandomAccessFile(path, "rw")) {
                if (!path.delete()) throw new IOException("无法建立临时动画文件");
                MessageDigest hash = sha();
                scratch.write(header);
                hash.update(header);
                long count = header.length;
                int n;
                boolean indexedSize = Build.VERSION.SDK_INT >= 29;
                while ((n = in.read(buffer)) != -1) {
                    count += n; bytes += n;
                    // On legacy emulated storage the directory may still advertise the old
                    // length even when the opened file already returns its full new contents.
                    if (count > StickerFileFormat.MAX_BYTES || (indexedSize && count > size) || !active())
                        throw new IOException("缓存文件或授权已变化");
                    scratch.write(buffer, 0, n);
                    hash.update(buffer, 0, n);
                }
                if (indexedSize && count != size) throw new EOFException();
                int frames = StickerFileFormat.frameCount(scratch);
                if (frames == 0) throw new IOException("动图未写完");
                if (frames < 2) return;
                String digest = hex(hash.digest());
                if (seen(digest)) return;
                if (!active() || !source.current()) throw new IOException("缓存文件或授权已变化");
                scratch.seek(0);
                try {
                    int result = StickerLibrary.get(context).importCaptured(Channels.newInputStream(scratch.getChannel()),
                            name, () -> {
                                if (!active() || !source.current()) throw new java.util.concurrent.CancellationException();
                                return true;
                            });
                    db.execSQL("INSERT OR IGNORE INTO handled(digest) VALUES(?)", new Object[]{digest});
                    added += result;
                } catch (Exception failure) {
                    throw new IOException("本次动图收录未完成", failure);
                }
            } finally { path.delete(); }
        }
    }

    private static MessageDigest sha() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    private static String hex(byte[] digest) {
        StringBuilder value = new StringBuilder(64);
        for (byte b : digest) value.append(Character.forDigit(b >>> 4 & 15, 16)).append(Character.forDigit(b & 15, 16));
        return value.toString();
    }
}
