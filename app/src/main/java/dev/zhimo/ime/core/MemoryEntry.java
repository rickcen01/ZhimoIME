package dev.zhimo.ime.core;

import java.util.*;

public final class MemoryEntry {
    public final String id, code, text, scope;
    public final int uses;
    public final long updated;
    public final boolean manual, pinned, rejected;
    public final int selectedUses;
    public final List<String> aliases;
    final List<PinyinReading> readings;
    public boolean matchesReading(String query) {
        for (PinyinReading r : readings)
            if (r.spelling.contains(query) || r.flat.contains(query) || r.digits.contains(query)) return true;
        return false;
    }
    public MemoryEntry(String id, String code, String text, String scope, int uses,
                       long updated, boolean manual, boolean pinned) {
        this(id, code, text, scope, uses, updated, manual, pinned, 0, Collections.emptyList());
    }
    public MemoryEntry(String id, String code, String text, String scope, int uses,
                       long updated, boolean manual, boolean pinned, int selectedUses, List<String> aliases) {
        this(id, code, text, scope, uses, updated, manual, pinned, selectedUses, aliases, false);
    }
    public MemoryEntry(String id, String code, String text, String scope, int uses, long updated,
                       boolean manual, boolean pinned, int selectedUses, List<String> aliases, boolean rejected) {
        this.rejected = rejected;
        this.id = id; this.code = code; this.text = text; this.scope = scope;
        this.uses = uses; this.updated = updated; this.manual = manual; this.pinned = pinned;
        this.selectedUses = selectedUses; this.aliases = Collections.unmodifiableList(new ArrayList<>(aliases));
        ArrayList<PinyinReading> parsed = new ArrayList<>(aliases.size() + 1);
        parsed.add(new PinyinReading(code));
        for (String alias : aliases) parsed.add(new PinyinReading(alias));
        readings = Collections.unmodifiableList(parsed);
    }
    public MemoryEntry used(long now) {
        return used(now, false);
    }
    public MemoryEntry used(long now, boolean explicit) {
        return new MemoryEntry(id, code, text, scope, Math.min(1000, uses + 1), now, manual, pinned,
                Math.min(1000, selectedUses + (explicit ? 1 : 0)), aliases);
    }
    public MemoryEntry withCodes(String canonical, String original) {
        String primary = code;
        String oldFlat = MemoryCodes.flat(code), newFlat = MemoryCodes.flat(canonical);
        if (canonical.matches("[a-z']+") && (code.matches("[2-9']+") || newFlat.length() > oldFlat.length()
                || (newFlat.equals(oldFlat) && !code.contains("'") && canonical.contains("'")))) primary = canonical;
        LinkedHashSet<String> codes = new LinkedHashSet<>(aliases);
        codes.add(code); codes.add(canonical);
        codes.remove(original); codes.add(original);
        codes.remove(primary); codes.remove("");
        List<String> next = new ArrayList<>(codes);
        while (next.size() > 8) next.remove(0);
        return new MemoryEntry(id, primary, text, scope, uses, updated, manual, pinned, selectedUses, next);
    }
    public MemoryEntry pin(boolean value) {
        return new MemoryEntry(id, code, text, scope, uses, updated, manual, value, selectedUses, aliases);
    }
}
