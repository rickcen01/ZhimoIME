package dev.zhimo.ime.core;

/** An immutable candidate; consumed counts ASCII keystrokes, never UTF-16 text. */
public final class Candidate {
    // Values match sime::RepairKind. Evidence is scoped to the current decode.
    static final int GENERIC = 0, PHONETIC = 1, REPETITION = 2;
    final int repairKind;
    public final String text;
    public final String pinyin;
    public final int consumed;
    public final boolean personal;
    public final String memoryId;
    public final double score;
    public final int[] tokens;
    public final String correction;
    public final boolean prediction, hotword;

    public Candidate(String text, String pinyin, int consumed) {
        this(text, pinyin, consumed, null);
    }
    public Candidate(String text, String pinyin, int consumed, String memoryId) {
        this(text, pinyin, consumed, memoryId, Double.NaN, new int[0], "", false, false, GENERIC);
    }
    public Candidate(String text, String pinyin, int consumed, double score, int[] tokens) {
        this(text, pinyin, consumed, score, tokens, GENERIC);
    }
    // JNI constructor. Tokens and search evidence are never persisted in memory.
    public Candidate(String text, String pinyin, int consumed, double score, int[] tokens, int repairKind) {
        this(text, pinyin, consumed, null, score, tokens, "", false, false, repairKind);
    }
    private Candidate(String text, String pinyin, int consumed, String memoryId, double score,
                      int[] tokens, String correction, boolean prediction, boolean hotword, int repairKind) {
        this.text = text; this.pinyin = pinyin; this.consumed = consumed;
        this.memoryId = memoryId; this.personal = memoryId != null;
        this.score = score; this.tokens = tokens.clone(); this.correction = correction; this.prediction = prediction; this.hotword = hotword;
        this.repairKind = repairKind;
    }
    public Candidate personal(String id, int length) { return new Candidate(text, pinyin, length, id, score, tokens, correction, false, hotword, repairKind); }
    public Candidate corrected(String code, int length) { return new Candidate(text, pinyin, length, null, score, tokens, code, false, false, repairKind); }
    public Candidate trending() { return new Candidate(text, pinyin, consumed, memoryId, score, tokens, correction, prediction, true, repairKind); }
    public Candidate predicted() { return new Candidate(text, pinyin, 0, null, score, tokens, "", true, false, GENERIC); }
}
