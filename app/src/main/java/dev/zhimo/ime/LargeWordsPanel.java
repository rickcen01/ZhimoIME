package dev.zhimo.ime;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.widget.*;
import java.util.Locale;
import java.util.concurrent.Executor;

final class LargeWordsPanel {
    private final Activity activity;
    private final Executor io;
    private final LargeWords store;
    private final TextView summary, progress;
    private final Button download, remove;
    private final Switch enabled;
    private final Handler main = new Handler(Looper.getMainLooper());
    private LargePack bundled;
    private boolean visible, loaded;
    private final Runnable poll = this::render;

    LargeWordsPanel(Activity activity, LinearLayout body, Executor io) {
        this.activity = activity; this.io = io; store = LargeWords.get(activity);
        Ui.gap(body, 16); body.addView(Ui.text(activity, "百万词条扩展库", 20, Ui.INK, true));
        summary = Ui.text(activity, "正在读取本机词库信息…", 14, Ui.MUTED, false); body.addView(summary);
        Ui.gap(body, 6); download = Ui.button(activity, "下载扩展词库", true); body.addView(download);
        download.setEnabled(false);
        download.setOnClickListener(v -> {
            if (store.busy()) store.cancel(); else store.startUpdate();
            render();
        });
        progress = Ui.text(activity, "", 13, Ui.MUTED, false); body.addView(progress);
        enabled = new Switch(activity); enabled.setText("输入时使用扩展词库");
        Prefs prefs = new Prefs(activity); enabled.setChecked(prefs.largeWords()); body.addView(enabled);
        enabled.setOnCheckedChangeListener((v, on) -> prefs.put("largeWords", on));
        remove = Ui.button(activity, "移除扩展库和下载缓存", false); body.addView(remove);
        remove.setOnClickListener(v -> new AlertDialog.Builder(activity).setTitle("移除扩展词库和下载缓存？")
                .setMessage("释放扩展词库占用的存储空间。内置词库与个人记忆可继续使用。")
                .setNegativeButton("取消", null).setPositiveButton("移除", (d,w) -> io.execute(() -> {
                    store.remove(); main.post(this::render);
                })).show());
    }
    void resume() {
        visible = true;
        io.execute(() -> {
            store.restore(); LargePack manifest = null;
            try { manifest = store.bundledManifest(); } catch (Exception invalid) { /* Online metadata can recover. */ }
            LargePack value = manifest;
            main.post(() -> { bundled = value; loaded = true; render(); });
        });
    }
    void pause() { visible = false; main.removeCallbacks(poll); }
    private void render() {
        main.removeCallbacks(poll);
        if (!visible || activity.isDestroyed()) return;
        LargePack current = store.installed(), info = current == null ? bundled : current;
        boolean busy = store.busy();
        if (info != null) {
            String text = String.format(Locale.CHINA, "%s  ·  %,d 个词语  ·  %s\n下载 %.1f MiB，安装后 %.1f MiB。%s",
                    current == null ? "可选下载" : "已安装", info.uniqueWords, info.date, info.bytes / 1048576.0,
                    info.expandedBytes / 1048576.0, current == null ? "解压时需同时容纳下载文件和索引。" : "选词在本机完成。");
            summary.setText(text);
        }
        download.setText(store.pausing() ? "正在暂停…" : busy ? "暂停下载" : current == null ? "下载或继续下载扩展库" : "检查扩展库更新");
        download.setEnabled(loaded && !store.pausing());
        progress.setText(store.status());
        progress.setVisibility(store.status().isEmpty() ? android.view.View.GONE : android.view.View.VISIBLE);
        enabled.setVisibility(current == null ? android.view.View.GONE : android.view.View.VISIBLE);
        remove.setVisibility(current != null || store.hasCachedParts() ? android.view.View.VISIBLE : android.view.View.GONE);
        remove.setEnabled(!busy);
        if (busy) main.postDelayed(poll, 450);
    }
}
