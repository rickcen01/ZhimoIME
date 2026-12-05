package dev.zhimo.ime;

import android.app.KeyguardManager;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.CancellationSignal;
import android.os.Environment;
import android.os.OperationCanceledException;
import android.os.SystemClock;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.DocumentsContract;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.Channels;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Foreground, user-initiated read of mounted shared volumes. No paths are persisted. */
final class StickerSharedSearch {
    private static final int ENTRY_LIMIT = 32768, MATCH_LIMIT = 256;
    private static final long HASH_LIMIT = 512L << 20, TIME_LIMIT_MS = 45000;
    private static final String[] FIRST = {
            "Pictures/WeiXin", "Tencent/MicroMsg", "tencent/MicroMsg",
            "Android/media/" + StickerCacheWrites.WECHAT, "Android/media/" + StickerCacheWrites.DOUYIN,
            "Pictures", "Download", "DCIM", "Android/media"
    };

    static final class Result {
        final List<StickerPathProbe.Match> matches = new ArrayList<>();
        boolean limited;
        int unreadable;
    }

    static boolean hasAccess() {
        return Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager();
    }

    static void requireAccess(Context context) throws IOException {
        if (!hasAccess()) throw new IOException("搜索共享存储需要系统的「所有文件访问权限」，也可以手动选择目录。");
        KeyguardManager lock = context.getSystemService(KeyguardManager.class);
        if (lock == null || lock.isDeviceLocked() || new Prefs(context).incognito())
            throw new IOException("解锁设备并退出隐身模式后可以搜索共享存储");
    }

    private static Map<Path,String> volumes(Context context) throws IOException {
        requireAccess(context);
        Map<Path,String> roots = new LinkedHashMap<>();
        StorageManager storage = context.getSystemService(StorageManager.class);
        if (storage != null) for (StorageVolume volume : storage.getStorageVolumes()) {
            String state = volume.getState();
            if (!Environment.MEDIA_MOUNTED.equals(state) && !Environment.MEDIA_MOUNTED_READ_ONLY.equals(state)) continue;
            File directory = Build.VERSION.SDK_INT >= 30 ? volume.getDirectory() : null;
            if (directory != null) try {
                roots.put(directory.toPath().toRealPath(), volume.isPrimary() ? "primary" : volume.getUuid());
            } catch (IOException ignored) { /* A removable volume may have been ejected. */ }
        }
        if (roots.isEmpty()) throw new IOException("未找到可读取的共享存储卷");
        return roots;
    }

    static Result scan(Context context, CancellationSignal cancel) throws IOException {
        cancel.throwIfCanceled();
        StickerSharedSearch search = new StickerSharedSearch(context, cancel);
        search.walk();
        return search.result;
    }

    private static boolean shared(Path root, Path path) {
        if (!path.startsWith(root) || !path.normalize().equals(path)) return false;
        if (root.equals(path)) return true;
        Path relative = root.relativize(path);
        return !"Android".equalsIgnoreCase(relative.getName(0).toString())
                || relative.getNameCount() >= 2 && "media".equalsIgnoreCase(relative.getName(1).toString());
    }

    static InputStream open(Context context, Path file) throws IOException {
        for (Path root : volumes(context).keySet()) {
            if (shared(root, file) && file.equals(file.toRealPath())
                    && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
                return Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS);
        }
        throw new IOException("原文件已移动或无法从共享存储读取，请重新搜索");
    }

    private final Context context;
    private final CancellationSignal cancel;
    private final Result result = new Result();
    private final Map<Path,String> roots;
    private final ArrayDeque<Path> queue = new ArrayDeque<>();
    private final Set<Path> queued = new HashSet<>();
    private final long start = SystemClock.elapsedRealtime();
    private final byte[] buffer = new byte[32768];
    private long lastCheck, hashed;
    private int entries;

    private StickerSharedSearch(Context context, CancellationSignal cancel) throws IOException {
        this.context = context;
        this.cancel = cancel;
        roots = volumes(context);
    }

    private void enqueue(Path directory) {
        if (queued.add(directory)) queue.add(directory);
    }

    private boolean running() throws IOException {
        cancel.throwIfCanceled();
        if (Thread.currentThread().isInterrupted()) throw new OperationCanceledException();
        long now = SystemClock.elapsedRealtime();
        if (now - lastCheck >= 250) {
            requireAccess(context);
            lastCheck = now;
        }
        if (now - start >= TIME_LIMIT_MS) result.limited = true;
        return !result.limited;
    }

    private void walk() throws IOException {
        for (Path root : roots.keySet()) {
            for (String name : FIRST) {
                Path favorite = root.resolve(name);
                if (Files.isDirectory(favorite, LinkOption.NOFOLLOW_LINKS)) enqueue(favorite);
            }
            enqueue(root);
        }
        while (!queue.isEmpty() && running()) {
            Path directory = queue.remove();
            Path root = directory;
            while (root != null && !roots.containsKey(root)) root = root.getParent();
            if (root == null || !shared(root, directory)) continue;
            try {
                if (!directory.equals(directory.toRealPath())) continue;
                try (DirectoryStream<Path> children = Files.newDirectoryStream(directory)) {
                    for (Path child : children) {
                        if (++entries > ENTRY_LIMIT) result.limited = true;
                        if (!running()) break;
                        if (!shared(root, child)) continue;
                        try {
                            BasicFileAttributes attrs = Files.readAttributes(child, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                            if (attrs.isDirectory()) enqueue(child);
                            else if (attrs.isRegularFile() && attrs.size() >= StickerFileFormat.HEADER_BYTES
                                    && attrs.size() <= StickerFileFormat.MAX_BYTES)
                                inspect(child, attrs, root);
                        } catch (IOException | SecurityException ignored) { result.unreadable++; }
                    }
                }
            } catch (IOException | SecurityException | DirectoryIteratorException ignored) { result.unreadable++; }
        }
        cancel.throwIfCanceled();
        requireAccess(context);
        result.matches.sort(Comparator.comparing(match -> match.path));
    }

    private void inspect(Path path, BasicFileAttributes attrs, Path root) throws IOException {
        try (SeekableByteChannel file = Files.newByteChannel(path, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            if (StickerFileFormat.frameCount(file) < 2) return;
            if (hashed + attrs.size() > HASH_LIMIT) { result.limited = true; return; }
            MessageDigest sha;
            try { sha = MessageDigest.getInstance("SHA-256"); }
            catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
            file.position(0);
            InputStream bytes = Channels.newInputStream(file);
            int n, signature = 0;
            long size = 0;
            while ((n = bytes.read(buffer)) != -1) {
                if (!running()) return;
                if (size == 0) signature = buffer[0] & 255;
                size += n; hashed += n;
                if (size > attrs.size()) return;
                sha.update(buffer, 0, n);
            }
            if (size != attrs.size() || !attrs.lastModifiedTime().equals(Files.getLastModifiedTime(path, LinkOption.NOFOLLOW_LINKS))) return;
            String format = signature == 'G' ? "GIF" : signature == 'R' ? "WebP" : "APNG";
            String volume = roots.get(root);
            String parent = root.relativize(path.getParent()).toString();
            // Android 11+ does not offer the volume root or Download root for a long-lived SAF tree grant.
            Uri folder = volume == null || parent.isEmpty() || "Download".equalsIgnoreCase(parent) ? null
                    : DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", volume + ":" + parent);
            result.matches.add(new StickerPathProbe.Match(path, format, StickerLibrary.hex(sha.digest()), folder));
            if (result.matches.size() >= MATCH_LIMIT) result.limited = true;
        }
    }
}
