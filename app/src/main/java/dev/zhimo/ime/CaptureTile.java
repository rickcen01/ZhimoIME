package dev.zhimo.ime;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** System quick settings entry. The user launches an explicit capture or reviews a pending one. */
public final class CaptureTile extends TileService {
    @Override public void onStartListening() {
        super.onStartListening();
        Tile tile = getQsTile();
        if (tile == null) return;
        boolean recording = CaptureService.isCapturing();
        boolean ready = !isLocked() && CaptureFrames.pendingToken() != null;
        tile.setState(recording ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        if (Build.VERSION.SDK_INT >= 29) tile.setSubtitle(recording ? "正在收录" : ready ? "待裁剪" : "选取屏幕内容");
        tile.updateTile();
    }
    @Override public void onClick() {
        super.onClick();
        Runnable open = () -> {
            Intent intent = new Intent(this, CaptureActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            if (Build.VERSION.SDK_INT >= 34) {
                PendingIntent pending = PendingIntent.getActivity(this, 612, intent,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                startActivityAndCollapse(pending);
            } else openLegacy(intent);
        };
        if (isLocked()) unlockAndRun(open); else open.run();
    }

    // Android 8–13 do not have the PendingIntent overload.
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    private void openLegacy(Intent intent) {
        startActivityAndCollapse(intent);
    }
}
