package dev.zhimo.ime;

import android.content.*;
import android.net.Uri;
import android.os.Build;
import android.os.PersistableBundle;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/** Capture only what Android has actually put on the shared clipboard. Never launch clipboard intents. */
final class SystemClipImport {
    private final ClipboardManager manager;
    private final Prefs prefs;
    SystemClipImport(Context context) { manager = context.getSystemService(ClipboardManager.class); prefs = new Prefs(context); }
    void listen(ClipboardManager.OnPrimaryClipChangedListener l) { manager.addPrimaryClipChangedListener(l); }
    void stop(ClipboardManager.OnPrimaryClipChangedListener l) { manager.removePrimaryClipChangedListener(l); }
    ClipDescription description() { return manager.getPrimaryClipDescription(); }
    static final class Part {
        final String text; final Uri uri;
        Part(String text, Uri uri) { this.text = text; this.uri = uri; }
        @Override public boolean equals(Object other) {
            if (!(other instanceof Part)) return false;
            Part p = (Part) other; return Objects.equals(text, p.text) && Objects.equals(uri, p.uri);
        }
        @Override public int hashCode() { return Objects.hash(text, uri); }
    }
    static final class Snapshot {
        final List<Part> parts; final long timestamp; final boolean sensitive;
        Snapshot(List<Part> parts, long timestamp, boolean sensitive) {
            this.parts = parts; this.timestamp = timestamp; this.sensitive = sensitive;
        }
        // Used on the serial writer. Keep a receipt for duplicate callbacks without retaining the clipboard body.
        byte[] fingerprint() {
            try {
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                for (Part part : parts) {
                    digest.update((byte) (part.uri == null ? 0 : 1));
                    byte[] bytes = (part.uri == null ? part.text : part.uri.toString()).getBytes(StandardCharsets.UTF_8);
                    for (int shift = 24; shift >= 0; shift -= 8) digest.update((byte) (bytes.length >>> shift));
                    digest.update(bytes);
                    Arrays.fill(bytes, (byte) 0);
                }
                return digest.digest();
            } catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
        }
    }
    private boolean marked(ClipDescription d) throws PrivateClipboard.Problem {
        if (d == null) throw new PrivateClipboard.Problem("系统剪贴板为空或暂不可读取");
        PersistableBundle flags = d.getExtras();
        boolean sensitive = flags != null && flags.getBoolean("android.content.extra.IS_SENSITIVE", false);
        if (sensitive && !prefs.sensitiveClips()) throw new PrivateClipboard.Problem("已按设置跳过敏感内容");
        return sensitive;
    }
    Snapshot snapshot() throws PrivateClipboard.Problem {
        return snapshot(description());
    }
    Snapshot snapshot(ClipDescription description) throws PrivateClipboard.Problem {
        marked(description);
        ClipData clip = manager.getPrimaryClip();
        if (clip == null) throw new PrivateClipboard.Problem("系统剪贴板为空");
        boolean secret = marked(clip.getDescription()); List<Part> parts = new ArrayList<>();
        for (int i = 0; i < clip.getItemCount(); i++) {
            ClipData.Item item = clip.getItemAt(i); int start = parts.size();
            if (item.getText() != null && item.getText().length() > 0) parts.add(new Part(item.getText().toString(), null));
            Uri uri = item.getUri();
            if (uri != null) {
                if ("content".equals(uri.getScheme())) parts.add(new Part(null, uri));
                else if (parts.size() == start) parts.add(new Part(uri.toString(), null));
            }
            if (item.getIntent() != null && parts.size() == start) parts.add(new Part(item.getIntent().toUri(Intent.URI_INTENT_SCHEME), null));
            if (parts.size() == start) throw new PrivateClipboard.Problem("此项没有可保存的内容");
        }
        if (parts.isEmpty()) throw new PrivateClipboard.Problem("系统剪贴板为空");
        return new Snapshot(parts, clip.getDescription().getTimestamp(), secret);
    }
    void clearIfCurrent(Snapshot saved) throws PrivateClipboard.Problem {
        ClipDescription current = manager.getPrimaryClipDescription();
        if (saved.timestamp <= 0 || current == null || current.getTimestamp() != saved.timestamp) return;
        Snapshot latest = snapshot();
        if (latest.timestamp != saved.timestamp || latest.sensitive != saved.sensitive || !latest.parts.equals(saved.parts)) return;
        if (Build.VERSION.SDK_INT >= 28) manager.clearPrimaryClip();
        else manager.setPrimaryClip(ClipData.newPlainText("", ""));
    }
}
