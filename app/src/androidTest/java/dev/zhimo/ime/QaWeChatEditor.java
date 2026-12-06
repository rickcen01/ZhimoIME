package dev.zhimo.ime;

import android.app.Activity;
import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.os.Bundle;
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
                boolean rich = "inline".equals(mode) || "decline".equals(mode);
                if (base == null || !rich) return base;
                info.contentMimeTypes = new String[]{"image/gif"};
                return new InputConnectionWrapper(base, false) {
                    @Override public boolean commitContent(InputContentInfo content, int flags, Bundle opts) {
                        if ("decline".equals(mode)) return false;
                        if (!"image/gif".equals(content.getDescription().getMimeType(0))
                                || flags != InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION) return false;
                        try {
                            content.requestPermission();
                            try (InputStream source = getContentResolver().openInputStream(content.getContentUri())) {
                                for (byte b : QaMedia.GIF) if (source.read() != (b & 255)) return false;
                                if (source.read() != -1) return false;
                                status.setText("QA inline received original GIF");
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
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && field != null)
            field.post(() -> getSystemService(InputMethodManager.class).showSoftInput(field, InputMethodManager.SHOW_IMPLICIT));
    }
}
