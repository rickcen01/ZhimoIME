package dev.zhimo.ime;

import android.Manifest;
import android.app.Activity;
import android.app.KeyguardManager;
import android.app.StatusBarManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.Icon;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;

/** Opens the system's consent dialog for exactly one private screen capture. */
public final class CaptureActivity extends Activity {
    private static final int CONSENT = 48;
    private String mode;
    private boolean requesting;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable checkFinished = new Runnable() {
        @Override public void run() {
            if (!resumed) return;
            if (CaptureService.isCapturing() && CaptureFrames.pendingToken() == null) main.postDelayed(this, 250);
            else show();
        }
    };
    private boolean resumed;

    static boolean permitted(Context context) {
        KeyguardManager lock = context.getSystemService(KeyguardManager.class);
        return lock != null && !lock.isDeviceLocked() && !lock.isKeyguardLocked() && !new Prefs(context).incognito();
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if (state != null) {
            mode = state.getString("mode");
            requesting = state.getBoolean("requesting");
        }
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        show();
    }

    @Override protected void onPause() {
        resumed = false;
        main.removeCallbacks(checkFinished);
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("mode", mode);
        state.putBoolean("requesting", requesting);
    }

    private void show() {
        if (!resumed || isFinishing()) return;
        if (!permitted(this)) {
            Toast.makeText(this, "解锁设备并关闭隐身后可收录", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        String token = CaptureFrames.pendingToken();
        if (token != null) {
            startActivity(CaptureReviewActivity.intent(this, token));
            finish();
            return;
        }
        LinearLayout page = Ui.page(this);
        page.addView(Ui.text(this, "屏幕收录", 26, Ui.INK, true));
        if (CaptureService.isCapturing()) {
            Ui.gap(page, 12);
            page.addView(Ui.text(this, "正在收录。完成后可裁剪选区。", 16, Ui.MUTED, false));
            action(page, "停止并丢弃", false, () -> {
                stopService(new Intent(this, CaptureService.class));
                finish();
            });
            main.removeCallbacks(checkFinished);
            main.postDelayed(checkFinished, 500);
            return;
        }
        Ui.gap(page, 8);
        page.addView(Ui.text(this,
                "在目标应用下拉快捷设置，点「知墨屏幕收录」。本次授权后有 3 秒返回要收录的画面。完成后再点快捷开关或完成提醒，裁剪并确认。", 16, Ui.MUTED, false));
        action(page, "截取一张图片", true, () -> consent("image"));
        action(page, "录制两秒动图", false, () -> consent("animation"));
        action(page, "识别屏幕文字", false, () -> consent("text"));
        if (Build.VERSION.SDK_INT >= 33) {
            action(page, "添加快捷开关", false, this::addTile);
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                action(page, "接收完成提醒", false, () -> requestPermissions(
                        new String[]{Manifest.permission.POST_NOTIFICATIONS}, 49));
            }
        } else {
            Ui.gap(page, 12);
            page.addView(Ui.text(this, "首次使用可在系统快捷设置的编辑页面添加「知墨屏幕收录」。", 14, Ui.MUTED, false));
        }
        String message = CaptureService.takeNotice();
        if (message != null) {
            Ui.gap(page, 12);
            page.addView(Ui.text(this, message, 16, Ui.INK, true));
        }
    }

    private void action(LinearLayout page, String label, boolean primary, Runnable run) {
        Ui.gap(page, 10);
        Button button = Ui.button(this, label, primary);
        button.setFilterTouchesWhenObscured(true);
        button.setOnClickListener(v -> run.run());
        page.addView(button);
    }

    private void consent(String selected) {
        if (requesting || !permitted(this)) return;
        mode = selected;
        requesting = true;
        try {
            MediaProjectionManager manager = getSystemService(MediaProjectionManager.class);
            startActivityForResult(manager.createScreenCaptureIntent(), CONSENT);
        } catch (RuntimeException unavailable) {
            requesting = false;
            Toast.makeText(this, "此设备无法启动系统屏幕共享", Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != CONSENT) return;
        requesting = false;
        if (result != RESULT_OK || data == null || mode == null || !permitted(this)) return;
        try {
            Intent service = new Intent(this, CaptureService.class)
                    .putExtra("mode", mode).putExtra("grant", data);
            startForegroundService(service);
        } catch (RuntimeException unavailable) {
            Toast.makeText(this, "系统未能启动本次收录，请重试", Toast.LENGTH_SHORT).show();
            return;
        }
        moveTaskToBack(true);
        finish();
    }

    private void addTile() {
        if (Build.VERSION.SDK_INT < 33) return;
        StatusBarManager status = getSystemService(StatusBarManager.class);
        try {
            status.requestAddTileService(new ComponentName(this, CaptureTile.class), "知墨屏幕收录",
                    Icon.createWithResource(this, R.drawable.ic_capture_tile), getMainExecutor(), result -> {
                        if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED)
                            Toast.makeText(this, "快捷开关已添加", Toast.LENGTH_SHORT).show();
                        else if (result != StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED)
                            Toast.makeText(this, "也可在快捷设置的编辑页手动添加", Toast.LENGTH_SHORT).show();
                    });
        } catch (RuntimeException unavailable) {
            Toast.makeText(this, "请在快捷设置的编辑页手动添加", Toast.LENGTH_SHORT).show();
        }
    }
}
