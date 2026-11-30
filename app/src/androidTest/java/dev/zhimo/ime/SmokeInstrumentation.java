package dev.zhimo.ime;

import android.app.Instrumentation;
import android.os.Bundle;
import android.content.Context;
import dev.zhimo.ime.core.*;
import java.io.*;
import java.nio.file.Files;
import java.util.*;

/** Runs only in the separately built QA APK on an isolated emulator. Never bundled in the product. */
public final class SmokeInstrumentation extends Instrumentation {
    private int passed;
    private String mode;
    private void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); passed++; }
    @Override public void onCreate(Bundle arguments) { super.onCreate(arguments); mode = arguments == null ? "" : arguments.getString("mode", ""); start(); }
    @Override public void onStart() {
        Bundle report = new Bundle();
        try {
            Context context = getTargetContext();
            if (mode.equals("benchmark")) {
                report.putString("stream", "EVALUATION_JSON\n" + Evaluation.run(context) + "\nEND_EVALUATION\n"); finish(-1, report); return;
            }
            if (mode.equals("hot-setup")) {
                Prefs local = new Prefs(context); local.put("incognito",false); local.put("hotwords",true);
                local.put("t9",false); local.put("english",false); local.put("learning",true);
                MemoryVault.get(context).clear(); HotWords.get(context).clear();
                android.content.pm.PackageManager packages = context.getPackageManager();
                check(packages.getApplicationInfo("dev.zhimo.hotwords",0).uid != context.getApplicationInfo().uid, "independent application UIDs");
                check(packages.checkPermission("android.permission.INTERNET","dev.zhimo.ime") == android.content.pm.PackageManager.PERMISSION_DENIED,
                        "keyboard cannot create network sockets");
                report.putString("stream","PASS isolated UIDs and keyboard offline"); finish(-1,report); return;
            }
            if (mode.equals("hot-reset")) {
                HotWords.get(context).clear(); new Prefs(context).put("hotwords",true);
                report.putString("stream", "PASS isolated public snapshot reset"); finish(-1,report); return;
            }
            if (mode.equals("hot-inspect")) {
                HotWords.Pack pack = HotWords.get(context).snapshot();
                check(pack.usable(System.currentTimeMillis()) && pack.source.equals(HotWords.MIRROR), "current verified public source");
                HotWords.Word first = pack.words.get(0);
                report.putString("stream", "HOT_JSON" + new org.json.JSONObject().put("count",pack.words.size()).put("source",pack.source)
                        .put("published",pack.time).put("title",first.text).put("code",first.flat) + "END_HOT");
                finish(-1,report); return;
            }
            if (mode.equals("inspect")) {
                List<MemoryEntry> items = MemoryVault.get(context).snapshot();
                StringBuilder audit = new StringBuilder("MEMORY_AUDIT\n");
                for (MemoryEntry e : items) audit.append(e.code).append('\t').append(e.text).append('\t').append(e.scope).append('\t').append(e.aliases).append('\t').append(e.uses).append('/').append(e.selectedUses).append('\n');
                report.putString("stream", audit.toString()); finish(-1, report); return;
            }
            Prefs prefs = new Prefs(context); prefs.put("t9", false); prefs.put("incognito", false); prefs.put("learning", true);
            prefs.put("english", false); prefs.put("correction", true); prefs.put("predictions", true);
            long start = System.nanoTime();
            try (NativeEngine engine = new NativeEngine()) {
                check(engine.initialize(context), "native resources load");
                report.putLong("coldStartMs", (System.nanoTime() - start) / 1_000_000);
                check(engine.hasGru(), "both real GRU models load");
                check(engine.candidates("nihao", false).stream().anyMatch(c -> c.text.equals("你好")), "nihao recall");
                check(engine.candidates("zhongguo", false).get(0).text.equals("中国"), "zhongguo top1");
                check(engine.candidates("nh", false).stream().anyMatch(c -> c.text.equals("你好")), "abbreviated pinyin recall");
                check(engine.candidates("64426", true).stream().anyMatch(c -> c.text.equals("你好")), "T9 recall");
                check(engine.candidates("xi'an", false).stream().anyMatch(c -> c.text.equals("西安")), "explicit boundary recall");
                for (Candidate c : engine.candidates("nihaoshijie", false)) check(c.consumed >= 1 && c.consumed <= 11, "candidate consumption bound");
                long[] times = new long[40];
                String[] cases = {"nihao", "woxiangqubeijing", "jintiantiqihenhao", "shurufa", "xiexie"};
                for (int i = 0; i < times.length; i++) {
                    long tick = System.nanoTime(); engine.candidates(cases[i % cases.length], false);
                    times[i] = (System.nanoTime() - tick) / 1_000_000;
                }
                Arrays.sort(times); report.putLong("decodeP50Ms", times[20]); report.putLong("decodeP95Ms", times[37]);
            }
            MemoryVault vault = MemoryVault.get(context); check(vault.clear(), "initial vault reset");
            check(vault.add("ceshi", "知墨加密验证短语", "*"), "manual memory write");
            File file = new File(context.getNoBackupFilesDir(), "memory.zmv");
            byte[] sealed = Files.readAllBytes(file.toPath());
            check(!new String(sealed, java.nio.charset.StandardCharsets.UTF_8).contains("知墨加密验证短语"), "ciphertext does not contain plaintext");
            reloadVault(); vault = MemoryVault.get(context);
            check(vault.snapshot().size() == 1 && vault.snapshot().get(0).text.equals("知墨加密验证短语"), "Keystore persistence roundtrip");
            long stale = vault.generation(); check(vault.clear(), "clear vault rotates key");
            vault.learn("beijing", "北京", "test.app", stale);
            check(vault.snapshot().isEmpty(), "queued learning cannot resurrect cleared memory");
            vault.learn("beijing", "北京", "test.app", vault.generation());
            check(vault.snapshot().size() == 1, "accepted selection learns");
            String id = vault.snapshot().get(0).id;
            vault.recordUse(id, vault.generation());
            check(vault.snapshot().size() == 1 && vault.snapshot().get(0).uses == 2, "T9/manual use updates original record without duplication");
            check(vault.remove(id) && vault.snapshot().isEmpty(), "single entry deletion");
            vault.recordUse(id, vault.generation());
            check(vault.snapshot().isEmpty(), "stale personal candidate cannot reconstruct a deleted entry");
            check(vault.add("ceshi", "测试", "*"), "tamper test setup");
            sealed = Files.readAllBytes(file.toPath()); sealed[sealed.length - 1] ^= 1; Files.write(file.toPath(), sealed);
            reloadVault(); vault = MemoryVault.get(context);
            check(!vault.healthy() && vault.snapshot().isEmpty(), "GCM tampering fails closed");
            check(vault.clear() && vault.healthy(), "explicit recovery after corruption");
            passed += DailyChecks.run(context, report);
            report.putString("stream", "PASS " + passed + " Android engine/vault assertions\n"
                    + "coldStartMs=" + report.getLong("coldStartMs") + " decodeP50Ms=" + report.getLong("decodeP50Ms")
                    + " decodeP95Ms=" + report.getLong("decodeP95Ms") + "\nfullVaultWriteMs=" + report.getLong("fullVaultWriteMs")
                    + " fullVaultRankAverageMs=" + report.getLong("fullVaultRankAverageMs") + "\n");
            report.putInt("assertions", passed); finish(-1, report);
        } catch (Throwable error) {
            report.putString("stream", "FAIL " + error.getClass().getSimpleName() + ": " + error.getMessage() + "\n"); finish(1, report);
        }
    }
    private static void reloadVault() throws Exception {
        java.lang.reflect.Field field = MemoryVault.class.getDeclaredField("instance"); field.setAccessible(true); field.set(null, null);
    }
}
