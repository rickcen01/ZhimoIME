package dev.zhimo.hotwords;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import org.json.JSONObject;
import javax.net.ssl.HttpsURLConnection;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

/** The public feed contains release metadata only. The client constructs each download URL itself. */
final class SoftwareRelease {
    static final String INDEX = "https://raw.githubusercontent.com/rickcen01/ZhimoIME/main/updates/android.json";
    static final String DOWNLOAD = "https://github.com/rickcen01/ZhimoIME/releases/download/";
    static final String UPDATER = "dev.zhimo.hotwords";
    static final String PREFS = "software-update";
    final long code;
    final String version, notes;
    final Item keyboard, updater;

    static final class Item {
        final String pkg, filename, digest;
        final long size;
        Item(JSONObject data, String pkg, String filename, long limit) throws Exception {
            this.pkg = pkg;
            this.filename = filename;
            digest = data.getString("sha256");
            size = data.getLong("size");
            if (!digest.matches("[0-9a-f]{64}") || size <= 0 || size > limit)
                throw new IOException("安装包清单无效");
        }
        String label() { return pkg.equals(UPDATER) ? "更新器" : "输入法"; }
    }

    SoftwareRelease(String json) throws Exception {
        JSONObject data = new JSONObject(json);
        version = data.getString("versionName");
        code = data.getLong("versionCode");
        notes = data.optString("notes");
        if (data.getInt("schema") != 1 || !version.matches("[0-9]+\\.[0-9]+\\.[0-9]+(?:-[A-Za-z0-9.-]+)?")
                || version.length() > 64 || code <= 0 || code > 2100000000L || notes.length() > 4000)
            throw new IOException("更新清单格式无效");
        keyboard = new Item(data.getJSONObject("keyboard"), PublicFeed.IME, "ZhimoIME-" + version + ".apk", 192L << 20);
        updater = new Item(data.getJSONObject("updater"), UPDATER, "ZhimoHotwords-" + version + ".apk", 32L << 20);
    }

    static long code(PackageInfo info) {
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }
    List<Item> pending(Context c) throws PackageManager.NameNotFoundException {
        List<Item> items = new ArrayList<>();
        for (Item item : new Item[]{keyboard, updater}) {
            if (code(c.getPackageManager().getPackageInfo(item.pkg, 0)) < code) items.add(item);
        }
        return items;
    }
    static SoftwareRelease cached(Context c) {
        try { return new SoftwareRelease(c.getSharedPreferences(PREFS, 0).getString("index", "")); }
        catch (Exception invalid) { return null; }
    }

    static SoftwareRelease check(Context c) throws Exception {
        HttpsURLConnection connection = open(new URL(INDEX));
        String json;
        try (InputStream in = connection.getInputStream(); ByteArrayOutputStream data = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) != -1;) {
                if (data.size() + n > 32768) throw new IOException("更新清单过大");
                data.write(buf, 0, n);
            }
            json = data.toString(StandardCharsets.UTF_8.name());
        } finally { connection.disconnect(); }
        SoftwareRelease release = new SoftwareRelease(json);
        synchronized (SoftwareRelease.class) {
            SoftwareRelease cached = cached(c);
            if (cached != null && cached.code > release.code) release = cached;
            else c.getSharedPreferences(PREFS, 0).edit().putString("index", json).apply();
            c.sendBroadcast(new Intent("dev.zhimo.ime.SOFTWARE_VERSION")
                    .setClassName(PublicFeed.IME, PublicFeed.IME + ".SoftwareVersionReceiver")
                    .putExtra("versionCode", release.code).putExtra("versionName", release.version));
        }
        release.cleanCache(c);
        return release;
    }

    private void cleanCache(Context c) throws PackageManager.NameNotFoundException {
        File[] files = new File(c.getCacheDir(), "software-release").listFiles();
        if (files == null) return;
        List<Item> keep = pending(c);
        for (File file : files) {
            String name = file.getName();
            if (name.endsWith(".apk") && keep.stream().noneMatch(item -> item.filename.equals(name))) file.delete();
            if (name.endsWith(".part") && System.currentTimeMillis() - file.lastModified() > 86400000L) file.delete();
        }
    }

    static HttpsURLConnection open(URL url) throws IOException {
        for (int redirects = 0; redirects <= 4; redirects++) {
            String host = url.getHost();
            if (!"https".equals(url.getProtocol()) || url.getUserInfo() != null || (url.getPort() != -1 && url.getPort() != 443)
                    || !(host.equals("raw.githubusercontent.com") || host.equals("github.com")
                    || host.equals("release-assets.githubusercontent.com") || host.equals("objects.githubusercontent.com")
                    || host.equals("github-releases.githubusercontent.com")))
                throw new IOException("发布地址无效");
            HttpsURLConnection c = (HttpsURLConnection) url.openConnection();
            c.setUseCaches(false);
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setRequestProperty("User-Agent", "Zhimo-Software-Update/1");
            c.setRequestProperty("Accept-Encoding", "identity");
            try {
                int status = c.getResponseCode();
                if (status == 200) return c;
                if (status != 301 && status != 302 && status != 303 && status != 307 && status != 308)
                    throw new IOException("GitHub HTTP " + status);
                String location = c.getHeaderField("Location");
                if (location == null) throw new IOException("更新下载地址缺失");
                url = new URL(url, location);
            } catch (IOException e) { c.disconnect(); throw e; }
            c.disconnect();
        }
        throw new IOException("更新地址重定向过多");
    }

    interface Progress { void bytes(long count); }
    File download(Context c, Item item, Progress progress) throws Exception {
        File dir = new File(c.getCacheDir(), "software-release");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("空间不足");
        File apk = new File(dir, item.filename);
        if (apk.isFile() && apk.length() == item.size) {
            try (InputStream in = new FileInputStream(apk)) {
                if (copyAndHash(in, null, item.size, progress).equals(item.digest)) return apk;
            }
        }
        File temp = File.createTempFile("download-", ".part", dir);
        try {
            HttpsURLConnection connection = open(new URL(DOWNLOAD + "v" + version + "/" + item.filename));
            String sha;
            try (InputStream in = connection.getInputStream(); FileOutputStream out = new FileOutputStream(temp)) {
                long length = connection.getContentLengthLong();
                if (length >= 0 && length != item.size) throw new IOException("安装包大小与发布记录不符");
                sha = copyAndHash(in, out, item.size, progress);
            } finally { connection.disconnect(); }
            if (!sha.equals(item.digest)) throw new IOException("安装包 SHA-256 校验失败");
            java.nio.file.Files.move(temp.toPath(), apk.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            return apk;
        } finally { temp.delete(); }
    }

    private static String copyAndHash(InputStream in, OutputStream out, long size, Progress progress) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] buf = new byte[65536];
        long count = 0;
        for (int n; (n = in.read(buf)) != -1;) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            count += n;
            if (count > size) throw new IOException("安装包超过发布大小");
            digest.update(buf, 0, n);
            if (out != null) out.write(buf, 0, n);
            progress.bytes(count);
        }
        if (count != size) throw new IOException("安装包下载不完整");
        char[] hex = "0123456789abcdef".toCharArray();
        StringBuilder value = new StringBuilder(64);
        for (byte b : digest.digest()) value.append(hex[(b & 255) >> 4]).append(hex[b & 15]);
        return value.toString();
    }
}
