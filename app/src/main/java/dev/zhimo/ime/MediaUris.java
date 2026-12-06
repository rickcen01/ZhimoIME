package dev.zhimo.ime;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Process;
import android.provider.OpenableColumns;
import java.io.IOException;
import java.util.Locale;

final class MediaUris {
    static final String AUTHORITY = "dev.zhimo.ime.media";
    static final String GIF_FILES = "gif-file";
    static final String FILE_MIME = "application/octet-stream";
    static boolean privateExternalDirectory(Uri tree,String id) {
        if (!"com.android.externalstorage.documents".equals(tree.getAuthority())) return false;
        String path=id.substring(id.indexOf(':')+1).toLowerCase(Locale.ROOT)+"/";
        return path.startsWith("android/data/") || path.startsWith("android/obb/");
    }
    static void external(Context context, Uri uri) throws IOException {
        if (uri == null || !"content".equals(uri.getScheme()) || uri.getAuthority() == null || uri.getUserInfo() != null
                || AUTHORITY.equalsIgnoreCase(uri.getAuthority())
                || StickerDocumentsProvider.AUTHORITY.equalsIgnoreCase(uri.getAuthority())) throw new IOException("请选择外部提供的文件");
        android.content.pm.ProviderInfo provider = context.getPackageManager().resolveContentProvider(uri.getAuthority(), 0);
        if (provider != null && provider.applicationInfo.uid == Process.myUid()) throw new IOException("不能导入应用内部地址");
    }
    static String name(Context c, Uri uri, String fallback) {
        try (Cursor row = c.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (row != null && row.moveToFirst() && !row.isNull(0)) return clean(row.getString(0), fallback);
        } catch (RuntimeException ignored) { }
        return fallback;
    }
    static String clean(String s, String fallback) {
        if (s == null) return fallback;
        s = s.replaceAll("[\\p{Cntrl}/\\\\]", "_").trim();
        return s.isEmpty() ? fallback : s.substring(0, Math.min(160, s.length()));
    }
    static String type(Context c, Uri uri) {
        String s;
        try { s = c.getContentResolver().getType(uri); }
        catch (RuntimeException unavailable) { s = null; }
        return s != null && s.length() <= 127 && s.matches("[A-Za-z0-9!#$&^_.+%-]+/[A-Za-z0-9!#$&^_.+%-]+") ? s.toLowerCase(Locale.ROOT) : "application/octet-stream";
    }
    static Uri outbound(String collection, String id) {
        return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(collection).appendPath(id).build();
    }
}
