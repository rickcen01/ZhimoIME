package dev.zhimo.ime;

import android.content.*;
import android.net.Uri;
import android.os.Build;
import android.os.PersistableBundle;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Capture only what Android has actually put on the shared clipboard. Never launch clipboard intents. */
final class SystemClipImport {
    private final ClipboardManager manager;
    private final Prefs prefs;
    SystemClipImport(Context context) {
        manager = context.getSystemService(ClipboardManager.class);
        prefs = new Prefs(context);
    }
    void listen(ClipboardManager.OnPrimaryClipChangedListener l) { manager.addPrimaryClipChangedListener(l); }
    void stop(ClipboardManager.OnPrimaryClipChangedListener l) { manager.removePrimaryClipChangedListener(l); }
    ClipDescription description() { return manager.getPrimaryClipDescription(); }
    static final class Part {
        final String text, html;
        final Uri uri;
        final boolean inspectInline;
        Part(String text, Uri uri) { this(text, uri, null, false); }
        private Part(String text, Uri uri, String html, boolean inspectInline) {
            this.text = text; this.uri = uri; this.html = html;
            this.inspectInline = inspectInline;
        }
        @Override public boolean equals(Object other) {
            if (!(other instanceof Part)) return false;
            Part p = (Part) other;
            return Objects.equals(text, p.text) && Objects.equals(uri, p.uri) && Objects.equals(html, p.html)
                    && inspectInline == p.inspectInline;
        }
        @Override public int hashCode() { return Objects.hash(text, uri, html, inspectInline); }
    }
    static final class Snapshot {
        final List<Part> parts; final long timestamp; final boolean sensitive;
        Snapshot(List<Part> parts, long timestamp, boolean sensitive) {
            this.parts = parts; this.timestamp = timestamp; this.sensitive = sensitive;
        }
        Snapshot forStorage(boolean protectedField) {
            // Keep the source flags intact for clearIfCurrent's identity check.
            return protectedField && !sensitive ? new Snapshot(parts, timestamp, true) : this;
        }
        // Used on the serial writer. Keep a receipt for duplicate callbacks without retaining the clipboard body.
        byte[] fingerprint() {
            try {
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                for (Part part : parts) {
                    digest.update((byte) (part.uri == null ? 0 : 1));
                    digest.update((byte) (part.inspectInline ? 1 : 0));
                    field(digest, part.uri == null ? part.text : part.uri.toString());
                    field(digest, part.html);
                }
                return digest.digest();
            } catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
        }
        private static void field(MessageDigest digest, String value) {
            byte[] bytes = value == null ? null : value.getBytes(StandardCharsets.UTF_8);
            int length = bytes == null ? -1 : bytes.length;
            for (int shift = 24; shift >= 0; shift -= 8) digest.update((byte) (length >>> shift));
            if (bytes != null) { digest.update(bytes); Arrays.fill(bytes, (byte) 0); }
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
        Snapshot clip = snapshot(description());
        if (clip.parts.isEmpty()) throw new PrivateClipboard.Problem("系统剪贴板为空");
        return clip;
    }
    Snapshot snapshot(ClipDescription description) throws PrivateClipboard.Problem {
        marked(description);
        ClipData clip = manager.getPrimaryClip();
        if (clip == null) throw new PrivateClipboard.Problem("系统剪贴板为空");
        boolean secret = marked(clip.getDescription()); List<Part> parts = new ArrayList<>();
        for (int i = 0; i < clip.getItemCount(); i++) {
            ClipData.Item item = clip.getItemAt(i);
            // Android 8 represents a cleared clipboard as one empty text item.
            if (clip.getItemCount() == 1 && item.getText() != null && item.getText().length() == 0
                    && item.getHtmlText() == null && item.getUri() == null && item.getIntent() == null) break;
            append(item, parts);
        }
        return new Snapshot(parts, clip.getDescription().getTimestamp(), secret);
    }
    static void append(ClipData.Item item, List<Part> parts) throws PrivateClipboard.Problem {
        int start = parts.size();
        Uri direct = item.getUri();
        Intent intent = item.getIntent();
        // Android checks the sender and grants access for Item.uri and Item.intent.data.
        // A URL in HTML, EXTRA_STREAM or a nested intent could name an unrelated older grant.
        Uri delegated = intent == null ? null : intent.getData();
        boolean hasDelegated = delegated != null && "content".equals(delegated.getScheme());
        boolean hasFile = (direct != null && "content".equals(direct.getScheme())) || hasDelegated;
        String words = item.getText() == null ? null : item.getText().toString();
        String html = item.getHtmlText();
        // Prefer the supplied file to a preview embedded in the same item. Keep the caption for pasting.
        if ((words != null && !words.isEmpty()) || (!hasFile && html != null && !html.isEmpty())) {
            parts.add(new Part(words, null, hasFile ? null : html, !hasFile));
        }
        if (direct != null) {
            if ("content".equals(direct.getScheme())) parts.add(new Part(null, direct));
            else if (!hasFile && "data".equalsIgnoreCase(direct.getScheme())) {
                if (!direct.toString().equals(words)) parts.add(new Part(direct.toString(), null, null, true));
            } else if (parts.size() == start && !hasFile) parts.add(new Part(direct.toString(), null));
        }
        if (hasDelegated && !delegated.equals(direct)) parts.add(new Part(null, delegated));
        if (parts.size() == start && item.getIntent() != null) {
            parts.add(new Part(item.getIntent().toUri(Intent.URI_INTENT_SCHEME), null));
        }
        if (parts.size() == start) throw new PrivateClipboard.Problem("此项没有可保存的内容");
    }
    void clearIfCurrent(Snapshot saved) throws PrivateClipboard.Problem {
        clearIfCurrent(saved, () -> true);
    }
    void clearIfCurrent(Snapshot saved, BooleanSupplier permitted) throws PrivateClipboard.Problem {
        ClipDescription current = manager.getPrimaryClipDescription();
        if (saved.timestamp <= 0 || current == null || current.getTimestamp() != saved.timestamp) return;
        Snapshot latest = snapshot(current);
        if (latest.timestamp != saved.timestamp || latest.sensitive != saved.sensitive
                || !latest.parts.equals(saved.parts) || !permitted.getAsBoolean()) return;
        // Permission and lock checks can involve other services. Recheck the version immediately before clearing.
        ClipDescription beforeClear = description();
        if (beforeClear == null || beforeClear.getTimestamp() != saved.timestamp) return;
        if (Build.VERSION.SDK_INT >= 28) manager.clearPrimaryClip();
        else manager.setPrimaryClip(ClipData.newPlainText("", ""));
    }
}
