package dev.zhimo.ime;

import android.app.KeyguardManager;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.os.Handler;
import android.os.PowerManager;
import android.os.UserManager;
import android.provider.Settings;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;

/** Listens only as the selected keyboard. Nothing is read retroactively on enable. */
final class AutoClipboard implements ClipboardManager.OnPrimaryClipChangedListener {
    private final Context context;
    private final Prefs prefs;
    private final SystemClipImport system;
    private final PrivateClipboard store;
    private final Handler main;
    private final Executor writer;
    private final Runnable refresh;
    private boolean listening, protectedField;
    private volatile long generation;
    private final AtomicInteger queued = new AtomicInteger();

    AutoClipboard(Context context, Prefs prefs, PrivateClipboard store, Handler main, Executor writer, Runnable refresh) {
        this.context = context; this.prefs = prefs; this.store = store; this.main = main;
        this.writer = writer; this.refresh = refresh; system = new SystemClipImport(context);
    }
    void configure(boolean sensitive) {
        if (protectedField != sensitive) { protectedField = sensitive; generation++; }
        boolean enable = prefs.autoClip() && !prefs.incognito() && !protectedField;
        if (enable == listening) return;
        generation++;
        try {
            if (enable) system.listen(this); else system.stop(this);
            listening = enable;
        } catch (RuntimeException unavailable) { listening = false; }
    }
    void invalidate() { generation++; }
    void close() {
        invalidate();
        if (listening) {
            try { system.stop(this); } catch (RuntimeException unavailable) { }
            listening = false;
        }
    }
    private boolean allowed(long ticket) {
        if (ticket != generation || !prefs.autoClip() || prefs.incognito()) return false;
        String selected = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        KeyguardManager lock = context.getSystemService(KeyguardManager.class);
        PowerManager power = context.getSystemService(PowerManager.class);
        UserManager users = context.getSystemService(UserManager.class);
        return new ComponentName(context, ZhimoService.class).equals(selected == null ? null : ComponentName.unflattenFromString(selected))
                && lock != null && !lock.isKeyguardLocked() && power != null && power.isInteractive()
                && users != null && users.isUserUnlocked();
    }
    @Override public void onPrimaryClipChanged() {
        long ticket = generation;
        if (!listening || protectedField || queued.get() >= 32 || !allowed(ticket)) return;
        final SystemClipImport.Snapshot clip;
        try { clip = system.snapshot(); }
        catch (PrivateClipboard.Problem | RuntimeException unavailable) { return; }
        boolean clear = prefs.clearSystemClip();
        queued.incrementAndGet();
        writer.execute(() -> {
            try {
                if (!allowed(ticket)) return;
                store.save(clip.text, () -> allowed(ticket));
                main.post(() -> {
                    if (clear && prefs.clearSystemClip() && listening && allowed(ticket)) {
                        try { system.clearIfCurrent(clip); }
                        catch (PrivateClipboard.Problem | RuntimeException changed) { /* The foreground copy wins. */ }
                    }
                    refresh.run();
                });
            } catch (PrivateClipboard.Problem | RuntimeException unavailable) {
                // A full or unavailable vault must leave the system copy available.
            } finally { queued.decrementAndGet(); }
        });
    }
}
