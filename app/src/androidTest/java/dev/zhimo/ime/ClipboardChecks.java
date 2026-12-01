package dev.zhimo.ime;

import android.content.Context;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.*;

/** Uses only synthetic clips on the isolated QA devices. */
final class ClipboardChecks {
    private int checks;
    private void check(boolean ok) { if (!ok) throw new AssertionError("clipboard storage check " + (checks + 1)); checks++; }
    private interface Attempt { void run() throws Exception; }
    private void rejected(Attempt action) throws Exception {
        boolean rejected = false; try { action.run(); } catch (PrivateClipboard.Problem expected) { rejected = true; } check(rejected);
    }
    int run(Context context, boolean reopen) throws Exception {
        PrivateClipboard store = new PrivateClipboard(context);
        Path path = new java.io.File(context.getNoBackupFilesDir(), "clipboard.zcv").toPath();
        String sample = "  QA-clipboard-本机\n😀\t尾  ";
        KeyStore keys = KeyStore.getInstance("AndroidKeyStore"); keys.load(null);
        if (reopen) {
            check(store.text(null).equals(sample)); check(store.previews().get(0).pinned);
            store.clear(); check(store.previews().isEmpty() && !keys.containsAlias("zhimo.clipboard.v1"));
            return checks;
        }
        store.clear(); store.save(sample, () -> true);
        check(Files.isRegularFile(path)); check(keys.containsAlias("zhimo.clipboard.v1"));
        byte[] first = Files.readAllBytes(path);
        check(!new String(first, StandardCharsets.UTF_16BE).contains("QA-clipboard"));
        check(!new String(first, StandardCharsets.UTF_8).contains("QA-clipboard")); check(store.text(null).equals(sample));
        UUID id = store.previews().get(0).id; store.pin(id); store.save("second", () -> true);
        check(store.previews().get(0).id.equals(id) && store.text(null).equals("second"));
        store.save(sample, () -> true);
        check(store.previews().size() == 2 && store.previews().get(0).id.equals(id) && store.previews().get(0).pinned);
        check(!Arrays.equals(Arrays.copyOfRange(first, 1, 13), Arrays.copyOfRange(Files.readAllBytes(path), 1, 13)));
        rejected(() -> store.save("canceled", () -> false)); check(store.text(null).equals(sample));
        char[] oversized = new char[PrivateClipboard.MAX_UNITS + 1];
        rejected(() -> store.save(new String(oversized), () -> true));
        // Build a full valid fixture in one write, then exercise the actual quota and deduplication paths.
        ByteBuffer full = ByteBuffer.allocate(4 + 23 * PrivateClipboard.MAX_ITEMS);
        full.putInt(PrivateClipboard.MAX_ITEMS);
        for (int i = 0; i < PrivateClipboard.MAX_ITEMS; i++) full.putLong(0).putLong(i).put((byte) 1).putInt(1).putChar((char)(i + 1));
        SealedFile file = new SealedFile(context, "clipboard.zcv", "zhimo.clipboard.v1", "Zhimo private clipboard v1", PrivateClipboard.MAX_BYTES);
        file.writeSnapshot(full.array());
        rejected(() -> store.save("full", () -> true)); check(store.previews().size() == PrivateClipboard.MAX_ITEMS);
        store.save("a", () -> true); check(store.text(null).equals("a") && store.previews().size() == PrivateClipboard.MAX_ITEMS);
        store.remove(store.previews().get(0).id); check(store.previews().size() == PrivateClipboard.MAX_ITEMS - 1);
        // One further maximum-size entry would exceed the byte quota, well before the row quota.
        int largeCount = 31;
        ByteBuffer large = ByteBuffer.allocate(4 + largeCount * (21 + 2 * PrivateClipboard.MAX_UNITS));
        large.putInt(largeCount);
        for (int i = 0; i < largeCount; i++) {
            large.putLong(0).putLong(i).put((byte) 0).putInt(PrivateClipboard.MAX_UNITS);
            for (int j = 0; j < PrivateClipboard.MAX_UNITS; j++) large.putChar((char) ('a' + i));
        }
        file.writeSnapshot(large.array());
        check(Arrays.equals(large.array(), file.read()));
        rejected(() -> store.save(new String(oversized, 0, PrivateClipboard.MAX_UNITS), () -> true));
        check(store.previews().size() == largeCount);
        byte[] tampered = Files.readAllBytes(path); tampered[tampered.length - 1] ^= 1; Files.write(path, tampered);
        rejected(store::previews); rejected(() -> store.save("blocked", () -> true)); check(Arrays.equals(tampered, Files.readAllBytes(path)));
        store.clear(); check(!Files.exists(path) && !keys.containsAlias("zhimo.clipboard.v1"));
        store.save(sample, () -> true); store.pin(store.previews().get(0).id);
        check(path.toFile().setLastModified(System.currentTimeMillis() - 45L * 86400000));
        check(new PrivateClipboard(context).text(null).equals(sample));
        return checks;
    }
}
