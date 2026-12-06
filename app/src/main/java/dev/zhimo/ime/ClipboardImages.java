package dev.zhimo.ime;

import android.graphics.BitmapFactory;
import android.graphics.drawable.ColorDrawable;
import android.text.Html;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.regex.Pattern;

/** Reads only image bytes carried in the copy itself. Runs on the clipboard writer. */
final class ClipboardImages {
    static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final int MAX_CHARS = (MAX_BYTES + 2) / 3 * 4 + 128 * 1024;
    private static final Pattern DATA_IMAGE = Pattern.compile("data:image/", Pattern.CASE_INSENSITIVE);
    private int remaining = MAX_BYTES, slots = 16;

    static final class Contents {
        final List<Image> images = new ArrayList<>();
        boolean keepHtml;
    }

    static final class Image {
        final byte[] bytes;
        final String mime;
        Image(byte[] bytes, String mime) { this.bytes = bytes; this.mime = mime; }
    }

    Contents read(String text, String html) {
        Contents contents = new Contents();
        decode(text, true, contents.images);
        if (html == null) return contents;
        if (html.length() > MAX_CHARS) {
            contents.keepHtml = true;
        } else if (DATA_IMAGE.matcher(html).find()) {
            ColorDrawable placeholder = new ColorDrawable();
            try {
                // ImageGetter receives the parsed src. It never resolves a URL or opens a provider.
                Html.fromHtml(html, Html.FROM_HTML_MODE_COMPACT, src -> {
                    if (src != null && src.regionMatches(true, 0, "data:image/", 0, 11)
                            && !decode(src, false, contents.images)) contents.keepHtml = true;
                    return placeholder;
                }, null);
            } catch (RuntimeException malformed) { contents.keepHtml = true; }
        }
        return contents;
    }

    private boolean decode(String source, boolean acceptBare, List<Image> images) {
        if (source == null || slots == 0 || remaining == 0 || source.length() > MAX_CHARS) return false;
        String value = source.trim();
        int start = 0;
        if (value.regionMatches(true, 0, "data:image/", 0, 11)) {
            int comma = value.indexOf(',');
            if (comma < 18 || comma > 128 || !value.regionMatches(true, comma - 7, ";base64", 0, 7)) return false;
            start = comma + 1;
        } else if (!acceptBare || !(value.startsWith("R0lG") || value.startsWith("UklG")
                || value.startsWith("iVBOR") || value.startsWith("/9j/"))) return false;

        int maxEncoded = (remaining + 2) / 3 * 4;
        StringBuilder encoded = new StringBuilder(Math.min(value.length() - start, maxEncoded));
        for (int i = start; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == ' ' || ch == '\r' || ch == '\n' || ch == '\t') continue;
            if (encoded.length() >= maxEncoded || !(ch >= 'A' && ch <= 'Z' || ch >= 'a' && ch <= 'z'
                    || ch >= '0' && ch <= '9' || ch == '+' || ch == '/' || ch == '=')) return false;
            encoded.append(ch);
        }
        byte[] bytes;
        try { bytes = Base64.getDecoder().decode(encoded.toString()); }
        catch (IllegalArgumentException invalidEncoding) { return false; }
        boolean kept = false;
        try {
            if (bytes.length > remaining || StickerFileFormat.frameCount(bytes) == 0) return false;
            BitmapFactory.Options info = new BitmapFactory.Options();
            info.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, info);
            if (info.outWidth <= 0 || info.outHeight <= 0 || (long)info.outWidth * info.outHeight > 64_000_000
                    || info.outMimeType == null) return false;
            for (Image image : images) if (Arrays.equals(image.bytes, bytes)) return true;
            images.add(new Image(bytes, info.outMimeType));
            kept = true;
            remaining -= bytes.length;
            slots--;
            return true;
        } catch (IOException malformed) {
            // Preserve the original text even when its encoded image is incomplete.
            return false;
        } finally {
            if (!kept) Arrays.fill(bytes, (byte)0);
        }
    }
}
