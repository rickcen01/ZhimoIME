package dev.zhimo.ime.core;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.GZIPInputStream;

/** Read-only flat trie. All per-query state is local to the decoder thread. */
public final class EnglishLexicon {
    private static final int MAX = 24, LIMIT = 5;
    private static final String DIGITS = "22233344455566677778889999";
    private final int[] nodes;
    private final byte[] names;
    public final int size;

    public EnglishLexicon(InputStream input) throws IOException {
        try (DataInputStream in = new DataInputStream(new GZIPInputStream(new BufferedInputStream(input)))) {
            if (in.readInt() != 0x5a454e31) throw new IOException("Invalid English trie");
            size = in.readInt();
            int count = in.readInt(), bytes = in.readInt();
            if (size <= 0 || count < size || count > 800000 || bytes <= 0 || bytes > 4000000)
                throw new IOException("Invalid English trie bounds");
            nodes = new int[count * 3];
            byte[] block = new byte[32768];
            for (int i = 0, n; i < nodes.length; i += n) {
                n = Math.min(nodes.length - i, block.length / 4);
                in.readFully(block, 0, n * 4);
                ByteBuffer.wrap(block).asIntBuffer().get(nodes, i, n);
            }
            names = new byte[bytes];
            in.readFully(names);
            if (in.read() != -1 || nodes[0] != count) throw new IOException("Incomplete English trie");
            for (int i = 0; i < nodes.length; i += 3) {
                int end = nodes[i] & 0xffffff;
                if (end <= i / 3 || end > count) throw new IOException("Invalid trie offset");
                for (int j = 1; j <= 2; j++) {
                    int p = nodes[i + j];
                    if (p == 0) continue;
                    if (p < 0 || p >= bytes - 1 || (names[p + 1] & 255) > MAX || names[p + 1] < 2
                            || p + 2 + names[p + 1] > bytes) throw new IOException("Invalid English word");
                }
            }
        }
    }

    public List<String> suggest(String raw, boolean numeric, boolean correct) {
        if (raw.length() < (numeric ? 4 : 2) || raw.length() > MAX) return Collections.emptyList();
        String code = raw.toLowerCase(Locale.ROOT);
        for (int i = 0; i < code.length(); i++) {
            char c = code.charAt(i);
            if (numeric ? c < '2' || c > '9' : c < 'a' || c > 'z') return Collections.emptyList();
        }
        Search search = new Search(code, numeric, correct);
        search.walk(0, 0, 0);
        boolean caps = !numeric && raw.equals(raw.toUpperCase(Locale.ROOT));
        boolean capital = !numeric && Character.isUpperCase(raw.charAt(0));
        List<String> result = new ArrayList<>(LIMIT);
        for (int p : search.ids) {
            if (p == 0) break;
            String word = new String(names, p + 2, names[p + 1], StandardCharsets.US_ASCII);
            if (caps) word = word.toUpperCase(Locale.ROOT);
            else if (capital && word.equals(word.toLowerCase(Locale.ROOT)))
                word = Character.toUpperCase(word.charAt(0)) + word.substring(1);
            result.add(word);
        }
        return result;
    }

    private final class Search {
        final String code;
        final int n, edits;
        final boolean numeric;
        final int[] ids = new int[LIMIT], scores = new int[LIMIT];
        final int[][] rows;
        Search(String code, boolean numeric, boolean correct) {
            this.code = code; this.numeric = numeric; n = code.length();
            edits = !correct || numeric || n < 3 ? 0 : n < 6 ? 1 : 2;
            Arrays.fill(scores, Integer.MIN_VALUE);
            rows = new int[Math.min(MAX, n + edits) + 1][n + 1];
            for (int i = 0; i <= n; i++) rows[0][i] = i;
        }
        void offer(int id, int distance, boolean prefix) {
            if (id == 0) return;
            int freq = names[id] & 255, length = names[id + 1];
            if (distance > 0 && (freq < 60 || (n <= 4 && freq < 100) || length < 3)) return;
            if (distance > 1 && freq < 105) return;
            if (prefix && (length <= n || (distance > 0 && (n < 5 || distance > 1)))) return;
            int score = freq - distance * 78 - (prefix ? 13 + 7 * (length - n) : 0);
            if (distance == 0) score += !prefix ? 110 : n >= 4 ? 28 : 0;
            if (score <= scores[LIMIT - 1]) return;
            int slot = LIMIT - 1;
            for (int i = 0; i < LIMIT; i++) if (ids[i] == id) {
                if (score <= scores[i]) return;
                slot = i; break;
            }
            while (slot > 0 && scores[slot - 1] < score) {
                ids[slot] = ids[slot - 1]; scores[slot] = scores[slot - 1]; slot--;
            }
            scores[slot] = score; ids[slot] = id;
        }

        // Banded optimal-string-alignment distance. Skip every descendant as
        // soon as the prefix is outside the budget, including for T9 ambiguity.
        void walk(int parent, int depth, int previousLetter) {
            int end = nodes[parent * 3] & 0xffffff;
            int d = depth + 1;
            for (int child = parent + 1; child < end; child = nodes[child * 3] & 0xffffff) {
                int node = child * 3, letter = nodes[node] >>> 24;
                int distance = 0;
                if (edits == 0) {
                    int symbol = numeric ? DIGITS.charAt(letter - 'a') : letter;
                    if (symbol != code.charAt(depth)) continue;
                } else {
                    int[] prev = rows[depth], row = rows[d];
                    int start = Math.max(1, d - edits), stop = Math.min(n, d + edits);
                    row[0] = d;
                    if (start > 1) row[start - 1] = edits + 1;
                    if (stop < n) row[stop + 1] = edits + 1;
                    int min = edits + 1;
                    for (int j = start; j <= stop; j++) {
                        int v = Math.min(prev[j] + 1, row[j - 1] + 1);
                        v = Math.min(v, prev[j - 1] + (letter == code.charAt(j - 1) ? 0 : 1));
                        if (j > 1 && depth > 0 && code.charAt(j - 2) == letter && code.charAt(j - 1) == previousLetter)
                            v = Math.min(v, rows[depth - 1][j - 2] + 1);
                        row[j] = v;
                        min = Math.min(min, v);
                    }
                    if (min > edits) continue;
                    distance = stop == n ? row[n] : edits + 1;
                }
                if (d >= n - edits && distance <= edits) {
                    offer(nodes[node + 1], distance, false);
                    // A missing letter in a still-incomplete prefix (envron -> environ…)
                    // reaches the right subtree one level deeper.
                    if (distance <= 1 && (d == n || d == n + 1 && n >= 5)) {
                        // Each child has the most useful completion for its subtree.
                        int last = nodes[node] & 0xffffff;
                        for (int i = child + 1; i < last; i = nodes[i * 3] & 0xffffff)
                            offer(nodes[i * 3 + 2], distance, true);
                    }
                }
                if (d < n + edits && d < MAX) walk(child, d, letter);
            }
        }
    }

    public List<Candidate> mix(List<Candidate> base, String raw, boolean numeric, boolean correct) {
        if (raw.length() > MAX || raw.indexOf('\'') >= 0) return base;
        boolean pinyin = !numeric && Syllables.complete(raw.toLowerCase(Locale.ROOT));
        // Long, well-formed Pinyin strings already have strong evidence.
        // Keep literal completions but avoid displacing words with distant repairs.
        List<String> words = suggest(raw, numeric, correct && !(pinyin && raw.length() >= 6));
        if (words.isEmpty()) return base;
        boolean exact = !numeric && words.get(0).equalsIgnoreCase(raw);
        if (pinyin && !exact && raw.length() <= 3) return base;
        int limit = numeric ? 2 : pinyin ? 1 : 4;
        int first = numeric || pinyin ? 3 : exact || raw.length() >= 4 ? 1 : 2;
        // Sime can also emit Latin spellings (e.g. Hello, hello and HELLO
        // on the same T9 code). Collapse those variants into one explicit pick.
        List<Candidate> out = new ArrayList<>(base.size() + limit);
        Set<String> seen = new HashSet<>();
        for (Candidate c : base) {
            boolean replaced = false;
            if (!c.personal && !c.hotword && c.consumed == raw.length()) {
                for (int i = 0; i < Math.min(limit, words.size()); i++)
                    if (words.get(i).equalsIgnoreCase(c.text)) { replaced = true; break; }
            }
            if (replaced) continue;
            if (c.trend == Candidate.Trend.DOUYIN_BOARD) first = Math.max(first, out.size() + 1);
            out.add(c);
            seen.add(c.text);
        }
        int added = 0;
        for (String word : words) {
            if (!seen.add(word)) continue;
            int index = Math.min(out.size(), first + added * 2);
            out.add(index, Candidate.english(word, raw.length()));
            if (++added == limit) break;
        }
        return out;
    }
}
