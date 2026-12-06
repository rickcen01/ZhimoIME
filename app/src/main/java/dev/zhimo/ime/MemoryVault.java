package dev.zhimo.ime;

import android.content.Context;
import android.database.sqlite.SQLiteDatabaseCorruptException;
import dev.zhimo.ime.core.MemoryEntry;
import dev.zhimo.ime.core.PrivacyPolicy;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.*;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.BooleanSupplier;

/** Serializes mutations. Indexed WAL readers run independently of writes after the first open. */
final class MemoryVault {
    private static MemoryVault instance;
    static synchronized MemoryVault get(Context c) {
        if (instance == null) instance = new MemoryVault(c.getApplicationContext());
        return instance;
    }
    private final Context context;
    private final ReentrantReadWriteLock lifetime = new ReentrantReadWriteLock();
    private volatile MemoryDatabase store;
    private volatile boolean failed;
    private volatile long generation;
    private MemoryVault(Context c) { context = c; }

    static final class Receipt {
        final MemoryDatabase.Row before, after;
        final long generation;
        Receipt(MemoryDatabase.Row before, MemoryDatabase.Row after, long generation) {
            this.before = before; this.after = after; this.generation = generation;
        }
    }
    private void ensureOpen() {
        if (store != null || failed) return;
        synchronized (this) {
            if (store == null && !failed) {
                try { store = MemoryDatabase.open(context); }
                catch (Exception error) { failure(error); }
            }
        }
    }
    private void failure(Exception error) {
        // Authentication or format failures require an explicit reset. Transient storage errors may be retried.
        if (error instanceof GeneralSecurityException || error instanceof IOException || error instanceof SQLiteDatabaseCorruptException)
            failed = true;
    }
    long generation() { return generation; }
    boolean healthy() { ensureOpen(); return store != null && !failed; }
    private interface Operation<T> { T run(MemoryDatabase data) throws Exception; }
    private <T> T read(T fallback, Operation<T> op) {
        ensureOpen();
        lifetime.readLock().lock();
        try {
            if (failed || store == null) return fallback;
            return op.run(store);
        } catch (Exception error) { failure(error); return fallback; }
        finally { lifetime.readLock().unlock(); }
    }
    // Callers hold the mutation lock through commit and generation changes.
    private <T> T write(T fallback, Operation<T> op) {
        ensureOpen();
        if (failed || store == null) return fallback;
        try {
            store.db.beginTransactionNonExclusive();
            try {
                T result = op.run(store);
                if (failed) return fallback;
                store.db.setTransactionSuccessful();
                return result;
            } finally { store.db.endTransaction(); }
        } catch (Exception error) { failure(error); return fallback; }
    }
    long count() { return read(0L, MemoryDatabase::count); }
    List<MemoryEntry> candidates(String code, boolean numeric, String scope, boolean repairs) {
        return read(Collections.emptyList(), s -> s.candidates(code, numeric, scope, repairs));
    }
    MemoryDatabase.Page page(String filter, MemoryDatabase.Position after, BooleanSupplier current) {
        return read(new MemoryDatabase.Page(), s -> s.page(filter, after, current));
    }
    void learn(String code, String text, String scope, long ticket) { learn(code, code, text, scope, ticket, false); }
    synchronized Receipt learn(String code, String original, String text, String scope, long ticket, boolean explicit) {
        if (ticket != generation || !localScope(scope) || !PrivacyPolicy.learnable(code,text)
                || !PrivacyPolicy.learnable(original,text)) return null;
        return write(null, s -> {
            long now = System.currentTimeMillis();
            for (MemoryDatabase.Row before : s.sameWord(scope,text)) {
                MemoryEntry e = before.entry;
                if (!e.manual && !e.rejected) {
                    MemoryEntry after = e.used(now,explicit).withCodes(code,original);
                    return new Receipt(before,s.write(before,after,s.nextOrder()),generation);
                }
            }
            MemoryEntry added = new MemoryEntry(UUID.randomUUID().toString(),code,text,scope,1,now,false,false,
                    explicit ? 1 : 0,Collections.emptyList()).withCodes(code,original);
            return new Receipt(null,s.write(null,added,s.nextOrder()),generation);
        });
    }
    private static boolean localScope(String scope) {
        return scope != null && !scope.isEmpty() && scope.length() <= 256 && !scope.equals("*");
    }
    synchronized boolean reject(String original, String text, String scope, long ticket) {
        if (ticket != generation || !localScope(scope) || !PrivacyPolicy.learnable(original,text)) return false;
        Boolean inserted = write(null, s -> {
            for (MemoryDatabase.Row row : s.sameWord(scope,text))
                if (row.entry.rejected && row.entry.code.equals(original)) return false;
            MemoryEntry e = new MemoryEntry(UUID.randomUUID().toString(),original,text,scope,0,System.currentTimeMillis(),
                    false,false,0,Collections.emptyList(),true);
            s.write(null,e,s.nextOrder());
            return true;
        });
        if (Boolean.TRUE.equals(inserted)) generation++;
        return inserted != null;
    }
    synchronized boolean add(String code, String text, String scope) {
        if (code == null || !code.matches("[a-z']{1,80}") || text == null || text.trim().isEmpty() || text.length() > 400
                || scope == null || scope.isEmpty() || scope.length() > 256) return false;
        boolean ok = write(false, s -> {
            for (MemoryDatabase.Row row : s.sameWord(scope,text))
                if (row.entry.code.equals(code)) s.remove(row.entry.id);
            s.write(null, new MemoryEntry(UUID.randomUUID().toString(),code,text,scope,1,System.currentTimeMillis(),true,true),s.nextOrder());
            return true;
        });
        if (ok) generation++;
        return ok;
    }
    void recordUse(String id, long ticket) { recordUse(id,ticket,false); }
    Receipt recordUse(String id, long ticket, boolean explicit) { return recordUse(id,ticket,explicit,"",""); }
    synchronized Receipt recordUse(String id, long ticket, boolean explicit, String canonical, String original) {
        if (ticket != generation || id == null) return null;
        return write(null, s -> {
            MemoryDatabase.Row before = s.find(id);
            if (before == null || before.entry.rejected) return null;
            MemoryEntry e = before.entry.used(System.currentTimeMillis(),explicit);
            if (explicit && PrivacyPolicy.learnable(canonical,e.text) && PrivacyPolicy.learnable(original,e.text))
                e = e.withCodes(e.manual ? e.code : canonical,original);
            return new Receipt(before,s.write(before,e,s.nextOrder()),generation);
        });
    }
    synchronized boolean undo(Receipt receipt) {
        if (receipt == null || receipt.generation != generation) return false;
        return write(false, s -> {
            String id = receipt.after.entry.id;
            MemoryDatabase.Row current = s.find(id);
            if (current == null || !Arrays.equals(current.sealed,receipt.after.sealed)) return false;
            if (receipt.before == null) s.remove(id);
            else s.install(current,receipt.before);
            return true;
        });
    }
    synchronized boolean remove(String id) {
        generation++;
        return write(false, s -> { s.remove(id); return true; });
    }
    synchronized boolean pin(String id, boolean value) {
        generation++;
        return write(false, s -> {
            MemoryDatabase.Row row = s.find(id);
            if (row != null && !row.entry.rejected) s.write(row,row.entry.pin(value),row.recent);
            return true;
        });
    }
    synchronized void invalidatePending() { generation++; }
    synchronized boolean clear() {
        generation++;
        lifetime.writeLock().lock();
        try {
            if (store != null) store.db.close();
            store = null;
            MemoryDatabase.erase(context);
            failed = false;
            return true;
        } catch (Exception error) { failed = true; return false; }
        finally { lifetime.writeLock().unlock(); }
    }
}
