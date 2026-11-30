package dev.zhimo.ime.core;

/** Pure policy using Android's stable InputType/EditorInfo numeric constants. */
public final class PrivacyPolicy {
    private PrivacyPolicy() {}
    public static boolean sensitive(int inputType, int imeOptions) {
        if ((imeOptions & 0x01000000) != 0) return true; // NO_PERSONALIZED_LEARNING
        int cls = inputType & 0xf;
        int variation = inputType & 0xff0;
        if (cls == 0 || cls == 2 || cls == 3 || cls == 4) return true; // null/numeric/phone/date
        return cls == 1 && (variation == 0x80 || variation == 0x90 || variation == 0xe0
                || variation == 0x10 || variation == 0x20 || variation == 0xd0);
    }
    public static boolean ascii(int inputType, int imeOptions) {
        if ((imeOptions & 0x80000000) != 0) return true;
        int cls = inputType & 0xf, variation = inputType & 0xff0;
        return cls == 1 && (variation == 0x80 || variation == 0x90 || variation == 0xe0
                || variation == 0x10 || variation == 0x20 || variation == 0xd0);
    }
    public static boolean canLearn(boolean enabled, boolean incognito, int type, int options) {
        return enabled && !incognito && !sensitive(type, options);
    }
    public static boolean learnable(String code, String text) {
        if (code == null || !code.matches("[a-z2-9']{1,80}") || text == null) return false;
        int length = text.codePointCount(0, text.length());
        // Only short, accepted Han words/phrases. No digits, addresses, email, URLs or raw typing.
        return length >= 1 && length <= 16 && text.codePoints().allMatch(
                cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN);
    }
}
