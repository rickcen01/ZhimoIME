package dev.zhimo.ime;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.widget.*;
import dev.zhimo.ime.core.Candidate;
import java.util.List;
import java.util.Collections;

/** Native, accessible controls; no WebView, remote content or clipboard listener. */
final class KeyboardView extends LinearLayout {
    interface Actions { void key(String key); void pick(Candidate candidate, long revision); void reject(Candidate candidate, long revision); }
    private final Actions actions;
    private final LinearLayout keys, candidateRow;
    private final HorizontalScrollView candidateScroll;
    private final TextView status;
    private final Button privacy, layout, expand, clear, literal, undo;
    private final HorizontalScrollView syllableScroll;
    private final LinearLayout syllableRow, candidateGrid;
    private final ScrollView candidatePanel;
    private final Prefs prefs;
    private final int ink, surface, keyColor, function, accent;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable repeat;
    private String mode = "";
    private boolean lastShift, lastT9;
    private int keyHeight;
    private boolean expanded, symbolPage, lastAscii, privateDisplay;
    private String lastEnter = "换行", syllableKey = "";
    private List<Candidate> shown = Collections.emptyList();
    private long shownRevision = -1;

    KeyboardView(Context context, Actions actions) {
        super(context); this.actions = actions; prefs = new Prefs(context); setOrientation(VERTICAL);
        boolean dark = Ui.dark(context);
        ink = dark ? Color.rgb(232, 241, 230) : Ui.INK;
        surface = dark ? Color.rgb(24, 35, 31) : Color.rgb(231, 237, 228);
        keyColor = dark ? Color.rgb(48, 62, 55) : Color.WHITE;
        function = dark ? Color.rgb(57, 78, 65) : Color.rgb(207, 222, 201);
        accent = dark ? Color.rgb(163, 211, 171) : Ui.GREEN;
        boolean landscape = context.getResources().getConfiguration().orientation == 2;
        keyHeight = landscape ? 38 : 51;
        setPadding(Ui.dp(context, 4), Ui.dp(context, 3), Ui.dp(context, 4), Ui.dp(context, 6));
        setBackgroundColor(surface);
        LinearLayout toolbar = new LinearLayout(context); toolbar.setGravity(Gravity.CENTER_VERTICAL);
        Button brand = small("知墨", "SETTINGS"); toolbar.addView(brand, new LayoutParams(0, Ui.dp(context, 38), 1));
        layout = small("26 / 9", "LAYOUT"); toolbar.addView(layout, new LayoutParams(0, Ui.dp(context, 38), 1));
        privacy = small("隐身", "PRIVATE"); toolbar.addView(privacy, new LayoutParams(0, Ui.dp(context, 38), 1));
        toolbar.addView(small("记忆", "MEMORY"), new LayoutParams(0, Ui.dp(context, 38), 1));
        toolbar.addView(small("⌄", "HIDE"), new LayoutParams(Ui.dp(context, 40), Ui.dp(context, 38)));
        addView(toolbar);
        status = Ui.text(context, "正在准备离线词库…", 12, accent, false);
        status.setSingleLine(true); status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        status.setPadding(Ui.dp(context, 8), 0, Ui.dp(context, 8), 0);
        status.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout statusBar = new LinearLayout(context); statusBar.addView(status, new LayoutParams(0, Ui.dp(context, 28), 1));
        literal = small("原样", "LITERAL"); literal.setContentDescription("原样上屏"); statusBar.addView(literal, new LayoutParams(Ui.dp(context, 48), Ui.dp(context, 28)));
        clear = small("清空", "CLEAR"); clear.setContentDescription("清空拼音"); statusBar.addView(clear, new LayoutParams(Ui.dp(context, 48), Ui.dp(context, 28)));
        undo = small("撤销选词", "UNDO"); statusBar.addView(undo, new LayoutParams(Ui.dp(context, 78), Ui.dp(context, 28))); addView(statusBar);
        syllableScroll = new HorizontalScrollView(context); syllableScroll.setHorizontalScrollBarEnabled(false);
        syllableRow = new LinearLayout(context); syllableScroll.addView(syllableRow); addView(syllableScroll, new LayoutParams(-1, Ui.dp(context, 34)));
        candidateScroll = new HorizontalScrollView(context); candidateScroll.setHorizontalScrollBarEnabled(false);
        candidateRow = new LinearLayout(context); candidateRow.setGravity(Gravity.CENTER_VERTICAL);
        candidateScroll.addView(candidateRow);
        LinearLayout candidatesBar = new LinearLayout(context); candidatesBar.addView(candidateScroll, new LayoutParams(0, Ui.dp(context, 46), 1));
        expand = small("展开", "EXPAND"); expand.setContentDescription("展开候选"); candidatesBar.addView(expand, new LayoutParams(Ui.dp(context, 48), Ui.dp(context, 46))); addView(candidatesBar);
        keys = Ui.column(context); addView(keys, new LayoutParams(-1, -2));
        candidatePanel = new ScrollView(context); candidateGrid = Ui.column(context); candidatePanel.addView(candidateGrid);
        addView(candidatePanel, new LayoutParams(-1, Ui.dp(context, 224))); candidatePanel.setVisibility(GONE);
        setOnApplyWindowInsetsListener((view, insets) -> {
            int bottom = android.os.Build.VERSION.SDK_INT >= 30
                    ? insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom
                    : insets.getSystemWindowInsetBottom();
            view.setPadding(Ui.dp(context, 4), Ui.dp(context, 3), Ui.dp(context, 4), Ui.dp(context, 6) + bottom);
            return insets;
        });
    }
    private Button small(String label, String key) {
        Button b = button(label, key, false); b.setTextSize(13); b.setBackgroundColor(Color.TRANSPARENT);
        return b;
    }
    private Button button(String label, String action, boolean special) {
        Context c = getContext(); Button b = new Button(c); b.setText(label); b.setTextSize(18);
        b.setAllCaps(false); b.setTextColor(ink); b.setMinWidth(0); b.setMinimumWidth(0);
        b.setMinHeight(0); b.setMinimumHeight(0); b.setPadding(0, 0, 0, 0);
        GradientDrawable normal = Ui.shape(special ? function : keyColor, 8, c);
        android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, Ui.shape(function, 8, c));
        states.addState(new int[]{}, normal); b.setBackground(states);
        b.setContentDescription(action.equals("BACKSPACE") ? "删除" : action.equals("SPACE") ? "空格或选择首候选" : action.equals("HIDE") ? "收起键盘" : label);
        b.setOnClickListener(v -> {
            if (prefs.haptic()) v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            if (action.equals("EXPAND")) { expanded = !expanded; updateExpanded(); }
            else if (action.equals("SYMBOL_PAGE")) { symbolPage = !symbolPage; mode = ""; renderLayout("symbol", lastT9, lastShift, lastEnter, lastAscii); }
            else actions.key(action);
        });
        int number = "qwertyuiop".indexOf(action);
        if (action.length() == 1 && number >= 0) b.setOnLongClickListener(v -> {
            if (prefs.haptic()) v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            actions.key(Integer.toString((number + 1) % 10)); return true;
        });
        if (action.equals("SPACE")) {
            final float[] start = {0}; final int[] steps = {0}; final boolean[] moved = {false};
            b.setOnTouchListener((v, e) -> {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { start[0] = e.getX(); steps[0] = 0; moved[0] = false; v.setPressed(true); return true; }
                if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    float dx = e.getX() - start[0];
                    if (Math.abs(dx) >= Ui.dp(c, 22)) moved[0] = true;
                    if (moved[0]) {
                        int target = (int) (dx / Ui.dp(c, 18)), count = Math.min(8, Math.abs(target - steps[0]));
                        String direction = target > steps[0] ? "CURSOR_RIGHT" : "CURSOR_LEFT";
                        for (int i = 0; i < count; i++) actions.key(direction);
                        steps[0] = target;
                    }
                    return true;
                }
                if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                    v.setPressed(false); if (!moved[0] && e.getActionMasked() == MotionEvent.ACTION_UP) v.performClick(); return true;
                }
                return true;
            });
        }
        if (action.equals("BACKSPACE")) b.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                stopRepeat(); v.setPressed(true); v.performClick();
                repeat = new Runnable() { public void run() { actions.key("BACKSPACE"); handler.postDelayed(this, 65); } };
                handler.postDelayed(repeat, 380); return true;
            }
            if (event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                stopRepeat(); v.setPressed(false); return true;
            }
            return true;
        });
        return b;
    }
    private void row(String[] labels, String[] actions, float[] weights) {
        LinearLayout row = new LinearLayout(getContext());
        for (int i = 0; i < labels.length; i++) {
            boolean special = actions[i].length() > 1;
            Button b = button(labels[i], actions[i], special);
            LayoutParams params = new LayoutParams(0, Ui.dp(getContext(), keyHeight), weights == null ? 1 : weights[i]);
            params.setMargins(Ui.dp(getContext(), 2), Ui.dp(getContext(), 3), Ui.dp(getContext(), 2), Ui.dp(getContext(), 2));
            row.addView(b, params);
        }
        keys.addView(row, new LayoutParams(-1, -2));
    }
    private void letters(String letters, boolean shift) {
        String[] labels = new String[letters.length()], actions = new String[letters.length()];
        for (int i = 0; i < letters.length(); i++) {
            actions[i] = String.valueOf(letters.charAt(i)); labels[i] = shift ? actions[i].toUpperCase(java.util.Locale.ROOT) : actions[i];
        }
        row(labels, actions, null);
    }
    void renderLayout(String mode, boolean t9, boolean shift, String enterLabel, boolean ascii) {
        boolean landscape = getResources().getConfiguration().orientation == 2;
        int height = landscape ? Math.round(prefs.height() * 0.72f) : prefs.height();
        if (this.mode.equals(mode + enterLabel) && lastT9 == t9 && lastShift == shift && lastAscii == ascii && keyHeight == height) return;
        this.mode = mode + enterLabel; lastT9 = t9; lastShift = shift;
        lastAscii = ascii; lastEnter = enterLabel; keyHeight = height;
        candidatePanel.setLayoutParams(new LayoutParams(-1, Ui.dp(getContext(), (keyHeight + 5) * 4)));
        stopRepeat(); keys.removeAllViews();
        boolean chinese = mode.equals("zh");
        layout.setText(t9 ? "9 → 26" : "26 → 9");
        layout.setContentDescription(layout.getText());
        if (mode.equals("number")) {
            row(new String[]{"1","2","3","⌫"}, new String[]{"1","2","3","BACKSPACE"}, null);
            row(new String[]{"4","5","6","-"}, new String[]{"4","5","6","-"}, null);
            row(new String[]{"7","8","9","."}, new String[]{"7","8","9","."}, null);
            row(new String[]{"返回","0","空格",enterLabel}, new String[]{"BACK_MODE","0","SPACE","ENTER"}, null);
        } else if (mode.equals("symbol")) {
            String[] first = symbolPage ? new String[]{"+","-","=","*","\\","⌫"} : ascii ? new String[]{"!","?","/",":",";","⌫"} : new String[]{"！","？","、","：","；","⌫"};
            String[] firstActions = first.clone(); firstActions[5] = "BACKSPACE"; row(first, firstActions, null);
            String[] second = symbolPage ? new String[]{"{","}","<",">","|","~"} : new String[]{"@","#","$","%","&","_"}; row(second, second, null);
            String[] third = symbolPage ? new String[]{"`","^","\"","'","[","]"} : ascii ? new String[]{"(",")","[","]","\"","'"} : new String[]{"（","）","「","」","《","》"}; row(third, third, null);
            row(new String[]{"返回","😊","👍",symbolPage ? "第一页" : "更多符号",enterLabel}, new String[]{"BACK_MODE","😊","👍","SYMBOL_PAGE","ENTER"}, new float[]{1.3f,1,1,2,1.5f});
        } else if (chinese && t9) {
            row(new String[]{"，","abc","def","⌫"}, new String[]{"，","2","3","BACKSPACE"}, null);
            row(new String[]{"。","ghi","jkl","mno"}, new String[]{"。","4","5","6"}, null);
            row(new String[]{"撤销音节","pqrs","tuv","wxyz"}, new String[]{"UNLOCK","7","8","9"}, null);
            row(new String[]{"123","中/En","空格","符",enterLabel}, new String[]{"NUMBER","LANG","SPACE","SYMBOL","ENTER"}, new float[]{1,1.1f,2,0.7f,1.2f});
        } else {
            letters("qwertyuiop", shift && !chinese);
            letters("asdfghjkl", shift && !chinese);
            row(new String[]{chinese ? "分词" : shift ? "⇧" : "↑",shift && !chinese ? "Z":"z",shift && !chinese ? "X":"x",shift && !chinese ? "C":"c",shift && !chinese ? "V":"v",shift && !chinese ? "B":"b",shift && !chinese ? "N":"n",shift && !chinese ? "M":"m","⌫"},
                    new String[]{chinese ? "'":"SHIFT","z","x","c","v","b","n","m","BACKSPACE"}, new float[]{1.4f,1,1,1,1,1,1,1,1.4f});
            row(new String[]{"123","符",chinese ? "中/En":"En/中",chinese ? "，":",","空格",chinese ? "。":".",enterLabel},
                    new String[]{"NUMBER","SYMBOL","LANG",chinese ? "，":",","SPACE",chinese ? "。":".","ENTER"}, new float[]{1.1f,0.8f,1.2f,0.7f,2.4f,0.7f,1.4f});
        }
    }
    void state(String label, boolean privateMode, List<Candidate> candidates, long revision, boolean busy,
               boolean composing, boolean canUndo, List<String> syllables, String prefix) {
        privateDisplay = privateMode;
        literal.setVisibility(composing ? VISIBLE : GONE);
        status.setText(label); privacy.setText(privateMode ? "隐身 ✓" : "隐身"); privacy.setTextColor(privateMode ? accent : ink);
        privacy.setContentDescription(privacy.getText()); clear.setVisibility(composing ? VISIBLE : GONE); undo.setVisibility(canUndo ? VISIBLE : GONE);
        String optionKey = prefix + syllables.toString();
        syllableScroll.setVisibility(!syllables.isEmpty() || !prefix.isEmpty() ? VISIBLE : GONE);
        if (!optionKey.equals(syllableKey)) {
            syllableKey = optionKey; syllableRow.removeAllViews();
            if (!prefix.isEmpty()) syllableRow.addView(small(prefix + " ↶", "UNLOCK"), new LayoutParams(-2, -1));
            for (String syllable : syllables) {
                Button b = small(syllable, "SYLLABLE:" + syllable); b.setContentDescription("拼音 " + syllable);
                b.setPadding(Ui.dp(getContext(), 12), 0, Ui.dp(getContext(), 12), 0); syllableRow.addView(b, new LayoutParams(-2, -1));
            }
        }
        if (busy) {
            for (int i = 0; i < candidateRow.getChildCount(); i++) candidateRow.getChildAt(i).setEnabled(false);
            candidateRow.setAlpha(0.45f); expand.setEnabled(false); expanded = false; updateExpanded(); return;
        }
        candidateRow.setAlpha(1f); expand.setEnabled(!candidates.isEmpty());
        if (shown == candidates && shownRevision == revision) return;
        shown = candidates; shownRevision = revision;
        candidateRow.removeAllViews(); candidateScroll.scrollTo(0, 0); candidateGrid.removeAllViews();
        if (candidates.isEmpty()) {
            expanded = false;
            TextView hint = Ui.text(getContext(), "离线输入  ·  自在表达", 15, accent, false);
            hint.setPadding(Ui.dp(getContext(), 12), 0, Ui.dp(getContext(), 12), 0); candidateRow.addView(hint);
        }
        for (int i = 0; i < Math.min(12, candidates.size()); i++) candidateRow.addView(candidate(candidates.get(i), revision, false), new LayoutParams(-2, -1));
        updateExpanded();
    }
    private TextView candidate(Candidate c, long revision, boolean detailed) {
        String note = c.personal ? "个人记忆" : c.prediction ? "联想" : !c.correction.isEmpty() ? "纠错候选" : c.hotword ? "热词" : "候选";
        String label = c.text + (c.personal ? " ·" : !c.correction.isEmpty() ? " ˇ" : c.hotword ? " ·热" : "");
        if (detailed && !c.pinyin.isEmpty()) label += "\n" + c.pinyin;
        TextView item = Ui.text(getContext(), label, detailed ? 17 : 20, c.personal ? accent : ink, false);
        item.setMaxLines(detailed ? 3 : 1); item.setEllipsize(android.text.TextUtils.TruncateAt.END);
        item.setPadding(Ui.dp(getContext(), detailed ? 8 : 14), 0, Ui.dp(getContext(), detailed ? 8 : 14), 0); item.setGravity(Gravity.CENTER);
        item.setContentDescription(c.text + "，" + note); item.setBackground(Ui.shape(detailed ? keyColor : Color.TRANSPARENT, 8, getContext()));
        item.setOnClickListener(v -> { expanded = false; updateExpanded(); actions.pick(c, revision); });
        if (!c.correction.isEmpty() && c.text.codePointCount(0, c.text.length()) <= 16 && !privateDisplay && prefs.learning())
            item.setOnLongClickListener(v -> { actions.reject(c, revision); return true; });
        else if (c.personal) item.setOnLongClickListener(v -> { actions.key("FORGET:" + c.memoryId); return true; });
        return item;
    }
    private void updateExpanded() {
        keys.setVisibility(expanded ? GONE : VISIBLE); candidatePanel.setVisibility(expanded ? VISIBLE : GONE);
        expand.setText(expanded ? "收起" : "展开"); expand.setContentDescription(expanded ? "收起候选" : "展开候选");
        if (expanded && candidateGrid.getChildCount() == 0) for (int i = 0; i < shown.size(); i += 3) {
            LinearLayout row = new LinearLayout(getContext());
            for (int j = i; j < Math.min(i + 3, shown.size()); j++) {
                LayoutParams params = new LayoutParams(0, Ui.dp(getContext(), 68), 1); params.setMargins(4, 4, 4, 4);
                row.addView(candidate(shown.get(j), shownRevision, true), params);
            }
            candidateGrid.addView(row);
        }
    }
    private void stopRepeat() { if (repeat != null) { handler.removeCallbacks(repeat); repeat = null; } }
    @Override protected void onDetachedFromWindow() { stopRepeat(); super.onDetachedFromWindow(); }
}
