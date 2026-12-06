package dev.zhimo.ime;

import android.util.Base64;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import javax.crypto.*;
import javax.crypto.spec.*;

/** Encrypt separately authenticated chunks so a copy need not fit in a SQLite row or in memory. */
final class ClipCipher {
    private static final int CHUNK = 64 * 1024;
    private static final SecureRandom RANDOM = new SecureRandom();
    private final SecretKeySpec enc, index;
    ClipCipher(byte[] keys) throws IOException {
        if (keys.length != 64) throw new IOException("Invalid clipboard keys");
        enc = new SecretKeySpec(keys, 0, 32, "AES"); index = new SecretKeySpec(keys, 32, 32, "HmacSHA256");
    }
    static byte[] random(int length) { byte[] b = new byte[length]; RANDOM.nextBytes(b); return b; }
    private Mac mac() throws GeneralSecurityException {
        Mac m = Mac.getInstance("HmacSHA256"); m.init(index); return m;
    }
    private static Cipher cipher(int mode, SecretKeySpec key, byte[] iv, byte[] aad) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(mode, key, new GCMParameterSpec(128, iv)); c.updateAAD(aad); return c;
    }
    byte[] seal(UUID id, byte[] plain) throws GeneralSecurityException {
        return seal(uuid(id), plain);
    }
    byte[] seal(byte[] aad, byte[] plain) throws GeneralSecurityException {
        byte[] iv = random(12), data = cipher(Cipher.ENCRYPT_MODE, enc, iv, aad).doFinal(plain);
        return ByteBuffer.allocate(12 + data.length).put(iv).put(data).array();
    }
    byte[] unseal(UUID id, byte[] data) throws GeneralSecurityException {
        return unseal(uuid(id), data);
    }
    byte[] unseal(byte[] aad, byte[] data) throws GeneralSecurityException {
        if (data.length < 28) throw new GeneralSecurityException();
        return cipher(Cipher.DECRYPT_MODE, enc, Arrays.copyOf(data, 12), aad).doFinal(data, 12, data.length - 12);
    }
    String lookupToken(String kind, String scope, String value) throws GeneralSecurityException {
        Mac m = mac();
        for (String field : new String[]{kind, scope, value}) {
            byte[] bytes = field.getBytes(StandardCharsets.UTF_8);
            m.update(ByteBuffer.allocate(4).putInt(bytes.length).array());
            m.update(bytes);
        }
        return Base64.encodeToString(m.doFinal(), Base64.NO_WRAP);
    }
    private static byte[] uuid(UUID id) {
        return ByteBuffer.allocate(16).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).array();
    }
    private SecretKeySpec bodyKey(UUID id, byte[] salt) throws GeneralSecurityException {
        Mac m = mac(); m.update((byte) 1); m.update(uuid(id)); return new SecretKeySpec(m.doFinal(salt), "AES");
    }
    private static byte[] iv(long chunk) { return ByteBuffer.allocate(12).putInt(0).putLong(chunk).array(); }
    String write(File file, UUID id, String type, InputStream in, BooleanSupplier current) throws Exception {
        byte[] salt = random(16), block = new byte[CHUNK], aad = uuid(id);
        Mac fingerprint = mac(); fingerprint.update((byte) 2); fingerprint.update(type.getBytes(StandardCharsets.UTF_8)); fingerprint.update((byte) 0);
        SecretKeySpec key = bodyKey(id, salt);
        try (FileOutputStream raw = new FileOutputStream(file); DataOutputStream out = new DataOutputStream(new BufferedOutputStream(raw))) {
            out.write(salt); long seq = 0;
            while (true) {
                if (!current.getAsBoolean()) throw new IOException("Canceled");
                int n = in.read(block);
                if (n == 0) continue;
                boolean end = n < 0; if (end) n = 0;
                Cipher c = cipher(Cipher.ENCRYPT_MODE, key, iv(seq++), aad);
                out.writeInt(n); out.write(c.doFinal(block, 0, n)); fingerprint.update(block, 0, n);
                if (end) break;
            }
            out.flush(); raw.getFD().sync();
        } finally { Arrays.fill(block, (byte) 0); }
        return Base64.encodeToString(fingerprint.doFinal(), Base64.NO_WRAP);
    }
    void read(InputStream raw, UUID id, OutputStream out) throws Exception {
        DataInputStream in = new DataInputStream(new BufferedInputStream(raw)); byte[] salt = new byte[16]; in.readFully(salt);
        SecretKeySpec key = bodyKey(id, salt); byte[] aad = uuid(id); long seq = 0;
        while (true) {
            int n = in.readInt(); if (n < 0 || n > CHUNK) throw new IOException("Invalid clipboard block");
            byte[] sealed = new byte[n + 16]; in.readFully(sealed);
            byte[] plain = cipher(Cipher.DECRYPT_MODE, key, iv(seq++), aad).doFinal(sealed);
            if (n == 0) { if (in.read() != -1) throw new IOException("Unexpected trailing data"); return; }
            try { out.write(plain); } finally { Arrays.fill(plain, (byte) 0); }
        }
    }
}
