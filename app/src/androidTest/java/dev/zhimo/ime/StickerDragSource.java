package dev.zhimo.ime;

import android.app.Activity;
import android.content.*;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.view.*;
import android.widget.TextView;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.UUID;

/** A second APK's small window leaves the receiving activity's grid visible. */
public final class StickerDragSource extends Activity {
    static final String LABEL = "Drag the QA GIF";
    static Uri uri(UUID id) { return Uri.parse("content://dev.zhimo.ime.test.drag/" + id); }
    static byte[] bytes(UUID id) {
        byte[] image = QaMedia.GIF.clone();
        byte[] seed = ByteBuffer.allocate(8).putLong(id.getMostSignificantBits()).array();
        System.arraycopy(seed, 0, image, 13, 6);  // A unique palette for each two-frame GIF
        return image;
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        UUID id = UUID.fromString(getIntent().getStringExtra("id"));
        TextView handle = new TextView(this);
        handle.setText(LABEL);
        handle.setGravity(Gravity.CENTER);
        handle.setOnLongClickListener(v -> {
            ClipData data = new ClipData("QA GIF", new String[]{"image/gif"}, new ClipData.Item(uri(id)));
            return v.startDragAndDrop(data, new View.DragShadowBuilder(v), null,
                    View.DRAG_FLAG_GLOBAL | View.DRAG_FLAG_GLOBAL_URI_READ);
        });
        setContentView(handle);
        setFinishOnTouchOutside(false);
        Window window = getWindow();
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL);
        window.setGravity(Gravity.TOP | Gravity.LEFT);
        float density = getResources().getDisplayMetrics().density;
        window.setLayout(Math.round(156 * density), Math.round(84 * density));
    }

    /** Manifest forbids direct access to other UIDs. Only the dropped URI gains a temporary grant. */
    public static final class Files extends ContentProvider {
        @Override public boolean onCreate() { return true; }
        @Override public String getType(Uri uri) { return "image/gif"; }
        @Override public Cursor query(Uri uri, String[] columns, String selection, String[] args, String order) {
            String[] names = columns == null ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : columns;
            MatrixCursor result = new MatrixCursor(names);
            MatrixCursor.RowBuilder row = result.newRow();
            for (String column : names) {
                if (OpenableColumns.DISPLAY_NAME.equals(column)) row.add("drag-" + uri.getLastPathSegment() + ".gif");
                else if (OpenableColumns.SIZE.equals(column)) row.add(QaMedia.GIF.length);
                else row.add(null);
            }
            return result;
        }
        @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
            if (!"r".equals(mode)) throw new FileNotFoundException();
            byte[] gif = bytes(UUID.fromString(uri.getLastPathSegment()));
            return openPipeHelper(uri, "image/gif", null, gif, (output, file, mime, opts, data) -> {
                try (OutputStream stream = new ParcelFileDescriptor.AutoCloseOutputStream(output)) {
                    stream.write(data);
                } catch (IOException e) { throw new UncheckedIOException(e); }
            });
        }
        @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
        @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { throw new UnsupportedOperationException(); }
        @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
    }
}
