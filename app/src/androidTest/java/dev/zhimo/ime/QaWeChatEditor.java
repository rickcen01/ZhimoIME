package dev.zhimo.ime;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Process;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;
import android.view.inputmethod.InputContentInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.InputStream;

/** Text field for the isolated, synthetic share target used by test_sticker_tap.py. */
public final class QaWeChatEditor extends Activity {
    private EditText field;
    private int attempts;
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        String mode = getIntent().getStringExtra("mode");
        if ("missing".equals(mode)) {
            ComponentName friends = new ComponentName(this, "com.tencent.mm.ui.tools.ShareImgUI");
            getPackageManager().setComponentEnabledSetting(friends,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
        }
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        TextView status = new TextView(this);
        status.setText("QA WeChat editor");
        body.addView(status);
        field = new EditText(this) {
            @Override public InputConnection onCreateInputConnection(EditorInfo info) {
                InputConnection base = super.onCreateInputConnection(info);
                if (base == null) return null;
                switch (mode) {
                    case "current-file": case "file-declined": case "png-in-chat":
                        info.contentMimeTypes = new String[]{"image/*", "video/*", "application/*"};
                        break;
                    case "inline": case "decline": info.contentMimeTypes = new String[]{"image/gif"}; break;
                    case "image-only": info.contentMimeTypes = new String[]{"image/*"}; break;
                    default: return base;
                }
                return new InputConnectionWrapper(base, false) {
                    @Override public boolean commitContent(InputContentInfo content, int flags, Bundle opts) {
                        attempts++;
                        if ("decline".equals(mode) || "file-declined".equals(mode)) {
                            status.setText("QA declined " + content.getDescription().getMimeType(0) + " attempt " + attempts);
                            return false;
                        }
                        boolean asFile = "current-file".equals(mode);
                        boolean png = "png-in-chat".equals(mode);
                        String mime = asFile ? "application/octet-stream" : png ? "image/png" : "image/gif";
                        String name = png ? "tap-still.png" : "fixture.gif";
                        if (content.getDescription().getMimeTypeCount() != 1 || !mime.equals(content.getDescription().getMimeType(0))
                                || !name.contentEquals(content.getDescription().getLabel()) || content.getLinkUri() != null
                                || flags != InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION) return false;
                        Uri uri = content.getContentUri();
                        try {
                            content.requestPermission();
                            try (Cursor meta = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null);
                                 InputStream source = getContentResolver().openInputStream(uri)) {
                                byte[] bytes = QaMedia.contents(name);
                                if (meta == null || !meta.moveToFirst() || !name.equals(meta.getString(0))
                                        || meta.getLong(1) != bytes.length || !mime.equals(getContentResolver().getType(uri))) return false;
                                if (asFile && !onlySelectedGif(uri)) return false;
                                for (byte b : bytes) if (source.read() != (b & 255)) return false;
                                if (source.read() != -1 || attempts != 1) return false;
                                status.setText(asFile ? "QA current editor received original GIF file"
                                        : png ? "QA inline received original PNG" : "QA inline received original GIF");
                                return true;
                            } finally { content.releasePermission(); }
                        } catch (Exception unavailable) { return false; }
                    }
                };
            }
        };
        field.setHint("QA chat input");
        field.setInputType(InputType.TYPE_CLASS_TEXT | ("password".equals(mode) ? InputType.TYPE_TEXT_VARIATION_PASSWORD : 0));
        body.addView(field);
        setContentView(body);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        field.requestFocus();
    }
    private boolean onlySelectedGif(Uri uri) {
        String digest = "0553312dfa6647c755e3580d0e1c137e07428e58c1c75af79fcce8b74948d26c";
        String base = "content://dev.zhimo.ime.media/";
        return uri.toString().equals(base + "gif-file/" + digest + ".gif")
                && checkUriPermission(uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_WRITE_URI_PERMISSION) == PackageManager.PERMISSION_DENIED
                && checkUriPermission(Uri.parse(base + "sticker/" + digest), Process.myPid(), Process.myUid(),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_DENIED;
    }
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && field != null)
            field.post(() -> getSystemService(InputMethodManager.class).showSoftInput(field, InputMethodManager.SHOW_IMPLICIT));
    }
}
