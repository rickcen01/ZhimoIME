package dev.zhimo.ime;

import android.content.Context;
import android.util.AtomicFile;
import dev.zhimo.hotwords.CommunityFeed;
import dev.zhimo.ime.core.CommunityLexicon;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.zip.GZIPInputStream;
import org.json.JSONObject;

/** A validated snapshot is shared by the decoder and settings. All callers load it off the UI thread. */
final class CommunityWords {
    private static final String PACK = "community-lexicon.tsv.gz", META = "community-lexicon.json";
    private static final int MAX_PACK = 2 * 1024 * 1024, MAX_META = 8192;
    private static CommunityWords instance;
    private final Context context;
    private final AtomicFile installed;
    private volatile State current;
    static synchronized CommunityWords get(Context context) {
        if (instance == null) instance = new CommunityWords(context.getApplicationContext());
        return instance;
    }
    CommunityWords(Context context) {
        this.context = context;
        installed = new AtomicFile(new File(context.getFilesDir(), "community-lexicon.pack"));
    }
    static final class Metadata {
        final byte[] json;
        final long version;
        final int entries, size;
        final String digest, date;
        Metadata(byte[] json) throws Exception {
            if (json.length == 0 || json.length > MAX_META) throw new IOException("词库清单大小无效");
            this.json = json;
            JSONObject data = new JSONObject(new String(json, StandardCharsets.UTF_8));
            version = data.getLong("version");
            long count = data.getLong("entries"), length = data.getLong("bytes");
            digest = data.getString("sha256");
            String sourceDate = data.getString("sourceDate");
            if (data.getInt("schema") != 1 || version <= 0 || version > 4102444800L
                    || length <= 0 || length > MAX_PACK || count <= 0 || count > 32000
                    || !digest.matches("[a-f0-9]{64}") || !data.getString("sourceCommit").matches("[a-f0-9]{40}")
                    || java.time.Instant.parse(sourceDate).getEpochSecond() != version)
                throw new IOException("词库清单无效");
            date = sourceDate.substring(0, 10);
            entries = (int) count; size = (int) length;
        }
    }
    private static final class State {
        final Metadata meta;
        final CommunityLexicon words;
        State(Metadata meta, CommunityLexicon words) { this.meta = meta; this.words = words; }
    }
    CommunityLexicon snapshot() { return state().words; }
    CommunityLexicon available() {
        State ready = current;
        return ready == null ? CommunityLexicon.EMPTY : ready.words;
    }
    Metadata metadata() { return state().meta; }
    private State state() {
        State ready = current;
        if (ready != null) return ready;
        synchronized (this) {
            if (current != null) return current;
            Metadata bundled = null;
            try (InputStream in = context.getAssets().open(META)) {
                bundled = new Metadata(readLimited(in, MAX_META));
            } catch (Exception invalid) { /* An installed pack can still serve this build. */ }
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(installed.openRead()))) {
                int length = in.readInt();
                if (length <= 0 || length > MAX_META) throw new IOException("词库清单大小无效");
                byte[] header = new byte[length];
                in.readFully(header);
                Metadata saved = new Metadata(header);
                if (bundled == null || saved.version > bundled.version)
                    current = decode(saved, readLimited(in, saved.size));
            } catch (Exception invalid) { /* Keep the bundled copy available after an interrupted or invalid restore. */ }
            if (current == null && bundled != null) {
                try (InputStream pack = context.getAssets().open(PACK)) {
                    current = decode(bundled, readLimited(pack, bundled.size));
                } catch (Exception invalid) { /* The base offline engine remains available. */ }
            }
            if (current == null) current = new State(null, CommunityLexicon.EMPTY);
            return current;
        }
    }
    // Network I/O and index building run outside the lock that the decoder uses.
    boolean update() throws Exception {
        Metadata previous = metadata();
        Exception failure = null;
        for (CommunityFeed source : CommunityFeed.values()) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            try {
                Metadata next = new Metadata(source.manifest());
                if (previous != null && next.version <= previous.version) return false;
                return install(next, source.pack(next.size));
            } catch (InterruptedIOException e) {
                if (Thread.currentThread().isInterrupted()) throw e;
                failure = e;
            } catch (Exception e) { failure = e; }
        }
        throw new IOException("无法更新社区词库", failure);
    }
    boolean install(Metadata next, byte[] pack) throws Exception {
        State candidate = decode(next, pack);
        synchronized (this) {
            Metadata previous = metadata();
            if (previous != null && next.version <= previous.version) return false;
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            FileOutputStream stream = installed.startWrite();
            try {
                DataOutputStream out = new DataOutputStream(stream);
                out.writeInt(next.json.length);
                out.write(next.json);
                out.write(pack);
                out.flush();
                installed.finishWrite(stream);
            } catch (IOException e) { installed.failWrite(stream); throw e; }
            current = candidate;
            new Prefs(context).data.edit().putLong("communityRevision", next.version).apply();
            return true;
        }
    }
    private static State decode(Metadata meta, byte[] bytes) throws Exception {
        if (bytes.length != meta.size) throw new IOException("词库长度不符");
        StringBuilder hex = new StringBuilder(64);
        for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes))
            hex.append(Character.forDigit((b >> 4) & 15, 16)).append(Character.forDigit(b & 15, 16));
        if (!meta.digest.contentEquals(hex)) throw new IOException("词库校验失败");
        try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(bytes))) {
            CommunityLexicon decoded = CommunityLexicon.read(in, meta.date);
            if (decoded.size() != meta.entries) throw new IOException("词条数量不符");
            return new State(meta, decoded);
        }
    }
    private static byte[] readLimited(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) != -1;) {
            if (out.size() + n > limit) throw new IOException("词库文件过大");
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }
}
