package dev.zhimo.ime;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.widget.*;

/** Preferences use the same persisted values as the live keyboard controls. */
public final class SettingsActivity extends Activity {
    private Prefs prefs;
    private KeyFeedback feedbackPreview;
    private Switch incognito;
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener privacyListener = (values, key) -> {
        if ("incognito".equals(key)) incognito.setChecked(prefs.incognito());
    };
    @Override protected void onStart() {
        super.onStart();
        prefs.data.registerOnSharedPreferenceChangeListener(privacyListener);
        incognito.setChecked(prefs.incognito());
        feedbackPreview.attach();
    }
    @Override protected void onStop() {
        feedbackPreview.release();
        prefs.data.unregisterOnSharedPreferenceChangeListener(privacyListener);
        super.onStop();
    }
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved); prefs = new Prefs(this);
        LinearLayout body = Ui.page(this);
        feedbackPreview = new KeyFeedback(body, prefs);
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
        Switch adaptive = toggle(layout, "自适应触控", "根据落点和退格后重按的邻键校准边界。分布局、横竖屏和单手模式保存统计，隐身或受保护时停用。", "adaptiveTouch", prefs.adaptiveTouch());
        Switch resize = toggle(layout, "自动微调键位和尺寸", "积累至少 64 次有效点击后，再次打开键盘时微调。每行高度最多变动 2 dp，底部留白最多变动 5 dp。", "adaptiveSize", prefs.adaptiveSize());
        resize.setEnabled(adaptive.isChecked());
        adaptive.setOnCheckedChangeListener((button, on) -> {
            prefs.put("adaptiveTouch", on);
            resize.setEnabled(on);
        });
        TextView calibration = Ui.text(this, "", 14, Ui.MUTED, false);
        layout.addView(calibration);
        Runnable progress = () -> {
            int samples = 0;
            for (Object value : prefs.touch.getAll().values())
                if (value instanceof String) samples += dev.zhimo.ime.core.TouchModel.decode((String) value).samples();
            calibration.setText(samples == 0 ? "尚无触控样本" : "所有布局累计 " + samples + " 次有效点击，各布局分别学习");
        };
        progress.run();
        Button resetTouch = Ui.button(this, "重置触控学习", false);
        layout.addView(resetTouch);
        resetTouch.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("重置所有布局的触控学习？")
                .setMessage("清除本机保存的落点统计。手动设置的键盘尺寸和选词记忆都会保留。")
                .setNegativeButton("取消", null).setPositiveButton("重置", (dialog, which) -> {
                    prefs.resetTouch(); progress.run();
                }).show());
        toggle(layout, "独立数字行", "在全键盘上方显示数字，也可长按顶排字母输入。", "numberRow", prefs.numberRow());
        toggle(layout, "略宽键帽", "略微加宽按键两侧，保留原有行高。关闭可恢复该输入习惯的原始间距。", "wideKeycaps", prefs.wideKeycaps());
        slider(layout, true); slider(layout, false);
        addFeedbackSettings(layout);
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
        toggle(input, "英文候选与补全", "拼音和英文模式都能选英文词。比如 hellp 可选 hello。九宫格输 43556 也能选 hello。", "englishCandidates", prefs.englishCandidates());
        toggle(input, "离线拼音纠错", "支持拼音和英文的错键、漏键、多键和换位。长按拼音纠错候选可隐藏。", "correction", prefs.correction());
        toggle(input, "上下文候选与联想", "根据本次已上屏的词推荐下一词，切换输入框后清空。", "predictions", prefs.predictions());
        Ui.gap(body, 16);
        LinearLayout memory = section(body, "本地记忆");
        toggle(memory, "本地选词学习", "按应用记住你的用词偏好，可在记忆库逐条管理。", "learning", prefs.learning());
        incognito = toggle(memory, "全局隐身模式", "与键盘盾牌同步。开启后暂停个人记忆和剪贴板自动收存；密码等受保护输入框始终暂停学习。", "incognito", prefs.incognito());
        Ui.gap(body, 16);
        LinearLayout clipboard = section(body, "私人剪贴板");
        clipboard.addView(Ui.text(this, "选中文字，在键盘「编辑」点「私密复制」或「私密剪切」。在「工具 → 私人剪贴板」可粘贴、置顶和删除。保存的文字长期留在这台设备，卸载或清除应用数据后会移除。", 14, Ui.INK, false));
        Ui.gap(clipboard, 8);
        toggle(clipboard, "自动收存系统复制", "知墨作为默认输入法时，在设备解锁时将新复制的文字、图片和可读取的文件加密保存在本机，无条数限制。隐身时暂停。", "autoClip", prefs.autoClip());
        toggle(clipboard, "收存敏感复制内容", "包括明确复制的密码和标为敏感的内容。列表遮住预览，关闭后跳过此类复制。", "sensitiveClips", prefs.sensitiveClips());
        toggle(clipboard, "收存后清除系统副本", "自动收存开启时，成功加密后尝试清除同一条系统文字。此后可从知墨粘贴，系统粘贴可能为空。清除前，前台应用仍可能读到原文。", "clearSystemClip", prefs.clearSystemClip());
        clipboard.addView(Ui.text(this, "敏感文字可用键盘「编辑 → 私密复制」，也可在支持的应用选中文字后点「存入知墨」。这两种方式直接写入本机，粘贴目标只收到所选条目。", 13, Ui.MUTED, false));
        Ui.gap(body, 18);
        body.addView(Ui.text(this, "横滑空格移动光标。英文 Shift 点一次锁定大写，再点一次恢复小写。键盘工具中可调整尺寸和单手模式。", 14, Ui.MUTED, false));
    }
    private void addFeedbackSettings(LinearLayout layout) {
        Switch haptics = toggle(layout, "按键轻触反馈", "「轻巧点按」在落指和选词时轻点一下。点选即可试手感，长按删除时会间隔轻点。", "haptic", prefs.haptic());
        String[] feels = {"轻柔", "轻巧点按", "仅选词确认", "清脆加强", "强劲短振", "长振动"};
        Button feel = Ui.button(this, "", false);
        layout.addView(feel);
        Button duration = Ui.button(this, "", false);
        layout.addView(duration);
        Switch keySound = toggle(layout, "按键音", "默认只振动。打开后可选择键音和音量。", "keySound", prefs.sound());
        for (android.view.View control : new android.view.View[]{haptics, feel, duration, keySound})
            control.setSoundEffectsEnabled(false);
        Runnable showHaptics = () -> {
            feel.setText("触感方式  ·  " + feels[prefs.feedbackStyle()]);
            duration.setText("振动时长  ·  " + prefs.vibrationMillis() + " 毫秒");
            duration.setVisibility(prefs.feedbackStyle() == Prefs.LONG_FEEDBACK
                    ? android.view.View.VISIBLE : android.view.View.GONE);
            haptics.setChecked(prefs.haptic());
            keySound.setChecked(prefs.sound());
        };
        showHaptics.run();
        feel.setOnClickListener(v -> showFeedbackChoices("触感方式", feels, prefs.feedbackStyle(), choice -> {
            chooseHaptic(choice, prefs.vibrationMillis());
            showHaptics.run();
        }));
        String[] durations = {"40 毫秒", "60 毫秒", "80 毫秒", "100 毫秒"};
        duration.setOnClickListener(v -> showFeedbackChoices("振动时长", durations, (prefs.vibrationMillis() - 40) / 20, choice -> {
            chooseHaptic(Prefs.LONG_FEEDBACK, 40 + choice * 20);
            showHaptics.run();
        }));

        LinearLayout audio = Ui.column(this);
        layout.addView(audio);
        audio.setVisibility(prefs.sound() ? android.view.View.VISIBLE : android.view.View.GONE);
        keySound.setOnCheckedChangeListener((view, enabled) -> {
            prefs.put("keySound", enabled);
            audio.setVisibility(enabled ? android.view.View.VISIBLE : android.view.View.GONE);
        });
        String[] tones = {"清脆短音", "系统原声"};
        Button tone = Ui.button(this, "键音音色  ·  " + tones[prefs.systemKeySound() ? 1 : 0], false);
        tone.setSoundEffectsEnabled(false);
        audio.addView(tone);
        tone.setOnClickListener(v -> showFeedbackChoices("键音音色", tones, prefs.systemKeySound() ? 1 : 0, choice -> {
            prefs.put("systemKeySound", choice == 1);
            tone.setText("键音音色  ·  " + tones[choice]);
            previewSound();
        }));
        TextView volume = Ui.text(this, "按键音量  " + prefs.soundVolume() + "%", 15, Ui.INK, false);
        audio.addView(volume);
        SeekBar sound = new SeekBar(this);
        sound.setMax(100); sound.setProgress(prefs.soundVolume());
        sound.setSoundEffectsEnabled(false);
        sound.setContentDescription("按键音量"); audio.addView(sound);
        sound.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int n, boolean user) {
                volume.setText("按键音量  " + n + "%");
                if (user) prefs.data.edit().putInt("soundVolume", n).apply();
            }
            public void onStartTrackingTouch(SeekBar s) { }
            public void onStopTrackingTouch(SeekBar s) { if (prefs.sound()) previewSound(); }
        });
        Button listen = Ui.button(this, "试听按键音", false);
        listen.setSoundEffectsEnabled(false);
        audio.addView(listen);
        listen.setOnClickListener(v -> previewSound());
    }
    private void chooseHaptic(int style, int millis) {
        android.content.SharedPreferences.Editor change = prefs.data.edit().putBoolean("haptic", true)
                .putInt("feedbackStyle", style);
        if (style == Prefs.LONG_FEEDBACK) change.putInt("vibrationMillis", millis);
        if (style == Prefs.LIGHT_TAP || style == Prefs.LONG_FEEDBACK) change.putBoolean("keySound", false);
        change.apply();
        String reason = feedbackPreview.playHapticPreview();
        if (reason != null) Toast.makeText(this, reason, Toast.LENGTH_SHORT).show();
    }
    private void showFeedbackChoices(String title, String[] labels, int selected, java.util.function.IntConsumer choose) {
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(title)
                .setSingleChoiceItems(labels, selected, (d, item) -> { d.dismiss(); choose.accept(item); })
                .setNegativeButton("取消", null).show();
        dialog.getListView().setSoundEffectsEnabled(false);
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setSoundEffectsEnabled(false);
    }
    private void previewSound() {
        String reason = feedbackPreview.previewSound();
        if (!reason.isEmpty()) Toast.makeText(this, reason, Toast.LENGTH_LONG).show();
    }
    private int handIndex() { return prefs.hand().equals("left") ? 1 : prefs.hand().equals("right") ? 2 : 0; }
    @Override protected void onActivityResult(int request, int result, android.content.Intent data) {
        super.onActivityResult(request, result, data); if (request == 1) recreate();
    }
    private LinearLayout section(LinearLayout body, String title) {
        LinearLayout section = Ui.card(body); section.addView(Ui.text(this, title, 18, Ui.INK, true)); Ui.gap(section, 12); return section;
    }
    private Switch toggle(LinearLayout parent, String title, String detail, String key, boolean checked) {
        Switch toggle = new Switch(this); toggle.setText(title); toggle.setTextColor(Ui.color(this, Ui.INK)); toggle.setTextSize(16);
        toggle.setContentDescription(title);
        toggle.setMinHeight(Ui.dp(this, 48)); toggle.setChecked(checked); parent.addView(toggle);
        parent.addView(Ui.text(this, detail, 13, Ui.MUTED, false)); Ui.gap(parent, 12);
        toggle.setOnCheckedChangeListener((v, value) -> {
            if ("incognito".equals(key) && prefs.incognito() == value) return;
            prefs.put(key, value);
            if (key.equals("learning") || key.equals("incognito")) MemoryVault.get(this).invalidatePending();
        });
        return toggle;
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
