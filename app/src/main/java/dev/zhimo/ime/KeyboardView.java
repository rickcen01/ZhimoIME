package dev.zhimo.ime;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.InsetDrawable;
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
    interface Actions {
        void key(String key); void pick(Candidate candidate, long revision); void reject(Candidate candidate, long revision);
        void clipboardClosed();
    }
    private final Actions actions;
    private final LinearLayout keys, candidateRow, toolbar, candidateBar, statusBar, utilityPanel;
    private String panel = "";
    private PrivateClipboardPanel clipboard;
    private boolean lastNumbers, lastCaps, numericField, sensitiveField;
    private int emojiPage;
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
    private final KeyboardProfile profile;
    private final String font;
    private final Typeface keyFace;
    private final int letterSize, choiceSize, ink, surface, keyColor, function, accent, enterColor;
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
        profile = prefs.profile(); font = prefs.font(); letterSize = prefs.keySize(); choiceSize = prefs.candidateSize();
        keyFace = Typeface.create(font.equals("medium") ? "sans-serif-medium" : font.equals("light") ? "sans-serif-light" : "sans-serif", Typeface.NORMAL);
        boolean dark = Ui.dark(context);
        ink = dark ? 0xffeff2f1 : 0xff202b30;
        surface = dark ? mix(0xff15191c, profile.accent, .14f) : profile.surface;
        keyColor = dark ? mix(0xff30343a, profile.accent, .13f) : Color.WHITE;
        function = dark ? mix(0xff3a4249, profile.accent, .28f) : profile.function;
        enterColor = Color.luminance(profile.accent) > .17 ? mix(profile.accent, Color.BLACK, .18f) : profile.accent;
        accent = dark ? mix(profile.accent, Color.WHITE, .62f) : enterColor;
        boolean landscape = context.getResources().getConfiguration().orientation == 2;
        keyHeight = landscape ? 38 : 51;
        setPadding(Ui.dp(context, 4), Ui.dp(context, 3), Ui.dp(context, 4), Ui.dp(context, 6));
        setBackgroundColor(surface);
        FrameLayout top = new FrameLayout(context);
        toolbar = new LinearLayout(context); toolbar.setGravity(Gravity.CENTER_VERTICAL);
        Button tools = small("工具", "TOOLS"), emoji = small("表情", "EMOJI"), edit = small("编辑", "EDIT");
        layout = small("26 / 9", "LAYOUT"); privacy = small("隐身", "PRIVATE");
        Button[] shortcuts;
        switch (profile) {
            case IFLYTEK: shortcuts = new Button[]{tools, layout, emoji, edit, privacy}; break;
            case SOGOU: shortcuts = new Button[]{tools, emoji, layout, privacy, edit}; break;
            case WETYPE: shortcuts = new Button[]{tools, edit, layout, emoji, privacy}; break;
            case GBOARD: shortcuts = new Button[]{tools, emoji, edit, privacy, layout}; break;
            case SWIFTKEY: shortcuts = new Button[]{tools, edit, emoji, layout, privacy}; break;
            default: shortcuts = new Button[]{tools, emoji, edit, layout, privacy};
        }
        for (Button shortcut : shortcuts) toolbar.addView(shortcut, new LayoutParams(0, -1, 1));
        toolbar.addView(small("⌄", "HIDE"), new LayoutParams(Ui.dp(context, 40), Ui.dp(context, 38)));
        top.addView(toolbar, new FrameLayout.LayoutParams(-1, -1));
        status = Ui.text(context, "正在准备离线词库…", 12, accent, false);
        status.setSingleLine(true); status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        status.setPadding(Ui.dp(context, 8), 0, Ui.dp(context, 8), 0);
        status.setGravity(Gravity.CENTER_VERTICAL);
        statusBar = new LinearLayout(context); statusBar.addView(status, new LayoutParams(0, Ui.dp(context, 28), 1));
        literal = small("原样", "LITERAL"); literal.setContentDescription("原样上屏"); statusBar.addView(literal, new LayoutParams(Ui.dp(context, 48), Ui.dp(context, 28)));
        clear = small("清空", "CLEAR"); clear.setContentDescription("清空拼音"); statusBar.addView(clear, new LayoutParams(Ui.dp(context, 48), Ui.dp(context, 28)));
        undo = small("撤销选词", "UNDO"); statusBar.addView(undo, new LayoutParams(Ui.dp(context, 78), Ui.dp(context, 28)));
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
        candidateBar.addView(expand, new LayoutParams(Ui.dp(context, 48), -1));
        candidateBar.setVisibility(GONE);
        top.addView(candidateBar, new FrameLayout.LayoutParams(-1, -1));
        statusBar.setBaselineAligned(false);
        addView(statusBar, new LayoutParams(-1, Ui.dp(context, 28)));
        addView(top, new LayoutParams(-1, Ui.dp(context, 48)));
        keys = Ui.column(context); addView(keys, new LayoutParams(-1, -2));
        candidatePanel = new ScrollView(context); candidateGrid = Ui.column(context); candidatePanel.addView(candidateGrid);
        addView(candidatePanel, new LayoutParams(-1, Ui.dp(context, 224))); candidatePanel.setVisibility(GONE);
        utilityPanel = Ui.column(context);
        addView(utilityPanel, new LayoutParams(-1, Ui.dp(context, 224))); utilityPanel.setVisibility(GONE);
        setOnApplyWindowInsetsListener((view, insets) -> {
            int bottom = android.os.Build.VERSION.SDK_INT >= 30
                    ? insets.getInsetsIgnoringVisibility(android.view.WindowInsets.Type.navigationBars()).bottom
                    : insets.getSystemWindowInsetBottom();
            if (navigationBottom != bottom) {
                navigationBottom = bottom; applyKeyboardPadding();
                // The first IME layout can precede the navigation-bar surface. Give the
                // window a fresh measure if the inset arrived during that traversal.
                post(this::requestLayout);
            }
            return insets;
        });
        applyKeyboardPadding();
    }
    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        if (w != oldW) applyKeyboardPadding();
    }
    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); post(this::requestApplyInsets); }
    private void applyKeyboardPadding() {
        int width = getWidth() > 0 ? getWidth() : getResources().getDisplayMetrics().widthPixels;
        int inset = Math.max(0, Math.min(Ui.dp(getContext(), 76),
                Math.min(width / 6, width - Ui.dp(getContext(), 280))));
        String hand = prefs.hand();
        int pad = Ui.dp(getContext(), 4);
        setPadding(pad + ("right".equals(hand) ? inset : 0), Ui.dp(getContext(), 3),
                pad + ("left".equals(hand) ? inset : 0), Ui.dp(getContext(), prefs.bottomSpace()) + navigationBottom);
        if (expanded) updateExpanded();
    }
    private int keyboardWidthPx() {
        int width = getWidth() > 0 ? getWidth() : getResources().getDisplayMetrics().widthPixels;
        return Math.max(1, width - getPaddingLeft() - getPaddingRight());
    }
    boolean matchesStyle(Prefs current) {
        return profile == current.profile() && letterSize == current.keySize()
                && choiceSize == current.candidateSize() && font.equals(current.font());
    }
    int surfaceColor() { return surface; }
    private static int mix(int a, int b, float amount) {
        return Color.rgb(Math.round(Color.red(a) * (1 - amount) + Color.red(b) * amount),
                Math.round(Color.green(a) * (1 - amount) + Color.green(b) * amount),
                Math.round(Color.blue(a) * (1 - amount) + Color.blue(b) * amount));
    }
    private Button small(String label, String key) {
        Button b = button(label, key, false); b.setTextSize(13); b.setBackgroundColor(Color.TRANSPARENT);
        return b;
    }
    private Button button(String label, String action, boolean special) {
        Context c = getContext(); KeyButton b = new KeyButton(c); b.setText(label); b.setTextSize(18);
        b.setAllCaps(false); b.setSingleLine(true); b.setIncludeFontPadding(false); b.setTypeface(keyFace);
        b.setStateListAnimator(null); b.setTextColor(ink); b.setMinWidth(0); b.setMinimumWidth(0);
        b.setMinHeight(0); b.setMinimumHeight(0); b.setPadding(0, 0, 0, 0);
        GradientDrawable normal = Ui.shape(special ? function : keyColor, profile.radius, c);
        android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, Ui.shape(
                mix(function, accent, .35f), profile.radius, c));
        states.addState(new int[]{}, normal); b.setBackground(states);
        b.setContentDescription(action.equals("BACKSPACE") ? "删除" : action.equals("SPACE") ? "空格或选择首候选" : action.equals("HIDE") ? "收起键盘" : label);
        b.setOnClickListener(v -> {
            if (prefs.haptic()) v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            if (action.equals("EXPAND")) { expanded = !expanded; updateExpanded(); }
            else if (action.equals("TOOLS")) showPanel("tools");
            else if (action.equals("PROFILES")) showPanel("profiles");
            else if (action.equals("OPEN_SYMBOLS")) { closePanel(); actions.key("SYMBOL"); }
            else if (action.startsWith("PROFILE:")) { closePanel(); prefs.applyProfile(KeyboardProfile.from(action.substring(8))); }
            else if (action.equals("EDIT")) showPanel("edit");
            else if (action.equals("EMOJI")) showPanel("emoji");
            else if (action.equals("PANEL_BACK")) closePanel();
            else if (action.equals("RESIZE")) showPanel("resize");
            else if (action.startsWith("HAND:")) { prefs.hand(action.substring(5)); closePanel(); applyKeyboardPadding(); }
            else if (action.startsWith("EMOJI_PAGE:")) { emojiPage = Integer.parseInt(action.substring(11)); showPanel("emoji"); }
            else if (action.equals("SYMBOL_PAGE")) { symbolPage = !symbolPage; mode = ""; renderLayout("symbol", lastT9, lastShift, lastEnter, lastAscii, lastCaps, numericField); }
            else {
                if (action.equals("LAYOUT") || action.equals("PRIVATE") || action.equals("HOME")
                        || action.equals("SETTINGS") || action.equals("MEMORY")) closePanel();
                actions.key(action);
            }
        });
        if (action.equals("NUMBER") && profile != KeyboardProfile.ZHIMO) {
            b.setOnLongClickListener(v -> { actions.key("SYMBOL"); return true; });
        }
        int number = "qwertyuiop".indexOf(action);
        if (action.length() == 1 && number >= 0) { b.hint = Integer.toString((number + 1) % 10); b.setOnLongClickListener(v -> {
            if (prefs.haptic()) v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            actions.key(Integer.toString((number + 1) % 10)); return true;
        }); }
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
                    if (!shownComposing && Math.abs(dx) >= Ui.dp(c, 22)) moved[0] = true;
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
            if (event.getActionMasked() == MotionEvent.ACTION_MOVE && (event.getX() < -Ui.dp(c, 20)
                    || event.getX() > v.getWidth() + Ui.dp(c, 20) || event.getY() < -Ui.dp(c, 20)
                    || event.getY() > v.getHeight() + Ui.dp(c, 20))) { stopRepeat(); v.setPressed(false); return true; }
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
            LayoutParams params = new LayoutParams(0, Ui.dp(getContext(), keyHeight + 5), weights == null ? 1 : weights[i]);
            if (!spacer) styleKey((Button) b, actions[i]);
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
        String[] right, rightActions;
        switch (profile) {
            case IFLYTEK: right = new String[]{"⌫","分词","。"}; rightActions = new String[]{"BACKSPACE","'","。"}; break;
            case SOGOU: right = new String[]{"⌫","重输","分词"}; rightActions = new String[]{"BACKSPACE","CLEAR","'"}; break;
            case WETYPE: right = new String[]{"⌫","。","分词"}; rightActions = new String[]{"BACKSPACE","。","'"}; break;
            default: right = new String[]{"⌫","，","。"}; rightActions = new String[]{"BACKSPACE","，","。"};
        }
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
        if (weighted && action.matches("[2-9]")) {
            b.setAllCaps(true); ((KeyButton) b).hint = action;
            b.setTextSize(letterSize);
        }
        styleKey(b, action);
        LayoutParams params = new LayoutParams(weighted ? 0 : -1, Ui.dp(getContext(), keyHeight + 5), weighted ? 1 : 0);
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
    void renderLayout(String mode, boolean t9, boolean shift, String enterLabel, boolean ascii, boolean caps, boolean numeric) {
        boolean landscape = getResources().getConfiguration().orientation == 2;
        int height = landscape ? Math.round(prefs.height() * 0.72f) : prefs.height();
        if (this.mode.equals(mode + enterLabel) && lastT9 == t9 && lastShift == shift && lastAscii == ascii && keyHeight == height && lastNumbers == prefs.numberRow() && lastCaps == caps && numericField == numeric) { applyKeyboardPadding(); return; }
        this.mode = mode + enterLabel; lastT9 = t9; lastShift = shift; lastCaps = caps;
        lastNumbers = prefs.numberRow(); numericField = numeric;
        lastAscii = ascii; lastEnter = enterLabel; keyHeight = height;
        int rows = (mode.equals("en") || mode.equals("zh") && !t9) && lastNumbers ? 5 : 4;
        candidatePanel.setLayoutParams(new LayoutParams(-1, Ui.dp(getContext(), (keyHeight + 5) * rows)));
        utilityPanel.setLayoutParams(new LayoutParams(-1, Ui.dp(getContext(), (keyHeight + 5) * rows)));
        stopRepeat(); keys.removeAllViews();
        if (syllableDock.getParent() instanceof LinearLayout) ((LinearLayout) syllableDock.getParent()).removeView(syllableDock);
        boolean chinese = mode.equals("zh");
        chineseLayout = chinese; t9Layout = chinese && t9;
        layout.setText(t9 ? "九宫格" : "全键盘");
        layout.setContentDescription(t9 ? "9 → 26" : "26 → 9");
        if (mode.equals("number")) {
            row(new String[]{"1","2","3","⌫"}, new String[]{"1","2","3","BACKSPACE"}, null);
            row(new String[]{"4","5","6","-"}, new String[]{"4","5","6","-"}, null);
            row(new String[]{"7","8","9","."}, new String[]{"7","8","9","."}, null);
            if (!numeric && profile != KeyboardProfile.ZHIMO)
                row(new String[]{"返回","符","0","空格",enterLabel}, new String[]{"BACK_MODE","SYMBOL","0","SPACE","ENTER"}, new float[]{1,1,1,1.7f,1.3f});
            else row(new String[]{"返回","0","空格",enterLabel}, new String[]{"BACK_MODE","0","SPACE","ENTER"}, null);
        } else if (mode.equals("symbol")) {
            String[] first = symbolPage ? new String[]{"+","-","=","*","\\","⌫"} : ascii ? new String[]{"!","?","/",":",";","⌫"} : new String[]{"！","？","、","：","；","⌫"};
            String[] firstActions = first.clone(); firstActions[5] = "BACKSPACE"; row(first, firstActions, null);
            String[] second = symbolPage ? new String[]{"{","}","<",">","|","~"} : new String[]{"@","#","$","%","&","_"}; row(second, second, null);
            String[] third = symbolPage ? new String[]{"`","^","\"","'","[","]"} : ascii ? new String[]{"(",")","[","]","\"","'"} : new String[]{"（","）","「","」","《","》"}; row(third, third, null);
            row(new String[]{"返回","😊","👍",symbolPage ? "第一页" : "更多符号",enterLabel}, new String[]{"BACK_MODE","😊","👍","SYMBOL_PAGE","ENTER"}, new float[]{1.3f,1,1,2,1.5f});
        } else if (chinese && t9) {
            t9Keys();
            bottomRow(true, true, enterLabel);
        } else {
            if (lastNumbers) row(new String[]{"1","2","3","4","5","6","7","8","9","0"},
                    new String[]{"1","2","3","4","5","6","7","8","9","0"}, null);
            boolean upper = chinese ? profile.uppercase : shift;
            letters("qwertyuiop", upper, false);
            letters("asdfghjkl", upper, true);
            String[] bottomLetters = {chinese ? "分词" : caps ? "⇪" : shift ? "⇧" : "↑","z","x","c","v","b","n","m","⌫"};
            if (upper) for (int i = 1; i <= 7; i++) bottomLetters[i] = bottomLetters[i].toUpperCase(java.util.Locale.ROOT);
            row(bottomLetters,
                    new String[]{chinese ? "'":"SHIFT","z","x","c","v","b","n","m","BACKSPACE"}, new float[]{1.5f,1,1,1,1,1,1,1,1.5f});
            bottomRow(chinese, false, enterLabel);
        }
    }
    private void bottomRow(boolean chinese, boolean nine, String enterLabel) {
        String comma = chinese ? "，" : ",", period = chinese ? "。" : ".";
        String[] commands;
        switch (profile) {
            case IFLYTEK: commands = new String[]{"SYMBOL","NUMBER",comma,"SPACE","LANG","ENTER"}; break;
            case SOGOU: commands = new String[]{"SYMBOL","NUMBER","SPACE",comma,"LANG","ENTER"}; break;
            case WETYPE: commands = new String[]{"NUMBER",comma,"SPACE","LANG","ENTER"}; break;
            case GBOARD: commands = new String[]{"NUMBER","LANG",comma,"SPACE",period,"ENTER"}; break;
            case SWIFTKEY: commands = new String[]{"NUMBER",comma,"SPACE",period,"LANG","ENTER"}; break;
            default: commands = nine ? new String[]{"NUMBER","LANG","SPACE","ENTER"}
                    : new String[]{"NUMBER","SYMBOL","LANG","SPACE",comma,"ENTER"};
        }
        String[] labels = commands.clone(); float[] widths = new float[commands.length];
        for (int i = 0; i < commands.length; i++) {
            widths[i] = 1f;
            switch (commands[i]) {
                case "NUMBER": labels[i] = profile == KeyboardProfile.GBOARD ? "?123" : profile == KeyboardProfile.SWIFTKEY ? "123⁺" : "123"; widths[i] = 1.2f; break;
                case "SYMBOL": labels[i] = "符"; break;
                case "LANG": labels[i] = chinese ? "中/En" : "En/中"; widths[i] = 1.35f; break;
                case "SPACE": labels[i] = "空格"; widths[i] = 4.3f; break;
                case "ENTER": labels[i] = enterLabel; widths[i] = 1.6f; break;
            }
        }
        row(labels, commands, widths);
    }
    void state(String label, boolean privateMode, List<Candidate> candidates, long revision, boolean busy,
               boolean composing, boolean canUndo, List<String> syllables, String prefix, boolean sensitiveField) {
        privateDisplay = privateMode; this.sensitiveField = sensitiveField;
        status.setText(label);
        privacy.setText(privateMode ? "隐身 ✓" : "隐身");
        privacy.setTextColor(privateMode ? accent : ink); privacy.setContentDescription(privacy.getText());
        privateBadge.setVisibility(privateMode ? VISIBLE : GONE);
        literal.setVisibility(composing ? VISIBLE : GONE);
        clear.setVisibility(composing ? VISIBLE : GONE);
        undo.setVisibility(canUndo ? VISIBLE : GONE);
        // Reserve the same height from the idle Chinese layout through composing
        // and undo, so the editor viewport doesn't jump at the first/last key.
        statusBar.setVisibility(VISIBLE);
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
        TextView item = Ui.text(getContext(), label, detailed ? choiceSize - 3 : choiceSize, (first || c.personal) ? accent : ink, first);
        item.setTypeface(first ? Typeface.create(keyFace, Typeface.BOLD) : keyFace);
        if (detailed) { item.setIncludeFontPadding(false); item.setLineSpacing(0, 1f); }
        item.setMaxLines(detailed ? 2 : 1); item.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (!detailed) item.setMaxWidth(Math.min(Ui.dp(getContext(), 220), keyboardWidthPx() / 2));
        item.setPadding(Ui.dp(getContext(), detailed ? 5 : 12), 0, Ui.dp(getContext(), detailed ? 5 : 12), 0);
        item.setGravity(Gravity.CENTER);
        item.setContentDescription(c.text + "，" + note);
        android.graphics.drawable.StateListDrawable choices = new android.graphics.drawable.StateListDrawable();
        choices.addState(new int[]{android.R.attr.state_pressed}, Ui.shape(function, profile.radius, getContext()));
        choices.addState(new int[]{}, Ui.shape(detailed || first ? keyColor : Color.TRANSPARENT, profile.radius, getContext()));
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
        keys.setVisibility(expanded || !panel.isEmpty() ? GONE : VISIBLE);
        utilityPanel.setVisibility(panel.isEmpty() ? GONE : VISIBLE);
        candidatePanel.setVisibility(expanded && panel.isEmpty() ? VISIBLE : GONE);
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
        int height = Math.max(Ui.dp(getContext(), 46), Math.round(view instanceof TextView
                ? ((TextView) view).getLineHeight() * 2 + Ui.dp(getContext(), 4) : 0));
        LayoutParams params = new LayoutParams(0, height, span);
        int gap = Ui.dp(getContext(), 1);
        params.setMargins(gap, gap, gap, gap);
        row.addView(view, params);
    }
    private void stopRepeat() { if (repeat != null) { handler.removeCallbacks(repeat); repeat = null; } }
    private void styleKey(Button button, String action) {
        if (action.equals("ENTER")) {
            android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
            states.addState(new int[]{android.R.attr.state_pressed}, Ui.shape(mix(enterColor, Color.BLACK, .2f), profile.radius, getContext()));
            states.addState(new int[]{}, Ui.shape(enterColor, profile.radius, getContext()));
            button.setBackground(states); button.setTextColor(Color.WHITE);
        }
        button.setBackground(new InsetDrawable(button.getBackground(), Ui.dp(getContext(), 2),
                Ui.dp(getContext(), 3), Ui.dp(getContext(), 2), Ui.dp(getContext(), 2)));
        if (action.length() > 1 && !action.matches("[2-9]")) button.setTextSize(14);
        if (action.matches("[a-z]")) button.setTextSize(letterSize);
    }
    /** The entire key cell accepts taps, including the small visual gutter. */
    private final class KeyButton extends Button {
        String hint = "";
        private final Paint hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        KeyButton(Context context) { super(context); }
        @Override protected void onDraw(Canvas canvas) {
            int state = canvas.save();
            super.onDraw(canvas);
            canvas.restoreToCount(state);
            if (hint.isEmpty()) return;
            hintPaint.setColor(Ui.dark(getContext()) ? 0xffacbbb3 : 0xff728079);
            hintPaint.setTextSize(Ui.dp(getContext(), 10));
            hintPaint.setTypeface(Typeface.DEFAULT); hintPaint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(hint, getScrollX() + getWidth() - Ui.dp(getContext(), 7),
                    getScrollY() + Ui.dp(getContext(), 14), hintPaint);
        }
    }
    void closePanel() {
        stopRepeat(); panel = "";
        if (utilityPanel != null) { utilityPanel.removeAllViews(); updateExpanded(); }
        releaseClipboardPanel();
    }
    PrivateClipboardPanel clipboardPanel() { return clipboard; }
    void openClipboard() { if (clipboard == null) showPanel("clipboard"); }
    private void releaseClipboardPanel() {
        if (clipboard != null) { clipboard = null; actions.clipboardClosed(); }
    }
    private void showPanel(String name) {
        if (name.equals(panel) && !name.equals("emoji")) { closePanel(); return; }
        stopRepeat(); expanded = false; panel = name; utilityPanel.removeAllViews();
        releaseClipboardPanel();
        LinearLayout heading = new LinearLayout(getContext()); heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.addView(small("返回", "PANEL_BACK"), new LayoutParams(Ui.dp(getContext(), 56), -1));
        String title = name.equals("tools") ? "键盘工具" : name.equals("edit") ? "文本编辑" : name.equals("emoji") ? "表情"
                : name.equals("profiles") ? "输入习惯" : name.equals("clipboard") ? "私人剪贴板" : "键盘调整";
        TextView text = Ui.text(getContext(), title, 14, ink, true);
        heading.addView(text, new LayoutParams(0, -2, 1));
        utilityPanel.addView(heading, new LayoutParams(-1, Ui.dp(getContext(), 38)));
        if (name.equals("tools")) {
            panelRow(new String[]{lastT9 ? "9 → 26" : "26 → 9", privateDisplay ? "关闭隐身" : "隐身", "键盘调整"},
                    new String[]{"LAYOUT", "PRIVATE", "RESIZE"});
            panelRow(new String[]{"双手键盘", "左手键盘", "右手键盘"}, new String[]{"HAND:full", "HAND:left", "HAND:right"});
            panelRow(new String[]{"输入习惯", "符号面板", "表情面板", "文本编辑"}, new String[]{"PROFILES", "OPEN_SYMBOLS", "EMOJI", "EDIT"});
            panelRow(new String[]{"私人剪贴板", "记忆库", "设置", "知墨主页"}, new String[]{"CLIP_OPEN", "MEMORY", "SETTINGS", "HOME"});
        } else if (name.equals("clipboard")) {
            clipboard = new PrivateClipboardPanel(getContext(), actions::key);
            utilityPanel.addView(clipboard, new LayoutParams(-1, 0, 1));
        } else if (name.equals("profiles")) {
            KeyboardProfile[] profiles = KeyboardProfile.values();
            for (int i = 0; i < profiles.length; i += 2) {
                KeyboardProfile left = profiles[i], right = profiles[i + 1];
                panelRow(new String[]{left.title, right.title}, new String[]{"PROFILE:" + left.id, "PROFILE:" + right.id});
            }
            panelRow(new String[]{"字号与布局文件"}, new String[]{"STYLE_SETTINGS"});
        } else if (name.equals("edit")) {
            panelRow(new String[]{"全选", "私密复制", "私密剪切", "粘贴最近"},
                    new String[]{"EDIT_SELECT_ALL", "CLIP_COPY", "CLIP_CUT", "CLIP_LATEST"});
            panelRow(new String[]{"私人剪贴板", "系统粘贴"}, new String[]{"CLIP_OPEN", "SYSTEM_PASTE"});
            panelRow(new String[]{"行首", "↑", "行尾"}, new String[]{"CURSOR_HOME", "CURSOR_UP", "CURSOR_END"});
            panelRow(new String[]{"←", "↓", "→", "⌫"},
                    new String[]{"CURSOR_LEFT", "CURSOR_DOWN", "CURSOR_RIGHT", "BACKSPACE"});
        } else if (name.equals("emoji")) {
            String[] categories = {"笑脸", "手势", "生活"};
            for (int i = 0; i < categories.length; i++) {
                Button tab = small(categories[i], "EMOJI_PAGE:" + i);
                tab.setTextColor(emojiPage == i ? accent : ink);
                heading.addView(tab, new LayoutParams(Ui.dp(getContext(), 48), -1));
            }
            String[][] pages = {
                {"😀","😃","😄","😁","😆","😅","😂","🤣","😊","🙂","😉","😍","🥰","😘","😎","🤔","😴","😭","🥹","😤","😱","😔","🙃","🤗"},
                {"👍","👎","👌","✌️","🤞","🤟","👏","🙌","🙏","💪","👋","🤝","🫶","💖","❤️","💔","💕","💯","✅","❌","🎉","✨","🔥","💡"},
                {"☀️","🌙","⭐","🌈","☔","❄️","🌸","🌻","🌹","🍀","🐱","🐶","☕","🍵","🍚","🍜","🎂","🍉","🏠","🚗","✈️","🎁","📚","💻"}
            };
            String[] symbols = pages[emojiPage];
            for (int row = 0; row < 4; row++) {
                String[] line = java.util.Arrays.copyOfRange(symbols, row * 6, row * 6 + 6);
                panelRow(line, line);
            }
        } else {
            ScrollView scroll = new ScrollView(getContext());
            LinearLayout controls = Ui.column(getContext());
            scroll.addView(controls); utilityPanel.addView(scroll, new LayoutParams(-1, 0, 1));
            TextView sizeLabel = Ui.text(getContext(), "按键高度  " + prefs.height(), 14, ink, false);
            controls.addView(sizeLabel);
            resizeSlider(controls, sizeLabel, true);
            TextView bottomLabel = Ui.text(getContext(), "底部留白  " + prefs.bottomSpace(), 14, ink, false);
            controls.addView(bottomLabel);
            resizeSlider(controls, bottomLabel, false);
            Button reset = small("恢复默认尺寸", "");
            reset.setOnClickListener(v -> { prefs.height(profile.height); prefs.bottomSpace(6); panel = ""; showPanel("resize"); });
            controls.addView(reset, new LayoutParams(-1, Ui.dp(getContext(), 40)));
        }
        updateExpanded();
    }
    private void resizeSlider(LinearLayout parent, TextView label, boolean height) {
        SeekBar slider = new SeekBar(getContext()); slider.setMax(24);
        slider.setProgress(height ? prefs.height() - 40 : prefs.bottomSpace());
        parent.addView(slider, new LayoutParams(-1, Ui.dp(getContext(), 36)));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int progress, boolean user) {
                label.setText((height ? "按键高度  " : "底部留白  ") + (height ? progress + 40 : progress));
            }
            public void onStartTrackingTouch(SeekBar bar) { }
            public void onStopTrackingTouch(SeekBar bar) {
                if (height) prefs.height(bar.getProgress() + 40); else prefs.bottomSpace(bar.getProgress());
                applyKeyboardPadding();
            }
        });
    }
    private void panelRow(String[] labels, String[] commands) {
        LinearLayout row = new LinearLayout(getContext());
        for (int i = 0; i < labels.length; i++) {
            Button button = button(labels[i], commands[i], false);
            styleKey(button, commands[i]);
            if (privateDisplay && (commands[i].equals("MEMORY") || commands[i].startsWith("CLIP_"))
                    || sensitiveField && commands[i].equals("EDIT_SELECT_ALL")) { button.setEnabled(false); button.setAlpha(.45f); }
            if (panel.equals("emoji")) button.setTextSize(24);
            if (commands[i].equals("PROFILE:" + profile.id)) { button.setText(labels[i] + " ✓"); button.setTextColor(accent); button.setSelected(true); }
            if (commands[i].startsWith("CURSOR_")) {
                String[] names = {"LEFT", "RIGHT", "UP", "DOWN", "HOME", "END"};
                String[] descriptions = {"光标左移", "光标右移", "光标上移", "光标下移", "移到行首", "移到行尾"};
                for (int j = 0; j < names.length; j++) if (commands[i].endsWith(names[j])) button.setContentDescription(descriptions[j]);
            }
            row.addView(button, new LayoutParams(0, -1, 1));
        }
        utilityPanel.addView(row, new LayoutParams(-1, 0, 1));
    }
    @Override protected void onDetachedFromWindow() {
        stopRepeat(); if (clipboard != null) closePanel();
        if (wordMenu != null) wordMenu.dismiss(); super.onDetachedFromWindow();
    }
}
