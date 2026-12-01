package dev.zhimo.ime;

import android.content.*;
import android.net.Uri;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import java.io.*;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

final class StickerFolderChecks {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    private static int reads(ContentResolver resolver, Uri fixture) {
        return resolver.call(fixture, "reads", null, null).getInt("reads");
    }
    private static boolean hasGrant(ContentResolver resolver, Uri tree) {
        for (UriPermission grant : resolver.getPersistedUriPermissions())
            if (tree.equals(grant.getUri()) && grant.isReadPermission() && !grant.isWritePermission()) return true;
        return false;
    }
    private static StickerLibrary.Item find(StickerLibrary library, String name, Set<String> original) throws Exception {
        for (StickerLibrary.Item item : library.list())
            if (name.equals(item.name) && !original.contains(item.id)) return item;
        throw new AssertionError("missing fixture " + name);
    }
    private static void original(ContentResolver resolver, Uri tree, String document, StickerLibrary library,
                                 StickerLibrary.Item item) throws IOException {
        Uri source = DocumentsContract.buildDocumentUriUsingTree(tree, document);
        try (InputStream in = resolver.openInputStream(source); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[1024]; int n;
            while ((n = in.read(buffer)) != -1) bytes.write(buffer, 0, n);
            File stored = library.file(item.id);
            check(Arrays.equals(bytes.toByteArray(), Files.readAllBytes(stored.toPath())), "byte identity: " + item.name);
            try (RandomAccessFile image = new RandomAccessFile(stored, "r")) {
                check(StickerFileFormat.frameCount(image) == 2, "preserved both frames: " + item.name);
            }
        }
    }
    private static void formatChecks(File state) throws IOException {
        File path = new File(state, "frames.bin");
        try (RandomAccessFile image = new RandomAccessFile(path, "rw")) {
            for (byte[] data : Arrays.asList(QaMedia.GIF, QaMedia.WEBP, QaMedia.APNG)) {
                image.setLength(0); image.seek(0); image.write(data);
                check(StickerFileFormat.frameCount(image) == 2, "two frame blocks in original");
                image.setLength(data.length - 1);
                check(StickerFileFormat.frameCount(image) == 0, "truncated end of animation");
            }
            image.setLength(0); image.seek(0); image.write(QaMedia.GIF, 0, QaMedia.GIF.length - 5);
            image.write(0x3b);
            check(StickerFileFormat.frameCount(image) == 0, "GIF trailer inside unfinished frame");
            image.setLength(0); image.seek(0); image.write(QaMedia.APNG);
            image.seek(41); image.writeInt(20); // acTL declares twenty, only two fcTL chunks exist.
            check(StickerFileFormat.frameCount(image) == 0, "APNG frame count mismatch");
            image.setLength(0); image.seek(0); image.write(QaMedia.WEBP);
            image.seek(48); image.writeInt(0xffffffff); // ANMF length exceeds its enclosing RIFF.
            check(StickerFileFormat.frameCount(image) == 0, "oversized WebP frame chunk");
        } finally { path.delete(); }
    }
    static String run(Context target) throws Exception {
        File state = Files.createTempDirectory(target.getCacheDir().toPath(), "folder-qa").toFile();
        Context local = new ContextWrapper(target) {
            @Override public Context getApplicationContext() { return this; }
            @Override public File getNoBackupFilesDir() { return state; }
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return target.getSharedPreferences("qa-sticker-folder-" + name, mode);
            }
        };
        ContentResolver resolver = local.getContentResolver();
        Uri first = StickerFolderFixture.tree("A"), second = StickerFolderFixture.tree("B");
        StickerLibrary library = StickerLibrary.get(target);
        Set<String> originals = new HashSet<>();
        for (StickerLibrary.Item item : library.list()) originals.add(item.id);
        Prefs options = new Prefs(local);
        StickerFolder.clear(local);
        try {
            formatChecks(state);
            resolver.call(first, "reset", null, null);
            for (Uri tree : Arrays.asList(first, second)) {
                resolver.call(tree, "grant", DocumentsContract.getTreeDocumentId(tree), null);
                Intent result = new Intent().setData(tree).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                check(StickerFolder.select(local, result) && StickerFolder.select(local, result), "idempotent grant");
                check(hasGrant(resolver, tree), "persisted read only");
            }
            check(StickerFolder.entries(local).size() == 2, "two independent albums");
            options.autoStickerCapture(false);
            check(StickerFolder.scan(local) == 0 && reads(resolver, first) == 0, "disabled opens no files");
            CountDownLatch disabled = new CountDownLatch(1);
            StickerFolder.refreshForJob(local, () -> {
                if (Looper.myLooper() == Looper.getMainLooper()) disabled.countDown();
            });
            check(disabled.await(5, TimeUnit.SECONDS), "disabled job still completes on main");
            options.autoStickerCapture(true);
            options.put("incognito", true);
            check(StickerFolder.scan(local) == 0 && reads(resolver, first) == 0, "incognito opens no files");
            options.put("incognito", false);
            check(StickerFolder.scan(local) == 2, "extensionless GIF and mislabeled WebP imported; truncated APNG deferred");
            StickerLibrary.Item gif = find(library, "a.gif", originals);
            original(resolver, first, "a", library, gif);
            original(resolver, second, "b", library, find(library, "b.webp", originals));
            int before = reads(resolver, first);
            check(StickerFolder.scan(local) == 0 && reads(resolver, first) == before + 1,
                    "only incomplete image reopened; unchanged unrelated files were skipped");
            library.remove(gif.id);
            resolver.call(first, "advance", null, null);
            check(StickerFolder.scan(local) == 1, "completed file recovered without resurrecting renamed duplicate");
            original(resolver, first, "partial", library, find(library, "partial.png", originals));
            for (StickerLibrary.Item item : library.list()) check(!gif.id.equals(item.id), "deleted GIF stays deleted");
            before = reads(resolver, first);
            CountDownLatch callbacks = new CountDownLatch(2);
            Runnable done = () -> { if (Looper.myLooper() == Looper.getMainLooper()) callbacks.countDown(); };
            StickerFolder.refreshForJob(local, done);
            StickerFolder.refreshForJob(local, done);
            check(callbacks.await(10, TimeUnit.SECONDS) && reads(resolver, first) == before, "jobs share incremental scans and finish");
            resolver.call(first, "advance", null, null);
            check(StickerFolder.scan(local) == 2, "changed original and formerly unrelated same-size file imported");
            original(resolver, first, "replacement", library, find(library, "replacement.gif", originals));
            StickerFolder.remove(local, second);
            check(!hasGrant(resolver, second) && hasGrant(resolver, first) && StickerFolder.entries(local).size() == 1,
                    "removing one tree releases only its grant");
            resolver.releasePersistableUriPermission(first, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            check(StickerFolder.scan(local) == 0 && !StickerFolder.configured(local), "revocation drops stale configuration");
            return "PASS two persisted read-only trees, two-frame GIF/WebP/APNG bytes despite wrong names and MIME, "
                    + "incremental non-images, replacement with GIF, partial file retry, deletion and rename, job completion and revocation";
        } finally {
            StickerFolder.clear(local);
            for (StickerLibrary.Item item : library.list())
                if (!originals.contains(item.id) && Arrays.asList("a.gif", "b.webp", "partial.png", "renamed.gif", "replacement.gif").contains(item.name))
                    library.remove(item.id);
            target.deleteSharedPreferences("qa-sticker-folder-preferences");
            target.deleteSharedPreferences("qa-sticker-folder-sticker-folders");
            File[] files = state.listFiles();
            if (files != null) for (File f : files) f.delete();
            state.delete();
        }
    }

    /** Leave the app UI closed. Only framework delivery of the MediaStore job can open this tree. */
    static String mediaJob(Context target) throws Exception {
        check(android.os.Build.VERSION.SDK_INT >= 29, "live MediaStore fixture requires Android 10+");
        check(StickerFolder.entries(target).isEmpty(), "use the isolated test emulator without configured user albums");
        Uri tree = StickerFolderFixture.tree("M");
        ContentResolver resolver = target.getContentResolver();
        Prefs settings = new Prefs(target);
        boolean previouslyOn = settings.autoStickerCapture(), incognito = settings.incognito();
        StickerLibrary library = StickerLibrary.get(target);
        String id = null;
        try {
            resolver.call(tree, "clean-media", null, null);
            resolver.call(tree, "grant", "M", null);
            check(StickerFolder.select(target, new Intent().setData(tree).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)),
                    "system folder grant");
            settings.put("incognito", false);
            settings.autoStickerCapture(true);
            StickerAlbumJob.reconcile(target);
            android.app.job.JobScheduler scheduler = target.getSystemService(android.app.job.JobScheduler.class);
            check(scheduler.getAllPendingJobs().stream().anyMatch(job ->
                    StickerAlbumJob.class.getName().equals(job.getService().getClassName())), "MediaStore job registered");
            String media = resolver.call(tree, "save-media", null, null).getString("source");
            Uri document = DocumentsContract.buildDocumentUriUsingTree(tree, "saved");
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            try (InputStream in = resolver.openInputStream(document)) {
                byte[] buffer = new byte[1024]; int n;
                while ((n = in.read(buffer)) != -1) sha.update(buffer, 0, n);
            }
            byte[] expected = sha.digest();
            StringBuilder hex = new StringBuilder(64);
            for (byte b : expected) hex.append(String.format(Locale.US, "%02x", b & 255));
            id = hex.toString();
            long start = SystemClock.elapsedRealtime();
            long deadline = start + 60000;
            boolean present = false;
            do {
                try { present = library.item(id) != null; } catch (FileNotFoundException pending) { SystemClock.sleep(250); }
            } while (!present && SystemClock.elapsedRealtime() < deadline);
            check(present && Arrays.equals(expected, sha.digest(Files.readAllBytes(library.file(id).toPath()))),
                    "background job imported exact bytes within 60 seconds");
            long firstMs = SystemClock.elapsedRealtime() - start;
            library.remove(id);
            int before = resolver.call(tree, "media-lists", null, null).getInt("count");
            // Wait for the previous callback to replace the single-use content job before the next event.
            SystemClock.sleep(1000);
            resolver.call(tree, "save-media", null, null);
            deadline = SystemClock.elapsedRealtime() + 60000;
            int after;
            do {
                SystemClock.sleep(250);
                after = resolver.call(tree, "media-lists", null, null).getInt("count");
            } while (after <= before && SystemClock.elapsedRealtime() < deadline);
            check(after > before, "second media change delivered a fresh background job");
            try { library.item(id); throw new AssertionError("background job resurrected a removed sticker"); }
            catch (FileNotFoundException expectedRemoval) { /* Explicit deletion survives the second dispatch. */ }
            return "PASS real MediaStore row " + media + ", system-dispatched content jobs, no forced runs, "
                    + "GIF SHA-256=" + id + ", first import " + firstMs + " ms, verified second scan after deletion";
        } finally {
            StickerFolder.remove(target, tree);
            settings.autoStickerCapture(previouslyOn);
            settings.put("incognito", incognito);
            StickerAlbumJob.reconcile(target);
            resolver.call(tree, "clean-media", null, null);
            if (id != null) library.remove(id);
        }
    }
}
