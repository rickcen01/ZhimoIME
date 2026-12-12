package dev.zhimo.ime;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import android.widget.*;

/** Synthetic editor fields for ADB/UI compatibility checks. */
public final class TestEditorActivity extends Activity {
    volatile boolean shortSelection, rejectContent;
    volatile String advertisedMime, receivedMime;
    volatile int commitAttempts, receivedFlags;
    volatile int editorDelayMs, deletes;
    volatile android.net.Uri receivedUri;
    volatile byte[] receivedMedia;
    volatile android.net.Uri pickedSticker;
    @Override protected void onActivityResult(int request,int result,android.content.Intent data) {
        super.onActivityResult(request,result,data);
        if (request==77 && result==RESULT_OK && data!=null) pickedSticker=data.getData();
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        grantUriPermission("dev.zhimo.ime",QaMedia.uri("fixture.gif"),android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
        grantUriPermission("dev.zhimo.ime",QaMedia.uri("stickers.zip"),android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION|android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        LinearLayout column = new LinearLayout(this); column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(24, 70, 24, 12); setContentView(column);
        TextView title = new TextView(this); title.setText("知墨 · 输入兼容性验证"); title.setTextSize(22); column.addView(title);
        add(column, "普通输入 A", 1, 0, 101);
        add(column, "普通输入 B", 1, 0, 102);
        add(column, "密码输入", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, 0, 103);
        add(column, "禁止学习", 1, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING, 104);
        add(column, "搜索动作", 1, EditorInfo.IME_ACTION_SEARCH, 105);
        add(column, "数字输入", InputType.TYPE_CLASS_NUMBER, 0, 106);
    }
    private void add(LinearLayout parent, String hint, int type, int options, int id) {
        EditText field = new EditText(this) {
            @Override public android.view.inputmethod.InputConnection onCreateInputConnection(EditorInfo info) {
                android.view.inputmethod.InputConnection base = super.onCreateInputConnection(info);
                if (id != 101 || base == null) return base;
                if (advertisedMime != null) info.contentMimeTypes = new String[]{advertisedMime};
                return new android.view.inputmethod.InputConnectionWrapper(base, false) {
                    @Override public CharSequence getTextBeforeCursor(int length, int flags) {
                        if (editorDelayMs > 0) android.os.SystemClock.sleep(editorDelayMs);
                        return super.getTextBeforeCursor(length, flags);
                    }
                    @Override public boolean deleteSurroundingText(int before, int after) {
                        boolean accepted = super.deleteSurroundingText(before, after);
                        if (accepted) deletes++;
                        return accepted;
                    }
                    @Override public boolean commitContent(android.view.inputmethod.InputContentInfo data,int grant,android.os.Bundle options) {
                        commitAttempts++;
                        if (rejectContent || advertisedMime == null || !data.getDescription().hasMimeType(advertisedMime)) return false;
                        try {
                            data.requestPermission();
                            try (java.io.InputStream in=getContentResolver().openInputStream(data.getContentUri());
                                 java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()) {
                                byte[] b=new byte[4096]; int n; while((n=in.read(b))!=-1) out.write(b,0,n);
                                receivedMime=data.getDescription().getMimeType(0); receivedUri=data.getContentUri();
                                receivedFlags=grant;
                                receivedMedia=out.toByteArray();
                            } finally { data.releasePermission(); }
                            return true;
                        } catch(Exception e) { return false; }
                    }
                    @Override public CharSequence getSelectedText(int flags) {
                        CharSequence text = super.getSelectedText(flags);
                        return shortSelection && text != null && text.length() > 2 ? text.subSequence(0, 2) : text;
                    }
                };
            }
        };
        field.setHint(hint); field.setId(id); field.setTextSize(18);
        field.setInputType(type); field.setImeOptions(options); field.setSaveEnabled(false);
        field.setOnEditorActionListener((v, action, event) -> {
            if (action == EditorInfo.IME_ACTION_SEARCH) { field.setHint("搜索动作已收到"); return true; }
            return false;
        });
        parent.addView(field, new LinearLayout.LayoutParams(-1, 100));
    }
}
