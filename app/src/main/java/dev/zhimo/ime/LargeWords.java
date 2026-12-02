package dev.zhimo.ime;

import android.content.Context;
import android.util.AtomicFile;
import dev.zhimo.hotwords.CommunityFeed;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.*;
import java.util.*;
import java.util.zip.GZIPInputStream;

/** Downloaded indexes are immutable. The active manifest changes only after the new index is usable. */
final class LargeWords {
    private static LargeWords instance;
    static synchronized LargeWords get(Context c) {
        if (instance == null) instance = new LargeWords(c.getApplicationContext());
        return instance;
    }
    private final Context context;
    private final File indexes, parts;
    private final AtomicFile pointer;
    private volatile LargeLexicon active;
    private volatile LargePack installed;
    private volatile boolean cachedParts;
    private boolean restored;
    private volatile Thread task;
    private volatile boolean cancelRequested;
    private volatile String status = "";
    LargeWords(Context c) {
        context = c;
        indexes = new File(c.getNoBackupFilesDir(), "extended-lexicon");
        parts = new File(c.getCacheDir(), "extended-lexicon");
        pointer = new AtomicFile(new File(indexes, "installed.json"));
    }
    LargeLexicon available() { return active; }
    LargePack installed() { return installed; }
    boolean busy() { return task != null; }
    boolean pausing() { return busy() && cancelRequested; }
    boolean hasCachedParts() { return cachedParts; }
    String status() { return status; }
    LargePack bundledManifest() throws Exception { return LargePack.read(context.getAssets().open("extended-lexicon.json")); }
    private File database(LargePack p) { return new File(indexes, p.expandedDigest + ".sqlite"); }
    private File chunk(LargePack p, int index) { return new File(parts, p.hashes[index] + ".part"); }
    synchronized void restore() {
        if (restored) return;
        restored = true;
        String[] cached = parts.list();
        cachedParts = cached != null && cached.length != 0;
        LargePack saved = null;
        try {
            saved = LargePack.read(pointer.openRead());
            File db = database(saved);
            if (db.length() != saved.expandedBytes) throw new IOException("本机扩展词库不完整");
            active = LargeLexicon.open(db, saved.entries);
            installed = saved;
        } catch (FileNotFoundException empty) { /* No pack has been installed. */ }
        catch (Exception invalid) { status = "本机扩展词库需要重新下载"; }
        cleanIndexes(saved);
    }
    synchronized void startUpdate() {
        if (task != null) return;
        cancelRequested = false;
        status = "正在检查扩展词库…";
        task = new Thread(() -> runUpdate(false), "extended-dictionary-update");
        task.start();
    }
    void updateInstalled() {
        restore();
        synchronized (this) {
            if (task != null || installed == null || !new Prefs(context).largeWords()) return;
            cancelRequested = false;
            task = Thread.currentThread();
        }
        runUpdate(true);
    }
    synchronized void cancel() {
        if (task == null) return;
        cancelRequested = true; task.interrupt();
    }
    synchronized void cancelJob(Thread owner) { if (owner != null && owner == task) cancel(); }

    private void runUpdate(boolean scheduled) {
        try {
            restore();
            // Skip first-time installation from a scheduled check, including races with removal.
            if (scheduled && installed == null) return;
            LargePack bundled = null, next = null; CommunityFeed primary = CommunityFeed.GITHUB;
            try { bundled = bundledManifest(); } catch (Exception invalid) { /* Try the published metadata. */ }
            for (CommunityFeed source : CommunityFeed.values()) {
                interrupted();
                try { next = new LargePack(source.extendedManifest()); primary = source; break; }
                catch (Exception unavailable) { interrupted(); }
            }
            // The APK pins a known public edition. This also lets a completed download resume offline.
            if (bundled != null && (next == null || next.version < bundled.version) &&
                    (installed == null || installed.version < bundled.version)) next = bundled;
            if (next == null) throw new IOException("无法取得扩展词库清单");
            LargePack old = installed;
            if (old != null && next.version <= old.version) { status = "未发现更新"; return; }
            install(next, primary);
            status = "扩展词库已就绪";
        } catch (Exception failure) {
            status = (cancelRequested || Thread.currentThread().isInterrupted()) ? "已暂停，可继续下载" :
                    failure instanceof SpaceException ? "存储空间不足，腾出空间后可继续" : "未能完成更新，可重试并继续已校验的分片";
        } finally {
            synchronized (this) { task = null; }
        }
    }
    private static final class SpaceException extends IOException {}
    private void interrupted() throws InterruptedIOException {
        if (cancelRequested || Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }
    private static void mkdir(File dir) throws IOException {
        if (!dir.mkdirs() && !dir.isDirectory()) throw new IOException("无法创建词库目录");
    }
    private static void move(File from, File to) throws IOException {
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }
    private boolean verified(File file, long size, String digest) throws IOException {
        if (!file.isFile() || file.length() != size) return false;
        MessageDigest hash = LargePack.sha256();
        try (InputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[65536];
            for (int n; (n = in.read(buf)) != -1;) { interrupted(); hash.update(buf, 0, n); }
        }
        return LargePack.hex(hash.digest()).equals(digest);
    }
    private void install(LargePack next, CommunityFeed primary) throws Exception {
        mkdir(indexes); mkdir(parts);
        Set<String> needed = new HashSet<>();
        for (String hash : next.hashes) needed.add(hash + ".part");
        cleanParts(needed);
        long missing = 0;
        boolean[] cached = new boolean[next.sizes.length];
        for (int i = 0; i < cached.length; i++) {
            cached[i] = verified(chunk(next, i), next.sizes[i], next.hashes[i]);
            if (!cached[i]) missing += next.sizes[i];
        }
        if (indexes.getUsableSpace() < next.expandedBytes + missing + (16L << 20)) throw new SpaceException();
        long done = next.bytes - missing;
        for (int i = 0; i < cached.length; i++) {
            if (cached[i]) continue;
            interrupted();
            status = "正在下载扩展词库 " + (100L * done / next.bytes) + "%（" + (i + 1) + "/" + cached.length + "）";
            primary = downloadChunk(next, i, primary);
            done += next.sizes[i];
        }
        status = "正在解压并校验本机索引…";
        File staging = new File(indexes, "installing.tmp");
        LargeLexicon candidate = null;
        try {
            expand(next, staging);
            candidate = LargeLexicon.open(staging, next.entries);
            candidate.verifyIntegrity();
            candidate.close(); candidate = null;
            interrupted();
            File target = database(next);
            move(staging, target);
            candidate = LargeLexicon.open(target, next.entries);
            interrupted();
            FileOutputStream out = pointer.startWrite();
            try { out.write(next.json); pointer.finishWrite(out); }
            catch (IOException invalid) { pointer.failWrite(out); throw invalid; }
            LargeLexicon old = active;
            active = candidate; candidate = null; installed = next;
            revision();
            if (old != null) old.close();
            cleanIndexes(next); cleanParts(Collections.emptySet());
        } finally { if (candidate != null) candidate.close(); staging.delete(); }
    }
    private CommunityFeed downloadChunk(LargePack next, int i, CommunityFeed primary) throws IOException {
        File incoming = new File(parts, "incoming.tmp");
        CommunityFeed alternate = primary == CommunityFeed.GITHUB ? CommunityFeed.GITLAB : CommunityFeed.GITHUB;
        IOException failure = null;
        for (CommunityFeed source : new CommunityFeed[]{primary, alternate}) {
            interrupted();
            MessageDigest digest = LargePack.sha256();
            try {
                try (OutputStream out = new DigestOutputStream(new FileOutputStream(incoming), digest)) {
                    source.extendedPart(next.version, i, next.sizes[i], out, () -> cancelRequested);
                }
                if (!LargePack.hex(digest.digest()).equals(next.hashes[i])) throw new IOException("分片校验失败");
                move(incoming, chunk(next, i)); cachedParts = true; return source;
            } catch (IOException unavailable) { failure = unavailable; }
            finally { incoming.delete(); }
        }
        throw new IOException("无法下载词库分片", failure);
    }
    // Open pieces lazily so expansion holds only one file descriptor per stream.
    private final class PartsStream extends InputStream {
        private final LargePack next;
        private int index;
        private InputStream open;
        PartsStream(LargePack next) { this.next = next; }
        @Override public int read(byte[] b, int off, int len) throws IOException {
            if (len == 0) return 0;
            while (open != null || index < next.sizes.length) {
                if (open == null) open = new FileInputStream(chunk(next, index++));
                int got = open.read(b, off, len);
                if (got != -1) return got;
                open.close(); open = null;
            }
            return -1;
        }
        @Override public int read() throws IOException {
            byte[] b = new byte[1]; return read(b) == -1 ? -1 : b[0] & 255;
        }
        @Override public void close() throws IOException { if (open != null) open.close(); }
    }
    private void expand(LargePack next, File destination) throws IOException {
        MessageDigest compressed = LargePack.sha256(), expanded = LargePack.sha256();
        long total = 0;
        try (DigestInputStream source = new DigestInputStream(new PartsStream(next), compressed);
             GZIPInputStream gzip = new GZIPInputStream(source, 65536);
             FileOutputStream file = new FileOutputStream(destination)) {
            byte[] buf = new byte[65536];
            for (int n; (n = gzip.read(buf)) != -1;) {
                interrupted(); total += n;
                if (total > next.expandedBytes) throw new IOException("词库解压超出上限");
                file.write(buf, 0, n); expanded.update(buf, 0, n);
            }
            if (total != next.expandedBytes || !LargePack.hex(compressed.digest()).equals(next.digest)
                    || !LargePack.hex(expanded.digest()).equals(next.expandedDigest)) throw new IOException("词库索引校验失败");
            file.getFD().sync();
        }
    }
    synchronized boolean remove() {
        if (task != null) return false;
        pointer.delete();
        LargeLexicon old = active; active = null; installed = null; restored = true;
        if (old != null) old.close();
        cleanIndexes(null); cleanParts(Collections.emptySet()); status = "扩展词库已移除";
        revision(); return true;
    }
    private void revision() { new Prefs(context).data.edit().putLong("largeRevision", System.nanoTime()).apply(); }
    private void cleanIndexes(LargePack keep) {
        File[] files = indexes.listFiles();
        if (files == null) return;
        for (File f : files) if ((f.getName().matches("[a-f0-9]{64}\\.sqlite") && (keep == null || !f.equals(database(keep))))
                || f.getName().equals("installing.tmp")) f.delete();
    }
    private void cleanParts(Set<String> keep) {
        File[] files = parts.listFiles();
        if (files == null) return;
        for (File f : files) if (!keep.contains(f.getName()) && (f.getName().matches("[a-f0-9]{64}\\.part")
                || f.getName().equals("incoming.tmp"))) f.delete();
        String[] remaining = parts.list();
        cachedParts = remaining != null && remaining.length != 0;
    }
}
