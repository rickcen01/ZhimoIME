package dev.zhimo.ime;

import android.content.Context;
import android.os.CancellationSignal;
import android.os.Environment;
import android.os.OperationCanceledException;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/** Uses the real app UID and only synthetic files on the dedicated Android 15 emulator. */
final class StickerSharedSearchChecks {
    static String run(Context context, boolean allowed) throws Exception {
        check(Environment.isExternalStorageManager() == allowed, "unexpected special access state");
        if (!allowed) {
            try {
                StickerSharedSearch.scan(context, new CancellationSignal());
                throw new AssertionError("search ran without all-files access");
            } catch (IOException expected) {
                check(expected.getMessage().contains("所有文件"), "missing all-files guidance: " + expected);
            }
            return "PASS denied all-files search requires consent";
        }

        CancellationSignal cancel = new CancellationSignal();
        cancel.cancel();
        try {
            StickerSharedSearch.scan(context, cancel);
            throw new AssertionError("cancelled search returned results");
        } catch (OperationCanceledException expected) {
            // No result should be published.
        }
        Prefs prefs = new Prefs(context);
        boolean previousPrivacy = prefs.incognito();
        try {
            prefs.put("incognito", true);
            try {
                StickerSharedSearch.scan(context, new CancellationSignal());
                throw new AssertionError("incognito search returned results");
            } catch (IOException expected) {
                check(expected.getMessage().contains("隐身"), "unexpected privacy failure: " + expected);
            }
        } finally {
            prefs.put("incognito", previousPrivacy);
        }

        // These are owned by the IME and readable. Skipping them proves the app's
        // exclusion independently of FUSE denying entry to another package's data.
        File data = File.createTempFile("zhimo-private-", ".gif", context.getExternalFilesDir(null));
        try {
            File obb = File.createTempFile("zhimo-private-", ".webp", context.getObbDir());
            try {
                Files.write(data.toPath(), QaMedia.GIF);
                Files.write(obb.toPath(), QaMedia.WEBP);
                Path media = Files.createTempDirectory(context.getExternalMediaDirs()[0].toPath(), "zhimo-search-");
                Path webp = media.resolve("wrong-name.png"), apng = media.resolve("no-extension"), still = media.resolve("static.gif");
                try {
                    Files.write(webp, QaMedia.WEBP);
                    Files.write(apng, QaMedia.APNG);
                    Files.write(still, QaMedia.STILL_PNG);
                    boolean publicMatch = false;
                    Map<String, String> selected = new HashMap<>();
                    for (StickerPathProbe.Match match : StickerSharedSearch.scan(context, new CancellationSignal()).matches) {
                        check(!match.path.contains("/Android/data/") && !match.path.contains("/Android/obb/"),
                                "shared search included a private app directory");
                        if (match.path.contains("/Download/00-Zhimo-Shared-") && match.format.equals("GIF")) publicMatch = true;
                        selected.put(match.path, match.format);
                    }
                    check(publicMatch, "missing unindexed public animation from external writer");
                    check("WebP".equals(selected.get(webp.toRealPath().toString())) &&
                            "APNG".equals(selected.get(apng.toRealPath().toString())), "missing Android/media animations");
                    check(!selected.containsKey(still.toRealPath().toString()), "static PNG accepted as animated GIF");
                } finally {
                    Files.deleteIfExists(still);
                    Files.deleteIfExists(apng);
                    Files.deleteIfExists(webp);
                    Files.deleteIfExists(media);
                }
            } finally {
                Files.deleteIfExists(obb.toPath());
            }
        } finally {
            Files.deleteIfExists(data.toPath());
        }
        return "PASS cancellation, incognito, Android/media APNG and WebP, static PNG and private tree exclusions";
    }

    private static void check(boolean value, String reason) {
        if (!value) throw new AssertionError(reason);
    }
}
