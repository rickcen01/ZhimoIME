package dev.zhimo.ime;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;

/** Stores original image bytes. Only thumbnails are decoded, so GIF and animated WebP survive a transfer. */
final class StickerLibrary {
    static final class Item {
        final String id, name, mime;
        Item(String id, String name, String mime) { this.id = id; this.name = fileName(name, mime); this.mime = mime; }
        Uri uri() { return MediaUris.outbound("sticker",id); }
    }
    private static StickerLibrary instance;
    static synchronized StickerLibrary get(Context context) {
        if (instance == null) instance = new StickerLibrary(context.getApplicationContext()); return instance;
    }
    private final Context context; private final File dir;
    private StickerLibrary(Context context) { this.context=context; dir=new File(context.getNoBackupFilesDir(),"stickers"); }
    private SQLiteDatabase db() throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("无法打开表情包目录");
        SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(new File(dir,"library.db"),null);
        db.execSQL("CREATE TABLE IF NOT EXISTS stickers(id TEXT PRIMARY KEY,name TEXT NOT NULL,mime TEXT NOT NULL)"); return db;
    }
    File file(String id) throws FileNotFoundException {
        if (id == null || !id.matches("[0-9a-f]{64}")) throw new FileNotFoundException();
        return new File(dir,id);
    }
    synchronized List<Item> list() throws IOException {
        List<Item> items=new ArrayList<>();
        try (SQLiteDatabase db=db(); Cursor c=db.rawQuery("SELECT id,name,mime FROM stickers ORDER BY rowid DESC",null)) {
            while (c.moveToNext()) items.add(new Item(c.getString(0),c.getString(1),c.getString(2)));
        } return items;
    }
    synchronized Item item(String id) throws IOException {
        file(id);
        try (SQLiteDatabase db=db(); Cursor c=db.rawQuery("SELECT name,mime FROM stickers WHERE id=?",new String[]{id})) {
            if (!c.moveToFirst()) throw new FileNotFoundException();
            return new Item(id,c.getString(0),c.getString(1));
        }
    }
    synchronized void remove(String id) throws IOException {
        File image=file(id);
        try (SQLiteDatabase db=db()) { db.delete("stickers","id=?",new String[]{id}); image.delete(); }
        StickerDocumentsProvider.changed(context.getContentResolver());
    }
    private static String hex(byte[] bytes) {
        StringBuilder out=new StringBuilder(64); for(byte b:bytes) out.append(Character.forDigit((b&255)>>>4,16)).append(Character.forDigit(b&15,16)); return out.toString();
    }
    static String extension(String mime) { return mime.equals("image/jpeg") ? "jpg" : mime.substring("image/".length()); }
    private static String fileName(String supplied, String mime) {
        String name = MediaUris.clean(supplied, "表情").replaceAll("[\\p{Cf}]", "");
        int dot = name.lastIndexOf('.');
        String suffix = extension(mime);
        String stem = dot < 0 ? name : name.substring(0, dot);
        if (dot > 0) {
            String original = name.substring(dot + 1);
            if (original.equalsIgnoreCase(suffix) || (mime.equals("image/jpeg") && original.equalsIgnoreCase("jpeg"))) return name;
        }
        if (stem.isEmpty() || stem.equals(".") || stem.equals("..")) stem = "表情";
        return stem.substring(0, Math.min(stem.length(), 159 - suffix.length())) + "." + suffix;
    }
    private boolean add(SQLiteDatabase db, InputStream in, String title, List<File> created) throws Exception {
        File tmp=File.createTempFile("import-",".tmp",dir);
        try {
            MessageDigest sha=MessageDigest.getInstance("SHA-256"); long total=0;
            try (FileOutputStream out=new FileOutputStream(tmp)) {
                byte[] b=new byte[32768]; int n;
                while ((n=in.read(b))!=-1) {
                    total+=n; if(total>32L*1024*1024) throw new IOException("单张表情超过 32 MiB");
                    out.write(b,0,n); sha.update(b,0,n);
                } out.getFD().sync();
            }
            BitmapFactory.Options info=new BitmapFactory.Options(); info.inJustDecodeBounds=true;
            BitmapFactory.decodeFile(tmp.getPath(),info); String mime=info.outMimeType;
            if (info.outWidth<=0 || info.outHeight<=0 || (long)info.outWidth*info.outHeight>64_000_000
                    || !Arrays.asList("image/gif","image/webp","image/png","image/jpeg").contains(mime))
                throw new IOException("请选择有效的 GIF、WebP、PNG 或 JPEG 表情");
            String id=hex(sha.digest()); File dest=file(id);
            ContentValues v=new ContentValues(); v.put("id",id); v.put("name",fileName(title,mime)); v.put("mime",mime);
            boolean added=db.insertWithOnConflict("stickers",null,v,SQLiteDatabase.CONFLICT_IGNORE)!=-1;
            if (!dest.exists()) { Files.move(tmp.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE); created.add(dest); }
            return added;
        } finally { tmp.delete(); }
    }
    synchronized int importFrom(Uri uri, boolean archive) throws Exception {
        MediaUris.external(context,uri); String name=MediaUris.name(context,uri,"表情");
        try (InputStream raw=context.getContentResolver().openInputStream(uri)) {
            if (raw == null) throw new IOException("文件不可读");
            return importStream(raw, name, archive);
        }
    }
    synchronized int importCaptured(InputStream input, String name) throws Exception {
        return importStream(input, name, false);
    }
    private int importStream(InputStream raw, String name, boolean archive) throws Exception {
        try (SQLiteDatabase db=db()) {
            List<File> created=new ArrayList<>(); boolean committed=false; int added=0,seen=0;
            try {
                db.beginTransaction();
                try {
                    if (!archive) { if(add(db,raw,name,created)) added++; }
                    else try (ZipInputStream zip=new ZipInputStream(new BufferedInputStream(raw))) {
                        ZipEntry e;
                        while((e=zip.getNextEntry())!=null) {
                            if(e.isDirectory()) continue;
                            String path=e.getName(); String base=path.substring(path.lastIndexOf('/')+1);
                            // Only consume image entries. Unsupported entries are rejected without decompressing their bodies.
                            if (!base.toLowerCase(Locale.ROOT).matches(".+\\.(gif|webp|png|jpe?g)")) throw new IOException("表情包 ZIP 只能包含图片");
                            if(add(db,zip,base,created)) added++; seen++; zip.closeEntry();
                        }
                        if(seen==0) throw new IOException("未找到表情图片");
                    }
                    db.setTransactionSuccessful();
                } finally { db.endTransaction(); }
                committed=true;
                if (added > 0) StickerDocumentsProvider.changed(context.getContentResolver());
                return added;
            } finally { if(!committed) for(File f:created) f.delete(); }
        }
    }
    synchronized void exportTo(Uri uri) throws Exception {
        MediaUris.external(context,uri);
        List<Item> items=list(); if(items.isEmpty()) throw new IOException("请先添加表情");
        try(OutputStream raw=context.getContentResolver().openOutputStream(uri,"wt")) {
            if(raw==null) throw new IOException("文件不可写");
            try(ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(raw))) {
                byte[] buf=new byte[32768];
                for(Item i:items) {
                    zip.putNextEntry(new ZipEntry("stickers/"+i.id+"/"+i.name));
                    try(InputStream in=new FileInputStream(file(i.id))) { int n; while((n=in.read(buf))!=-1) zip.write(buf,0,n); }
                    zip.closeEntry();
                }
            }
        }
    }
    Bitmap thumb(String id, int pixels) throws IOException {
        String path=file(id).getPath(); BitmapFactory.Options o=new BitmapFactory.Options(); o.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(path,o); int sample=1;
        while(Math.max(o.outWidth,o.outHeight)/sample>pixels*2) sample*=2;
        o.inJustDecodeBounds=false; o.inSampleSize=sample; return BitmapFactory.decodeFile(path,o);
    }
}
