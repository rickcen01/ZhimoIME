package dev.zhimo.ime.core;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** An immutable, frequency-ordered supplement to the native decoder. */
public final class CommunityLexicon {
    public static final CommunityLexicon EMPTY = new CommunityLexicon(Collections.emptyList(), "");
    private static final int MAX_WORDS = 32000, MAX_LINE_BYTES = 128;
    private static final int MIXED = 0, HEAD = 1, TAIL = 2;
    private final Word[] alphabetical, numeric;
    private final Map<Integer, List<Word>> buckets = new HashMap<>();
    public final String version;

    private static final class Word {
        final String text;
        final PinyinReading reading;
        final long order;
        Word(String text, PinyinReading reading, int weight, int id) {
            this.text = text; this.reading = reading;
            this.order = ((long) (Integer.MAX_VALUE - weight) << 32) | (id & 0xffffffffL);
        }
        String key(boolean digits) { return digits ? reading.digits : reading.flat; }
    }

    private CommunityLexicon(List<Word> words, String version) {
        this.version = version;
        alphabetical = words.toArray(new Word[0]); numeric = alphabetical.clone();
        Arrays.sort(alphabetical, Comparator.comparing(w -> w.reading.flat));
        Arrays.sort(numeric, Comparator.comparing(w -> w.reading.digits));
        for (Word w : words) {
            String flat = w.reading.flat, spelling = w.reading.spelling;
            int n = flat.length();
            index(MIXED, 0, flat.charAt(0), spelling.charAt(spelling.indexOf('\'') + 1), w);
            index(HEAD, n, flat.charAt(0), flat.charAt(1), w);
            index(TAIL, n, flat.charAt(n - 2), flat.charAt(n - 1), w);
        }
    }
    private static int bucket(int kind, int length, char a, char b) {
        return (kind << 16) | (length << 10) | ((a - 'a') << 5) | (b - 'a');
    }
    private void index(int kind, int length, char a, char b, Word w) {
        buckets.computeIfAbsent(bucket(kind, length, a, b), k -> new ArrayList<>()).add(w);
    }
    public int size() { return alphabetical.length; }
    public static CommunityLexicon read(InputStream tsv) throws IOException { return read(tsv, ""); }

    /** Input is decompressed TSV. Cap each line before allocating strings, including malformed downloads. */
    public static CommunityLexicon read(InputStream tsv, String version) throws IOException {
        byte[] chunk = new byte[8192], line = new byte[MAX_LINE_BYTES];
        List<Word> words = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        int n, used = 0, lastWeight = 1_000_000;
        while ((n = tsv.read(chunk)) != -1) {
            for (int i = 0; i < n; i++) {
                if (chunk[i] == '\n') {
                    lastWeight = parse(line, used, lastWeight, words, seen);
                    used = 0;
                } else {
                    if (used == line.length) throw new IOException("词条超过长度上限");
                    line[used++] = chunk[i];
                }
            }
        }
        if (used > 0) parse(line, used, lastWeight, words, seen);
        if (words.isEmpty()) throw new IOException("公共词库为空");
        return new CommunityLexicon(words, version);
    }
    private static int parse(byte[] bytes, int length, int previous, List<Word> words, Set<String> seen) throws IOException {
        if (words.size() >= MAX_WORDS) throw new IOException("公共词库超过词数上限");
        String line = new String(bytes, 0, length, StandardCharsets.UTF_8);
        String[] fields = line.split("\t", -1);
        if (fields.length != 3) throw new IOException("词条列数有误");
        String text = fields[0], spelling = fields[1];
        int count = text.codePointCount(0, text.length());
        if (count < 2 || count > 8 || !text.codePoints().allMatch(cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN))
            throw new IOException("词语字数或字符有误");
        String[] units = spelling.split("'", -1);
        if (units.length != count) throw new IOException("字音数量不符");
        for (String unit : units) if (!Syllables.ALL.contains(unit)) throw new IOException("未知音节");
        int weight = 0;
        if (fields[2].length() > 7) throw new IOException("词频过长");
        for (int i = 0; i < fields[2].length(); i++) {
            char c = fields[2].charAt(i);
            if (c < '0' || c > '9') throw new IOException("词频格式有误");
            weight = weight * 10 + c - '0';
        }
        if (weight < 1 || weight > previous || !seen.add(text + '\t' + spelling)) throw new IOException("词频顺序或重复词条有误");
        words.add(new Word(text, new PinyinReading(spelling), weight, words.size()));
        return weight;
    }

    /** Preserve the first two native/personal candidates. Surface up to two dictionary matches,
     * including at most one spelling repair. Entries consume precisely the keys shown. */
    public List<Candidate> rank(List<Candidate> base, String code, boolean digits, String locked, boolean correct) {
        return rank(base, code, digits, locked, correct, Collections.emptySet());
    }
    public List<Candidate> rank(List<Candidate> base, String code, boolean digits, String locked, boolean correct, Set<String> rejected) {
        return rank(base, code, digits, locked, correct, rejected, null);
    }
    public interface Extension {
        void contribute(Hits hits, String code, String flat, boolean digits, String locked, boolean repair);
    }
    public List<Candidate> rank(List<Candidate> base, String code, boolean digits, String locked, boolean correct, Set<String> rejected, Extension extension) {
        if ((size() == 0 && extension == null) || code.length() < 2 || code.length() > 111 || code.startsWith("'") || code.endsWith("'") || code.contains("''")) return base;
        String flat = MemoryCodes.flat(code);
        for (int i = 0; i < flat.length(); i++) {
            char c = flat.charAt(i);
            if (digits ? c < '2' || c > '9' : c < 'a' || c > 'z') return base;
        }
        Hits hits = new Hits(base, code.length(), rejected);
        boolean repair = correct && !digits && code.equals(flat) && flat.length() >= 5;
        if (repair) {
            int nativeRepairs = 0;
            for (Candidate item : base) if (!item.correction.isEmpty()) nativeRepairs++;
            repair = nativeRepairs < 2;
        }
        if (size() > 0 && code.length() <= 55) collect(hits, code, flat, digits, locked, repair);
        if (extension != null) extension.contribute(hits, code, flat, digits, locked, repair);
        return hits.merge(code.length());
    }
    private void collect(Hits hits, String code, String flat, boolean digits, String locked, boolean repair) {
        Word[] sorted = digits ? numeric : alphabetical;
        int lo = 0, hi = sorted.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (sorted[mid].key(digits).compareTo(flat) < 0) lo = mid + 1;
            else hi = mid;
        }
        for (int i = lo; i < sorted.length && sorted[i].key(digits).equals(flat); i++) {
            Word w = sorted[i];
            if (digits && !locked.isEmpty() && !(w.reading.spelling + "'").startsWith(locked)) continue;
            if (code.indexOf('\'') >= 0 && !atSyllableBoundaries(w.reading.spelling, code)) continue;
            hits.offer(w, 0);
            if (hits.count == 2) break;
        }
        if (!digits && hits.count < 2) {
            boolean[] pos = new boolean[code.length() + 1], next = pos.clone();
            int checked = 0;
            // A mixed reading starts with 1..6 letters of its first syllable and then its second initial.
            for (int at = 1; at < flat.length() && at <= 6; at++) {
                char b = flat.charAt(at);
                int bit = 1 << (b - 'a');
                if ((checked & bit) != 0) continue;
                checked |= bit;
                List<Word> group = buckets.get(bucket(MIXED, 0, flat.charAt(0), b));
                if (group == null) continue;
                for (Word w : group) {
                    if (!hits.canImprove(w, 1)) break;
                    if (w.reading.matchesPrefixes(code, pos, next)) hits.offer(w, 1);
                }
            }
        }
        if (repair && hits.count < 2) {
                int n = flat.length();
                // With one insertion, deletion, substitution or adjacent swap, either the first
                // or the last two letters still agree for inputs of at least five letters.
                for (int len = n - 1; len <= n + 1; len++) {
                    findRepair(hits, flat, bucket(HEAD, len, flat.charAt(0), flat.charAt(1)));
                    findRepair(hits, flat, bucket(TAIL, len, flat.charAt(n - 2), flat.charAt(n - 1)));
                }
        }
    }
    public static boolean atSyllableBoundaries(String spelling, String input) {
        int j = 0;
        for (int i = 0; i < input.length(); i++) {
            if (input.charAt(i) == '\'') {
                if (j >= spelling.length() || spelling.charAt(j++) != '\'') return false;
            } else {
                if (j < spelling.length() && spelling.charAt(j) == '\'') j++;
                j++;
            }
        }
        return true;
    }
    private void findRepair(Hits hits, String input, int key) {
        List<Word> group = buckets.get(key);
        if (group == null) return;
        for (Word w : group) {
            if (!hits.canImprove(w, 2)) break;
            String reading = w.reading.flat;
            if (input.length() == reading.length()) {
                if (TypoCandidates.localReorder(input, reading) || TypoCandidates.neighborSubstitution(input, reading)) hits.offer(w, 2);
            } else {
                String shorter = input.length() < reading.length() ? input : reading;
                String longer = input.length() < reading.length() ? reading : input;
                int pos = 0;
                while (pos < shorter.length() && shorter.charAt(pos) == longer.charAt(pos)) pos++;
                if (shorter.regionMatches(pos, longer, pos + 1, shorter.length() - pos)) hits.offer(w, 2);
            }
        }
    }
    public static final class Hits {
        public static final int EXACT = 0, ABBREVIATED = 1, REPAIR = 2;
        final List<Candidate> base;
        final Set<String> rejected;
        final int length;
        final Word[] words = new Word[2];
        final int[] kinds = new int[2];
        int count;
        Hits(List<Candidate> base, int length, Set<String> rejected) {
            this.base = base; this.length = length; this.rejected = rejected;
        }
        public boolean canMatch(int kind) { return count < 2 || kind <= kinds[count - 1]; }
        public void offer(String text, PinyinReading reading, int weight, int id, int kind) {
            offer(new Word(text, reading, weight, id), kind);
        }
        boolean canImprove(Word word, int kind) {
            int last = count - 1;
            if (count < 2 && (last < 0 || kind != 2 || kinds[last] != 2)) return true;
            return kind < kinds[last] || (kind == kinds[last] && word.order < words[last].order);
        }
        void offer(Word word, int kind) {
            if (kind == 2 && rejected.contains(word.text)) return;
            for (int i = 0; i < base.size(); i++) {
                Candidate existing = base.get(i);
                if (existing.text.equals(word.text) && (i < 2 || existing.consumed != length)) return;
            }
            for (int i = 0; i < count; i++) {
                if (words[i].text.equals(word.text) || (kind == 2 && kinds[i] == 2)) {
                    if (kind > kinds[i] || (kind == kinds[i] && word.order >= words[i].order)) return;
                    if (i + 1 < count) { words[i] = words[i + 1]; kinds[i] = kinds[i + 1]; }
                    count--;
                    break;
                }
            }
            int at = 0;
            while (at < count && (kind > kinds[at] || (kind == kinds[at] && words[at].order <= word.order))) at++;
            if (at == 2) return;
            if (at == 0 && count > 0) { words[1] = words[0]; kinds[1] = kinds[0]; }
            count = Math.min(2, count + 1);
            words[at] = word; kinds[at] = kind;
        }
        List<Candidate> merge(int consumed) {
            if (count == 0) return base;
            List<Candidate> result = new ArrayList<>(base);
            for (int i = 0; i < count; i++) {
                Word w = words[i];
                int slot = Math.min((kinds[i] == 0 ? 2 : 3) + i, result.size());
                Candidate candidate = new Candidate(w.text, w.reading.spelling, consumed);
                if (kinds[i] == 2) candidate = candidate.corrected(w.reading.flat, consumed);
                for (int j = 0; j < result.size(); j++) {
                    Candidate existing = result.get(j);
                    if (!existing.text.equals(w.text)) continue;
                    candidate = existing;
                    result.remove(j); slot = Math.min(slot, j); break;
                }
                result.add(slot, candidate);
            }
            return result;
        }
    }
}
