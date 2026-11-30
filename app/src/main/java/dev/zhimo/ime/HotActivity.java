package dev.zhimo.ime;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.widget.*;
import java.io.InputStream;
import java.text.DateFormat;
import java.util.Date;
import java.util.concurrent.*;

public final class HotActivity extends Activity {
    private static final String UPDATER = "dev.zhimo.hotwords";
    private static final int PICK = 1, UPDATE = 2;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private TextView status, message;
    private Prefs prefs;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state); prefs = new Prefs(this);
        LinearLayout body = Ui.page(this);
        Button back = Ui.button(this, "←  返回知墨", false); body.addView(back); back.setOnClickListener(v -> finish());
        Ui.gap(body, 16); body.addView(Ui.text(this, "热词词库", 28, Ui.INK, true));
        Ui.gap(body, 12); status = Ui.text(this, "", 15, Ui.INK, false); body.addView(status);
        Ui.gap(body, 12); Switch enabled = new Switch(this); enabled.setText("显示热词候选"); enabled.setChecked(prefs.hotwords());
        body.addView(enabled); enabled.setOnCheckedChangeListener((v, value) -> prefs.put("hotwords", value));
        Ui.gap(body, 8); body.addView(Ui.text(this, "全拼、简拼或九宫格可查热词。长标题可先输入前两个完整音节。热词在两天后降低排序，七天后停止推荐。", 14, Ui.MUTED, false));
        Ui.gap(body, 16); Button update = Ui.button(this, "联网更新抖音热词", true); body.addView(update);
        update.setOnClickListener(v -> openUpdater()); Ui.gap(body, 8);
        body.addView(Ui.text(this, "联网由独立的「知墨热词更新器」完成。词表来源可见下载 IP 和时间。更新请求不含输入、记忆或设备标识。", 13, Ui.MUTED, false));
        Ui.gap(body, 12); Button file = Ui.button(this, "从文件导入", false); body.addView(file);
        file.setOnClickListener(v -> {
            Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
            try { startActivityForResult(picker, PICK); } catch (ActivityNotFoundException e) { message.setText("系统文件选择器不可用"); }
        });
        Ui.gap(body, 8); body.addView(Ui.text(this, "支持知墨 JSON 词包、公开热榜快照和抖音开放平台热点词导出。", 13, Ui.MUTED, false));
        Ui.gap(body, 12); Button remove = Ui.button(this, "移除当前词包", false); body.addView(remove);
        remove.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("移除本机热词词包？")
                .setMessage("同时关闭热词候选。个人记忆会继续保留。")
                .setNegativeButton("取消", null).setPositiveButton("移除", (d,w) -> {
                    enabled.setChecked(false);
                    io.execute(() -> { HotWords.get(this).clear(); show("已移除词包"); });
                }).show());
        Ui.gap(body, 12); message = Ui.text(this, "", 14, Ui.GREEN, false); body.addView(message);
    }
    @Override public void onResume() { super.onResume(); io.execute(() -> show(null)); }
    private void openUpdater() {
        PackageManager pm = getPackageManager();
        if (pm.checkSignatures(getPackageName(), UPDATER) != PackageManager.SIGNATURE_MATCH) {
            message.setText("请安装交付目录中与键盘同签名的「知墨热词更新器」APK。"); return;
        }
        try { startActivityForResult(new Intent().setClassName(UPDATER, UPDATER + ".UpdateActivity"), UPDATE); }
        catch (ActivityNotFoundException e) { message.setText("请先安装知墨热词更新器"); }
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || (request != UPDATE && request != PICK)) return;
        final Uri uri = data.getData(); final byte[] returned = request == UPDATE ? data.getByteArrayExtra("snapshot") : null;
        io.execute(() -> {
            try {
                byte[] bytes = returned;
                if (request == PICK) {
                    if (uri == null || !"content".equals(uri.getScheme())) throw new java.io.IOException("请选择本地文件");
                    try (InputStream in = getContentResolver().openInputStream(uri)) { bytes = HotWords.read(in); }
                }
                HotReceiver.install(this, bytes, request == UPDATE); show("已更新本机热词");
            } catch (Exception e) { show("更新失败，之前的词包仍可用。请检查文件格式、榜单时间或稍后重试。"); }
        });
    }
    private void show(String note) {
        HotWords.Pack pack = HotWords.get(this).snapshot(); String summary = "尚未导入热词";
        if (!pack.words.isEmpty()) {
            StringBuilder s = new StringBuilder(pack.source).append("  ·  ").append(pack.words.size()).append(" 条\n")
                    .append(DateFormat.getDateTimeInstance().format(new Date(pack.time)));
            if (!pack.usable(System.currentTimeMillis())) s.append("  ·  已过期");
            for (int i = 0; i < Math.min(3, pack.words.size()); i++) s.append("\n").append(pack.words.get(i).text);
            summary = s.toString();
        }
        final String value = summary;
        runOnUiThread(() -> { if (!isDestroyed()) { status.setText(value); if (note != null) message.setText(note); } });
    }
    @Override public void onDestroy() { io.shutdown(); super.onDestroy(); }
}
