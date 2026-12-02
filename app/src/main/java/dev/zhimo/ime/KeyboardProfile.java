package dev.zhimo.ime;

/** Original layouts informed by the products' public screenshots and controls. */
enum KeyboardProfile {
    ZHIMO("zhimo", "知墨默认", "绿灰配色 · 宽空格 · 中英键在左侧", 0xff166b5a, 0xffe7ede4, 0xffcfdec9, 6, 22, 19, 51, false, null),
    IFLYTEK("iflytek", "讯飞习惯", "灰白圆角键帽 · 空格两侧标点 · 右侧中英键", 0xff445a68, 0xffe5e6e8, 0xffcecfd1, 7, 20, 20, 52, true, null),
    SOGOU("sogou", "搜狗习惯", "橙色动作键 · 数字符号分键 · 九键侧边重输", 0xffcf5400, 0xffe4e5eb, 0xffcacbd7, 5, 19, 21, 50, true, new Portrait(2160, 214, 316, 198, 278, 284, 26)),
    WETYPE("wetype", "微信习惯", "灰白键帽 · 中英键在右 · 简洁底栏", 0xff078661, 0xffdddfe4, 0xffb7bcc4, 7, 21, 20, 50, true, new Portrait(890, 85.7f, 128, 70, 97, 163, 58)),
    GBOARD("gboard", "Gboard 习惯", "圆角键帽 · 空格两侧标点 · 蓝色确认键", 0xff315da8, 0xffe8edf5, 0xffd6e2f8, 5, 20, 20, 50, false, new Portrait(457, 44.6f, 66, 37, 52, 57, 457f * 212 / 1230)),
    SWIFTKEY("swiftkey", "SwiftKey 习惯", "编辑工具靠前 · 数符入口在左 · 双侧标点", 0xff365577, 0xffe4e8ed, 0xffc7d1df, 3, 23, 19, 55, false, new Portrait(220, 22, 35.3f, 18, 31, 30, 4));

    // Pixels from the reference key face. Gboard’s footer was measured through the system gesture area.
    static final class Portrait {
        final float width, row, insetX, insetY, side, strip, foot;
        Portrait(float width, float pitch, float row, float capWidth, float capHeight,
                 float topToQ, float belowLastCap) {
            this.width = width;
            this.row = row;
            insetX = (pitch - capWidth) / 2;
            insetY = (row - capHeight) / 2;
            side = (width - 10 * pitch) / 2;
            strip = topToQ - insetY;
            foot = belowLastCap - insetY;
        }
    }
    final Portrait portrait;
    final String id, title, detail;
    final int accent, surface, function, radius, keySize, candidateSize, height;
    final boolean uppercase;
    final String font;
    KeyboardProfile(String id, String title, String detail, int accent, int surface, int function,
                    int radius, int keySize, int candidateSize, int height, boolean uppercase, Portrait portrait) {
        this.id = id; this.title = title; this.detail = detail; this.accent = accent;
        this.surface = surface; this.function = function; this.radius = radius;
        this.keySize = keySize; this.candidateSize = candidateSize; this.height = height; this.uppercase = uppercase;
        this.font = "system";
        this.portrait = portrait;
    }
    static KeyboardProfile from(String id) {
        for (KeyboardProfile profile : values()) if (profile.id.equals(id)) return profile;
        return ZHIMO;
    }
    // The default profile keeps the original preference keys, including pre-profile installations.
    String setting(String name) { return this == ZHIMO ? name : id + "." + name; }
    float railFraction() {
        switch (this) {
            case SOGOU: return .165f;
            case IFLYTEK: return .155f;
            case WETYPE: return .14f;
            default: return .15f;
        }
    }
    // Portrait proportions measured on the publishers' QWERTY examples (docs/KEYBOARD_DESIGN.md).
    float referenceRowRatio() {
        return portrait == null ? 0f : portrait.row / portrait.width;
    }
    float sidePaddingDp() {
        switch (this) {
            case SOGOU: return 2.5f;
            case WETYPE: return 7f;
            case SWIFTKEY: return 0f;
            default: return 4f;
        }
    }
    float topPaddingDp() { return this == ZHIMO || this == IFLYTEK ? 3f : 0f; }
    float idleStripDp(boolean landscape) {
        if (landscape) return 48f;
        switch (this) {
            case SOGOU: return 59f;
            case WETYPE: return 54f;
            case GBOARD: case SWIFTKEY: return 44f;
            default: return 54f;
        }
    }
    float rowExtraDp() {
        switch (this) {
            case SOGOU: case WETYPE: case GBOARD: return 2f;
            case SWIFTKEY: return 3f;
            default: return 5f;
        }
    }
    float thirdSideWeight() { return 1.5f; }
    float horizontalInset() {
        switch (this) {
            case SOGOU: case WETYPE: case SWIFTKEY: return 3.25f;
            case GBOARD: return 3f;
            default: return 2f;
        }
    }
    float verticalInset() {
        switch (this) {
            case SOGOU: case WETYPE: return 6.25f;
            case GBOARD: return 5.5f;
            case SWIFTKEY: return 3.5f;
            default: return 2.75f;
        }
    }
    int radiusFor(String action) {
        return this == GBOARD && ("NUMBER".equals(action) || "ENTER".equals(action)) ? 32 : radius;
    }
    boolean centeredHints() { return this == SOGOU || this == SWIFTKEY; }
    boolean showLetterHints() { return this != WETYPE && this != GBOARD; }

    // In units of one letter cell. Field-specific @ and slash keys keep a full cell.
    float bottomWeight(String action, float fallback) {
        switch (this) {
            case SOGOU:
                switch (action) {
                    case "SYMBOL": return 1.5f;
                    case "NUMBER": case "LANG": return 1.2f;
                    case "SPACE": return 2.6f;
                    case "ENTER": return 1.5f;
                    default: return fallback;
                }
            case WETYPE:
                switch (action) {
                    case "NUMBER": case "ENTER": return 2f;
                    case "LANG": return 1.33f;
                    case "SPACE": return 3.67f;
                    default: return fallback;
                }
            case GBOARD:
                switch (action) {
                    case "NUMBER": case "ENTER": return 1.45f;
                    case "LANG": return 1f;
                    case "SPACE": return 4.1f;
                    default: return fallback;
                }
            case SWIFTKEY:
                switch (action) {
                    case "NUMBER": case "LANG": return 1f;
                    case "SPACE": return 4.5f;
                    case "ENTER": return 1.5f;
                    default: return fallback;
                }
            default: return fallback;
        }
    }
    float spaceWeight() {
        switch (this) {
            case WETYPE: case SOGOU: return 3.6f;
            case IFLYTEK: return 4f;
            case GBOARD: return 4.8f;
            default: return 4.3f;
        }
    }
}
