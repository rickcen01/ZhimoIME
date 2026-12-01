package dev.zhimo.ime;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;
import android.os.PersistableBundle;

/** Android's shared clip. Only bounded literal text can enter the private store. */
final class SystemClipImport {
    private final ClipboardManager manager;
    SystemClipImport(Context context) { manager = context.getSystemService(ClipboardManager.class); }
    void listen(ClipboardManager.OnPrimaryClipChangedListener listener) { manager.addPrimaryClipChangedListener(listener); }
    void stop(ClipboardManager.OnPrimaryClipChangedListener listener) { manager.removePrimaryClipChangedListener(listener); }

    static final class Snapshot {
        final String text;
        final long timestamp;
        Snapshot(String text, long timestamp) { this.text = text; this.timestamp = timestamp; }
    }
    private static void eligible(ClipDescription description) throws PrivateClipboard.Problem {
        if (description == null) throw new PrivateClipboard.Problem("系统剪贴板为空或暂不可读取");
        PersistableBundle flags = description.getExtras();
        if (flags != null && flags.getBoolean("android.content.extra.IS_SENSITIVE", false))
            throw new PrivateClipboard.Problem("来源已标记为敏感内容，无法收存");
        if (!description.hasMimeType("text/plain") && !description.hasMimeType("text/html"))
            throw new PrivateClipboard.Problem("仅支持收存纯文字");
    }
    Snapshot snapshot() throws PrivateClipboard.Problem {
        eligible(manager.getPrimaryClipDescription());
        ClipData clip = manager.getPrimaryClip();
        if (clip == null || clip.getItemCount() != 1) throw new PrivateClipboard.Problem("请选择单条文字收存");
        eligible(clip.getDescription());
        ClipData.Item item = clip.getItemAt(0);
        CharSequence text = item.getText();
        if (item.getUri() != null || item.getIntent() != null || text == null || text.length() == 0)
            throw new PrivateClipboard.Problem("仅支持收存纯文字");
        if (text.length() > PrivateClipboard.MAX_UNITS) throw new PrivateClipboard.Problem("单条文字过长，请分段保存");
        return new Snapshot(text.toString(), clip.getDescription().getTimestamp());
    }
    CharSequence read() throws PrivateClipboard.Problem { return snapshot().text; }

    void clearIfCurrent(Snapshot saved) throws PrivateClipboard.Problem {
        ClipDescription current = manager.getPrimaryClipDescription();
        if (saved.timestamp <= 0 || current == null || current.getTimestamp() != saved.timestamp) return;
        Snapshot latest = snapshot();
        if (latest.timestamp != saved.timestamp || !latest.text.equals(saved.text)) return;
        if (Build.VERSION.SDK_INT >= 28) manager.clearPrimaryClip();
        else manager.setPrimaryClip(ClipData.newPlainText("", ""));
    }
}
