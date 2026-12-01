package dev.zhimo.ime;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.WindowManager;
import java.nio.ByteBuffer;
import java.util.ArrayList;

/** Holds a fresh, consented projection just long enough to acquire the requested frames. */
public final class CaptureService extends Service {
    private static final String CHANNEL = "screen-capture";
    private static final String STOP = "dev.zhimo.ime.STOP_CAPTURE";
    private static final int ACTIVE = 610, REVIEW = 611;
    private static final int FRAME_MS = 180, ANIMATION_FRAMES = 12;
    private static volatile boolean active;
    private static String notice;
    private NotificationManager notifications;
    private HandlerThread thread;
    private Handler worker;
    private volatile boolean cancelled;
    // The fields below are owned by the capture worker.
    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private Image latest;
    private ByteBuffer packed;
    private final ArrayList<Bitmap> frames = new ArrayList<>();
    private boolean done, visible = true;
    private int width, height, density;
    private String mode;
    private long firstFrame;

    static boolean isCapturing() { return active; }
    static void dismissReviewNotification(Context context) {
        context.getSystemService(NotificationManager.class).cancel(REVIEW);
    }
    static synchronized String takeNotice() { String text = notice; notice = null; return text; }
    private static synchronized void setNotice(String message) { notice = message; }

    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { cancel(); }
    };
    private final MediaProjection.Callback callback = new MediaProjection.Callback() {
        @Override public void onStop() { finish(null, "系统已结束屏幕共享"); }
        @Override public void onCapturedContentResize(int w, int h) {
            if (done || cancelled || display == null || w <= 0 || h <= 0) return;
            try { configure(w, h); }
            catch (RuntimeException | OutOfMemoryError unavailable) { finish(null, "屏幕尺寸改变，请重新收录"); }
        }
        @Override public void onCapturedContentVisibilityChanged(boolean isVisible) {
            visible = isVisible;
            if (!visible) { closeLatest(); clearFrames(); }
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(CHANNEL, "屏幕收录", NotificationManager.IMPORTANCE_LOW));
        thread = new HandlerThread("zhimo-screen-capture");
        thread.start();
        worker = new Handler(thread.getLooper());
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenOff, filter, RECEIVER_NOT_EXPORTED);
        else registerReceiver(screenOff, filter);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || STOP.equals(intent.getAction())) {
            cancel();
            return START_NOT_STICKY;
        }
        if (active) return START_NOT_STICKY;
        String requested = intent.getStringExtra("mode");
        boolean animation = "animation".equals(requested);
        Intent grant = intent.getParcelableExtra("grant");
        try {
            PendingIntent stop = PendingIntent.getService(this, ACTIVE, new Intent(this, CaptureService.class).setAction(STOP),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            Notification.Builder builder = notification(animation ? "准备录制两秒动图" : "准备截取一帧",
                    "3 秒后收录，点停止可丢弃本次内容").setOngoing(true)
                    .addAction(new Notification.Action.Builder(null, "停止", stop).build());
            if (Build.VERSION.SDK_INT >= 31) builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
            if (Build.VERSION.SDK_INT >= 29)
                startForeground(ACTIVE, builder.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
            else startForeground(ACTIVE, builder.build());
            if ((!animation && !"image".equals(requested) && !"text".equals(requested)) ||
                    grant == null || !CaptureActivity.permitted(this)) { cancel(); return START_NOT_STICKY; }
            notifications.cancel(REVIEW);
            active = true;
            setNotice(null);
            worker.post(() -> begin(grant, requested));
        } catch (RuntimeException denied) {
            setNotice("系统未允许本次屏幕共享");
            cancel();
        }
        return START_NOT_STICKY;
    }

    private Notification.Builder notification(String title, String body) {
        return new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_capture_tile)
                .setContentTitle(title).setContentText(body).setOnlyAlertOnce(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE);
    }

    private void begin(Intent grant, String requested) {
        if (cancelled) return;
        mode = requested;
        try {
            projection = getSystemService(MediaProjectionManager.class).getMediaProjection(Activity.RESULT_OK, grant);
            if (projection == null) { finish(null, "系统未允许本次屏幕共享"); return; }
            projection.registerCallback(callback, worker);
            worker.postDelayed(this::openDisplay, 3000);
            worker.postDelayed(() -> finish(null, "未收到完整画面，请回到目标应用重试"), 11000);
        } catch (RuntimeException denied) { finish(null, "本次屏幕共享已失效，请重新授权"); }
    }

    private void openDisplay() {
        if (done || cancelled) return;
        if (!CaptureActivity.permitted(this)) { finish(null, "锁屏或隐身已取消收录"); return; }
        try {
            Display screen = getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
            if (screen == null) throw new IllegalStateException("Display unavailable");
            density = getResources().getConfiguration().densityDpi;
            if (Build.VERSION.SDK_INT >= 30) {
                Context visual = createDisplayContext(screen).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION, null);
                Rect bounds = visual.getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds();
                configure(bounds.width(), bounds.height());
            } else {
                DisplayMetrics metrics = new DisplayMetrics();
                screen.getRealMetrics(metrics);
                configure(metrics.widthPixels, metrics.heightPixels);
            }
            worker.post(this::sample);
        } catch (RuntimeException | OutOfMemoryError unavailable) { finish(null, "无法创建本次收录画面"); }
    }

    private void configure(int sourceWidth, int sourceHeight) {
        int edge = "animation".equals(mode) ? 740 : 2200;
        float scale = Math.min(1f, (float)edge / Math.max(sourceWidth, sourceHeight));
        int w = Math.max(1, Math.round(sourceWidth * scale)), h = Math.max(1, Math.round(sourceHeight * scale));
        if (w == width && h == height && reader != null) return;
        clearFrames();
        closeLatest();
        ImageReader previous = reader;
        reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3);
        width = w; height = h; packed = null;
        reader.setOnImageAvailableListener(source -> {
            if (source != reader || done || cancelled) return;
            try {
                Image next = source.acquireLatestImage();
                if (next == null) return;
                closeLatest();
                if (visible) latest = next; else next.close();
            } catch (IllegalStateException closed) { finish(null, "画面读取已中断"); }
        }, worker);
        try {
            if (display == null) {
                display = projection.createVirtualDisplay("知墨屏幕收录", w, h, density,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, worker);
                if (display == null) throw new IllegalStateException("Display unavailable");
            } else {
                display.resize(w, h, density);
                display.setSurface(reader.getSurface());
            }
        } finally { if (previous != null) previous.close(); }
    }

    private void sample() {
        if (done || cancelled) return;
        if (!CaptureActivity.permitted(this)) { finish(null, "锁屏或隐身已取消收录"); return; }
        if (!visible || latest == null) { worker.postDelayed(this::sample, 50); return; }
        try {
            if (frames.isEmpty()) firstFrame = SystemClock.uptimeMillis();
            frames.add(copyPixels(latest));
            if (frames.size() == ("animation".equals(mode) ? ANIMATION_FRAMES : 1)) {
                if (cancelled || !CaptureActivity.permitted(this)) { finish(null, "本次收录已取消"); return; }
                String token = CaptureFrames.put(new ArrayList<>(frames), FRAME_MS, mode);
                frames.clear(); // Ownership transferred to the expiring review session.
                finish(token, null);
            } else {
                // Under load skip the wait, never let an overloaded device capture indefinitely.
                worker.postAtTime(this::sample, Math.max(SystemClock.uptimeMillis() + 1,
                        firstFrame + (long)frames.size() * FRAME_MS));
            }
        } catch (RuntimeException | OutOfMemoryError invalid) { finish(null, "可用内存或画面不足，未能完成收录"); }
    }

    private Bitmap copyPixels(Image image) {
        Image.Plane plane = image.getPlanes()[0];
        ByteBuffer pixels = plane.getBuffer().duplicate();
        int row = width * 4, stride = plane.getRowStride(), origin = pixels.position();
        if (plane.getPixelStride() != 4 || stride < row || (long)origin + (long)(height-1)*stride + row > pixels.limit())
            throw new IllegalStateException("Unsupported pixel layout");
        if (stride != row) {
            if (packed == null) packed = ByteBuffer.allocateDirect(row * height);
            packed.clear();
            for (int y=0; y<height; y++) {
                int start = origin + y * stride;
                pixels.limit(start + row); pixels.position(start);
                packed.put(pixels);
            }
            packed.flip();
            pixels = packed;
        }
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.copyPixelsFromBuffer(pixels);
        return bitmap;
    }

    private void closeLatest() { if (latest != null) { latest.close(); latest = null; } }
    private void clearFrames() { for (Bitmap b : frames) b.recycle(); frames.clear(); }
    private void release() {
        if (display != null) { display.release(); display = null; }
        closeLatest();
        if (reader != null) { reader.close(); reader = null; }
        if (projection != null) {
            projection.unregisterCallback(callback);
            try { projection.stop(); }
            catch (RuntimeException alreadyStopped) { /* System can revoke the token concurrently. */ }
            projection = null;
        }
        packed = null;
        clearFrames();
    }

    private void finish(String token, String reason) {
        if (done) return;
        done = true;
        try {
            release();
            if (token != null && (cancelled || !CaptureActivity.permitted(this))) {
                CaptureFrames.discard(token);
                token = null;
            }
            if (reason != null) setNotice(reason);
            if (token != null && (Build.VERSION.SDK_INT < 33 ||
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)) {
                Intent review = CaptureReviewActivity.intent(this, token).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                PendingIntent open = PendingIntent.getActivity(this, REVIEW, review,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
                notifications.notify(REVIEW, notification("屏幕收录已就绪", "点此裁剪或确认保存")
                        .setContentIntent(open).setAutoCancel(true).setTimeoutAfter(180000).build());
            }
        } finally { stopSelf(); }
    }
    private void cancel() { cancelled = true; stopSelf(); }

    @Override public void onDestroy() {
        cancelled = true;
        unregisterReceiver(screenOff);
        worker.removeCallbacksAndMessages(null);
        worker.post(() -> {
            if (!done) { done = true; release(); }
            thread.quitSafely();
        });
        active = false;
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
