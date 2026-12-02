package dev.zhimo.ime.core;

import java.util.ArrayList;
import java.util.List;

/** Combines the ordinary spelling path with the keyboard error model for alphabetic input. */
public final class TypoCandidates {
    private static final int HEAD_SIZE = 2;
    // Differences are in native log-score units. A second interpretation needs to be
    // competitive with the winner as well as with the ordinary spelling.
    private static final double ALTERNATIVE_GAP = 3.0;
    private static final String[] KEY_ROWS = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};

    private TypoCandidates() {}

    public static List<Candidate> merge(String input, List<Candidate> ordinary, Candidate[] repairs) {
        if (repairs.length == 0) return ordinary;
        Candidate first = ordinary.isEmpty() ? null : ordinary.get(0);
        boolean whole = first != null && first.consumed == input.length();
        boolean exact = whole && MemoryCodes.flat(first.pinyin).equals(input);
        boolean word = whole && first.tokens.length == 1 && first.text.codePointCount(0, first.text.length()) > 1;
        boolean shorthand = word && !exact && new PinyinReading(first.pinyin).matchesPrefixes(input);
        boolean literal = whole && first.text.equalsIgnoreCase(input);
        boolean mixed = whole && !word && first.text.chars().anyMatch(TypoCandidates::isLatinKey)
                && first.text.codePoints().anyMatch(ch -> Character.UnicodeScript.of(ch) == Character.UnicodeScript.HAN);
        boolean typedLatin = exact && mixed && hasTypedLatinRun(first.text, input);
        List<Candidate> head = new ArrayList<>(HEAD_SIZE);
        double bestRepair = Double.NEGATIVE_INFINITY;
        // JNI combines keyboard error and language-model costs and returns best first.
        for (Candidate repair : repairs) {
            if (repair.score < bestRepair - ALTERNATIVE_GAP) break;
            String reading = MemoryCodes.flat(repair.pinyin);
            if (input.equals(reading) || repair.consumed != input.length() || textIn(head, repair.text) != null
                    || !repair.text.codePoints().allMatch(ch -> Character.UnicodeScript.of(ch) == Character.UnicodeScript.HAN))
                continue;
            Candidate existing = textIn(ordinary, repair.text);
            if (existing != null && existing.consumed == input.length() &&
                    (MemoryCodes.flat(existing.pinyin).equals(input) || new PinyinReading(existing.pinyin).matchesPrefixes(input)))
                continue;

            // A substitution or swap can explain every key, including the last one,
            // while a shorthand analysis may have to invent an additional syllable.
            boolean reordered = localReorder(input, reading);
            boolean alignedEdit = reordered || neighborSubstitution(input, reading);
            boolean structured = repair.repairKind == Candidate.PHONETIC || repair.repairKind == Candidate.REPETITION;
            if (shorthand && !alignedEdit && !structured && repair.text.codePointCount(0, repair.text.length()) <
                    first.text.codePointCount(0, first.text.length())) continue;

            double lead = first == null ? Double.POSITIVE_INFINITY : repair.score - first.score;
            boolean exactWord = exact && first.tokens.length == 1;
            if (typedLatin && (!alignedEdit || lead < 1.5)) continue;
            // A legal but uncommon spelling can still have a competitive phonetic alternative.
            // The exact dictionary word keeps the first slot, including in a genuine reduplication.
            double minimumLead = exactWord ? (structured ? -0.7 : 1.5) : -ALTERNATIVE_GAP;
            if (whole && lead < minimumLead) continue;
            if (head.isEmpty()) {
                // An exact dictionary word remains first. For an exact multi-token phrase,
                // changing an otherwise valid spelling needs stronger, aligned evidence.
                double margin = word && !(shorthand && reordered) ? 2.5 : 1.0;
                if (exact && !mixed) margin = 3.0;
                boolean promote = first == null || (!literal && !typedLatin && !exactWord && lead > margin
                        && (!exact || mixed || alignedEdit || structured));
                if (!promote) {
                    if (first.text.equals(repair.text)) continue;
                    head.add(first);
                }
            }
            head.add(repair.corrected(reading, input.length()));
            bestRepair = Math.max(bestRepair, repair.score);
            if (head.size() == HEAD_SIZE) break;
        }
        if (head.isEmpty()) return ordinary;
        List<Candidate> result = new ArrayList<>(head.size() + ordinary.size());
        result.addAll(head);
        for (Candidate c : ordinary) if (textIn(head, c.text) == null) result.add(c);
        return result;
    }

    private static Candidate textIn(List<Candidate> items, String text) {
        for (Candidate c : items) if (c.text.equals(text)) return c;
        return null;
    }

    private static boolean isLatinKey(int ch) {
        return (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z');
    }

    private static boolean hasTypedLatinRun(String surface, String input) {
        for (int i = 0; i < surface.length();) {
            int start = i;
            while (i < surface.length() && isLatinKey(surface.charAt(i))) i++;
            if (i - start >= 3 && input.contains(surface.substring(start, i).toLowerCase(java.util.Locale.ROOT))) return true;
            if (i == start) i++;
        }
        return false;
    }

    private static boolean neighborSubstitution(String input, String reading) {
        if (input.length() != reading.length()) return false;
        int i = 0;
        while (i < input.length() && input.charAt(i) == reading.charAt(i)) i++;
        if (i == input.length() || !input.regionMatches(i + 1, reading, i + 1, input.length() - i - 1)) return false;
        // Same row offsets and distance as the native QWERTY error model, in hundredths of a key.
        int firstRow = -1, secondRow = -1, firstX = 0, secondX = 0;
        for (int row = 0; row < KEY_ROWS.length; row++) {
            int x = KEY_ROWS[row].indexOf(input.charAt(i)), y = KEY_ROWS[row].indexOf(reading.charAt(i));
            if (x >= 0) { firstRow = row; firstX = 100 * x + 38 * row; }
            if (y >= 0) { secondRow = row; secondX = 100 * y + 38 * row; }
        }
        return firstRow >= 0 && secondRow >= 0 && Math.abs(firstRow - secondRow) <= 1 && Math.abs(firstX - secondX) <= 115;
    }

    private static boolean localReorder(String input, String reading) {
        if (input.length() != reading.length()) return false;
        int at = 0;
        while (at < input.length() && input.charAt(at) == reading.charAt(at)) at++;
        if (at + 1 >= input.length()) return false;
        char a = input.charAt(at), b = input.charAt(at + 1);
        char x = reading.charAt(at), y = reading.charAt(at + 1);
        if (a == y && b == x && input.regionMatches(at + 2, reading, at + 2, input.length() - at - 2)) return true;
        if (at + 2 >= input.length() || !input.regionMatches(at + 3, reading, at + 3, input.length() - at - 3)) return false;
        char c = input.charAt(at + 2), z = reading.charAt(at + 2);
        return (a == z && b == x && c == y) || (a == y && b == z && c == x);
    }

    /** Personal choices can occupy the front slots after ordinary decoding has finished. */
    public static List<Candidate> afterLocalRanking(List<Candidate> ranked) {
        List<Candidate> kept = null;
        for (int i = HEAD_SIZE; i < ranked.size(); i++) {
            Candidate c = ranked.get(i);
            if (!c.personal && !c.correction.isEmpty()) {
                if (kept == null) kept = new ArrayList<>(ranked.subList(0, i));
            } else if (kept != null) {
                kept.add(c);
            }
        }
        return kept == null ? ranked : kept;
    }
}
