package dev.zhimo.ime;

import android.content.Context;
import dev.zhimo.ime.core.*;
import java.util.*;

/** One process, one vault. Synchronized transactions prevent stale saves resurrecting deleted entries. */
final class MemoryVault {
    private static final String ALIAS = "zhimo.memory.v1";
    private static MemoryVault instance;
    static synchronized MemoryVault get(Context context) {
        if (instance == null) instance = new MemoryVault(context.getApplicationContext());
        return instance;
    }
    private final SealedFile file;
    private volatile List<MemoryEntry> entries = Collections.emptyList();
    private volatile boolean loaded, failed;
    private volatile long generation;
    static final class Receipt {
        final MemoryEntry before, after, evicted;
        final long generation;
        Receipt(MemoryEntry before, MemoryEntry after, long generation) { this(before, after, generation, null); }
        Receipt(MemoryEntry before, MemoryEntry after, long generation, MemoryEntry evicted) {
            this.before = before; this.after = after; this.generation = generation; this.evicted = evicted;
        }
    }
    private MemoryVault(Context context) {
        file = new SealedFile(context, "memory.zmv", ALIAS, "Zhimo memory version 1", MemoryCodec.MAX_BYTES);
    }
    long generation() { return generation; }
    boolean healthy() { loadForRead(); return !failed; }
    List<MemoryEntry> snapshot() {
        loadForRead(); return failed ? Collections.emptyList() : new ArrayList<>(entries);
    }
    private void loadForRead() {
        if (!loaded) synchronized (this) { ensureLoaded(); }
    }
    synchronized void learn(String code, String text, String scope, long ticket) {
        learn(code, code, text, scope, ticket, false);
    }
    synchronized Receipt learn(String code, String original, String text, String scope, long ticket, boolean explicit) {
        ensureLoaded();
        if (failed || ticket != generation || scope == null || scope.isEmpty()
                || !PrivacyPolicy.learnable(code, text) || !PrivacyPolicy.learnable(original, text)) return null;
        List<MemoryEntry> next = new ArrayList<>(entries);
        for (int i = 0; i < next.size(); i++) {
            MemoryEntry e = next.get(i);
            if (!e.manual && !e.rejected && e.text.equals(text) && e.scope.equals(scope)) {
                MemoryEntry updated = e.used(System.currentTimeMillis(), explicit).withCodes(code, original);
                next.set(i, updated);
                return persist(next) ? new Receipt(e, updated, generation) : null;
            }
        }
        MemoryEntry evicted = null;
        if (next.size() >= MemoryCodec.MAX_ENTRIES) {
            MemoryEntry oldest = next.stream().filter(e -> !e.manual && !e.pinned && !e.rejected)
                    .min(Comparator.comparingLong(e -> e.updated)).orElse(null);
            if (oldest == null) return null;
            next.remove(oldest); evicted = oldest;
        }
        MemoryEntry created = new MemoryEntry(UUID.randomUUID().toString(), code, text, scope, 1,
                System.currentTimeMillis(), false, false, explicit ? 1 : 0, Collections.emptyList()).withCodes(code, original);
        next.add(created);
        return persist(next) ? new Receipt(null, created, generation, evicted) : null;
    }
    synchronized boolean reject(String original, String text, String scope, long ticket) {
        ensureLoaded();
        if (failed || ticket != generation || scope == null || scope.isEmpty() || scope.equals("*")
                || !PrivacyPolicy.learnable(original, text)) return false;
        List<MemoryEntry> next = new ArrayList<>(entries);
        for (MemoryEntry e : next) if (e.rejected && e.code.equals(original) && e.text.equals(text) && e.scope.equals(scope)) return true;
        if (next.size() >= MemoryCodec.MAX_ENTRIES) {
            MemoryEntry oldest = next.stream().filter(e -> !e.manual && !e.pinned && !e.rejected)
                    .min(Comparator.comparingLong(e -> e.updated)).orElse(null);
            if (oldest == null) return false;
            next.remove(oldest);
        }
        next.add(new MemoryEntry(UUID.randomUUID().toString(), original, text, scope, 0,
                System.currentTimeMillis(), false, false, 0, Collections.emptyList(), true));
        if (!persist(next)) return false;
        generation++;
        return true;
    }
    synchronized boolean add(String code, String text, String scope) {
        ensureLoaded();
        if (failed || entries.size() >= MemoryCodec.MAX_ENTRIES || !code.matches("[a-z']{1,80}")
                || text.trim().isEmpty() || text.length() > 400) return false;
        List<MemoryEntry> next = new ArrayList<>(entries);
        next.removeIf(e -> e.code.equals(code) && e.text.equals(text) && e.scope.equals(scope));
        next.add(new MemoryEntry(UUID.randomUUID().toString(), code, text, scope, 1,
                System.currentTimeMillis(), true, true));
        generation++;
        return persist(next);
    }
    synchronized void recordUse(String id, long ticket) {
        recordUse(id, ticket, false);
    }
    synchronized Receipt recordUse(String id, long ticket, boolean explicit) {
        return recordUse(id, ticket, explicit, "", "");
    }
    synchronized Receipt recordUse(String id, long ticket, boolean explicit, String canonical, String original) {
        ensureLoaded();
        if (failed || ticket != generation) return null;
        List<MemoryEntry> next = new ArrayList<>(entries);
        for (int i = 0; i < next.size(); i++) {
            if (next.get(i).id.equals(id) && !next.get(i).rejected) {
                MemoryEntry before = next.get(i), after = before.used(System.currentTimeMillis(), explicit);
                if (explicit && PrivacyPolicy.learnable(canonical, before.text) && PrivacyPolicy.learnable(original, before.text))
                    after = after.withCodes(before.manual ? before.code : canonical, original);
                next.set(i, after); return persist(next) ? new Receipt(before, after, generation) : null;
            }
        }
        // Deleted records are never reconstructed from an old displayed candidate.
        return null;
    }
    synchronized boolean undo(Receipt receipt) {
        ensureLoaded();
        if (failed || receipt == null || receipt.generation != generation) return false;
        List<MemoryEntry> next = new ArrayList<>(entries);
        for (int i = 0; i < next.size(); i++) if (next.get(i) == receipt.after) {
            if (receipt.before == null) next.remove(i); else next.set(i, receipt.before);
            if (receipt.evicted != null && next.size() < MemoryCodec.MAX_ENTRIES
                    && next.stream().noneMatch(e -> e.id.equals(receipt.evicted.id))) next.add(receipt.evicted);
            return persist(next);
        }
        return false; // A later change or deletion must never be overwritten by undo.
    }
    synchronized boolean remove(String id) {
        ensureLoaded(); generation++;
        if (failed) return false;
        List<MemoryEntry> next = new ArrayList<>(entries);
        next.removeIf(e -> e.id.equals(id));
        return persist(next);
    }
    synchronized boolean pin(String id, boolean value) {
        ensureLoaded(); generation++;
        if (failed) return false;
        List<MemoryEntry> next = new ArrayList<>(entries);
        for (int i = 0; i < next.size(); i++) if (next.get(i).id.equals(id) && !next.get(i).rejected) next.set(i, next.get(i).pin(value));
        return persist(next);
    }
    synchronized void invalidatePending() { generation++; }
    synchronized boolean clear() {
        generation++;
        // Remove ciphertext and rotate the per-install key. No plaintext export or backup exists.
        try {
            file.erase();
            entries = new ArrayList<>(); loaded = true; failed = false;
            return true;
        } catch (Exception error) { entries = Collections.emptyList(); failed = true; return false; }
    }
    private void ensureLoaded() {
        if (loaded) return;
        try {
            byte[] plain = file.read();
            if (plain == null) return;
            try { entries = MemoryCodec.decode(plain); } finally { Arrays.fill(plain, (byte) 0); }
        } catch (Exception error) {
            // Fail closed; keep damaged ciphertext for an explicit user reset, never overwrite silently.
            entries = Collections.emptyList(); failed = true;
        } finally { loaded = true; }
    }
    private boolean persist(List<MemoryEntry> next) {
        byte[] plain = null;
        try {
            plain = MemoryCodec.encode(next);
            file.writeLegacy(plain);
            entries = next; return true;
        } catch (Exception error) {
            failed = true; return false;
        } finally { if (plain != null) Arrays.fill(plain, (byte) 0); }
    }
}
