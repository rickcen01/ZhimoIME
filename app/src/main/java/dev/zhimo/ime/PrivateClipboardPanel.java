package dev.zhimo.ime;

import android.content.Context;
import android.graphics.Canvas;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.function.Consumer;

final class PrivateClipboardPanel extends LinearLayout {
    private final Consumer<String> action;
    private final TextView status;
    private final ListView list;
    private final Button order, previous, nextPage;
    private boolean pinnedFirst = true, scrollToStart;
    private final LinearLayout controls;
    private final BaseAdapter adapter;
    private List<PrivateClipboard.Preview> rows = Collections.emptyList();
    private String note = "正在打开本机剪贴板…";
    private String feedback;
    private final Runnable finishFeedback = () -> { feedback = null; normal(); };

    PrivateClipboardPanel(Context context, Consumer<String> action) {
        super(context); this.action = action; setOrientation(VERTICAL);
        setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        if (android.os.Build.VERSION.SDK_INT >= 29) setImportantForContentCapture(IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
        status = Ui.text(context, note, 12, Ui.MUTED, false);
        LinearLayout header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        addView(header, new LayoutParams(-1, Ui.dp(context, 34)));
        status.setSingleLine(); status.setEllipsize(TextUtils.TruncateAt.END);
        status.setPadding(Ui.dp(context, 6), 0, 0, 0);
        header.addView(status, new LayoutParams(0, -2, 1));
        previous = navigation(header, "‹", "上一页", "CLIP_PREV");
        nextPage = navigation(header, "›", "下一页", "CLIP_NEXT");
        order = control("");
        order.setOnClickListener(v -> action.accept("CLIP_ORDER"));
        header.addView(order, new LayoutParams(Ui.dp(context, 80), -1));
        controls = new LinearLayout(context); addView(controls, new LayoutParams(-1, Ui.dp(context, 39)));
        normal();
        list = new ListView(context); list.setDividerHeight(Ui.dp(context, 1));
        adapter = new BaseAdapter() {
            public int getCount() { return rows.size(); }
            public Object getItem(int position) { return rows.get(position); }
            public long getItemId(int position) { return position; }
            public View getView(int position, View recycled, ViewGroup parent) {
                ClipRow row = recycled == null ? new ClipRow(context) : (ClipRow) recycled;
                row.bind(rows.get(position), position + 1); return row;
            }
        };
        list.setAdapter(adapter); addView(list, new LayoutParams(-1, 0, 1));
    }
    private long offset, count;
    long offset() { return offset; }
    boolean pinnedFirst() { return pinnedFirst; }
    void toggleOrder() { pinnedFirst = !pinnedFirst; offset = 0; scrollToStart = true; }
    void move(boolean next) {
        offset = Math.max(0, offset + (next ? PrivateClipboard.PAGE_SIZE : -PrivateClipboard.PAGE_SIZE));
        scrollToStart = true;
    }
    void show(PrivateClipboard.Page page) {
        scrollToStart |= page.offset != offset;
        offset = page.offset; count = page.count;
        rows = page.rows; note = rows.isEmpty() ? "选中文字后可存入。内容会保留到你手动删除。"
                : count > PrivateClipboard.PAGE_SIZE ? (offset + 1) + "–" + (offset + rows.size()) + " / " + count + " 条"
                : "已存 " + count + " 条 · 点击粘贴";
        normal(); adapter.notifyDataSetChanged();
        if (scrollToStart) { list.setSelection(0); scrollToStart = false; }
    }
    void failed(String message) { note = message; rows = Collections.emptyList(); normal(); adapter.notifyDataSetChanged(); }
    void notifyUser(String message) {
        removeCallbacks(finishFeedback); feedback = message; status.setText(message); postDelayed(finishFeedback, 1800);
    }
    private Button control(String title) {
        Button b = new Button(getContext(), null, android.R.attr.borderlessButtonStyle);
        b.setAllCaps(false); b.setSingleLine(true); b.setTextSize(14); b.setTextColor(Ui.color(getContext(), Ui.GREEN));
        b.setText(title); b.setPadding(0,0,0,0); b.setMinimumWidth(0); b.setMinWidth(0);
        b.setMinimumHeight(0); b.setMinHeight(0); return b;
    }
    private Button navigation(LinearLayout header, String label, String description, String command) {
        Button b = control(label); b.setTextSize(23); b.setContentDescription(description);
        b.setOnClickListener(v -> action.accept(command));
        header.addView(b, new LayoutParams(Ui.dp(getContext(), 40), -1));
        return b;
    }
    private void option(String title, Runnable click) {
        Button b = control(title); b.setOnClickListener(v -> click.run()); controls.addView(b, new LayoutParams(0, -1, 1));
    }
    private void normal() {
        order.setText(pinnedFirst ? "按时间" : "置顶优先");
        order.setVisibility(count > 1 ? VISIBLE : GONE);
        previous.setVisibility(count > PrivateClipboard.PAGE_SIZE ? VISIBLE : GONE);
        nextPage.setVisibility(previous.getVisibility());
        previous.setEnabled(offset > 0);
        nextPage.setEnabled(offset + rows.size() < count);
        status.setText(feedback == null ? note : feedback); controls.removeAllViews();
        option("存选区", () -> action.accept("CLIP_COPY"));
        option("从系统收存", () -> action.accept("CLIP_IMPORT"));
        Prefs prefs = new Prefs(getContext());
        option(prefs.autoClip() ? "自动收存 ✓" : "自动收存", () -> {
            boolean on = !prefs.autoClip(); prefs.put("autoClip", on);
            notifyUser(on ? "新复制的内容将自动加密收存" : "已关闭自动收存"); normal();
        });
        option("清空", () -> confirm(null));
    }
    private void confirm(UUID id) {
        order.setVisibility(GONE); previous.setVisibility(GONE); nextPage.setVisibility(GONE);
        removeCallbacks(finishFeedback); feedback = null;
        status.setText(id == null ? "删除全部私人剪贴内容（含置顶）？" : "删除这条私人剪贴内容？");
        controls.removeAllViews(); option("取消", this::normal);
        option(id == null ? "确认清空" : "确认删除", () -> {
            normal(); action.accept(id == null ? "CLIP_CLEAR" : "CLIP_DELETE:" + id);
        });
    }
    @Override protected void onDetachedFromWindow() { removeCallbacks(finishFeedback); super.onDetachedFromWindow(); }
    private final class ClipRow extends LinearLayout {
        final PreviewCell cell; final Button pin, delete;
        ClipRow(Context c) {
            super(c); int height = Ui.dp(c, 44);
            cell = new PreviewCell(c); addView(cell, new LayoutParams(0, height, 1));
            pin = control(""); delete = control("删除");
            addView(pin, new LayoutParams(Ui.dp(c, 61), height)); addView(delete, new LayoutParams(Ui.dp(c, 48), height));
        }
        void bind(PrivateClipboard.Preview item, int number) {
            UUID id = item.id;
            cell.line = item.line; cell.invalidate();
            cell.setContentDescription("粘贴第 " + number + " 条" + (item.pinned ? "，已置顶" : ""));
            cell.setOnClickListener(v -> action.accept("CLIP_PASTE:" + id));
            pin.setText(item.pinned ? "取消置顶" : "置顶"); pin.setContentDescription(pin.getText() + "第 " + number + " 条");
            pin.setOnClickListener(v -> action.accept("CLIP_PIN:" + id));
            delete.setContentDescription("删除第 " + number + " 条"); delete.setOnClickListener(v -> confirm(id));
        }
    }
    // Draw only while the IME window is secure. The accessibility node exposes the action
    // and position, keeping private text out of view metadata and saved instance state.
    private static final class PreviewCell extends View {
        private final TextPaint paint = new TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        String line = "";
        PreviewCell(Context c) {
            super(c); setSoundEffectsEnabled(false); setFocusable(true); setSaveEnabled(false);
            paint.setColor(Ui.color(c, Ui.INK));
            paint.setTextSize(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 16, getResources().getDisplayMetrics()));
            if (android.os.Build.VERSION.SDK_INT >= 34) setAccessibilityDataSensitive(ACCESSIBILITY_DATA_SENSITIVE_YES);
        }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas); int pad = Ui.dp(getContext(), 8);
            String display = TextUtils.ellipsize(line, paint, Math.max(0, getWidth() - pad * 2), TextUtils.TruncateAt.END).toString();
            canvas.drawText(display, pad, (getHeight() - paint.ascent() - paint.descent()) / 2, paint);
        }
    }
}
