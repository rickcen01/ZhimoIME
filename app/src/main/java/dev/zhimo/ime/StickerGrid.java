package dev.zhimo.ime;

import android.content.Context;
import android.graphics.Bitmap;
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
    private static final LruCache<String,Bitmap> cache = new LruCache<String,Bitmap>(4*1024*1024) {
        @Override protected int sizeOf(String key,Bitmap b) { return b.getAllocationByteCount(); }
    };
    private final BaseAdapter cells;
    private final class Tile extends LinearLayout {
        final ImageView image;
        final TextView name;
        StickerLibrary.Item item;
        Tile(Context c, Consumer<StickerLibrary.Item> pick, Consumer<StickerLibrary.Item> hold) {
            super(c); setOrientation(VERTICAL); setGravity(Gravity.CENTER);
            setLayoutParams(new AbsListView.LayoutParams(-1,Ui.dp(c,82))); int pad=Ui.dp(c,3); setPadding(pad,pad,pad,pad);
            setFocusable(true); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            image=new ImageView(c); image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            image.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); addView(image,new LayoutParams(-1,0,1));
            name=Ui.text(c,"",11,Ui.MUTED,false); name.setSingleLine(); name.setGravity(Gravity.CENTER);
            name.setEllipsize(TextUtils.TruncateAt.END); name.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(name,new LayoutParams(-1,-2));
            setOnClickListener(v->pick.accept(item)); setOnLongClickListener(v->{hold.accept(item);return true;});
        }
        void bind(StickerLibrary.Item next) {
            item=next; name.setText(item.name); setContentDescription("表情包 "+item.name);
            Bitmap hit=cache.get(next.id); image.setImageBitmap(hit);
            if(hit!=null) return;
            images.execute(()->{
                try {
                    Bitmap b=library.thumb(next.id,Ui.dp(getContext(),80)); if(b==null)return;
                    cache.put(next.id,b); main.post(()->{ if(next.id.equals(item.id)) image.setImageBitmap(b); });
                } catch(Exception unreadable) { }
            });
        }
    }
    StickerGrid(Context c, Consumer<StickerLibrary.Item> pick, Consumer<StickerLibrary.Item> hold) {
        super(c); library=StickerLibrary.get(c); setNumColumns(AUTO_FIT);
        setColumnWidth(Ui.dp(c,76)); setStretchMode(STRETCH_COLUMN_WIDTH);
        cells=new BaseAdapter() {
            public int getCount() { return items.size(); }
            public Object getItem(int pos) { return items.get(pos); }
            public long getItemId(int pos) { return pos; }
            public View getView(int pos,View recycled,ViewGroup parent) {
                Tile tile=recycled==null?new Tile(c,pick,hold):(Tile)recycled; tile.bind(items.get(pos)); return tile;
            }
        };
        setAdapter(cells);
    }
    void reload(Consumer<Integer> loaded) {
        onLoaded=loaded; int current=++generation;
        images.execute(()->{
            try {
                List<StickerLibrary.Item> list=library.list();
                main.post(()->{if(current==generation){items=list; cells.notifyDataSetChanged(); loaded.accept(list.size());}});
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
