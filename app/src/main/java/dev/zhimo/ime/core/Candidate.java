package dev.zhimo.ime.core;

/** An immutable candidate; consumed counts ASCII keystrokes, never UTF-16 text. */
public final class Candidate {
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
        this(text, pinyin, consumed, memoryId, Double.NaN, new int[0], "", false, false);
    }
    // JNI constructor. Tokens are transient LM context, never persisted in memory.
    public Candidate(String text, String pinyin, int consumed, double score, int[] tokens) {
        this(text, pinyin, consumed, null, score, tokens, "", false, false);
    }
    private Candidate(String text, String pinyin, int consumed, String memoryId, double score,
                      int[] tokens, String correction, boolean prediction, boolean hotword) {
        this.text = text; this.pinyin = pinyin; this.consumed = consumed;
        this.memoryId = memoryId; this.personal = memoryId != null;
        this.score = score; this.tokens = tokens.clone(); this.correction = correction; this.prediction = prediction; this.hotword = hotword;
    }
    public Candidate personal(String id, int length) { return new Candidate(text, pinyin, length, id, score, tokens, correction, false, hotword); }
    public Candidate corrected(String code, int length) { return new Candidate(text, pinyin, length, null, score, tokens, code, false, false); }
    public Candidate trending() { return new Candidate(text, pinyin, consumed, memoryId, score, tokens, correction, prediction, true); }
    public Candidate predicted() { return new Candidate(text, pinyin, 0, null, score, tokens, "", true, false); }
}
