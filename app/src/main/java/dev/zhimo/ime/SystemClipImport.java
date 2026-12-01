package dev.zhimo.ime;

import android.content.*;
import android.os.PersistableBundle;

/** One foreground, user-requested read. Never resolves URIs, launches intents or writes to the system clipboard. */
final class SystemClipImport {
    private final ClipboardManager manager;
    // Android 8 creates a Handler while constructing this service. Acquire it on the IME thread;
    // only the explicit import job below performs the clipboard IPC.
    SystemClipImport(Context context) { manager = context.getSystemService(ClipboardManager.class); }
    CharSequence read() throws PrivateClipboard.Problem {
        ClipData clip = manager == null ? null : manager.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) throw new PrivateClipboard.Problem("系统剪贴板为空或暂不可读取");
        PersistableBundle flags = clip.getDescription().getExtras();
        if (flags != null && flags.getBoolean("android.content.extra.IS_SENSITIVE", false))
            throw new PrivateClipboard.Problem("来源已标记为敏感内容，无法收存");
        if (clip.getItemCount() != 1) throw new PrivateClipboard.Problem("请选择单条文字收存");
        ClipData.Item item = clip.getItemAt(0); CharSequence text = item.getText();
        if (item.getUri() != null || item.getIntent() != null || text == null || text.length() == 0)
            throw new PrivateClipboard.Problem("仅支持收存纯文字");
        return text;
    }
}
