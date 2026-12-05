package dev.zhimo.hotwords;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.*;
import android.widget.*;

public final class UpdateActivity extends Activity {
    private Thread download;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (!PublicFeed.IME.equals(getCallingPackage()) ||
                getPackageManager().checkSignatures(getPackageName(), PublicFeed.IME) != PackageManager.SIGNATURE_MATCH) {
            finish(); return;
        }
        int pad = (int)(24 * getResources().getDisplayMetrics().density);
        LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL); body.setPadding(pad, pad, pad, pad);
        ScrollView scroll = new ScrollView(this); scroll.setFitsSystemWindows(true); scroll.addView(body); setContentView(scroll);
        TextView title = new TextView(this); title.setTextSize(26); title.setText("抖音热词更新"); body.addView(title);
        TextView detail = new TextView(this); detail.setPadding(0, pad, 0, pad); detail.setTextSize(16);
        detail.setText("从公开归档下载整份榜单，安装后即可离线输入。来源是 solarhell.github.io，服务器可以看到下载 IP 和时间。");
        body.addView(detail);
        Button fetch = new Button(this); fetch.setText("立即下载并应用"); body.addView(fetch);
        Switch auto = new Switch(this); auto.setText("约每 6 小时自动更新"); auto.setMinHeight(pad * 2);
        auto.setChecked(RefreshJob.enabled(this)); body.addView(auto);
        TextView status = new TextView(this); status.setTextSize(14); body.addView(status);
        auto.setOnCheckedChangeListener((v,on) -> {
            if (!RefreshJob.schedule(this,on)) { auto.setChecked(false); status.setText("系统暂未允许定时更新"); }
        });
        fetch.setOnClickListener(v -> {
            fetch.setEnabled(false); status.setText("正在下载公开榜单…");
            download = new Thread(() -> {
                try {
                    byte[] data = PublicFeed.fetch();
                    runOnUiThread(() -> { if (!isDestroyed() && !isFinishing()) { setResult(RESULT_OK,new Intent().putExtra("snapshot",data)); finish(); } });
                } catch (Exception e) { runOnUiThread(() -> {
                    if (!isDestroyed()) { fetch.setEnabled(true); status.setText("更新失败。请检查网络、系统时间或稍后重试。"); }
                }); }
            }, "public-board-download"); download.start();
        });
        Button back = new Button(this); back.setText("返回键盘设置"); body.addView(back); back.setOnClickListener(v -> finish());
    }
    @Override public void onDestroy() { if (download != null) download.interrupt(); super.onDestroy(); }
}
