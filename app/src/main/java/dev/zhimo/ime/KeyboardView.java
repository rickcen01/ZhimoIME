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
import dev.zhimo.ime.core.CandidateGridLayout;
import java.util.List;
import java.util.Collections;

/** Native, accessible controls; no WebView, remote content or clipboard listener. */
final class KeyboardView extends LinearLayout {
    interface Actions { void key(String key); void pick(Candidate candidate, long revision); void reject(Candidate candidate, long revision); }
    private final Actions actions;
    private final LinearLayout keys, candidateRow, toolbar, candidateBar, statusBar;
    private final TextView expandedTitle;
    private final Button privateBadge, lockedSyllable;
    private final LinearLayout syllableDock;
    private final ScrollView syllableRail;
    private PopupMenu wordMenu;
    private int navigationBottom, gridWidthPx = -1;
    private final HorizontalScrollView candidateScroll;
    private final TextView status;
    private final Button privacy, layout, expand, clear, literal, undo;
    private final LinearLayout syllableRow, candidateGrid;
    private final ScrollView candidatePanel;
    private final Prefs prefs;
    private final int ink, surface, keyColor, function, accent;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable repeat;
    private String mode = "";
    private boolean lastShift, lastT9, chineseLayout, t9Layout, shownBusy, shownComposing;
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
        FrameLayout top = new FrameLayout(context);
        toolbar = new LinearLayout(context); toolbar.setGravity(Gravity.CENTER_VERTICAL);
        Button brand = small("知墨", "SETTINGS"); toolbar.addView(brand, new LayoutParams(0, Ui.dp(context, 38), 1));
        layout = small("26 / 9", "LAYOUT"); toolbar.addView(layout, new LayoutParams(0, Ui.dp(context, 38), 1));
        privacy = small("隐身", "PRIVATE"); toolbar.addView(privacy, new LayoutParams(0, Ui.dp(context, 38), 1));
        Button tools = small("工具", "TOOLS");
        toolbar.addView(tools, new LayoutParams(0, Ui.dp(context, 44), 1));
        toolbar.addView(small("⌄", "HIDE"), new LayoutParams(Ui.dp(context, 40), Ui.dp(context, 38)));
        top.addView(toolbar, new FrameLayout.LayoutParams(-1, -1));
        status = Ui.text(context, "正在准备离线词库…", 12, accent, false);
        status.setSingleLine(true); status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        status.setPadding(Ui.dp(context, 8), 0, Ui.dp(context, 8), 0);
        status.setGravity(Gravity.CENTER_VERTICAL);
        statusBar = new LinearLayout(context); statusBar.addView(status, new LayoutParams(0, Ui.dp(context, 32), 1));
        literal = small("原样", "LITERAL"); literal.setContentDescription("原样上屏"); statusBar.addView(literal, new LayoutParams(Ui.dp(context, 48), Ui.dp(context, 32)));
        clear = small("清空", "CLEAR"); clear.setContentDescription("清空拼音"); statusBar.addView(clear, new LayoutParams(Ui.dp(context, 48), Ui.dp(context, 32)));
        undo = small("撤销选词", "UNDO"); statusBar.addView(undo, new LayoutParams(Ui.dp(context, 78), Ui.dp(context, 32)));
        clear.setVisibility(GONE); literal.setVisibility(GONE); undo.setVisibility(GONE);
        syllableDock = Ui.column(context);
        lockedSyllable = small("", "UNLOCK");
        lockedSyllable.setTextSize(11); lockedSyllable.setTextColor(accent);
        lockedSyllable.setEllipsize(android.text.TextUtils.TruncateAt.END);
        lockedSyllable.setContentDescription("撤销音节");
        syllableDock.addView(lockedSyllable, new LayoutParams(-1, Ui.dp(context, 42)));
        lockedSyllable.setVisibility(GONE);
        syllableRail = new ScrollView(context); syllableRail.setFillViewport(true);
        syllableRow = Ui.column(context); syllableRail.addView(syllableRow);
        syllableDock.addView(syllableRail, new LayoutParams(-1, 0, 1));
        candidateScroll = new HorizontalScrollView(context); candidateScroll.setHorizontalScrollBarEnabled(false);
        candidateRow = new LinearLayout(context); candidateRow.setGravity(Gravity.CENTER_VERTICAL);
        candidateScroll.addView(candidateRow);
        candidateBar = new LinearLayout(context);
        Button activeTools = small("⋯", "TOOLS");
        activeTools.setContentDescription("键盘工具");
        candidateBar.addView(activeTools, new LayoutParams(Ui.dp(context, 38), -1));
        candidateBar.addView(candidateScroll, new LayoutParams(0, -1, 1));
        expandedTitle = Ui.text(context, "更多候选", 15, ink, true);
        expandedTitle.setGravity(Gravity.CENTER_VERTICAL);
        expandedTitle.setPadding(Ui.dp(context, 8), 0, 0, 0);
        candidateBar.addView(expandedTitle, new LayoutParams(0, -1, 1));
        expandedTitle.setVisibility(GONE);
        privateBadge = small("隐身 ✓", "PRIVATE");
        privateBadge.setTextColor(accent);
        candidateBar.addView(privateBadge, new LayoutParams(Ui.dp(context, 54), -1));
        privateBadge.setVisibility(GONE);
        expand = small("⌄", "EXPAND"); expand.setContentDescription("展开候选");
        candidateBar.addView(expand, new LayoutParams(Ui.dp(context, 46), -1));
        candidateBar.setVisibility(GONE);
        top.addView(candidateBar, new FrameLayout.LayoutParams(-1, -1));
        addView(statusBar); statusBar.setVisibility(GONE);
        addView(top, new LayoutParams(-1, Ui.dp(context, 46)));
        keys = Ui.column(context); addView(keys, new LayoutParams(-1, -2));
        candidatePanel = new ScrollView(context); candidateGrid = Ui.column(context); candidatePanel.addView(candidateGrid);
        addView(candidatePanel, new LayoutParams(-1, Ui.dp(context, 224))); candidatePanel.setVisibility(GONE);
        setOnApplyWindowInsetsListener((view, insets) -> {
            int bottom = android.os.Build.VERSION.SDK_INT >= 30
                    ? insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom
                    : insets.getSystemWindowInsetBottom();
            navigationBottom = bottom; applyKeyboardPadding();
            return insets;
        });
        applyKeyboardPadding();
    }
    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        if (w != oldW) applyKeyboardPadding();
    }
    private void applyKeyboardPadding() {
        int width = getWidth() > 0 ? getWidth() : getResources().getDisplayMetrics().widthPixels;
        int inset = Math.max(0, Math.min(Ui.dp(getContext(), 76),
                Math.min(width / 6, width - Ui.dp(getContext(), 280))));
        String hand = prefs.hand();
        int pad = Ui.dp(getContext(), 4);
        setPadding(pad + ("right".equals(hand) ? inset : 0), Ui.dp(getContext(), 3),
                pad + ("left".equals(hand) ? inset : 0), Ui.dp(getContext(), 6) + navigationBottom);
        if (expanded) updateExpanded();
    }
    private int keyboardWidthPx() {
        int width = getWidth() > 0 ? getWidth() : getResources().getDisplayMetrics().widthPixels;
        return Math.max(1, width - getPaddingLeft() - getPaddingRight());
    }
    private void showTools(View anchor) {
        PopupMenu menu = new PopupMenu(getContext(), anchor);
        String changeLayout = lastT9 ? "9 → 26" : "26 → 9";
        menu.getMenu().add(changeLayout);
        if (!privateDisplay) menu.getMenu().add("隐身");
        for (String name : new String[]{"双手键盘", "左手键盘", "右手键盘"}) menu.getMenu().add(name);
        if (!privateDisplay) menu.getMenu().add("记忆库");
        menu.getMenu().add("设置");
        menu.setOnMenuItemClickListener(item -> {
            switch (item.getTitle().toString()) {
                case "左手键盘": prefs.hand("left"); break;
                case "右手键盘": prefs.hand("right"); break;
                case "双手键盘": prefs.hand("full"); break;
                case "9 → 26": case "26 → 9": actions.key("LAYOUT"); return true;
                case "隐身": actions.key("PRIVATE"); return true;
                case "记忆库": actions.key("MEMORY"); return true;
                default: actions.key("SETTINGS"); return true;
            }
            applyKeyboardPadding(); return true;
        });
        menu.show();
    }
    private Button small(String label, String key) {
        Button b = button(label, key, false); b.setTextSize(13); b.setBackgroundColor(Color.TRANSPARENT);
        return b;
    }
    private Button button(String label, String action, boolean special) {
        Context c = getContext(); Button b = new Button(c); b.setText(label); b.setTextSize(18);
        b.setAllCaps(false); b.setSingleLine(true); b.setStateListAnimator(null); b.setTextColor(ink); b.setMinWidth(0); b.setMinimumWidth(0);
        b.setMinHeight(0); b.setMinimumHeight(0); b.setPadding(0, 0, 0, 0);
        GradientDrawable normal = Ui.shape(special ? function : keyColor, 6, c);
        android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, Ui.shape(
                Ui.dark(c) ? 0xff526c60 : 0xffb6d2c2, 6, c));
        states.addState(new int[]{}, normal); b.setBackground(states);
        b.setContentDescription(action.equals("BACKSPACE") ? "删除" : action.equals("SPACE") ? "空格或选择首候选" : action.equals("HIDE") ? "收起键盘" : label);
        b.setOnClickListener(v -> {
            if (prefs.haptic()) v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            if (action.equals("EXPAND")) { expanded = !expanded; updateExpanded(); }
            else if (action.equals("TOOLS")) showTools(v);
            else if (action.equals("SYMBOL_PAGE")) { symbolPage = !symbolPage; mode = ""; renderLayout("symbol", lastT9, lastShift, lastEnter, lastAscii); }
            else actions.key(action);
        });
        int number = "qwertyuiop".indexOf(action);
        if (action.length() == 1 && number >= 0) b.setOnLongClickListener(v -> {
            if (prefs.haptic()) v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            actions.key(Integer.toString((number + 1) % 10)); return true;
        });
        if (action.equals("，") || action.equals(",")) {
            String period = action.equals("，") ? "。" : ".";
            b.setContentDescription(label + "，长按输入" + period);
            b.setOnLongClickListener(v -> { actions.key(period); return true; });
        }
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
            boolean spacer = actions[i].isEmpty();
            boolean special = actions[i].length() > 1;
            View b = spacer ? new Space(getContext()) : button(labels[i], actions[i], special);
            LayoutParams params = new LayoutParams(0, Ui.dp(getContext(), keyHeight), weights == null ? 1 : weights[i]);
            params.setMargins(Ui.dp(getContext(), 2), Ui.dp(getContext(), 3), Ui.dp(getContext(), 2), Ui.dp(getContext(), 2));
            row.addView(b, params);
        }
        keys.addView(row, new LayoutParams(-1, -2));
    }
    private void letters(String letters, boolean shift, boolean inset) {
        int offset = inset ? 1 : 0;
        String[] labels = new String[letters.length() + offset * 2], actions = labels.clone();
        float[] weights = new float[labels.length];
        java.util.Arrays.fill(weights, 1);
        if (inset) {
            actions[0] = actions[actions.length - 1] = "";
            weights[0] = weights[weights.length - 1] = .5f;
        }
        for (int i = 0; i < letters.length(); i++) {
            String key = String.valueOf(letters.charAt(i));
            actions[i + offset] = key; labels[i + offset] = shift ? key.toUpperCase(java.util.Locale.ROOT) : key;
        }
        row(labels, actions, weights);
    }
    private void t9Keys() {
        syllableKey = null;
        LinearLayout block = new LinearLayout(getContext());
        block.addView(syllableDock, new LayoutParams(Ui.dp(getContext(), 49), Ui.dp(getContext(), (keyHeight + 5) * 3)));
        LinearLayout main = Ui.column(getContext());
        block.addView(main, new LayoutParams(0, -2, 1));
        LinearLayout side = Ui.column(getContext());
        block.addView(side, new LayoutParams(Ui.dp(getContext(), 48), -2));
        String[][] labels = {{"符", "abc", "def"}, {"ghi", "jkl", "mno"}, {"pqrs", "tuv", "wxyz"}};
        String[][] commands = {{"SYMBOL","2","3"}, {"4","5","6"}, {"7","8","9"}};
        String[] right = {"⌫", "，", "。"}, rightActions = {"BACKSPACE", "，", "。"};
        for (int i = 0; i < 3; i++) {
            LinearLayout line = new LinearLayout(getContext());
            for (int j = 0; j < 3; j++) gridKey(line, labels[i][j], commands[i][j], j == 0 && i == 0, true);
            main.addView(line);
            gridKey(side, right[i], rightActions[i], true, false);
        }
        keys.addView(block);
    }
    private void gridKey(LinearLayout parent, String label, String action, boolean special, boolean weighted) {
        Button b = button(label, action, special);
        if (weighted && action.matches("[2-9]")) b.setAllCaps(true);
        LayoutParams params = new LayoutParams(weighted ? 0 : -1, Ui.dp(getContext(), keyHeight), weighted ? 1 : 0);
        params.setMargins(Ui.dp(getContext(), 2), Ui.dp(getContext(), 3), Ui.dp(getContext(), 2), Ui.dp(getContext(), 2));
        parent.addView(b, params);
    }
    private void renderSyllables(List<String> syllables, String prefix) {
        if (!t9Layout) return;
        String model = prefix + syllables;
        if (model.equals(syllableKey)) return;
        syllableKey = model; syllableRow.removeAllViews(); syllableRail.scrollTo(0, 0);
        int height = Ui.dp(getContext(), Math.max(42, (keyHeight + 5) * 3 / 4));
        lockedSyllable.setVisibility(prefix.isEmpty() ? GONE : VISIBLE);
        if (!prefix.isEmpty()) {
            String[] locked = prefix.split("'");
            lockedSyllable.setText(locked[locked.length - 1] + "' ↶");
        }
        for (String syllable : syllables) {
            Button b = small(syllable, "SYLLABLE:" + syllable); b.setContentDescription("拼音 " + syllable);
            syllableRow.addView(b, new LayoutParams(-1, height));
        }
        if (prefix.isEmpty() && syllables.isEmpty()) {
            for (String symbol : new String[]{"？", "！", "、", "："}) {
                syllableRow.addView(small(symbol, symbol), new LayoutParams(-1, height));
            }
        }
    }
    void renderLayout(String mode, boolean t9, boolean shift, String enterLabel, boolean ascii) {
        boolean landscape = getResources().getConfiguration().orientation == 2;
        int height = landscape ? Math.round(prefs.height() * 0.72f) : prefs.height();
        if (this.mode.equals(mode + enterLabel) && lastT9 == t9 && lastShift == shift && lastAscii == ascii && keyHeight == height) return;
        this.mode = mode + enterLabel; lastT9 = t9; lastShift = shift;
        lastAscii = ascii; lastEnter = enterLabel; keyHeight = height;
        candidatePanel.setLayoutParams(new LayoutParams(-1, Ui.dp(getContext(), (keyHeight + 5) * 4)));
        stopRepeat(); keys.removeAllViews();
        if (syllableDock.getParent() instanceof LinearLayout) ((LinearLayout) syllableDock.getParent()).removeView(syllableDock);
        boolean chinese = mode.equals("zh");
        chineseLayout = chinese; t9Layout = chinese && t9;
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
            t9Keys();
            row(new String[]{"123","中/En","空格",enterLabel}, new String[]{"NUMBER","LANG","SPACE","ENTER"},
                    new float[]{1.1f,1.4f,3.4f,2.5f});
        } else {
            letters("qwertyuiop", shift && !chinese, false);
            letters("asdfghjkl", shift && !chinese, true);
            row(new String[]{chinese ? "分词" : shift ? "⇧" : "↑",shift && !chinese ? "Z":"z",shift && !chinese ? "X":"x",shift && !chinese ? "C":"c",shift && !chinese ? "V":"v",shift && !chinese ? "B":"b",shift && !chinese ? "N":"n",shift && !chinese ? "M":"m","⌫"},
                    new String[]{chinese ? "'":"SHIFT","z","x","c","v","b","n","m","BACKSPACE"}, new float[]{1.5f,1,1,1,1,1,1,1,1.5f});
            row(new String[]{"123","符",chinese ? "中/En":"En/中","空格",chinese ? "，":",",enterLabel},
                    new String[]{"NUMBER","SYMBOL","LANG","SPACE",chinese ? "，":",","ENTER"},
                    new float[]{1.1f,.8f,1.4f,3.4f,1.1f,2.2f});
        }
    }
    void state(String label, boolean privateMode, List<Candidate> candidates, long revision, boolean busy,
               boolean composing, boolean canUndo, List<String> syllables, String prefix) {
        privateDisplay = privateMode;
        status.setText(label);
        privacy.setText(privateMode ? "隐身 ✓" : "隐身");
        privacy.setTextColor(privateMode ? accent : ink); privacy.setContentDescription(privacy.getText());
        privateBadge.setVisibility(privateMode ? VISIBLE : GONE);
        literal.setVisibility(composing ? VISIBLE : GONE);
        clear.setVisibility(composing ? VISIBLE : GONE);
        undo.setVisibility(canUndo ? VISIBLE : GONE);
        // Reserve the same height from the idle Chinese layout through composing
        // and undo, so the editor viewport doesn't jump at the first/last key.
        statusBar.setVisibility(chineseLayout || composing || canUndo ? VISIBLE : GONE);
        renderSyllables(syllables, prefix);
        boolean hasChoices = composing || !candidates.isEmpty();
        toolbar.setVisibility(hasChoices ? GONE : VISIBLE);
        candidateBar.setVisibility(hasChoices ? VISIBLE : GONE);
        if (wordMenu != null && (busy || shownRevision != revision || privateMode)) {
            wordMenu.dismiss(); wordMenu = null;
        }
        expand.setEnabled(!busy && !candidates.isEmpty());
        if (busy || candidates.isEmpty()) expanded = false;
        if (shown != candidates || shownRevision != revision || shownBusy != busy || shownComposing != composing) {
            shown = candidates; shownRevision = revision; shownBusy = busy; shownComposing = composing;
            candidateRow.removeAllViews(); candidateScroll.scrollTo(0, 0);
            candidateGrid.removeAllViews(); candidatePanel.scrollTo(0, 0);
            if (candidates.isEmpty() && composing) {
                TextView hint = Ui.text(getContext(), busy ? "正在找词…" : "没有候选", 14, accent, false);
                hint.setGravity(Gravity.CENTER_VERTICAL);
                hint.setPadding(Ui.dp(getContext(), 8), 0, 0, 0); candidateRow.addView(hint, new LayoutParams(-2, -1));
            }
            for (int i = 0; i < Math.min(12, candidates.size()); i++) {
                candidateRow.addView(candidate(candidates.get(i), revision, false, i == 0), new LayoutParams(-2, -1));
            }
        }
        updateExpanded();
    }
    private TextView candidate(Candidate c, long revision, boolean detailed, boolean first) {
        String note = c.personal ? "个人记忆" : c.prediction ? "联想" : !c.correction.isEmpty() ? "纠错候选" : c.hotword ? "热词" : "候选";
        String label = c.text + (c.personal ? " ·" : !c.correction.isEmpty() ? " ˇ" : c.hotword ? " ·热" : "");
        if (detailed && !c.pinyin.isEmpty()) label += "\n" + c.pinyin;
        TextView item = Ui.text(getContext(), label, detailed ? 15 : 19, (first || c.personal) ? accent : ink, first);
        item.setMaxLines(detailed ? 2 : 1); item.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (!detailed) item.setMaxWidth(Math.min(Ui.dp(getContext(), 220), keyboardWidthPx() / 2));
        item.setPadding(Ui.dp(getContext(), detailed ? 5 : 12), 0, Ui.dp(getContext(), detailed ? 5 : 12), 0);
        item.setGravity(Gravity.CENTER);
        item.setContentDescription(c.text + "，" + note);
        android.graphics.drawable.StateListDrawable choices = new android.graphics.drawable.StateListDrawable();
        choices.addState(new int[]{android.R.attr.state_pressed}, Ui.shape(function, 6, getContext()));
        choices.addState(new int[]{}, Ui.shape(detailed || first ? keyColor : Color.TRANSPARENT, 6, getContext()));
        item.setBackground(choices);
        item.setOnClickListener(v -> {
            if (revision != shownRevision || !shown.contains(c)) return;
            expanded = false; updateExpanded(); actions.pick(c, revision);
        });
        boolean correction = !c.correction.isEmpty() && c.text.codePointCount(0, c.text.length()) <= 16;
        if (!privateDisplay && prefs.learning() && (correction || c.personal)) item.setOnLongClickListener(v -> {
            if (privateDisplay || revision != shownRevision || !shown.contains(c)) return false;
            if (wordMenu != null) wordMenu.dismiss();
            PopupMenu menu = new PopupMenu(getContext(), v);
            wordMenu = menu;
            if (correction) menu.getMenu().add(0, 1, 0, "隐藏这条纠错");
            if (c.personal) menu.getMenu().add(0, 2, 0, "删除个人记忆");
            menu.setOnMenuItemClickListener(entry -> {
                if (privateDisplay || revision != shownRevision || !shown.contains(c)) return true;
                if (entry.getItemId() == 1) actions.reject(c, revision);
                else actions.key("FORGET:" + c.memoryId);
                return true;
            });
            menu.setOnDismissListener(popup -> { if (wordMenu == popup) wordMenu = null; });
            menu.show(); return true;
        });
        return item;
    }
    private void updateExpanded() {
        keys.setVisibility(expanded ? GONE : VISIBLE);
        candidatePanel.setVisibility(expanded ? VISIBLE : GONE);
        candidateScroll.setVisibility(expanded ? GONE : VISIBLE);
        expandedTitle.setVisibility(expanded ? VISIBLE : GONE);
        expand.setText(expanded ? "⌃" : "⌄"); expand.setContentDescription(expanded ? "收起候选" : "展开候选");
        if (!expanded) return;
        int width = keyboardWidthPx();
        if (gridWidthPx != width) {
            gridWidthPx = width; candidateGrid.removeAllViews(); candidatePanel.scrollTo(0, 0);
        }
        if (candidateGrid.getChildCount() > 0) return;
        int columns = CandidateGridLayout.columns(Math.round(width / getResources().getDisplayMetrics().density));
        LinearLayout row = new LinearLayout(getContext());
        int used = 0;
        for (int i = 0; i < shown.size(); i++) {
            Candidate c = shown.get(i);
            TextView view = candidate(c, shownRevision, true, i == 0);
            // Measure the visible word (not its secondary phonetic annotation).
            String firstLine = view.getText().toString().split("\n", 2)[0];
            float desired = view.getPaint().measureText(firstLine) + Ui.dp(getContext(), 18);
            int span = CandidateGridLayout.span(width, columns, desired);
            if (used + span > columns) {
                if (used < columns) addCandidateCell(row, new Space(getContext()), columns - used);
                candidateGrid.addView(row); row = new LinearLayout(getContext()); used = 0;
            }
            addCandidateCell(row, view, span);
            used += span;
        }
        if (used > 0) {
            if (used < columns) addCandidateCell(row, new Space(getContext()), columns - used);
            candidateGrid.addView(row);
        }
    }
    private void addCandidateCell(LinearLayout row, View view, int span) {
        LayoutParams params = new LayoutParams(0, Ui.dp(getContext(), 46), span);
        int gap = Ui.dp(getContext(), 1);
        params.setMargins(gap, gap, gap, gap);
        row.addView(view, params);
    }
    private void stopRepeat() { if (repeat != null) { handler.removeCallbacks(repeat); repeat = null; } }
    @Override protected void onDetachedFromWindow() {
        stopRepeat(); if (wordMenu != null) wordMenu.dismiss(); super.onDetachedFromWindow();
    }
}
