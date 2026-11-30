package dev.zhimo.hotwords;

import android.content.*;
import org.json.*;
import javax.net.ssl.HttpsURLConnection;
import java.net.URL;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** No request parameters, cookies, accounts, WebView, analytics or editor interfaces. */
final class PublicFeed {
    static final String URL_STRING = "https://solarhell.github.io/hot-search-crawler/latest.json";
    static final String IME = "dev.zhimo.ime";
    static byte[] fetch() throws Exception {
        HttpsURLConnection c = (HttpsURLConnection)new URL(URL_STRING).openConnection();
        try {
            c.setRequestMethod("GET"); c.setInstanceFollowRedirects(false); c.setUseCaches(false);
            c.setConnectTimeout(10000); c.setReadTimeout(12000);
            c.setRequestProperty("Accept", "application/json"); c.setRequestProperty("User-Agent", "Zhimo-Hotwords/1");
            if (c.getResponseCode() != 200 || c.getContentLengthLong() > 196608) throw new IOException("榜单下载失败");
            try (InputStream in = c.getInputStream(); ByteArrayOutputStream body = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096]; int n;
                while ((n = in.read(buffer)) != -1) {
                    if (Thread.currentThread().isInterrupted() || body.size() + n > 196608) throw new IOException("下载已中止");
                    body.write(buffer, 0, n);
                }
                return publicTitles(body.toByteArray());
            }
        } finally { c.disconnect(); }
    }
    static byte[] publicTitles(byte[] raw) throws Exception {
        JSONObject json = new JSONObject(new String(raw, StandardCharsets.UTF_8));
        if (json.getInt("schema_version") != 1) throw new IOException("榜单格式已变化");
        JSONArray boards = json.getJSONArray("boards");
        for (int i = 0; i < boards.length(); i++) {
            JSONObject b = boards.getJSONObject(i);
            if (!"douyin".equals(b.optString("platform")) || !b.optBoolean("ok")) continue;
            String time = b.getString("fetched_at");
            long age = System.currentTimeMillis() - java.time.OffsetDateTime.parse(time).toInstant().toEpochMilli();
            if (age < -3600000L || age >= 7L * 86400000) throw new IOException("来源榜单已过期或手机时间异常");
            JSONArray rows = b.getJSONArray("items"), titles = new JSONArray();
            if (rows.length() > 256) throw new IOException("词条超过上限");
            for (int k = 0; k < rows.length(); k++) {
                String title = rows.getJSONObject(k).getString("title");
                if (title.length() >= 2 && title.length() <= 72) titles.put(new JSONObject().put("title", title));
            }
            if (titles.length() == 0) break;
            JSONObject clean = new JSONObject().put("platform","douyin").put("ok",true).put("fetched_at",time).put("items",titles);
            return new JSONObject().put("schema_version",1).put("boards",new JSONArray().put(clean)).toString().getBytes(StandardCharsets.UTF_8);
        }
        throw new IOException("来源暂时没有抖音热榜");
    }
    static void publish(Context context, byte[] data) {
        context.sendBroadcast(new Intent("dev.zhimo.ime.PUBLIC_SNAPSHOT").setClassName(IME, IME + ".HotReceiver")
                .putExtra("snapshot", data));
    }
}
