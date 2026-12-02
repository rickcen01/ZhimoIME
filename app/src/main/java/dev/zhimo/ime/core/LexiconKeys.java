package dev.zhimo.ime.core;

import java.util.*;

/** Generate bounded B-tree lookup keys using the same syllable inventory and keyboard geometry as the IME. */
public final class LexiconKeys {
    private LexiconKeys() {}
    private static final class Node {
        final Node[] next = new Node[26];
        boolean complete;
    }
    private static final Node ROOT = new Node();
    private static final String[] NEIGHBORS = new String[26];
    static {
        for (String s : Syllables.ALL) {
            Node at = ROOT;
            for (int i = 0; i < s.length(); i++) {
                int key = s.charAt(i) - 'a';
                if (at.next[key] == null) at.next[key] = new Node();
                at = at.next[key];
            }
            at.complete = true;
        }
        for (char a = 'a'; a <= 'z'; a++) {
            StringBuilder near = new StringBuilder();
            for (char b = 'a'; b <= 'z'; b++)
                if (TypoCandidates.neighborSubstitution(String.valueOf(a), String.valueOf(b))) near.append(b);
            NEIGHBORS[a - 'a'] = near.toString();
        }
    }

    /** The literal initials plus plausible splits of mixed input, longest syllable prefix first. */
    public static List<String> initials(String input) {
        Set<String> keys = new LinkedHashSet<>();
        String flat = MemoryCodes.flat(input);
        if (flat.length() < 2 || flat.length() > 48) return Collections.emptyList();
        if (flat.length() <= 16) keys.add(flat);
        splits(input, 0, new StringBuilder(), keys, new int[]{160});
        return new ArrayList<>(keys);
    }
    private static void splits(String input, int pos, StringBuilder initials, Set<String> keys, int[] visits) {
        if (--visits[0] < 0 || keys.size() >= 16) return;
        if (pos == input.length()) {
            if (initials.length() > 1) keys.add(initials.toString());
            return;
        }
        if (initials.length() == 16) return;
        int end = pos;
        Node at = ROOT;
        while (end < input.length() && input.charAt(end) >= 'a' && input.charAt(end) <= 'z') {
            at = at.next[input.charAt(end) - 'a'];
            if (at == null) break;
            end++;
        }
        initials.append(input.charAt(pos));
        for (int next = end; next > pos && visits[0] > 0 && keys.size() < 16; next--) {
            int after = next < input.length() && input.charAt(next) == '\'' ? next + 1 : next;
            splits(input, after, initials, keys, visits);
        }
        initials.setLength(initials.length() - 1);
    }

    /** Test syllable segmentability before probing disk. One machine word holds all reachable offsets. */
    private static boolean spells(String code) {
        long positions = 1L;
        for (int i = 0; i < code.length(); i++) {
            if ((positions & (1L << i)) == 0) continue;
            Node at = ROOT;
            for (int j = i; j < code.length(); j++) {
                at = at.next[code.charAt(j) - 'a'];
                if (at == null) break;
                if (at.complete) positions |= 1L << (j + 1);
            }
        }
        return (positions & (1L << code.length())) != 0;
    }
    private static void add(Set<String> found, String candidate) {
        if (found.size() < 384 && spells(candidate)) found.add(candidate);
    }
    public static List<String> repairs(String raw) {
        if (raw.length() < 5 || raw.length() > 24) return Collections.emptyList();
        Set<String> found = new LinkedHashSet<>();
        for (int i = 0; i < raw.length(); i++) {
            String before = raw.substring(0, i), after = raw.substring(i + 1);
            char a = raw.charAt(i);
            if (!after.isEmpty() && a != after.charAt(0))
                add(found, before + after.charAt(0) + a + after.substring(1));
            add(found, before + after);
            String neighbors = NEIGHBORS[a - 'a'];
            for (int n = 0; n < neighbors.length(); n++) add(found, before + neighbors.charAt(n) + after);
        }
        for (int i = 0; i <= raw.length() && found.size() < 384; i++) {
            String before = raw.substring(0, i), after = raw.substring(i);
            for (char c = 'a'; c <= 'z'; c++) add(found, before + c + after);
        }
        return new ArrayList<>(found);
    }
}
