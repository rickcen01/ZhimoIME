package dev.zhimo.ime.core;

public final class MemoryCodes {
    private MemoryCodes() {}
    public static String flat(String code) { return code.replace("'", ""); }
    public static String canonical(String input, Candidate candidate) {
        String pinyin = candidate.pinyin;
        if (!pinyin.matches("[a-z]+('[a-z]+)*")) return input;
        String original = flat(input), normalized = flat(pinyin);
        if (original.equals(normalized) || Personalizer.t9(normalized).equals(original) || candidate.hotword ||
                !candidate.correction.isEmpty() || new PinyinReading(pinyin).matchesPrefixes(input)) return pinyin;
        return input;
    }
}
