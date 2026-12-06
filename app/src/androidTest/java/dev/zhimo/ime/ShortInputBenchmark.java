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
    private String checkLearned;
    private boolean checkOrder;
    private String diagnostic;
    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        fixtures = arguments.getString("cases");
        checkLearned = arguments.getString("verifyMemory");
        checkOrder = "yes".equals(arguments.getString("candidateOrder"));
        diagnostic = arguments.getString("diagnostic");
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try (NativeEngine engine = new NativeEngine()) {
            if (checkLearned != null) {
                boolean repeated = "repeat".equals(checkLearned);
                String text = repeated ? "不错不错" : "背景";
                String reading = repeated ? "bu'cuo'bu'cuo" : "bei'jing";
                String typed = repeated ? "buchuobuchuo" : "beji";
                for (MemoryEntry entry : MemoryFixtures.all(MemoryVault.get(getTargetContext()))) {
                    if (entry.scope.equals("dev.zhimo.ime.test") && entry.text.equals(text)
                            && entry.code.equals(reading) && entry.aliases.contains(typed)) {
                        result.putString("stream", "PASS canonical " + reading + " and original " + typed
                                + " alias persisted for the synthetic editor");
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
            if (checkOrder) for (JSONObject row : cases) inspectOrder(engine, row);
            JSONObject json = new JSONObject().put("initializationMs", initMs).put("rows", new JSONArray(cases));
            result.putString("stream", "RANKS_JSON" + json + "END_RANKS");
            finish(-1, result);
        } catch (Exception | AssertionError failure) {
            result.putString("stream", failure.toString());
            finish(0, result);
        }
    }
    private static void inspectOrder(NativeEngine engine, JSONObject row) throws Exception {
        String code = row.getString("input"), lock = row.getString("lock");
        boolean t9 = row.getString("group").equals("t9");
        List<Candidate> enabled = engine.candidates(code, t9, lock, new int[0], true);
        List<Candidate> disabled = engine.candidates(code, t9, lock, new int[0], false);
        List<String> regular = new ArrayList<>(), rawRegular = new ArrayList<>(), fixes = new ArrayList<>();
        JSONArray repairPositions = new JSONArray(), rawTop = new JSONArray();
        for (int i = 0; i < enabled.size(); i++) {
            Candidate c = enabled.get(i);
            if (!c.correction.isEmpty()) {
                fixes.add(c.text);
                repairPositions.put(i + 1);
            } else if (!regular.contains(c.text)) regular.add(c.text);
        }
        for (Candidate c : disabled) {
            if (!c.correction.isEmpty()) throw new AssertionError("disabled correction returned a repair");
            if (rawTop.length() < 5) rawTop.put(c.text);
            if (!fixes.contains(c.text) && !rawRegular.contains(c.text)) rawRegular.add(c.text);
        }
        row.put("repairPositions", repairPositions).put("repairWords", new JSONArray(fixes))
            .put("disabledTop5", rawTop).put("regularOrderPreserved", regular.equals(rawRegular));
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
