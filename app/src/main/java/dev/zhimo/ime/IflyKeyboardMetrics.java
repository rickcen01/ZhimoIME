package dev.zhimo.ime;

/** Portrait proportions measured from a 1200 px-wide, 520 dpi keyboard. */
final class IflyKeyboardMetrics {
    static final int SIDE = 10, TOOLBAR = 130, ROW = 181, GAP_X = 8, GAP_Y = 13, FOOT = 175;
    private IflyKeyboardMetrics() {}

    static float bottomWeight(String command) {
        switch (command) {
            case "SYMBOL": case "ENTER": return 178;
            case "NUMBER": case "LANG": return 136;
            case "SPACE": return 312;
            default: return 120;
        }
    }
}
