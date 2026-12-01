package dev.zhimo.ime;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.TextView;
import java.io.InputStream;

/** Synthetic share target. Only the known test GIF is opened. */
public final class QaShareReceiver extends Activity {
    private static final String FIXTURE = "content://dev.zhimo.ime.media/sticker/"
            + "0553312dfa6647c755e3580d0e1c137e07428e58c1c75af79fcce8b74948d26c";

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        Intent intent = getIntent();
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
        result.setText(accepted ? (asFile ? "QA received original file" : "QA received original GIF") : "QA share rejected");
        setContentView(result);
    }
}
