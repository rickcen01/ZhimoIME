package dev.zhimo.ime;

import android.content.Context;
import dev.zhimo.ime.core.Candidate;
import dev.zhimo.ime.core.*;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.*;

/** Used only by the IME's serial worker. No native learning or input-text logging. */
final class NativeEngine implements AutoCloseable {
    static { System.loadLibrary("zhimo"); }
    private long handle;
    private static native long open(String directory);
    private static native boolean gruReady(long handle);
    private static native Candidate[] decode(long handle, String input, boolean t9, String prefix, int[] context);
    private static native Candidate[] correct(long handle, String input, boolean numeric, String prefix, int[] context);
    private static native Candidate[] next(long handle, int[] context);
    private static native void trim(long handle);
    private static native void close(long handle);

    boolean initialize(Context context) throws Exception {
        if (handle != 0) return true;
        File directory = new File(context.getNoBackupFilesDir(), "engine-v1");
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Engine storage unavailable");
        List<String> essential = Arrays.asList("sime.dict", "sime.cnt", "gru.embedding.i8",
                "gru.pinyin.ncnn.bin", "gru.pinyin.ncnn.param", "gru.t9.ncnn.bin", "gru.t9.ncnn.param");
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(context.getAssets().open("MANIFEST.sha256")))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String[] parts = line.trim().split("\\s+", 2);
                if (parts.length != 2) continue;
                String name = parts[1].replaceFirst("^\\*", "").replaceFirst("^save/", "");
                if (!essential.contains(name)) continue;
                File target = new File(directory, name);
                if (target.isFile() && digest(target).equals(parts[0])) continue;
                File temp = new File(directory, name + ".part");
                try (InputStream in = context.getAssets().open(name); FileOutputStream out = new FileOutputStream(temp)) {
                    byte[] buffer = new byte[65536]; int n;
                    while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
                    out.getFD().sync();
                }
                if (!digest(temp).equals(parts[0])) { temp.delete(); throw new IOException("Bundled model checksum mismatch"); }
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            }
        }
        for (String name : essential) if (!new File(directory, name).isFile()) throw new IOException("Missing bundled model");
        handle = open(directory.getAbsolutePath());
        return handle != 0;
    }
    boolean hasGru() { return handle != 0 && gruReady(handle); }
    List<Candidate> candidates(String input, boolean t9) {
        return candidates(input, t9, "", new int[0], true);
    }
    List<Candidate> rawCandidates(String input, boolean t9, String prefix, int[] context) {
        return handle == 0 ? Collections.emptyList() : Arrays.asList(decode(handle, input, t9, prefix, context));
    }
    List<Candidate> candidates(String input, boolean t9, String prefix, int[] context, boolean correct) {
        List<Candidate> base = rawCandidates(input, t9, prefix, context);
        if (!correct || handle == 0 || input.length() < 4 || input.length() > 48) return base;
        List<Candidate> corrections = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (!base.isEmpty() && base.get(0).consumed == input.length()) seen.add(base.get(0).text);
        for (Candidate c : correct(handle, input, t9, prefix, context)) {
            String canonical = MemoryCodes.flat(c.pinyin);
            if (seen.contains(c.text) || (t9 ? Personalizer.t9(canonical) : canonical).equals(input)
                    || c.text.codePoints().anyMatch(ch -> Character.UnicodeScript.of(ch) != Character.UnicodeScript.HAN)) continue;
            seen.add(c.text);
            corrections.add(c.corrected(canonical, input.length()));
            if (corrections.size() == 4) break;
        }
        if (corrections.isEmpty()) return base;
        corrections.sort(Comparator.comparingDouble((Candidate c) -> -c.score));
        List<Candidate> result = new ArrayList<>(base);
        Candidate first = base.isEmpty() ? null : base.get(0);
        boolean whole = first != null && first.consumed == input.length();
        boolean exact = whole && MemoryCodes.flat(first.pinyin).equals(input);
        boolean dictionaryWord = whole && first.tokens.length == 1 && first.text.codePointCount(0, first.text.length()) > 1;
        boolean shortcut = !t9 && dictionaryWord && new PinyinReading(first.pinyin).matchesPrefixes(input);
        boolean allowFirst = !t9 && first != null && !exact && !first.text.equalsIgnoreCase(input) && !Syllables.complete(input);
        boolean mixedFallback = !t9 && whole && first.tokens.length > 1
                && first.text.chars().anyMatch(ch -> ch >= 'a' && ch <= 'z')
                && first.text.codePoints().anyMatch(ch -> Character.UnicodeScript.of(ch) == Character.UnicodeScript.HAN);
        int nextSlot = 0;
        for (Candidate candidate : corrections) {
            int slot = 2;
            if (t9) slot = 4;
            else if (first == null) slot = 0;
            else {
                double gain = candidate.score - first.score;
                boolean dropsSyllable = shortcut && candidate.text.codePointCount(0, candidate.text.length()) <
                        first.text.codePointCount(0, first.text.length());
                if (mixedFallback && adjacentSwap(input, candidate.correction)) slot = 0;
                else if ((exact || shortcut) && (dropsSyllable || gain < -2.0)) slot = 5;
                else if (allowFirst && !dropsSyllable && gain > (dictionaryWord ? 2.5 : 1.0)) slot = 0;
            }
            slot = Math.max(slot, nextSlot);
            int existing = -1;
            for (int i = 0; i < result.size(); i++) if (result.get(i).text.equals(candidate.text)) { existing = i; break; }
            if (existing >= 0) {
                Candidate represented = result.get(existing);
                if (represented.consumed == input.length()) {
                    if (existing <= slot) continue;
                    // A reading that already explains every key is still an ordinary shorthand choice.
                    if (!t9 && new PinyinReading(represented.pinyin).matchesPrefixes(input)) candidate = represented;
                }
                result.remove(existing);
            }
            result.add(Math.min(slot, result.size()), candidate);
            nextSlot = slot + (t9 ? 3 : 2);
        }
        return result;
    }
    // A converter may echo unparsed Latin keys alongside Han text. A single swap that
    // spells a complete Chinese word has stronger evidence than that mixed fallback.
    private static boolean adjacentSwap(String input, String reading) {
        if (input.length() != reading.length()) return false;
        int at = 0;
        while (at < input.length() && input.charAt(at) == reading.charAt(at)) at++;
        return at + 1 < input.length() && input.charAt(at) == reading.charAt(at + 1)
                && input.charAt(at + 1) == reading.charAt(at)
                && input.regionMatches(at + 2, reading, at + 2, input.length() - at - 2);
    }
    List<Candidate> predictions(int[] context) {
        if (handle == 0) return Collections.emptyList();
        List<Candidate> result = new ArrayList<>();
        for (Candidate c : next(handle, context)) if (PrivacyPolicy.learnable("a", c.text)) result.add(c.predicted());
        return result;
    }
    void trimCaches() { if (handle != 0) trim(handle); }
    @Override public void close() { if (handle != 0) { close(handle); handle = 0; } }
    private static String digest(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = new FileInputStream(file)) {
            byte[] buffer = new byte[65536]; int n;
            while ((n = input.read(buffer)) != -1) digest.update(buffer, 0, n);
        }
        StringBuilder out = new StringBuilder();
        for (byte b : digest.digest()) out.append(String.format(Locale.ROOT, "%02x", b & 255));
        return out.toString();
    }
}
