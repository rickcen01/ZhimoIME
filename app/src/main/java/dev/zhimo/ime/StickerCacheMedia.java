package dev.zhimo.ime;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Reads source-attributed rows that Android exposes in its shared image collection. */
final class StickerCacheMedia {
    private static final int PAGE = 256;
    private static final String[] FOLDERS = {"Pictures/WeiXin/", "Pictures/Douyin/", "Pictures/抖音/",
            "DCIM/WeiXin/", "DCIM/Douyin/", "DCIM/抖音/"};

    static void baseline(Context context, SharedPreferences.Editor state) {
        for (String volume : volumes(context)) {
            try {
                if (Build.VERSION.SDK_INT >= 30) {
                    state.putString("version:" + volume, MediaStore.getVersion(context, volume));
                    state.putLong("baseline:" + volume, MediaStore.getGeneration(context, volume));
                } else {
                    Uri collection = MediaStore.Images.Media.getContentUri(volume);
                    Bundle query = query(null, null, "_id DESC", 1);
                    try (Cursor row = context.getContentResolver().query(collection, new String[]{"_id"}, query, null)) {
                        if (row != null) state.putLong("maxId:" + volume, row.moveToFirst() ? row.getLong(0) : 0);
                    }
                }
            } catch (RuntimeException unavailable) { /* A newly mounted volume uses the time boundary. */ }
        }
    }

    private static Set<String> volumes(Context context) {
        if (Build.VERSION.SDK_INT < 29) return java.util.Collections.emptySet();
        try { return MediaStore.getExternalVolumeNames(context); }
        catch (RuntimeException unavailable) { return java.util.Collections.emptySet(); }
    }

    static void scan(StickerCacheWrites.Batch batch) {
        for (String volume : volumes(batch.context)) {
            if (!batch.space() || !batch.active()) return;
            try { scanVolume(batch, volume); }
            catch (RuntimeException unavailable) { /* May be detached or revoked while scanning. */ }
        }
    }

    private static String sources(List<String> args) {
        // Android 14 MediaProvider versions may restrict a WHERE containing owner_package_name
        // to *self-owned* rows. The owner projection still observes package visibility normally.
        if (Build.VERSION.SDK_INT >= 34) return "is_pending=0";
        StringBuilder sql = new StringBuilder("(");
        boolean ownerAvailable = Build.VERSION.SDK_INT >= 30;
        if (ownerAvailable) {
            // The manifest declares visibility of these two packages. Do not infer ownership from
            // a directory name if the provider identified the file as belonging to someone else.
            sql.append("owner_package_name IN (?,?) OR (owner_package_name IS NULL AND (");
            args.add(StickerCacheWrites.WECHAT);
            args.add(StickerCacheWrites.DOUYIN);
        }
        for (int i = 0; i < FOLDERS.length; i++) {
            if (i > 0) sql.append(" OR ");
            sql.append("relative_path LIKE ?");
            args.add(FOLDERS[i] + "%");
        }
        if (ownerAvailable) sql.append("))");
        return sql.append(") AND is_pending=0").toString();
    }

    private static Bundle query(String where, List<String> args, String order, int limit) {
        Bundle values = new Bundle();
        if (where != null) {
            values.putString(ContentResolver.QUERY_ARG_SQL_SELECTION, where);
            values.putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args.toArray(new String[0]));
        }
        values.putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, order);
        values.putInt(ContentResolver.QUERY_ARG_LIMIT, limit);
        return values;
    }

    private static void scanVolume(StickerCacheWrites.Batch batch, String volume) {
        Context c = batch.context;
        SharedPreferences state = StickerCacheWrites.settings(c);
        Uri collection = MediaStore.Images.Media.getContentUri(volume);
        boolean modern = Build.VERSION.SDK_INT >= 30;
        String version = modern ? MediaStore.getVersion(c, volume) : MediaStore.getVersion(c);
        List<String> args = new ArrayList<>();
        String origin = sources(args) + (modern ? " AND is_trashed=0" : "");
        String where = origin;
        long floor = state.getLong("baseline:" + volume, -1);
        if (modern && floor >= 0 && version != null && version.equals(state.getString("version:" + volume, null))) {
            where += " AND generation_modified>?";
            args.add(Long.toString(floor));
        } else {
            // A media database rebuild invalidates generation numbers. Exclude older assets.
            long maxId = modern ? -1 : state.getLong("maxId:" + volume, -1);
            where += maxId >= 0 ? " AND (date_modified>? OR _id>?)" : " AND date_modified>?";
            args.add(Long.toString(batch.start / 1000));
            if (maxId >= 0) args.add(Long.toString(maxId));
        }

        String pageKey = "after:" + volume + ":" + version;
        long after = state.getLong(pageKey, 0);
        String generationKey = "lastGeneration:" + volume + ":" + version;
        long generation = state.getLong(generationKey, 0);
        String stampColumn = modern ? "generation_modified" : "date_modified";
        boolean projectedOwner = Build.VERSION.SDK_INT >= 34;
        String[] columns = projectedOwner ? new String[]{"_id", "_display_name", "_size", stampColumn, "owner_package_name"}
                : new String[]{"_id", "_display_name", "_size", stampColumn};
        // Only request generation / ID and the visible owner in the first pass. File names,
        // sizes and streams are never accessed for changes attributed to unrelated packages.
        String[] index = projectedOwner ? new String[]{"_id", stampColumn, "owner_package_name"} : columns;
        if (modern) {
            retryIncomplete(batch, volume, version, collection, columns);
            where += " AND (generation_modified>? OR (generation_modified=? AND _id>?))";
            args.add(Long.toString(generation));
            args.add(Long.toString(generation));
        } else where += " AND _id>?";
        args.add(Long.toString(after));
        Bundle options = query(where, args, modern ? "generation_modified ASC,_id ASC" : "_id ASC", PAGE);
        int processed = 0;
        try (Cursor rows = c.getContentResolver().query(collection, index, options, null)) {
            if (rows == null) return;
            while (processed < PAGE && batch.space() && batch.active() && rows.moveToNext()) {
                after = rows.getLong(0);
                generation = rows.getLong(projectedOwner ? 1 : 3);
                if (projectedOwner) {
                    if (knownOwner(rows.getString(2))) {
                        inspectById(batch, volume, version, collection, columns, after);
                    }
                } else {
                    boolean handled = inspectRow(batch, version, collection, columns, rows);
                    if (modern) batch.defer(volume, after, !handled);
                }
                processed++;
            }
            if (modern) {
                batch.checkpoint(state.edit().putLong(pageKey, after).putLong(generationKey, generation));
            }
            // Android 10 lacks generation numbers. Wrap to catch rewrites to earlier row IDs.
            else batch.checkpoint(pageKey, processed == PAGE || !batch.space() ? after : 0);
            if (processed > 0 && (processed == PAGE || !batch.space())) batch.morePages = true;
        }
    }

    private static boolean inspectRow(StickerCacheWrites.Batch batch, String version, Uri collection,
                                      String[] columns, Cursor row) {
        long id = row.getLong(0), size = row.getLong(2), modified = row.getLong(3);
        Uri uri = ContentUris.withAppendedId(collection, id);
        String stamp = version + ":" + modified + ":" + size;
        return batch.inspect(uri.toString(), stamp, size, row.getString(1), new StickerCacheWrites.Source() {
            @Override public InputStream open() throws IOException {
                return batch.context.getContentResolver().openInputStream(uri);
            }
            @Override public boolean current() {
                try (Cursor current = querySource(batch.context, uri, columns)) {
                    return current != null && current.moveToFirst() && sourceVisible(current)
                            && current.getLong(2) == size && current.getLong(3) == modified;
                } catch (RuntimeException revoked) { return false; }
            }
        });
    }

    private static Cursor querySource(Context context, Uri uri, String[] columns) {
        List<String> arguments = new ArrayList<>();
        String condition = sources(arguments) + (Build.VERSION.SDK_INT >= 30 ? " AND is_trashed=0" : "");
        return context.getContentResolver().query(uri, columns, condition, arguments.toArray(new String[0]), null);
    }

    private static boolean knownOwner(String owner) {
        return StickerCacheWrites.WECHAT.equals(owner) || StickerCacheWrites.DOUYIN.equals(owner);
    }

    private static boolean sourceVisible(Cursor row) {
        return Build.VERSION.SDK_INT < 34 || knownOwner(row.getString(4));
    }

    private static void inspectById(StickerCacheWrites.Batch batch, String volume, String version,
                                    Uri collection, String[] columns, long id) {
        try (Cursor current = querySource(batch.context, ContentUris.withAppendedId(collection, id), columns)) {
            if (current == null) batch.defer(volume, id, true);
            else batch.defer(volume, id, current.moveToFirst() && sourceVisible(current)
                    && !inspectRow(batch, version, collection, columns, current));
        }
    }

    private static void retryIncomplete(StickerCacheWrites.Batch batch, String volume, String version,
                                        Uri collection, String[] columns) {
        List<Long> ids = new ArrayList<>();
        try (Cursor due = batch.deferred(volume)) {
            while (due.moveToNext()) ids.add(due.getLong(0));
        }
        for (long id : ids) {
            if (!batch.space() || !batch.active()) return;
            inspectById(batch, volume, version, collection, columns, id);
        }
    }
}
