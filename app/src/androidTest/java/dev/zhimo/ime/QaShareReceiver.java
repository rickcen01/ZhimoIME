package dev.zhimo.ime;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.TextView;
import java.io.InputStream;

/** Synthetic share target. Only the known test GIF is opened. */
public class QaShareReceiver extends Activity {
    public static final class Friends extends QaShareReceiver {}
    public static final class PhotoAccount extends QaShareReceiver {}
    private static final String FIXTURE = "content://dev.zhimo.ime.media/sticker/"
            + "0553312dfa6647c755e3580d0e1c137e07428e58c1c75af79fcce8b74948d26c";

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        show(getIntent());
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        show(intent);
    }
    private void show(Intent intent) {
        Uri stream = intent.getParcelableExtra(Intent.EXTRA_STREAM);
        boolean accepted = false;
        boolean asFile = "application/octet-stream".equals(intent.getType());
        if (Intent.ACTION_SEND.equals(intent.getAction()) && (asFile || "image/gif".equals(intent.getType()))
                && stream != null && FIXTURE.equals(stream.toString())
                && (intent.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0
                && (intent.getFlags() & Intent.FLAG_GRANT_WRITE_URI_PERMISSION) == 0) {
            try (InputStream input = getContentResolver().openInputStream(stream);
                 android.database.Cursor meta = getContentResolver().query(stream,
                         new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                accepted = meta.moveToFirst() && "fixture.gif".equals(meta.getString(0))
                        && "image/gif".equals(getContentResolver().getType(stream));
                for (byte expected : QaMedia.GIF) {
                    if (input.read() != (expected & 255)) { accepted = false; break; }
                }
                accepted &= input.read() == -1;
            } catch (Exception failed) { accepted = false; }
        }
        TextView result = new TextView(this);
        String message = asFile ? "QA received original file" : "QA received original GIF";
        if ("com.tencent.mm".equals(getPackageName())) {
            android.content.ClipData clip = intent.getClipData();
            accepted &= !asFile && clip != null && clip.getItemCount() == 1 && stream != null
                    && stream.equals(clip.getItemAt(0).getUri()) && clip.getDescription().hasMimeType("image/gif")
                    && (intent.getFlags() & (Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)) == 0;
            String component = intent.getComponent().getClassName();
            if (component.endsWith(".ShareImgUI")) message = "QA friends received original GIF";
            else if (component.endsWith(".ShareToBizPhotoAccountUI")) message = "QA photo account received original GIF";
            else message = "QA unexpected destination";
        }
        result.setText(accepted ? message : "QA share rejected");
        setContentView(result);
    }
}
