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
import java.util.List;

/** The public feed contains release metadata only. The client constructs each download URL itself. */
final class SoftwareRelease {
    static final String PREFS = "software-update";
    final UpdateSource source;
    final long code;
    final String version, notes;
    final Item keyboard;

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
        String label() { return "知墨输入法"; }
    }

    SoftwareRelease(String json, UpdateSource source) throws Exception {
        this.source = source;
        JSONObject data = new JSONObject(json);
        version = data.getString("versionName");
        code = data.getLong("versionCode");
        notes = data.optString("notes");
        if (data.getInt("schema") != 2 || !version.matches("[0-9]+\\.[0-9]+\\.[0-9]+(?:-[A-Za-z0-9.-]+)?")
                || version.length() > 64 || code <= 0 || code > 2100000000L || notes.length() > 4000)
            throw new IOException("更新清单格式无效");
        keyboard = new Item(data.getJSONObject("keyboard"), PublicFeed.IME, "ZhimoIME-" + version + ".apk", 192L << 20);
    }

    static long code(PackageInfo info) {
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }
    List<Item> pending(Context c) throws PackageManager.NameNotFoundException {
        return code(c.getPackageManager().getPackageInfo(keyboard.pkg, 0)) < code
                ? java.util.Collections.singletonList(keyboard) : java.util.Collections.emptyList();
    }
    private static String cacheKey(UpdateSource source) {
        // Retain the original GitHub cache across upgrades.
        return source == UpdateSource.GITHUB ? "index" : "index.gitlab";
    }

    private static SoftwareRelease cached(Context c, UpdateSource mode) {
        SoftwareRelease newest = null;
        for (UpdateSource source : mode.order(UpdateSource.GITLAB)) {
            String json = c.getSharedPreferences(PREFS, 0).getString(cacheKey(source), "");
            try {
                SoftwareRelease candidate = new SoftwareRelease(json, source);
                if (newest == null || candidate.code > newest.code) newest = candidate;
            } catch (Exception invalid) { /* No valid metadata for this source yet. */ }
        }
        return newest;
    }

    static SoftwareRelease cached(Context c) { return cached(c, UpdateSource.selected(c)); }

    static SoftwareRelease check(Context c) throws Exception { return check(c, UpdateSource.selected(c)); }

    static SoftwareRelease check(Context c, UpdateSource mode) throws Exception {
        Exception failure = null;
        for (UpdateSource source : mode.order(UpdateSource.GITLAB)) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            SoftwareRelease result;
            String json;
            try {
                json = readIndex(source);
                result = new SoftwareRelease(json, source);
            } catch (Exception unavailable) { failure = unavailable; continue; }
            synchronized (SoftwareRelease.class) {
                SoftwareRelease previous = cached(c, source);
                if (previous == null || previous.code <= result.code)
                    c.getSharedPreferences(PREFS, 0).edit().putString(cacheKey(source), json).apply();
                SoftwareRelease known = cached(c, mode);
                if (known != null && known.code > result.code) result = known;
                if (mode == UpdateSource.selected(c) && !Thread.currentThread().isInterrupted())
                    c.sendBroadcast(new Intent("dev.zhimo.ime.SOFTWARE_VERSION")
                            .setClassName(PublicFeed.IME, PublicFeed.IME + ".SoftwareVersionReceiver")
                            .putExtra("versionCode", result.code).putExtra("versionName", result.version));
            }
            result.cleanCache(c);
            return result;
        }
        throw failure == null ? new IOException("更新来源不可用") : failure;
    }

    private static String readIndex(UpdateSource source) throws IOException {
        HttpsURLConnection connection = open(source, source.index(), true);
        try (InputStream in = connection.getInputStream(); ByteArrayOutputStream data = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) != -1;) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                if (data.size() + n > 32768) throw new IOException("更新清单过大");
                data.write(buf, 0, n);
            }
            return data.toString(StandardCharsets.UTF_8.name());
        } finally { connection.disconnect(); }
    }

    private void cleanCache(Context c) throws PackageManager.NameNotFoundException {
        File[] files = new File(c.getCacheDir(), "software-release").listFiles();
        if (files == null) return;
        List<Item> keep = pending(c);
        for (File file : files) {
            String name = file.getName();
            if (name.endsWith(".apk") && System.currentTimeMillis() - file.lastModified() > 86400000L
                    && keep.stream().noneMatch(item -> item.filename.equals(name))) file.delete();
            if (name.endsWith(".part") && System.currentTimeMillis() - file.lastModified() > 86400000L) file.delete();
        }
    }

    private static HttpsURLConnection open(UpdateSource source, URL url, boolean metadata) throws IOException {
        for (int redirects = 0; redirects <= 4; redirects++) {
            if (!source.permits(url)) throw new IOException("发布地址无效");
            HttpsURLConnection c = (HttpsURLConnection) url.openConnection();
            c.setUseCaches(false);
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(metadata ? 6000 : 15000);
            c.setReadTimeout(metadata ? 8000 : 30000);
            c.setRequestProperty("User-Agent", "Zhimo-Software-Update/1");
            c.setRequestProperty("Accept-Encoding", "identity");
            try {
                int status = c.getResponseCode();
                if (status == 200) return c;
                if (status != 301 && status != 302 && status != 303 && status != 307 && status != 308)
                    throw new IOException(source.label + " HTTP " + status);
                String location = c.getHeaderField("Location");
                if (location == null) throw new IOException("更新下载地址缺失");
                url = new URL(url, location);
            } catch (IOException e) { c.disconnect(); throw e; }
            c.disconnect();
        }
        throw new IOException("更新地址重定向过多");
    }

    interface Progress { void bytes(long count); }
    File download(Context c, Item item, UpdateSource mode, Progress progress) throws Exception {
        File dir = new File(c.getCacheDir(), "software-release");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("空间不足");
        File apk = new File(dir, item.filename);
        if (apk.isFile() && apk.length() == item.size) {
            try (InputStream in = new FileInputStream(apk)) {
                if (copyAndHash(in, null, item.size, progress).equals(item.digest)) return apk;
            }
        }
        Exception failure = null;
        for (UpdateSource mirror : mode.order(source)) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            File temp = File.createTempFile("download-", ".part", dir);
            try {
                progress.bytes(0);
                fetch(mirror, item, temp, progress);
                java.nio.file.Files.move(temp.toPath(), apk.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                return apk;
            } catch (IOException unavailable) { failure = unavailable; }
            finally { temp.delete(); }
        }
        throw failure == null ? new IOException("安装包下载失败") : failure;
    }

    private void fetch(UpdateSource mirror, Item item, File temp, Progress progress) throws Exception {
        HttpsURLConnection connection = open(mirror, mirror.apk(version, item.filename), false);
        try (InputStream in = connection.getInputStream(); FileOutputStream out = new FileOutputStream(temp)) {
            long length = connection.getContentLengthLong();
            if (length >= 0 && length != item.size) throw new IOException("安装包大小与发布记录不符");
            if (!copyAndHash(in, out, item.size, progress).equals(item.digest))
                throw new IOException("安装包 SHA-256 校验失败");
        } finally { connection.disconnect(); }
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
