package dev.zhimo.ime;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;

public final class MainActivity extends Activity {
    private static final String UPDATER = "dev.zhimo.hotwords";
    private Button software;
    private final SharedPreferences.OnSharedPreferenceChangeListener releaseChanged = (prefs, key) -> showSoftwareVersion();
    private TextView connection, memoryCount;
    private Prefs prefs;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state); prefs = new Prefs(this);
        LinearLayout body = Ui.page(this);
        body.addView(Ui.text(this, "ZHIMO  /  知墨", 13, Ui.GREEN, true)); Ui.gap(body, 18);
        body.addView(Ui.text(this, "让表达，\n回到自己手中。", 32, Ui.INK, true)); Ui.gap(body, 12);
        body.addView(Ui.text(this, "离线中文输入 · 本地智能 · 由你掌控的记忆", 14, Ui.MUTED, false)); Ui.gap(body, 24);
        software = Ui.button(this, "软件更新", false); body.addView(software);
        software.setOnClickListener(v -> openSoftwareUpdate()); Ui.gap(body, 14);
        LinearLayout privacy = Ui.card(body); privacy.setBackground(Ui.shape(Ui.PALE, 22, this));
        privacy.addView(Ui.text(this, "每一次输入，都在本机处理", 18, Ui.GREEN, true)); Ui.gap(privacy, 9);
        privacy.addView(Ui.text(this, "零联网权限   /   无广告与统计   /   记忆加密保存", 13, Ui.GREEN, false));
        Ui.gap(body, 16);
        LinearLayout setup = Ui.card(body);
        setup.addView(Ui.text(this, "开始使用", 20, Ui.INK, true)); Ui.gap(setup, 6);
        connection = Ui.text(this, "正在检查键盘状态…", 13, Ui.MUTED, false); setup.addView(connection);
        Ui.gap(setup, 16);
        Button enable = Ui.button(this, "01   在系统中启用知墨", true); setup.addView(enable);
        enable.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        Ui.gap(setup, 10);
        Button select = Ui.button(this, "02   切换到知墨输入法", false); setup.addView(select);
        select.setOnClickListener(v -> ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).showInputMethodPicker());
        Ui.gap(body, 16);
        LinearLayout practice = Ui.card(body); practice.addView(Ui.text(this, "试着说一句", 19, Ui.INK, true));
        Ui.gap(practice, 8);
        EditText trial = new EditText(this); trial.setHint("输入 nihao，开始你的第一句…");
        trial.setTextSize(16); trial.setMinLines(2); trial.setTextColor(Ui.INK);
        trial.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        trial.setSaveEnabled(false); trial.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        practice.addView(trial, new LinearLayout.LayoutParams(-1, -2));
        Ui.gap(body, 16);
        LinearLayout memory = Ui.card(body); memory.addView(Ui.text(this, "只记住，你愿意留下的", 19, Ui.INK, true));
        Ui.gap(memory, 8);
        memoryCount = Ui.text(this, "短词偏好按应用隔离；常用语由你手动添加。", 13, Ui.MUTED, false); memory.addView(memoryCount);
        Ui.gap(memory, 14);
        Button manage = Ui.button(this, "打开我的记忆库  →", false); memory.addView(manage);
        manage.setOnClickListener(v -> startActivity(new Intent(this, MemoryActivity.class)));
        Ui.gap(body, 16);
        Button hot = Ui.button(this, "热词词库与更新", false); body.addView(hot);
        hot.setOnClickListener(v -> startActivity(new Intent(this, HotActivity.class)));
        Ui.gap(body, 16);
        LinearLayout settings = Ui.card(body); settings.addView(Ui.text(this, "输入偏好", 19, Ui.INK, true));
        Ui.gap(settings, 12);
        toggle(settings, "本地选词学习", "只学习已上屏的短中文词句，可逐条删除。", "learning", prefs.learning());
        toggle(settings, "全局隐身模式", "暂停记忆读写，适合临时输入和共享设备。", "incognito", prefs.incognito());
        toggle(settings, "中文九宫格", "关闭时使用 26 键全拼；键盘上也可切换。", "t9", prefs.t9());
        toggle(settings, "按键轻触反馈", "跟随系统触感设置。", "haptic", prefs.haptic());
        toggle(settings, "离线拼音纠错", "为错键、漏键、多键和换位提供候选。长按带 ˇ 的纠错词可在当前应用隐藏这组纠错。", "correction", prefs.correction());
        toggle(settings, "上下文候选与联想", "仅使用本次输入法已上屏的词；换输入框即清空，不读取聊天记录。", "predictions", prefs.predictions());
        TextView height = Ui.text(this, "键盘高度：" + prefs.height(), 15, Ui.INK, false); settings.addView(height);
        SeekBar size = new SeekBar(this); size.setMax(24); size.setProgress(prefs.height() - 40); settings.addView(size);
        size.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int progress, boolean user) { height.setText("键盘高度：" + (40 + progress)); }
            public void onStartTrackingTouch(SeekBar bar) {}
            public void onStopTrackingTouch(SeekBar bar) { prefs.height(40 + bar.getProgress()); }
        });
        settings.addView(Ui.text(this, "无待选拼音时，横滑空格可移动光标。长按第一排字母可输入数字。长按个人候选可删除对应记忆。", 12, Ui.MUTED, false));
        Ui.gap(body, 20);
        String version = "";
        try { version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (PackageManager.NameNotFoundException ignored) { }
        TextView about = Ui.text(this, "知墨 " + version + " · Android\n开源许可与隐私说明  ↗", 13, Ui.MUTED, false);
        body.addView(about); about.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        about.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("关于知墨")
                .setMessage("知墨采用 Apache-2.0 开源许可。中文解码与 GRU 模型来自 Ismantic/Sime；CPU 推理由 Tencent/ncnn 提供（BSD-3-Clause）。\n\n键盘无联网权限。可选的独立更新器下载公开热榜和 GitHub 软件更新，来源可见下载 IP 和时间。键盘不采集逐键日志，不监听剪贴板，不读取联系人。记忆使用 Android Keystore 与 AES-256-GCM 加密，禁用系统备份。\n\n密码、数字、电话、邮箱、网址及声明禁止学习的输入框不会读写记忆。应用未正确标记的敏感文字无法可靠自动识别，可随时开启隐身。\n\n接收已上屏文字的应用仍能处理这些文字。当前版本尚不含语音、手写、大模型续写或跨设备同步。")
                .setPositiveButton("知道了", null).setNeutralButton("查看许可证", (d, w) -> showNotices()).show());
    }
    private void openSoftwareUpdate() {
        PackageManager pm = getPackageManager();
        Intent open = new Intent().setClassName(UPDATER, UPDATER + ".SoftwareUpdateActivity");
        if (pm.checkSignatures(getPackageName(), UPDATER) == PackageManager.SIGNATURE_MATCH) {
            // Android removes the keyboard's task when its APK is replaced. Keep the
            // installer in its own task so it can finish updating the second package.
            PendingIntent origin = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                    PendingIntent.FLAG_IMMUTABLE);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            open.putExtra("origin", origin);
            try { startActivity(open); return; } catch (ActivityNotFoundException ignored) { }
        }
        new AlertDialog.Builder(this).setTitle("安装知墨更新器")
                .setMessage("请从知墨的 GitHub 发布页安装最新版 ZhimoHotwords。安装后可在这里一键更新输入法。")
                .setNegativeButton("取消", null).setPositiveButton("打开发布页", (d, w) -> {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/rickcen01/ZhimoIME/releases"))); }
                    catch (ActivityNotFoundException e) { Toast.makeText(this, "请在浏览器打开 github.com/rickcen01/ZhimoIME/releases", Toast.LENGTH_LONG).show(); }
                }).show();
    }
    private void showSoftwareVersion() {
        SharedPreferences prefs = getSharedPreferences(SoftwareVersionReceiver.PREFS, 0);
        long latest = prefs.getLong("code", 0);
        boolean newer = false;
        try {
            PackageInfo ime = getPackageManager().getPackageInfo(getPackageName(), 0);
            PackageInfo helper = getPackageManager().getPackageInfo(UPDATER, 0);
            newer = latest > Math.min(SoftwareVersionReceiver.code(ime), SoftwareVersionReceiver.code(helper));
        } catch (PackageManager.NameNotFoundException ignored) { }
        software.setText(newer ? "软件更新 · 发现新版 " + prefs.getString("name", "") : "软件更新");
    }
    @Override protected void onStart() {
        super.onStart();
        getSharedPreferences(SoftwareVersionReceiver.PREFS, 0).registerOnSharedPreferenceChangeListener(releaseChanged);
    }
    @Override protected void onStop() {
        getSharedPreferences(SoftwareVersionReceiver.PREFS, 0).unregisterOnSharedPreferenceChangeListener(releaseChanged);
        super.onStop();
    }
    private void showNotices() {
        try (java.io.InputStream in = getAssets().open("licenses.txt")) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[4096]; int n;
            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            TextView text = Ui.text(this, out.toString("UTF-8"), 12, Ui.INK, false); text.setTextIsSelectable(true);
            text.setPadding(24, 16, 24, 16); ScrollView scroll = new ScrollView(this); scroll.addView(text);
            new AlertDialog.Builder(this).setTitle("开源许可证").setView(scroll).setPositiveButton("关闭", null).show();
        } catch (Exception error) { Toast.makeText(this, "许可证文件暂时无法打开", Toast.LENGTH_SHORT).show(); }
    }
    private void toggle(LinearLayout parent, String title, String detail, String key, boolean checked) {
        Switch toggle = new Switch(this); toggle.setText(title); toggle.setTextColor(Ui.INK); toggle.setTextSize(16);
        toggle.setMinHeight(Ui.dp(this, 48)); toggle.setChecked(checked); parent.addView(toggle);
        parent.addView(Ui.text(this, detail, 12, Ui.MUTED, false)); Ui.gap(parent, 12);
        toggle.setOnCheckedChangeListener((v, value) -> { prefs.put(key, value); if (key.equals("learning") || key.equals("incognito")) MemoryVault.get(this).invalidatePending(); });
    }
    @Override public void onResume() {
        super.onResume();
        showSoftwareVersion();
        InputMethodManager manager = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        boolean enabled = manager.getEnabledInputMethodList().stream().anyMatch(i -> i.getPackageName().equals(getPackageName()));
        String current = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        connection.setText(current != null && current.startsWith(getPackageName() + "/")
                ? "知墨已就绪 · 可以在下方试用" : enabled ? "已启用 · 还需切换到知墨" : "完成下面两步，即可在任何输入框使用");
        new Thread(() -> {
            MemoryVault vault = MemoryVault.get(this); int count = vault.snapshot().size(); boolean healthy = vault.healthy();
            runOnUiThread(() -> { if (!isDestroyed()) memoryCount.setText(healthy
                    ? "已保存 " + count + " 条记忆 · 自动学习按应用隔离\n你可以查看、置顶或随时删除。"
                    : "记忆库暂不可用，基础输入仍可使用。请在记忆库中重置。"); });
        }, "zhimo-memory-status").start();
    }
}
