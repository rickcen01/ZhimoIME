package dev.zhimo.ime;

import android.content.Context;
import android.util.AtomicFile;
import dev.zhimo.ime.core.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;

/** Public snapshots are independent of the encrypted personal vault. All writes replace a complete validated pack. */
final class HotWords {
    static final int MAX_BYTES = 196608;
    static final long DAY = 86400000L;
    static final String MIRROR = "抖音热榜 · 公开归档", OFFICIAL = "抖音开放平台导出", FILE = "本地词包";
    static final class Word {
        final String text, units, initials;
        final PinyinReading reading;
        Word(String text, String units) {
            this.text = text; this.units = units; reading = new PinyinReading(units);
            StringBuilder s = new StringBuilder(); for (String piece : units.split("'")) s.append(piece.charAt(0));
            initials = s.toString();
        }
        int match(String code, boolean numeric, String locked) {
            if (!locked.isEmpty() && !(units + "'").startsWith(locked)) return 9;
            if (code.contains("'")) {
                if (code.equals(units)) return 0;
                return !numeric && reading.matchesPrefixes(code) ? 1 : 9;
            }
            String key = numeric ? reading.digits : reading.flat;
            if (key.equals(code)) return 0;
            if (!numeric && reading.matchesPrefixes(code)) return 1;
            if (code.length() >= 4 && key.startsWith(code)) {
                int first = units.indexOf('\''); int second = first < 0 ? -1 : units.indexOf('\'', first + 1);
                int two = second < 0 ? reading.flat.length() : second - 1;
                if (code.length() >= two) return 2;
            }
            if (!numeric && code.length() >= 3 && initials.startsWith(code)) return 3;
            return 9;
        }
    }
    static final class Pack {
        final long time; final String source; final List<Word> words;
        Pack(long time, String source, List<Word> words) {
            this.time = time; this.source = source; this.words = Collections.unmodifiableList(words);
        }
        boolean usable(long now) { return time <= now + DAY / 24 && time > now - 7 * DAY && !words.isEmpty(); }
        boolean isDouyinBoard() { return MIRROR.equals(source) || OFFICIAL.equals(source); }
        List<Candidate> rank(List<Candidate> base, String input, boolean numeric, String locked, long now) {
            if (!usable(now) || input.length() < 2) return base;
            if (isDouyinBoard()) return rankBoard(base, input, numeric, locked, now);
            List<Candidate> out = new ArrayList<>(base); int inserted = 0;
            int[] qualities = new int[words.size()];
            for (int i = 0; i < words.size(); i++) qualities[i] = words.get(i).match(input, numeric, locked);
            for (int quality = 0; quality < 4; quality++) for (int index = 0; index < words.size(); index++) {
                if (qualities[index] != quality) continue;
                Word w = words.get(index);
                int slot = (quality == 0 ? 1 : quality == 1 ? 2 : 3) + inserted + (now - time > 2 * DAY ? 2 : 0);
                Candidate item = new Candidate(w.text, w.units, input.length());
                for (int i = 0; i < out.size(); i++) if (out.get(i).text.equals(w.text)) {
                    Candidate original = out.remove(i);
                    if (original.consumed == input.length() && original.correction.isEmpty()) { item = original; slot = Math.min(slot, i); }
                    break;
                }
                out.add(Math.min(slot, out.size()), item.trending(Candidate.Trend.LOCAL_PACK));
                if (++inserted == 2) return out;
            }
            return out;
        }
        private List<Candidate> rankBoard(List<Candidate> base, String input, boolean numeric, String locked, long now) {
            if (base.size() < 2) return base;
            // After two days accept only whole readings or prefixes covering every syllable.
            int bestQuality = now - time > 2 * DAY ? 2 : 4;
            Word best = null;
            for (Word word : words) {
                if (word.text.equals(base.get(0).text) || word.text.equals(base.get(1).text)) continue;
                int quality = word.match(input, numeric, locked);
                if (quality >= bestQuality) continue;
                best = word;
                bestQuality = quality;
                if (quality == 0) break;
            }
            if (best == null) return base;
            Candidate pick = new Candidate(best.text, best.units, input.length());
            List<Candidate> ranked = new ArrayList<>(base.size() + 1);
            ranked.addAll(base.subList(0, 2));
            for (int i = 2; i < base.size(); i++) {
                Candidate item = base.get(i);
                if (!item.text.equals(best.text)) ranked.add(item);
                else if (item.consumed == input.length() && item.correction.isEmpty()) pick = item;
            }
            ranked.add(2, pick.trending(Candidate.Trend.DOUYIN_BOARD));
            return ranked;
        }
    }
    private static final java.util.regex.Pattern QUOTED = java.util.regex.Pattern.compile("《([^《》]{2,16})》|“([^“”]{2,16})”");
    private static final String[] TOPIC_ENDINGS = {"是什么梗", "这个梗", "是什么梗啊", "的梗火了"};
    private static final Pack EMPTY = new Pack(0, "", Collections.emptyList());
    private static HotWords instance;
    static synchronized HotWords get(Context context) {
        if (instance == null) instance = new HotWords(context.getApplicationContext());
        return instance;
    }
    private final AtomicFile file;
    private final Context context;
    private volatile Pack current;
    private HotWords(Context context) {
        this.context = context; file = new AtomicFile(new File(context.getNoBackupFilesDir(), "hotwords-v1.json"));
    }
    Pack snapshot() {
        Pack result = current;
        if (result == null) synchronized (this) {
            if (current == null) {
                try (InputStream in = file.openRead()) { current = readPack(document(read(in)), true); }
                catch (Exception e) { current = EMPTY; }
            }
            result = current;
        }
        return result;
    }
    static byte[] read(InputStream input) throws IOException {
        if (input == null) throw new IOException("无法打开词包");
        ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] buf = new byte[4096]; int n;
        while ((n = input.read(buf)) != -1) {
            if (out.size() + n > MAX_BYTES) throw new IOException("词包超过 192 KB");
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }
    private static JSONObject document(byte[] bytes) throws JSONException, IOException {
        if (bytes == null || bytes.length > MAX_BYTES) throw new IOException("词包大小无效");
        return new JSONObject(new String(bytes, StandardCharsets.UTF_8));
    }
    synchronized Pack install(byte[] bytes, boolean online, long now) throws Exception {
        JSONObject json = document(bytes);
        Pack next = json.has("boards") ? fromBoard(json) : !online && json.has("data") ? fromOfficial(json)
                : !online ? readPack(json, false) : null;
        if (next == null || !next.usable(now)) throw new IOException("榜单为空、超过七天或时间异常");
        Pack before = snapshot();
        if (next.source.equals(before.source) && next.time < before.time) throw new IOException("本机已有更新的词包");
        JSONArray words = new JSONArray();
        for (Word w : next.words) words.put(new JSONArray().put(w.text).put(w.units));
        byte[] clean = new JSONObject().put("zhimoHotwords", 1).put("published", next.time).put("source", next.source)
                .put("words", words).toString().getBytes(StandardCharsets.UTF_8);
        FileOutputStream stream = file.startWrite();
        try { stream.write(clean); file.finishWrite(stream); }
        catch (IOException e) { file.failWrite(stream); throw e; }
        current = next;
        return next;
    }
    synchronized void clear() { file.delete(); current = EMPTY; }
    private Pack fromBoard(JSONObject json) throws Exception {
        if (json.getInt("schema_version") != 1) throw new IOException("榜单格式暂不支持");
        JSONArray boards = json.getJSONArray("boards");
        for (int i = 0; i < boards.length(); i++) {
            JSONObject b = boards.getJSONObject(i);
            if ("douyin".equals(b.getString("platform")) && b.getBoolean("ok"))
                return titles(b.getJSONArray("items"), "title", OffsetDateTime.parse(b.getString("fetched_at")).toInstant().toEpochMilli(), MIRROR);
        }
        throw new IOException("来源暂时没有抖音榜单");
    }
    private Pack fromOfficial(JSONObject json) throws Exception {
        JSONObject data = json.getJSONObject("data"), extra = json.optJSONObject("extra");
        if (data.getInt("error_code") != 0 || (extra != null && extra.optInt("error_code", 0) != 0)) throw new IOException("开放平台返回了错误");
        long time = LocalDateTime.parse(data.getString("active_time").replace(' ', 'T')).toInstant(ZoneOffset.ofHours(8)).toEpochMilli();
        return titles(data.getJSONArray("list"), "sentence", time, OFFICIAL);
    }
    private Pack titles(JSONArray rows, String field, long time, String source) throws Exception {
        if (rows.length() > 256) throw new IOException("词条超过上限");
        HotReadings readings = new HotReadings(context);
        List<Word> words = new ArrayList<>(); Set<String> seen = new HashSet<>();
        for (int i = 0; i < rows.length(); i++) {
            String title = rows.getJSONObject(i).getString(field).trim();
            if (!validTitle(title)) continue;
            addTitle(words, seen, readings, title);
            java.util.regex.Matcher matches = QUOTED.matcher(title);
            while (matches.find()) addTitle(words, seen, readings, matches.group(1) != null ? matches.group(1) : matches.group(2));
            for (String suffix : TOPIC_ENDINGS) if (title.endsWith(suffix)) {
                String topic = title.substring(0, title.length() - suffix.length()).trim();
                if (topic.length() <= 16) addTitle(words, seen, readings, topic);
            }
        }
        return new Pack(time, source, words);
    }
    private static void addTitle(List<Word> words, Set<String> seen, HotReadings readings, String text) {
        if (words.size() >= 256 || !validTitle(text) || !seen.add(text)) return;
        String units = readings.code(text);
        if (validCode(units)) words.add(new Word(text, units));
    }
    private static Pack readPack(JSONObject json, boolean stored) throws Exception {
        if (json.getInt("zhimoHotwords") != 1) throw new IOException("词包版本不支持");
        JSONArray rows = json.getJSONArray("words"); List<Word> words = new ArrayList<>(); Set<String> seen = new HashSet<>();
        if (rows.length() > 256) throw new IOException("词条超过上限");
        for (int i = 0; i < rows.length(); i++) {
            JSONArray row = rows.getJSONArray(i); String title = row.getString(0), units = row.getString(1);
            if (!validTitle(title) || !validCode(units)) throw new IOException("词条文字或拼音无效");
            if (seen.add(title)) words.add(new Word(title, units));
        }
        return new Pack(json.getLong("published"), stored ? json.getString("source") : FILE, words);
    }
    private static boolean validTitle(String title) {
        return title.length() >= 2 && title.codePointCount(0, title.length()) <= 36 && title.length() <= 72
                && title.codePoints().anyMatch(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN)
                && title.codePoints().allMatch(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN
                        || (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                        || " ·，。！？、：‘’“”《》-.+%".indexOf(c) >= 0);
    }
    private static boolean validCode(String code) { return code.length() <= 80 && code.matches("[a-z]+('[a-z]+)*"); }
}
