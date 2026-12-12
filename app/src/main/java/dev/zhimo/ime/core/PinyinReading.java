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
        return match(input, positions, next, false, 0);
    }

    /** A chosen T9 syllable consumes its full digit span, even in a shortened reading. */
    public boolean matchesDigitPrefixes(String input, String locked) {
        if (!locked.isEmpty() && !(spelling + "'").startsWith(locked)) return false;
        return match(input, null, null, true, MemoryCodes.flat(locked).length());
    }

    private boolean match(String input, boolean[] positions, boolean[] next, boolean numeric, int locked) {
        int end = input.length();
        if (syllables.length < 2 || initials.isEmpty() || end < syllables.length ||
                end > (numeric ? digits.length() : spelling.length()) ||
                input.charAt(0) != (numeric ? digits.charAt(0) : initials.charAt(0)) || input.charAt(end - 1) == '\'')
            return false;
        if (end == syllables.length && locked == 0)
            return input.equals(numeric ? Personalizer.t9(initials) : initials);
        if (positions == null) {
            positions = new boolean[end + 1];
            next = new boolean[end + 1];
        } else Arrays.fill(positions, false);
        positions[0] = true;
        int offset = 0;
        for (String syllable : syllables) {
            Arrays.fill(next, false);
            boolean found = false;
            for (int start = 0; start < end; start++) {
                if (!positions[start]) continue;
                for (int i = 0; i < syllable.length() && start + i < end; i++) {
                    if (input.charAt(start + i) != (numeric ? digits.charAt(offset + i) : syllable.charAt(i))) break;
                    if (offset < locked && i + 1 < syllable.length()) continue;
                    int at = start + i + 1;
                    if (!numeric && at < end && input.charAt(at) == '\'') at++;
                    next[at] = true;
                    found = true;
                }
            }
            if (!found) return false;
            offset += syllable.length();
            boolean[] previous = positions; positions = next; next = previous;
        }
        return positions[end];
    }
}
