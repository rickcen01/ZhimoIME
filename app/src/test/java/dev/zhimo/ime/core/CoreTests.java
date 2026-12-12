package dev.zhimo.ime.core;

import java.io.IOException;
import java.util.*;

/** Plain-JVM regression tests; no Android stubs or test library download required. */
public final class CoreTests {
    private static int passed;
    private static void check(boolean condition, String name) {
        if (!condition) throw new AssertionError(name); passed++;
    }
    private static void englishAndTouch() throws Exception {
        EnglishLexicon lex = new EnglishLexicon(java.nio.file.Files.newInputStream(
                java.nio.file.Paths.get("app/src/main/assets/english.trie.gz")));
        check(lex.size == 110559, "pinned English vocabulary");
        for (String pair : new String[]{"hellp hello", "wrold world", "recieve receive", "speling spelling",
                "enviroment environment", "progarm program", "keybo keyboard", "gith GitHub", "chatg ChatGPT",
                "andr Android", "envron environment", "WROLD WORLD", "Wrold World", "43556 hello", "96753 world", "chooclate chocolate"}) {
            String[] parts = pair.split(" ");
            List<String> result = lex.suggest(parts[0], Character.isDigit(parts[0].charAt(0)), true);
            check(!result.isEmpty() && parts[1].equals(result.get(0)), "English " + pair);
            check(result.size() <= 5 && new HashSet<>(result).size() == result.size(), "bounded unique " + pair);
        }
        check(!lex.suggest("hellp", false, false).contains("hello"), "disable English correction");
        check(lex.suggest("gith", false, false).contains("GitHub"), "prefix without correction");
        for (String bad : new String[]{"", "a", "h'ello", "hi9", "åe", "a".repeat(25)})
            check(lex.suggest(bad, false, true).isEmpty(), "ignore invalid or short English input");
        check(lex.suggest("435", true, true).isEmpty() && lex.suggest("4111", true, true).isEmpty(), "T9 limits");
        List<Candidate> base = Arrays.asList(new Candidate("你好", "ni'hao", 5), new Candidate("你", "ni", 2),
                new Candidate("热榜", "", 5).trending(Candidate.Trend.DOUYIN_BOARD));
        List<Candidate> mix = lex.mix(base, "hellp", false, true);
        check(mix.get(0) == base.get(0) && mix.get(2) == base.get(2), "preserve Chinese top and Douyin third");
        check(mix.get(3).english && mix.get(3).text.equals("hello") && mix.get(3).consumed == 5
                && mix.get(3).tokens.length == 0, "English explicit pick consumes the spelling");
        check(lex.mix(base, "nihao", false, true).get(0) == base.get(0) && base.size() == 3, "normal Chinese unchanged");
        check(lex.mix(base, "yiqiam", false, true) == base && lex.mix(base, "woaini", false, true) == base,
                "avoid unrelated English approximations in fast or complete Pinyin");
        check(lex.mix(base, "43556", true, true).get(3).text.equals("hello"), "T9 interleaving");
        List<Candidate> nativeCases = Arrays.asList(new Candidate("Hello", "", 5), new Candidate("hello", "", 5),
                new Candidate("HELLO", "", 5), base.get(0));
        List<Candidate> collapsed = lex.mix(nativeCases, "43556", true, true);
        check(collapsed.get(0) == base.get(0) && collapsed.stream().filter(c -> c.text.equalsIgnoreCase("hello")).count() == 1
                && collapsed.get(1).english, "T9 collapses native case variants and keeps the Chinese candidate first");
        try {
            new EnglishLexicon(new java.io.ByteArrayInputStream(new byte[16]));
            throw new AssertionError("invalid dictionary accepted");
        } catch (IOException expected) { check(true, "malformed asset rejected"); }

        TouchModel model = new TouchModel();
        int q = TouchModel.id('q'), w = TouchModel.id('w'), a = TouchModel.id('a'), z = TouchModel.id('z');
        check(!model.observe(q, .48f, 0, false) && !model.observe(w, .01f, .2f, true)
                && !model.observe(q, Float.NaN, 0, true) && !model.observe(-1, 0, 0, false), "skip ambiguous taps");
        model.observe(q, .53f, 0, true);
        check(model.offsetX(q) == 0 && model.layout(false) == TouchModel.DEFAULT, "isolated correction is insufficient");
        model.observe(q, .53f, 0, true);
        check(model.offsetX(q) > .1f && model.offsetX(w) == 0, "repeated corrections shift the intended key");
        for (int i = 0; i < 80; i++) {
            model.observe(q, .35f, -.25f, false); model.observe(a, 0, 0, false); model.observe(z, -.3f, .2f, false);
        }
        TouchModel.Layout layout = model.layout(false);
        check(layout.heightDp == 2 && Math.abs(layout.bottomDp) <= 5 && layout.extraWidth(q) > 0, "bounded size calibration");
        for (String row : new String[]{"qwertyuiop", "asdfghjkl", "zxcvbnm"}) {
            float total = 0;
            for (char c : row.toCharArray()) {
                int id = TouchModel.id(c);
                float width = layout.extraWidth(id);
                check(Math.abs(width) <= .1001f && Math.abs(model.offsetX(id)) <= .18f, "cap width and hit offset");
                total += width;
            }
            check(Math.abs(total) < .0001f, "preserve row width");
        }
        TouchModel restored = TouchModel.decode(model.encode());
        check(restored.samples() == model.samples() && restored.offsetX(q) == model.offsetX(q), "calibration round trip");
        check(TouchModel.decode("???").samples() == 0 && TouchModel.decode(null).samples() == 0, "invalid calibration reset");
        check(model.offsetX(TouchModel.id('2')) == 0, "numeric virtual keys are distinct");
        for (int i = 0; i < 100; i++) restored.observe(q, -.32f, .02f, false);
        check(restored.offsetX(q) < 0 && layout.extraWidth(q) > 0, "adapt to a changed grip without moving current layout");
        TouchModel nine = new TouchModel();
        for (int i = 0; i < 63; i++) nine.observe(TouchModel.id("258".charAt(i % 3)), .25f, -.32f, false);
        check(nine.layout(true) == TouchModel.DEFAULT, "do not resize below the session threshold");
        nine.observe(TouchModel.id('2'), .25f, -.32f, false);
        TouchModel.Layout pad = nine.layout(true);
        check(pad.heightDp == 0 && pad.bottomDp == 5, "uniform vertical T9 bias moves the grid without stretching rows");
        check(pad.extraWidth(TouchModel.id('2')) > 0 && pad.extraWidth(TouchModel.id('2')) == -pad.extraWidth(TouchModel.id('3')),
                "T9 first pair preserves the symbols column");
        check(pad.extraWidth(-1) == 0 && pad.extraWidth(q) == 0, "T9 layout does not alter controls or letters");
        TouchModel centred = new TouchModel();
        for (int i = 0; i < 1500; i++) centred.observe(TouchModel.id((char)('a' + i % 26)), 0, 0, false);
        check(centred.layout(false).extraWidth(q) == 0 && centred.layout(false).heightDp == 0
                && centred.layout(false).bottomDp == 0, "no movement from ordinary centred taps");
    }
    public static void main(String[] args) throws Exception {
        englishAndTouch();
        communityLexicon();
        check(dev.zhimo.ime.StickerGifTests.roundTrip(), "captured GIF frames, pixels, timing and loop metadata");
        for (int type : new int[]{0x81, 0x91, 0xe1, 0x12, 0x2, 0x3, 0x4, 0x21, 0xd1, 0x11, 0})
            check(PrivacyPolicy.sensitive(type, 0), "sensitive input: " + type);
        check(!PrivacyPolicy.sensitive(1, 0), "normal text can learn");
        check(!PrivacyPolicy.sensitive(0x20001, 0), "multiline text can learn");
        check(PrivacyPolicy.sensitive(1, 0x01000000), "host opt-out");
        check(!PrivacyPolicy.canLearn(true, true, 1, 0), "manual incognito");
        check(!PrivacyPolicy.canLearn(false, false, 1, 0), "learning disabled");
        check(PrivacyPolicy.ascii(0x81, 0), "password is ASCII");
        check(PrivacyPolicy.ascii(1, 0x80000000), "force ASCII respected");
        check(PrivacyPolicy.learnable("nihao", "你好"), "accepted Han phrase");
        check(!PrivacyPolicy.learnable("mima", "secret123"), "never learn ASCII password");
        check(!PrivacyPolicy.learnable("youxiang", "test@example.com"), "never learn email");
        check(!PrivacyPolicy.learnable("dianhua", "13812345678"), "never learn phone");
        check(!PrivacyPolicy.learnable("a", "这是一段很长很长很长很长很长的聊天记录"), "bounded learned text");
        SessionGate gate = new SessionGate(); long old = gate.advance();
        check(gate.accepts(old), "current result"); gate.advance();
        check(!gate.accepts(old), "stale result rejected after focus or input change");
        SelectionTracker selection = new SelectionTracker(); selection.reset(0, 0);
        selection.compose(5); selection.commit(2); selection.commit(1); selection.compose(6);
        check(selection.acknowledge(2, 2, -1, -1), "late commit acknowledgement is ignored");
        check(selection.acknowledge(3, 3, -1, -1), "late punctuation acknowledgement is ignored");
        check(selection.acknowledge(9, 9, 3, 9), "new composition cursor is retained");
        check(!selection.acknowledge(0, 0, -1, -1), "real external cursor movement is not suppressed");
        selection.reset(0, 0); selection.compose(5);
        check(!selection.acknowledge(5, 5, -1, -1), "host cancellation differs from composition acknowledgement");
        selection.finishAt(0, 0); selection.compose(1);
        check(selection.acknowledge(0, 0, -1, -1), "delayed finish after cursor move cannot detach next letter");
        check(selection.acknowledge(1, 1, 0, 1), "first letter at relocated cursor stays owned");
        selection.reset(24, 24); selection.compose(4); selection.compose(5);
        selection.commit(2); selection.commit(1); selection.compose(1); selection.compose(2);
        check(selection.acknowledge(28, 28, 24, 28), "old span cannot consume a future identical cursor");
        check(selection.acknowledge(29, 29, 24, 29), "old final pinyin callback keeps later commit expected");
        check(selection.acknowledge(26, 26, -1, -1), "Han contraction callback survives cursor reuse");
        check(selection.acknowledge(27, 27, -1, -1), "punctuation callback survives cursor reuse");
        check(selection.acknowledge(28, 28, 27, 28), "new span reuses earlier cursor safely");
        check(selection.acknowledge(29, 29, 27, 29), "new span remains owned after delayed callbacks");
        check(!selection.acknowledge(28, 28, 27, 29), "moving inside the current span is external");
        check(Personalizer.t9("ni'hao").equals("64'426"), "T9 mapping");
        PinyinReading shortened = new PinyinReading("zhong'guo'ren");
        check(shortened.matchesDigitPrefixes("947","") && shortened.matchesDigitPrefixes("94647",""),
                "T9 supports one or more letters per syllable");
        check(!shortened.matchesDigitPrefixes("94","") && !shortened.matchesDigitPrefixes("948","")
                && !shortened.matchesDigitPrefixes("947","zhong'") && !shortened.matchesDigitPrefixes("9466447","zhi'")
                && shortened.matchesDigitPrefixes("9466447","zhong'"), "T9 respects locked syllables and rejects missing or unrelated syllables");
        MemoryEntry digitWord = new MemoryEntry("nine","ni'hao","你好","chat",5,1000,false,true);
        List<Candidate> digitBase = Arrays.asList(new Candidate("你","ni",2));
        List<Candidate> suggestions = Personalizer.rank(digitBase,Arrays.asList(digitWord),"64",true,"chat",2000);
        check(suggestions.size() == 2 && suggestions.get(0).text.equals("你") && suggestions.get(1).personal
                && suggestions.get(1).text.equals("你好"), "guessed T9 shortcuts cannot displace the first ordinary result");
        check(MemoryCodes.canonical("64", suggestions.get(1)).equals("ni'hao"), "short digit pick retains the canonical syllables");
        check(Personalizer.rank(digitBase,Arrays.asList(digitWord.withCodes("ni'hao","64")),"64",true,"chat",2000)
                .get(0).text.equals("你好"), "an explicitly learned T9 shortcut can be promoted");
        check(Personalizer.rank(digitBase,Arrays.asList(digitWord),"64",true,"ni'","chat",2000).size()==1
                && Personalizer.rank(digitBase,Arrays.asList(digitWord),"64",true,"elsewhere",2000).size()==1,
                "no leakage across T9 locks or app scopes");
        check(digitWord.matchesReading("nihao") && digitWord.matchesReading("64426"), "find personal words with or without separators or by T9 digits");
        List<Candidate> base = Arrays.asList(new Candidate("背景", "bei'jing", 7), new Candidate("北京", "bei'jing", 7));
        MemoryEntry learned = new MemoryEntry("id", "beijing", "北京", "work.app", 5, 1000, false, false);
        List<Candidate> ranked = Personalizer.rank(base, Arrays.asList(learned), "beijing", false, "work.app", 2000);
        check(ranked.get(0).text.equals("北京") && ranked.get(0).personal, "learned preference moves up");
        check(ranked.get(0).memoryId.equals("id"), "personal candidate keeps source identity");
        check(ranked.size() == 2, "personal candidate deduplicated");
        check(Personalizer.rank(base, Arrays.asList(learned), "beijing", false, "other.app", 2000).get(0).text.equals("背景"), "cross-app isolation");
        check(!Personalizer.rank(base, Arrays.asList(learned), "bei", false, "work.app", 2000).get(0).personal, "no unrelated prefix injection");
        MemoryEntry manual = new MemoryEntry("manual", "zhimo", "知墨输入法", "*", 1, 1000, true, true);
        check(Personalizer.rank(Collections.emptyList(), Arrays.asList(manual), "94466", true, "other.app", 2000).get(0).text.equals("知墨输入法"), "manual memory in T9");
        check(Personalizer.rank(Collections.emptyList(), Arrays.asList(manual), "94466", true, "other.app", 2000).get(0).memoryId.equals("manual"), "T9 aliases reuse the same deletable record");
        byte[] encoded = MemoryCodec.encode(Arrays.asList(learned, manual));
        List<MemoryEntry> decoded = MemoryCodec.decode(encoded);
        check(decoded.size() == 2 && decoded.get(1).text.equals("知墨输入法"), "memory codec Unicode roundtrip");
        byte[] bad = Arrays.copyOf(encoded, encoded.length + 1);
        try { MemoryCodec.decode(bad); throw new AssertionError("trailing payload accepted"); } catch (IOException expected) { passed++; }
        try { MemoryCodec.decode(new byte[]{1, 2}); throw new AssertionError("truncated payload accepted"); } catch (IOException expected) { passed++; }
        MemoryEntry invalid = new MemoryEntry("bad", "nihao", "你好", "*", 1, 0, false, false);
        try { MemoryCodec.encode(Arrays.asList(invalid)); throw new AssertionError("unscoped learned data accepted"); } catch (IOException expected) { passed++; }
        check(Personalizer.rank(base, Collections.emptyList(), "beijing", false, "work.app", 2000).get(0).text.equals("背景"), "deletion removes influence");
        check(Syllables.complete("nihaoshijie"), "full syllable segmentation");
        check(!Syllables.complete("shenem"), "trailing consonant is not a complete syllable");
        Candidate repair = new Candidate("你好", "ni'hao", 5).corrected("nihao", 5);
        MemoryEntry rejected = new MemoryEntry("reject", "nihap", "你好", "work.app", 0, 2000, false, false, 0, Collections.emptyList(), true);
        List<MemoryEntry> feedback = MemoryCodec.decode(MemoryCodec.encode(Arrays.asList(rejected)));
        check(feedback.get(0).rejected, "encryption payload retains rejection kind");
        check(Personalizer.rank(Arrays.asList(repair), feedback, "nihap", false, "work.app", 2000).isEmpty(), "rejection hides exact input/correction pair");
        check(Personalizer.rank(Arrays.asList(repair), feedback, "nihoa", false, "work.app", 2000).size() == 1, "other typo remains available");
        check(Personalizer.rank(Arrays.asList(repair), feedback, "nihap", false, "chat.app", 2000).size() == 1, "rejections are scoped to accepting app");
        check(Personalizer.rank(Arrays.asList(new Candidate("你好", "ni'hao", 5)), feedback, "nihap", false, "work.app", 2000).size() == 1, "uncorrected base candidates survive");
        check(Personalizer.rank(Collections.emptyList(), feedback, "nihap", false, "work.app", 2000).isEmpty(), "a rejected entry never becomes a positive memory");
        check(MemoryCodes.canonical("mz", new Candidate("墨字", "mo'zi", 2).trending()).equals("mo'zi"), "hotword shortcuts learn the full reading");
        check(CandidateGridLayout.columns(285) == 2, "single hand uses two candidate columns");
        check(CandidateGridLayout.columns(350) == 3, "compact portrait uses three candidate columns");
        check(CandidateGridLayout.columns(400) == 4, "large portrait uses four candidate columns");
        check(CandidateGridLayout.span(400, 4, 90) == 1, "short candidate fits one cell");
        check(CandidateGridLayout.span(400, 4, 170) == 2, "medium candidate spans two cells");
        check(CandidateGridLayout.span(280, 2, 350) == 2, "long candidate uses full row without expanding grid width");
        T9Composer stableRail = new T9Composer();
        List<String> beforeDecode = stableRail.options("9426", Collections.emptyList());
        check(beforeDecode.contains("xi") && beforeDecode.contains("xian"), "ambiguous digits expose both syllables");
        List<Candidate> afterDecode = List.of(new Candidate("西安", "xi'an", 4));
        check(stableRail.options("9426", afterDecode).equals(beforeDecode), "async decode cannot reorder visible syllable targets");
        check(stableRail.choose("xi", "9426") && stableRail.options("9426", afterDecode).contains("an"), "locking a syllable starts a new rail order for remaining digits");
        check(stableRail.options("942", Collections.emptyList()).stream().noneMatch("an"::equals), "changes to digits invalidate old syllable options");
        stableRail.clear();
        check(stableRail.options("9426", afterDecode).get(0).equals("xi"), "new composition can use a fresh ranked suggestion");

        T9Composer t9 = new T9Composer();
        check(t9.options("64426", Collections.emptyList()).contains("ni"), "T9 exposes valid first syllables");
        check(t9.choose("ni", "64426") && t9.consumed() == 2, "T9 confirms a syllable without losing digits");
        check(t9.options("64426", Collections.emptyList()).contains("hao"), "T9 offers second syllable");
        check(t9.choose("hao", "64426") && t9.prefix().equals("ni'hao'"), "multiple confirmed syllables");
        check(t9.undo() && t9.prefix().equals("ni'"), "syllable undo is reversible");
        check(!t9.choose("shi", "64426"), "unrelated syllables are rejected");
        t9.adjust("6"); check(t9.prefix().isEmpty(), "backspace invalidates overlong locks");
        Candidate hello = new Candidate("你好", "ni'hao", 5);
        check(MemoryCodes.canonical("64426", hello).equals("ni'hao"), "T9 learns reusable pinyin");
        MemoryEntry alias = new MemoryEntry("alias", "64426", "你好", "work.app", 1, 1000, false, false)
                .withCodes("ni'hao", "nihao").used(2000, true);
        check(alias.code.equals("ni'hao") && alias.aliases.contains("64426") && alias.selectedUses == 1, "canonical migration retains previous codes");
        check(Personalizer.rank(Collections.emptyList(), Arrays.asList(alias), "nihao", false, "work.app", 2000).get(0).memoryId.equals("alias"), "T9 memory recalls in full pinyin");
        check(Personalizer.rank(Collections.emptyList(), Arrays.asList(alias), "64426", true, "mi'", "work.app", 2000).isEmpty(), "personal preference cannot override T9 syllable constraint");
        check(Personalizer.rank(Collections.emptyList(), Arrays.asList(alias), "nh", false, "work.app", 2000).get(0).text.equals("你好"), "learned full syllables also recall by initials");
        PinyinReading reading = new PinyinReading("zhong'guo'ren");
        for (String typed : Arrays.asList("zgr", "zhgure", "zhonggr", "z'guor", "zhguoren"))
            check(reading.matchesPrefixes(typed), "variable prefixes of every syllable: " + typed);
        for (String typed : Arrays.asList("zhongguo", "gzr", "zho'ngren", "zh''gr", "zgr'", ""))
            check(!reading.matchesPrefixes(typed), "no missing syllable or broken boundary: " + typed);
        check(new PinyinReading("xi'a'an").matchesPrefixes("xiaa"), "ambiguous prefix length uses all possible boundaries");
        Candidate phrase = new Candidate("中国人", "zhong'guo'ren", 6);
        check(MemoryCodes.canonical("zhgure", phrase).equals(phrase.pinyin), "mixed input learns full reading");
        MemoryEntry mixed = new MemoryEntry("mixed", phrase.pinyin, phrase.text, "work.app", 8, 1000, false, false);
        List<Candidate> recalled = Personalizer.rank(Collections.emptyList(), Arrays.asList(mixed), "zh'gr", false, "work.app", 2000);
        check(recalled.size() == 1 && recalled.get(0).pinyin.equals(phrase.pinyin) && recalled.get(0).consumed == 5, "different mixed spelling recalls canonical personal word");
        MemoryEntry common = new MemoryEntry("dock", "ma'tou", "码头", "work.app", 50, 1000, false, true);
        MemoryEntry preferred = new MemoryEntry("tomorrow", "ming'tian", "明天", "work.app", 2, 1000, false, false).withCodes("ming'tian", "mt");
        check(Personalizer.rank(Collections.emptyList(), Arrays.asList(common, preferred), "mt", false, "work.app", 2000).get(0).text.equals("明天"), "actual shortcut choice wins over inferred high-frequency spelling");
        MemoryEntry local = new MemoryEntry("oral", "kou'an", "口岸", "work.app", 10, 1000, false, false);
        List<Candidate> exactKa = Arrays.asList(new Candidate("卡", "ka", 2));
        check(Personalizer.rank(exactKa, Arrays.asList(local), "ka", false, "work.app", 2000).get(0).text.equals("卡"), "inferred shorthand preserves exact full spelling");
        check(Personalizer.rank(exactKa, Arrays.asList(local.withCodes("kou'an", "ka")), "ka", false, "work.app", 2000).get(0).text.equals("口岸"), "explicitly learned shorthand can take first place");
        check(new MemoryEntry("old", "beijing", "北京", "work.app", 1, 1, false, false).withCodes("bei'jing", "beji").code.equals("bei'jing"), "upgrade unsegmented spelling when full reading becomes available");
        MemoryEntry xian = new MemoryEntry("xian", "xian", "先", "work.app", 9, 1000, false, true);
        check(Personalizer.rank(Collections.emptyList(), Arrays.asList(xian), "9426", true, "xi'", "work.app", 2000).isEmpty(), "locked T9 boundary cannot be overridden by flat legacy memory");
        MemoryEntry weak = new MemoryEntry("weak", "beijing", "北京", "work.app", 1, 1000, false, false);
        check(Personalizer.rank(base, Arrays.asList(weak), "beijing", false, "work.app", 2000).get(0).text.equals("背景"), "one space acceptance does not overpower base ranking");
        check(Personalizer.rank(base, Arrays.asList(weak.used(2000, true)), "beijing", false, "work.app", 2000).get(0).text.equals("北京"), "explicit selection strengthens preference");
        Candidate repaired = new Candidate("以前", "yi'qian", 6).corrected("yiqian", 6);
        Candidate ordinary = new Candidate("一千名", "yi'qian'ming", 6);
        List<Candidate> noisy = List.of(repaired, ordinary);
        MemoryEntry previousDefault = new MemoryEntry("auto", ordinary.pinyin, ordinary.text, "work.app", 20, 1000, false, false)
                .withCodes(ordinary.pinyin, "yiqiam");
        check(Personalizer.rank(noisy, List.of(previousDefault), "yiqiam", false, "work.app", 2000).get(0) == repaired,
                "old space-accepted defaults do not bury a plausible fast-typing repair");
        check(Personalizer.rank(noisy, List.of(previousDefault.used(2000, true)), "yiqiam", false, "work.app", 2000).get(0).personal,
                "deliberate local alternative to a typo wins");
        String repeatedCode = "liangxiliangxi";
        MemoryEntry practice = new MemoryEntry("practice", "lian'xi", "练习", "work.app", 1, 1000, false, false)
                .withCodes("lian'xi", "liangxi");
        MemoryEntry chosenPractice = practice.used(2000, true);
        Candidate mat = new Candidate("凉席凉席", "liang'xi'liang'xi", repeatedCode.length());
        List<Candidate> mats = List.of(mat);
        List<Candidate> fromSingle = Personalizer.rank(mats, List.of(chosenPractice), repeatedCode, false, "work.app", 2000);
        Candidate practiceTwice = fromSingle.get(0);
        check(practiceTwice.text.equals("练习练习") && practiceTwice.memoryId == null &&
                practiceTwice.consumed == repeatedCode.length() && !practiceTwice.correction.isEmpty()
                && MemoryCodes.canonical(repeatedCode, practiceTwice).equals("lian'xi'lian'xi")
                && fromSingle.get(1) == mat, "a chosen alias can repeat without borrowing its source id or losing the literal alternative");
        check(Personalizer.rank(mats, List.of(chosenPractice), repeatedCode + "liangxi", false, "work.app", 2000)
                .get(0).text.equals("练习练习练习"), "three copies of a known alias");
        check(Personalizer.rank(mats, List.of(practice), repeatedCode, false, "work.app", 2000).equals(mats)
                && Personalizer.rank(mats, List.of(chosenPractice), repeatedCode, false, "chat.app", 2000).equals(mats),
                "weak default selections and other apps cannot infer a repeated correction");
        check(Personalizer.rank(mats, List.of(chosenPractice), repeatedCode, false, "", "work.app", 2000, false).equals(mats)
                && Personalizer.rank(mats, List.of(chosenPractice), Personalizer.t9(repeatedCode), true, "work.app", 2000).equals(mats)
                && Personalizer.rank(mats, List.of(chosenPractice), "liangxi'liangxi", false, "work.app", 2000).equals(mats),
                "respect disabled correction, T9 and explicit boundaries");
        for (String rejectedCode : List.of("liangxi", repeatedCode)) {
            MemoryEntry hidden = new MemoryEntry("no", rejectedCode, rejectedCode.equals(repeatedCode) ? "练习练习" : "练习",
                    "work.app", 0, 2000, false, false, 0, Collections.emptyList(), true);
            check(Personalizer.rank(mats, List.of(hidden, chosenPractice), repeatedCode, false, "work.app", 2000)
                    .equals(mats), "a rejected word or phrase cannot produce a new repeated suggestion");
        }
        MemoryEntry chosenMats = new MemoryEntry("mats", mat.pinyin, mat.text, "work.app", 2, 1000, false, false).used(2000, true);
        check(Personalizer.rank(mats, List.of(chosenPractice, chosenMats), repeatedCode, false, "work.app", 2000)
                .get(0).memoryId.equals("mats"), "a choice for the whole phrase beats a repeated single-word preference");
        Candidate anotherFix = new Candidate("一千", "yi'qian", 6).corrected("yiqian", 6);
        check(TypoCandidates.afterLocalRanking(List.of(ordinary, repaired, anotherFix)).equals(List.of(ordinary, repaired)),
                "late automatic corrections stay out of regular candidate positions after local reordering");
        Candidate deliberate = anotherFix.personal("selected", 6);
        check(TypoCandidates.afterLocalRanking(List.of(ordinary, repaired, deliberate)).get(2) == deliberate,
                "explicit local choices survive the automatic correction limit");
        Candidate partial = new Candidate("以前", "yi'qian", 5, -10, new int[]{1});
        Candidate sameText = new Candidate("以前", "yi'qian", 6, -11, new int[]{1});
        List<Candidate> fallback = List.of(partial, ordinary);
        check(TypoCandidates.merge("yiqiam", fallback, new Candidate[]{sameText}).equals(fallback),
                "a weak fix cannot duplicate a partial first candidate with the same surface");
        Candidate latin = new Candidate("WiFi网络", "wifi'wang'luo", 11, -32, new int[]{1, 2});
        Candidate removesLatin = new Candidate("为的网络", "wei'di'wang'luo", 11, -25, new int[]{3, 4});
        check(TypoCandidates.merge("wifiwangluo", List.of(latin), new Candidate[]{removesLatin}).equals(List.of(latin)),
                "a typed English token stays intact regardless of display capitalization");
        String repeatedInput = "buchuobuchuo";
        Candidate literalPhrase = new Candidate("不辍不辍", "bu'chuo'bu'chuo", repeatedInput.length(), -26, new int[]{1, 1});
        Candidate repeatedRepair = new Candidate("不错不错", "bu'cuo'bu'cuo", repeatedInput.length(), -20, new int[]{2, 2}, Candidate.REPETITION);
        List<Candidate> repeatedChoices = TypoCandidates.merge(repeatedInput, List.of(literalPhrase), new Candidate[]{repeatedRepair});
        check(repeatedChoices.size() == 2 && repeatedChoices.get(0).text.equals("不错不错") && repeatedChoices.get(1) == literalPhrase,
                "a supported repeated repair can outrank an uncommon phrase while keeping the literal choice");
        check(MemoryCodes.canonical(repeatedInput, repeatedChoices.get(0)).equals("bu'cuo'bu'cuo"),
                "learning records the repaired full reading separately from the typed keys");
        Candidate normalWord = new Candidate("不辍", "bu'chuo", 6, -12, new int[]{1});
        Candidate nearWord = new Candidate("不错", "bu'cuo", 6, -12.4, new int[]{2}, Candidate.PHONETIC);
        List<Candidate> nearChoices = TypoCandidates.merge("buchuo", List.of(normalWord), new Candidate[]{nearWord});
        check(nearChoices.size() == 2 && nearChoices.get(0) == normalWord && nearChoices.get(1).text.equals("不错"),
                "close legal readings preserve the exact dictionary word as well as the phonetic alternative");
        MemoryEntry v2 = MemoryCodec.decode(MemoryCodec.encode(Arrays.asList(alias))).get(0);
        check(v2.selectedUses == 1 && v2.aliases.contains("64426"), "v2 memory persists aliases and deliberate choices");
        java.io.ByteArrayOutputStream legacyBytes = new java.io.ByteArrayOutputStream();
        try (java.io.DataOutputStream out = new java.io.DataOutputStream(legacyBytes)) {
            out.writeInt(0x5a4d0001); out.writeInt(1); out.writeUTF("old"); out.writeUTF("nihao");
            out.writeUTF("你好"); out.writeUTF("work.app"); out.writeInt(9); out.writeLong(1000); out.writeBoolean(false); out.writeBoolean(true);
        }
        MemoryEntry legacy = MemoryCodec.decode(legacyBytes.toByteArray()).get(0);
        check(legacy.text.equals("你好") && legacy.uses == 9 && legacy.pinned && legacy.aliases.isEmpty(), "v1 user memory survives upgrade");
        System.out.println("PASS " + passed + " core assertions");
    }

    private static java.io.InputStream tsv(String text) {
        return new java.io.ByteArrayInputStream(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    private static void communityLexicon() throws Exception {
        String data = "谷子经济\tgu'zi'jing'ji\t500\n谷子\tgu'zi\t400\n以前\tyi'qian\t300\n古字\tgu'zi\t200\n";
        CommunityLexicon words = CommunityLexicon.read(tsv(data), "test-version");
        check(LexiconKeys.initials("chengxsf").contains("cxsf") && LexiconKeys.initials("gu'zijj").contains("gzjj"),
                "disk keys cover mixed input with optional boundaries");
        check(LexiconKeys.initials("zhangshangshenghuozhinan").size() <= 16, "long ambiguous input has bounded initials probes");
        for (String fast : List.of("yiqiam", "yiqain", "yiiqian", "yiqan"))
            check(LexiconKeys.repairs(fast).contains("yiqian"), "disk index probes valid repair for " + fast);
        check(LexiconKeys.repairs("qi").isEmpty() && LexiconKeys.repairs("zuozhongxingzhongxingzhaoz").isEmpty(),
                "very short and long strings skip speculative database repairs");
        CommunityLexicon.Extension extra = (hits, code, flat, digits, lock, repair) -> {
            hits.offer("孤字", new PinyinReading("gu'zi"), 450, 240001, CommunityLexicon.Hits.EXACT);
            hits.offer("古字", new PinyinReading("gu'zi"), 200, 240002, CommunityLexicon.Hits.EXACT);
        };
        List<Candidate> shared = words.rank(List.of(), "guzi", false, "", true, Set.of(), extra);
        check(shared.size() == 2 && shared.get(0).text.equals("孤字") && shared.get(1).text.equals("谷子"),
                "bundled and disk dictionaries share two slots, ranked by match quality and word frequency");
        check(CommunityLexicon.EMPTY.rank(List.of(), "guzi", false, "", false, Set.of(), extra).size() == 2,
                "disk lookup also works without the bundled supplement");
        check(words.size() == 4 && words.version.equals("test-version"), "community pack publishes one complete indexed version");
        List<Candidate> nativeHead = List.of(new Candidate("故", "gu", 2), new Candidate("顾", "gu", 2));
        for (String code : List.of("guzijingji", "gu'zi'jing'ji", "gu'zijing'ji", "gzjj", "guzijj", "gu'z'jing'j")) {
            List<Candidate> out = words.rank(nativeHead, code, false, "", true);
            check(out.size() > 2 && out.subList(0, 2).equals(nativeHead), "community keeps native head " + code);
            Candidate candidate = out.get(2);
            check(candidate.text.equals("谷子经济") && candidate.consumed == code.length() && candidate.correction.isEmpty(),
                    "community consumes full/mixed/initial input " + code);
            check(MemoryCodes.canonical(code, candidate).equals("gu'zi'jing'ji"), "community learns canonical reading " + code);
        }
        for (String code : List.of("yiqiam", "yiqain", "yiqan", "yiiqian")) {
            List<Candidate> out = words.rank(nativeHead, code, false, "", true);
            check(out.size() == 3 && out.get(2).text.equals("以前") && out.get(2).correction.equals("yiqian")
                    && out.get(2).consumed == code.length(), "community neighbor/swap/omission/extra " + code);
            check(words.rank(nativeHead, code, false, "", false) == nativeHead, "community correction toggle " + code);
            check(words.rank(nativeHead, code, false, "", true, Set.of("以前")) == nativeHead, "community respects rejected repair " + code);
        }
        Candidate partialDuplicate = new Candidate("谷子经济", "gu'zi'jing'ji", 3);
        List<Candidate> partial = List.of(partialDuplicate);
        check(words.rank(partial, "gzjj", false, "", false) == partial, "never duplicate a partial native candidate with the same text");
        String digits = Personalizer.t9("guzijingji");
        check(words.rank(nativeHead, digits, true, "gu'zi'", true).get(2).text.equals("谷子经济"), "community T9 with locked syllables");
        check(words.rank(nativeHead, digits, true, "hu'", true) == nativeHead, "community rejects conflicting T9 lock");
        check(words.rank(nativeHead, "g'uzijingji", false, "", true) == nativeHead, "community rejects wrong explicit boundary");
        check(words.rank(nativeHead, "gut", false, "", true) == nativeHead, "short prefixes do not trigger speculative repairs");
        List<Candidate> same = words.rank(nativeHead, "guzi", false, "", false);
        check(same.size() == 4 && same.get(2).text.equals("谷子") && same.get(3).text.equals("古字"), "homophones follow package weight");
        Candidate tokenized = new Candidate("古字", "gu'zi", 4, -2, new int[]{15});
        List<Candidate> withTokens = words.rank(List.of(nativeHead.get(0), nativeHead.get(1), tokenized), "guzi", false, "", true);
        check(withTokens.size() == 4 && withTokens.contains(tokenized), "native tokens survive community reranking and deduplication");
        for (String invalid : List.of("", "abc\tgu'zi\t9", "谷子\tgu'xx\t9", "谷子\tgu\t9", "谷子\tgu'zi\t0",
                data + "谷子\tgu'zi\t1", data + "网感\twang'gan\t9999", "谷".repeat(200))) {
            boolean refused = false;
            try { CommunityLexicon.read(tsv(invalid)); } catch (IOException e) { refused = true; }
            check(refused, "community rejects a malformed pack atomically");
        }
    }
}
