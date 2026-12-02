package dev.zhimo.ime;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import org.json.*;

/** Size and integrity contract for immutable public dictionary releases. */
final class LargePack {
    static final int CHUNK = 8 << 20;
    final byte[] json;
    final long version, bytes, expandedBytes;
    final int entries, uniqueWords;
    final String digest, expandedDigest, date;
    final int[] sizes;
    final String[] hashes;

    LargePack(byte[] json) throws Exception {
        if (json.length == 0 || json.length > 32768) throw new IOException("扩展词库清单大小无效");
        this.json = json;
        JSONObject meta = new JSONObject(new String(json, StandardCharsets.UTF_8));
        version = meta.getLong("version");
        bytes = meta.getLong("bytes");
        expandedBytes = meta.getLong("expandedBytes");
        long rows = meta.getLong("entries"), unique = meta.getLong("uniqueWords");
        String time = meta.getString("sourceDate");
        if (meta.getInt("schema") != 1 || version <= 0 || version > 4102444800L
                || rows <= 0 || rows > 20_000_000 || unique <= 0 || unique > rows
                || bytes <= 0 || bytes > 128L * CHUNK || expandedBytes < 4096 || expandedBytes > (2L << 30)
                || !meta.getString("sourceCommit").matches("[a-f0-9]{40}") || Instant.parse(time).getEpochSecond() != version)
            throw new IOException("扩展词库清单无效");
        entries = (int) rows; uniqueWords = (int) unique;
        digest = hash(meta, "sha256"); expandedDigest = hash(meta, "expandedSha256");
        date = time.substring(0, 10);
        JSONArray parts = meta.getJSONArray("parts");
        if (parts.length() != (bytes + CHUNK - 1) / CHUNK) throw new IOException("词库分片数不符");
        sizes = new int[parts.length()]; hashes = new String[parts.length()];
        for (int i = 0; i < sizes.length; i++) {
            JSONObject part = parts.getJSONObject(i);
            sizes[i] = (int) Math.min(CHUNK, bytes - (long) i * CHUNK);
            if (part.getLong("bytes") != sizes[i]) throw new IOException("词库分片大小不符");
            hashes[i] = hash(part, "sha256");
        }
    }
    private static String hash(JSONObject meta, String key) throws Exception {
        String value = meta.getString(key);
        if (!value.matches("[a-f0-9]{64}")) throw new IOException("词库摘要格式无效");
        return value;
    }
    static LargePack read(InputStream stream) throws Exception {
        try (InputStream in = stream; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) != -1;) {
                if (out.size() + n > 32768) throw new IOException("扩展词库清单过大");
                out.write(buf, 0, n);
            }
            return new LargePack(out.toByteArray());
        }
    }
    static MessageDigest sha256() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException unavailable) { throw new AssertionError(unavailable); }
    }
    static String hex(byte[] bytes) {
        StringBuilder s = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) s.append(Character.forDigit((b >> 4) & 15, 16)).append(Character.forDigit(b & 15, 16));
        return s.toString();
    }
}
