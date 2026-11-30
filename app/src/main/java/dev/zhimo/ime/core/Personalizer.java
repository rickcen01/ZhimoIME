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
        Set<String> blocked = new HashSet<>();
        for (MemoryEntry e : memories) if (e.rejected && e.scope.equals(scope) && e.code.equals(code)) blocked.add(e.text);
        if (!blocked.isEmpty()) {
            base = new ArrayList<>(base);
            base.removeIf(c -> !c.correction.isEmpty() && blocked.contains(c.text));
        }
        List<MemoryEntry> matches = new ArrayList<>();
        for (MemoryEntry e : memories) {
            if (e.rejected || blocked.contains(e.text) || !(e.scope.equals(scope) || (e.manual && e.scope.equals("*")))) continue;
            if (matchingCode(e, code, numeric, prefix) != null) matches.add(e);
        }
        matches.sort(Comparator.comparingDouble((MemoryEntry e) -> -score(e, now)));
        List<Candidate> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (MemoryEntry e : matches) {
            if (seen.add(e.text)) {
                Candidate original = null;
                for (Candidate c : base) if (c.text.equals(e.text) && c.consumed == code.length()) { original = c; break; }
                Candidate item = original == null ? new Candidate(e.text, matchingCode(e, code, numeric, prefix), code.length(), e.id)
                        : original.personal(e.id, code.length());
                // One automatic space acceptance does not establish a strong preference.
                if (!e.manual && !e.pinned && e.selectedUses == 0 && e.uses < 2 && out.isEmpty()
                        && !base.isEmpty() && !base.get(0).text.equals(e.text)) {
                    out.add(base.get(0)); seen.add(base.get(0).text);
                }
                out.add(item);
            }
            if (out.size() >= 3) break; // Personal words cannot crowd out the entire base list.
        }
        for (Candidate c : base) if (seen.add(c.text)) out.add(c);
        return out;
    }
    private static double score(MemoryEntry e, long now) {
        double days = Math.max(0L, now - e.updated) / 86400000.0;
        return (e.pinned ? 100 : 0) + (e.manual ? 20 : 0)
                + 3 * Math.log1p(e.selectedUses) + Math.log1p(e.uses) + 2.0 / (1.0 + days / 14.0);
    }
    private static String matchingCode(MemoryEntry e, String input, boolean numeric, String prefix) {
        List<String> codes = new ArrayList<>(); codes.add(e.code); codes.addAll(e.aliases);
        for (String code : codes) {
            // A locked syllable is a boundary, not just a letter prefix: xi' must not recall xian.
            if (!prefix.isEmpty() && (!code.matches("[a-z']+") || !(code + "'").startsWith(prefix))) continue;
            if (!numeric && input.contains("'") && !code.equals(input)) continue;
            String key = numeric ? t9(MemoryCodes.flat(code)) : MemoryCodes.flat(code);
            if (key.equals(MemoryCodes.flat(input))) return code;
            if (!numeric && !input.contains("'") && input.length() >= 2 && code.contains("'")) {
                StringBuilder initials = new StringBuilder(); boolean complete = true;
                for (String syllable : code.split("'")) {
                    if (!Syllables.ALL.contains(syllable)) { complete = false; break; }
                    initials.append(syllable.charAt(0));
                }
                if (complete && initials.toString().equals(input)) return code;
            }
        }
        return null;
    }
}
