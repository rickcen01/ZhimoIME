package dev.zhimo.ime;

import android.content.Context;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.*;
import java.util.List;

/** Keeps category controls and paging separate from text sent to the editor. */
final class SymbolPanel extends LinearLayout {
    interface Keys {
        Button control(String label, String action);
        Button symbol(String text);
    }
    private final Keys keys;
    private final List<String> groups, recent;
    private final LinearLayout tabs, grid;
    private final HorizontalScrollView rail;
    private final Button previous, next;
    private final TextView pageNumber;
    private final boolean english;
    private final int accent, surface, selected;
    private int columns, rows;
    private String group;
    private int page;
    private List<String> items;

    SymbolPanel(Context ctx, Keys keys, boolean english, boolean asciiOnly, boolean privateMode,
                List<String> recent, String initialGroup, int keyHeight, int width, int accent, int surface, int selected) {
        super(ctx); this.keys = keys; this.english = english; this.recent = recent;
        this.accent = accent; this.surface = surface; this.selected = selected;
        groups = SymbolCatalog.categories(asciiOnly, privateMode);
        columns = width < Ui.dp(ctx, 345) ? 5 : 6;
        rows = keyHeight < 40 ? 2 : 3;
        setOrientation(VERTICAL);
        LinearLayout bar = new LinearLayout(ctx); bar.setGravity(Gravity.CENTER_VERTICAL);
        Button all = keys.control("分类", ""); all.setContentDescription("全部符号分类");
        all.setOnClickListener(v -> {
            PopupMenu menu = new PopupMenu(ctx, all);
            for (String name : groups) menu.getMenu().add(name);
            menu.setOnMenuItemClickListener(item -> { select(item.getTitle().toString()); return true; });
            menu.show();
        });
        bar.addView(all, new LayoutParams(Ui.dp(ctx, 45), -1));
        rail = new HorizontalScrollView(ctx); rail.setHorizontalScrollBarEnabled(false);
        tabs = new LinearLayout(ctx); rail.addView(tabs);
        for (String name : groups) {
            Button tab = keys.control(name, "");
            tab.setContentDescription(name + "符号"); tab.setOnClickListener(v -> select(name));
            tabs.addView(tab, new LayoutParams(Ui.dp(ctx, 48), -1));
        }
        bar.addView(rail, new LayoutParams(0, -1, 1));
        addView(bar, new LayoutParams(-1, Ui.dp(ctx, Math.min(38, keyHeight))));
        grid = new Pages(ctx); grid.setOrientation(VERTICAL);
        addView(grid, new LayoutParams(-1, 0, 1));
        LinearLayout controls = new LinearLayout(ctx);
        controls.addView(keys.control("返回", "BACK_MODE"), new LayoutParams(0, -1, 1.25f));
        previous = keys.control("‹", ""); next = keys.control("›", "");
        previous.setTextSize(24); next.setTextSize(24);
        previous.setContentDescription("上一页符号"); next.setContentDescription("下一页符号");
        previous.setOnClickListener(v -> turn(-1)); next.setOnClickListener(v -> turn(1));
        controls.addView(previous, new LayoutParams(0, -1, .85f));
        pageNumber = Ui.text(ctx, "", 13, accent, false); pageNumber.setGravity(Gravity.CENTER);
        controls.addView(pageNumber, new LayoutParams(0, -1, .9f));
        controls.addView(next, new LayoutParams(0, -1, .85f));
        controls.addView(keys.control("空格", "SPACE"), new LayoutParams(0, -1, 1.6f));
        controls.addView(keys.control("⌫", "BACKSPACE"), new LayoutParams(0, -1, 1f));
        controls.addView(keys.control("回车", "ENTER"), new LayoutParams(0, -1, 1.15f));
        addView(controls, new LayoutParams(-1, Ui.dp(ctx, keyHeight + 5)));
        select(groups.contains(initialGroup) ? initialGroup : "常用");
    }
    String group() { return group; }
    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        if (MeasureSpec.getMode(widthSpec) == MeasureSpec.EXACTLY && MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY) {
            int cell = MeasureSpec.getSize(heightSpec) / 4;
            int cols = MeasureSpec.getSize(widthSpec) < Ui.dp(getContext(), 345) ? 5 : 6;
            int gridRows = cell < Ui.dp(getContext(), 45) ? 2 : 3;
            if (cols != columns || gridRows != rows) {
                int firstItem = page * columns * rows;
                columns = cols; rows = gridRows; page = firstItem / (columns * rows);
                populate();
            }
            adjustHeight(getChildAt(0), Math.min(Ui.dp(getContext(), 38), cell - Ui.dp(getContext(), 5)));
            adjustHeight(getChildAt(2), cell);
        }
        super.onMeasure(widthSpec, heightSpec);
    }
    private static void adjustHeight(View view, int height) {
        LayoutParams params = (LayoutParams)view.getLayoutParams();
        if (params.height != height) { params.height = height; view.setLayoutParams(params); }
    }
    private void select(String name) {
        group = name; page = 0;
        items = name.equals(SymbolCatalog.RECENT) ? new java.util.ArrayList<>(recent) : SymbolCatalog.symbols(name, english);
        for (int i = 0; i < groups.size(); i++) {
            Button tab = (Button)tabs.getChildAt(i); boolean active = name.equals(groups.get(i));
            tab.setSelected(active); tab.setBackgroundColor(active ? selected : surface);
            if (active) tab.post(() -> rail.smoothScrollTo(tab.getLeft() - (rail.getWidth() - tab.getWidth()) / 2, 0));
        }
        populate();
    }
    private void turn(int step) {
        int offset = page + step;
        if (offset >= 0 && offset * columns * rows < items.size()) { page = offset; populate(); }
    }
    private void populate() {
        int pages = Math.max(1, (items.size() + rows * columns - 1) / (rows * columns));
        pageNumber.setText((page + 1) + "/" + pages);
        pageNumber.setContentDescription("第 " + (page + 1) + " 页，共 " + pages + " 页");
        previous.setEnabled(page > 0); previous.setAlpha(previous.isEnabled() ? 1f : .35f);
        next.setEnabled(page + 1 < pages); next.setAlpha(next.isEnabled() ? 1f : .35f);
        grid.removeAllViews();
        if (items.isEmpty()) {
            TextView empty = Ui.text(getContext(), "这里会显示本次输入用过的符号", 14, accent, false);
            empty.setGravity(Gravity.CENTER); grid.addView(empty, new LayoutParams(-1, -1)); return;
        }
        int index = page * rows * columns;
        for (int r = 0; r < rows; r++) {
            LinearLayout line = new LinearLayout(getContext());
            for (int c = 0; c < columns; c++, index++) {
                View cell = index < items.size() ? keys.symbol(items.get(index)) : new Space(getContext());
                line.addView(cell, new LayoutParams(0, -1, 1));
            }
            grid.addView(line, new LayoutParams(-1, 0, 1));
        }
    }

    private final class Pages extends LinearLayout {
        final int slop; float x, y;
        Pages(Context ctx) { super(ctx); slop = ViewConfiguration.get(ctx).getScaledTouchSlop(); }
        @Override public boolean onInterceptTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) { x = event.getX(); y = event.getY(); }
            float dx = Math.abs(event.getX() - x), dy = Math.abs(event.getY() - y);
            return event.getActionMasked() == MotionEvent.ACTION_MOVE && dx > slop * 2 && dx > dy * 1.5f;
        }
        @Override public boolean onTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                float dx = event.getX() - x;
                if (Math.abs(dx) > Math.max(slop * 3, getWidth() / 10f)) turn(dx < 0 ? 1 : -1);
            }
            return true;
        }
    }
}
