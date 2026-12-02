package dev.zhimo.hotwords;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.URL;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import javax.net.ssl.HttpsURLConnection;

/** Only fixed public repository files can be fetched. No input string enters this API. */
public enum CommunityFeed {
    GITHUB, GITLAB;

    public byte[] manifest() throws IOException { return fetch("updates/community-lexicon.json", 8192); }
    public byte[] extendedManifest() throws IOException { return fetch("updates/extended-lexicon.json", 32768); }

    /** Every URL is derived from a numeric public release and a bounded piece number. */
    public void extendedPart(long version, int index, int length, OutputStream destination, BooleanSupplier cancelled) throws IOException {
        if (version <= 0 || version > 4102444800L || index < 0 || index >= 128 || length <= 0 || length > 8 * 1024 * 1024)
            throw new IOException("无效的词包分片");
        String part = String.format(Locale.ROOT, "part-%03d", index);
        String tag = "lexicon-" + version;
        UpdateSource source = this == GITLAB ? UpdateSource.GITLAB : UpdateSource.GITHUB;
        URL url = new URL(this == GITLAB ? UpdateSource.GITLAB_FILES + part + "/raw?ref=" + tag
                : UpdateSource.GITHUB_DOWNLOAD + tag + "/" + part);
        for (int redirect = 0; redirect <= 4; redirect++) {
            if (cancelled.getAsBoolean()) throw new InterruptedIOException();
            if (!source.permits(url)) throw new IOException("词包地址无效");
            HttpsURLConnection connection = open(url);
            try {
                int status = connection.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    String location = connection.getHeaderField("Location");
                    if (location == null) throw new IOException("词包地址缺失");
                    url = new URL(url, location);
                    continue;
                }
                if (status != 200) throw new IOException(source.label + " HTTP " + status);
                if (connection.getContentLengthLong() > length) throw new IOException("词包分片长度无效");
                try (InputStream in = connection.getInputStream()) {
                    byte[] buf = new byte[32768]; int count = 0;
                    for (int n; (n = in.read(buf)) != -1;) {
                        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                        if (count + n > length) throw new IOException("词包分片超出上限");
                        destination.write(buf, 0, n); count += n;
                    }
                    if (count != length) throw new EOFException("词包下载中断");
                    return;
                }
            } finally { connection.disconnect(); }
        }
        throw new IOException("词包重定向次数过多");
    }
    private static HttpsURLConnection open(URL url) throws IOException {
        HttpsURLConnection c = (HttpsURLConnection) url.openConnection();
        c.setUseCaches(false);
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(6500);
        c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent", "Zhimo-Dictionary/1");
        c.setRequestProperty("Accept-Encoding", "identity");
        return c;
    }
    public byte[] pack(int expectedBytes) throws IOException {
        if (expectedBytes <= 0 || expectedBytes > 2 * 1024 * 1024) throw new IOException("词包大小无效");
        return fetch("app/src/main/assets/community-lexicon.tsv.gz", expectedBytes);
    }
    private byte[] fetch(String path, int limit) throws IOException {
        URL url = this == GITLAB
                ? new URL(UpdateSource.GITLAB_FILES + path.replace("/", "%2F") + "/raw?ref=main")
                : new URL("https://raw.githubusercontent.com/rickcen01/ZhimoIME/main/" + path);
        HttpsURLConnection c = open(url);
        try {
            if (c.getResponseCode() != 200 || c.getContentLengthLong() > limit)
                throw new IOException("词库来源暂不可用");
            try (InputStream in = c.getInputStream(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                for (int n; (n = in.read(buffer)) != -1;) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                    if (bytes.size() + n > limit) throw new IOException("词库文件超出大小限制");
                    bytes.write(buffer, 0, n);
                }
                return bytes.toByteArray();
            }
        } finally { c.disconnect(); }
    }
}
