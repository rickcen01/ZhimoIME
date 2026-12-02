package dev.zhimo.ime;

import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import dev.zhimo.ime.core.*;
import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Immutable, read-only SQLite pack. B-tree lookups page in just the keys used by this composition. */
final class LargeLexicon implements AutoCloseable, CommunityLexicon.Extension {
    static final int APPLICATION_ID = 1515015500;
    private static final String COLUMNS = "term,py,weight,id";
    private final SQLiteDatabase db;
    private final int expectedRows;

    private LargeLexicon(SQLiteDatabase db, int expectedRows) {
        this.db = db; this.expectedRows = expectedRows;
    }
    static LargeLexicon open(File file, int expectedRows) throws IOException {
        if (expectedRows <= 0 || !file.isFile()) throw new IOException("未找到扩展词库");
        SQLiteDatabase db = null;
        try {
            db = SQLiteDatabase.openDatabase(file.getAbsolutePath(), null, SQLiteDatabase.OPEN_READONLY | SQLiteDatabase.NO_LOCALIZED_COLLATORS,
                    corrupt -> { /* The pack owner controls deletion and fallback. */ });
            if (number(db, "PRAGMA application_id") != APPLICATION_ID || number(db, "PRAGMA user_version") != 1)
                throw new IOException("扩展词库版本不支持");
            if (!"table".equals(DatabaseUtils.stringForQuery(db, "SELECT type FROM sqlite_master WHERE name='words'", null)))
                throw new IOException("扩展词库缺少词表");
            if (number(db, "SELECT id FROM words ORDER BY id LIMIT 1") != 1 ||
                    number(db, "SELECT id FROM words ORDER BY id DESC LIMIT 1") != expectedRows)
                throw new IOException("扩展词库词条数不符");
            Set<String> columns = new HashSet<>();
            try (Cursor c = db.rawQuery("PRAGMA table_info(words)", null)) {
                while (c.moveToNext()) columns.add(c.getString(1));
            }
            if (!columns.containsAll(Arrays.asList("id", "term", "py", "weight", "flat", "initials", "t9")))
                throw new IOException("扩展词库字段不完整");
            for (String key : Arrays.asList("flat", "initials", "t9")) {
                List<String> names = new ArrayList<>();
                try (Cursor c = db.rawQuery("PRAGMA index_info(idx_" + key + ")", null)) {
                    while (c.moveToNext()) names.add(c.getString(2));
                }
                if (!names.equals(Arrays.asList(key, "weight", "id"))) throw new IOException("扩展词库查询索引无效");
            }
            LargeLexicon ready = new LargeLexicon(db, expectedRows);
            db = null;
            return ready;
        } catch (RuntimeException e) {
            throw new IOException("扩展词库无法读取", e);
        } finally { if (db != null) db.close(); }
    }
    private static long number(SQLiteDatabase db, String sql) {
        return DatabaseUtils.longForQuery(db, sql, null);
    }
    synchronized void verifyIntegrity() throws IOException {
        try {
            if (!"ok".equals(DatabaseUtils.stringForQuery(db, "PRAGMA quick_check(1)", null)) ||
                    number(db, "SELECT count(*) FROM words") != expectedRows) throw new IOException("扩展词库完整性检查失败");
        } catch (RuntimeException e) { throw new IOException("扩展词库完整性检查失败", e); }
    }
    @Override public synchronized void close() { if (db.isOpen()) db.close(); }
    @Override public void contribute(CommunityLexicon.Hits hits, String code, String flat, boolean digits,
                                     String locked, boolean repair) {
        query(hits, code, flat, digits, locked, repair, () -> true);
    }
    synchronized void query(CommunityLexicon.Hits hits, String code, String flat, boolean digits, String locked,
                            boolean repair, BooleanSupplier current) {
        if (!db.isOpen() || !current.getAsBoolean()) return;
        try {
            String key = digits ? "t9" : "flat";
            boolean filterLock = digits && !locked.isEmpty();
            String sql = "SELECT " + COLUMNS + " FROM words INDEXED BY idx_" + key + " WHERE " + key + "=?"
                    + (filterLock ? " AND (py=? OR py GLOB ?)" : "") + " ORDER BY weight DESC,id LIMIT 24";
            String[] args = filterLock ? new String[]{flat, locked.substring(0, locked.length() - 1), locked + "*"} : new String[]{flat};
            read(hits, sql, args, code, CommunityLexicon.Hits.EXACT);
            if (digits || !current.getAsBoolean()) return;
            if (hits.canMatch(CommunityLexicon.Hits.ABBREVIATED)) {
                for (String initials : LexiconKeys.initials(code)) {
                    if (!current.getAsBoolean()) return;
                    read(hits, "SELECT " + COLUMNS + " FROM words INDEXED BY idx_initials WHERE initials=? ORDER BY weight DESC,id LIMIT 48",
                            new String[]{initials}, code, CommunityLexicon.Hits.ABBREVIATED);
                }
            }
            if (repair && hits.canMatch(CommunityLexicon.Hits.REPAIR) && current.getAsBoolean()) {
                List<String> spellings = LexiconKeys.repairs(flat);
                if (spellings.isEmpty()) return;
                // Equal SQL shapes are reused by Android's statement cache. Padding repeats an existing key.
                int size = 16;
                while (size < spellings.size()) size *= 2;
                String[] inputs = new String[size];
                for (int i = 0; i < size; i++) inputs[i] = spellings.get(Math.min(i, spellings.size() - 1));
                String in = String.join(",", Collections.nCopies(size, "?"));
                sql = "SELECT " + COLUMNS + " FROM words WHERE id IN (SELECT id FROM words INDEXED BY idx_flat WHERE flat IN ("
                        + in + ") ORDER BY weight DESC,id LIMIT 16) ORDER BY weight DESC,id";
                read(hits, sql, inputs, code, CommunityLexicon.Hits.REPAIR);
            }
        } catch (SQLiteException | IllegalStateException unavailable) {
            // Continue with the native and bundled matches if storage disappears or a page is unreadable.
        }
    }
    private void read(CommunityLexicon.Hits hits, String sql, String[] args, String code, int quality) {
        try (Cursor cursor = db.rawQuery(sql, args)) {
            while (cursor.moveToNext()) {
                String spelling = cursor.getString(1);
                if (quality == CommunityLexicon.Hits.EXACT && code.indexOf('\'') >= 0 &&
                        !CommunityLexicon.atSyllableBoundaries(spelling, code)) continue;
                PinyinReading reading = new PinyinReading(spelling);
                if (quality == CommunityLexicon.Hits.ABBREVIATED && !reading.matchesPrefixes(code)) continue;
                hits.offer(cursor.getString(0), reading, cursor.getInt(2), cursor.getInt(3), quality);
            }
        }
    }
}
