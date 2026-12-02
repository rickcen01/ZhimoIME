package dev.zhimo.ime;

import android.app.Instrumentation;
import android.os.Bundle;
import android.util.Base64;
import dev.zhimo.ime.core.Candidate;
import dev.zhimo.ime.core.MemoryEntry;
import dev.zhimo.ime.core.Personalizer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Runs against the installed product's engine and public candidate order, with no history. */
public final class ShortInputBenchmark extends Instrumentation {
    private String fixtures;
    private boolean checkLearned;
    private String diagnostic;
    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        fixtures = arguments.getString("cases");
        checkLearned = "yes".equals(arguments.getString("verifyMemory"));
        diagnostic = arguments.getString("diagnostic");
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try (NativeEngine engine = new NativeEngine()) {
            if (checkLearned) {
                for (MemoryEntry entry : MemoryVault.get(getTargetContext()).snapshot()) {
                    if (entry.scope.equals("dev.zhimo.ime.test") && entry.text.equals("背景")
                            && entry.code.equals("bei'jing") && entry.aliases.contains("beji")) {
                        result.putString("stream", "PASS canonical bei'jing and original beji alias persisted for the synthetic editor");
                        finish(-1, result); return;
                    }
                }
                throw new AssertionError("missing canonical reading or original typed alias");
            }
            long init = System.nanoTime();
            if (!engine.initialize(getTargetContext())) throw new AssertionError("engine could not initialize");
            long initMs = (System.nanoTime() - init) / 1_000_000;
            if (diagnostic != null) {
                JSONObject report = new JSONObject();
                java.lang.reflect.Field field = NativeEngine.class.getDeclaredField("handle");
                field.setAccessible(true);
                java.lang.reflect.Method correct = NativeEngine.class.getDeclaredMethod("correct", long.class, String.class,
                        boolean.class, String.class, int[].class);
                correct.setAccessible(true);
                long handle = field.getLong(engine);
                for (String code : diagnostic.split(",")) {
                    List<Candidate> raw = engine.rawCandidates(code, false, "", new int[0]);
                    Candidate[] fixes = (Candidate[]) correct.invoke(null, handle, code, false, "", new int[0]);
                    report.put(code, new JSONObject().put("raw", scores(raw)).put("correct", scores(java.util.Arrays.asList(fixes))));
                }
                result.putString("stream", "SCORES_JSON" + report + "END_SCORES");
                finish(-1, result); return;
            }
            String source = new String(Base64.decode(fixtures, Base64.DEFAULT), StandardCharsets.UTF_8);
            List<JSONObject> cases = new ArrayList<>();
            for (String row : source.split("\\n")) {
                String[] fields = row.split("\\t");
                if (fields.length < 3) continue;
                cases.add(new JSONObject().put("group", fields[0]).put("input", fields[1])
                        .put("expected", fields[2]).put("lock", fields.length > 3 ? fields[3] : "")
                        .put("queryUs", new JSONArray()));
            }
            List<JSONObject> order = new ArrayList<>(cases);
            engine.candidates("zaijian", false);
            for (int pass = 0; pass < 3; pass++) {
                for (JSONObject row : order) {
                    String code = row.getString("input"), lock = row.getString("lock");
                    boolean numeric = row.getString("group").equals("t9");
                    long start = System.nanoTime();
                    List<Candidate> items = engine.candidates(code, numeric, lock, new int[0], true);
                    items = Personalizer.rank(items, Collections.emptyList(), code, numeric, lock, "qa", 0);
                    row.getJSONArray("queryUs").put((System.nanoTime() - start) / 1000L);
                    if (pass == 0) {
                        int rank = 0;
                        JSONArray top = new JSONArray();
                        for (int i = 0; i < items.size(); i++) {
                            Candidate c = items.get(i);
                            if (i < 9) top.put(c.text);
                            if (rank == 0 && c.consumed == code.length() && c.text.equals(row.getString("expected")))
                                rank = i + 1;
                        }
                        row.put("rank", rank).put("top9", top);
                    }
                }
                Collections.rotate(order, 23);
            }
            JSONObject json = new JSONObject().put("initializationMs", initMs).put("rows", new JSONArray(cases));
            result.putString("stream", "RANKS_JSON" + json + "END_RANKS");
            finish(-1, result);
        } catch (Exception | AssertionError failure) {
            result.putString("stream", failure.toString());
            finish(0, result);
        }
    }
    private static JSONArray scores(List<Candidate> items) throws Exception {
        JSONArray scores = new JSONArray();
        for (int i = 0; i < Math.min(3, items.size()); i++) {
            Candidate c = items.get(i);
            scores.put(new JSONObject().put("word", c.text).put("reading", c.pinyin)
                    .put("length", c.consumed).put("score", Double.isFinite(c.score) ? c.score : JSONObject.NULL));
        }
        return scores;
    }
}
