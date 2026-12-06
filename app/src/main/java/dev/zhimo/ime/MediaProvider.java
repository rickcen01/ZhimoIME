package dev.zhimo.ime;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.Binder;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;
import java.util.*;

/** Non-exported provider. Android grants access only to the specific item the user chose. */
public final class MediaProvider extends ContentProvider {
    @Override public boolean onCreate() { return true; }
    private static final class Item {
        final String name,mime; final File file; final UUID attachment;
        Item(String name,String mime,File file,UUID attachment) { this.name=name;this.mime=mime;this.file=file;this.attachment=attachment; }
    }
    private Item resolve(Uri uri) throws IOException {
        List<String> parts=uri.getPathSegments();
        if(!MediaUris.AUTHORITY.equals(uri.getAuthority()) || parts.size()!=2) throw new FileNotFoundException();
        boolean gifFile = MediaUris.GIF_FILES.equals(parts.get(0));
        if ("sticker".equals(parts.get(0)) || gifFile) {
            String id = parts.get(1);
            if (gifFile) {
                if (!id.endsWith(".gif")) throw new FileNotFoundException();
                id = id.substring(0, id.length() - 4);
            }
            StickerLibrary library = StickerLibrary.get(getContext());
            StickerLibrary.Item sticker = library.item(id);
            if (gifFile && !"image/gif".equals(sticker.mime)) throw new FileNotFoundException();
            return new Item(sticker.name, gifFile ? MediaUris.FILE_MIME : sticker.mime, library.file(id), null);
        }
        if("clip".equals(parts.get(0))) try {
            UUID id=UUID.fromString(parts.get(1)); PrivateClipboard.Entry e=PrivateClipboard.get(getContext()).entry(id);
            if(e.attachment) return new Item(e.name,e.mime,null,id);
        } catch(PrivateClipboard.Problem | IllegalArgumentException ignored) { }
        throw new FileNotFoundException();
    }
    @Override public String getType(Uri uri) {
        // Android may ask for a MIME type without a read grant. Do not disclose private item metadata in that case.
        if(getContext().checkCallingOrSelfUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)!=android.content.pm.PackageManager.PERMISSION_GRANTED
                && Binder.getCallingUid()!=android.os.Process.myUid()) return null;
        long token=Binder.clearCallingIdentity();
        try { return resolve(uri).mime; } catch(IOException e) { return null; } finally { Binder.restoreCallingIdentity(token); }
    }
    @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String sort) {
        long token=Binder.clearCallingIdentity();
        try {
            Item i=resolve(uri);
            String[] cols=projection==null?new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE}:projection;
            MatrixCursor c=new MatrixCursor(cols); MatrixCursor.RowBuilder row=c.newRow();
            for(String col:cols) row.add(OpenableColumns.DISPLAY_NAME.equals(col)?i.name:OpenableColumns.SIZE.equals(col)&&i.file!=null?i.file.length():null);
            return c;
        } catch(IOException e) { throw new IllegalArgumentException("内容已删除"); } finally { Binder.restoreCallingIdentity(token); }
    }
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode) throws FileNotFoundException {
        if(!"r".equals(mode)) throw new FileNotFoundException("只读");
        long token=Binder.clearCallingIdentity();
        try {
            Item item=resolve(uri);
            if(item.file!=null) return ParcelFileDescriptor.open(item.file,ParcelFileDescriptor.MODE_READ_ONLY);
            return openPipeHelper(uri,item.mime,null,item.attachment,(pipe,u,m,o,id)->{
                try(OutputStream out=new ParcelFileDescriptor.AutoCloseOutputStream(pipe)) { PrivateClipboard.get(getContext()).copyBody(id,out); }
                catch(Exception closed) { try { pipe.closeWithError("内容读取失败"); } catch(IOException ignored) { } }
            });
        } catch(IOException e) { throw new FileNotFoundException("内容不可用"); } finally { Binder.restoreCallingIdentity(token); }
    }
    @Override public Uri insert(Uri uri,ContentValues v) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri,String s,String[] args) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri,ContentValues v,String s,String[] args) { throw new UnsupportedOperationException(); }
}
