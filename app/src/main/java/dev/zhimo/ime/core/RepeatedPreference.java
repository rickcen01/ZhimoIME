package dev.zhimo.ime.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Reuse a learned word's spelling alias when the user types it twice or three times. */
final class RepeatedPreference {
    private RepeatedPreference() {}

    static List<Candidate> apply(List<Candidate> base, List<MemoryEntry> memories, String code,
                                 String scope, long now, Set<String> blockedPhrases) {
        if (code.length() < 6 || code.length() > 48) return base;
        String two = unit(code, 2), three = unit(code, 3);
        if (two == null && three == null) return base;
        for (int i = 0; i < code.length(); i++)
            if (code.charAt(i) < 'a' || code.charAt(i) > 'z') return base;
        Set<String> blockedTwo = new HashSet<>(), blockedThree = new HashSet<>();
        for (MemoryEntry e : memories) {
            if (!e.rejected || !e.scope.equals(scope)) continue;
            if (e.code.equals(two)) blockedTwo.add(e.text);
            if (e.code.equals(three)) blockedThree.add(e.text);
        }

        double best = Double.NEGATIVE_INFINITY;
        String text = null, spelling = null;
        for (MemoryEntry e : memories) {
            if (e.rejected || (e.selectedUses == 0 && !e.pinned && !e.manual)
                    || !(e.scope.equals(scope) || e.manual && e.scope.equals("*"))) continue;
            for (int copies = 2; copies <= 3; copies++) {
                String unit = copies == 2 ? two : three;
                if (unit == null || !e.aliases.contains(unit) || e.readings.get(0).flat.equals(unit)
                        || (copies == 2 ? blockedTwo : blockedThree).contains(e.text)) continue;
                PinyinReading canonical = e.readings.get(0);
                if (e.code.indexOf('\'') < 0 || !canonical.matchesPrefixes(canonical.flat)) continue;
                String phrase = repeat(e.text, "", copies);
                String reading = repeat(e.code, "'", copies);
                if (blockedPhrases.contains(phrase) || !PrivacyPolicy.learnable(reading, phrase)) continue;
                double score = Personalizer.score(e, now);
                if (score > best) {
                    best = score;
                    text = phrase;
                    spelling = reading;
                }
            }
        }
        if (text == null) return base;
        Candidate phrase = new Candidate(text, spelling, code.length());
        List<Candidate> next = new ArrayList<>(base.size() + 1);
        for (Candidate c : base) {
            if (!text.equals(c.text)) next.add(c);
            else if (c.consumed == code.length() && spelling.equals(c.pinyin)) phrase = c;
        }
        // Committing this new phrase must learn a separate entry from its source word.
        next.add(0, phrase.corrected(MemoryCodes.flat(spelling), code.length()));
        return next;
    }

    private static String unit(String code, int copies) {
        int size = code.length() / copies;
        if (size < 3 || size * copies != code.length()
                || !code.regionMatches(size, code, 0, code.length() - size)) return null;
        return code.substring(0, size);
    }

    private static String repeat(String value, String separator, int count) {
        String twice = value + separator + value;
        return count == 2 ? twice : twice + separator + value;
    }
}
