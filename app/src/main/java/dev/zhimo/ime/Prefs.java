package dev.zhimo.ime;

import android.content.Context;
import android.content.SharedPreferences;

final class Prefs {
    final SharedPreferences data, touch;
    Prefs(Context context) {
        touch = context.getSharedPreferences("touch-calibration-v1", Context.MODE_PRIVATE);
        data = context.getSharedPreferences("preferences", Context.MODE_PRIVATE);
        synchronized (data) {
            if (!data.getBoolean("longVibrationDefaultsApplied", false)) {
                data.edit().putBoolean("longVibrationDefaultsApplied", true).putBoolean("keySound", false).apply();
            }
        }
    }
    boolean englishCandidates() { return data.getBoolean("englishCandidates", true); }
    boolean adaptiveTouch() { return data.getBoolean("adaptiveTouch", true); }
    boolean adaptiveSize() { return data.getBoolean("adaptiveSize", true); }
    int touchRevision() { return data.getInt("touchRevision", 0); }
    void resetTouch() {
        touch.edit().clear().apply();
        data.edit().putInt("touchRevision", touchRevision() + 1).apply();
    }
    boolean learning() { return data.getBoolean("learning", true); }
    boolean incognito() { return data.getBoolean("incognito", false); }
    boolean t9() { return data.getBoolean("t9", false); }
    boolean haptic() { return data.getBoolean("haptic", true); }
    boolean sound() { return data.getBoolean("keySound", false); }
    boolean systemKeySound() { return data.getBoolean("systemKeySound", false); }
    // Reuse the old Standard selection so existing keyboards get the calibrated tap on upgrade.
    static final int LIGHT_TAP = 1;
    static final int FIRM_FEEDBACK = 3;
    static final int PULSE_FEEDBACK = 4;
    static final int LONG_FEEDBACK = 5;
    static final int DEFAULT_VIBRATION_MS = 60;
    int feedbackStyle() {
        int selected = data.getInt("feedbackStyle", LIGHT_TAP);
        // Alpha32 set Long automatically. Only its settings picker also saved a duration.
        if (selected == LONG_FEEDBACK && !data.contains("vibrationMillis")) return LIGHT_TAP;
        return selected >= 0 && selected <= LONG_FEEDBACK ? selected : LIGHT_TAP;
    }
    int vibrationMillis() {
        int ms = data.getInt("vibrationMillis", DEFAULT_VIBRATION_MS);
        return ms >= 40 && ms <= 100 && ms % 20 == 0 ? ms : DEFAULT_VIBRATION_MS;
    }
    int soundVolume() { return Math.max(0, Math.min(100, data.getInt("soundVolume", 35))); }
    boolean autoClip() { return data.getBoolean("autoClip", true); }
    boolean autoStickerCapture() { return data.getBoolean("autoStickerCapture", false); }
    void autoStickerCapture(boolean value) { put("autoStickerCapture", value); }
    boolean clearSystemClip() { return data.getBoolean("clearSystemClip", true); }
    boolean sensitiveClips() { return data.getBoolean("sensitiveClips", true); }
    boolean preview() { return data.getBoolean("pressPreview", true); }
    boolean wideKeycaps() { return data.getBoolean("wideKeycaps", true); }
    boolean flick() { return data.getBoolean("flickAlternate", true); }
    int holdMillis() { return data.getInt("holdMillis", android.view.ViewConfiguration.getLongPressTimeout()); }
    boolean correction() { return data.getBoolean("correction", true); }
    boolean predictions() { return data.getBoolean("predictions", true); }
    boolean hotwords() { return data.getBoolean("hotwords", true); }
    boolean communityWords() { return data.getBoolean("communityWords", true); }
    boolean largeWords() { return data.getBoolean("largeWords", true); }
    boolean english() { return data.getBoolean("english", false); }
    boolean numberRow() { return data.getBoolean("numberRow", false); }
    int bottomSpace() { return Math.max(0, Math.min(24, data.getInt("bottomSpace", 6))); }
    void bottomSpace(int value) { data.edit().putInt("bottomSpace", Math.max(0, Math.min(24, value))).apply(); }
    String hand() { return data.getString("hand", "full"); }
    void hand(String value) { data.edit().putString("hand", value).apply(); }
    int height() { return Math.max(40, Math.min(64, data.getInt(profile().setting("height"), profile().height))); }
    void height(int value) { data.edit().putInt(profile().setting("height"), Math.max(40, Math.min(64, value))).apply(); }
    void put(String key, boolean value) {
        SharedPreferences.Editor edit = data.edit().putBoolean(key, value);
        // In settings the IME service may not be alive to observe both transitions.
        if ("autoClip".equals(key) || "incognito".equals(key) || "sensitiveClips".equals(key))
            ClipboardSession.forget(edit);
        edit.apply();
    }
    KeyboardProfile profile() { return KeyboardProfile.from(data.getString("profile", "zhimo")); }
    int keySize() { return Math.max(18, Math.min(26, data.getInt(profile().setting("keySize"), profile().keySize))); }
    boolean candidateToolsLeft() {
        KeyboardProfile current = profile();
        return data.getBoolean(current.setting("candidateToolsLeft"), false);
    }
    int candidateSize() { return Math.max(16, Math.min(24, data.getInt(profile().setting("candidateSize"), profile().candidateSize))); }
    String font() { return data.getString(profile().setting("font"), profile().font); }
    void font(String value) { data.edit().putString(profile().setting("font"), value).apply(); }
    void textSize(boolean candidate, int value) {
        data.edit().putInt(profile().setting(candidate ? "candidateSize" : "keySize"), value).apply();
    }
    void applyProfile(KeyboardProfile profile) { data.edit().putString("profile", profile.id).apply(); }
}
