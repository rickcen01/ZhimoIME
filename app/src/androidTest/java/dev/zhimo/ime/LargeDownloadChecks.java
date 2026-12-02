package dev.zhimo.ime;

import android.app.Instrumentation;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.TrafficStats;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import dev.zhimo.ime.core.Candidate;
import dev.zhimo.ime.core.CommunityLexicon;
import java.io.*;
import java.security.*;
import java.util.Collections;
import java.util.function.BooleanSupplier;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;

/** Run each phase in a fresh product process on a dedicated AVD. Downloads use the real release mirrors. */
final class LargeDownloadChecks {
    private final Instrumentation test;
    private final LargeWords store;
    private final LargePack pack;
    private final File cache, database;
    private final Context context;
    private final Activity activity;
    private final JSONObject report = new JSONObject();

    private LargeDownloadChecks(Instrumentation test) throws Exception {
        this.test = test;
        context = test.getTargetContext();
        store = LargeWords.get(context);
        pack = store.bundledManifest();
        cache = new File(context.getCacheDir(), "extended-lexicon");
        database = new File(new File(context.getNoBackupFilesDir(), "extended-lexicon"), pack.expandedDigest + ".sqlite");
        activity = test.startActivitySync(new Intent(context, HotActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    static String run(Instrumentation test, String phase) throws Exception {
        LargeDownloadChecks qa = new LargeDownloadChecks(test);
        qa.store.restore();
        switch (phase) {
            case "extended-pause": qa.pause(); break;
            case "extended-resume": qa.resume(); break;
            case "extended-restore": qa.restore(); break;
            case "extended-remove": qa.remove(); break;
            default: throw new AssertionError(phase);
        }
        return "LARGE_TRANSFER_JSON" + qa.report.put("phase", phase) + "END_LARGE_TRANSFER";
    }

    private void until(String operation, BooleanSupplier condition, int seconds) {
        long end = SystemClock.elapsedRealtime() + seconds * 1000L;
        do {
            if (condition.getAsBoolean()) return;
            SystemClock.sleep(150);
        } while (SystemClock.elapsedRealtime() < end);
        throw new AssertionError("Timed out " + operation + ": " + store.status());
    }
    private static Button button(View v, String text) {
        if (v instanceof Button && v.isShown() && v.isEnabled() && text.contentEquals(((Button) v).getText()))
            return (Button) v;
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) v;
            for (int i = 0; i < group.getChildCount(); i++) {
                Button match = button(group.getChildAt(i), text);
                if (match != null) return match;
            }
        }
        return null;
    }
    private void click(String text) {
        until("tapping " + text, () -> {
            AtomicBoolean clicked = new AtomicBoolean();
            test.runOnMainSync(() -> {
                Button found = button(activity.getWindow().getDecorView(), text);
                if (found != null) clicked.set(found.performClick());
            });
            if (clicked.get()) return true;
            // The removal confirmation lives in a separate dialog window.
            if (!text.equals("移除")) return false;
            AccessibilityNodeInfo root = test.getUiAutomation().getRootInActiveWindow();
            if (root == null) return false;
            for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText(text)) {
                if (n.getText() != null && text.contentEquals(n.getText()) && n.isClickable() && n.isEnabled()) {
                    n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId());
                    return n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                }
            }
            AccessibilityNodeInfo scrolling = scrollable(root);
            if (scrolling != null) scrolling.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
            return false;
        }, 20);
    }
    private AccessibilityNodeInfo scrollable(AccessibilityNodeInfo n) {
        if (n == null || n.isScrollable()) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo found = scrollable(n.getChild(i));
            if (found != null) return found;
        }
        return null;
    }
    private int cached() {
        File[] files = cache.listFiles((dir, name) -> name.endsWith(".part"));
        return files == null ? 0 : files.length;
    }
    private void pause() throws Exception {
        if (store.installed() != null || cached() > 0) throw new AssertionError("Use an empty dedicated AVD download");
        click("下载或继续下载扩展库");
        until("starting", store::busy, 5);
        until("receiving first part", () -> !store.busy() || cached() > 0, 180);
        if (!store.busy() || cached() == 0) throw new AssertionError(store.status());
        click("暂停下载");
        until("pausing after clicking the button", () -> !store.busy(), 40);
        if (!store.status().contains("已暂停") || store.installed() != null || cached() >= pack.sizes.length)
            throw new AssertionError("Pause did not retain an incomplete transfer: " + store.status());
        report.put("verifiedPartsRetained", cached()).put("version", pack.version).put("status", store.status());
    }
    private void resume() throws Exception {
        File first = new File(cache, pack.hashes[0] + ".part");
        long modified = first.lastModified();
        long before = TrafficStats.getUidRxBytes(context.getApplicationInfo().uid);
        int retained = cached();
        if (retained < 1 || !first.isFile()) throw new AssertionError("No verified part to resume");
        click("下载或继续下载扩展库");
        until("resuming", store::busy, 5);
        until("receiving next part", () -> cached() > retained || !store.busy(), 240);
        if (!first.isFile() || first.lastModified() != modified || cached() <= retained)
            throw new AssertionError("Cached part not reused: " + store.status());
        until("installing", () -> !store.busy(), 900);
        if (store.available() == null || store.installed() == null) throw new AssertionError(store.status());
        report.put("reusedParts", retained).put("compressedBytes", store.installed().bytes)
                .put("databaseBytes", database.length()).put("status", store.status());
        long after = TrafficStats.getUidRxBytes(context.getApplicationInfo().uid);
        if (after >= before && before >= 0) report.put("receivedNetworkBytes", after - before);
    }
    private void restore() throws Exception {
        if (store.installed() == null || store.installed().version != pack.version) throw new AssertionError(store.status());
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(database)) {
            byte[] buf = new byte[65536];
            for (int n; (n = in.read(buf)) != -1;) digest.update(buf, 0, n);
        }
        String hex = LargePack.hex(digest.digest());
        if (!pack.expandedDigest.equals(hex) || !hasTerm("baijingchangweizhi", "白颈长尾雉"))
            throw new AssertionError("Restored dictionary hash or lookup failed");
        report.put("databaseSha256", hex).put("entries", pack.entries).put("restoredWord", "白颈长尾雉");
    }
    private boolean hasTerm(String code, String target) {
        CommunityLexicon small = CommunityWords.get(context).snapshot();
        for (Candidate c : small.rank(Collections.emptyList(), code, false, "", false, Collections.emptySet(), store.available()))
            if (target.equals(c.text)) return true;
        return false;
    }
    private void remove() throws Exception {
        click("移除扩展库和下载缓存"); click("移除");
        until("removing database", () -> !database.exists() && store.installed() == null && store.available() == null && cached() == 0, 30);
        if (!hasTerm("dayuyanmoxing", "大语言模型")) throw new AssertionError("Bundled dictionary missing after removal");
        report.put("databaseRemoved", true).put("bundledWord", "大语言模型");
    }
}
