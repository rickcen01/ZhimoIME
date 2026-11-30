package dev.zhimo.ime;

import android.content.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

public final class HotReceiver extends BroadcastReceiver {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    static HotWords.Pack install(Context context, byte[] bytes, boolean online) throws Exception {
        HotWords.Pack pack = HotWords.get(context).install(bytes, online, System.currentTimeMillis());
        new Prefs(context).data.edit().putLong("hotRevision", System.nanoTime()).apply();
        return pack;
    }
    @Override public void onReceive(Context context, Intent intent) {
        if (!"dev.zhimo.ime.PUBLIC_SNAPSHOT".equals(intent.getAction()) || !new Prefs(context).hotwords()) return;
        byte[] bytes = intent.getByteArrayExtra("snapshot");
        if (bytes == null || bytes.length > HotWords.MAX_BYTES) return;
        PendingResult result = goAsync();
        IO.execute(() -> {
            try { if (new Prefs(context).hotwords()) install(context, bytes, true); }
            catch (Exception ignored) { /* Keep the previous validated snapshot. */ }
            finally { result.finish(); }
        });
    }
}
