package dev.zhimo.ime;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.PersistableBundle;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** Only synthetic files on the dedicated QA emulator. The writer is a separate app from the IME. */
final class CopiedImageChecks {
    private static final String CAPTION = "QA 图文配文";
    private static final String OPAQUE = "QA 仅文字标记";
    private static final String UNREADABLE = "QA 缺少附件仍可保存配文";
    private static String encoded(byte[] bytes) { return Base64.getEncoder().encodeToString(bytes); }
    private static String data(String type, byte[] bytes) { return "data:image/" + type + ";base64," + encoded(bytes); }
    private static byte[] jpeg() {
        Bitmap bitmap = Bitmap.createBitmap(4, 3, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(0xffabcdef);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.JPEG, 78, bytes); bitmap.recycle();
        return bytes.toByteArray();
    }
    static void write(Consumer<ClipData> copy) {
        copy.accept(ClipData.newPlainText("QA", OPAQUE));
        copy.accept(ClipData.newPlainText("QA", encoded(QaMedia.GIF)));
        String html = "<p>文字<img src='https://example.invalid/preview.gif'><IMG SRC=\""
                + data("png", QaMedia.APNG) + "\"></p>";
        copy.accept(ClipData.newHtmlText("QA", CAPTION, html));
        copy.accept(ClipData.newPlainText("QA", data("jpeg", jpeg())));
        copy.accept(ClipData.newRawUri("QA", Uri.parse(data("png", QaMedia.STILL_PNG))));
        Intent view = new Intent(Intent.ACTION_VIEW).setDataAndType(QaMedia.uri("motion.jpg"), "application/octet-stream");
        copy.accept(new ClipData("QA", new String[]{"text/vnd.android.intent"},
                new ClipData.Item("QA 原文件优先", "<img src='" + data("gif", QaMedia.GIF) + "'>", view, null)));
        copy.accept(ClipData.newPlainText("QA", data("gif", Arrays.copyOf(QaMedia.GIF, QaMedia.GIF.length - 1))));
        copy.accept(ClipData.newPlainText("QA", data("png", QaMedia.GIF) + "!"));
        copy.accept(ClipData.newPlainText("QA", "https://example.invalid/photo.gif"));
        copy.accept(ClipData.newPlainText("QA", QaMedia.uri("fixture.gif").toString()));
        Intent hidden = new Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, QaMedia.uri("fixture.gif"));
        copy.accept(ClipData.newIntent("QA", hidden));
        byte[] privateGif = QaMedia.GIF.clone(); privateGif[13] ^= 0x1f;
        ClipData sensitive = ClipData.newPlainText("QA", data("gif", privateGif));
        PersistableBundle flag = new PersistableBundle(); flag.putBoolean("android.content.extra.IS_SENSITIVE", true);
        sensitive.getDescription().setExtras(flag); copy.accept(sensitive);
    }

    static void missing(Consumer<ClipData> copy) {
        copy.accept(new ClipData("QA", new String[]{"text/plain", "image/gif"}, new ClipData.Item(UNREADABLE, null,
                QaMedia.uri("nonexistent.gif"))));
    }

    static String verify(Context context) throws Exception {
        StickerLibrary library = StickerLibrary.get(context);
        byte[][] samples = {QaMedia.GIF, QaMedia.WEBP, QaMedia.APNG, QaMedia.STILL_PNG, jpeg()};
        String[] mimes = {"image/gif", "image/webp", "image/png", "image/png", "image/jpeg"};
        int[] frames = {2, 2, 2, 1, 1};
        for (int i = 0; i < samples.length; i++) {
            String hash = StickerLibrary.hex(MessageDigest.getInstance("SHA-256").digest(samples[i]));
            StickerLibrary.Item item = library.item(hash);
            check(item != null && mimes[i].equals(item.mime), "Missing fixture " + i);
            byte[] stored = Files.readAllBytes(library.file(hash).toPath());
            check(Arrays.equals(samples[i], stored) && StickerFileFormat.frameCount(stored) == frames[i], "Changed fixture " + i);
        }
        check(library.list().size() == samples.length, "Unexpected previews, damaged images, URLs or sensitive copies");
        String gifId = StickerLibrary.hex(MessageDigest.getInstance("SHA-256").digest(QaMedia.GIF));
        check(library.matchesOriginal(gifId, QaMedia.uri("fixture.gif")), "Local original comparison rejected the identical file");
        for (String file : new String[]{"different.gif", "longer.gif", "shorter.gif"}) {
            check(!library.matchesOriginal(gifId, QaMedia.uri(file)), "Accepted a byte difference in " + file);
        }
        ClipboardImages.Contents malformed = new ClipboardImages().read(CAPTION, "<img src='data:image/gif;base64,R0lG!'>");
        check(malformed.images.isEmpty() && malformed.keepHtml, "Malformed rich copy lost its fallback text");
        PrivateClipboard vault = PrivateClipboard.get(context);
        Set<String> expected = new HashSet<>(Arrays.asList(CAPTION, OPAQUE, UNREADABLE));
        for (PrivateClipboard.Preview row : vault.page(0).rows) {
            if (expected.contains(row.line)) expected.remove(vault.text(row.id));
        }
        check(expected.isEmpty(), "Missing plain text or caption " + expected);
        List<SystemClipImport.Part> parts = new ArrayList<>();
        Intent ownGrant = new Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, QaMedia.uri("fixture.gif"));
        ownGrant.setClipData(ClipData.newRawUri("QA", QaMedia.uri("fixture.gif")));
        SystemClipImport.append(new ClipData.Item(ownGrant), parts);
        check(parts.size() == 1 && parts.get(0).uri == null && !parts.get(0).inspectInline, "Undelegated URI was followed");
        parts.clear();
        SystemClipImport.append(new ClipData.Item("caption", "<img src='" + data("gif", QaMedia.GIF)
                + "'>", null, QaMedia.uri("motion.jpg")), parts);
        check(parts.size() == 2 && !parts.get(0).inspectInline, "An embedded preview was preferred to a supplied file");
        return "PASS five byte-identical files, frame counts 2/2/2/1/1, captions, unreadable attachments, privacy and rejected inputs";
    }
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
