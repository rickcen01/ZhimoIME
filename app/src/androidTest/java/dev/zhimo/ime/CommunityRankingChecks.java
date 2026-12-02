package dev.zhimo.ime;

import android.content.Context;
import android.util.Base64;
import dev.zhimo.ime.core.Candidate;
import dev.zhimo.ime.core.CommunityLexicon;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** Native decoding with and without the installed supplemental dictionary, using identical keystrokes. */
final class CommunityRankingChecks {
    static String run(Context context, String encoded) throws Exception {
        long start = System.nanoTime();
        CommunityLexicon words = CommunityWords.get(context).snapshot();
        if (words.size() < 1000) throw new AssertionError("community words missing from installed product");
        JSONObject report = new JSONObject().put("entries", words.size())
                .put("loadMs", (System.nanoTime() - start) / 1_000_000);
        String fixtures = "control\tzhibo\t直播\ncontrol\tqingxujiazhi\t情绪价值\ncontrol\tjushenzhineng\t具身智能\n"
                + "control\tdikongjj\t低空经济\ncontrol\tdyymx\t大语言模型\ncontrol\tjushenzhienng\t具身智能\n"
                + "control\tdayuyanmoxng\t大语言模型\n";
        fixtures += new String(Base64.decode(encoded, Base64.DEFAULT), StandardCharsets.UTF_8);
        JSONArray rows = new JSONArray();
        List<Long> times = new ArrayList<>();
        try (NativeEngine engine = new NativeEngine()) {
            if (!engine.initialize(context)) throw new AssertionError("native engine unavailable");
            for (String row : fixtures.split("\n")) {
                String[] fields = row.split("\t");
                String input = fields[1], target = fields[2];
                List<Candidate> before = engine.candidates(input, false);
                long t = System.nanoTime();
                List<Candidate> after = words.rank(before, input, false, "", true);
                times.add((System.nanoTime() - t) / 1000);
                for (int i = 0; i < Math.min(2, before.size()); i++)
                    if (before.get(i) != after.get(i)) throw new AssertionError("native head changed for " + input);
                rows.put(new JSONObject().put("group", fields[0]).put("input", input).put("target", target)
                        .put("before", rank(before, input, target)).put("after", rank(after, input, target)));
            }
        }
        Collections.sort(times);
        return "COMMUNITY_JSON" + report.put("rankP50us", times.get(times.size() / 2))
                .put("rankP95us", times.get(times.size() * 95 / 100)).put("rows", rows) + "END_COMMUNITY";
    }
    private static int rank(List<Candidate> choices, String input, String text) {
        for (int i = 0; i < choices.size(); i++) {
            Candidate c = choices.get(i);
            if (c.text.equals(text) && c.consumed == input.length()) return i + 1;
        }
        return 0;
    }
}
