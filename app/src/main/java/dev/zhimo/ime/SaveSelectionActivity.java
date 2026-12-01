package dev.zhimo.ime;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Intent;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;

/** Android's selection menu can send text directly without creating a shared copy. */
public final class SaveSelectionActivity extends Activity {
    private boolean permitted() {
        KeyguardManager lock = getSystemService(KeyguardManager.class);
        return lock != null && !lock.isKeyguardLocked() && !new Prefs(this).incognito();
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        setResult(RESULT_CANCELED);
        if (!permitted()) { Toast.makeText(this, "解锁设备并关闭隐身后可保存", Toast.LENGTH_SHORT).show(); finish(); return; }
        CharSequence value;
        try { value = selectedText(getIntent()); }
        catch (RuntimeException invalid) { finish(); return; }
        if (value == null || value.length() == 0) { Toast.makeText(this, "来源没有提供文字", Toast.LENGTH_SHORT).show(); finish(); return; }
        String text = value.toString();
        LinearLayout body = Ui.page(this);
        body.addView(Ui.text(this, "存入知墨", 24, Ui.INK, true));
        body.addView(Ui.text(this, "直接加密存入本机私人剪贴板，列表隐藏正文。", 16, Ui.MUTED, false));
        Button save = Ui.button(this, "保存选中文字", true); body.addView(save);
        save.setFilterTouchesWhenObscured(true);
        Button cancel = Ui.button(this, "取消", false); body.addView(cancel); cancel.setOnClickListener(v -> finish());
        save.setOnClickListener(v -> {
            save.setEnabled(false);
            new Thread(() -> {
                String result;
                try { PrivateClipboard.get(this).saveText(text, true, () -> permitted() && !isFinishing() && !isDestroyed()); result = "已存入私人剪贴板"; }
                catch (PrivateClipboard.Problem e) { result = e.getMessage(); }
                String notice = result;
                runOnUiThread(() -> { if (!isDestroyed()) { Toast.makeText(this, notice, Toast.LENGTH_SHORT).show(); finish(); } });
            }, "save-selection").start();
        });
    }

    private CharSequence selectedText(Intent intent) {
        if (Intent.ACTION_PROCESS_TEXT.equals(intent.getAction())) {
            return intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT);
        }
        if (!Intent.ACTION_SEND.equals(intent.getAction())
                || !("text/plain".equals(intent.getType()) || "text/html".equals(intent.getType()))) return null;
        CharSequence text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        if (text != null) return text;
        android.content.ClipData data = intent.getClipData();
        return data != null && data.getItemCount() == 1 ? data.getItemAt(0).getText() : null;
    }
}
