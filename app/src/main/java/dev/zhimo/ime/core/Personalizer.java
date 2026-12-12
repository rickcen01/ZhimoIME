package dev.zhimo.ime.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class Personalizer {
    private Personalizer() {}
    public static String t9(String code) {
        StringBuilder out = new StringBuilder();
        for (char c : code.toCharArray()) {
            if (c >= 'a' && c <= 'z') out.append("22233344455566677778889999".charAt(c - 'a'));
            else out.append(c);
        }
        return out.toString();
    }
    public static List<Candidate> rank(List<Candidate> base, List<MemoryEntry> memories,
                                        String code, boolean numeric, String scope, long now) {
        return rank(base, memories, code, numeric, "", scope, now);
    }
    public static List<Candidate> rank(List<Candidate> base, List<MemoryEntry> memories,
                                        String code, boolean numeric, String prefix, String scope, long now) {
        return rank(base, memories, code, numeric, prefix, scope, now, true);
    }
    public static List<Candidate> rank(List<Candidate> base, List<MemoryEntry> memories,
                                        String code, boolean numeric, String prefix, String scope, long now,
                                        boolean allowRepeatedRepairs) {
        return rank(base, memories, code, numeric, prefix, scope, now, allowRepeatedRepairs, rejectedTexts(memories, code, scope));
    }
    public static Set<String> rejectedTexts(List<MemoryEntry> memories, String code, String scope) {
        Set<String> blocked = new HashSet<>();
        for (MemoryEntry e : memories) if (e.rejected && e.scope.equals(scope) && e.code.equals(code)) blocked.add(e.text);
        return blocked;
    }
    public static List<Candidate> rank(List<Candidate> base, List<MemoryEntry> memories, String code, boolean numeric,
                                        String prefix, String scope, long now, boolean allowRepeatedRepairs, Set<String> blocked) {
        if (allowRepeatedRepairs && !numeric && prefix.isEmpty() && !memories.isEmpty())
            base = RepeatedPreference.apply(base, memories, code, scope, now, blocked);
        if (!blocked.isEmpty()) {
            base = new ArrayList<>(base);
            base.removeIf(c -> !c.correction.isEmpty() && blocked.contains(c.text));
        }
        List<Match> matches = new ArrayList<>();
        String flattened = MemoryCodes.flat(code);
        for (MemoryEntry e : memories) {
            if (e.rejected || blocked.contains(e.text) || !(e.scope.equals(scope) || (e.manual && e.scope.equals("*")))) continue;
            Match match = match(e, code, flattened, numeric, prefix);
            if (match != null) matches.add(match);
        }
        matches.sort(Comparator.comparing((Match m) -> m.inferred)
                .thenComparingDouble(m -> -score(m.entry, now)));
        List<Candidate> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Match match : matches) {
            MemoryEntry e = match.entry;
            if (seen.add(e.text)) {
                Candidate original = null;
                for (Candidate c : base) if (c.text.equals(e.text) && c.consumed == code.length()) { original = c; break; }
                Candidate item = original == null ? new Candidate(e.text, match.reading.spelling, code.length(), e.id)
                        : original.personal(e.id, code.length());
                if (out.isEmpty() && !base.isEmpty() && !base.get(0).text.equals(e.text)) {
                    Candidate first = base.get(0);
                    boolean exactBase = first.consumed == code.length() && first.correction.isEmpty() &&
                            MemoryCodes.flat(first.pinyin).equals(flattened);
                    boolean weak = !e.manual && !e.pinned && e.selectedUses == 0 && e.uses < 2;
                    // A formerly accepted default or a guessed abbreviation is weak evidence
                    // against a high-confidence typo. Keep a deliberately chosen alias ahead.
                    boolean preferRepair = !numeric && !first.correction.isEmpty() && !e.manual && !e.pinned
                            && (match.inferred || e.selectedUses == 0);
                    if (weak || preferRepair || (match.inferred && (numeric || exactBase))) {
                        out.add(first); seen.add(first.text);
                    }
                }
                out.add(item);
            }
            if (out.size() >= 3) break; // Personal words cannot crowd out the entire base list.
        }
        for (Candidate c : base) if (seen.add(c.text)) out.add(c);
        return out;
    }
    static double score(MemoryEntry e, long now) {
        double days = Math.max(0L, now - e.updated) / 86400000.0;
        return (e.pinned ? 100 : 0) + (e.manual ? 20 : 0)
                + 3 * Math.log1p(e.selectedUses) + Math.log1p(e.uses) + 2.0 / (1.0 + days / 14.0);
    }
    private static final class Match {
        final MemoryEntry entry;
        final PinyinReading reading;
        final boolean inferred;
        Match(MemoryEntry entry, PinyinReading reading, boolean inferred) {
            this.entry = entry; this.reading = reading; this.inferred = inferred;
        }
    }
    private static Match match(MemoryEntry e, String input, String flattened, boolean numeric, String prefix) {
        PinyinReading possible = null;
        for (PinyinReading reading : e.readings) {
            // A locked syllable is a boundary, not just a letter prefix: xi' must not recall xian.
            if (!prefix.isEmpty() && !(reading.spelling + "'").startsWith(prefix)) continue;
            boolean direct = numeric ? reading.digits.equals(flattened) : input.indexOf('\'') >= 0
                    ? reading.spelling.equals(input) : reading.flat.equals(flattened);
            if (direct) {
                PinyinReading resolved = possible != null && reading.spelling.indexOf('\'') < 0 ? possible : reading;
                return new Match(e, resolved, false);
            }
            if (possible == null && (numeric ? reading.matchesDigitPrefixes(flattened, prefix)
                    : reading.matchesPrefixes(input))) possible = reading;
        }
        return possible == null ? null : new Match(e, possible, true);
    }
}
