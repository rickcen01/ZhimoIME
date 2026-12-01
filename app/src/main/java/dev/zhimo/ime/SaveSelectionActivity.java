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
        if (!Intent.ACTION_PROCESS_TEXT.equals(getIntent().getAction()) || !permitted()) { finish(); return; }
        CharSequence value = getIntent().getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT);
        if (value == null || value.length() == 0 || value.length() > PrivateClipboard.MAX_UNITS) { finish(); return; }
        String text = value.toString();
        LinearLayout body = Ui.page(this);
        body.addView(Ui.text(this, "存入知墨", 24, Ui.INK, true));
        body.addView(Ui.text(this, "将选中的文字直接加密保存在本机。", 16, Ui.MUTED, false));
        Button save = Ui.button(this, "保存选中文字", true); body.addView(save);
        Button cancel = Ui.button(this, "取消", false); body.addView(cancel); cancel.setOnClickListener(v -> finish());
        save.setOnClickListener(v -> {
            save.setEnabled(false);
            new Thread(() -> {
                String result;
                try { PrivateClipboard.get(this).save(text, () -> permitted() && !isFinishing()); result = "已存入私人剪贴板"; }
                catch (PrivateClipboard.Problem e) { result = e.getMessage(); }
                String notice = result;
                runOnUiThread(() -> { if (!isDestroyed()) { Toast.makeText(this, notice, Toast.LENGTH_SHORT).show(); finish(); } });
            }, "save-selection").start();
        });
    }
}
