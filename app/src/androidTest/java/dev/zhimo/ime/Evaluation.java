package dev.zhimo.ime;

import android.content.Context;
import dev.zhimo.ime.core.*;
import java.util.*;
import org.json.*;

/** Original synthetic regression set, not a representative population benchmark. QA APK only. */
final class Evaluation {
    private static final String[][] CLEAN = {
        {"nihao","你好"},{"shijie","世界"},{"zhongguo","中国"},{"beijing","北京"},{"shanghai","上海"},
        {"shenzhen","深圳"},{"guangzhou","广州"},{"shurufa","输入法"},{"jisuanji","计算机"},{"rengongzhineng","人工智能"},
        {"kaiyuan","开源"},{"yinsi","隐私"},{"jiyi","记忆"},{"xiexie","谢谢"},{"zaijian","再见"},
        {"xingqiliu","星期六"},{"mingtianjian","明天见"},{"zaoshanghao","早上好"},{"wozhidaole","我知道了"},{"meiwenti","没问题"},
        {"wozaibeijinggongzuo","我在北京工作"},{"xianzaiyoukongma","现在有空吗"},{"woxiangheshui","我想喝水"},
        {"qingdengyixia","请等一下"},{"jintiantianqihenhao","今天天气很好"},{"woyijingdaole","我已经到了"},
        {"qingfageiwo","请发给我"},{"xiawujian","下午见"},{"yihuilianxi","一会联系"},{"zhuyianquan","注意安全"}
    };
    private static final String[][] ABBR = {{"nh","你好"},{"bj","北京","背景"},{"rgzn","人工智能"},{"sr","输入"},{"zgr","中国人"},{"mwt","没问题"}};
    private static final String[][] TYPOS = {
        {"nihoa","你好"},{"shenem","什么"},{"zohngguo","中国"},{"beijign","北京"},{"shangahi","上海"},
        {"xieixe","谢谢"},{"shurufaa","输入法"},{"nihaoo","你好"},{"jisuanij","计算机"},{"kaiyaun","开源"}
    };
    static String run(Context context) throws Exception {
        JSONArray rows = new JSONArray();
        try (NativeEngine engine = new NativeEngine()) {
            if (!engine.initialize(context)) throw new AssertionError("Engine unavailable");
            for (String[] c : CLEAN) evaluate(rows, engine, "full", c[0], false, "", new int[0], c);
            for (String[] c : ABBR) evaluate(rows, engine, "abbreviation", c[0], false, "", new int[0], c);
            for (String[] c : TYPOS) evaluate(rows, engine, "typo", c[0], false, "", new int[0], c);
            String[][][] additional = {
                {{"nihap","你好"},{"beijimg","北京"},{"shuruga","输入法"},{"zhomgguo","中国"},{"xiezie","谢谢"},{"zaijiam","再见"},{"shijue","世界"}},
                {{"niho","你好"},{"shurfa","输入法"},{"meiganxi","没关系"},{"beijng","北京"},{"jisuaji","计算机"},{"zhonguo","中国"},{"zaijia","再见"}},
                {{"nihxao","你好"},{"beijking","北京"},{"shuruyfa","输入法"},{"xiexxie","谢谢"},{"zhongguuo","中国"}},
                {{"woxiagnqubeijign","我想去北京"},{"jintiantianqihnehao","今天天气很好"},{"wozaibeijimgongzuo","我在北京工作"},{"shurufahenhaoyomg","输入法很好用"}},
                {{"64429","你好"},{"6446","你好"},{"644226","你好"},{"2345466","北京"},{"7488732","输入法"}}
            };
            String[] kinds = {"substitution","omission","extra","sentence-errors","T9-errors"};
            for (int i = 0; i < kinds.length; i++) for (String[] c : additional[i])
                evaluate(rows, engine, kinds[i], c[0], i == 4, "", new int[0], c);
            evaluate(rows, engine, "T9-error-lock", "64429", true, "ni'", new int[0], new String[]{"", "你好"});
            evaluate(rows, engine, "boundary", "xi'an", false, "", new int[0], new String[]{"", "西安"});
            evaluate(rows, engine, "boundary", "chang'an", false, "", new int[0], new String[]{"", "长安"});
            for (int i = 0; i < 15; i++) {
                String[] c = CLEAN[i]; evaluate(rows, engine, "T9", Personalizer.t9(c[0]), true, "", new int[0], c);
            }
            evaluate(rows, engine, "T9-lock", "9426", true, "xi'", new int[0], new String[]{"", "西安"});
            evaluate(rows, engine, "T9-lock", "744543", true, "shi'", new int[0], new String[]{"", "世界"});
            evaluate(rows, engine, "T9-lock", "64426", true, "ni'hao'", new int[0], new String[]{"", "你好"});
            for (String[] c : new String[][]{{"qingbatupiande","beijing","背景"},{"womenqu","beijing","北京"},{"shouji","shurufa","输入法"}}) {
                List<Candidate> previous = engine.rawCandidates(c[0], false, "", new int[0]);
                evaluate(rows, engine, "context", c[1], false, "", previous.isEmpty() ? new int[0] : previous.get(0).tokens, new String[]{"", c[2]});
            }
        }
        JSONObject groups = new JSONObject();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i); String group = row.getString("group");
            if (!groups.has(group)) groups.put(group, new JSONObject().put("cases",0).put("nativeTop1",0).put("enhancedTop1",0).put("nativeTop5",0).put("enhancedTop5",0));
            JSONObject g = groups.getJSONObject(group); g.put("cases", g.getInt("cases") + 1);
            for (String key : new String[]{"nativeTop1","enhancedTop1","nativeTop5","enhancedTop5"}) g.put(key, g.getInt(key) + (row.getBoolean(key) ? 1 : 0));
        }
        return new JSONObject().put("kind","original synthetic regression cases; not population accuracy").put("baseline","same input, locked prefix and session context, correction disabled").put("cases",rows.length()).put("groups",groups).put("results",rows).toString(2);
    }
    private static void evaluate(JSONArray rows, NativeEngine engine, String group, String input, boolean t9,
                                 String prefix, int[] context, String[] test) throws Exception {
        long start = System.nanoTime();
        List<Candidate> raw = engine.rawCandidates(input, t9, prefix, context); long middle = System.nanoTime();
        List<Candidate> improved = engine.candidates(input, t9, prefix, context, true); long end = System.nanoTime();
        List<String> expected = Arrays.asList(test).subList(1, test.length);
        JSONObject row = new JSONObject().put("group",group).put("input",input).put("prefix",prefix).put("expected",new JSONArray(expected));
        row.put("nativeTop1",hit(raw,expected,1,input.length())).put("nativeTop5",hit(raw,expected,5,input.length()));
        row.put("enhancedTop1",hit(improved,expected,1,input.length())).put("enhancedTop5",hit(improved,expected,5,input.length()));
        row.put("nativeMs",(middle-start)/1e6).put("enhancedMs",(end-middle)/1e6);
        row.put("native",summary(raw)).put("enhanced",summary(improved)); rows.put(row);
    }
    private static boolean hit(List<Candidate> candidates, List<String> expected, int n, int length) {
        for (int i = 0; i < Math.min(n,candidates.size()); i++) if (candidates.get(i).consumed == length && expected.contains(candidates.get(i).text)) return true; return false;
    }
    private static JSONArray summary(List<Candidate> candidates) throws Exception {
        JSONArray result = new JSONArray();
        for (int i=0;i<Math.min(5,candidates.size());i++) {
            Candidate c = candidates.get(i); result.put(new JSONObject().put("text",c.text).put("pinyin",c.pinyin).put("correction",c.correction).put("consumed",c.consumed));
        }
        return result;
    }
}
