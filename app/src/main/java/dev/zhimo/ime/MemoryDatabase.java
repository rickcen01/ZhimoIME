package dev.zhimo.ime;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import dev.zhimo.ime.core.MemoryCodec;
import dev.zhimo.ime.core.MemoryCodes;
import dev.zhimo.ime.core.MemoryEntry;
import dev.zhimo.ime.core.Personalizer;
import dev.zhimo.ime.core.Syllables;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Row ciphertext and keyed search terms live in private storage. Only pin/order metadata is sortable on disk. */
final class MemoryDatabase {
    private static final String NAME = "memory-rows.db";
    private static final String COLUMNS = "id,body,pinned,recent";
    private static final int WINDOW = 128;
    private static final int LONGEST_SYLLABLE = Syllables.ALL.stream().mapToInt(String::length).max().getAsInt();
    final SQLiteDatabase db;
    private final ClipCipher keys;

    private MemoryDatabase(SQLiteDatabase db, ClipCipher keys) { this.db = db; this.keys = keys; }
    private static File path(Context c) { return new File(c.getNoBackupFilesDir(), NAME); }
    private static SealedFile legacy(Context c) {
        return new SealedFile(c, "memory.zmv", "zhimo.memory.v1", "Zhimo memory version 1", MemoryCodec.LEGACY_MAX_BYTES);
    }
    private static SealedFile wrapped(Context c) {
        return new SealedFile(c, "memory-keys.zmv", "zhimo.memory.rows.v1", "Zhimo memory row keys v1", 64);
    }
    static MemoryDatabase open(Context c) throws Exception {
        // Android's default corruption handler deletes the database. Keep the original for an explicit reset.
        SQLiteDatabase db = SQLiteDatabase.openDatabase(path(c).getPath(), null,
                SQLiteDatabase.CREATE_IF_NECESSARY | SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING, damaged -> {});
        boolean opened = false;
        try {
            db.setForeignKeyConstraintsEnabled(true);
            db.execSQL("PRAGMA synchronous=FULL");
            int version = db.getVersion();
            if (version != 0 && version != 1) throw new IOException("Unknown memory schema");
            SealedFile file = wrapped(c);
            byte[] raw = file.read();
            if (raw == null && version != 0) throw new GeneralSecurityException("Missing memory key");
            boolean createKey = raw == null;
            if (createKey) raw = ClipCipher.random(64);
            MemoryDatabase store;
            try {
                if (createKey) file.writeSnapshot(raw);
                store = new MemoryDatabase(db, new ClipCipher(raw));
            } finally { Arrays.fill(raw, (byte)0); }
            SealedFile old = legacy(c);
            if (version == 0) store.initialize(old);
            // The schema version and every imported row committed in the same transaction.
            if (old.exists()) {
                try { old.erase(); } catch (IOException | GeneralSecurityException cleanup) { /* Retry on next open. */ }
            }
            opened = true;
            return store;
        } finally { if (!opened) db.close(); }
    }
    private void initialize(SealedFile old) throws Exception {
        byte[] bytes = old.read();
        List<MemoryEntry> items;
        try { items = bytes == null ? Collections.emptyList() : MemoryCodec.decode(bytes); }
        finally { if (bytes != null) Arrays.fill(bytes, (byte)0); }
        // Preserve legacy tie order in both candidate ranking (rowid) and the management list.
        List<MemoryEntry> recent = new ArrayList<>(items);
        recent.sort(Comparator.comparingLong((MemoryEntry e) -> e.updated).reversed());
        Map<String, Long> order = new HashMap<>();
        long position = recent.size();
        for (MemoryEntry e : recent) order.put(e.id, position--);
        db.beginTransaction();
        try {
            db.execSQL("CREATE TABLE entries(id TEXT PRIMARY KEY, body BLOB NOT NULL, identity TEXT NOT NULL, pinned INTEGER NOT NULL, recent INTEGER NOT NULL UNIQUE)");
            db.execSQL("CREATE INDEX matching_word ON entries(identity)");
            db.execSQL("CREATE INDEX display_order ON entries(pinned DESC,recent DESC)");
            db.execSQL("CREATE TABLE terms(token TEXT NOT NULL,id TEXT NOT NULL REFERENCES entries(id) ON DELETE CASCADE,PRIMARY KEY(token,id)) WITHOUT ROWID");
            db.execSQL("CREATE INDEX entry_terms ON terms(id)");
            for (MemoryEntry e : items) write(null, e, order.get(e.id));
            db.setVersion(1);
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }
    static void erase(Context c) throws Exception {
        legacy(c).erase();
        wrapped(c).erase();
        File file = path(c);
        if (file.exists() && !SQLiteDatabase.deleteDatabase(file)) throw new IOException("Could not clear memory");
    }
    static final class Row {
        final MemoryEntry entry;
        final byte[] sealed;
        final long recent;
        Row(MemoryEntry entry, byte[] sealed, long recent) { this.entry = entry; this.sealed = sealed; this.recent = recent; }
    }
    private Row read(Cursor cursor) throws Exception {
        String id = cursor.getString(0);
        byte[] sealed = cursor.getBlob(1);
        byte[] plain = keys.unseal(id.getBytes(StandardCharsets.UTF_8), sealed);
        try {
            List<MemoryEntry> items = MemoryCodec.decode(plain);
            if (items.size() != 1 || !id.equals(items.get(0).id)) throw new GeneralSecurityException("Invalid memory row");
            MemoryEntry entry = items.get(0);
            long recent = cursor.getLong(3);
            if (cursor.getInt(2) != (entry.pinned ? 1 : 0) || recent < 1) throw new IOException("Invalid memory order");
            return new Row(entry, sealed, recent);
        } finally { Arrays.fill(plain, (byte)0); }
    }
    Row find(String id) throws Exception {
        try (Cursor c = db.rawQuery("SELECT " + COLUMNS + " FROM entries WHERE id=?", new String[]{id})) {
            return c.moveToFirst() ? read(c) : null;
        }
    }
    List<Row> sameWord(String scope, String text) throws Exception {
        List<Row> rows = new ArrayList<>();
        String key = keys.lookupToken("word", scope, text);
        try (Cursor c = db.rawQuery("SELECT " + COLUMNS + " FROM entries WHERE identity=? ORDER BY rowid", new String[]{key})) {
            while (c.moveToNext()) {
                Row row = read(c);
                if (row.entry.scope.equals(scope) && row.entry.text.equals(text)) rows.add(row);
            }
        }
        return rows;
    }
    long count() { return DatabaseUtils.longForQuery(db, "SELECT count(*) FROM entries", null); }
    long nextOrder() { return DatabaseUtils.longForQuery(db, "SELECT IFNULL(MAX(recent),0)+1 FROM entries", null); }
    void remove(String id) { db.delete("entries", "id=?", new String[]{id}); }
    Row write(Row previous, MemoryEntry entry, long recent) throws Exception {
        byte[] plain = MemoryCodec.encode(Collections.singletonList(entry));
        Row row;
        try { row = new Row(entry, keys.seal(entry.id.getBytes(StandardCharsets.UTF_8), plain), recent); }
        finally { Arrays.fill(plain, (byte)0); }
        install(previous, row);
        return row;
    }
    void install(Row previous, Row row) throws Exception {
        MemoryEntry entry = row.entry;
        ContentValues values = new ContentValues();
        values.put("body", row.sealed); values.put("recent", row.recent); values.put("pinned", entry.pinned ? 1 : 0);
        if (previous == null) {
            values.put("id", entry.id);
            values.put("identity", keys.lookupToken("word", entry.scope, entry.text));
            db.insertOrThrow("entries", null, values);
        } else {
            if (db.update("entries", values, "id=?", new String[]{entry.id}) != 1) throw new IOException("Missing memory row");
            if (previous.entry.code.equals(entry.code) && previous.entry.aliases.equals(entry.aliases)) return;
            db.delete("terms", "id=?", new String[]{entry.id});
        }
        Set<String> tokens = new LinkedHashSet<>();
        addReading(tokens, entry.scope, entry.code);
        for (String alias : entry.aliases) addReading(tokens, entry.scope, alias);
        ContentValues term = new ContentValues();
        term.put("id", entry.id);
        for (String token : tokens) {
            term.put("token", token);
            db.insertOrThrow("terms", null, term);
        }
    }
    private void addReading(Set<String> tokens, String scope, String reading) throws GeneralSecurityException {
        String flat = MemoryCodes.flat(reading);
        tokens.add(keys.lookupToken("exact", scope, flat));
        String digits = Personalizer.t9(flat);
        if (!digits.equals(flat)) tokens.add(keys.lookupToken("exact", scope, digits));
        int boundary = reading.indexOf('\'');
        if (boundary < 1 || boundary > LONGEST_SYLLABLE || boundary + 1 >= reading.length()) return;
        char second = reading.charAt(boundary + 1);
        for (int n = 1; n <= boundary; n++) tokens.add(keys.lookupToken("mixed", scope, reading.substring(0,n) + second));
    }
    // Query the same keyed terms as QWERTY. The map contains only public
    // syllable prefixes, never a user's words, spellings or app identifiers.
    private static final class DigitPrefixes {
        static final Map<String, Set<String>> first = new HashMap<>(), initials = new HashMap<>();
        static {
            for (String syllable : Syllables.ALL) {
                String digits = Personalizer.t9(syllable);
                if (digits.isEmpty()) continue;
                initials.computeIfAbsent(digits.substring(0,1), k -> new LinkedHashSet<>()).add(syllable.substring(0,1));
                for (int n = 1; n <= digits.length(); n++)
                    first.computeIfAbsent(digits.substring(0,n), k -> new LinkedHashSet<>()).add(syllable.substring(0,n));
            }
        }
    }
    private void addDigitShortcuts(Set<String> probes, String flat, String scope) throws GeneralSecurityException {
        for (int n = 1; n < flat.length() && n <= LONGEST_SYLLABLE; n++) {
            Set<String> prefixes = DigitPrefixes.first.get(flat.substring(0,n));
            if (prefixes == null) break;
            Set<String> second = DigitPrefixes.initials.get(flat.substring(n,n+1));
            if (second == null) continue;
            for (String prefix : prefixes) for (String initial : second)
                probes.add(keys.lookupToken("mixed", scope, prefix + initial));
        }
    }
    List<MemoryEntry> candidates(String code, boolean numeric, String scope, boolean repairs) throws Exception {
        String flat = MemoryCodes.flat(code);
        Set<String> tokens = new LinkedHashSet<>();
        Set<String> shortcuts = new LinkedHashSet<>();
        for (String allowed : new String[]{scope, "*"}) {
            tokens.add(keys.lookupToken("exact", allowed, flat));
            if (numeric) {
                addDigitShortcuts(shortcuts, flat, allowed);
            } else {
                for (int n = 2; n <= Math.min(flat.length(), LONGEST_SYLLABLE + 1); n++)
                    tokens.add(keys.lookupToken("mixed", allowed, flat.substring(0,n)));
                if (repairs && code.length() <= 48) for (int count = 2; count <= 3; count++) {
                    String unit = MemoryCodes.repeatedUnit(code, count);
                    if (unit != null) tokens.add(keys.lookupToken("exact", allowed, unit));
                }
            }
        }
        String marks = String.join(",", Collections.nCopies(tokens.size(), "?"));
        String sql = "SELECT " + COLUMNS + " FROM entries WHERE id IN (SELECT id FROM terms WHERE token IN (" + marks + ")) ORDER BY rowid";
        List<MemoryEntry> result = new ArrayList<>();
        try (Cursor c = db.rawQuery(sql, tokens.toArray(new String[0]))) {
            while (c.moveToNext()) result.add(read(c).entry);
        }
        if (!shortcuts.isEmpty()) {
            // Bound decryption for ambiguous two-digit prefixes separately.
            // Exact aliases, including older ones, must never be displaced.
            Set<String> seen = new HashSet<>();
            for (MemoryEntry e : result) seen.add(e.id);
            String placeholders = String.join(",", Collections.nCopies(shortcuts.size(), "?"));
            String inferred = "SELECT " + COLUMNS + " FROM entries WHERE id IN (SELECT id FROM terms WHERE token IN ("
                    + placeholders + ")) ORDER BY pinned DESC,recent DESC LIMIT 64";
            try (Cursor c = db.rawQuery(inferred, shortcuts.toArray(new String[0]))) {
                while (c.moveToNext()) if (seen.add(c.getString(0))) result.add(read(c).entry);
            }
        }
        return result;
    }

    static final class Position {
        final int pinned;
        final long recent;
        Position(Row row) { pinned = row.entry.pinned ? 1 : 0; recent = row.recent; }
    }
    static final class Page {
        final List<MemoryEntry> rows = new ArrayList<>();
        Position next;
        long total;
    }
    Page page(String query, Position start, BooleanSupplier current) throws Exception {
        String letters = query.toLowerCase(Locale.ROOT);
        Page page = new Page();
        page.total = count();
        Position after = start, lastMatch = null;
        while (current.getAsBoolean()) {
            String condition = after == null ? "" : " WHERE (pinned,recent) < (?,?)";
            String[] args = after == null ? null : new String[]{Integer.toString(after.pinned),Long.toString(after.recent)};
            int limit = query.isEmpty() ? 26 : WINDOW;
            String sql = "SELECT " + COLUMNS + " FROM entries" + condition + " ORDER BY pinned DESC,recent DESC LIMIT " + limit;
            try (Cursor c = db.rawQuery(sql, args)) {
                while (c.moveToNext() && current.getAsBoolean()) {
                    Row row = read(c);
                    after = new Position(row);
                    MemoryEntry e = row.entry;
                    if (!query.isEmpty() && !e.text.contains(query) && !e.matchesReading(letters)) continue;
                    if (page.rows.size() == 25) { page.next = lastMatch; return page; }
                    page.rows.add(e); lastMatch = after;
                }
                if (c.getCount() < limit) break;
            }
        }
        return page;
    }
}
