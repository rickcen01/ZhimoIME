package dev.zhimo.hotwords;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.List;
import java.util.Locale;

public final class SoftwareUpdateActivity extends Activity {
    private static final int SOURCE_SETTINGS = 10, INSTALL_RESULT = 11;
    private static final int GREEN = 0xff166b5a, INK = 0xff1b2f2a, MUTED = 0xff52675d;
    private TextView status, notes;
    private ProgressBar progress;
    private Button primary, sourceButton;
    private int checkGeneration;
    private SoftwareRelease release;
    private Thread worker;
    private boolean busy, available, permissionPending;
    private int sessionId = -1;
    private String target;
    private boolean dark;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        dark = (getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(22), dp(20), dp(22), dp(32));
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(dark ? 0xff141d19 : 0xfff4f6f2);
        scroll.setFitsSystemWindows(true);
        scroll.addView(body);
        setContentView(scroll);
        Button back = new Button(this, null, android.R.attr.borderlessButtonStyle);
        back.setText("←  返回知墨"); back.setTextColor(dark ? 0xffa3d3ab : GREEN); back.setOnClickListener(v -> finish());
        body.addView(back, new LinearLayout.LayoutParams(-2, dp(48)));
        label(body, "软件更新", 28, INK, true);
        try {
            String ime = getPackageManager().getPackageInfo(PublicFeed.IME, 0).versionName;
            label(body, "当前版本  " + ime, 15, MUTED, false);
        } catch (PackageManager.NameNotFoundException absent) { finish(); return; }
        LinearLayout card = new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(12), dp(18), dp(16)); card.setBackground(shape(dark ? 0xff202c25 : Color.WHITE, 18));
        LinearLayout.LayoutParams section = new LinearLayout.LayoutParams(-1, -2); section.topMargin = dp(20);
        body.addView(card, section);
        status = label(card, "", 19, INK, true); status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        notes = label(card, "", 15, MUTED, false);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100); card.addView(progress); progress.setVisibility(View.GONE);
        primary = new Button(this); primary.setAllCaps(false); primary.setTextColor(Color.WHITE);
        primary.setBackground(shape(GREEN, 12)); primary.setMinHeight(dp(48));
        LinearLayout.LayoutParams action = new LinearLayout.LayoutParams(-1, -2); action.topMargin = dp(14); card.addView(primary, action);
        primary.setOnClickListener(v -> { if (!busy) { if (available) requestInstall(); else check(); } });
        Switch auto = new Switch(this); auto.setText("每天自动检查新版本"); auto.setTextSize(16);
        auto.setMinHeight(dp(56)); auto.setChecked(SoftwareCheckJob.enabled(this)); body.addView(auto);
        auto.setOnCheckedChangeListener((v, on) -> {
            if (!SoftwareCheckJob.schedule(this, on)) { auto.setChecked(false); status.setText("系统暂未允许自动检查"); }
        });
        sourceButton = new Button(this, null, android.R.attr.borderlessButtonStyle);
        sourceButton.setAllCaps(false); sourceButton.setMinHeight(dp(48));
        sourceButton.setTextColor(dark ? 0xffa3d3ab : GREEN); body.addView(sourceButton);
        sourceButton.setOnClickListener(v -> chooseSource());
        showSource();
        label(body, "自动模式优先连接 GitLab，遇到连接或下载失败时尝试 GitHub。指定单一来源时，自动检查和下载都只连接所选平台。", 14, MUTED, false);

        release = SoftwareRelease.cached(this);
        if (state != null && release != null) {
            sessionId = state.getInt("session", -1); target = state.getString("target");
            permissionPending = state.getBoolean("source");
            if (permissionPending || sessionId >= 0) {
                working("等待系统确认安装", false); return;
            }
        }
        check();
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private GradientDrawable shape(int color, int radius) {
        GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius)); return d;
    }
    private TextView label(LinearLayout parent, String text, int size, int color, boolean bold) {
        if (dark) color = color == INK ? 0xffe6eee9 : 0xffafbeb6;
        TextView t = new TextView(this); t.setText(text); t.setTextSize(size); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        t.setPadding(0, dp(5), 0, dp(6)); parent.addView(t); return t;
    }
    private void showSource() {
        sourceButton.setText("更新来源 · " + UpdateSource.selected(this).label);
    }
    private void chooseSource() {
        UpdateSource[] sources = UpdateSource.values();
        String[] names = new String[sources.length];
        for (int i = 0; i < sources.length; i++) names[i] = sources[i].label;
        new AlertDialog.Builder(this).setTitle("更新来源")
                .setSingleChoiceItems(names, UpdateSource.selected(this).ordinal(), (dialog, index) -> {
                    dialog.dismiss();
                    if (sources[index] == UpdateSource.selected(this)) return;
                    sources[index].select(this); showSource();
                    if (worker != null) worker.interrupt();
                    release = SoftwareRelease.cached(this);
                    check();
                }).setNegativeButton("取消", null).show();
    }
    private boolean alive() { return !isFinishing() && !isDestroyed(); }
    private void working(String text, boolean bar) {
        busy = true; sourceButton.setEnabled(false); status.setText(text); primary.setEnabled(false); primary.setText("请稍候");
        progress.setVisibility(bar ? View.VISIBLE : View.GONE); progress.setProgress(0);
    }
    private void ready(String problem) {
        busy = false; sourceButton.setEnabled(true);
        available = false;
        List<SoftwareRelease.Item> items = java.util.Collections.emptyList();
        try { if (release != null) items = release.pending(this); }
        catch (PackageManager.NameNotFoundException e) { problem = "无法读取知墨的安装版本"; }
        available = !items.isEmpty();
        progress.setVisibility(View.GONE); primary.setEnabled(true);
        primary.setText(available ? "一键更新" : "重新检查");
        status.setText(problem != null ? problem : available ? "发现新版  " + release.version : "已是最新版本");
        if (available) {
            long bytes = 0; for (SoftwareRelease.Item item : items) bytes += item.size;
            notes.setText(String.format(Locale.ROOT, "下载大小  %.1f MiB", bytes / 1048576.0) + "\n\n" + release.notes);
        } else notes.setText(problem == null ? "已是最新版本，热词与软件更新已内置在知墨。" : "请检查网络连接后重试。");
    }
    private void check() {
        final UpdateSource mode = UpdateSource.selected(this);
        final int generation = ++checkGeneration;
        working("正在检查版本…", false); notes.setText("");
        sourceButton.setEnabled(true);
        worker = new Thread(() -> {
            try {
                SoftwareRelease result = SoftwareRelease.check(this, mode);
                runOnUiThread(() -> { if (alive() && generation == checkGeneration) { release = result; ready(null); } });
            } catch (Exception e) {
                runOnUiThread(() -> { if (alive() && generation == checkGeneration) ready("暂时无法检查更新，可切换来源后重试"); });
            }
        }, "zhimo-release-check");
        worker.start();
    }
    private void requestInstall() {
        if (getPackageManager().canRequestPackageInstalls()) { next(); return; }
        permissionPending = true; working("首次更新需要允许此来源安装应用", false);
        try {
            startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName())), SOURCE_SETTINGS);
        } catch (ActivityNotFoundException e) {
            permissionPending = false; ready("请在系统设置中允许知墨安装应用");
        }
    }
    private void next() {
        final SoftwareRelease.Item item;
        try {
            List<SoftwareRelease.Item> remaining = release.pending(this);
            if (remaining.isEmpty()) { ready(null); return; }
            item = remaining.get(0);
        } catch (PackageManager.NameNotFoundException e) { ready("无法读取知墨的安装版本"); return; }
        final UpdateSource mode = UpdateSource.selected(this);
        working("正在下载并校验" + item.label(), true);
        worker = new Thread(() -> {
            try {
                int[] last = {-1};
                File apk = release.download(this, item, mode, bytes -> {
                    int percent = (int) (bytes * 100 / item.size);
                    if (percent != last[0]) {
                        last[0] = percent;
                        runOnUiThread(() -> { if (alive()) progress.setProgress(percent); });
                    }
                });
                final int id = SoftwareInstaller.stage(this, release, item, apk);
                runOnUiThread(() -> commit(id, item));
            } catch (Exception e) {
                String reason = e.getMessage();
                String message = reason != null && (reason.startsWith("安装包") || reason.equals("空间不足"))
                        ? reason : "下载失败，请检查网络和可用空间后重试";
                runOnUiThread(() -> { if (alive()) ready(message); });
            }
        }, "zhimo-release-install");
        worker.start();
    }
    private void commit(int id, SoftwareRelease.Item item) {
        PackageInstaller installer = getPackageManager().getPackageInstaller();
        if (!alive()) { installer.abandonSession(id); return; }
        try (PackageInstaller.Session session = installer.openSession(id)) {
            Intent result = new Intent(this, SoftwareUpdateActivity.class);
            int flags = PendingIntent.FLAG_CANCEL_CURRENT;
            if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
            PendingIntent callback = createPendingResult(INSTALL_RESULT, result, flags);
            if (callback == null) throw new IllegalStateException();
            sessionId = id; target = item.pkg;
            working("等待系统确认更新" + item.label(), false);
            session.commit(callback.getIntentSender());
        } catch (Exception e) {
            try { installer.abandonSession(id); } catch (RuntimeException ignored) { }
            sessionId = -1; ready("暂时无法启动系统安装，请重试");
        }
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == SOURCE_SETTINGS && permissionPending) {
            permissionPending = false;
            if (getPackageManager().canRequestPackageInstalls()) next();
            else ready("尚未允许此来源安装应用");
        } else if (request == INSTALL_RESULT && data != null && sessionId >= 0
                && data.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1) == sessionId) {
            int status = data.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = data.getParcelableExtra(Intent.EXTRA_INTENT);
                try {
                    if (confirm == null) throw new ActivityNotFoundException();
                    startActivity(confirm);
                } catch (ActivityNotFoundException e) { sessionId = -1; ready("系统安装确认页不可用"); }
            } else if (status == PackageInstaller.STATUS_SUCCESS) {
                sessionId = -1; next();
            } else {
                sessionId = -1;
                ready(status == PackageInstaller.STATUS_FAILURE_ABORTED ? "已取消安装，可稍后继续" : "系统未完成安装，请重试");
            }
        }
    }
    @Override protected void onResume() {
        super.onResume();
        if (permissionPending && getPackageManager().canRequestPackageInstalls()) {
            permissionPending = false; next(); return;
        }
        if (sessionId < 0 || target == null || release == null) return;
        try {
            if (SoftwareRelease.code(getPackageManager().getPackageInfo(target, 0)) >= release.code) {
                sessionId = -1; next();
            } else if (getPackageManager().getPackageInstaller().getSessionInfo(sessionId) == null) {
                sessionId = -1; ready("安装未完成，可继续更新");
            }
        } catch (PackageManager.NameNotFoundException ignored) { }
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("session", sessionId); out.putString("target", target); out.putBoolean("source", permissionPending);
    }
    @Override protected void onDestroy() {
        if (worker != null) worker.interrupt();
        super.onDestroy();
    }
}
