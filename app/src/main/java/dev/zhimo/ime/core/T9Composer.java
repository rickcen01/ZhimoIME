package dev.zhimo.ime.core;

import java.util.*;

/** Confirmed syllables constrain decoding without replacing or losing the original digits. */
public final class T9Composer {
    private final List<String> locked = new ArrayList<>();
    public void clear() { locked.clear(); }
    public String prefix() { return locked.isEmpty() ? "" : String.join("'", locked) + "'"; }
    public int consumed() { return prefix().replace("'", "").length(); }
    public void restore(String prefix, String raw) {
        clear(); for (String syllable : prefix.split("'")) if (!syllable.isEmpty()) locked.add(syllable);
        adjust(raw);
    }
    public void adjust(String raw) {
        while (!locked.isEmpty() && !raw.startsWith(Personalizer.t9(prefix().replace("'", "")))) locked.remove(locked.size() - 1);
    }
    public boolean choose(String syllable, String raw) {
        adjust(raw);
        if (!Syllables.ALL.contains(syllable) || !raw.substring(consumed()).startsWith(Personalizer.t9(syllable))) return false;
        locked.add(syllable); return true;
    }
    public boolean undo() {
        if (locked.isEmpty()) return false;
        locked.remove(locked.size() - 1); return true;
    }
    public List<String> options(String raw, List<Candidate> candidates) {
        adjust(raw);
        if (!raw.matches("[2-9]+") || consumed() >= raw.length()) return Collections.emptyList();
        String remaining = raw.substring(consumed());
        LinkedHashSet<String> result = new LinkedHashSet<>();
        for (Candidate c : candidates) {
            String pinyin = c.pinyin;
            if (!prefix().isEmpty() && !pinyin.startsWith(prefix())) continue;
            String first = pinyin.substring(Math.min(prefix().length(), pinyin.length())).split("'")[0];
            if (Syllables.ALL.contains(first) && remaining.startsWith(Personalizer.t9(first))) result.add(first);
        }
        List<String> rest = new ArrayList<>();
        for (String s : Syllables.ALL) if (remaining.startsWith(Personalizer.t9(s))) rest.add(s);
        rest.sort(Comparator.comparingInt(String::length).reversed().thenComparing(s -> s));
        result.addAll(rest); return new ArrayList<>(result);
    }
}
