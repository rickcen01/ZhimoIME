package dev.zhimo.ime;

import android.content.Context;
import android.os.Bundle;
import dev.zhimo.ime.core.*;
import java.io.*;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.*;
import java.util.concurrent.*;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;

/** Real JNI and Keystore regressions for daily typing. Fixtures are synthetic. */
final class DailyChecks {
    private int passed;
    private void check(boolean ok, String name) { if (!ok) throw new AssertionError(name); passed++; }
    static int run(Context context, Bundle report) throws Exception { return new DailyChecks().exercise(context, report); }
    private int exercise(Context context, Bundle report) throws Exception {
        List<Candidate> liangxiBase;
        try (NativeEngine engine = new NativeEngine()) {
            check(engine.initialize(context), "daily engine initializes");
            Candidate locked = engine.candidates("9426", true, "xi'", new int[0], true).get(0);
            check(locked.text.equals("西安") && locked.consumed == 4, "T9 xi lock resolves ambiguity with correct consumption");
            locked = engine.candidates("64426", true, "ni'hao'", new int[0], true).get(0);
            check(locked.text.equals("你好") && locked.consumed == 5, "fully locked T9 converts all digits");
            check(engine.candidates("64426", true, "shi'", new int[0], true).isEmpty(), "mismatched T9 lock rejected");
            List<Candidate> corrected = engine.candidates("nihoa", false);
            check(engine.candidates("wiexin", false).get(0).text.equals("微信"), "one swap outranks unparsed Latin fragments in a Chinese sentence");
            List<Candidate> fast = engine.candidates("yiqiam", false);
            check(fast.get(0).text.equals("以前") && fast.get(0).correction.equals("yiqian") && fast.get(0).consumed == 6,
                    "neighboring N and M rank the complete Chinese word first");
            check(fast.stream().skip(2).allMatch(c -> c.correction.isEmpty())
                    && fast.stream().anyMatch(c -> c.text.equals("一千名") && c.correction.isEmpty()),
                    "corrected guesses occupy at most the first two positions and leave the shorthand accessible");
            check(engine.candidates("yiqianming", false).get(0).text.equals("一千名"), "fully typed alternative keeps its exact first choice");
            check(engine.candidates("yiqiam", false, "", new int[0], false).get(0).text.equals("一千名"),
                    "switching off corrections restores the original decoding");
            verifyRepeatedDecoding(engine);
            liangxiBase = engine.candidates("liangxiliangxi", false);
            for (String input : new String[]{"excelbiaoge", "liangtaiipad", "fiao"}) {
                String ordinary = engine.rawCandidates(input, false, "", new int[0]).get(0).text;
                check(engine.candidates(input, false).get(0).text.equals(ordinary),
                        "an exact mixed-language word or single syllable keeps its first choice: " + input);
            }
            for (String[] pair : new String[][]{{"dianuing", "电影"}, {"yaowing", "邀请"}}) {
                List<Candidate> options = engine.candidates(pair[0], false);
                check(options.get(1).text.equals(pair[1]) && !options.get(1).correction.isEmpty(),
                        "a typed Latin suffix keeps its place and leaves room for a strong adjacent-key repair");
            }
            check(engine.candidates("zemen", false).get(0).text.equals("怎么"), "a local three-key roll can beat an expanded abbreviation");
            check(engine.candidates("zaijina", false).stream().limit(2).anyMatch(c -> c.text.equals("再见")),
                    "transposed final and close homophones remain selectable in the first two positions");
            for (String[] entry : new String[][]{{"chognqngren", "重庆人"}, {"qinhuadxuexuesheng", "清华大学学生"}})
                check(engine.candidates(entry[0], false).stream().limit(2).anyMatch(c -> c.text.equals(entry[1]) && c.consumed == entry[0].length()),
                        "two errors within one word preserve the following exact words: " + entry[0]);
            check(corrected.stream().anyMatch(c -> c.text.equals("你好") && c.consumed == 5 && !c.correction.isEmpty()), "transposed letters recall full correction");
            check(engine.candidates("shurufaa", false).stream().anyMatch(c -> c.text.equals("输入法") && c.consumed == 8 && !c.correction.isEmpty()), "duplicate letter correction consumes original length");
            check(engine.candidates("nihoa", false, "", new int[0], false).stream().noneMatch(c -> !c.correction.isEmpty()), "correction toggle disables repair");
            for (String[] pair : new String[][]{{"nihap","你好"},{"shurfa","输入法"},{"nihxao","你好"},
                    {"meiganxi","没关系"},{"woxiagnqubeijign","我想去北京"},
                    {"chognqng","重庆"},{"qinhuadxue","清华大学"},{"qinghdaxeu","清华大学"}})
                check(engine.candidates(pair[0], false).stream().anyMatch(c -> c.text.equals(pair[1]) &&
                        c.consumed == pair[0].length()), "full original consumption for " + pair[0]);
            List<Candidate> digitErrors = engine.candidates("64429", true, "ni'", new int[0], true);
            check(digitErrors.stream().anyMatch(c -> c.text.equals("你好") && !c.correction.isEmpty()), "T9 corrects suffix after locked syllable");
            check(digitErrors.stream().filter(c -> !c.correction.isEmpty()).allMatch(c -> (c.pinyin + "'").startsWith("ni'")), "corrected digits honor explicit lock");
            Candidate hello = engine.candidates("nihao", false).get(0);
            check(hello.tokens.length > 0, "native candidate supplies session context tokens");
            List<Candidate> next = engine.predictions(hello.tokens);
            check(!next.isEmpty() && next.stream().allMatch(c -> c.prediction && c.consumed == 0 && PrivacyPolicy.learnable("a", c.text)), "prediction contains safe zero-consumption candidates");
            check(engine.predictions(new int[0]).isEmpty(), "no context means no predictions");
            engine.trimCaches();
            check(engine.candidates("beijing", false).get(0).text.equals("北京"), "decoding survives low-memory cache trimming");
        }
        MemoryVault vault = MemoryVault.get(context); check(vault.clear(), "daily vault reset");
        long rejectedTicket = vault.generation();
        check(vault.reject("nihap", "你好", "fixture.app", rejectedTicket), "saves negative feedback to real vault");
        check(!vault.reject("nihap", "你好", "fixture.app", rejectedTicket), "stale correction feedback is dropped");
        reload(); vault = MemoryVault.get(context);
        check(vault.snapshot().size() == 1 && vault.snapshot().get(0).rejected, "negative feedback survives process restart");
        check(vault.remove(vault.snapshot().get(0).id) && vault.snapshot().isEmpty(), "negative feedback is removable");
        verifyHotwords(context);
        long ticket = vault.generation();
        MemoryVault.Receipt created = vault.learn("ni'hao", "64426", "你好", "fixture.app", ticket, true);
        check(created != null && vault.snapshot().get(0).aliases.contains("64426"), "T9 saves canonical and original code");
        MemoryVault.Receipt used = vault.learn("n'h", "nh", "你好", "fixture.app", ticket, true);
        MemoryEntry entry = vault.snapshot().get(0);
        check(vault.snapshot().size() == 1 && entry.uses == 2 && entry.selectedUses == 2 && entry.code.equals("ni'hao") && entry.aliases.contains("nh"), "abbreviation and T9 selections merge into one preference");
        check(vault.undo(used) && vault.snapshot().get(0).uses == 1 && !vault.snapshot().get(0).aliases.contains("nh"), "undo restores preceding preference and aliases");
        check(vault.undo(created) && vault.snapshot().isEmpty(), "undo removes newly learned word");
        created = vault.learn("bei'jing", "beijing", "北京", "fixture.app", vault.generation(), true);
        check(vault.remove(vault.snapshot().get(0).id) && !vault.undo(created) && vault.snapshot().isEmpty(), "undo cannot resurrect explicitly deleted memory");
        check(vault.add("ceshi", "建立密钥", "*"), "initialize real Keystore key");
        List<MemoryEntry> fixtures = new ArrayList<>();
        for (int i = 0; i < MemoryCodec.MAX_ENTRIES; i++) fixtures.add(new MemoryEntry("fixture-" + i, "ji'yi", "记忆", "fixture.app", 2, i, false, false));
        writeEncrypted(context, MemoryCodec.encode(fixtures)); reload(); vault = MemoryVault.get(context);
        check(vault.snapshot().size() == MemoryCodec.MAX_ENTRIES, "full 2000-entry encrypted vault loads");
        MemoryVault readVault = vault; ExecutorService reader = Executors.newSingleThreadExecutor();
        try {
            synchronized (readVault) {
                Future<Integer> size = reader.submit(() -> readVault.snapshot().size());
                check(size.get(2, TimeUnit.SECONDS) == MemoryCodec.MAX_ENTRIES, "candidate reads do not wait for vault writer lock");
            }
        } finally { reader.shutdownNow(); }
        long start = System.nanoTime();
        created = vault.learn("zhong'guo", "zhongguo", "中国", "fixture.app", vault.generation(), true);
        report.putLong("fullVaultWriteMs", (System.nanoTime() - start) / 1_000_000);
        check(created != null && vault.snapshot().size() == MemoryCodec.MAX_ENTRIES && vault.snapshot().stream().noneMatch(e -> e.id.equals("fixture-0")), "full vault evicts oldest unpinned automatic word");
        check(vault.undo(created) && vault.snapshot().stream().anyMatch(e -> e.id.equals("fixture-0")), "undo also restores entry evicted at capacity");
        start = System.nanoTime();
        for (int i = 0; i < 20; i++) Personalizer.rank(Collections.emptyList(), vault.snapshot(), "jiyi", false, "fixture.app", 3000);
        report.putLong("fullVaultRankAverageMs", (System.nanoTime() - start) / 20_000_000);
        check(vault.clear(), "daily fixture cleanup");
        verifyRepeatedPreference(context, vault, liangxiBase);
        return passed;
    }
    private void verifyRepeatedDecoding(NativeEngine engine) {
        String input = "buchuobuchuo";
        List<Candidate> result = engine.candidates(input, false);
        Candidate first = result.get(0);
        check(first.text.equals("不错不错") && first.consumed == input.length()
                && first.correction.equals("bucuobucuo"), "a repeated valid but unlikely spelling yields the full repair");
        check(result.stream().anyMatch(c -> c.text.equals("不辍不辍") && c.correction.isEmpty() && c.consumed == input.length())
                && result.stream().skip(2).allMatch(c -> c.correction.isEmpty()), "ordinary repetition survives the two repair slots");
        List<Candidate> single = engine.candidates("buchuo", false);
        check(single.get(0).text.equals("不辍") && single.get(1).text.equals("不错"), "a single valid dictionary word keeps first place");
        List<Candidate> disabled = engine.candidates(input, false, "", new int[0], false);
        check(disabled.get(0).text.equals("不辍不辍") && disabled.stream().allMatch(c -> c.correction.isEmpty()),
                "disabling repairs restores ordinary repetition");
        check(engine.candidates("bu'chuo'bu'chuo", false).get(0).text.equals("不辍不辍"), "explicit syllables keep the typed reading");
        for (String[] pair : new String[][]{
                {"buchuobuchuobuchuo", "不错不错不错"}, {"bucuobuchuo", "不错不错"}, {"buchuobucuo", "不错不错"},
                {"buchuobucou", "不错不错"}, {"bucoubuchuo", "不错不错"}, {"gongixgongix", "恭喜恭喜"},
                {"buchuobuchuowoxihuan", "不错不错我喜欢"}}) {
            check(engine.candidates(pair[0], false).stream().limit(2).anyMatch(c -> c.text.equals(pair[1])
                    && !c.correction.isEmpty() && c.consumed == pair[0].length()), "full repetition or sentence repair for " + pair[0]);
        }
    }
    private void verifyRepeatedPreference(Context context, MemoryVault vault, List<Candidate> base) throws Exception {
        String scope = "fixture.app", keys = "liangxiliangxi", word = "练习练习";
        MemoryVault.Receipt single = vault.learn("lian'xi", "liangxi", "练习", scope, vault.generation(), true);
        check(single != null, "explicit single-word choice is recorded");
        reload(); vault = MemoryVault.get(context);
        List<MemoryEntry> remembered = vault.snapshot();
        long now = System.currentTimeMillis();
        check(remembered.size() == 1 && remembered.get(0).aliases.contains("liangxi"), "single-word spelling survives encrypted reload");
        List<Candidate> scoped = TypoCandidates.afterLocalRanking(Personalizer.rank(base, remembered, keys, false, "", scope, now, true));
        Candidate chosen = scoped.get(0);
        check(chosen.text.equals(word) && chosen.memoryId == null && !chosen.correction.isEmpty() && chosen.consumed == keys.length()
                        && MemoryCodes.canonical(keys, chosen).equals("lian'xi'lian'xi"),
                "personal repeat has independent identity, segmented reading and full original consumption");
        check(scoped.stream().anyMatch(c -> c.text.equals("凉席凉席") && c.correction.isEmpty())
                        && scoped.stream().skip(2).allMatch(c -> c.personal || c.correction.isEmpty()),
                "a local repeat leaves the exact reading and respects the repair slots");
        check(Personalizer.rank(base, remembered, keys, false, "", "other.app", now, true).get(0).text.equals(base.get(0).text),
                "a different app cannot promote the remembered repeat");
        check(Personalizer.rank(base, remembered, keys, false, "", scope, now, false).get(0).text.equals(base.get(0).text),
                "disabling correction prevents single-word memory from synthesizing a repeat");
        check(vault.snapshot().size() == 1 && vault.snapshot().get(0).uses == 1, "preview does not learn a repeated phrase");
        MemoryVault.Receipt repeated = vault.learn(MemoryCodes.canonical(keys, chosen), keys, chosen.text, scope, vault.generation(), true);
        check(repeated != null && !repeated.after.id.equals(single.after.id), "selecting the repeat creates a separate phrase");
        reload(); vault = MemoryVault.get(context);
        List<MemoryEntry> saved = vault.snapshot();
        check(saved.size() == 2 && saved.stream().anyMatch(e -> e.id.equals(single.after.id) && e.code.equals("lian'xi") && e.uses == 1
                        && e.aliases.contains("liangxi") && !e.aliases.contains(keys)),
                "the encrypted single-word record still has its original use count and aliases");
        Candidate recalled = Personalizer.rank(base, saved, keys, false, "", scope, now, true).get(0);
        check(repeated.after.id.equals(recalled.memoryId) && recalled.pinyin.equals("lian'xi'lian'xi") && saved.stream().anyMatch(
                e -> e.id.equals(recalled.memoryId) && e.aliases.contains(keys)), "the encrypted phrase reloads with its own identity and alias");
        check(vault.clear(), "repeated preference fixture cleanup");
    }
    private void verifyHotwords(Context context) throws Exception {
        DouyinBoardChecks.run();
        HotWords store = HotWords.get(context); store.clear(); long now = System.currentTimeMillis();
        org.json.JSONArray terms = new org.json.JSONArray().put(new org.json.JSONArray().put("知墨热词").put("zhi'mo're'ci"));
        org.json.JSONObject sample = new org.json.JSONObject().put("zhimoHotwords",1).put("published",now).put("words",terms);
        byte[] fixture = sample.toString().getBytes(StandardCharsets.UTF_8);
        HotWords.Pack pack = store.install(fixture, false, now);
        check(pack.words.size() == 1 && pack.source.equals(HotWords.FILE), "imports local pack with truthful source");
        for (String input : new String[]{"zhimoreci","zmrc","zhmorec","zh'm're'c","zhimo","944667324"}) {
            boolean numeric = Character.isDigit(input.charAt(0));
            check(pack.rank(Collections.emptyList(), input, numeric, "", now).stream().anyMatch(c -> c.hotword && c.consumed == input.length()), "public term recall " + input);
        }
        check(pack.rank(Collections.emptyList(), "944667324", true, "zi'", now).isEmpty(), "hotword T9 honors syllable locks");
        check(pack.rank(Collections.emptyList(), "zhimo", false, "", now + 8 * HotWords.DAY).isEmpty(), "stale board disappears from candidates");
        check(pack.rank(Collections.emptyList(), "z", false, "", now).isEmpty(), "single letter does not flood predictions");
        try { store.install(sample.put("published",now - 1000).toString().getBytes(StandardCharsets.UTF_8), false, now); throw new AssertionError("rollback accepted"); }
        catch (IOException ok) { check(store.snapshot() == pack, "failed replacement is atomic"); }
        try { store.install(fixture, true, now); throw new AssertionError("network source spoof accepted"); }
        catch (IOException ok) { check(store.snapshot() == pack, "updater cannot label arbitrary pack as live"); }
        org.json.JSONObject item = new org.json.JSONObject().put("title","重庆银行上新");
        org.json.JSONObject board = new org.json.JSONObject().put("platform","douyin").put("ok",true)
                .put("fetched_at",java.time.Instant.ofEpochMilli(now).toString()).put("items",new org.json.JSONArray().put(item).put(new org.json.JSONObject().put("title","电子榨菜是什么梗"))
                        .put(new org.json.JSONObject().put("title","重温《山海情》")));
        org.json.JSONObject json = new org.json.JSONObject().put("schema_version",1).put("boards",new org.json.JSONArray().put(board));
        pack = store.install(json.toString().getBytes(StandardCharsets.UTF_8), true, now);
        check(pack.words.get(0).units.startsWith("chong'qing'yin'hang'"), "phrase-aware offline romanization on API 26 and 35");
        check(pack.words.stream().anyMatch(w -> w.text.equals("电子榨菜")) && pack.words.stream().anyMatch(w -> w.text.equals("山海情")),
                "extracts quoted names and explicit meme phrases from public titles");
        org.json.JSONObject data = new org.json.JSONObject().put("error_code",0).put("active_time",java.time.LocalDateTime.ofInstant(
                java.time.Instant.ofEpochMilli(now),java.time.ZoneOffset.ofHours(8)).toString().replace('T',' '))
                .put("list",new org.json.JSONArray().put(new org.json.JSONObject().put("sentence","知墨上新")));
        pack = store.install(new org.json.JSONObject().put("data",data).toString().getBytes(StandardCharsets.UTF_8), false, now);
        check(pack.source.equals(HotWords.OFFICIAL) && pack.words.size() == 1, "imports official exported response");
        java.lang.reflect.Field singleton = HotWords.class.getDeclaredField("instance"); singleton.setAccessible(true); singleton.set(null,null);
        store = HotWords.get(context); check(store.snapshot().source.equals(HotWords.OFFICIAL), "public pack reloads after restart");
        store.clear(); check(store.snapshot().words.isEmpty(), "user can remove the public pack");
    }
    private static void writeEncrypted(Context context, byte[] plaintext) throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore"); ks.load(null);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE, (SecretKey) ks.getKey("zhimo.memory.v1", null));
        cipher.updateAAD("Zhimo memory version 1".getBytes(StandardCharsets.UTF_8));
        try (OutputStream out = new FileOutputStream(new File(context.getNoBackupFilesDir(), "memory.zmv"))) {
            out.write(1); out.write(cipher.getIV()); out.write(cipher.doFinal(plaintext));
        }
        Arrays.fill(plaintext, (byte) 0);
    }
    private static void reload() throws Exception {
        java.lang.reflect.Field field = MemoryVault.class.getDeclaredField("instance"); field.setAccessible(true); field.set(null, null);
    }
}
