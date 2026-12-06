package dev.zhimo.ime;

import android.content.*;
import android.net.Uri;
import android.view.inputmethod.*;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

final class MediaSend {
    static boolean accepts(EditorInfo editor, String mime) {
        if (editor == null || editor.contentMimeTypes == null) return false;
        for (String type : editor.contentMimeTypes) {
            if (type != null && ClipDescription.compareMimeTypes(mime, type)) return true;
        }
        return false;
    }
    static boolean commit(EditorInfo editor, InputConnection ic, Uri uri, String mime, String name) {
        if (ic == null || !accepts(editor, mime)) return false;
        try {
            InputContentInfo data = new InputContentInfo(uri, new ClipDescription(name, new String[]{mime}), null);
            return ic.commitContent(data, InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null);
        } catch (RuntimeException rejected) { return false; }
    }
    static void share(Context c, Uri uri,String mime) {
        share(c, uri, mime, null);
    }
    static void shareSticker(Context c, StickerLibrary.Item item, boolean asFile) {
        share(c, item.uri(), asFile ? "application/octet-stream" : item.mime, item.name);
    }
    static Intent shareIntent(Uri uri, String mime, String name) {
        Intent send=new Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM,uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(new ClipData(name == null ? "知墨" : name, new String[]{mime}, new ClipData.Item(uri)));
        if (name != null) send.putExtra(Intent.EXTRA_TITLE, name);
        return send;
    }
    static Intent shareImages(List<StickerLibrary.Item> items) {
        ArrayList<Uri> uris = new ArrayList<>(items.size());
        LinkedHashSet<String> types = new LinkedHashSet<>();
        for (StickerLibrary.Item item : items) {
            uris.add(item.uri());
            types.add(item.mime);
        }
        String type = types.size() == 1 ? items.get(0).mime : "image/*";
        ClipData clip = new ClipData("知墨表情包", types.toArray(new String[0]), new ClipData.Item(uris.get(0)));
        for (int i = 1; i < uris.size(); i++) clip.addItem(new ClipData.Item(uris.get(i)));
        Intent send = new Intent(Intent.ACTION_SEND_MULTIPLE).setType(type)
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(clip);
        return send;
    }
    private static void share(Context c, Uri uri, String mime, String name) {
        Intent send=shareIntent(uri,mime,name);
        Intent chooser=Intent.createChooser(send,"选择要发送到的应用或会话");
        if (name != null) chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS,
                new ComponentName[]{new ComponentName(c, StickerActivity.class)});
        if(!(c instanceof android.app.Activity)) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { c.startActivity(chooser); } catch(ActivityNotFoundException e) { Toast.makeText(c,"此设备没有可接收的应用",Toast.LENGTH_SHORT).show(); }
    }
}
