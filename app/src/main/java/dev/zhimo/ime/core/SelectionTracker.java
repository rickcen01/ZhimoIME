package dev.zhimo.ime.core;

import java.util.ArrayList;

/** Distinguishes delayed acknowledgements of our own edits from external cursor movement. */
public final class SelectionTracker {
    private int start = -1, end = -1, composition = -1;
    private static final class Expected {
        final int cursor, composingStart, composingEnd;
        Expected(int cursor, int composingStart) {
            this.cursor = cursor; this.composingStart = composingStart;
            this.composingEnd = composingStart < 0 ? -1 : cursor;
        }
    }
    private final ArrayList<Expected> expected = new ArrayList<>();
    public void reset(int first, int last) { start = first; end = last; composition = -1; expected.clear(); }
    public void finishComposition() {
        expected.clear();
        if (composition >= 0) { composition = -1; expect(); }
    }
    public int selectedLength() { return start < 0 || end < 0 ? -1 : Math.abs(end - start); }
    private int base() { return composition >= 0 ? composition : Math.min(start, end); }
    public void compose(int length) {
        int base = base();
        if (base < 0) return;
        composition = length == 0 ? -1 : base;
        start = end = base + length; expect();
    }
    public void commit(int length) {
        int base = base();
        composition = -1;
        if (base < 0) return;
        start = end = base + length; expect();
    }
    public void deleteBefore(int length) {
        if (end < 0) return;
        start = end = Math.max(0, end - length); composition = -1; expect();
    }
    private void expect() {
        expected.add(new Expected(end, composition));
        if (expected.size() > 128) expected.remove(0);
    }
    public boolean acknowledge(int first, int last, int composingStart, int composingEnd) {
        if (first != last) return false;
        // Different composition cycles can reuse the same cursor position after
        // pinyin contracts into Han text. Match the whole span, oldest first.
        for (int i = 0; i < expected.size(); i++) {
            Expected update = expected.get(i);
            if (update.cursor == last && update.composingStart == composingStart && update.composingEnd == composingEnd) {
                expected.subList(0, i + 1).clear();
                return true; // Never rewind predicted cursor to an older acknowledged edit.
            }
        }
        return false;
    }
    /** An editor cursor move can leave the old composing span alive until our finish request arrives. */
    public void finishAt(int first, int last) {
        reset(first, last);
        if (first >= 0 && first == last) expect();
    }
    public void external(int first, int last) { reset(first, last); }
}
