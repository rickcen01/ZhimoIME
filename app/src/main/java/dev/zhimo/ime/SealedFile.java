package dev.zhimo.ime;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Reads the original memory format and the wrapped-key format for larger clipboard snapshots. */
final class SealedFile {
    // V2 header: version | 12-byte wrapping nonce | wrapped 32-byte key with tag | 12-byte payload nonce.
    private static final int HEADER = 73;
    private final AtomicFile file;
    private final String alias;
    private final byte[] aad;
    private final int limit;

    SealedFile(Context context, String name, String alias, String purpose, int limit) {
        file = new AtomicFile(new File(context.getNoBackupFilesDir(), name));
        this.alias = alias; aad = purpose.getBytes(StandardCharsets.UTF_8); this.limit = limit;
    }
    boolean exists() {
        return file.getBaseFile().exists() || new File(file.getBaseFile() + ".bak").exists();
    }
    private byte[] envelope() throws IOException {
        try (InputStream in = file.openRead(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] block = new byte[8192]; int n;
            while ((n = in.read(block)) != -1) {
                if (out.size() + n > limit + HEADER + 16) throw new IOException("Oversized vault");
                out.write(block, 0, n);
            }
            return out.toByteArray();
        }
    }
    byte[] read() throws IOException, GeneralSecurityException {
        if (!exists()) return null;
        byte[] sealed = envelope();
        if (sealed.length >= HEADER + 16 && sealed[0] == 2) {
            Cipher wrapper = Cipher.getInstance("AES/GCM/NoPadding");
            wrapper.init(Cipher.DECRYPT_MODE, key(false), new GCMParameterSpec(128, sealed, 1, 12));
            wrapper.updateAAD(aad); wrapper.updateAAD(sealed, 0, 1);
            byte[] rawKey = wrapper.doFinal(sealed, 13, 48);
            try {
                Cipher payload = payloadCipher(Cipher.DECRYPT_MODE, rawKey, sealed);
                return payload.doFinal(sealed, HEADER, sealed.length - HEADER);
            } finally { Arrays.fill(rawKey, (byte) 0); }
        }
        if (sealed.length < 29 || sealed.length > limit + 29 || sealed[0] != 1) throw new IOException("Invalid envelope");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key(false), new GCMParameterSpec(128, sealed, 1, 12));
        cipher.updateAAD(aad);
        byte[] plain = new byte[sealed.length - 29];
        try {
            transformLegacy(cipher, sealed, 13, plain, 0);
            return plain;
        } catch (GeneralSecurityException | RuntimeException error) {
            Arrays.fill(plain, (byte) 0);
            throw error;
        }
    }
    void writeLegacy(byte[] plain) throws IOException, GeneralSecurityException {
        if (plain.length > limit) throw new IOException("Oversized vault");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key(true)); cipher.updateAAD(aad);
        byte[] iv = cipher.getIV();
        if (iv.length != 12) throw new IOException("Invalid nonce");
        byte[] sealed = new byte[13 + plain.length + 16];
        sealed[0] = 1; System.arraycopy(iv, 0, sealed, 1, 12);
        transformLegacy(cipher, plain, 0, sealed, 13);
        atomicWrite(sealed, false);
    }
    // Android 8 Keystore can truncate intermediate output when one call spans several IPC chunks.
    private static void transformLegacy(Cipher cipher, byte[] input, int from, byte[] output, int to)
            throws GeneralSecurityException {
        final int chunk = 32 * 1024;
        while (input.length - from > chunk) {
            to += cipher.update(input, from, chunk, output, to);
            from += chunk;
        }
        to += cipher.doFinal(input, from, input.length - from, output, to);
        if (to != output.length) throw new GeneralSecurityException("Incomplete legacy payload");
    }
    private Cipher payloadCipher(int mode, byte[] rawKey, byte[] header) throws GeneralSecurityException {
        Cipher payload = Cipher.getInstance("AES/GCM/NoPadding");
        payload.init(mode, new SecretKeySpec(rawKey, "AES"), new GCMParameterSpec(128, header, 61, 12));
        payload.updateAAD(aad); payload.updateAAD(header, 0, HEADER);
        return payload;
    }
    void writeSnapshot(byte[] plain) throws IOException, GeneralSecurityException {
        if (plain.length > limit) throw new IOException("Oversized vault");
        // Older Android Keystore implementations cannot return a multi-MiB GCM decryption
        // via Binder. Keep the non-exportable master key in Keystore and wrap a fresh key per snapshot.
        byte[] rawKey = new byte[32], nonce = new byte[12], sealed = new byte[HEADER + plain.length + 16];
        SecureRandom random = new SecureRandom(); random.nextBytes(rawKey); random.nextBytes(nonce);
        try {
            Cipher wrapper = Cipher.getInstance("AES/GCM/NoPadding");
            wrapper.init(Cipher.ENCRYPT_MODE, key(true));
            byte[] wrapIv = wrapper.getIV(); if (wrapIv.length != 12) throw new IOException("Invalid wrapping nonce");
            sealed[0] = 2; System.arraycopy(wrapIv, 0, sealed, 1, 12);
            wrapper.updateAAD(aad); wrapper.updateAAD(sealed, 0, 1);
            if (wrapper.doFinal(rawKey, 0, rawKey.length, sealed, 13) != 48) throw new IOException("Invalid wrapped key");
            System.arraycopy(nonce, 0, sealed, 61, 12);
            Cipher payload = payloadCipher(Cipher.ENCRYPT_MODE, rawKey, sealed);
            payload.doFinal(plain, 0, plain.length, sealed, HEADER);
        } finally { Arrays.fill(rawKey, (byte) 0); }
        atomicWrite(sealed, true);
    }
    private void atomicWrite(byte[] sealed, boolean verifyWrite) throws IOException {
        FileOutputStream out = file.startWrite();
        try {
            out.write(sealed);
            if (verifyWrite) out.getFD().sync();
            file.finishWrite(out);
        } catch (IOException | RuntimeException e) { file.failWrite(out); throw e; }
        // AtomicFile can log a failed rename without throwing. A cut must only erase
        // the editor's selection after its exact encrypted replacement is on disk.
        if (verifyWrite && !Arrays.equals(sealed, envelope())) throw new IOException("Unconfirmed write");
    }
    void erase() throws IOException, GeneralSecurityException {
        KeyStore store = store();
        if (store.containsAlias(alias)) store.deleteEntry(alias);
        file.delete();
        if (exists() || new File(file.getBaseFile() + ".new").exists()) throw new IOException("Incomplete deletion");
    }
    private static KeyStore store() throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore"); store.load(null); return store;
    }
    private SecretKey key(boolean create) throws GeneralSecurityException, IOException {
        KeyStore store = store();
        if (store.containsAlias(alias)) return (SecretKey) store.getKey(alias, null);
        if (!create) throw new IOException("Key unavailable");
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).setRandomizedEncryptionRequired(true).build());
        return generator.generateKey();
    }
}
