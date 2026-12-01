package dev.zhimo.ime;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import org.json.JSONObject;
import org.json.JSONException;
import java.io.*;
import java.nio.charset.StandardCharsets;

public final class ProfilesActivity extends Activity {
    private static final int IMPORT = 1, EXPORT = 2;
    private static final String[] WEIGHTS = {"system", "medium", "light"}, WEIGHT_NAMES = {"常规", "中等", "细体"};
    private final RadioButton[] radios = new RadioButton[KeyboardProfile.values().length];
    private final SeekBar[] sizes = new SeekBar[2];
    private final TextView[] labels = new TextView[2];
    private Prefs prefs;
    private Button weight, candidateStart;
    private String exportText, pendingImport;
    private Uri importing;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state); prefs = new Prefs(this);
        LinearLayout body = Ui.page(this); body.setFocusableInTouchMode(true); body.requestFocus();
        Button back = Ui.button(this, "返回", false); body.addView(back); back.setOnClickListener(v -> finish());
        Ui.gap(body, 16); body.addView(Ui.text(this, "输入习惯", 28, Ui.INK, true)); Ui.gap(body, 8);
        body.addView(Ui.text(this, "选择熟悉的键位。每套布局会分别记住你的字号、字重和键高。", 15, Ui.MUTED, false));
        EditText trial = new EditText(this); trial.setHint("试打当前布局"); trial.setSingleLine(true);
        trial.setTextColor(Ui.color(this, Ui.INK)); trial.setSaveEnabled(false);
        trial.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO); body.addView(trial);
        Ui.gap(body, 16); LinearLayout choices = Ui.card(body);
        for (KeyboardProfile profile : KeyboardProfile.values()) {
            LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL);
            RadioButton radio = new RadioButton(this); radios[profile.ordinal()] = radio;
            radio.setClickable(false); radio.setFocusable(false); radio.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            row.addView(radio);
            LinearLayout copy = Ui.column(this);
            copy.addView(Ui.text(this, profile.title, 17, Ui.INK, true));
            copy.addView(Ui.text(this, profile.detail, 13, Ui.MUTED, false));
            row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
            View swatch = new View(this); swatch.setBackground(Ui.shape(profile.accent, profile.radius, this));
            row.addView(swatch, new LinearLayout.LayoutParams(Ui.dp(this, 16), Ui.dp(this, 16)));
            row.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6)); row.setMinimumHeight(Ui.dp(this, 55));
            row.setFocusable(true); row.setOnClickListener(v -> { prefs.applyProfile(profile); refresh(); });
            choices.addView(row);
        }
        Ui.gap(body, 16); LinearLayout type = Ui.card(body);
        type.addView(Ui.text(this, "字体", 18, Ui.INK, true)); Ui.gap(type, 10);
        sizeControl(type, 0); sizeControl(type, 1);
        candidateStart = Ui.button(this, "", false);
        candidateStart.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("候选栏左端")
                .setSingleChoiceItems(new String[]{"首候选，工具在右侧", "工具图标，首候选在其右侧"}, prefs.candidateToolsLeft() ? 1 : 0, (dialog, choice) -> {
                    prefs.put(prefs.profile().setting("candidateToolsLeft"), choice == 1);
                    refresh(); dialog.dismiss();
                }).setNegativeButton("取消", null).show());
        weight = Ui.button(this, "", false); type.addView(weight); type.addView(candidateStart);
        weight.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("键盘字重")
                .setSingleChoiceItems(WEIGHT_NAMES, weightIndex(), (d, i) -> { prefs.font(WEIGHTS[i]); refresh(); d.dismiss(); })
                .setNegativeButton("取消", null).show());
        Ui.gap(body, 16); LinearLayout files = Ui.card(body);
        files.addView(Ui.text(this, "布局文件", 18, Ui.INK, true)); Ui.gap(files, 6);
        files.addView(Ui.text(this, "知墨 JSON 文件可在设备间迁移当前布局、九宫格、单手模式和字体。个人词库单独保存在记忆库。", 14, Ui.MUTED, false));
        Ui.gap(files, 12); LinearLayout buttons = new LinearLayout(this); files.addView(buttons);
        Button read = Ui.button(this, "导入布局", false), write = Ui.button(this, "导出布局", false);
        buttons.addView(read, new LinearLayout.LayoutParams(0, -2, 1));
        buttons.addView(new View(this), new LinearLayout.LayoutParams(Ui.dp(this, 8), 1));
        buttons.addView(write, new LinearLayout.LayoutParams(0, -2, 1));
        read.setOnClickListener(v -> chooseDocument(IMPORT)); write.setOnClickListener(v -> chooseDocument(EXPORT));
        if (state != null) {
            exportText = state.getString("exportText"); pendingImport = state.getString("pendingImport");
            importing = state.getParcelable("importing");
        }
        if (pendingImport != null) confirmImport();
        else if (importing != null) transfer(IMPORT, importing);
    }
    @Override protected void onResume() { super.onResume(); refresh(); }
    private int weightIndex() { return Math.max(0, java.util.Arrays.asList(WEIGHTS).indexOf(prefs.font())); }
    private void refresh() {
        for (KeyboardProfile profile : KeyboardProfile.values()) {
            boolean selected = prefs.profile() == profile;
            RadioButton radio = radios[profile.ordinal()]; radio.setChecked(selected);
            View row = (View) radio.getParent();
            row.setSelected(selected);
            row.setContentDescription(profile.title + (selected ? "，已选" : "") + "，" + profile.detail);
        }
        sizes[0].setProgress(prefs.keySize() - 18); sizes[1].setProgress(prefs.candidateSize() - 16);
        showSize(0, prefs.keySize()); showSize(1, prefs.candidateSize());
        candidateStart.setText("候选栏左端  ·  " + (prefs.candidateToolsLeft() ? "工具图标" : "首候选"));
        weight.setText("字重  ·  " + WEIGHT_NAMES[weightIndex()]);
    }
    private void sizeControl(LinearLayout parent, int index) {
        TextView label = Ui.text(this, "", 15, Ui.INK, false); labels[index] = label; parent.addView(label);
        SeekBar slider = new SeekBar(this); sizes[index] = slider; slider.setMax(8);
        slider.setContentDescription(index == 0 ? "按键字号" : "候选字号");
        parent.addView(slider, new LinearLayout.LayoutParams(-1, Ui.dp(this, 44)));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int value, boolean user) {
                int size = value + (index == 0 ? 18 : 16);
                showSize(index, size); if (user) prefs.textSize(index == 1, size);
            }
            public void onStartTrackingTouch(SeekBar bar) {}
            public void onStopTrackingTouch(SeekBar bar) {}
        });
    }
    private void showSize(int index, int size) { labels[index].setText((index == 0 ? "按键字号" : "候选字号") + "  ·  " + size + " sp"); }
    private void chooseDocument(int request) {
        Intent intent = new Intent(request == IMPORT ? Intent.ACTION_OPEN_DOCUMENT : Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(request == IMPORT ? "*/*" : "application/json");
        try {
            if (request == EXPORT) {
                exportText = LayoutConfig.export(prefs).toString(2);
                intent.putExtra(Intent.EXTRA_TITLE, "知墨键盘布局.json");
            }
            startActivityForResult(intent, request);
        } catch (ActivityNotFoundException | JSONException e) { toast("无法打开系统文件选择器"); }
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state); state.putString("exportText", exportText); state.putString("pendingImport", pendingImport);
        state.putParcelable("importing", importing);
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if ((request != IMPORT && request != EXPORT) || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (!"content".equals(uri.getScheme())) { toast("请选择系统文档提供的文件"); return; }
        transfer(request, uri);
    }
    private void transfer(int request, Uri uri) {
        String snapshot = exportText;
        if (request == IMPORT) importing = uri;
        // The caller can choose a slow document provider. Keep all provider I/O off the UI thread.
        new Thread(() -> {
            try {
                if (request == IMPORT) {
                    String value;
                    try (InputStream input = getContentResolver().openInputStream(uri)) { value = LayoutConfig.read(input).toString(); }
                    runOnUiThread(() -> {
                        if (!isFinishing() && !isDestroyed() && uri.equals(importing)) {
                            importing = null; pendingImport = value; confirmImport();
                        }
                    });
                } else if (snapshot != null) {
                    try (OutputStream output = getContentResolver().openOutputStream(uri, "wt")) {
                        if (output == null) throw new IOException();
                        output.write(snapshot.getBytes(StandardCharsets.UTF_8));
                    }
                    runOnUiThread(() -> toast("布局已导出"));
                }
            } catch (IOException | JSONException | RuntimeException e) {
                runOnUiThread(() -> {
                    if (request == IMPORT && uri.equals(importing)) importing = null;
                    if (!isDestroyed()) toast(request == IMPORT ? "无法导入，请选择有效的知墨布局文件" : "无法写入布局文件");
                });
            }
        }, "zhimo-layout-file").start();
    }
    private void confirmImport() {
        try {
            JSONObject value = LayoutConfig.validate(pendingImport); KeyboardProfile profile = KeyboardProfile.from(value.getString("profile"));
            String summary = profile.title + "  ·  " + (value.getBoolean("t9") ? "九宫格" : "全键盘")
                    + "\n按键 " + value.getInt("keySize") + " sp  ·  候选 " + value.getInt("candidateSize") + " sp";
            new AlertDialog.Builder(this).setTitle("应用此布局？").setMessage(summary)
                    .setNegativeButton("取消", (d, w) -> pendingImport = null)
                    .setOnCancelListener(d -> pendingImport = null)
                    .setPositiveButton("应用布局", (d, w) -> {
                        pendingImport = null;
                        try { LayoutConfig.apply(prefs, value); refresh(); toast("布局已导入"); }
                        catch (JSONException e) { toast("布局文件无效"); }
                    }).show();
        } catch (JSONException e) { pendingImport = null; toast("布局文件无效"); }
    }
    private void toast(String message) { Toast.makeText(getApplicationContext(), message, Toast.LENGTH_SHORT).show(); }
}
