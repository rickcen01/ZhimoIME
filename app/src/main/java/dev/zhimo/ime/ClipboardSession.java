package dev.zhimo.ime;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

/**
 * A lower time bound for a recent copy missed during an IME restart.
 * Never persist clipboard contents, hashes, package names or URIs here.
 */
final class ClipboardSession {
    static final long RECENT_MS = 120_000;
    private static final String START = "clipSession.after", BOOT = "clipSession.boot";
    private final SharedPreferences data;
    private final int boot;

    ClipboardSession(Context context, SharedPreferences data) {
        this.data = data;
        int count;
        try { count = Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1); }
        catch (RuntimeException unavailable) { count = -1; }
        boot = count;
    }

    static SharedPreferences.Editor forget(SharedPreferences.Editor edit) {
        return edit.remove(START).remove(BOOT);
    }

    void stop() {
        if (data.contains(START)) forget(data.edit()).apply();
    }

    long begin(long now, boolean resume) {
        long after = now;
        long previous = data.getLong(START, 0);
        if (resume && boot >= 0 && data.getInt(BOOT, -1) == boot && previous > 0 && previous <= now)
            after = Math.max(previous, now - RECENT_MS);
        if (boot >= 0) data.edit().putLong(START, after).putInt(BOOT, boot).apply();
        else stop();
        return after;
    }

    // A copy retained by the system must not resurrect a deleted private entry.
    void saved(long timestamp) {
        long previous = data.getLong(START, 0);
        if (previous > 0 && timestamp > previous)
            data.edit().putLong(START, timestamp).apply();
    }
}
