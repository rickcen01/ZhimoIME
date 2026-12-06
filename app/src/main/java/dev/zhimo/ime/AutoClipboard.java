package dev.zhimo.ime;

import android.app.KeyguardManager;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.os.Handler;
import android.os.PowerManager;
import android.os.UserManager;
import android.provider.Settings;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A notification and a foreground recheck share the same serial save and clear-after-commit path. */
final class AutoClipboard implements ClipboardManager.OnPrimaryClipChangedListener {
    private static final int[] RETRY_MS = {120, 400, 1000};
    // Settings and the IME share a process. Only a fixed status label survives between screens.
    private static volatile String lastCopyStatus = "";
    static String lastCopyStatus() { return lastCopyStatus; }
    private final Context context;
    private final Prefs prefs;
    private final SystemClipImport system;
    private final PrivateClipboard store;
    private final Handler main;
    private final Executor writer;
    private final ExecutorService stickerWriter = Executors.newSingleThreadExecutor();
    private final Runnable refresh;
    private boolean enabled, listening;
    private volatile boolean waitingForUnlock;
    private volatile boolean protectedField;
    private volatile long generation, stickerGeneration;
    private long collectAfterMillis = System.currentTimeMillis();
    private long captureAfterMillis = collectAfterMillis;
    private long protectedSince = Long.MAX_VALUE, protectedUntil, earlierProtectedUntil;
    private int retryIndex;
    private final Runnable retry = () -> readCurrent(false);
    private SystemClipImport.Snapshot pending;
    // Only the serial writer accesses the receipt. Never retain plaintext after a save.
    private long savedAt = -1;
    private byte[] savedFingerprint;
    private boolean savedSensitive;

    AutoClipboard(Context context, Prefs prefs, PrivateClipboard store, Handler main, Executor writer, Runnable refresh) {
        this.context = context; this.prefs = prefs; this.store = store; this.main = main;
        this.writer = writer; this.refresh = refresh; system = new SystemClipImport(context);
        waitingForUnlock = !unlocked();
    }
    void configure(boolean sensitive) {
        if (!protectedField && sensitive) {
            lastCopyStatus = "";
            earlierProtectedUntil = protectedUntil;
            protectedSince = System.currentTimeMillis();
        } else if (protectedField && !sensitive) {
            protectedUntil = collectAfterMillis = System.currentTimeMillis();
        }
        protectedField = sensitive;
        boolean enable = prefs.autoClip() && !prefs.incognito() && (!protectedField || prefs.sensitiveClips());
        if (enable != enabled) { enabled = enable; invalidate(); }
        if (enabled && !listening) {
            try { system.listen(this); listening = true; } catch (RuntimeException unavailable) { scheduleRetry(); }
        } else if (!enabled && listening) {
            try { system.stop(this); } catch (RuntimeException unavailable) { }
            listening = false;
        }
    }
    void invalidate() {
        lastCopyStatus = "";
        generation++;
        captureAfterMillis = collectAfterMillis = System.currentTimeMillis();
        pending = null;
        main.removeCallbacks(retry);
    }
    void screenOff() { waitingForUnlock = true; invalidate(); }
    void resumeIfUnlocked() {
        if (waitingForUnlock && unlocked()) {
            invalidate();
            waitingForUnlock = false;
        }
    }
    void invalidateStickerCapture() {
        lastCopyStatus = "";
        stickerGeneration++;
        collectAfterMillis = System.currentTimeMillis();
    }
    boolean stickerCandidate(SystemClipImport.Snapshot clip) {
        // A listener notification can arrive after unlocking, opting in or leaving a password editor.
        return prefs.autoStickerCapture() && !protectedField && !clip.sensitive
                && clip.timestamp > collectAfterMillis && clip.timestamp <= System.currentTimeMillis();
    }
    void close() {
        enabled = false;
        invalidate();
        stickerWriter.shutdownNow();
        if (listening) {
            try { system.stop(this); } catch (RuntimeException unavailable) { }
            listening = false;
        }
    }
    private boolean unlocked() {
        KeyguardManager lock = context.getSystemService(KeyguardManager.class);
        PowerManager power = context.getSystemService(PowerManager.class);
        UserManager users = context.getSystemService(UserManager.class);
        return lock != null && !lock.isKeyguardLocked() && power != null && power.isInteractive()
                && users != null && users.isUserUnlocked();
    }
    private boolean allowed(long ticket) {
        if (ticket != generation || waitingForUnlock || !prefs.autoClip() || prefs.incognito()) return false;
        String selected = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        return new ComponentName(context, ZhimoService.class).equals(selected == null ? null : ComponentName.unflattenFromString(selected))
                && unlocked();
    }
    void reconcile() { startRead(false); }
    @Override public void onPrimaryClipChanged() { startRead(true); }
    private void startRead(boolean notification) {
        main.removeCallbacks(retry);
        retryIndex = 0;
        readCurrent(notification);
    }
    private void scheduleRetry() {
        if (enabled && retryIndex < RETRY_MS.length) {
            main.removeCallbacks(retry);
            main.postDelayed(retry, RETRY_MS[retryIndex++]);
        }
    }
    private boolean eligible(long timestamp, boolean notification) {
        return timestamp == 0 ? notification : timestamp > captureAfterMillis && timestamp <= System.currentTimeMillis();
    }
    private void readCurrent(boolean notification) {
        long ticket = generation;
        if (!enabled || waitingForUnlock) return;
        if (!allowed(ticket)) { scheduleRetry(); return; }
        if (!listening) configure(protectedField);
        final SystemClipImport.Snapshot clip;
        try {
            ClipDescription description = system.description();
            if (description == null) { scheduleRetry(); return; }
            long stamp = description.getTimestamp();
            if (!eligible(stamp, notification)) return;
            clip = system.snapshot(description);
            if (!eligible(clip.timestamp, notification)) return;
        } catch (PrivateClipboard.Problem | RuntimeException unavailable) { scheduleRetry(); return; }
        boolean clear = prefs.clearSystemClip();
        // Classify a missed notification by its copy time, including after the password field lost focus.
        // If it predates several protected editors, keep its preview masked conservatively.
        boolean fromProtected = clip.timestamp == 0 ? protectedField : clip.timestamp <= earlierProtectedUntil
                || (clip.timestamp >= protectedSince && (protectedField || clip.timestamp <= protectedUntil));
        boolean secret = fromProtected || clip.sensitive;
        SystemClipImport.Snapshot saved = new SystemClipImport.Snapshot(clip.parts, clip.timestamp, secret);
        if (pending != null && pending.timestamp == saved.timestamp && pending.sensitive == secret && pending.parts.equals(saved.parts)) return;
        pending = saved;
        boolean collect = !secret && stickerCandidate(clip);
        long collection = stickerGeneration;
        writer.execute(() -> {
            try {
                if (!allowed(ticket)) return;
                byte[] signature = saved.fingerprint();
                if (saved.timestamp > 0 && saved.timestamp == savedAt && (savedSensitive || !clip.sensitive)
                        && Arrays.equals(signature, savedFingerprint)) return;
                PrivateClipboard.Saved result = store.capture(saved, () -> allowed(ticket) && (!saved.sensitive || prefs.sensitiveClips()));
                if (result.complete) {
                    savedFingerprint = signature;
                    savedSensitive = secret;
                    savedAt = saved.timestamp;
                }
                main.post(() -> {
                    if (!result.complete && pending == saved && allowed(ticket)) scheduleRetry();
                    if (result.complete && clear && prefs.clearSystemClip() && allowed(ticket)) {
                        try { system.clearIfCurrent(clip); }
                        catch (PrivateClipboard.Problem | RuntimeException changed) { /* The foreground copy wins. */ }
                    }
                    if (collect && stickerAllowed(ticket, collection)) {
                        if (!result.complete) lastCopyStatus = "上一次普通复制有附件暂不可读，已保留系统副本。";
                        else if (result.attachments.isEmpty()) lastCopyStatus = "上一次普通复制没有可收录的图片附件。";
                        else lastCopyStatus = "上一次普通复制已收到可读取的文件。";
                        if (!result.attachments.isEmpty()) stickerWriter.execute(() -> collectStickers(result.attachments, ticket, collection));
                    }
                    refresh.run();
                });
            } catch (PrivateClipboard.Problem | RuntimeException unavailable) {
                main.post(() -> { if (pending == saved && allowed(ticket)) scheduleRetry(); });
            } finally {
                main.post(() -> { if (pending == saved) pending = null; });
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
