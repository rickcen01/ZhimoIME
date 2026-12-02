package dev.zhimo.hotwords;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;

/** Only fixed public repository files can be fetched. No input string enters this API. */
public enum CommunityFeed {
    GITHUB, GITLAB;

    public byte[] manifest() throws IOException { return fetch("updates/community-lexicon.json", 8192); }
    public byte[] pack(int expectedBytes) throws IOException {
        if (expectedBytes <= 0 || expectedBytes > 2 * 1024 * 1024) throw new IOException("词包大小无效");
        return fetch("app/src/main/assets/community-lexicon.tsv.gz", expectedBytes);
    }
    private byte[] fetch(String path, int limit) throws IOException {
        URL url = this == GITLAB
                ? new URL(UpdateSource.GITLAB_FILES + path.replace("/", "%2F") + "/raw?ref=main")
                : new URL("https://raw.githubusercontent.com/rickcen01/ZhimoIME/main/" + path);
        HttpsURLConnection c = (HttpsURLConnection) url.openConnection();
        c.setUseCaches(false);
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(6500);
        c.setReadTimeout(10000);
        c.setRequestProperty("Accept-Encoding", "identity");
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
