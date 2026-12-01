package dev.zhimo.ime;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import android.widget.*;

/** Synthetic editor fields for ADB/UI compatibility checks. */
public final class TestEditorActivity extends Activity {
    volatile boolean shortSelection;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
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
                return new android.view.inputmethod.InputConnectionWrapper(base, false) {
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
