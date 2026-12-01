package dev.zhimo.ime;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;

/** Curated literal strings. A key may contain a pair, a grapheme, or a complete operator. */
final class SymbolCatalog {
    static final String RECENT = "最近";
    static final List<String> CATEGORIES = Collections.unmodifiableList(Arrays.asList(
            "常用", "中文", "英文", "数学", "单位", "编程", RECENT, "括号", "序号", "箭头",
            "货币", "图形", "标注", "拼音", "注音", "音标", "希腊", "假名", "全角"));
    private static String range(int first, int last) {
        StringBuilder out = new StringBuilder();
        for (int cp = first; cp <= last; cp++) out.append(' ').appendCodePoint(cp);
        return out.toString();
    }
    private static List<String> entries(String value) {
        return Collections.unmodifiableList(new ArrayList<>(new LinkedHashSet<>(Arrays.asList(value.trim().split(" +")))));
    }
    private static final List<String> ASCII = entries("! ? , . : ; ' \" ( ) [ ] { } / \\ @ # $ % & * + - = _ ~ ^ | < > "+(char)96);
    private static final List<String> COMMON = entries("！ ？ 、 ： ； @ # ￥ % & 😊 👍 （ ） 「 」 《 》 ， 。 “ ” …… —— · ～ 【 】 × ÷ ℃ ① → ✓ ♥ ★");
    private static final List<String> CODE = entries("{ } [ ] < > | ~ "+(char)96+" ^ _ \\ / * = ; : # ( ) ! @ $ % & + - ? . , ' \" == != <= >= && || -> => :: += -= *= /= ++ -- // /* */ ** ?? ?. === !== << >> </ /> [] {} () #! ../ ./ https://");
    private static final List<List<String>> CATALOG = Arrays.asList(
            COMMON,
            entries("， 。 ！ ？ 、 ； ： “ ” ‘ ’ （ ） 《 》 【 】 …… —— · ～ … — 〈 〉 「 」 『 』 〔 〕 〖 〗 〝 〞 〃 ﹏ ﹑ ﹔ ﹕ ︰ ︱ ﹁ ﹂ ﹃ ﹄ ※ 々 〇 〆 〠 ···"),
            ASCII,
            entries("+ − × ÷ = ≠ ± ≈ < > ≤ ≥ √ ∞ π % ^ * ∓ ≡ ≅ ≃ ≪ ≫ ∝ ∑ ∏ ∫ ∬ ∭ ∮ ∂ ∇ ∆ ∠ ∟ ⊥ ∥ ∵ ∴ ∀ ∃ ∄ ∈ ∉ ∋ ∌ ∪ ∩ ∅ ⊂ ⊃ ⊆ ⊇ ⊄ ⊈ ⊕ ⊗ ∧ ∨ ¬ ⇒ ⇔ ∼ ≉ ⌊ ⌋ ⌈ ⌉ ∛ ∜ ƒ ℕ ℤ ℚ ℝ ℂ ℵ ∶ ∷ ∣ ∤ ⋅ ∘ ≔ ≜ ½ ⅓ ⅔ ¼ ¾ ⅕ ⅖ ⅗ ⅘ ⅙ ⅚ ⅛ ⅜ ⅝ ⅞"),
            entries("℃ ℉ ° ㎡ ㎥ km cm mm kg mg mL kWh ¥ € £ ‰ μm Ω K K °C °F hp W kW MW Wh kJ J N Pa kPa MPa hPa Hz kHz MHz GHz V mV kV A mA μA Ω kΩ MΩ F μF nF pF H mH T Wb lm lx cd dB rpm m m² m³ cm² cm³ mm² mm³ km² km/h m/s m/s² μs ms s min h ns L m³/s g μg t mol mmol ppm ppb bit B KB MB GB TB KiB MiB GiB ‱ ′ ″ Å Å ㎏ ㎎ ㎜ ㎝ ㎞ ㏄"),
            CODE, Collections.emptyList(),
            entries("（ ） ( ) ［ ］ [ ] ｛ ｝ { } 【 】 〔 〕 〖 〗 〘 〙 〚 〛 《 》 〈 〉 ⟨ ⟩ 「 」 『 』 ‹ › « » ‘ ’ “ ” ⌈ ⌉ ⌊ ⌋ ⦅ ⦆ ⟦ ⟧ ︵ ︶ ︷ ︸ ︹ ︺ ︻ ︼ ︽ ︾ ︿ ﹀"),
            entries("⓪ 〇 № #"+range(0x2460,0x2473)+range(0x3251,0x325f)+range(0x32b1,0x32bf)+range(0x2474,0x2487)+range(0x2488,0x249b)+range(0x2160,0x216b)+range(0x2170,0x217b)+range(0x3220,0x3229)+" ⓿ ❶ ❷ ❸ ❹ ❺ ❻ ❼ ❽ ❾ ❿ ⁰ ¹ ² ³ ⁴ ⁵ ⁶ ⁷ ⁸ ⁹ ₀ ₁ ₂ ₃ ₄ ₅ ₆ ₇ ₈ ₉"),
            entries("← ↑ → ↓ ↔ ↕ ↖ ↗ ↘ ↙ ⇐ ⇑ ⇒ ⇓ ⇔ ⇕ ⇖ ⇗ ⇘ ⇙ ↩ ↪ ↺ ↻ ↶ ↷ ⇄ ⇆ ⇋ ⇌ ↰ ↱ ↲ ↳ ↴ ↵ ⇤ ⇥ ⟵ ⟶ ⟷ ⟸ ⟹ ⟺ ➔ ➜ ➡ ⬅ ⬆ ⬇ ⤴ ⤵ ⇢ ⇠ ⇡ ⇣"),
            entries("￥ ¥ $ € £ ¢ ₩ ₹ ₽ ₺ ₫ ฿ ₱ ₪ ₦ ₡ ₲ ₵ ₭ ₮ ₨ ₴ ₸ ₼ ₾ ₿ ₣ ₤ ₧ ₯ ₠ ₢ ₥ ₳ ₰ ¤ 元 圆 角 分 RMB CNY USD HK$ NT$ A$ C$ NZ$ S$ CHF EUR JPY GBP"),
            entries("● ○ ◉ ◎ ◌ ◇ ◆ ◈ □ ■ ▪ ▫ ▣ ▤ ▥ ▦ ▧ ▨ ▩ △ ▲ ▽ ▼ ◁ ◀ ▷ ▶ ▸ ◂ ▴ ▾ ◐ ◑ ◒ ◓ ◢ ◣ ◤ ◥ ★ ☆ ✦ ✧ ✩ ✪ ✫ ✬ ✭ ✮ ✯ ✰ ✱ ✲ ✳ ✴ ✵ ✶ ✷ ✸ ✹ ✺ ✻ ✼ ✽ ✾ ✿ ❀ ❁ ❂ ❃ ❄ ❅ ❆ ❖ ♠ ♡ ♥ ♢ ♦ ♣ ♧ ♤ ♩ ♪ ♫ ♬ ♭ ♮ ♯ ☀ ☁ ☂ ☃ ☾ ☽"),
            entries("※ ★ ☆ · • ‣ ⁃ ․ ∙ ‥ … ⋯ ⋮ ⋰ ⋱ ✓ ✔ ✗ ✘ ☑ ☒ ☐ © ® ™ ℠ ℗ § ¶ † ‡ № ℡ ℅ ℮ ☎ ⌘ ⌥ ⇧ ⌃ ⎋ ⏎ ⇥ ␣ ⌫ ⌦ ⏏ ⏭ ⏮ ⏸ ▶ ▌ 〽 〒 〓 ♂ ♀ ♻ ⚠ ☞ ☛ ☜ ☚"),
            entries("ā á ǎ à ē é ě è ī í ǐ ì ō ó ǒ ò ū ú ǔ ù ǖ ǘ ǚ ǜ ü ê ń ň ǹ ḿ Ā Á Ǎ À Ē É Ě È Ī Í Ǐ Ì Ō Ó Ǒ Ò Ū Ú Ǔ Ù Ǖ Ǘ Ǚ Ǜ Ü Ê Ń Ň Ǹ Ḿ"),
            entries(range(0x3105,0x3129)+" ˉ ˊ ˇ ˋ ˙"),
            entries("ɑ ɒ æ ʌ ə ɚ ɜ ɝ ɛ ɪ ʊ ɔ ɐ ɘ ɞ ɤ ɨ ɯ ɵ ʉ ʏ ɶ ø œ ɕ ʑ ʃ ʒ θ ð ŋ ɲ ɳ ɴ ɡ ɣ ɸ β ç ʝ χ ʁ ɬ ɮ ʂ ʐ ɹ ɻ ɾ ɽ ʔ ʕ ʜ ʢ ʡ ʍ ɥ ʎ ɫ ɱ ʋ ʰ ʲ ʷ ʱ ˈ ˌ ː ˑ ˥ ˦ ˧ ˨ ˩ tʃ dʒ ts dz aɪ aʊ eɪ ɔɪ əʊ"),
            entries(range(0x391,0x3a1)+range(0x3a3,0x3a9)+range(0x3b1,0x3c9)+" ϑ ϕ ϵ ϖ ϱ"),
            entries(range(0x3041,0x3096)+range(0x30a1,0x30fa)+" ー ゝ ゞ ヽ ヾ ・ ゛ ゜"),
            entries(range(0xff01,0xff5e)+" ￠ ￡ ￢ ￣ ￤ ￥ ￦"));
    static List<String> categories(boolean asciiOnly, boolean privateMode) {
        if (asciiOnly) return Arrays.asList("常用", "英文", "编程");
        if (!privateMode) return CATEGORIES;
        List<String> allowed = new ArrayList<>(CATEGORIES); allowed.remove(RECENT); return allowed;
    }
    static List<String> symbols(String group, boolean english) {
        if ("常用".equals(group) && english) return ASCII;
        return CATALOG.get(CATEGORIES.indexOf(group));
    }
    private SymbolCatalog() {}
}
