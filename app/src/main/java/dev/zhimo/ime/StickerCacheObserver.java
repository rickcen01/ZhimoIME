package dev.zhimo.ime;

import android.content.Context;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Build;
import android.os.FileObserver;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import java.io.File;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.List;
import java.util.Set;

/** Wakes the collector for writes to legacy cache directories that it successfully enumerated. */
final class StickerCacheObserver {
    private static final int MAX_DIRECTORIES = 192;
    private static final int CHANGES = FileObserver.CLOSE_WRITE | FileObserver.CREATE
            | FileObserver.MOVED_TO | FileObserver.DELETE_SELF | FileObserver.MOVE_SELF;
    private static final Map<File, FileObserver> watchers = new HashMap<>();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static Runnable pending;
    private static ContentObserver media;
    private static Context mediaContext;

    static synchronized void observeMedia(Context context) {
        if(Build.VERSION.SDK_INT<29 || media!=null) return;
        Context app=context.getApplicationContext();
        if(!StickerCacheWrites.enabled(app) || !StickerCacheWrites.hasPermission(app)) return;
        ContentObserver observer=new ContentObserver(main) {
            @Override public void onChange(boolean self,Uri uri) {
                synchronized(StickerCacheObserver.class) {
                    if(media!=this) return;
                    if(!StickerCacheWrites.enabled(app) || !StickerCacheWrites.hasPermission(app)) { clear(); return; }
                    // Filter before queuing any work. Volume and authority changes can invalidate the image index too.
                    if(uri!=null) {
                        List<String> parts=uri.getPathSegments();
                        if(parts.size()>1 && !"images".equals(parts.get(1))) return;
                    }
                    queue(app);
                }
            }
        };
        try {
            app.getContentResolver().registerContentObserver(MediaStore.AUTHORITY_URI,true,observer);
            media=observer; mediaContext=app;
        } catch(RuntimeException unavailable) { /* Scheduler and subsequent visits can retry. */ }
    }

    static synchronized void update(Context context, Set<File> directories) {
        if (!StickerCacheWrites.enabled(context) || !StickerCacheWrites.hasPermission(context)) {
            clear();
            return;
        }
        Iterator<Map.Entry<File, FileObserver>> old = watchers.entrySet().iterator();
        while (old.hasNext()) {
            Map.Entry<File, FileObserver> entry = old.next();
            if (!directories.contains(entry.getKey())) {
                entry.getValue().stopWatching();
                old.remove();
            }
        }
        Context app = context.getApplicationContext();
        for (File directory : directories) {
            if (watchers.size() >= MAX_DIRECTORIES) break;
            if (watchers.containsKey(directory)) continue;
            FileObserver observer = new FileObserver(directory.getAbsolutePath(), CHANGES) {
                @Override public void onEvent(int event, String path) {
                    synchronized (StickerCacheObserver.class) {
                        if (watchers.get(directory) != this) return;
                        if ((event & (DELETE_SELF | MOVE_SELF)) != 0) {
                            watchers.remove(directory);
                            stopWatching();
                        }
                        queue(app);
                    }
                }
            };
            watchers.put(directory, observer);
            observer.startWatching();
        }
    }

    private static void queue(Context context) {
        if (pending != null) return;
        pending = () -> {
            synchronized (StickerCacheObserver.class) { pending = null; }
            StickerFolder.refreshCacheForJob(context, null);
        };
        main.postDelayed(pending, 800);
    }

    static synchronized void clear() {
        if(media!=null) {
            try { mediaContext.getContentResolver().unregisterContentObserver(media); }
            catch(RuntimeException unavailable) { /* Provider already unavailable. */ }
            media=null; mediaContext=null;
        }
        for (FileObserver watch : watchers.values()) watch.stopWatching();
        watchers.clear();
        if (pending != null) main.removeCallbacks(pending);
        pending = null;
    }
}
