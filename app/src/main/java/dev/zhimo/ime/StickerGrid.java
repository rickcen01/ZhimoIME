package dev.zhimo.ime;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

final class StickerGrid extends GridView {
    private final StickerLibrary library;
    private List<StickerLibrary.Item> items = Collections.emptyList();
    private final Handler main = new Handler(Looper.getMainLooper());
    private Consumer<Integer> onLoaded;
    private int generation;
    private final Runnable refresh=()->{if(onLoaded!=null)reload(onLoaded);};
    private final android.database.ContentObserver changes=new android.database.ContentObserver(main) {
        @Override public void onChange(boolean self) { main.removeCallbacks(refresh); main.postDelayed(refresh,100); }
    };
    private static final ExecutorService images = Executors.newFixedThreadPool(2);
    // Decode only the long-pressed item as an animation. Tiles remain thumbnails
    // and the file that the editor ultimately reads is never re-encoded.
    static ImageView preview(Context context, StickerLibrary.Item item) {
        return new ImageView(context) {
            private volatile int request;
            @Override protected void onAttachedToWindow() {
                super.onAttachedToWindow();
                setScaleType(ScaleType.FIT_CENTER);
                int ticket = ++request;
                StickerLibrary files = StickerLibrary.get(context);
                images.execute(() -> {
                    if (ticket != request) return;
                    Drawable decoded = null;
                    if (android.os.Build.VERSION.SDK_INT >= 28) {
                        try { decoded = PreviewDecoder.decode(files.file(item.id)); }
                        catch (Exception unavailable) { /* Fall back to the sampled still. */ }
                    }
                    if (decoded == null && ticket == request) {
                        try {
                            Bitmap bitmap = files.thumb(item.id, 200);
                            if (bitmap != null) decoded = new BitmapDrawable(context.getResources(), bitmap);
                        } catch (Exception unavailable) { /* Item may have been removed. */ }
                    }
                    Drawable image = decoded;
                    new Handler(Looper.getMainLooper()).post(() -> {
                        if (ticket != request || !isAttachedToWindow()) return;
                        setImageDrawable(image);
                        updatePlayback();
                        setContentDescription(image == null ? "预览不可用" :
                                (image instanceof Animatable ? "动图预览 " : "表情预览 ") + item.name);
                    });
                });
            }
            private void updatePlayback() {
                if (!(getDrawable() instanceof Animatable)) return;
                Animatable animation = (Animatable) getDrawable();
                if (isShown() && getWindowVisibility() == VISIBLE) animation.start(); else animation.stop();
            }
            @Override public void onVisibilityAggregated(boolean visible) {
                super.onVisibilityAggregated(visible); updatePlayback();
            }
            @Override protected void onDetachedFromWindow() {
                ++request;
                if (getDrawable() instanceof Animatable) ((Animatable)getDrawable()).stop();
                setImageDrawable(null);
                super.onDetachedFromWindow();
            }
        };
    }
    @android.annotation.TargetApi(28)
    private static final class PreviewDecoder {
        static Drawable decode(java.io.File file) throws java.io.IOException {
            return android.graphics.ImageDecoder.decodeDrawable(android.graphics.ImageDecoder.createSource(file),
                    (decoder, info, source) -> {
                        int width = info.getSize().getWidth(), height = info.getSize().getHeight();
                        int longer = Math.max(width, height);
                        if (longer > 400) decoder.setTargetSize(Math.max(1, (int)(width * 400L / longer)),
                                Math.max(1, (int)(height * 400L / longer)));
                    });
        }
    }
    private static final LruCache<String,Bitmap> cache = new LruCache<String,Bitmap>(4*1024*1024) {
        @Override protected int sizeOf(String key,Bitmap b) { return b.getAllocationByteCount(); }
    };
    private final BaseAdapter cells;
    private final Set<String> selected=new LinkedHashSet<>();
    private Consumer<StickerLibrary.Item> pick, hold;
    private boolean managing;
    private final class Tile extends LinearLayout {
        final ImageView image;
        final TextView name;
        final CheckBox mark;
        volatile StickerLibrary.Item item;
        Tile(Context c) {
            super(c); setOrientation(VERTICAL); setGravity(Gravity.CENTER);
            setLayoutParams(new AbsListView.LayoutParams(-1,Ui.dp(c,82))); int pad=Ui.dp(c,3); setPadding(pad,pad,pad,pad);
            setFocusable(true); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            image=new ImageView(c); image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            image.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            FrameLayout preview=new FrameLayout(c); addView(preview,new LayoutParams(-1,0,1));
            preview.addView(image,new FrameLayout.LayoutParams(-1,-1));
            mark=new CheckBox(c);
            mark.setClickable(false); mark.setLongClickable(false); mark.setFocusable(false);
            mark.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            preview.addView(mark,new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.END));
            name=Ui.text(c,"",11,Ui.MUTED,false); name.setSingleLine(); name.setGravity(Gravity.CENTER);
            name.setEllipsize(TextUtils.TruncateAt.END); name.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(name,new LayoutParams(-1,-2));
            setOnClickListener(v->pick.accept(item)); setOnLongClickListener(v->{hold.accept(item);return true;});
        }
        void bind(StickerLibrary.Item next) {
            item=next; name.setText(item.name); setContentDescription("表情包 "+item.name);
            mark.setVisibility(managing?VISIBLE:GONE); mark.setChecked(selected.contains(item.id));
            Bitmap hit=cache.get(next.id); image.setImageBitmap(hit);
            if(hit!=null) return;
            images.execute(()->{
                if (item != next) return;
                try {
                    Bitmap b=library.thumb(next.id,Ui.dp(getContext(),80)); if(b==null)return;
                    cache.put(next.id,b); main.post(()->{ if(next.id.equals(item.id)) image.setImageBitmap(b); });
                } catch(Exception unreadable) { }
            });
        }
        @Override public void onInitializeAccessibilityNodeInfo(android.view.accessibility.AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            if(managing && item!=null) { info.setCheckable(true); info.setChecked(selected.contains(item.id)); }
        }
    }
    StickerGrid(Context c) {
        super(c); library=StickerLibrary.get(c); setNumColumns(AUTO_FIT);
        setColumnWidth(Ui.dp(c,76)); setStretchMode(STRETCH_COLUMN_WIDTH);
        cells=new BaseAdapter() {
            public int getCount() { return items.size(); }
            public Object getItem(int pos) { return items.get(pos); }
            public long getItemId(int pos) { return pos; }
            public View getView(int pos,View recycled,ViewGroup parent) {
                Tile tile=recycled==null?new Tile(c):(Tile)recycled; tile.bind(items.get(pos)); return tile;
            }
        };
        setAdapter(cells);
    }
    void setItemActions(Consumer<StickerLibrary.Item> pick, Consumer<StickerLibrary.Item> hold) {
        this.pick=pick; this.hold=hold;
    }
    boolean managing() { return managing; }
    void setManaging(boolean value) {
        managing=value; selected.clear(); cells.notifyDataSetChanged();
    }
    int selectionCount() { return selected.size(); }
    boolean isSelected(String id) { return selected.contains(id); }
    List<StickerLibrary.Item> selectedItems() {
        Map<String,StickerLibrary.Item> byId=new HashMap<>();
        for(StickerLibrary.Item item:items) if(selected.contains(item.id)) byId.put(item.id,item);
        List<StickerLibrary.Item> ordered=new ArrayList<>(selected.size());
        for(String id:selected) {
            StickerLibrary.Item item=byId.get(id);
            if(item==null) return Collections.emptyList();
            ordered.add(item);
        }
        return ordered;
    }
    void toggle(String id) {
        if(!selected.remove(id)) selected.add(id);
        cells.notifyDataSetChanged();
    }
    Set<String> snapshot(boolean all) {
        if(!all) return new LinkedHashSet<>(selected);
        Set<String> ids=new LinkedHashSet<>();
        for(StickerLibrary.Item item:items) ids.add(item.id);
        return ids;
    }
    void selectAllOrNone() {
        if(selected.size()==items.size()) selected.clear();
        else selected.addAll(snapshot(true));
        cells.notifyDataSetChanged();
    }
    void restoreSelection(Collection<String> ids) {
        managing=true; selected.addAll(ids); cells.notifyDataSetChanged();
    }
    void reload(Consumer<Integer> loaded) {
        onLoaded=loaded; int current=++generation;
        images.execute(()->{
            try {
                List<StickerLibrary.Item> list=library.list();
                main.post(()->{
                    if(current!=generation) return;
                    items=list;
                    if(!selected.isEmpty()) selected.retainAll(snapshot(true));
                    cells.notifyDataSetChanged(); loaded.accept(list.size());
                });
            } catch(Exception e) { main.post(()->{if(current==generation)loaded.accept(-1);}); }
        });
    }
    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        getContext().getContentResolver().registerContentObserver(StickerDocumentsProvider.CHILDREN,false,changes);
        main.post(refresh);
    }
    @Override protected void onDetachedFromWindow() {
        getContext().getContentResolver().unregisterContentObserver(changes);
        main.removeCallbacks(refresh); ++generation; super.onDetachedFromWindow();
    }
}
