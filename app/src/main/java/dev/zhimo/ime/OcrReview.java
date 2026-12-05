package dev.zhimo.ime;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Build;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

final class OcrReview {
    private static boolean permitted(Activity owner) {
        return !owner.isFinishing() && !owner.isDestroyed() && CaptureActivity.permitted(owner);
    }

    /** Takes ownership of an independent software bitmap containing only the chosen region. */
    static void show(Activity owner, Bitmap crop) {
        if (!permitted(owner)) {
            crop.recycle();
            owner.finish();
            return;
        }
        owner.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout page = Ui.page(owner);
        page.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        if (Build.VERSION.SDK_INT >= 30) page.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
        page.addView(Ui.text(owner, "识别文字", 24, Ui.INK, true));
        Ui.gap(page, 8);
        TextView status = Ui.text(owner, "正在本机识别简体中文和英文…", 15, Ui.MUTED, false);
        page.addView(status);
        TextView preview = Ui.text(owner, "", 18, Ui.INK, false);
        preview.setSaveEnabled(false);
        if (Build.VERSION.SDK_INT >= 34) preview.setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_YES);
        page.addView(preview);
        EditText editor = new EditText(owner);
        editor.setHint("校对识别文字");
        editor.setSaveEnabled(false);
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        editor.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        if (Build.VERSION.SDK_INT >= 34) editor.setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_YES);
        editor.setVisibility(View.GONE);
        page.addView(editor);
        Ui.gap(page, 12);
        Button save = Ui.button(owner, "存入私人剪贴板", true);
        Button edit = Ui.button(owner, "校对文字", false);
        Button cancel = Ui.button(owner, "取消", false);
        page.addView(save); Ui.gap(page, 6);
        page.addView(edit); Ui.gap(page, 6); page.addView(cancel);
        save.setFilterTouchesWhenObscured(true);
        save.setEnabled(false); edit.setEnabled(false);
        cancel.setOnClickListener(v -> owner.finish());
        edit.setOnClickListener(v -> {
            preview.setVisibility(View.GONE);
            editor.setText(preview.getText()); preview.setText("");
            editor.setVisibility(View.VISIBLE); edit.setVisibility(View.GONE);
            status.setText("使用当前键盘校对，确认后存入本机加密库。");
            editor.requestFocus();
            editor.setSelection(editor.length());
            owner.getSystemService(InputMethodManager.class).showSoftInput(editor, InputMethodManager.SHOW_IMPLICIT);
        });
        save.setOnClickListener(v -> {
            String text = (editor.getVisibility() == View.VISIBLE ? editor.getText() : preview.getText()).toString();
            if (text.trim().isEmpty()) { status.setText("请先填写要保存的文字"); return; }
            save.setEnabled(false); edit.setEnabled(false); editor.setEnabled(false);
            new Thread(() -> {
                try {
                    PrivateClipboard.get(owner).saveText(text, true, () -> permitted(owner));
                    owner.runOnUiThread(() -> {
                        if (owner.isFinishing() || owner.isDestroyed()) return;
                        Toast.makeText(owner, "已存入私人剪贴板", Toast.LENGTH_SHORT).show();
                        owner.finish();
                    });
                } catch (PrivateClipboard.Problem problem) {
                    owner.runOnUiThread(() -> {
                        if (!permitted(owner)) { owner.finish(); return; }
                        status.setText(problem.getMessage());
                        save.setEnabled(true); edit.setEnabled(true); editor.setEnabled(true);
                    });
                }
            }, "save-reviewed-text").start();
        });

        Context app = owner.getApplicationContext();
        new Thread(() -> {
            String text = "";
            String message;
            try {
                text = OfflineOcr.recognize(app, crop);
                message = text.isEmpty() ? "未识别到文字，可返回重选区域或手动填写。" : "请核对识别结果，尤其是数字和相似字。";
            } catch (Exception | LinkageError | OutOfMemoryError unavailable) {
                message = "本机识别未完成，可返回重选区域或手动填写。";
            } finally { crop.recycle(); }
            String result = text, notice = message;
            owner.runOnUiThread(() -> {
                if (!permitted(owner)) { owner.finish(); return; }
                preview.setText(result); status.setText(notice);
                edit.setEnabled(true); save.setEnabled(true);
            });
        }, "recognize-crop").start();
    }
}
