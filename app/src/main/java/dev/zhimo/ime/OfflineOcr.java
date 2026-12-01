package dev.zhimo.ime;

import android.content.Context;
import android.graphics.Bitmap;
import com.googlecode.tesseract.android.TessBaseAPI;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** The recognizer sees only the user-confirmed crop. Its only files are packaged language models. */
final class OfflineOcr {
    private static final String CHINESE_SHA = "a5fcb6f0db1e1d6d8522f39db4e848f05984669172e584e8d76b6b3141e1f730";
    private static final String ENGLISH_SHA = "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2";

    static synchronized String recognize(Context context, Bitmap crop) throws IOException {
        File root = new File(context.getNoBackupFilesDir(), "ocr-fast-4.1");
        File models = new File(root, "tessdata");
        Files.createDirectories(models.toPath());
        prepare(context, models, "chi_sim", CHINESE_SHA);
        prepare(context, models, "eng", ENGLISH_SHA);
        TessBaseAPI engine = new TessBaseAPI();
        try {
            if (!engine.init(root.getAbsolutePath(), "chi_sim+eng", TessBaseAPI.OEM_LSTM_ONLY)) {
                throw new IOException("无法打开本机识别模型");
            }
            engine.setPageSegMode(TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK);
            engine.setImage(crop);
            String result = engine.getUTF8Text();
            return result == null ? "" : result;
        } finally {
            engine.recycle();
        }
    }

    private static void prepare(Context context, File models, String language, String expected) throws IOException {
        String name = language + ".traineddata";
        File model = new File(models, name);
        if (model.isFile()) {
            try (InputStream in = Files.newInputStream(model.toPath())) {
                if (expected.equals(copyAndHash(in, null))) return;
            }
        }
        File temp = File.createTempFile(language, ".part", models);
        try {
            try (InputStream in = context.getAssets().open("ocr/" + name);
                 OutputStream out = Files.newOutputStream(temp.toPath())) {
                if (!expected.equals(copyAndHash(in, out))) throw new IOException("识别模型校验失败");
            }
            Files.move(temp.toPath(), model.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            temp.delete();
        }
    }

    private static String copyAndHash(InputStream source, OutputStream dest) throws IOException {
        MessageDigest sha;
        try { sha = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException unavailable) { throw new AssertionError(unavailable); }
        DigestInputStream input = new DigestInputStream(source, sha);
        byte[] buffer = new byte[65536];
        for (int n; (n = input.read(buffer)) != -1;) {
            if (dest != null) dest.write(buffer, 0, n);
        }
        StringBuilder hex = new StringBuilder(64);
        for (byte b : sha.digest()) hex.append(Character.forDigit((b & 255) >>> 4, 16)).append(Character.forDigit(b & 15, 16));
        return hex.toString();
    }
}
