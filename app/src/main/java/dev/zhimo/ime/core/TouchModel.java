package dev.zhimo.ime.core;

import java.nio.ByteBuffer;
import java.util.Base64;

/**
 * Per-layout spatial model. All distances are fractions of a key pitch.
 * Keep bounded sufficient statistics only, without events, timestamps or sequences.
 */
public final class TouchModel {
    private static final String[] ROWS = {"qwertyuiop", "asdfghjkl", "zxcvbnm", "23", "456", "789"};
    private static final int KEYS = 34;
    private static final int[] ROW = new int[KEYS];
    static {
        for (int r = 0; r < ROWS.length; r++)
            for (int i = 0; i < ROWS[r].length(); i++) ROW[id(ROWS[r].charAt(i))] = r;
    }
    public static int id(char c) {
        if (c >= 'a' && c <= 'z') return c - 'a';
        return c >= '2' && c <= '9' ? 26 + c - '2' : -1;
    }
    private static float clip(float x, float max) { return Math.max(-max, Math.min(max, x)); }
    private final float[] weight = new float[KEYS + ROWS.length];
    private final float[] x = new float[weight.length], y = new float[weight.length];
    private int samples;

    public int samples() { return samples; }

    public boolean observe(int k, float dx, float dy, boolean correction) {
        if (k < 0 || k >= KEYS || !Float.isFinite(dx) || !Float.isFinite(dy)) return false;
        float extent = Math.max(Math.abs(dx), Math.abs(dy));
        // Do not train on the ambiguous band without explicit correction.
        if (correction ? extent > .85f || extent < .35f : extent > .415f) return false;
        float tx = clip(dx, .36f), ty = clip(dy, .36f);
        update(k, tx, ty, correction ? 4 : 1, 36);
        update(KEYS + ROW[k], tx, ty, correction ? 1.5f : 1, 96);
        samples = Math.min(1000000, samples + 1);
        return true;
    }
    private void update(int i, float dx, float dy, float strength, int cap) {
        weight[i] = Math.min(cap, weight[i] + strength);
        float rate = strength / weight[i];
        x[i] += (dx - x[i]) * rate;
        y[i] += (dy - y[i]) * rate;
    }
    // Sparse keys borrow the row mean. Both estimates shrink towards the
    // default centre. Equal-variance Gaussians give a squared-distance score.
    private float offset(int k, float[] axis) {
        int row = KEYS + ROW[k];
        float local = weight[k], group = weight[row];
        if (local < 6 && group < 18) return 0;
        float shared = group < 18 ? 0 : axis[row] * group / (group + 20);
        return clip((local * axis[k] + 8 * shared) / (local + 8), .18f);
    }
    public float offsetX(int k) { return offset(k, x); }
    public float offsetY(int k) { return offset(k, y); }

    public static final class Layout {
        public final int heightDp, bottomDp;
        private final float[] widths = new float[KEYS], centers = new float[KEYS];
        public float extraWidth(int id) { return id < 0 ? 0 : widths[id]; }
        public float shift(int id) { return centers[id]; }
        private Layout(int height, int bottom) { heightDp = height; bottomDp = bottom; }
    }
    public static final Layout DEFAULT = new Layout(0, 0);
    /** Snapshot once between typing sessions. Adjacent keys share a boundary,
     * so the row width and the positions of function keys stay unchanged. */
    public Layout layout(boolean numeric) {
        if (samples < 64) return DEFAULT;
        int start = numeric ? 3 : 0;
        int top = KEYS + start, bottom = top + 2;
        int height = 0, pad = 0;
        if (weight[top] >= 10 && weight[bottom] >= 10 && weight[top + 1] >= 8) {
            float span = y[bottom] - y[top];
            height = Math.round(clip(span * 9, 2));
            float mean = (y[top] + y[top + 1] + y[bottom]) / 3;
            pad = Math.round(clip(-mean * 26 - 2.5f * height, 5));
        }
        Layout out = new Layout(height, pad);
        for (int r = start; r < start + 3; r++) {
            String row = ROWS[r];
            float left = 0;
            for (int i = 0; i < row.length(); i++) {
                int k = id(row.charAt(i));
                float right = 0;
                if (i + 1 < row.length()) {
                    int next = id(row.charAt(i + 1));
                    if (weight[k] + weight[next] >= 8)
                        right = clip((offsetX(k) + offsetX(next)) * .21f, .05f);
                }
                out.widths[k] = right - left;
                out.centers[k] = (left + right) * .5f;
                left = right;
            }
        }
        return out;
    }
    /** Serialized form is fixed-size. Refuse invalid or incompatible calibration. */
    public String encode() {
        ByteBuffer bytes = ByteBuffer.allocate(4 + weight.length * 12).putInt(samples);
        for (int i = 0; i < weight.length; i++) bytes.putFloat(weight[i]).putFloat(x[i]).putFloat(y[i]);
        return Base64.getEncoder().encodeToString(bytes.array());
    }
    public static TouchModel decode(String saved) {
        TouchModel out = new TouchModel();
        if (saved == null || saved.length() > 768) return out;
        try {
            ByteBuffer bytes = ByteBuffer.wrap(Base64.getDecoder().decode(saved));
            if (bytes.remaining() != 4 + out.weight.length * 12) return out;
            out.samples = bytes.getInt();
            if (out.samples < 0 || out.samples > 1000000) return new TouchModel();
            for (int i = 0; i < out.weight.length; i++) {
                out.weight[i] = bytes.getFloat(); out.x[i] = bytes.getFloat(); out.y[i] = bytes.getFloat();
                if (!(out.weight[i] >= 0 && out.weight[i] <= 96 && Math.abs(out.x[i]) <= .361f
                        && Math.abs(out.y[i]) <= .361f)) return new TouchModel();
            }
            return out;
        } catch (IllegalArgumentException e) { return new TouchModel(); }
    }
}