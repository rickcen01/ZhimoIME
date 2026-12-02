package dev.zhimo.ime;

import android.content.Context;
import android.content.ContextWrapper;
import dev.zhimo.hotwords.CommunityFeed;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.zip.GZIPOutputStream;
import org.json.JSONObject;

/** Exercise real asset loading, hash verification and atomic storage in an isolated private directory. */
final class CommunityStorageCheck {
    private static void check(boolean ok) { if (!ok) throw new AssertionError("community pack storage"); }
    static String live(Context context) throws Exception {
        StringBuilder result = new StringBuilder("PASS public dictionary feeds");
        CommunityWords store = CommunityWords.get(context);
        for (CommunityFeed source : CommunityFeed.values()) {
            CommunityWords.Metadata remote = new CommunityWords.Metadata(source.manifest());
            byte[] pack = source.pack(remote.size);
            // install validates the complete downloaded stream before ruling out an equal version.
            store.install(remote, pack);
            check(store.metadata().version >= remote.version);
            result.append("\n").append(source).append(" ").append(remote.date).append(" ")
                    .append(remote.entries).append(" entries sha256=").append(remote.digest);
        }
        return result.toString();
    }
    static String run(Context context) throws Exception {
        File dir = Files.createTempDirectory(context.getCacheDir().toPath(), "dictionary-fixture").toFile();
        Context fixture = new ContextWrapper(context) {
            @Override public File getFilesDir() { return dir; }
            @Override public android.content.SharedPreferences getSharedPreferences(String name, int mode) {
                return context.getSharedPreferences("qa-dictionary-storage", mode);
            }
        };
        try {
            CommunityWords store = new CommunityWords(fixture);
            check(store.available().size() == 0);
            CommunityWords.Metadata base = store.metadata();
            check(base != null && store.available().size() == base.entries && base.entries > 1000);
            JSONObject manifest = new JSONObject(new String(base.json, StandardCharsets.UTF_8));
            long newer = base.version + 1;
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            try (GZIPOutputStream gzip = new GZIPOutputStream(buf)) {
                gzip.write("冰杯\tbing'bei\t10\n".getBytes(StandardCharsets.UTF_8));
            }
            byte[] bytes = buf.toByteArray();
            StringBuilder hex = new StringBuilder();
            for (byte value : MessageDigest.getInstance("SHA-256").digest(bytes))
                hex.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
            manifest.put("version", newer).put("sourceDate", Instant.ofEpochSecond(newer).toString())
                    .put("entries", 1).put("bytes", bytes.length).put("sha256", hex.toString());
            CommunityWords.Metadata next = new CommunityWords.Metadata(manifest.toString().getBytes(StandardCharsets.UTF_8));
            check(store.install(next, bytes));
            check(store.metadata().version == newer && new CommunityWords(fixture).snapshot().size() == 1);
            check(!store.install(next, bytes));
            bytes[0] ^= 1;
            try { store.install(next, bytes); throw new AssertionError("corrupt update accepted"); }
            catch (IOException expected) { check(store.metadata().version == newer); }
            File pack = new File(dir, "community-lexicon.pack");
            Files.write(pack.toPath(), new byte[]{0, 0, 0, 2, 1, 2});
            check(new CommunityWords(fixture).metadata().version == base.version);
            return "PASS bundled index, verified update, restart, replay, corrupt update and bundled recovery";
        } finally {
            fixture.getSharedPreferences("preferences", 0).edit().clear().commit();
            File[] files = dir.listFiles();
            if (files != null) for (File file : files) file.delete();
            dir.delete();
        }
    }
}
