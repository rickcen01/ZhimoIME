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
import java.util.function.BooleanSupplier;
import java.util.zip.*;

/** Stores original image bytes. Only thumbnails are decoded, so GIF and animated WebP survive a transfer. */
final class StickerLibrary {
    private static final long MAX_BYTES = 32L * 1024 * 1024;
    static final class Item {
        final String id, name, mime;
        Item(String id, String name, String mime) { this.id = id; this.name = fileName(name, mime); this.mime = mime; }
        Uri uri() { return MediaUris.outbound("sticker",id); }
        Uri gifFileUri() { return MediaUris.outbound(MediaUris.GIF_FILES, id + ".gif"); }
    }
    private static StickerLibrary instance;
    static synchronized StickerLibrary get(Context context) {
        if (instance == null) instance = new StickerLibrary(context.getApplicationContext()); return instance;
    }
    private final Context context; private final File dir;
    StickerLibrary(Context context) { this.context=context; dir=new File(context.getNoBackupFilesDir(),"stickers"); }
    private SQLiteDatabase db() throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("无法打开表情包目录");
        SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(new File(dir,"library.db"),null);
        try {
            db.execSQL("CREATE TABLE IF NOT EXISTS stickers(id TEXT PRIMARY KEY,name TEXT NOT NULL,mime TEXT NOT NULL)");
            db.execSQL("CREATE TABLE IF NOT EXISTS dismissed(id TEXT PRIMARY KEY, pending INTEGER NOT NULL)");
            db.execSQL("CREATE INDEX IF NOT EXISTS pending_sticker_deletes ON dismissed(pending) WHERE pending=1");
            unlinkDismissed(db);
            return db;
        } catch(IOException | RuntimeException failure) { db.close(); throw failure; }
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
        removeItems(Collections.singleton(id));
    }
    synchronized int removeItems(Collection<String> requested) throws IOException {
        Set<String> ids=new LinkedHashSet<>(requested);
        if(ids.isEmpty()) return 0;
        int count=0;
        try(SQLiteDatabase db=db()) {
            db.beginTransaction();
            try {
                for(String id:ids) {
                    file(id);
                    if(db.delete("stickers","id=?",new String[]{id})==0) continue;
                    db.execSQL("INSERT OR REPLACE INTO dismissed(id,pending) VALUES(?,1)",new Object[]{id});
                    count++;
                }
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
            unlinkDismissed(db);
        }
        if(count>0) StickerDocumentsProvider.changed(context.getContentResolver());
        return count;
    }
    // Remove originals only after their index transaction commits; resume interrupted unlinks next time.
    private void unlinkDismissed(SQLiteDatabase db) throws IOException {
        List<String> pending=new ArrayList<>();
        try(Cursor rows=db.rawQuery("SELECT id FROM dismissed WHERE pending=1",null)) {
            while(rows.moveToNext()) pending.add(rows.getString(0));
        }
        if(pending.isEmpty()) return;
        db.beginTransaction();
        try {
            for(String id:pending) {
                File original=file(id);
                if(original.delete() || !original.exists())
                    db.execSQL("UPDATE dismissed SET pending=0 WHERE id=?",new Object[]{id});
            }
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }
    static String hex(byte[] bytes) {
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
    private static String imageMime(BitmapFactory.Options info) throws IOException {
        String mime = info.outMimeType;
        if (info.outWidth <= 0 || info.outHeight <= 0 || (long)info.outWidth * info.outHeight > 64_000_000
                || !Arrays.asList("image/gif", "image/webp", "image/png", "image/jpeg").contains(mime))
            throw new IOException("请选择有效的 GIF、WebP、PNG 或 JPEG 表情");
        return mime;
    }
    private boolean add(SQLiteDatabase db, InputStream in, String title, List<File> created, boolean background) throws Exception {
        File tmp=File.createTempFile("import-",".tmp",dir);
        try {
            MessageDigest sha=MessageDigest.getInstance("SHA-256"); long total=0;
            try (FileOutputStream out=new FileOutputStream(tmp)) {
                byte[] b=new byte[32768]; int n;
                while ((n=in.read(b))!=-1) {
                    total+=n; if(total>MAX_BYTES) throw new IOException("单张表情超过 32 MiB");
                    out.write(b,0,n); sha.update(b,0,n);
                } out.getFD().sync();
            }
            BitmapFactory.Options info=new BitmapFactory.Options(); info.inJustDecodeBounds=true;
            BitmapFactory.decodeFile(tmp.getPath(),info); String mime=imageMime(info);
            String id=hex(sha.digest()); File dest=file(id);
            if(background) {
                try(Cursor dismissed=db.rawQuery("SELECT 1 FROM dismissed WHERE id=?",new String[]{id})) {
                    if(dismissed.moveToFirst()) return false;
                }
            } else db.delete("dismissed","id=?",new String[]{id});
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
            return importStream(raw, name, archive, null);
        }
    }
    synchronized int importCaptured(InputStream input, String name) throws Exception {
        return importStream(input, name, false, null);
    }
    synchronized int importMatch(StickerPathProbe.Match match, BooleanSupplier permitted) throws Exception {
        if (!permitted.getAsBoolean()) throw new InterruptedIOException("收录已停止");
        boolean shared = match.file != null;
        if (!shared) MediaUris.external(context,match.document);
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        String name=shared ? match.file.getFileName().toString() : MediaUris.name(context,match.document,"表情");
        try(InputStream raw=shared ? StickerSharedSearch.open(context, match.file)
                : context.getContentResolver().openInputStream(match.document)) {
            if(raw==null) throw new IOException("文件无法读取");
            return importStream(new java.security.DigestInputStream(raw,sha),name,false,commit->{
                if(!permitted.getAsBoolean()) throw new InterruptedIOException("收录已停止");
                if(shared) StickerSharedSearch.requireAccess(context);
                if(!hex(sha.digest()).equals(match.sha256)) throw new IOException("文件内容已变化，请重新查看变化");
                commit.run(); return true;
            });
        }
    }
    synchronized int importCaptured(InputStream input, String name, BooleanSupplier permitted) throws Exception {
        return importShared(input, name, true, permitted);
    }
    synchronized int importShared(InputStream input, String name, boolean background, BooleanSupplier permitted) throws Exception {
        return importStream(input, name, false, background, commit -> {
            if (!permitted.getAsBoolean()) throw new InterruptedIOException("表情收录已取消");
            commit.run();
            return true;
        });
    }
    int importCopied(PrivateClipboard vault, UUID id, BooleanSupplier permitted) throws Exception {
        if (!permitted.getAsBoolean()) return 0;
        PrivateClipboard.Entry entry = vault.stickerSource(id, permitted, null);
        if (entry == null) return 0;
        // Unlink while empty: even a process death during GCM verification leaves no plaintext file.
        File temporary = File.createTempFile("copied-image-", ".tmp", context.getCacheDir());
        try (RandomAccessFile scratch = new RandomAccessFile(temporary, "rw")) {
            if (!temporary.delete()) throw new IOException("无法准备私有临时文件");
            vault.copyBody(id, new OutputStream() {
                @Override public void write(int value) throws IOException { write(new byte[]{(byte)value}, 0, 1); }
                @Override public void write(byte[] data, int offset, int count) throws IOException {
                    long position = scratch.getFilePointer();
                    if (position == 0 && count > 0) {
                        int first = data[offset] & 255;
                        // Avoid copying whole PDFs, videos and archives before checking the decoded image type.
                        if (first != 'G' && first != 'R' && first != 0x89 && first != 0xff)
                            throw new IOException("不是可收藏的图片");
                    }
                    if (position + count > MAX_BYTES) throw new IOException("单张表情超过 32 MiB");
                    scratch.write(data, offset, count);
                }
            });
            // copyBody must return successfully, including authentication of the terminal record.
            scratch.seek(0);
            BitmapFactory.Options info = new BitmapFactory.Options();
            info.inJustDecodeBounds = true;
            BitmapFactory.decodeFileDescriptor(scratch.getFD(), null, info);
            imageMime(info);
            scratch.seek(0);
            synchronized (this) {
                if (!permitted.getAsBoolean()) return 0;
                try (InputStream input = java.nio.channels.Channels.newInputStream(scratch.getChannel())) {
                    return importStream(input, entry.name, false,
                            publish -> vault.stickerSource(id, permitted, publish) != null);
                }
            }
        } finally { temporary.delete(); }
    }
    private interface CommitGuard { boolean publish(Runnable commit) throws Exception; }
    private int importStream(InputStream raw, String name, boolean archive, CommitGuard guard) throws Exception {
        return importStream(raw,name,archive,false,guard);
    }
    private int importStream(InputStream raw, String name, boolean archive, boolean background, CommitGuard guard) throws Exception {
        try (SQLiteDatabase db=db()) {
            List<File> created=new ArrayList<>(); boolean committed=false; int added=0,seen=0;
            try {
                db.beginTransaction();
                try {
                    if (!archive) { if(add(db,raw,name,created,background)) added++; }
                    else try (ZipInputStream zip=new ZipInputStream(new BufferedInputStream(raw))) {
                        ZipEntry e;
                        while((e=zip.getNextEntry())!=null) {
                            if(e.isDirectory()) continue;
                            String path=e.getName(); String base=path.substring(path.lastIndexOf('/')+1);
                            // Only consume image entries. Unsupported entries are rejected without decompressing their bodies.
                            if (!base.toLowerCase(Locale.ROOT).matches(".+\\.(gif|webp|png|jpe?g)")) throw new IOException("表情包 ZIP 只能包含图片");
                            if(add(db,zip,base,created,false)) added++; seen++; zip.closeEntry();
                        }
                        if(seen==0) throw new IOException("未找到表情图片");
                    }
                    if (guard == null) db.setTransactionSuccessful();
                    else if (!guard.publish(db::setTransactionSuccessful)) return 0;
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
    synchronized void exportOriginal(String id,Uri destination) throws IOException {
        MediaUris.external(context,destination);
        try(InputStream source=new FileInputStream(file(item(id).id));
                OutputStream out=context.getContentResolver().openOutputStream(destination,"wt")) {
            if(out==null) throw new IOException("目标文件无法写入");
            byte[] buffer=new byte[32768]; int n;
            while((n=source.read(buffer))!=-1) out.write(buffer,0,n);
        }
    }
    boolean matchesOriginal(String id, Uri selected) throws IOException {
        MediaUris.external(context, selected);
        try (InputStream saved = new FileInputStream(file(item(id).id));
             InputStream original = context.getContentResolver().openInputStream(selected)) {
            if (original == null) throw new IOException("无法打开原文件");
            DataInputStream input = new DataInputStream(original);
            byte[] left = new byte[32768], right = new byte[32768];
            int count;
            while ((count = saved.read(left)) != -1) {
                try { input.readFully(right, 0, count); }
                catch (EOFException shorter) { return false; }
                for (int i = 0; i < count; i++) if (left[i] != right[i]) return false;
            }
            return input.read() == -1;
        }
    }
    Bitmap thumb(String id, int pixels) throws IOException {
        String path=file(id).getPath(); BitmapFactory.Options o=new BitmapFactory.Options(); o.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(path,o); int sample=1;
        while(Math.max(o.outWidth,o.outHeight)/sample>pixels*2) sample*=2;
        o.inJustDecodeBounds=false; o.inSampleSize=sample; return BitmapFactory.decodeFile(path,o);
    }
}
