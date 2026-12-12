package dev.zhimo.ime.core;

public final class MemoryCodes {
    private MemoryCodes() {}
    public static String flat(String code) { return code.replace("'", ""); }
    public static String repeatedUnit(String code, int copies) {
        int size = code.length() / copies;
        if (size < 3 || size * copies != code.length()
                || !code.regionMatches(size, code, 0, code.length() - size)) return null;
        return code.substring(0, size);
    }
    public static String canonical(String input, Candidate candidate) {
        String pinyin = candidate.pinyin;
        if (!pinyin.matches("[a-z]+('[a-z]+)*")) return input;
        String original = flat(input), normalized = flat(pinyin);
        if (original.equals(normalized) || Personalizer.t9(normalized).equals(original) || candidate.hotword ||
                !candidate.correction.isEmpty()) return pinyin;
        PinyinReading reading = new PinyinReading(pinyin);
        if (!original.isEmpty() && Character.isDigit(original.charAt(0))
                ? reading.matchesDigitPrefixes(original, "") : reading.matchesPrefixes(input)) return pinyin;
        return input;
    }
}
