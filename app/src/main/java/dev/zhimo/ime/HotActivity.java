package dev.zhimo.ime;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.widget.*;
import java.io.InputStream;
import java.text.DateFormat;
import java.util.Date;
import java.util.concurrent.*;

public final class HotActivity extends Activity {
    private static final int PICK = 1, UPDATE = 2;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private TextView status, message, communityStatus;
    private Button communityUpdate;
    private LargeWordsPanel large;
    private Prefs prefs;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state); prefs = new Prefs(this);
        LinearLayout body = Ui.page(this);
        Button back = Ui.button(this, "←  返回知墨", false); body.addView(back); back.setOnClickListener(v -> finish());
        Ui.gap(body, 16); body.addView(Ui.text(this, "热词词库", 28, Ui.INK, true));
        Ui.gap(body, 16); body.addView(Ui.text(this, "社区拼音词库", 20, Ui.INK, true));
        communityStatus = Ui.text(this, "正在读取本机版本…", 14, Ui.MUTED, false); body.addView(communityStatus);
        Switch community = new Switch(this); community.setText("使用社区词库选词和纠错");
        community.setChecked(prefs.communityWords()); body.addView(community);
        community.setOnCheckedChangeListener((v, on) -> prefs.put("communityWords", on));
        Ui.gap(body, 8); communityUpdate = Ui.button(this, "检查社区词库更新", true); body.addView(communityUpdate);
        communityUpdate.setOnClickListener(v -> {
            communityUpdate.setEnabled(false); communityStatus.setText("正在检查词库版本…");
            io.execute(() -> {
                String note;
                try { note = CommunityWords.get(this).update() ? "已应用新版" : "未发现更新"; }
                catch (Exception unavailable) { note = "检查失败，继续使用本机版本"; }
                showCommunity(note);
            });
        });
        Switch weekly = new Switch(this); weekly.setText("每周检查社区词库和已启用的扩展库");
        weekly.setChecked(CommunityJob.enabled(this)); body.addView(weekly);
        weekly.setOnCheckedChangeListener((v, on) -> {
            if (!CommunityJob.schedule(this, on)) {
                weekly.setChecked(false); communityStatus.setText("系统暂未允许定时更新");
            }
        });
        body.addView(Ui.text(this, "内置万象社区词库。更新只从知墨的 GitHub 或 GitLab 下载公开词表，拼音和选词记录留在手机上。", 13, Ui.MUTED, false));
        large = new LargeWordsPanel(this, body, io);
        Ui.gap(body, 20); body.addView(Ui.text(this, "抖音热榜与自选热词", 20, Ui.INK, true));
        Ui.gap(body, 12); status = Ui.text(this, "", 15, Ui.INK, false); body.addView(status);
        Ui.gap(body, 12); Switch enabled = new Switch(this); enabled.setText("显示热词候选"); enabled.setChecked(prefs.hotwords());
        body.addView(enabled); enabled.setOnCheckedChangeListener((v, value) -> prefs.put("hotwords", value));
        Ui.gap(body, 8); body.addView(Ui.text(this, "全拼、简拼和九宫格都能匹配已下载的榜单。前两项保留常规候选，第三项可显示一条匹配的热榜词。两天后收紧匹配，七天后停止推荐。", 14, Ui.MUTED, false));
        Ui.gap(body, 16); Button update = Ui.button(this, "联网更新抖音热词", true); body.addView(update);
        update.setOnClickListener(v -> openUpdater()); Ui.gap(body, 8);
        body.addView(Ui.text(this, "知墨按需下载整份公开热榜。词表来源可见下载 IP 和时间。更新请求不含输入、记忆或设备标识。", 13, Ui.MUTED, false));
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
    @Override public void onResume() { super.onResume(); large.resume(); io.execute(() -> { show(null); showCommunity(null); }); }
    @Override public void onPause() { large.pause(); super.onPause(); }
    private void showCommunity(String note) {
        CommunityWords.Metadata meta = CommunityWords.get(this).metadata();
        String summary = meta == null ? "本机词库暂不可用" : "万象  ·  " + meta.entries + " 条  ·  " + meta.date;
        final String label = note == null ? summary : summary + "\n" + note;
        runOnUiThread(() -> {
            if (!isDestroyed()) { communityStatus.setText(label); communityUpdate.setEnabled(true); }
        });
    }
    private void openUpdater() {
        startActivityForResult(new Intent(this, dev.zhimo.hotwords.UpdateActivity.class), UPDATE);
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
