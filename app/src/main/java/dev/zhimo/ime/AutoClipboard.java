package dev.zhimo.ime;

import android.app.KeyguardManager;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.os.Handler;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.UserManager;
import android.provider.Settings;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Capture Android's current copy on notification and reconcile missed events while collection is permitted. */
final class AutoClipboard implements ClipboardManager.OnPrimaryClipChangedListener {
    private static final int[] RETRY_MS = {45, 140, 400, 1000};
    private static final int WATCH_MS = 1250, UNREADABLE_BACKOFF_MS = 30_000;
    // Settings and the IME share a process. Only a fixed status label survives between screens.
    private static volatile String lastCopyStatus = "";
    static String lastCopyStatus() { return lastCopyStatus; }
    private final Context context;
    private final Prefs prefs;
    private final SystemClipImport system;
    private final PrivateClipboard store;
    private final ClipboardSession session;
    private final Handler main;
    private final Executor writer;
    private final ExecutorService stickerWriter = Executors.newSingleThreadExecutor();
    private final Runnable refresh;
    private boolean initialized, enabled, listening;
    private volatile boolean waitingForUnlock;
    private volatile boolean protectedField;
    private volatile long generation, stickerGeneration;
    private long collectAfterMillis = System.currentTimeMillis();
    private long captureAfterMillis = collectAfterMillis;
    private long resumedAt;
    private long protectedSince = Long.MAX_VALUE, protectedUntil, earlierProtectedUntil;
    private int retryIndex;
    private boolean retryNotification, watchArmed;
    private final Runnable retry = () -> {
        boolean notification = retryNotification;
        retryNotification = false;
        readCurrent(notification, false);
    };
    private final Runnable watch = this::checkForMissedCopy;
    private final Runnable settle = () -> readCurrent(false, true);
    // Main thread. A settled timestamp avoids repeatedly fetching unchanged clipboard contents.
    private long inspectedStamp = -1, revisitAt;
    private SystemClipImport.Snapshot pending;
    // Only the serial writer accesses the receipt. Never retain plaintext after a save.
    private long savedAt = -1, savedGeneration = -1;
    private byte[] savedFingerprint;
    private boolean savedSensitive, clearRequested;
    private int clearBackoffMillis;

    AutoClipboard(Context context, Prefs prefs, PrivateClipboard store, Handler main, Executor writer, Runnable refresh) {
        this.context = context; this.prefs = prefs; this.store = store; this.main = main;
        this.writer = writer; this.refresh = refresh; system = new SystemClipImport(context);
        session = new ClipboardSession(context, prefs.data);
        waitingForUnlock = !unlocked();
    }
    void configure(boolean sensitive) {
        boolean changedField = protectedField != sensitive;
        if (!protectedField && sensitive) {
            lastCopyStatus = "";
            earlierProtectedUntil = protectedUntil;
            protectedSince = System.currentTimeMillis();
        } else if (protectedField && !sensitive) {
            protectedUntil = collectAfterMillis = System.currentTimeMillis();
        }
        protectedField = sensitive;
        boolean enable = prefs.autoClip() && !prefs.incognito() && (!protectedField || prefs.sensitiveClips());
        if (!initialized) {
            initialized = true;
            enabled = enable;
            if (canResume()) {
                resumedAt = System.currentTimeMillis();
                captureAfterMillis = session.begin(resumedAt, true);
            } else session.stop();
        } else if (enable != enabled) {
            enabled = enable; invalidate();
        } else if (changedField) {
            // Never carry a password editor across a process lifetime. Live
            // notifications still use the original protected-field time ranges.
            if (canResume()) session.begin(System.currentTimeMillis(), false);
            else session.stop();
        }
        if (enabled && !listening) {
            attachListener();
            reconcile();
        } else if (!enabled && listening) {
            try { system.stop(this); } catch (RuntimeException unavailable) { }
            listening = false;
        }
        armWatch();
    }
    private void attachListener() {
        try { system.listen(this); listening = true; } catch (RuntimeException unavailable) { /* The next probe retries. */ }
    }
    private boolean canResume() {
        return enabled && !waitingForUnlock && !protectedField && prefs.autoClip()
                && !prefs.incognito() && selected() && unlocked();
    }
    void invalidate() {
        resetReads();
        if (canResume()) session.begin(captureAfterMillis, false);
        else session.stop();
    }
    private void resetReads() {
        lastCopyStatus = "";
        generation++;
        captureAfterMillis = collectAfterMillis = System.currentTimeMillis();
        resumedAt = 0;
        pending = null;
        inspectedStamp = -1;
        main.removeCallbacks(retry);
        retryNotification = false; retryIndex = 0;
        main.removeCallbacks(settle);
        main.removeCallbacks(watch);
        watchArmed = false;
    }
    void inputMethodChanged() { invalidate(); reconcile(); }
    void screenOff() { waitingForUnlock = true; invalidate(); }
    void resumeIfUnlocked() {
        if (waitingForUnlock && unlocked()) {
            waitingForUnlock = false;
            invalidate();
            reconcile();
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
        if (!canResume()) session.stop();
        enabled = false;
        resetReads();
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
        return selected() && unlocked();
    }
    private boolean selected() {
        String selected = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        return new ComponentName(context, ZhimoService.class).equals(selected == null ? null : ComponentName.unflattenFromString(selected));
    }
    private void armWatch() {
        if (!watchArmed && enabled && !waitingForUnlock && selected()) {
            watchArmed = true;
            main.postDelayed(watch, WATCH_MS);
        }
    }
    private void checkForMissedCopy() {
        watchArmed = false;
        readCurrent(false, true);
        armWatch();
    }
    void reconcile() { startRead(false); armWatch(); }
    @Override public void onPrimaryClipChanged() { startRead(true); }
    private void startRead(boolean notification) {
        // Focus changes often follow a copy. A focus read must not cancel the
        // notification's retries, especially on devices reporting timestamp 0.
        if (notification || !retryNotification) {
            main.removeCallbacks(retry);
            retryIndex = 0;
            retryNotification = false;
        }
        readCurrent(notification, false);
        // Some ROMs expose the previous description during a focus transition.
        // Probe once after it settles, without fetching an unchanged clip again.
        main.removeCallbacks(settle);
        if (enabled && !waitingForUnlock) main.postDelayed(settle, 180);
    }
    private void scheduleRetry(boolean notification) {
        if (!notification && retryNotification) return;
        if (enabled && retryIndex < RETRY_MS.length) {
            main.removeCallbacks(retry);
            retryNotification = notification;
            main.postDelayed(retry, RETRY_MS[retryIndex++]);
        } else retryNotification = false;
    }
    private boolean eligible(long timestamp, boolean notification) {
        if (timestamp == 0) return notification;
        long now = System.currentTimeMillis();
        return timestamp > captureAfterMillis && timestamp <= now
                && (timestamp > resumedAt || now - timestamp < ClipboardSession.RECENT_MS);
    }
    private void readCurrent(boolean notification, boolean probe) {
        long ticket = generation;
        if (!enabled || waitingForUnlock || !prefs.autoClip() || prefs.incognito() || !selected()) return;
        if (!unlocked()) { screenOff(); return; }
        if (!listening) attachListener();
        final SystemClipImport.Snapshot clip;
        long stamp = -1;
        try {
            ClipDescription description = system.description();
            if (description == null) { if (!probe) scheduleRetry(notification); return; }
            stamp = description.getTimestamp();
            if (!eligible(stamp, notification)) { if (notification) scheduleRetry(notification); return; }
            if (probe && stamp == inspectedStamp && SystemClock.uptimeMillis() < revisitAt) return;
            clip = system.snapshot(description);
            if (!eligible(clip.timestamp, notification)) { if (!probe) scheduleRetry(notification); return; }
            // Only the latest timestamped text may cross the restart boundary.
            // A file grant, sticker import or undated copy requires a live event.
            if (clip.timestamp > 0 && clip.timestamp <= resumedAt) {
                for (SystemClipImport.Part part : clip.parts)
                    if (part.uri != null || part.text == null) { rememberTimestamp(clip.timestamp); return; }
            }
            if (clip.parts.isEmpty()) { rememberTimestamp(clip.timestamp); return; }
        } catch (PrivateClipboard.Problem | RuntimeException unavailable) {
            if (stamp >= 0) {
                inspectedStamp = stamp;
                revisitAt = SystemClock.uptimeMillis() + UNREADABLE_BACKOFF_MS;
            }
            if (!probe) scheduleRetry(notification);
            return;
        }
        boolean clear = prefs.clearSystemClip();
        // Classify a missed notification by its copy time, including after the password field lost focus.
        // If it predates several protected editors, keep its preview masked conservatively.
        boolean fromProtected = clip.timestamp == 0 ? protectedField : clip.timestamp <= earlierProtectedUntil
                || (clip.timestamp >= protectedSince && (protectedField || clip.timestamp <= protectedUntil));
        SystemClipImport.Snapshot saved = clip.forStorage(fromProtected);
        boolean secret = saved.sensitive;
        if (pending != null && pending.timestamp == saved.timestamp && pending.sensitive == secret && pending.parts.equals(saved.parts)) return;
        rememberTimestamp(saved.timestamp);
        pending = saved;
        boolean collect = clip.timestamp > resumedAt && !secret && stickerCandidate(clip);
        long collection = stickerGeneration;
        writer.execute(() -> {
            try {
                if (!allowed(ticket)) {
                    main.post(() -> { if (pending == saved && generation == ticket) revisitAt = 0; });
                    return;
                }
                byte[] signature = saved.fingerprint();
                boolean duplicate = saved.timestamp > 0 && savedGeneration == ticket && saved.timestamp == savedAt
                        && (savedSensitive || !secret) && Arrays.equals(signature, savedFingerprint);
                if (!duplicate) {
                    PrivateClipboard.Saved result = store.capture(saved, () -> allowed(ticket) && (!secret || prefs.sensitiveClips()));
                    main.post(() -> {
                        if (ticket != generation) return;
                        if (result.complete) session.saved(saved.timestamp);
                        if (!result.complete) retryIncomplete(saved, ticket);
                        if (collect && stickerAllowed(ticket, collection)) {
                            if (!result.complete) lastCopyStatus = "上一次普通复制有附件暂不可读，已保留系统副本。";
                            else if (result.attachments.isEmpty()) lastCopyStatus = "上一次普通复制没有可收录的图片附件。";
                            else lastCopyStatus = "上一次普通复制已收到可读取的文件。";
                            if (!result.attachments.isEmpty()) stickerWriter.execute(() -> collectStickers(result.attachments, ticket, collection));
                        }
                        refresh.run();
                    });
                    if (!result.complete) return;
                    savedFingerprint = signature; savedSensitive = secret;
                    savedAt = saved.timestamp; savedGeneration = ticket;
                    clearRequested = clear && saved.timestamp > 0;
                    clearBackoffMillis = 0;
                }
                clearRequested &= prefs.clearSystemClip();
                if (clearRequested && allowed(ticket)) {
                    // Some systems silently ignore a clear. Only retry if its original timestamp is still visible.
                    system.clearIfCurrent(clip, () -> allowed(ticket) && prefs.clearSystemClip());
                    long nextCheck = SystemClock.uptimeMillis() + clearBackoffMillis;
                    clearBackoffMillis = Math.min(UNREADABLE_BACKOFF_MS, Math.max(WATCH_MS, clearBackoffMillis * 2));
                    main.post(() -> { if (pending == saved) revisitAt = nextCheck; });
                }
            } catch (PrivateClipboard.Problem | RuntimeException unavailable) {
                main.post(() -> retryIncomplete(saved, ticket));
            } finally {
                main.post(() -> { if (pending == saved) pending = null; });
            }
        });
    }
    private void rememberTimestamp(long stamp) {
        inspectedStamp = stamp;
        revisitAt = Long.MAX_VALUE;
    }
    private void retryIncomplete(SystemClipImport.Snapshot saved, long ticket) {
        if (pending == saved && allowed(ticket)) {
            revisitAt = SystemClock.uptimeMillis() + UNREADABLE_BACKOFF_MS;
            scheduleRetry(saved.timestamp == 0);
        }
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
