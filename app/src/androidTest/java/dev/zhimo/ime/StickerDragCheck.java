package dev.zhimo.ime;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** Exercises Android's drag dispatcher across two application UIDs on a single display. */
public final class StickerDragCheck extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        Bundle result = new Bundle();
        Context ctx = getTargetContext();
        StickerLibrary library = StickerLibrary.get(ctx);
        UUID id = UUID.randomUUID();
        Uri uri = StickerDragSource.uri(id);
        String name = "drag-" + id + ".gif";
        String imported = null;
        int code = Activity.RESULT_CANCELED;
        try {
            require(!new Prefs(ctx).incognito(), "Turn off incognito for the receiving activity");
            require(!hasGrant(ctx, uri), "Unexpected pre-existing URI grant");
            Activity target = startActivitySync(new Intent(ctx, StickerActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
            waitForIdleSync();
            Rect grid = new Rect();
            runOnMainSync(() -> {
                View view = findGrid(target.getWindow().getDecorView());
                require(view != null, "Sticker grid not found");
                int[] pos = new int[2]; view.getLocationOnScreen(pos);
                grid.set(pos[0], pos[1], pos[0] + view.getWidth(), pos[1] + view.getHeight());
                Intent source = new Intent().setClassName("dev.zhimo.ime.test", StickerDragSource.class.getName())
                        .putExtra("id", id.toString());
                target.startActivity(source);
            });
            Rect source = waitForSource();
            require(!grid.isEmpty() && !source.contains(grid.centerX(), grid.centerY()), "Source overlaps drop location");
            drag(source.centerX(), source.centerY(), grid.centerX(), grid.centerY());
            long until = SystemClock.uptimeMillis() + 6500;
            do {
                for (StickerLibrary.Item item : library.list()) if (name.equals(item.name)) imported = item.id;
                if (imported != null) break;
                SystemClock.sleep(75);
            } while (SystemClock.uptimeMillis() < until);
            require(imported != null, "Android drag did not import " + name + " from " + source + " to " + grid);
            require(Arrays.equals(StickerDragSource.bytes(id), Files.readAllBytes(library.file(imported).toPath())),
                    "Imported GIF changed");
            until = SystemClock.uptimeMillis() + 2000;
            while (hasGrant(ctx, uri) && SystemClock.uptimeMillis() < until) SystemClock.sleep(50);
            require(!hasGrant(ctx, uri), "Drag URI still granted after import");
            result.putString("stream", "PASS Cross-UID global drag imported a byte-identical two-frame GIF and released its read grant\n");
            code = Activity.RESULT_OK;
        } catch (Throwable failure) {
            result.putString("stream", android.util.Log.getStackTraceString(failure));
        } finally {
            if (imported != null) try { library.remove(imported); } catch (Exception ignored) {}
            finish(code, result);
        }
    }

    private static boolean hasGrant(Context ctx, Uri uri) {
        return ctx.checkUriPermission(uri, android.os.Process.myPid(), android.os.Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED;
    }
    private static View findGrid(View view) {
        if (view instanceof StickerGrid) return view;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            View found = findGrid(group.getChildAt(i));
            if (found != null) return found;
        }
        return null;
    }
    private Rect waitForSource() {
        long until = SystemClock.uptimeMillis() + 5000;
        do {
            AccessibilityNodeInfo root = getUiAutomation().getRootInActiveWindow();
            if (root != null) {
                List<AccessibilityNodeInfo> hits = root.findAccessibilityNodeInfosByText(StickerDragSource.LABEL);
                if (!hits.isEmpty()) {
                    Rect bounds = new Rect(); hits.get(0).getBoundsInScreen(bounds);
                    if (!bounds.isEmpty()) return bounds;
                }
            }
            SystemClock.sleep(100);
        } while (SystemClock.uptimeMillis() < until);
        throw new AssertionError("External drag source did not appear");
    }
    private void drag(float fromX, float fromY, float toX, float toY) {
        long down = SystemClock.uptimeMillis();
        touch(down, MotionEvent.ACTION_DOWN, fromX, fromY);
        SystemClock.sleep(ViewConfiguration.getLongPressTimeout() + 250);
        for (int i = 1; i <= 18; i++) {
            float t = i / 18f;
            touch(down, MotionEvent.ACTION_MOVE, fromX + t * (toX - fromX), fromY + t * (toY - fromY));
            SystemClock.sleep(16);
        }
        SystemClock.sleep(150);
        touch(down, MotionEvent.ACTION_UP, toX, toY);
    }
    private void touch(long down, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try { require(getUiAutomation().injectInputEvent(event, true), "Pointer injection failed"); }
        finally { event.recycle(); }
    }
    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
