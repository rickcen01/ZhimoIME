package dev.zhimo.ime;

import android.os.Environment;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Pattern;

/** Android 8/9 external storage, using only the two apps' documented sticker subtrees. */
final class StickerCacheLegacy {
    private static final Pattern ACCOUNT = Pattern.compile("[a-fA-F0-9]{32}");
    private static final int ENTRY_LIMIT = 8192;
    private final StickerCacheWrites.Batch batch;
    private final Path root = Environment.getExternalStorageDirectory().toPath();
    private final Set<File> watched = new LinkedHashSet<>();
    private final long after;
    private long entries;
    private boolean stopped;

    private StickerCacheLegacy(StickerCacheWrites.Batch batch) {
        this.batch = batch;
        after = StickerCacheWrites.settings(batch.context).getLong("legacyAfter", 0);
    }

    static void scan(StickerCacheWrites.Batch batch) {
        StickerCacheLegacy scan = new StickerCacheLegacy(batch);
        scan.accounts("Tencent/MicroMsg");
        scan.accounts("tencent/MicroMsg");
        scan.accounts("Android/data/" + StickerCacheWrites.WECHAT + "/MicroMsg");
        Path douyin = scan.directory("Android/data/" + StickerCacheWrites.DOUYIN + "/cache/picture");
        if (douyin != null) {
            scan.watch(douyin);
            scan.tree(douyin.resolve("im_fresco_cache"), 0);
        }
        if (batch.active()) {
            batch.checkpoint("legacyAfter", scan.stopped ? scan.entries : 0);
            if (scan.stopped && scan.entries > scan.after) batch.morePages = true;
            StickerCacheObserver.update(batch.context, scan.watched);
        }
    }

    /** Validate every component below external storage so aliases cannot lead into unrelated albums. */
    private Path directory(String relative) {
        Path path = root;
        for (String component : relative.split("/")) {
            path = path.resolve(component);
            if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) return null;
        }
        return path;
    }

    private void watch(Path path) {
        if (watched.size() < 192) watched.add(path.toFile());
    }

    private void accounts(String relative) {
        Path accounts = directory(relative);
        if (accounts == null) return;
        watch(accounts);
        try (DirectoryStream<Path> candidates = Files.newDirectoryStream(accounts)) {
            for (Path account : candidates) {
                if (stopped) break;
                if (ACCOUNT.matcher(account.getFileName().toString()).matches() && Files.isDirectory(account, LinkOption.NOFOLLOW_LINKS)) {
                    watch(account);
                    tree(account.resolve("emoji"), 0);
                }
            }
        } catch (IOException | RuntimeException unavailable) { /* Normal storage permissions may deny this root. */ }
    }

    private void tree(Path path, int depth) {
        if (stopped || depth > 12 || !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) return;
        watch(path);
        try (DirectoryStream<Path> children = Files.newDirectoryStream(path)) {
            for (Path child : children) {
                if (stopped) break;
                if (entries % 32 == 0 && !batch.active()) { stopped = true; break; }
                if (Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS)) {
                    tree(child, depth + 1);
                } else {
                    if (entries >= after && (entries - after >= ENTRY_LIMIT || !batch.space())) {
                        stopped = true; break;
                    }
                    if (++entries <= after || !Files.isRegularFile(child, LinkOption.NOFOLLOW_LINKS)) continue;
                    File file = child.toFile();
                    long modified = file.lastModified(), size = file.length();
                    if (modified < batch.start) continue;
                    batch.inspect(child.toString(), modified + ":" + size, size, child.getFileName().toString(),
                            new StickerCacheWrites.Source() {
                                @Override public InputStream open() throws IOException {
                                    return Files.newInputStream(child, LinkOption.NOFOLLOW_LINKS);
                                }
                                @Override public boolean current() {
                                    return Files.isRegularFile(child, LinkOption.NOFOLLOW_LINKS) &&
                                            file.lastModified() == modified && file.length() == size;
                                }
                            });
                }
            }
        } catch (IOException | RuntimeException unavailable) { /* Retry remaining directories on subsequent scans. */ }
    }
}
