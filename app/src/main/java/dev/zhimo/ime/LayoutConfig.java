package dev.zhimo.ime;

import org.json.JSONObject;
import org.json.JSONException;
import java.util.Arrays;
import java.util.Iterator;

/** Bounded, versioned layout interchange. Validate every value before changing preferences. */
final class LayoutConfig {
    static final int MAX_BYTES = 16384;
    private static final String[] KEYS = {"zhimoKeyboard", "profile", "height", "bottomSpace", "hand", "t9", "numberRow", "keySize", "candidateSize", "font", "candidateToolsLeft"};
    static JSONObject read(java.io.InputStream input) throws java.io.IOException, JSONException {
        if (input == null) throw new java.io.IOException("无法打开布局文件");
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[2048]; int count;
        while ((count = input.read(buffer)) != -1) {
            if (bytes.size() + count > MAX_BYTES) throw new JSONException("配置文件过大");
            bytes.write(buffer, 0, count);
        }
        String source = java.nio.charset.StandardCharsets.UTF_8.newDecoder()
                .decode(java.nio.ByteBuffer.wrap(bytes.toByteArray())).toString();
        return validate(source);
    }
    static JSONObject export(Prefs prefs) throws JSONException {
        return new JSONObject().put("zhimoKeyboard", 2).put("profile", prefs.profile().id)
                .put("height", prefs.height()).put("bottomSpace", prefs.bottomSpace()).put("hand", prefs.hand())
                .put("t9", prefs.t9()).put("numberRow", prefs.numberRow()).put("keySize", prefs.keySize())
                .put("candidateSize", prefs.candidateSize()).put("font", prefs.font()).put("candidateToolsLeft", prefs.candidateToolsLeft());
    }
    static JSONObject validate(String source) throws JSONException {
        if (source.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_BYTES) throw new JSONException("配置文件过大");
        org.json.JSONTokener reader = new org.json.JSONTokener(source);
        Object parsed = reader.nextValue();
        if (!(parsed instanceof JSONObject) || reader.nextClean() != 0) throw new JSONException("需要完整的布局对象");
        JSONObject value = (JSONObject) parsed;
        for (Iterator<String> keys = value.keys(); keys.hasNext();) {
            if (!Arrays.asList(KEYS).contains(keys.next())) throw new JSONException("配置包含未知选项");
        }
        integer(value, "zhimoKeyboard", 1, 2);
        if (value.getInt("zhimoKeyboard") == 2) {
            if (!(value.get("candidateToolsLeft") instanceof Boolean)) throw new JSONException("候选栏位置格式不正确");
        } else if (value.has("candidateToolsLeft")) throw new JSONException("布局版本不支持候选栏位置");
        String id = value.getString("profile");
        if (!KeyboardProfile.from(id).id.equals(id)) throw new JSONException("未知布局预设");
        integer(value, "height", 40, 64); integer(value, "bottomSpace", 0, 24);
        integer(value, "keySize", 18, 26); integer(value, "candidateSize", 16, 24);
        if (!Arrays.asList("full", "left", "right").contains(value.getString("hand"))) throw new JSONException("未知单手布局");
        if (!Arrays.asList("system", "medium", "light").contains(value.getString("font"))) throw new JSONException("未知字重");
        if (!(value.get("t9") instanceof Boolean) || !(value.get("numberRow") instanceof Boolean)) throw new JSONException("开关值格式不正确");
        return value;
    }
    private static void integer(JSONObject value, String key, int min, int max) throws JSONException {
        Object raw = value.get(key);
        if (!(raw instanceof Integer) || (Integer) raw < min || (Integer) raw > max) throw new JSONException("选项超出范围 " + key);
    }
    static void apply(Prefs prefs, JSONObject validated) throws JSONException {
        JSONObject value = validate(validated.toString());
        KeyboardProfile profile = KeyboardProfile.from(value.getString("profile"));
        android.content.SharedPreferences.Editor editor = prefs.data.edit();
        if (value.has("candidateToolsLeft")) editor.putBoolean(profile.setting("candidateToolsLeft"), value.getBoolean("candidateToolsLeft"));
        editor.putString("profile", profile.id).putInt(profile.setting("height"), value.getInt("height"))
                .putInt("bottomSpace", value.getInt("bottomSpace")).putString("hand", value.getString("hand"))
                .putBoolean("t9", value.getBoolean("t9")).putBoolean("numberRow", value.getBoolean("numberRow"))
                .putInt(profile.setting("keySize"), value.getInt("keySize")).putInt(profile.setting("candidateSize"), value.getInt("candidateSize"))
                .putString(profile.setting("font"), value.getString("font")).apply();
    }
}
