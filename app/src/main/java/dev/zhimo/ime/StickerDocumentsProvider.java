package dev.zhimo.ime;

import android.content.ContentResolver;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Point;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsContract.Root;
import android.provider.DocumentsProvider;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

/** System file picker source for the sticker library. Document IDs never resolve outside this library. */
public final class StickerDocumentsProvider extends DocumentsProvider {
    static final String AUTHORITY = "dev.zhimo.ime.stickers.documents";
    private static final String ALBUM = "stickers";
    private static final String TITLE = "知墨表情包";
    private static final Uri CHILDREN = DocumentsContract.buildChildDocumentsUri(AUTHORITY, ALBUM);
    private static final String[] ROOT_COLUMNS = {Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID,
            Root.COLUMN_TITLE, Root.COLUMN_FLAGS, Root.COLUMN_ICON, Root.COLUMN_MIME_TYPES};
    private static final String[] FILE_COLUMNS = {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE, Document.COLUMN_FLAGS, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED};
    private StickerLibrary library;

    @Override public boolean onCreate() {
        library = StickerLibrary.get(getContext());
        return true;
    }

    static void changed(ContentResolver resolver) { resolver.notifyChange(CHILDREN, null); }

    @Override public Cursor queryRoots(String[] projection) {
        MatrixCursor out = new MatrixCursor(projection == null ? ROOT_COLUMNS : projection);
        out.newRow().add(Root.COLUMN_ROOT_ID, ALBUM).add(Root.COLUMN_DOCUMENT_ID, ALBUM)
                .add(Root.COLUMN_TITLE, TITLE).add(Root.COLUMN_FLAGS, Root.FLAG_LOCAL_ONLY)
                .add(Root.COLUMN_ICON, R.drawable.ic_zhimo)
                .add(Root.COLUMN_MIME_TYPES, "image/gif\nimage/webp\nimage/png\nimage/jpeg");
        return out;
    }

    @Override public Cursor queryDocument(String id, String[] projection) throws FileNotFoundException {
        MatrixCursor out = new MatrixCursor(projection == null ? FILE_COLUMNS : projection);
        if (ALBUM.equals(id)) {
            out.newRow().add(Document.COLUMN_DOCUMENT_ID, ALBUM).add(Document.COLUMN_DISPLAY_NAME, TITLE)
                    .add(Document.COLUMN_MIME_TYPE, Document.MIME_TYPE_DIR)
                    .add(Document.COLUMN_FLAGS, Document.FLAG_DIR_BLOCKS_OPEN_DOCUMENT_TREE);
        } else {
            try { addFile(out, library.item(id)); }
            catch (IOException missing) { throw unavailable(); }
        }
        return out;
    }

    @Override public Cursor queryChildDocuments(String parent, String[] projection, String sortOrder)
            throws FileNotFoundException {
        if (!ALBUM.equals(parent)) throw unavailable();
        MatrixCursor out = new MatrixCursor(projection == null ? FILE_COLUMNS : projection);
        try {
            for (StickerLibrary.Item item : library.list()) addFile(out, item);
        } catch (IOException missing) { throw unavailable(); }
        out.setNotificationUri(getContext().getContentResolver(), CHILDREN);
        return out;
    }

    private void addFile(MatrixCursor out, StickerLibrary.Item item) throws FileNotFoundException {
        File file = library.file(item.id);
        out.newRow().add(Document.COLUMN_DOCUMENT_ID, item.id).add(Document.COLUMN_DISPLAY_NAME, item.name)
                .add(Document.COLUMN_MIME_TYPE, item.mime).add(Document.COLUMN_FLAGS, Document.FLAG_SUPPORTS_THUMBNAIL)
                .add(Document.COLUMN_SIZE, file.length()).add(Document.COLUMN_LAST_MODIFIED, file.lastModified());
    }

    @Override public ParcelFileDescriptor openDocument(String id, String mode, CancellationSignal cancel)
            throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("表情文件只读");
        if (cancel != null) cancel.throwIfCanceled();
        try { return ParcelFileDescriptor.open(library.file(library.item(id).id), ParcelFileDescriptor.MODE_READ_ONLY); }
        catch (IOException missing) { throw unavailable(); }
    }

    @Override public AssetFileDescriptor openDocumentThumbnail(String id, Point size, CancellationSignal cancel)
            throws FileNotFoundException {
        return new AssetFileDescriptor(openDocument(id, "r", cancel), 0, AssetFileDescriptor.UNKNOWN_LENGTH);
    }

    private static FileNotFoundException unavailable() { return new FileNotFoundException("找不到表情文件"); }
}
