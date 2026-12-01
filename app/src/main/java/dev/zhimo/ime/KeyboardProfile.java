package dev.zhimo.ime;

/** Original layouts informed by the products' public screenshots and controls. */
enum KeyboardProfile {
    ZHIMO("zhimo", "知墨默认", "绿灰配色 · 宽空格 · 中英键在左侧", 0xff166b5a, 0xffe7ede4, 0xffcfdec9, 6, 22, 19, 51, false),
    IFLYTEK("iflytek", "讯飞习惯", "蓝灰配色 · 符号在左 · 中英键在空格右侧", 0xff3479c5, 0xffe4eaf1, 0xffccd8e6, 5, 21, 20, 52, true),
    SOGOU("sogou", "搜狗习惯", "紧凑键帽 · 数字符号分键 · 九键侧边重输", 0xff2868b2, 0xffe5e8ed, 0xffcbd2dc, 4, 22, 21, 50, true),
    WETYPE("wetype", "微信习惯", "灰白键帽 · 中英键在右 · 简洁底栏", 0xff079b66, 0xffe2e3e8, 0xffbfc5cd, 7, 23, 20, 52, true),
    GBOARD("gboard", "Gboard 习惯", "圆角键帽 · 空格两侧标点 · 蓝色确认键", 0xff315da8, 0xffe8edf5, 0xffd6e2f8, 15, 22, 20, 52, false),
    SWIFTKEY("swiftkey", "SwiftKey 习惯", "编辑工具靠前 · 数符入口在左 · 双侧标点", 0xff365577, 0xffe4e8ed, 0xffc7d1df, 5, 21, 19, 50, false);

    final String id, title, detail;
    final int accent, surface, function, radius, keySize, candidateSize, height;
    final boolean uppercase;
    final String font;
    KeyboardProfile(String id, String title, String detail, int accent, int surface, int function,
                    int radius, int keySize, int candidateSize, int height, boolean uppercase) {
        this.id = id; this.title = title; this.detail = detail; this.accent = accent;
        this.surface = surface; this.function = function; this.radius = radius;
        this.keySize = keySize; this.candidateSize = candidateSize; this.height = height; this.uppercase = uppercase;
        this.font = "sogou".equals(id) ? "medium" : "system";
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
    float horizontalInset() { return this == SOGOU ? 1.25f : this == WETYPE ? 2.5f : 2f; }
    float verticalInset() { return this == SOGOU ? 2f : this == GBOARD || this == WETYPE ? 3.5f : 2.75f; }
    float spaceWeight() {
        switch (this) {
            case WETYPE: case SOGOU: return 3.6f;
            case IFLYTEK: return 4f;
            case GBOARD: return 4.8f;
            default: return 4.3f;
        }
    }
}
