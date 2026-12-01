package dev.zhimo.ime.core;

/** Sizing policy for expanded candidates, independent of the Android view hierarchy. */
public final class CandidateGridLayout {
    private CandidateGridLayout() {}

    public static int columns(int availableDp) {
        if (availableDp < 300) return 2;
        return availableDp < 375 ? 3 : 4;
    }

    public static int span(int availablePx, int columns, float desiredPx) {
        if (availablePx <= 0) return columns;
        return Math.min(columns, Math.max(1, (int) Math.ceil(desiredPx * columns / availablePx)));
    }
}
