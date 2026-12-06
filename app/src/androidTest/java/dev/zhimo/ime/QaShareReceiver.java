package dev.zhimo.ime;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.TextView;
import java.io.InputStream;
import java.util.*;

/** Synthetic share target. Checks original bytes against known test images. */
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
        if ("com.tencent.mm".equals(getPackageName())) {
            TextView result=new TextView(this);
            try { result.setText(weChatReceipt(intent)); }
            catch (Exception unreadable) { result.setText("QA share rejected"); }
            setContentView(result);
            return;
        }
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
        result.setText(accepted ? message : "QA share rejected");
        setContentView(result);
    }
    private String weChatReceipt(Intent intent) throws Exception {
        boolean multi=Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction());
        List<Uri> streams=multi ? intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                : Collections.singletonList(intent.getParcelableExtra(Intent.EXTRA_STREAM));
        String component=intent.getComponent().getClassName();
        boolean friends=component.endsWith(".ShareImgUI");
        android.content.ClipData clip=intent.getClipData();
        int flags=Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION;
        if ((multi ? !friends : !Intent.ACTION_SEND.equals(intent.getAction()))
                || (!friends && !component.endsWith(".ShareToBizPhotoAccountUI"))
                || streams==null || streams.size()<(multi ? 2 : 1) || streams.size()>9
                || clip==null || clip.getItemCount()!=streams.size() || new HashSet<>(streams).size()!=streams.size()
                || (intent.getFlags() & flags)!=Intent.FLAG_GRANT_READ_URI_PERMISSION) return "QA share rejected";
        List<String> names=new ArrayList<>();
        Set<String> types=new HashSet<>();
        for(int index=0;index<streams.size();index++) {
            Uri uri=streams.get(index);
            if(uri==null || !"dev.zhimo.ime.media".equals(uri.getAuthority()) || !uri.equals(clip.getItemAt(index).getUri()))
                return "QA share rejected";
            try(android.database.Cursor meta=getContentResolver().query(uri,
                    new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null);
                InputStream input=getContentResolver().openInputStream(uri)) {
                if(meta==null || !meta.moveToFirst() || input==null) return "QA share rejected";
                String name=meta.getString(0);
                String mime=name.endsWith(".gif") ? "image/gif" : "image/png";
                if(!mime.equals(getContentResolver().getType(uri)) || !clip.getDescription().hasMimeType(mime)) return "QA share rejected";
                byte[] expected=QaMedia.contents(name);
                if(expected==null) return "QA share rejected";
                for(byte b:expected) if(input.read()!=(b & 255)) return "QA share rejected";
                if(input.read()!=-1) return "QA share rejected";
                names.add(name); types.add(mime);
            }
        }
        if(!(types.size()==1 ? types.iterator().next() : "image/*").equals(intent.getType())) return "QA share rejected";
        if(multi) return "QA friends batch "+String.join(", ",names);
        if("fixture.gif".equals(names.get(0)) && FIXTURE.equals(streams.get(0).toString()))
            return friends ? "QA friends received original GIF" : "QA photo account received original GIF";
        return "QA friends single "+names.get(0);
    }
}
