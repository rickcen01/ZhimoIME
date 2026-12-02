package dev.zhimo.ime.core;

import java.util.Arrays;

/** An immutable reading used for local dictionary and personal shortcut matching. */
public final class PinyinReading {
    public final String spelling, flat, digits;
    private final String[] syllables;
    private final String initials;

    public PinyinReading(String spelling) {
        this.spelling = spelling;
        flat = MemoryCodes.flat(spelling);
        digits = Personalizer.t9(flat);
        syllables = spelling.split("'", -1);
        StringBuilder first = new StringBuilder(syllables.length);
        for (String syllable : syllables) {
            if (!Syllables.ALL.contains(syllable)) break;
            first.append(syllable.charAt(0));
        }
        initials = first.length() == syllables.length ? first.toString() : "";
    }

    /** Match a nonempty prefix of every syllable. Typed separators must fall on real boundaries. */
    public boolean matchesPrefixes(String input) {
        return matchesPrefixes(input, null, null);
    }

    boolean matchesPrefixes(String input, boolean[] positions, boolean[] next) {
        int end = input.length();
        if (syllables.length < 2 || initials.isEmpty() || end < syllables.length ||
                end > spelling.length() || input.charAt(0) != initials.charAt(0) || input.charAt(end - 1) == '\'')
            return false;
        if (end == syllables.length) return input.equals(initials);
        if (positions == null) {
            positions = new boolean[end + 1];
            next = new boolean[end + 1];
        } else Arrays.fill(positions, false);
        positions[0] = true;
        for (String syllable : syllables) {
            Arrays.fill(next, false);
            boolean found = false;
            for (int start = 0; start < end; start++) {
                if (!positions[start]) continue;
                for (int i = 0; i < syllable.length() && start + i < end; i++) {
                    if (input.charAt(start + i) != syllable.charAt(i)) break;
                    int at = start + i + 1;
                    if (at < end && input.charAt(at) == '\'') at++;
                    next[at] = true;
                    found = true;
                }
            }
            if (!found) return false;
            boolean[] previous = positions; positions = next; next = previous;
        }
        return positions[end];
    }
}
