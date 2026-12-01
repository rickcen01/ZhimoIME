package dev.zhimo.ime;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

final class AutoStickerChecks {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
    private static List<UUID> save(PrivateClipboard vault, String name, boolean sensitive) throws Exception {
        SystemClipImport.Part part = new SystemClipImport.Part(null, QaMedia.uri(name));
        return vault.save(new SystemClipImport.Snapshot(Collections.singletonList(part), 0, sensitive), () -> true);
    }
    private static String digest(byte[] bytes) throws Exception {
        StringBuilder hash = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) {
            hash.append(Character.forDigit((b & 255) >>> 4, 16)).append(Character.forDigit(b & 15, 16));
        }
        return hash.toString();
    }
    static String run(Context target) throws Exception {
        Path testDir = Files.createTempDirectory(target.getCacheDir().toPath(), "auto-sticker-qa-");
        String prefName = testDir.getFileName().toString();
        Context isolated = new ContextWrapper(target) {
            @Override public File getNoBackupFilesDir() { return testDir.toFile(); }
            @Override public File getCacheDir() { return testDir.toFile(); }
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return target.getSharedPreferences(prefName, mode);
            }
        };
        try {
            PrivateClipboard vault = new PrivateClipboard(isolated);
            StickerLibrary library = new StickerLibrary(isolated);
            Prefs prefs = new Prefs(isolated);
            check(!prefs.autoStickerCapture(), "fresh installs require opting in");
            UUID gif = save(vault, "fixture.bin", false).get(0);
            UUID webp = save(vault, "motion.jpg", false).get(0);
            check(library.importCopied(vault, gif, prefs::autoStickerCapture) == 0, "disabled collection");
            prefs.autoStickerCapture(true);
            SystemClipImport.Part link = new SystemClipImport.Part("https://example.invalid/looks-like.gif", null);
            check(vault.save(new SystemClipImport.Snapshot(Collections.singletonList(link), 0, false), () -> true).isEmpty(),
                    "a link has no attachment receipt");
            prefs.put("autoClip", false); // Exercise the callback timing gates without registering an OS listener.
            checkCallbackTiming(isolated, prefs, vault, link);
            for (android.net.Uri uri : new android.net.Uri[] {android.net.Uri.parse("file:///data/private/looks.gif"),
                    MediaUris.outbound("clip", gif.toString())}) {
                boolean rejected = false;
                try { vault.save(new SystemClipImport.Snapshot(Collections.singletonList(
                        new SystemClipImport.Part(null, uri)), 0, false), () -> true); }
                catch (PrivateClipboard.Problem expected) { rejected = true; }
                check(rejected, "inaccessible or internal file address cannot receive a receipt");
            }
            check(library.importCopied(vault, gif, prefs::autoStickerCapture) == 1, "collect the saved ID despite a newer copy");
            StickerLibrary.Item first = library.item(digest(QaMedia.GIF));
            check(first.name.endsWith(".gif") && first.mime.equals("image/gif")
                    && Arrays.equals(Files.readAllBytes(library.file(first.id).toPath()), QaMedia.GIF), "exact GIF from generic MIME");
            UUID duplicate = save(vault, "fixture.bin", false).get(0);
            check(gif.equals(duplicate) && library.importCopied(vault, duplicate, () -> true) == 0, "stable duplicate");

            File webpFile = library.file(digest(QaMedia.WEBP));
            check(library.importCopied(vault, webp, () -> !webpFile.exists()) == 0
                    && !webpFile.exists() && library.list().size() == 1, "revocation at commit rolls back disk and index");
            check(library.importCopied(vault, webp, () -> true) == 1, "ordinary mislabelled WebP");
            StickerLibrary.Item motion = library.item(digest(QaMedia.WEBP));
            check(motion.name.endsWith(".webp") && Arrays.equals(Files.readAllBytes(webpFile.toPath()), QaMedia.WEBP),
                    "animation and true extension preserved");
            library.remove(motion.id);
            check(save(vault, "motion.jpg", true).isEmpty(), "marked or protected-field copy has no sticker receipt");
            check(library.importCopied(vault, webp, () -> true) == 0 && save(vault, "motion.jpg", false).isEmpty(),
                    "stale receipt cannot publish after a sensitivity upgrade");
            ByteArrayOutputStream privateCopy = new ByteArrayOutputStream();
            vault.copyBody(webp, privateCopy);
            check(Arrays.equals(QaMedia.WEBP, privateCopy.toByteArray()), "sensitive original remains in the vault");

            UUID png = save(vault, "animated", false).get(0);
            Path encrypted = testDir.resolve("private-clips/items").resolve(png.toString());
            byte[] ciphertext = Files.readAllBytes(encrypted);
            ciphertext[ciphertext.length - 1] ^= 1;
            Files.write(encrypted, ciphertext);
            boolean corruptRejected = false;
            try { library.importCopied(vault, png, () -> true); }
            catch (PrivateClipboard.Problem expected) { corruptRejected = true; }
            check(corruptRejected && !library.file(digest(QaMedia.APNG)).exists(), "terminal authentication failure cannot publish");
            UUID invalid = save(vault, "not-an-image.gif", false).get(0);
            boolean badImageRejected = false;
            try { library.importCopied(vault, invalid, () -> true); }
            catch (java.io.IOException expected) { badImageRejected = true; }
            check(badImageRejected && library.list().size() == 1, "file extension alone cannot create a sticker");
            vault.remove(gif);
            check(library.importCopied(vault, gif, () -> true) == 0, "deleted clipboard receipt cannot publish");
            return "PASS private clipboard image collection, format, deduplication, sensitivity, revocation and integrity";
        } finally {
            target.deleteSharedPreferences(prefName);
            try (Stream<Path> files = Files.walk(testDir)) {
                for (Path path : (Iterable<Path>)files.sorted(Comparator.reverseOrder())::iterator) Files.delete(path);
            }
        }
    }
    private static void checkCallbackTiming(Context context, Prefs prefs, PrivateClipboard vault, SystemClipImport.Part part)
            throws Exception {
        // API 26 binds ClipboardManager to the constructing thread's Looper, as in ZhimoService.onCreate.
        Handler main = new Handler(Looper.getMainLooper());
        FutureTask<Void> callbacks = new FutureTask<>(() -> {
            AutoClipboard listener = new AutoClipboard(context, prefs, vault, main, Runnable::run, () -> {});
            try {
                listener.configure(true);
                SystemClipImport.Snapshot protectedCopy = new SystemClipImport.Snapshot(
                        Collections.singletonList(part), System.currentTimeMillis(), false);
                check(!listener.stickerCandidate(protectedCopy), "password editor suppresses collection");
                listener.configure(false);
                check(!listener.stickerCandidate(protectedCopy), "delayed password callback stays excluded");
                android.os.SystemClock.sleep(5);
                SystemClipImport.Snapshot ordinary = new SystemClipImport.Snapshot(protectedCopy.parts, System.currentTimeMillis(), false);
                check(listener.stickerCandidate(ordinary), "new copy after password editor is eligible");
                check(!listener.stickerCandidate(new SystemClipImport.Snapshot(ordinary.parts, ordinary.timestamp, true)),
                        "system sensitive mark suppresses collection");
                listener.invalidateStickerCapture();
                check(!listener.stickerCandidate(ordinary), "delayed callback from an earlier consent or lock session");
            } finally { listener.close(); }
            return null;
        });
        main.post(callbacks);
        callbacks.get(15, TimeUnit.SECONDS);
    }
}
