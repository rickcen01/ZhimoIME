package dev.zhimo.ime;

import android.app.KeyguardManager;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.os.Handler;
import android.os.PowerManager;
import android.os.UserManager;
import android.provider.Settings;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Listens only as the selected keyboard. Nothing is read retroactively on enable. */
final class AutoClipboard implements ClipboardManager.OnPrimaryClipChangedListener {
    private final Context context;
    private final Prefs prefs;
    private final SystemClipImport system;
    private final PrivateClipboard store;
    private final Handler main;
    private final Executor writer;
    private final ExecutorService stickerWriter = Executors.newSingleThreadExecutor();
    private final Runnable refresh;
    private boolean listening;
    private volatile boolean protectedField;
    private volatile long generation, stickerGeneration;
    private long collectAfterMillis = System.currentTimeMillis();

    AutoClipboard(Context context, Prefs prefs, PrivateClipboard store, Handler main, Executor writer, Runnable refresh) {
        this.context = context; this.prefs = prefs; this.store = store; this.main = main;
        this.writer = writer; this.refresh = refresh; system = new SystemClipImport(context);
    }
    void configure(boolean sensitive) {
        if (protectedField && !sensitive) collectAfterMillis = System.currentTimeMillis();
        protectedField = sensitive;
        boolean enable = prefs.autoClip() && !prefs.incognito() && (!protectedField || prefs.sensitiveClips());
        if (enable == listening) return;
        if (enable) collectAfterMillis = System.currentTimeMillis();
        generation++;
        try {
            if (enable) system.listen(this); else system.stop(this);
            listening = enable;
        } catch (RuntimeException unavailable) { listening = false; }
    }
    void invalidate() { generation++; }
    void invalidateStickerCapture() {
        stickerGeneration++;
        collectAfterMillis = System.currentTimeMillis();
    }
    boolean stickerCandidate(SystemClipImport.Snapshot clip) {
        // A listener notification can arrive after unlocking, opting in or leaving a password editor.
        return prefs.autoStickerCapture() && !protectedField && !clip.sensitive
                && clip.timestamp > collectAfterMillis && clip.timestamp <= System.currentTimeMillis();
    }
    void close() {
        invalidate();
        stickerWriter.shutdownNow();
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
        if (!listening || !allowed(ticket)) return;
        final SystemClipImport.Snapshot clip;
        try { clip = system.snapshot(); }
        catch (PrivateClipboard.Problem | RuntimeException unavailable) { return; }
        boolean clear = prefs.clearSystemClip(), fieldSecret = protectedField;
        boolean collect = stickerCandidate(clip);
        long collection = stickerGeneration;
        writer.execute(() -> {
            try {
                if (!allowed(ticket)) return;
                SystemClipImport.Snapshot saved = fieldSecret && !clip.sensitive
                        ? new SystemClipImport.Snapshot(clip.parts, clip.timestamp, true) : clip;
                List<UUID> attachments = store.save(saved, () -> allowed(ticket) && (!saved.sensitive || prefs.sensitiveClips()));
                main.post(() -> {
                    if (clear && prefs.clearSystemClip() && listening && allowed(ticket)) {
                        try { system.clearIfCurrent(clip); }
                        catch (PrivateClipboard.Problem | RuntimeException changed) { /* The foreground copy wins. */ }
                    }
                    if (collect && !attachments.isEmpty() && stickerAllowed(ticket, collection)) {
                        stickerWriter.execute(() -> collectStickers(attachments, ticket, collection));
                    }
                    refresh.run();
                });
            } catch (PrivateClipboard.Problem | RuntimeException unavailable) {
                // A full or unavailable vault must leave the system copy available.
            }
        });
    }
    private boolean stickerAllowed(long ticket, long collection) {
        return stickerGeneration == collection && prefs.autoStickerCapture() && !protectedField && allowed(ticket);
    }
    private void collectStickers(List<UUID> attachments, long ticket, long collection) {
        StickerLibrary library = StickerLibrary.get(context);
        for (UUID id : attachments) {
            if (!stickerAllowed(ticket, collection)) return;
            try { library.importCopied(store, id, () -> stickerAllowed(ticket, collection)); }
            catch (Exception unavailable) { /* Unsupported or removed attachments remain a clipboard concern only. */ }
        }
    }
}
