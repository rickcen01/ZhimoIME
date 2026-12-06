package dev.zhimo.ime;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.InputType;
import android.widget.*;
import dev.zhimo.ime.core.MemoryEntry;
import java.util.*;
import java.util.concurrent.*;

public final class MemoryActivity extends Activity {
    private LinearLayout list;
    private TextView count;
    private String filter = "";
    private MemoryVault vault;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private volatile int renderSerial;
    private MemoryDatabase.Position start;
    private final List<MemoryDatabase.Position> previous = new ArrayList<>();
    @Override public void onCreate(Bundle state) {
        super.onCreate(state); vault = MemoryVault.get(this);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout body = Ui.page(this);
        Button back = Ui.button(this, "←  返回知墨", false); body.addView(back); back.setOnClickListener(v -> finish());
        Ui.gap(body, 22); body.addView(Ui.text(this, "我的记忆库", 30, Ui.INK, true)); Ui.gap(body, 8);
        body.addView(Ui.text(this, "让常用的表达，更容易找到。\n自动学到的词只在来源应用出现；手动常用语可在普通输入框使用。", 14, Ui.MUTED, false));
        Ui.gap(body, 16);
        Button add = Ui.button(this, "+  添加常用语", true); body.addView(add); add.setOnClickListener(v -> addPhrase());
        Ui.gap(body, 14);
        EditText search = new EditText(this); search.setHint("搜索内容或拼音"); search.setSingleLine(true); search.setSaveEnabled(false);
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        body.addView(search); search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int n, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int n) { filter = s.toString(); firstPage(); }
            public void afterTextChanged(Editable e) {}
        });
        Ui.gap(body, 12); count = Ui.text(this, "", 13, Ui.MUTED, false); body.addView(count);
        Ui.gap(body, 12); list = Ui.column(this); body.addView(list);
        Ui.gap(body, 20); Button clear = Ui.button(this, "清空全部记忆", false); body.addView(clear);
        clear.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("清空全部记忆？")
                .setMessage("删除所有学到的词、纠错偏好、置顶词和手动常用语，并重置本地加密密钥。此操作无法撤销。")
                .setNegativeButton("取消", null).setPositiveButton("清空", (d, w) -> {
                    mutate(() -> vault.clear(), "记忆已清空");
                }).show());
        render();
    }
    private void render() { render(false); }
    private void render(boolean scrollToResults) {
        if (list == null) return;
        int ticket = ++renderSerial;
        String query = filter;
        MemoryDatabase.Position after = start;
        io.execute(() -> {
            if (ticket != renderSerial) return;
            MemoryDatabase.Page page = vault.page(query,after,() -> ticket == renderSerial);
            boolean healthy = vault.healthy();
            runOnUiThread(() -> {
                if (isDestroyed() || ticket != renderSerial) return;
                showEntries(page, healthy);
                if (scrollToResults) list.post(() -> {
                    if (ticket == renderSerial) list.requestRectangleOnScreen(new android.graphics.Rect(0,0,1,1), true);
                });
            });
        });
    }
    private void firstPage() { start = null; previous.clear(); render(); }
    private void showEntries(MemoryDatabase.Page page, boolean healthy) {
        list.removeAllViews();
        count.setText(healthy ? "共 " + page.total + " 条 · 无条数上限 · 本机加密保存" : "记忆库暂不可用，请稍后重试。");
        int pageSerial = renderSerial;
        for (MemoryEntry e : page.rows) {
            LinearLayout card = Ui.card(list);
            card.addView(Ui.text(this, (e.pinned ? "★  " : "") + e.text, 18, Ui.INK, true));
            Ui.gap(card, 5); card.addView(Ui.text(this, e.code + "  ·  " + (e.rejected ? "已隐藏这组纠错" : e.manual ? "手动添加" : "选词学习 · " + e.uses + " 次"), 13, Ui.GREEN, false));
            if (!e.aliases.isEmpty()) card.addView(Ui.text(this, "其他编码：" + String.join(" / ", e.aliases), 12, Ui.MUTED, false));
            card.addView(Ui.text(this, e.scope.equals("*") ? "适用：所有普通输入框" : "仅限：" + e.scope, 12, Ui.MUTED, false));
            Ui.gap(card, 10); LinearLayout actions = new LinearLayout(this);
            Button pin = Ui.button(this, e.pinned ? "取消置顶" : "置顶", false);
            Button remove = Ui.button(this, e.rejected ? "恢复候选" : "删除", false);
            LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, Ui.dp(this, 44), 1); half.setMargins(0, 0, Ui.dp(this, 8), 0);
            if (!e.rejected) actions.addView(pin, half); actions.addView(remove, new LinearLayout.LayoutParams(0, Ui.dp(this, 44), 1)); card.addView(actions);
            pin.setOnClickListener(v -> { v.setEnabled(false); mutate(() -> vault.pin(e.id, !e.pinned), ""); });
            remove.setOnClickListener(v -> { v.setEnabled(false); mutate(() -> vault.remove(e.id), ""); });
            Ui.gap(list, 10);
        }
        if (page.rows.isEmpty() && healthy) {
            String hint = filter.isEmpty() ? "选中并上屏的短中文词会逐渐出现在这里，也可以手动添加常用语。" : "没有找到匹配的记忆";
            list.addView(Ui.text(this, hint, 14, Ui.MUTED, false));
        }
        if (!previous.isEmpty()) {
            Button back = Ui.button(this, "上一页", false); list.addView(back);
            back.setOnClickListener(v -> {
                if (pageSerial != renderSerial) return;
                start = previous.remove(previous.size()-1); render(true);
            });
        }
        if (page.next != null) {
            Button more = Ui.button(this, "下一页", false); list.addView(more);
            more.setOnClickListener(v -> {
                if (pageSerial != renderSerial) return;
                previous.add(start); start = page.next; render(true);
            });
        }
    }
    private void addPhrase() {
        LinearLayout fields = Ui.column(this); fields.setPadding(40, 12, 40, 8);
        EditText code = new EditText(this); code.setHint("拼音或缩写，例如 zhimo"); code.setSingleLine(true);
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        code.setSaveEnabled(false); fields.addView(code);
        EditText phrase = new EditText(this); phrase.setHint("常用语，例如 知墨输入法"); phrase.setMaxLines(5); phrase.setSaveEnabled(false);
        phrase.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING); fields.addView(phrase);
        fields.addView(Ui.text(this, "将用于所有普通输入框；隐身和敏感输入框不会显示。请勿保存密码、验证码或证件号码。", 12, Ui.MUTED, false));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("添加常用语").setView(fields)
                .setNegativeButton("取消", null).setPositiveButton("保存", null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String key = code.getText().toString().trim().toLowerCase(Locale.ROOT);
            String text = phrase.getText().toString().trim();
            if (!key.matches("[a-z']{1,80}")) { code.setError("请输入 1–80 个小写字母，可用单引号分隔音节"); return; }
            if (text.isEmpty() || text.length() > 400) { phrase.setError("请输入 1–400 个字符"); return; }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            io.execute(() -> {
                boolean ok = vault.add(key, text, "*");
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                    if (ok) { dialog.dismiss(); firstPage(); } else toast("保存失败，请检查设备可用空间并重试");
                });
            });
        })); dialog.show();
    }
    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); }
    private void mutate(java.util.function.BooleanSupplier action, String message) {
        io.execute(() -> {
            boolean ok = action.getAsBoolean();
            runOnUiThread(() -> { if (isDestroyed()) return; if (!ok) toast("保存失败，请重试"); else if (!message.isEmpty()) toast(message); firstPage(); });
        });
    }
    @Override public void onDestroy() { renderSerial++; io.shutdown(); super.onDestroy(); }
}
