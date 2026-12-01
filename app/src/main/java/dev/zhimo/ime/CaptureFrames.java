package dev.zhimo.ime;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Single-use, process-local handoff. No pixels are marshalled into intents or saved state. */
final class CaptureFrames {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final long TTL_MS = 180_000;
    private static CaptureFrames pending;
    private final String id = UUID.randomUUID().toString();
    private final long expiresAt = SystemClock.elapsedRealtime() + TTL_MS;
    private final Runnable expiry = () -> discard(id);
    final ArrayList<Bitmap> frames;
    final int frameDelayMs;
    final String mode;

    private CaptureFrames(List<Bitmap> input, int delay, String mode) {
        frames = new ArrayList<>(input);
        frameDelayMs = delay;
        this.mode = mode;
    }

    static synchronized String put(List<Bitmap> input, int delay, String mode) {
        boolean animated = "animation".equals(mode);
        if ((!animated && !"image".equals(mode) && !"text".equals(mode)) || input == null
                || input.size() < (animated ? 2 : 1) || input.size() > (animated ? 16 : 1)
                || (animated && (delay < 20 || delay > 1000))) throw new IllegalArgumentException("无效的采集内容");
        Bitmap first = input.get(0);
        if (first == null || first.isRecycled()) throw new IllegalArgumentException("帧不可用");
        long pixels = (long) first.getWidth() * first.getHeight();
        if (pixels > 5_000_000 || pixels * input.size() > 12_000_000) throw new IllegalArgumentException("画面过大");
        for (Bitmap frame : input) {
            if (frame == null || frame.isRecycled() || frame.getConfig() != Bitmap.Config.ARGB_8888
                    || frame.getWidth() != first.getWidth() || frame.getHeight() != first.getHeight()) {
                throw new IllegalArgumentException("画面格式已改变");
            }
        }
        if (pending != null) discard(pending.id);
        pending = new CaptureFrames(input, delay, mode);
        MAIN.postDelayed(pending.expiry, TTL_MS);
        return pending.id;
    }

    static synchronized String pendingToken() {
        if (pending != null && SystemClock.elapsedRealtime() >= pending.expiresAt) discard(pending.id);
        return pending == null ? null : pending.id;
    }

    static synchronized CaptureFrames take(String id) {
        if (id == null || !id.equals(pendingToken())) return null;
        CaptureFrames result = pending;
        pending = null;
        MAIN.removeCallbacks(result.expiry);
        return result;
    }

    static synchronized void discard(String id) {
        if (pending == null || !pending.id.equals(id)) return;
        MAIN.removeCallbacks(pending.expiry);
        pending.recycle();
        pending = null;
    }

    void recycle() {
        for (Bitmap frame : frames) if (!frame.isRecycled()) frame.recycle();
        frames.clear();
    }
}
