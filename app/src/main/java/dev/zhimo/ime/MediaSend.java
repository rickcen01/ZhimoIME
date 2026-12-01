package dev.zhimo.ime;

import android.content.*;
import android.net.Uri;
import android.view.inputmethod.*;
import android.widget.Toast;

final class MediaSend {
    static boolean commit(EditorInfo editor, InputConnection ic, Uri uri, String mime, String name) {
        if(editor==null || ic==null || editor.contentMimeTypes==null) return false;
        for(String type:editor.contentMimeTypes) {
            if(type==null || !ClipDescription.compareMimeTypes(mime,type)) continue;
            InputContentInfo data=new InputContentInfo(uri,new ClipDescription(name,new String[]{mime}),null);
            try { return ic.commitContent(data,InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION,null); }
            catch(RuntimeException rejected) { return false; }
        }
        return false;
    }
    static void share(Context c, Uri uri,String mime) {
        Intent send=new Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM,uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newRawUri("知墨",uri));
        Intent chooser=Intent.createChooser(send,"选择要发送到的应用或会话");
        if(!(c instanceof android.app.Activity)) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { c.startActivity(chooser); } catch(ActivityNotFoundException e) { Toast.makeText(c,"此设备没有可接收的应用",Toast.LENGTH_SHORT).show(); }
    }
}
