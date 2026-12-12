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
    private String mode, communityCases;
    private void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); passed++; }
    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        mode = arguments == null ? "" : arguments.getString("mode", "");
        communityCases = arguments == null ? "" : arguments.getString("cases", "");
        start();
    }
    @Override public void onStart() {
        Bundle report = new Bundle();
        try {
            Context context = getTargetContext();
            if (mode.equals("forward-setup") || mode.equals("forward-verify")) {
                StickerLibrary library = StickerLibrary.get(context);
                PrivateClipboard vault = PrivateClipboard.get(context);
                if (mode.equals("forward-setup")) {
                    new Prefs(context).data.edit().putBoolean("autoStickerCapture",false).putBoolean("incognito",false).commit();
                    for (StickerLibrary.Item item : library.list()) library.remove(item.id);
                    vault.clear();
                    context.getSharedPreferences("recent-forward",0).edit().clear().commit();
                } else {
                    Set<String> expectedImages = new HashSet<>(Arrays.asList("fixture.gif","转发表情.png"));
                    for (StickerLibrary.Item item : library.list()) {
                        check(expectedImages.remove(item.name),"unexpected sticker");
                        check(Arrays.equals(Files.readAllBytes(library.file(item.id).toPath()),
                                "fixture.gif".equals(item.name) ? QaMedia.GIF : QaMedia.APNG),"exact original sticker bytes");
                    }
                    check(expectedImages.isEmpty(),"all expected stickers present");
                    Set<String> expectedFiles = new HashSet<>(Arrays.asList("paper.pdf","empty.dat","payload.qz","fixture.gif"));
                    Set<String> expectedTexts = new HashSet<>(Arrays.asList("forward-caption-qa https://example.invalid/clip","forward-inline-qa","<b>forward-html-qa</b>",
                            "https://example.invalid/zhimo-forward-qa","forward-sensitive-qa",
                            "<img src='data:image/png;base64," + android.util.Base64.encodeToString(QaMedia.APNG,android.util.Base64.NO_WRAP) + "'>"));
                    for (PrivateClipboard.Preview row : vault.page(0).rows) {
                        check(row.line.contains("敏感内容"),"masked share in private store");
                        PrivateClipboard.Entry entry = vault.entry(row.id);
                        if (entry.attachment) {
                            check(expectedFiles.remove(entry.name),"unexpected or duplicate file");
                            ByteArrayOutputStream bytes = new ByteArrayOutputStream(); vault.copyBody(row.id,bytes);
                            check(Arrays.equals(QaMedia.contents(entry.name),bytes.toByteArray()),"exact original private bytes");
                            if ("paper.pdf".equals(entry.name)) check("application/pdf".equals(entry.mime),"generic PDF correctly identified");
                        } else check(expectedTexts.remove(vault.text(row.id)),"unexpected or duplicate text");
                    }
                    check(expectedFiles.isEmpty() && expectedTexts.isEmpty(),"all files and captions preserved");
                    check(context.getSharedPreferences("recent-forward",0).getAll().isEmpty(),"diagnostic cleared");
                }
                report.putString("stream","PASS " + mode + " · " + passed + " checks"); finish(-1,report); return;
            }
            if (mode.equals("touch-response-setup") || mode.equals("touch-response-restore")
                    || mode.equals("geometry-wide-setup") || mode.equals("geometry-original-setup")) {
                Prefs prefs = new Prefs(context);
                android.content.SharedPreferences saved = context.getSharedPreferences("qa.touch.original", 0);
                String[] names = {"profile", "hand", "english", "t9", "incognito", "haptic", "feedbackStyle", "vibrationMillis", "keySound", "flickAlternate", "holdMillis", "wideKeycaps"};
                android.content.SharedPreferences.Editor edit = prefs.data.edit();
                if (mode.endsWith("-setup")) {
                    // Only write the fixture's own keys, restoring absence as well as explicit settings.
                    if (!saved.contains("active")) {
                        android.content.SharedPreferences.Editor backup = saved.edit().putBoolean("active", true);
                        Map<String, ?> before = prefs.data.getAll();
                        for (String name : names) if (before.containsKey(name))
                            backup.putString(name, new org.json.JSONArray().put(before.get(name)).toString());
                        if (!backup.commit()) throw new IOException("Cannot save test settings");
                    }
                    edit.putString("profile", "iflytek").putString("hand", "full").putBoolean("t9", false)
                            .putBoolean("english", true).putBoolean("incognito", false).putBoolean("haptic", true)
                            .remove("feedbackStyle").remove("vibrationMillis").putBoolean("keySound", false)
                            .putBoolean("flickAlternate", true).putInt("holdMillis", 700)
                            .remove("wideKeycaps");
                    if (mode.startsWith("geometry-")) {
                        prefs.resetTouch();
                        edit.putBoolean("english", false);
                        if (mode.equals("geometry-original-setup")) edit.putBoolean("wideKeycaps", false);
                    }
                } else if (saved.contains("active")) {
                    for (String name : names) {
                        edit.remove(name);
                        if (!saved.contains(name)) continue;
                        Object v = new org.json.JSONArray(saved.getString(name, "[]")).get(0);
                        if (v instanceof Boolean) edit.putBoolean(name, (Boolean)v);
                        else if (v instanceof Integer) edit.putInt(name, (Integer)v);
                        else edit.putString(name, (String)v);
                    }
                }
                if (!edit.commit()) throw new IOException("Cannot change test settings");
                if (mode.endsWith("-restore")) saved.edit().clear().commit();
                report.putString("stream", "PASS touch response fixture"); finish(-1, report); return;
            }
            if (mode.equals("light-tap-preferences")) {
                android.content.SharedPreferences fixture = context.getSharedPreferences("qa.haptic.migrations", 0);
                Context isolated = new android.content.ContextWrapper(context) {
                    @Override public android.content.SharedPreferences getSharedPreferences(String name, int flags) { return fixture; }
                };
                try {
                    fixture.edit().clear().commit();
                    Prefs fresh = new Prefs(isolated);
                    check(fresh.feedbackStyle() == Prefs.LIGHT_TAP && !fresh.sound(), "fresh silent light tap");
                    fixture.edit().putInt("feedbackStyle", Prefs.LONG_FEEDBACK).commit();
                    check(new Prefs(isolated).feedbackStyle() == Prefs.LIGHT_TAP, "automatic alpha32 long becomes light");
                    for (int ms : new int[]{40, 60, 80, 100}) {
                        fixture.edit().putInt("vibrationMillis", ms).commit();
                        Prefs previous = new Prefs(isolated);
                        check(previous.feedbackStyle() == Prefs.LONG_FEEDBACK && previous.vibrationMillis() == ms,
                                "explicit alpha32 long preserved at " + ms);
                    }
                    for (int previous = 0; previous <= 4; previous++) {
                        fixture.edit().putInt("feedbackStyle", previous).putBoolean("haptic", false)
                                .putBoolean("keySound", true).commit();
                        Prefs upgraded = new Prefs(isolated);
                        check(upgraded.feedbackStyle() == previous && !upgraded.haptic() && upgraded.sound(),
                                "explicit alpha32 style and switches preserved");
                    }
                } finally { fixture.edit().clear().commit(); }
                report.putString("stream", "PASS " + passed + " light tap preference cases"); finish(-1, report); return;
            }
            if (mode.equals("toolbar-setup") || mode.equals("toolbar-restore")) {
                Prefs prefs = new Prefs(context);
                android.content.SharedPreferences saved = context.getSharedPreferences("qa.toolbar.original", 0);
                StickerLibrary library = StickerLibrary.get(context);
                if (mode.equals("toolbar-setup")) {
                    if (!saved.contains("profile")) saved.edit().putString("profile", prefs.profile().id)
                            .putBoolean("t9", prefs.t9()).putBoolean("incognito", prefs.incognito())
                            .putBoolean("english", prefs.english()).commit();
                    byte[] gif = QaMedia.contents("fixture.gif");
                    String id = new java.math.BigInteger(1, java.security.MessageDigest.getInstance("SHA-256").digest(gif)).toString(16);
                    id = String.format(java.util.Locale.ROOT, "%64s", id).replace(' ', '0');
                    if (library.importCaptured(new ByteArrayInputStream(gif), "fixture.gif") == 1) saved.edit().putString("seed", id).commit();
                    String tile = null;
                    for (StickerLibrary.Item item : library.list()) if (item.id.equals(id)) tile = item.name;
                    check(tile != null, "GIF fixture visible");
                    prefs.data.edit().putString("profile", "zhimo").putBoolean("t9", false)
                            .putBoolean("english", false).putBoolean("incognito", false).commit();
                    report.putString("stream", "PASS toolbar-fixture " + tile);
                } else {
                    if (saved.contains("profile")) {
                        prefs.data.edit().putString("profile", saved.getString("profile", "zhimo"))
                                .putBoolean("t9", saved.getBoolean("t9", false)).putBoolean("english", saved.getBoolean("english", false))
                                .putBoolean("incognito", saved.getBoolean("incognito", false)).commit();
                        if (saved.contains("seed")) library.remove(saved.getString("seed", ""));
                        saved.edit().clear().commit();
                    }
                    report.putString("stream", "PASS restored toolbar fixture");
                }
                finish(-1, report); return;
            }
            if (mode.startsWith("extended-")) {
                report.putString("stream", LargeDownloadChecks.run(this, mode)); finish(-1, report); return;
            }
            if (mode.equals("community-storage")) {
                report.putString("stream", CommunityStorageCheck.run(context)); finish(-1, report); return;
            }
            if (mode.equals("community-live")) {
                report.putString("stream", CommunityStorageCheck.live(context)); finish(-1, report); return;
            }
            if (mode.equals("large-fixture")) {
                LargePack pack = LargeWords.get(context).bundledManifest();
                File from = new File(context.getExternalFilesDir(null), "qa-extended.sqlite");
                File dir = new File(context.getNoBackupFilesDir(), "extended-lexicon");
                if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("fixture directory unavailable");
                File dest = new File(dir, pack.expandedDigest + ".sqlite");
                if (from.length() != pack.expandedBytes) throw new IOException("fixture size mismatch");
                java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
                try (InputStream in = new java.security.DigestInputStream(new FileInputStream(from), digest)) {
                    Files.copy(in, dest.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
                byte[] hash = digest.digest();
                StringBuilder hex = new StringBuilder();
                for (byte b : hash) hex.append(String.format(java.util.Locale.ROOT, "%02x", b));
                if (!pack.expandedDigest.contentEquals(hex)) throw new IOException("fixture digest mismatch");
                Files.write(new File(dir, "installed.json").toPath(), pack.json);
                report.putString("stream", "PASS test fixture installed with bundled SHA-256 " + pack.expandedDigest);
                finish(-1, report); return;
            }
            if (mode.equals("community-ranking") || mode.equals("large-ranking")) {
                report.putString("stream", CommunityRankingChecks.run(context, communityCases, mode.equals("large-ranking")));
                finish(-1, report); return;
            }
            if (mode.equals("delete-audio-zero") || mode.equals("delete-audio-restore")) {
                android.content.SharedPreferences audio = new Prefs(context).data;
                android.content.SharedPreferences saved = context.getSharedPreferences("qa.delete.original", 0);
                if (mode.equals("delete-audio-zero")) {
                    if (!saved.contains("volume")) saved.edit().putInt("volume", audio.getInt("soundVolume", -1)).commit();
                    audio.edit().putInt("soundVolume", 0).commit();
                } else if (saved.contains("volume")) {
                    int previous = saved.getInt("volume", -1);
                    android.content.SharedPreferences.Editor change = audio.edit();
                    if (previous < 0) change.remove("soundVolume"); else change.putInt("soundVolume", previous);
                    change.commit();
                    saved.edit().clear().commit();
                }
                report.putString("stream", "PASS volume fixture " + mode); finish(-1, report); return;
            }
            if (mode.equals("delete-audio-unloaded")) {
                Context fixture = new android.content.ContextWrapper(context) {
                    @Override public android.content.SharedPreferences getSharedPreferences(String name, int flags) {
                        return context.getSharedPreferences("qa.delete.fallback", MODE_PRIVATE);
                    }
                };
                Prefs prefs = new Prefs(fixture);
                prefs.data.edit().putBoolean("keySound", true).putBoolean("systemKeySound", true).putInt("soundVolume", 35).commit();
                try {
                    DeleteAudioTrace trace = new DeleteAudioTrace(getUiAutomation(), context);
                    trace.start();
                    int requests;
                    try {
                        runOnMainSync(() -> {
                            KeyFeedback feedback = new KeyFeedback(new android.view.View(context), prefs);
                            feedback.attach();
                            try {
                                // SoundPool delivers its load callback on this looper after this call.
                                feedback.playDeleteRepeat();
                            } finally { feedback.release(); }
                        });
                    } finally { requests = trace.stop(); }
                    check(requests == 1 && trace.trackStarts == 0, "Unloaded repeat sample must use one system sound");
                    report.putString("stream", "PASS unloaded sample used one system playback request");
                } finally { prefs.data.edit().clear().commit(); }
                finish(-1, report); return;
            }
            if (mode.equals("privacy-settings")) {
                android.app.Activity activity = startActivitySync(new android.content.Intent(context, SettingsActivity.class)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
                String[] failed = {null};
                runOnMainSync(() -> {
                    Prefs prefs = new Prefs(context);
                    boolean previous = prefs.incognito();
                    try {
                        java.util.ArrayList<android.view.View> controls = new java.util.ArrayList<>();
                        activity.getWindow().getDecorView().findViewsWithText(controls, "全局隐身模式",
                                android.view.View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
                        android.widget.Switch setting = (android.widget.Switch) controls.get(0);
                        prefs.put("incognito", !previous);
                        check(setting.isChecked() != previous, "already visible setting reflects external preference changes");
                        setting.performClick();
                        check(prefs.incognito() == previous, "tapping the synchronized setting reverses the preference");
                    } catch (RuntimeException | AssertionError ex) { failed[0] = ex.toString(); }
                    finally { prefs.put("incognito", previous); activity.finish(); }
                });
                if (failed[0] != null) throw new AssertionError(failed[0]);
                report.putString("stream", "PASS global setting refreshes and reverses the current keyboard preference");
                finish(-1, report); return;
            }
            if (mode.equals("window-geometry")) {
                String[] failure = {null};
                runOnMainSync(() -> {
                    try { WindowGeometryChecks.run(context); }
                    catch (RuntimeException | AssertionError e) { failure[0] = e.toString(); }
                });
                if (failure[0] != null) throw new AssertionError(failure[0]);
                report.putString("stream", "PASS measured IME window widths, one-hand, composing, open panels and symbol pagination");
                finish(-1, report); return;
            }
            if (mode.equals("sticker-manage")) {
                report.putString("stream", StickerManagementChecks.run(this)); finish(-1, report); return;
            }
            if (mode.startsWith("sticker-cache-write-")) {
                report.putString("stream", StickerCacheWriteChecks.run(context, mode)); finish(-1, report); return;
            }
            if (mode.equals("sticker-path")) {
                report.putString("stream",StickerPathProbeChecks.run(context)); finish(-1,report); return;
            }
            if (mode.equals("sticker-shared-allowed") || mode.equals("sticker-shared-denied")) {
                report.putString("stream", StickerSharedSearchChecks.run(context, mode.endsWith("-allowed")));
                finish(-1, report); return;
            }
            if (mode.equals("copied-images-setup")) {
                new Prefs(context).data.edit().putBoolean("autoClip",true).putBoolean("clearSystemClip",true)
                        .putBoolean("sensitiveClips",true).putBoolean("incognito",false).putBoolean("autoStickerCapture",true).commit();
                PrivateClipboard.get(context).clear();
                StickerLibrary library = StickerLibrary.get(context);
                for (StickerLibrary.Item item : library.list()) library.remove(item.id);
                report.putString("stream","PASS copied image setup"); finish(-1,report); return;
            }
            if (mode.equals("copied-images-verify")) {
                report.putString("stream",CopiedImageChecks.verify(context)); finish(-1,report); return;
            }
            if (mode.equals("sticker-auto-verify")) {
                StickerLibrary lib=StickerLibrary.get(context);
                check(lib.list().size()==2,"exactly the two ordinary files, no sensitive APNG");
                Set<String> types=new HashSet<>();
                for(StickerLibrary.Item item:lib.list()) {
                    types.add(item.mime);
                    byte[] original="image/gif".equals(item.mime)?QaMedia.GIF:QaMedia.WEBP;
                    check(Arrays.equals(original,Files.readAllBytes(lib.file(item.id).toPath())),"original animated bytes");
                }
                check(types.equals(new HashSet<>(Arrays.asList("image/gif","image/webp"))),"GIF and WebP signature verified");
                report.putString("stream","PASS exact bytes of shared WebP and copied GIF; sensitive copy excluded"); finish(-1,report); return;
            }
            if (mode.equals("sticker-folder") || mode.equals("sticker-copy")) {
                report.putString("stream",mode.equals("sticker-folder")?StickerFolderChecks.run(context):AutoStickerChecks.run(context));
                finish(-1,report); return;
            }
            if (mode.equals("offline-ocr")) {
                report.putString("stream", OcrChecks.run(context)); finish(-1, report); return;
            }
            if (mode.equals("screen-saved-text")) {
                PrivateClipboard vault = PrivateClipboard.get(context);
                PrivateClipboard.Entry latest = vault.entry(null);
                String saved = vault.text(latest.id).replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
                check(saved.contains("OFFLINE2026") || saved.contains("中文识别"), "recognized screen text in private vault");
                PrivateClipboard.Page page = vault.page(0);
                check(page.count == 1 && page.rows.get(0).line.contains("敏感内容"), "one masked entry");
                report.putString("stream", "PASS selected screen text saved to private vault"); finish(-1, report); return;
            }
            if (mode.equals("verify-clipboard-clear-race")) {
                java.util.concurrent.FutureTask<Void> test = new java.util.concurrent.FutureTask<>(() -> {
                    new ClipboardChecks().verifyClearRace(context);
                    return null;
                });
                runOnMainSync(test);
                test.get();
                report.putString("stream", "PASS newer copy and revoked clear consent protected"); finish(-1, report); return;
            }
            if (mode.equals("verify-clipboard-delivery") || mode.equals("verify-clipboard-delivery-baseline")) {
                PrivateClipboard vault = PrivateClipboard.get(context);
                Set<String> expected = new HashSet<>();
                for (int i = 0; i < 8; i++) expected.add("知墨 QA " + i + "\n保留原文 😀");
                if (!mode.endsWith("-baseline")) expected.add("qa-hidden-first-copy");
                expected.add("qa-first-while-clear-denied");
                expected.add("qa-next-while-clear-denied");
                PrivateClipboard.Page page = vault.page(0);
                check(page.count == expected.size(), "one row per captured copy");
                for (PrivateClipboard.Preview row : page.rows) check(expected.remove(vault.text(row.id)), "original text matches");
                check(expected.isEmpty(), "all expected originals reopen after process restart");
                report.putString("stream", "PASS verified exact private clipboard originals"); finish(-1, report); return;
            }
            if (mode.equals("verify-missed-password")) {
                PrivateClipboard vault = PrivateClipboard.get(context);
                PrivateClipboard.Page page = vault.page(0);
                check(page.count == 1 && page.rows.get(0).line.contains("敏感内容"), "recovered password preview masked");
                check(vault.text(page.rows.get(0).id).equals("qa-missed-password"), "original fixture text saved");
                report.putString("stream", "PASS recovered password is stored once with a masked preview"); finish(-1, report); return;
            }
            if (mode.equals("update-hosts")) {
                report.putString("stream", dev.zhimo.hotwords.UpdateSourceChecks.run());
                finish(-1, report); return;
            }
            if (mode.equals("english-touch-defaults")) {
                Prefs p = new Prefs(context);
                p.resetTouch();
                check(p.data.edit().putBoolean("t9", false).putBoolean("english", false)
                        .putBoolean("englishCandidates", true).putBoolean("adaptiveTouch", true)
                        .putBoolean("adaptiveSize", true).putBoolean("correction", true)
                        .putString("hand", "full").putString("profile", "zhimo")
                        .putBoolean("incognito", false).commit(), "english and calibration defaults");
                report.putString("stream", "PASS English defaults ready"); finish(-1, report); return;
            }
            if (mode.equals("daily-defaults")) {
                Prefs p=new Prefs(context); android.content.SharedPreferences.Editor options=p.data.edit();
                for(KeyboardProfile profile:KeyboardProfile.values()) options.remove(profile.setting("candidateToolsLeft"));
                options.putBoolean("t9",false).putBoolean("english",false).putBoolean("incognito",false).putBoolean("predictions",true)
                        .putString("profile","zhimo").commit();
                report.putString("stream","PASS defaults ready");finish(-1,report);return;
            }
            if (mode.equals("t9-shortcut-seed")) {
                MemoryVault v = MemoryVault.get(context);
                check(v.clear() && v.add("zhi'mo'shu'ru'fa","知墨输入法","*"), "synthetic manual word");
                check(new Prefs(context).data.edit().putBoolean("learning",true).putBoolean("t9",false)
                        .putBoolean("english",false).putBoolean("incognito",false).commit(), "T9 fixture defaults");
                report.putString("stream","PASS T9 fixture"); finish(-1,report); return;
            }
            if (mode.equals("clipboard-seed-legacy")) {
                new ClipboardChecks().seedLegacy(context); report.putString("stream","PASS legacy clipboard seed"); finish(-1,report); return;
            }
            if (mode.equals("sticker-folder-job")) {
                report.putString("stream", StickerFolderChecks.mediaJob(context)); finish(-1, report); return;
            }
            if (mode.equals("sticker-batch-seed")) {
                StickerLibrary library=StickerLibrary.get(context);
                for(StickerLibrary.Item item:library.list()) library.remove(item.id);
                for(int i=1;i<=10;i++) {
                    String name=String.format(Locale.ROOT,"batch-%02d.gif",i);
                    check(library.importCaptured(new ByteArrayInputStream(QaMedia.contents(name)),name)==1,"seeded "+name);
                }
                report.putString("stream","PASS seeded ten distinct two-frame GIFs"); finish(-1,report); return;
            }
            if (mode.equals("sticker-tap-seed")) {
                StickerLibrary library = StickerLibrary.get(context);
                for (String name : Arrays.asList("fixture.gif", "tap-still.png")) {
                    byte[] image = QaMedia.contents(name);
                    byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(image);
                    StringBuilder id = new StringBuilder();
                    for (byte part : digest) id.append(String.format(Locale.ROOT, "%02x", part & 255));
                    library.remove(id.toString());
                    check(library.importCaptured(new ByteArrayInputStream(image), name) == 1, "seeded " + name);
                }
                report.putString("stream", "PASS seeded original GIF and static PNG for cross-UID editor checks");
                finish(-1, report); return;
            }
            if (mode.equals("sticker-reset") || mode.equals("sticker-export") || mode.equals("sticker-import")) {
                StickerLibrary lib=StickerLibrary.get(context); android.net.Uri zip=android.net.Uri.parse("content://dev.zhimo.ime.test.files/stickers.zip");
                if (mode.equals("sticker-reset")) { for (StickerLibrary.Item i:lib.list()) lib.remove(i.id); }
                else if(mode.equals("sticker-export")) lib.exportTo(zip);
                else { for(StickerLibrary.Item i:lib.list()) lib.remove(i.id); check(lib.importFrom(zip,true)==3,"imported three animated files from ZIP");
                    check(lib.importFrom(zip,true)==0,"ZIP duplicates skipped");
                    check(lib.list().size()==3,"imported library size"); }
                report.putString("stream","PASS "+mode); finish(-1,report); return;
            }
            if (mode.equals("auto-setup") || mode.equals("auto-setup-clear") || mode.equals("auto-reset")) {
                Prefs p = new Prefs(context);
                android.content.SharedPreferences.Editor setup=p.data.edit().remove("autoClip").remove("clearSystemClip").remove("sensitiveClips");
                if(mode.equals("auto-reset")) setup.putBoolean("autoClip",false).putBoolean("sensitiveClips",false);
                if(!mode.equals("auto-setup-clear")) setup.putBoolean("clearSystemClip",false);
                check(setup
                        .putBoolean("incognito", false).putBoolean("english", false).putBoolean("t9", false).commit(), "persist fixture options");
                PrivateClipboard.get(context).clear();
                report.putString("stream", "PASS clipboard fixture ready"); finish(-1, report); return;
            }
            if (mode.equals("memory-shortcuts")) {
                MemoryVault v = MemoryVault.get(context);
                check(v.clear(), "memory reset");
                String app = "dev.zhimo.ime.test";
                check(v.learn("zhong'guo'ren","zhongguoren","中国人",app,v.generation(),true) != null, "learn a three-syllable word");
                check(v.add("zhi'mo'shu'ru'fa", "知墨输入法", "*"), "manual entry");
                for (String digits : new String[]{"947","94647","94664486736"}) {
                    List<MemoryEntry> rows = v.candidates(digits,true,app,false);
                    check(Personalizer.rank(Collections.emptyList(),rows,digits,true,app,0).get(0).text.equals("中国人"),"indexed T9 " + digits);
                }
                check(v.candidates("947",true,"other.app",false).stream().noneMatch(e -> e.text.equals("中国人")), "app isolation");
                check(Personalizer.rank(Collections.emptyList(),v.candidates("96773",true,"other.app",false),
                        "96773",true,"other.app",0).get(0).text.equals("知墨输入法"),"manual T9 initials");
                check(v.page("zhimoshurufa",null,()->true).rows.size()==1 && v.page("94664486736",null,()->true).rows.size()==1,
                        "memory search with flat pinyin and T9 digits");
                check(v.clear(), "memory cleanup");
                report.putString("stream", "PASS " + passed + " encrypted shortcut assertions"); finish(-1,report); return;
            }
            if (mode.equals("clipboard-store") || mode.equals("clipboard-reopen")) {
                int count = new ClipboardChecks().run(context, mode.equals("clipboard-reopen"));
                report.putString("stream", "PASS " + count + " clipboard storage assertions\n"); finish(-1, report); return;
            }
            if (mode.equals("layouts")) {
                layoutFiles(context);
                report.putString("stream", "PASS " + passed + " layout file assertions\n"); finish(-1, report); return;
            }
            if (mode.equals("benchmark")) {
                report.putString("stream", "EVALUATION_JSON\n" + Evaluation.run(context) + "\nEND_EVALUATION\n"); finish(-1, report); return;
            }
            if (mode.equals("hot-setup")) {
                Prefs local = new Prefs(context); local.put("incognito",false); local.put("hotwords",true);
                local.put("t9",false); local.put("english",false); local.put("learning",true);
                MemoryVault.get(context).clear(); HotWords.get(context).clear();
                android.content.pm.PackageManager packages = context.getPackageManager();
                android.content.ComponentName job = new android.content.ComponentName(context, dev.zhimo.hotwords.RefreshJob.class);
                check(packages.getServiceInfo(job, 0).applicationInfo.uid == context.getApplicationInfo().uid, "hotwords are installed in the keyboard package");
                check(packages.checkPermission("android.permission.INTERNET", context.getPackageName()) == android.content.pm.PackageManager.PERMISSION_GRANTED,
                        "integrated public downloader can fetch the feed");
                report.putString("stream","PASS integrated hotwords and updater"); finish(-1,report); return;
            }
            if (mode.equals("hot-reset")) {
                HotWords.get(context).clear(); new Prefs(context).put("hotwords",true);
                report.putString("stream", "PASS isolated public snapshot reset"); finish(-1,report); return;
            }
            if (mode.equals("hot-inspect")) {
                HotWords.Pack pack = HotWords.get(context).snapshot();
                check(pack.usable(System.currentTimeMillis()) && pack.source.equals(HotWords.MIRROR), "current verified public source");
                // Probe short prefixes from this snapshot. A title that the local decoder already
                // ranks first or second correctly does not receive the third-slot badge.
                Set<String> probes = new LinkedHashSet<>();
                for (HotWords.Word word : pack.words) {
                    String[] syllables = word.units.split("'");
                    if (syllables.length >= 2) {
                        String prefix = syllables[0] + syllables[1];
                        if (prefix.length() >= 4) probes.add(prefix);
                    }
                    if (probes.size() >= 12) break;
                }
                check(!probes.isEmpty(), "board contains typeable multi-syllable topics");
                report.putString("stream", "HOT_JSON" + new org.json.JSONObject().put("count",pack.words.size()).put("source",pack.source)
                        .put("published",pack.time).put("probes",new org.json.JSONArray(probes)) + "END_HOT");
                finish(-1,report); return;
            }
            if (mode.equals("inspect")) {
                List<MemoryEntry> items = MemoryFixtures.all(MemoryVault.get(context));
                StringBuilder audit = new StringBuilder("MEMORY_AUDIT\n");
                for (MemoryEntry e : items) audit.append(e.code).append('\t').append(e.text).append('\t').append(e.scope).append('\t').append(e.aliases).append('\t').append(e.uses).append('/').append(e.selectedUses).append('\n');
                report.putString("stream", audit.toString()); finish(-1, report); return;
            }
            Prefs prefs = new Prefs(context); prefs.applyProfile(KeyboardProfile.ZHIMO);
            prefs.put("numberRow", false); prefs.hand("full"); prefs.put("t9", false); prefs.put("incognito", false); prefs.put("learning", true);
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
            File file = new File(context.getNoBackupFilesDir(), "memory-keys.zmv");
            byte[] sealed = Files.readAllBytes(file.toPath());
            check(!new String(sealed, java.nio.charset.StandardCharsets.UTF_8).contains("知墨加密验证短语"), "ciphertext does not contain plaintext");
            reloadVault(); vault = MemoryVault.get(context);
            check(MemoryFixtures.all(vault).size() == 1 && MemoryFixtures.all(vault).get(0).text.equals("知墨加密验证短语"), "Keystore persistence roundtrip");
            long stale = vault.generation(); check(vault.clear(), "clear vault rotates key");
            vault.learn("beijing", "北京", "test.app", stale);
            check(MemoryFixtures.all(vault).isEmpty(), "queued learning cannot resurrect cleared memory");
            vault.learn("beijing", "北京", "test.app", vault.generation());
            check(MemoryFixtures.all(vault).size() == 1, "accepted selection learns");
            String id = MemoryFixtures.all(vault).get(0).id;
            vault.recordUse(id, vault.generation());
            check(MemoryFixtures.all(vault).size() == 1 && MemoryFixtures.all(vault).get(0).uses == 2, "T9/manual use updates original record without duplication");
            check(vault.remove(id) && MemoryFixtures.all(vault).isEmpty(), "single entry deletion");
            vault.recordUse(id, vault.generation());
            check(MemoryFixtures.all(vault).isEmpty(), "stale personal candidate cannot reconstruct a deleted entry");
            check(vault.add("ceshi", "测试", "*"), "tamper test setup");
            sealed = Files.readAllBytes(file.toPath()); sealed[sealed.length - 1] ^= 1; Files.write(file.toPath(), sealed);
            reloadVault(); vault = MemoryVault.get(context);
            check(!vault.healthy() && MemoryFixtures.all(vault).isEmpty(), "GCM tampering fails closed");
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
    private void layoutFiles(Context context) throws Exception {
        Prefs prefs = new Prefs(new android.content.ContextWrapper(context) {
            @Override public android.content.SharedPreferences getSharedPreferences(String name, int flags) {
                return context.getSharedPreferences("qa-isolated-layouts", flags);
            }
        });
        prefs.data.edit().clear().putInt("height", 59).putBoolean("incognito", true).apply();
        check(prefs.profile() == KeyboardProfile.ZHIMO && prefs.height() == 59, "upgrade keeps previous keyboard height");
        prefs.hand("left"); prefs.put("numberRow", true); prefs.bottomSpace(10);
        for (KeyboardProfile profile : KeyboardProfile.values()) {
            prefs.applyProfile(profile);
            check(prefs.hand().equals("left") && prefs.numberRow() && prefs.bottomSpace() == 10, "shared ergonomics survive switching");
            check(prefs.keySize() == profile.keySize && prefs.candidateSize() == profile.candidateSize, "initial preset typography");
        }
        prefs.applyProfile(KeyboardProfile.WETYPE); prefs.textSize(false, 26); prefs.textSize(true, 24);
        prefs.height(62); prefs.font("medium"); prefs.put("t9", true);
        org.json.JSONObject original = LayoutConfig.export(prefs);
        check(original.length() == 11 && !original.has("incognito") && !original.has("learning"), "appearance-only export");
        org.json.JSONObject parsed = LayoutConfig.read(new ByteArrayInputStream(original.toString().getBytes("UTF-8")));
        prefs.applyProfile(KeyboardProfile.IFLYTEK); prefs.height(43); prefs.font("light");
        LayoutConfig.apply(prefs, parsed);
        check(prefs.profile() == KeyboardProfile.WETYPE && prefs.font().equals("medium") && prefs.height() == 62
                && prefs.keySize() == 26 && prefs.candidateSize() == 24 && prefs.incognito(), "layout roundtrip");
        prefs.applyProfile(KeyboardProfile.IFLYTEK);
        check(prefs.height() == 43 && prefs.font().equals("light"), "individual typography and dimensions retained");
        check(!prefs.candidateToolsLeft(), "first candidate starts the iFlytek row by default");
        org.json.JSONObject legacy = new org.json.JSONObject(original.toString()).put("zhimoKeyboard", 1);
        legacy.remove("candidateToolsLeft");
        LayoutConfig.apply(prefs, legacy);
        check(prefs.profile() == KeyboardProfile.WETYPE, "alpha09 layout import remains supported");
        org.json.JSONObject flip = new org.json.JSONObject(original.toString()).put("candidateToolsLeft", false);
        LayoutConfig.apply(prefs, flip);
        check(!prefs.candidateToolsLeft() && !LayoutConfig.export(prefs).getBoolean("candidateToolsLeft"), "candidate toolbar side round trips");
        prefs.applyProfile(KeyboardProfile.IFLYTEK);
        for (String content : new String[]{new org.json.JSONObject(original.toString()).put("candidateToolsLeft", 1).toString(), original.toString() + "oops", "[]",
                new org.json.JSONObject(original.toString()).put("learning", true).toString(),
                new org.json.JSONObject(original.toString()).put("profile", "unknown").toString(),
                new org.json.JSONObject(original.toString()).put("height", 140).toString(),
                new org.json.JSONObject(original.toString()).put("numberRow", "false").toString(),
                new org.json.JSONObject(original.toString()).put("font", "invalid").toString()}) {
            boolean rejected = false;
            try { LayoutConfig.apply(prefs, LayoutConfig.validate(content)); } catch (org.json.JSONException e) { rejected = true; }
            check(rejected && prefs.height() == 43 && prefs.incognito(), "invalid layout rejected without partial writes");
        }
        for (byte[] bad : new byte[][]{new byte[LayoutConfig.MAX_BYTES + 1], {(byte) 0xff}}) {
            boolean rejected = false;
            try { LayoutConfig.read(new ByteArrayInputStream(bad)); }
            catch (org.json.JSONException | IOException e) { rejected = true; }
            check(rejected, "oversize or malformed UTF-8 input rejected");
        }
    }
    private static void reloadVault() throws Exception {
        MemoryFixtures.restart();
    }
}
