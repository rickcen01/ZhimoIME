package dev.zhimo.ime;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.widget.*;

/** Preferences use the same persisted values as the live keyboard controls. */
public final class SettingsActivity extends Activity {
    private Prefs prefs;
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved); prefs = new Prefs(this);
        LinearLayout body = Ui.page(this);
        Button back = Ui.button(this, "返回", false); body.addView(back); back.setOnClickListener(v -> finish());
        Ui.gap(body, 18); body.addView(Ui.text(this, "键盘设置", 28, Ui.INK, true)); Ui.gap(body, 20);
        LinearLayout layout = section(body, "布局与手感");
        Button profiles = Ui.button(this, "输入习惯  ·  " + prefs.profile().title, false); layout.addView(profiles);
        profiles.setOnClickListener(v -> startActivityForResult(new android.content.Intent(this, ProfilesActivity.class), 1));
        Ui.gap(layout, 12);
        Button type = Ui.button(this, prefs.t9() ? "中文布局  ·  九宫格" : "中文布局  ·  全键盘", false);
        layout.addView(type); type.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("中文布局")
                .setSingleChoiceItems(new String[]{"26 键全拼", "九宫格"}, prefs.t9() ? 1 : 0, (dialog, index) -> {
                    prefs.put("t9", index == 1); type.setText(index == 1 ? "中文布局  ·  九宫格" : "中文布局  ·  全键盘"); dialog.dismiss();
                }).setNegativeButton("取消", null).show());
        Ui.gap(layout, 12);
        String[] handValues = {"full", "left", "right"}, handNames = {"双手键盘", "左手键盘", "右手键盘"};
        Button hand = Ui.button(this, handNames[handIndex()], false); layout.addView(hand);
        hand.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("单手模式")
                .setSingleChoiceItems(handNames, handIndex(), (dialog, index) -> {
                    prefs.hand(handValues[index]); hand.setText(handNames[index]); dialog.dismiss();
                }).setNegativeButton("取消", null).show());
        Ui.gap(layout, 12);
        toggle(layout, "独立数字行", "在全键盘上方显示数字，也可长按顶排字母输入。", "numberRow", prefs.numberRow());
        slider(layout, true); slider(layout, false);
        toggle(layout, "按键轻触反馈", "跟随系统触感设置。", "haptic", prefs.haptic());
        toggle(layout, "按键音", "使用 Android 的按键、空格、退格和确认音，跟随系统音效设置。", "keySound", prefs.sound());
        toggle(layout, "按键预览", "触摸字母时显示放大的键帽。隐身和敏感输入框自动隐藏。", "pressPreview", prefs.preview());
        toggle(layout, "上滑输入副字符", "从字母或九宫格按键向上滑动，松手输入角标。长按也可输入。", "flickAlternate", prefs.flick());
        String[] timing = {"跟随系统", "灵敏 · 280 毫秒", "标准 · 400 毫秒", "舒缓 · 600 毫秒"};
        int[] delays = {0, 280, 400, 600};
        Button hold = Ui.button(this, "", false); layout.addView(hold);
        Runnable showDelay = () -> {
            int selected = java.util.Arrays.binarySearch(delays, prefs.data.getInt("holdMillis", 0));
            hold.setText("长按时长  ·  " + timing[Math.max(0, selected)]);
        };
        showDelay.run();
        hold.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("长按时长")
                .setSingleChoiceItems(timing, Math.max(0, java.util.Arrays.binarySearch(delays, prefs.data.getInt("holdMillis", 0))), (dialog, choice) -> {
                    if (choice == 0) prefs.data.edit().remove("holdMillis").apply();
                    else prefs.data.edit().putInt("holdMillis", delays[choice]).apply();
                    showDelay.run(); dialog.dismiss();
                }).setNegativeButton("取消", null).show());
        Ui.gap(body, 16);
        LinearLayout input = section(body, "输入与候选");
        toggle(input, "离线拼音纠错", "支持错键、漏键、多键和换位。长按纠错候选可隐藏。", "correction", prefs.correction());
        toggle(input, "上下文候选与联想", "根据本次已上屏的词推荐下一词，切换输入框后清空。", "predictions", prefs.predictions());
        Ui.gap(body, 16);
        LinearLayout memory = section(body, "本地记忆");
        toggle(memory, "本地选词学习", "按应用记住你的用词偏好，可在记忆库逐条管理。", "learning", prefs.learning());
        toggle(memory, "全局隐身模式", "在任何应用中暂停个人记忆读写。", "incognito", prefs.incognito());
        Ui.gap(body, 16);
        LinearLayout clipboard = section(body, "私人剪贴板");
        clipboard.addView(Ui.text(this, "选中文字，在键盘「编辑」点「私密复制」或「私密剪切」。在「工具 → 私人剪贴板」可粘贴、置顶和删除。保存的文字长期留在这台设备，卸载或清除应用数据后会移除。", 14, Ui.INK, false));
        Ui.gap(clipboard, 8);
        clipboard.addView(Ui.text(this, "其他应用里的普通复制使用 Android 系统剪贴板。需要长期留存时，可点「从系统收存」。隐身和敏感输入框暂停私人剪贴板。", 13, Ui.MUTED, false));
        Ui.gap(body, 18);
        body.addView(Ui.text(this, "横滑空格移动光标；英文 Shift 单击输入一个大写字母，双击锁定大写。键盘工具中可调整尺寸和单手模式。", 14, Ui.MUTED, false));
    }
    private int handIndex() { return prefs.hand().equals("left") ? 1 : prefs.hand().equals("right") ? 2 : 0; }
    @Override protected void onActivityResult(int request, int result, android.content.Intent data) {
        super.onActivityResult(request, result, data); if (request == 1) recreate();
    }
    private LinearLayout section(LinearLayout body, String title) {
        LinearLayout section = Ui.card(body); section.addView(Ui.text(this, title, 18, Ui.INK, true)); Ui.gap(section, 12); return section;
    }
    private void toggle(LinearLayout parent, String title, String detail, String key, boolean checked) {
        Switch toggle = new Switch(this); toggle.setText(title); toggle.setTextColor(Ui.color(this, Ui.INK)); toggle.setTextSize(16);
        toggle.setContentDescription(title);
        toggle.setMinHeight(Ui.dp(this, 48)); toggle.setChecked(checked); parent.addView(toggle);
        parent.addView(Ui.text(this, detail, 13, Ui.MUTED, false)); Ui.gap(parent, 12);
        toggle.setOnCheckedChangeListener((v, value) -> {
            prefs.put(key, value);
            if (key.equals("learning") || key.equals("incognito")) MemoryVault.get(this).invalidatePending();
        });
    }
    private void slider(LinearLayout parent, boolean height) {
        TextView label = Ui.text(this, (height ? "按键高度  " : "底部留白  ") + (height ? prefs.height() : prefs.bottomSpace()), 15, Ui.INK, false);
        parent.addView(label); SeekBar slider = new SeekBar(this); slider.setMax(24);
        slider.setContentDescription(height ? "按键高度" : "底部留白");
        slider.setProgress(height ? prefs.height() - 40 : prefs.bottomSpace());
        parent.addView(slider, new LinearLayout.LayoutParams(-1, Ui.dp(this, 48)));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int progress, boolean user) {
                label.setText((height ? "按键高度  " : "底部留白  ") + (height ? progress + 40 : progress));
            }
            public void onStartTrackingTouch(SeekBar bar) { }
            public void onStopTrackingTouch(SeekBar bar) { if (height) prefs.height(bar.getProgress() + 40); else prefs.bottomSpace(bar.getProgress()); }
        });
    }
}
