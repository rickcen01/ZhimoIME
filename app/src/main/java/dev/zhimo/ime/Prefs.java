package dev.zhimo.ime;

import android.content.Context;
import android.content.SharedPreferences;

final class Prefs {
    final SharedPreferences data;
    Prefs(Context context) { data = context.getSharedPreferences("preferences", Context.MODE_PRIVATE); }
    boolean learning() { return data.getBoolean("learning", true); }
    boolean incognito() { return data.getBoolean("incognito", false); }
    boolean t9() { return data.getBoolean("t9", false); }
    boolean haptic() { return data.getBoolean("haptic", true); }
    boolean correction() { return data.getBoolean("correction", true); }
    boolean predictions() { return data.getBoolean("predictions", true); }
    boolean hotwords() { return data.getBoolean("hotwords", true); }
    boolean english() { return data.getBoolean("english", false); }
    String hand() { return data.getString("hand", "full"); }
    void hand(String value) { data.edit().putString("hand", value).apply(); }
    int height() { return Math.max(40, Math.min(64, data.getInt("height", 51))); }
    void height(int value) { data.edit().putInt("height", Math.max(40, Math.min(64, value))).apply(); }
    void put(String key, boolean value) { data.edit().putBoolean(key, value).apply(); }
}
