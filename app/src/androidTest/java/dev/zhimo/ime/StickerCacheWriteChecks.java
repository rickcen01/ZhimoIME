package dev.zhimo.ime;

import android.app.job.JobScheduler;
import android.content.*;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;

/** Runs against OS permissions, the real MediaStore or legacy storage, and independent fixture UIDs. */
final class StickerCacheWriteChecks {
    private static final boolean MEDIA = Build.VERSION.SDK_INT >= 30;
    private final Context context;
    private final StickerLibrary library;
    private final String run = UUID.randomUUID().toString().replace("-", "");
    private final Set<String> files = new LinkedHashSet<>(), stickerIds = new HashSet<>();
    private final byte[] random = new byte[6];
    private final Map<byte[],String> samples = new IdentityHashMap<>();

    private StickerCacheWriteChecks(Context c) {
        context = c;
        library = StickerLibrary.get(c);
        new java.security.SecureRandom().nextBytes(random);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    static String run(Context c, String mode) throws Exception {
        StickerCacheWriteChecks checks = new StickerCacheWriteChecks(c);
        switch (mode) {
            case "sticker-cache-write-arm":
                require(StickerCacheWrites.hasPermission(c), "expected real read grant before revocation");
                StickerCacheWrites.setEnabled(c, true);
                StickerCacheWrites.scan(c);
                return "PASS armed before Android permission revocation";
            case "sticker-cache-write-revoked":
                try {
                    require(!StickerCacheWrites.hasPermission(c), "runtime permission still granted");
                    byte[] gif = checks.gif(1);
                    checks.write(CacheWriteSource.WX, "afterrevoke", gif, false);
                    StickerCacheWrites.scan(c);
                    checks.verify(gif, false);
                    return "PASS revoking Android's real runtime permission prevented import";
                } finally { checks.cleanup(); }
            case "sticker-cache-write-run":
                return checks.writes();
            default: throw new IllegalArgumentException(mode);
        }
    }

    private byte[] gif(int variant) {
        byte[] bytes = QaMedia.GIF.clone();
        System.arraycopy(random, 0, bytes, 13, random.length);
        bytes[13] ^= (byte)variant;
        return bytes;
    }

    private byte[] webp() {
        byte[] bytes = QaMedia.WEBP.clone();
        // Vary the two frame durations so earlier test dismissals cannot match this run.
        System.arraycopy(random, 0, bytes, 64, 3);
        System.arraycopy(random, 3, bytes, 112, 3);
        return bytes;
    }

    private Bundle source(String pkg, String action, String name, Bundle data) {
        data.putString("run", run);
        return context.getContentResolver().call(Uri.parse("content://" + pkg + ".zhimo_cache_qa"),
                action, name, data);
    }

    private void write(String pkg, String name, byte[] bytes, boolean pending) {
        Bundle data = new Bundle();
        data.putByteArray("bytes", bytes);
        samples.put(bytes, pkg + "/" + name);
        data.putBoolean("pending", pending);
        files.add(pkg + "/" + name);
        Bundle result = source(pkg, "write", name, data);
        require(result != null && result.getString("location") != null, "missing fixture location");
    }

    private String digest(byte[] bytes) throws Exception {
        StringBuilder value = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes))
            value.append(String.format(Locale.ROOT, "%02x", b & 255));
        return value.toString();
    }

    private void verify(byte[] bytes, boolean expected) throws Exception {
        String id = digest(bytes);
        File path = library.file(id);
        boolean indexed = library.list().stream().anyMatch(item -> id.equals(item.id));
        require(indexed == expected && path.isFile() == expected, samples.get(bytes) + " expected library membership "
                + expected + ", index=" + indexed + ", file=" + path.isFile() + " for " + id);
        if (expected) {
            stickerIds.add(id);
            require(Arrays.equals(bytes, Files.readAllBytes(path.toPath())), "original bytes differ");
            try (RandomAccessFile file = new RandomAccessFile(path, "r")) {
                require(StickerFileFormat.frameCount(file) == 2, "animation frame count");
            }
        }
    }

    private long awaitImport(byte[] bytes, long timeoutMs) throws Exception {
        File original = library.file(digest(bytes));
        long start = SystemClock.elapsedRealtime();
        while (!original.isFile() && SystemClock.elapsedRealtime() - start < timeoutMs)
            SystemClock.sleep(250);
        verify(bytes, true);
        return SystemClock.elapsedRealtime() - start;
    }

    private void cleanup() throws Exception {
        StickerCacheWrites.setEnabled(context, false);
        StickerAlbumJob.reconcile(context);
        StickerCacheWrites.settings(context).edit().commit();
        for (String key : files) {
            String[] parts = key.split("/");
            source(parts[0], "remove", parts[1], new Bundle());
        }
        for (String id : stickerIds) library.remove(id);
    }

    private String writes() throws Exception {
        StickerCacheWrites.setEnabled(context, false);
        StickerAlbumJob.reconcile(context);
        require(StickerCacheWrites.hasPermission(context), "real Android media read permission required");
        Prefs prefs = new Prefs(context);
        boolean originalIncognito = prefs.incognito();
        byte[] oldWx = gif(1), oldDy = gif(2), fresh = gif(3), animation = webp(), complete = gif(4);
        byte[] fragment = Arrays.copyOf(complete, complete.length - 5);
        byte[] unrelated = gif(5), incognito = gif(6);
        byte[] still = android.util.Base64.decode("R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==", 0);
        try {
            prefs.put("incognito", false);
            write(CacheWriteSource.WX, "old", oldWx, false);
            write(CacheWriteSource.DY, "old", oldDy, false);
            StickerCacheWrites.setEnabled(context, true);
            StickerCacheWrites.scan(context);
            StickerAlbumJob.reconcile(context);
            verify(oldWx, false); verify(oldDy, false);
            JobScheduler jobs = context.getSystemService(JobScheduler.class);
            require(jobs.getPendingJob(34) != null, "missing periodic write scan");
            if (MEDIA) require(jobs.getPendingJob(33) != null, "missing MediaStore content job");
            write(CacheWriteSource.WX, "fresh", fresh, false);
            // Do not refresh the keyboard or force a job between the write and this assertion.
            long firstMs = awaitImport(fresh, 45_000);
            write(CacheWriteSource.DY, "motion", animation, MEDIA);
            if (MEDIA) {
                StickerCacheWrites.scan(context);
                verify(animation, false);
                write(CacheWriteSource.DY, "motion", animation, false);
            }
            write(CacheWriteSource.DY, "partial", fragment, false);
            write(CacheWriteSource.DY, "still", still, false);
            write(CacheWriteSource.QA, "unrelated", unrelated, false);
            StickerCacheWrites.scan(context);
            verify(animation, true); verify(fragment, false); verify(still, false); verify(unrelated, false);
            int count = library.list().size();
            write(CacheWriteSource.DY, "duplicate", fresh, false);
            write(CacheWriteSource.DY, "partial", complete, false);
            // Cross-UID stat information may stay stale briefly after a legacy file is rewritten.
            long repairedMs = awaitImport(complete, 50_000);
            require(library.list().size() == count + 1, "duplicate created an additional entry");
            prefs.put("incognito", true);
            write(CacheWriteSource.WX, "incognito", incognito, false);
            StickerCacheWrites.scan(context);
            verify(incognito, false);
            verify(oldWx, false); verify(oldDy, false);
            return "PASS synthetic source UIDs, existing skipped, new two-frame GIF and WebP byte-identical, "
                    + "duplicate excluded, unrelated and static excluded, partial repaired, incognito blocked; "
                    + (MEDIA ? "unforced shared image notification; pending row excluded" : "legacy filesystem write observation")
                    + "; first unforced import " + firstMs + " ms; unforced repair " + repairedMs + " ms";
        } finally {
            try { cleanup(); } finally { prefs.put("incognito", originalIncognito); }
        }
    }
}
