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
import android.view.MotionEvent;
import android.view.View;
import android.widget.*;
import dev.zhimo.ime.core.Candidate;
import dev.zhimo.ime.core.CandidateGridLayout;
import java.util.List;
import java.util.Collections;

/** Native keyboard controls for the selected input profile. */
final class KeyboardView extends LinearLayout {
    interface Actions {
        void key(String key); boolean pick(Candidate candidate, long revision); void reject(Candidate candidate, long revision);
        void clipboardClosed();
        boolean repeatDelete(java.util.function.BooleanSupplier stillHeld);
        void cancelStickerRequests();
        boolean inWeChat();
    }
    private final Actions actions;
    private final TypingGrid keys;
    private final FrameLayout strip;
    private final int stripTextHeight;
    private int windowWidthPx, layoutOrientation, layoutRows = 4;
    private final LinearLayout candidateRow, toolbar, candidateBar, statusBar, utilityPanel;
    private String panel = "";
    private PrivateClipboardPanel clipboard;
    private StickerGrid stickerGrid;
    private boolean lastNumbers, lastCaps, numericField, sensitiveField;
    private int emojiPage;
    private final TextView expandedTitle;
    private final Button lockedSyllable;
    private final TextView rawChoice;
    private KeyButton enterKey;
    private String candidateQuery = "";
    private final LinearLayout syllableDock;
    private final ScrollView syllableRail;
    private PopupMenu wordMenu;
    private int navigationBottom, windowNavigationBottom, outsideBottom, gridWidthPx = -1;
    private final Runnable measureBottom = this::measureOutsideBottom;
    private final int[] screenPosition = new int[2];
    private final HorizontalScrollView candidateScroll;
    private final TextView status, idleStatus, preview;
    private final Button tools, emoji, edit, idleUndo, toolbarClip, footClip;
    private final LinearLayout footBar;
    private boolean previewInOverlay;
    private final boolean wideKeycaps;
    private final android.graphics.Rect previewBounds = new android.graphics.Rect();
    private final Button privacy, hide, layout, expand, clear, literal, undo;
    private final LinearLayout syllableRow, candidateGrid;
    private final ScrollView candidatePanel;
    private final Prefs prefs;
    private final KeyFeedback feedback;
    private final KeyboardProfile profile;
    private final String font;
    private final Typeface keyFace;
    private final int letterSize, choiceSize, ink, surface, keyColor, function, accent, enterColor;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private View heldDelete;
    private int deletePress;
    private final Runnable repeat = this::repeatBackspace;
    private String mode = "";
    private boolean lastShift, lastT9, chineseLayout, t9Layout, shownBusy, shownComposing;
    private int keyHeight;
    private boolean expanded, lastAscii, privateDisplay, manualPrivacy;
    private int fieldType;
    private String symbolGroup = "常用";
    private SymbolPanel symbolPanel;
    private final java.util.ArrayList<String> recentSymbols = new java.util.ArrayList<>();
    private String lastEnter = "换行", syllableKey = "";
    private List<Candidate> shown = Collections.emptyList();
    private long shownRevision = -1;

    KeyboardView(Context context, Actions actions) {
        super(context); this.actions = actions; prefs = new Prefs(context); feedback = new KeyFeedback(this, prefs); setOrientation(VERTICAL);
        windowWidthPx = getResources().getDisplayMetrics().widthPixels;
        layoutOrientation = getResources().getConfiguration().orientation;
        profile = prefs.profile(); font = prefs.font(); letterSize = prefs.keySize(); choiceSize = prefs.candidateSize();
        wideKeycaps = prefs.wideKeycaps();
        keyFace = Typeface.create(font.equals("medium") ? "sans-serif-medium" : font.equals("light") ? "sans-serif-light" : "sans-serif", Typeface.NORMAL);
        boolean dark = Ui.dark(context);
        ink = dark ? 0xffeff2f1 : profile == KeyboardProfile.IFLYTEK ? Color.BLACK : 0xff202b30;
        surface = dark ? mix(0xff15191c, profile.accent, .14f) : profile.surface;
        keyColor = dark ? mix(0xff30343a, profile.accent, .13f) : Color.WHITE;
        function = dark ? mix(0xff3a4249, profile.accent, .28f) : profile.function;
        enterColor = Color.luminance(profile.accent) > .17 ? mix(profile.accent, Color.BLACK, .18f) : profile.accent;
        accent = dark ? mix(profile.accent, Color.WHITE, .62f) : enterColor;
        boolean landscape = context.getResources().getConfiguration().orientation == 2;
        keyHeight = landscape ? 38 : 51;
        setPadding(Ui.dp(context, 4), Ui.dp(context, 3), Ui.dp(context, 4), Ui.dp(context, 6));
        setBackgroundColor(surface);
        preview = Ui.text(context, "", 30, ink, true);
        preview.setGravity(Gravity.CENTER); preview.setIncludeFontPadding(false);
        preview.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        preview.setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO); preview.setSaveEnabled(false);
        preview.setBackground(Ui.shape(keyColor, 10, context)); preview.setElevation(Ui.dp(context, 4));
        keys = new TypingGrid(context, prefs, new TypingGrid.Feedback() {
            public void preview(Button key, String label) { showPreview(key, label); }
            public void literal(String text) { actions.key("INSERT:" + text); }
            public boolean composing() { return shownComposing; }
            public void press(Button key, boolean space) { feedback.play(space ? "SPACE" : ""); }
            public void hold() { feedback.play("HOLD"); }
            public void stopRepeat() { KeyboardView.this.stopRepeat(); }
            public void cursor(boolean right) { actions.key(right ? "CURSOR_RIGHT" : "CURSOR_LEFT"); }
        });
        strip = new FrameLayout(context);
        toolbar = new LinearLayout(context); toolbar.setGravity(Gravity.CENTER_VERTICAL);
        tools = small("工具", "TOOLS"); emoji = small("表情", "EMOJI"); edit = small("编辑", "EDIT");
        layout = small("26 / 9", "LAYOUT"); privacy = small("隐身", "PRIVATE");
        Button[] shortcuts;
        switch (profile) {
            case IFLYTEK: shortcuts = new Button[]{tools, layout, emoji, edit}; break;
            case SOGOU: shortcuts = new Button[]{tools, emoji, layout, edit}; break;
            case WETYPE: shortcuts = new Button[]{tools, edit, layout, emoji}; break;
            case GBOARD: shortcuts = new Button[]{tools, emoji, edit, layout}; break;
            case SWIFTKEY: shortcuts = new Button[]{tools, edit, emoji, layout}; break;
            default: shortcuts = new Button[]{tools, emoji, edit, layout};
        }
        boolean ifly = profile == KeyboardProfile.IFLYTEK;
        icon(tools, ifly ? R.drawable.key_apps : R.drawable.key_tools); icon(emoji, R.drawable.key_smile);
        icon(edit, ifly ? R.drawable.key_caret : R.drawable.key_edit);
        icon(privacy, R.drawable.key_privacy); icon(layout, R.drawable.key_keyboard);
        toolbar.addView(shortcuts[0], ifly ? new LayoutParams(0, -1, 1) : new LayoutParams(Ui.dp(context, 44), -1));
        for (int i = 1; i < shortcuts.length; i++) toolbar.addView(shortcuts[i], new LayoutParams(0, -1, 1));
        toolbarClip = icon(small("剪贴板", "CLIP_OPEN"), R.drawable.key_clip);
        toolbarClip.setContentDescription("打开私人剪贴板"); toolbar.addView(toolbarClip, new LayoutParams(0, -1, 1));
        idleStatus = Ui.text(context, "", 12, accent, false); idleStatus.setSingleLine(true);
        idleStatus.setEllipsize(android.text.TextUtils.TruncateAt.END);
        toolbar.addView(idleStatus, new LayoutParams(0, -1, 1)); idleStatus.setVisibility(GONE);
        idleUndo = small("撤销选词", "UNDO"); toolbar.addView(idleUndo, new LayoutParams(Ui.dp(context, 62), -1));
        idleUndo.setVisibility(GONE);
        hide = icon(small("⌄", "HIDE"), R.drawable.key_down);
        toolbar.addView(privacy, new LayoutParams(Ui.dp(context, 36), -1));
        toolbar.addView(hide, new LayoutParams(Ui.dp(context, 40), -1));
        if (ifly && !dark) {
            for (int i = 0; i < toolbar.getChildCount(); i++)
                if (toolbar.getChildAt(i) instanceof Button) ((Button)toolbar.getChildAt(i)).setTextColor(0xff5c5c5c);
        }
        strip.addView(toolbar, new FrameLayout.LayoutParams(-1, -1));
        status = Ui.text(context, "正在准备离线词库…", 12, accent, false);
        status.setSingleLine(true); status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        status.setPadding(Ui.dp(context, 8), 0, Ui.dp(context, 8), 0);
        status.setGravity(Gravity.CENTER_VERTICAL);
        statusBar = new LinearLayout(context); statusBar.addView(status, new LayoutParams(0, -1, 1));
        literal = small("原样", "LITERAL"); literal.setContentDescription("原样上屏"); statusBar.addView(literal, new LayoutParams(Ui.dp(context, 42), -1));
        clear = small("清空", "CLEAR"); clear.setContentDescription("清空拼音"); statusBar.addView(clear, new LayoutParams(Ui.dp(context, 42), -1));
        clear.setOnClickListener(v -> {
            feedback.play("");
            actions.key(!shownComposing && !shown.isEmpty() ? "DISMISS_PREDICTIONS" : "CLEAR");
        });
        undo = small("撤销选词", "UNDO"); statusBar.addView(undo, new LayoutParams(Ui.dp(context, 60), -1));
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
        rawChoice = small("", "LITERAL");
        rawChoice.setTextSize(choiceSize); rawChoice.setTextColor(accent);
        rawChoice.setEllipsize(android.text.TextUtils.TruncateAt.END);
        rawChoice.setVisibility(GONE);
        candidateRow.addView(rawChoice, new LayoutParams(-2, -1));

        LinearLayout choices = Ui.column(context);
        float fontScale = Math.max(1, getResources().getConfiguration().fontScale);
        boolean compactStrip = ifly || profile == KeyboardProfile.SOGOU || profile == KeyboardProfile.GBOARD || profile == KeyboardProfile.SWIFTKEY;
        int phoneticHeight = Math.round((compactStrip ? 15 : 21) * fontScale);
        choices.addView(statusBar, new LayoutParams(-1, Ui.dp(context, phoneticHeight)));
        choices.addView(candidateScroll, new LayoutParams(-1, 0, 1));
        candidateBar.addView(choices, new LayoutParams(0, -1, 1));
        expandedTitle = Ui.text(context, "更多候选", 15, ink, true);
        expandedTitle.setGravity(Gravity.CENTER_VERTICAL);
        expandedTitle.setPadding(Ui.dp(context, 8), 0, 0, 0);
        choices.addView(expandedTitle, new LayoutParams(-1, 0, 1));
        expandedTitle.setVisibility(GONE);

        expand = small("⌄", "EXPAND"); expand.setContentDescription("展开候选");
        candidateBar.addView(icon(expand, R.drawable.key_down), new LayoutParams(Ui.dp(context, 42), -1));
        candidateBar.setVisibility(GONE);
        strip.addView(candidateBar, new FrameLayout.LayoutParams(-1, -1));
        statusBar.setBaselineAligned(false);
        stripTextHeight = Ui.dp(context, phoneticHeight + Math.round((choiceSize + (compactStrip ? 5 : 9)) * fontScale));
        addView(strip, new LayoutParams(-1, stripHeightPx()));
        addView(keys, new LayoutParams(-1, -2));
        candidatePanel = new ScrollView(context); candidateGrid = Ui.column(context); candidatePanel.addView(candidateGrid);
        addView(candidatePanel, new LayoutParams(-1, Ui.dp(context, 224))); candidatePanel.setVisibility(GONE);
        utilityPanel = Ui.column(context);
        addView(utilityPanel, new LayoutParams(-1, Ui.dp(context, 224))); utilityPanel.setVisibility(GONE);
        if (ifly) {
            footBar = new LinearLayout(context);
            footBar.setBaselineAligned(false);
            Button picker = icon(small("切换系统输入法", "PICK_IME"), R.drawable.key_keyboard);
            footClip = icon(small("底部私人剪贴板", "CLIP_OPEN"), R.drawable.key_clip);
            footClip.setContentDescription("打开私人剪贴板");
            ((KeyButton)picker).footerIcon = true;
            ((KeyButton)footClip).footerIcon = true;
            if (!dark) { picker.setTextColor(0xff5c5c5c); footClip.setTextColor(0xff5c5c5c); }
            footBar.addView(picker, new LayoutParams(0, -1, .21f));
            footBar.addView(new Space(context), new LayoutParams(0, -1, .58f));
            footBar.addView(footClip, new LayoutParams(0, -1, .21f));
            addView(footBar, new LayoutParams(-1, 0));
            footBar.setVisibility(GONE);
        } else { footBar = null; footClip = null; }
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
    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int available = MeasureSpec.getSize(widthMeasureSpec);
        int orientation = getResources().getConfiguration().orientation;
        // This is the parent IME window width, before one-hand and keyboard padding.
        if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED && available > 0
                && (available != windowWidthPx || orientation != layoutOrientation)) {
            windowWidthPx = available;
            layoutOrientation = orientation;
            keyHeight = orientation == 2 ? Math.round(prefs.height() * .72f) : prefs.height();
            cancelTouches();
            applyKeyboardPadding();
            resize(strip, stripHeightPx());
            int cell = cellHeightPx();
            resizeGrid(keys, cell);
            resize(candidatePanel, cell * layoutRows);
            resize(utilityPanel, cell * layoutRows);
            for (int i = 0; i < syllableRow.getChildCount(); i++)
                resize(syllableRow.getChildAt(i), Math.max(Ui.dp(getContext(), 42), cell * 3 / 4));
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    private static void resize(View view, int height) {
        android.view.ViewGroup.LayoutParams lp = view.getLayoutParams();
        if (lp.height != height) { lp.height = height; view.setLayoutParams(lp); }
    }
    private static final class GridParams extends LayoutParams {
        final int rows;
        GridParams(int width, int cell, int rows, float weight) {
            super(width, cell * rows, weight); this.rows = rows;
        }
    }
    private void resizeGrid(View view, int cell) {
        if (view.getLayoutParams() instanceof GridParams)
            resize(view, cell * ((GridParams)view.getLayoutParams()).rows);
        if (!(view instanceof android.view.ViewGroup) || view == syllableDock || view == symbolPanel) return;
        android.view.ViewGroup group = (android.view.ViewGroup)view;
        for (int i = 0; i < group.getChildCount(); i++) resizeGrid(group.getChildAt(i), cell);
    }
    private float portraitWidthPx() {
        float density = getResources().getDisplayMetrics().density;
        return Math.max(320f * density, Math.min(414f * density, windowWidthPx));
    }
    private int referencePx(int reference) { return Math.round(reference * portraitWidthPx() / 1200f); }
    private boolean measuredPortrait() {
        return profile.portrait != null && layoutOrientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE;
    }
    private int profilePx(float sourcePx) {
        return Math.round(sourcePx * portraitWidthPx() / profile.portrait.width);
    }
    private int stripHeightPx() {
        int base;
        if (iflyPortrait()) base = referencePx(IflyKeyboardMetrics.TOOLBAR);
        else if (measuredPortrait()) base = profilePx(profile.portrait.strip);
        else base = Ui.dp(getContext(), profile.idleStripDp(layoutOrientation == 2));
        return Math.max(stripTextHeight, base);
    }
    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        feedback.attach();
        refreshBottomInsets();
    }
    private boolean iflyPortrait() {
        return profile == KeyboardProfile.IFLYTEK && getResources().getConfiguration().orientation != 2;
    }
    private int cellHeightPx() {
        int adjusted = keyHeight + keys.heightDp();
        if (iflyPortrait()) return referencePx(IflyKeyboardMetrics.ROW)
                + Ui.dp(getContext(), adjusted - profile.height);
        if (measuredPortrait()) {
            return profilePx(profile.portrait.row) + Ui.dp(getContext(), adjusted - profile.height);
        }
        return Ui.dp(getContext(), adjusted + profile.rowExtraDp());
    }
    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (changed && isAttachedToWindow()) post(measureBottom);
    }
    // Returning from Settings may reuse the same size view inside a different
    // IME window frame. The child can also receive already-consumed insets.
    void refreshBottomInsets() {
        removeCallbacks(measureBottom);
        requestApplyInsets();
        postOnAnimation(measureBottom);
        postDelayed(measureBottom, 260);
    }
    private void measureOutsideBottom() {
        if (!isAttachedToWindow() || getDisplay() == null || !isShown() || getHeight() == 0) return;
        int screenBottom, windowNav = 0;
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            android.view.WindowManager manager = getContext().getSystemService(android.view.WindowManager.class);
            android.view.WindowMetrics metrics = manager.getCurrentWindowMetrics();
            screenBottom = metrics.getBounds().bottom;
            int bars = android.view.WindowInsets.Type.navigationBars();
            windowNav = metrics.getWindowInsets().getInsetsIgnoringVisibility(bars).bottom;
            android.view.WindowInsets root = getRootWindowInsets();
            if (root != null) windowNav = Math.max(windowNav, root.getInsetsIgnoringVisibility(bars).bottom);
        } else {
            android.graphics.Point size = new android.graphics.Point();
            getDisplay().getRealSize(size); screenBottom = size.y;
        }
        getLocationOnScreen(screenPosition);
        int outside = Math.max(0, screenBottom - screenPosition[1] - getHeight());
        if (outside != outsideBottom || windowNavigationBottom != windowNav) {
            outsideBottom = outside;
            windowNavigationBottom = windowNav;
            applyKeyboardPadding();
        }
    }
    void applyKeyboardPadding() {
        int width = windowWidthPx;
        int inset = Math.max(0, Math.min(Ui.dp(getContext(), 76),
                Math.min(width / 6, width - Ui.dp(getContext(), 280))));
        String hand = prefs.hand();
        int pad = iflyPortrait() ? referencePx(IflyKeyboardMetrics.SIDE)
                : measuredPortrait() ? profilePx(profile.portrait.side) : Ui.dp(getContext(), profile.sidePaddingDp());
        if (wideKeycaps) pad = Math.max(0, pad - Ui.dp(getContext(), .65f));
        int navInside = Math.max(0, Math.max(navigationBottom, windowNavigationBottom) - outsideBottom);
        int boardFoot = Ui.dp(getContext(), prefs.bottomSpace());
        if (measuredPortrait())
            boardFoot = Math.max(0, profilePx(profile.portrait.foot) + Ui.dp(getContext(), prefs.bottomSpace() - 6));
        int bottom = boardFoot + navInside;
        if (iflyPortrait()) {
            // OEMs may put the navigation area inside the IME window or below it.
            // Count only the part of the reference foot that the window still needs.
            int foot = referencePx(IflyKeyboardMetrics.FOOT) + Ui.dp(getContext(), prefs.bottomSpace() - 6);
            bottom = Math.max(navInside, foot - outsideBottom);
        } else if (measuredPortrait() && profile == KeyboardProfile.GBOARD) {
            bottom = Math.max(navInside, boardFoot - outsideBottom);
        }
        bottom = Math.max(navInside, bottom + Ui.dp(getContext(), keys.bottomDp()));
        if (footBar != null) {
            int owned = bottom - navInside;
            boolean show = iflyPortrait() && owned >= Ui.dp(getContext(), 28);
            footBar.setVisibility(show ? VISIBLE : GONE);
            toolbarClip.setVisibility(show ? GONE : VISIBLE);
            if (show) {
                LayoutParams lp = (LayoutParams) footBar.getLayoutParams();
                if (lp.height != owned) { lp.height = owned; footBar.setLayoutParams(lp); }
                bottom = navInside;
            }
        }
        setPadding(pad + ("right".equals(hand) ? inset : 0), iflyPortrait() ? 0 : Ui.dp(getContext(), profile.topPaddingDp()),
                pad + ("left".equals(hand) ? inset : 0), bottom);
        int column = profile == KeyboardProfile.IFLYTEK
                ? Math.round(keyboardWidthPx() / (footBar.getVisibility() == VISIBLE ? 6f : 7f))
                : Math.min(Ui.dp(getContext(), 48), Math.max(Ui.dp(getContext(), 36), keyboardWidthPx() / 7));
        int last = profile == KeyboardProfile.IFLYTEK ? column : Ui.dp(getContext(), 40);
        columnWidth(privacy, column);
        columnWidth(hide, last); columnWidth(expand, last);
        if (expanded) updateExpanded();
    }
    private static void columnWidth(View view, int width) {
        LayoutParams params = (LayoutParams) view.getLayoutParams();
        if (params.width != width) { params.width = width; view.setLayoutParams(params); }
    }
    private void privacySwitch(Button button) {
        String label = manualPrivacy ? "隐身 ✓" : sensitiveField ? "本框受保护" : "隐身";
        String action = manualPrivacy ? "关闭隐身" : "开启隐身";
        String description = (((KeyButton) button).tile ? "工具面板，" : "") + action
                + (sensitiveField ? "，此输入框始终受保护" : "");
        if (!android.text.TextUtils.equals(label, button.getText())) button.setText(label);
        if (!android.text.TextUtils.equals(description, button.getContentDescription()))
            button.setContentDescription(description);
        button.setSelected(manualPrivacy);
        int normal = profile == KeyboardProfile.IFLYTEK && !Ui.dark(getContext()) ? 0xff5c5c5c : ink;
        button.setTextColor(manualPrivacy ? accent : normal);
        icon(button, manualPrivacy ? R.drawable.key_privacy :
                sensitiveField ? R.drawable.key_protected_field : R.drawable.key_privacy_off);
    }
    private int keyboardWidthPx() {
        int width = windowWidthPx;
        return Math.max(1, width - getPaddingLeft() - getPaddingRight());
    }
    boolean matchesStyle(Prefs current) {
        return profile == current.profile() && letterSize == current.keySize()
                && choiceSize == current.candidateSize() && font.equals(current.font()) && wideKeycaps == current.wideKeycaps();
    }
    int surfaceColor() { return surface; }
    private Button icon(Button button, int resource) {
        KeyButton key = (KeyButton) button;
        if (key.iconId != resource) {
            key.iconId = resource; key.glyph = getContext().getDrawable(resource).mutate(); key.glyphTint = 0; key.invalidate();
        }
        return key;
    }
    private void showPreview(Button key, String label) {
        if (key == null || privateDisplay || !prefs.preview() || !isShown()) {
            if (previewInOverlay && preview.getVisibility() == VISIBLE) { preview.setVisibility(INVISIBLE); preview.setText(""); }
            return;
        }
        key.getDrawingRect(previewBounds); offsetDescendantRectToMyCoords(key, previewBounds);
        int width = Math.max(Ui.dp(getContext(), 47), Math.min(previewBounds.width(), Ui.dp(getContext(), 70)));
        int height = Ui.dp(getContext(), 45);
        int left = Math.max(0, Math.min(getWidth() - width, previewBounds.centerX() - width / 2));
        int top = Math.max(0, previewBounds.top - height + Ui.dp(getContext(), 2));
        if (!previewInOverlay) { getOverlay().add(preview); previewInOverlay = true; }
        preview.setVisibility(VISIBLE);
        preview.setText(label);
        preview.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
        preview.layout(left, top, left + width, top + height);
    }
    private String alternate(String action) {
        if (action.length() != 1) return "";
        int index = "qwertyuiop".indexOf(action);
        if (index >= 0) return String.valueOf((index + 1) % 10);
        index = "asdfghjklzxcvbnm".indexOf(action);
        if (index < 0) return "";
        if (profile == KeyboardProfile.SOGOU) {
            String symbols = chineseLayout ? "~/：；（）@“”-_#？！,." : "~/:;()@'\"-_#?!,.";
            return symbols.substring(index, index + 1);
        }
        String symbols = profile == KeyboardProfile.IFLYTEK ? (chineseLayout ? "~！@/%‘”*？（）-_：；、" : "~!@/%'\"*?()-_:;`")
                : chineseLayout ? "@#￥%&-+（）！？、：；“”" : "@#$%&-+()!?/:;'\"";
        return symbols.substring(index, index + 1);
    }
    private void symbolKeys(boolean ascii, String enterLabel) {
        SymbolPanel.Keys controls = new SymbolPanel.Keys() {
            public Button control(String label, String action) {
                if (action.isEmpty()) return small(label, "");
                Button key = button(action.equals("ENTER") ? enterLabel : label, action, true);
                styleKey(key, action); return key;
            }
            public Button symbol(String text) {
                Button key = button(text, "INSERT:" + text, false);
                styleKey(key, text); key.setTextSize(text.length() > 3 ? 14 : 19);
                key.setAutoSizeTextTypeUniformWithConfiguration(12, text.length() > 3 ? 16 : 21, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
                key.setOnClickListener(v -> {
                    feedback.play("");
                    if (!privateDisplay) {
                        recentSymbols.remove(text); recentSymbols.add(0, text);
                        if (recentSymbols.size() > 24) recentSymbols.remove(24);
                    }
                    actions.key("INSERT:" + text);
                });
                return key;
            }
        };
        symbolPanel = new SymbolPanel(getContext(), controls, ascii, ascii && sensitiveField, privateDisplay,
                recentSymbols, symbolGroup, Math.round(cellHeightPx() / getResources().getDisplayMetrics().density) - 5,
                keyboardWidthPx(), accent, surface, function);
        keys.addView(symbolPanel, new GridParams(-1, cellHeightPx(), 4, 0));
    }
    void clearSymbolSession() {
        recentSymbols.clear(); symbolGroup = "常用";
        if (symbolPanel != null) { symbolPanel = null; mode = ""; }
    }
    void preparePrivacy(boolean privateMode, boolean sensitive) {
        boolean manual = prefs.incognito();
        if (privateDisplay != privateMode || sensitiveField != sensitive || manualPrivacy != manual) {
            keys.cancelPress(); clearSymbolSession();
            privateDisplay = privateMode; sensitiveField = sensitive; manualPrivacy = manual;
            // Keep the tool tile at the same location while refreshing dependent controls.
            if (panel.equals("tools") || panel.equals("edit")) {
                showPanel(panel);
            }
        }
    }
    private void numericKeys(String enterLabel) {
        int type = fieldType & android.text.InputType.TYPE_MASK_CLASS;
        boolean phone = type == android.text.InputType.TYPE_CLASS_PHONE, date = type == android.text.InputType.TYPE_CLASS_DATETIME;
        boolean signed = (fieldType & android.text.InputType.TYPE_NUMBER_FLAG_SIGNED) != 0;
        boolean decimal = (fieldType & android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL) != 0;
        String left = phone ? "+" : date ? "/" : signed ? "-" : "←";
        String right = phone ? "#" : date ? ":" : decimal ? "." : "→";
        row(new String[]{"1","2","3","⌫"}, new String[]{"1","2","3","BACKSPACE"}, null);
        row(new String[]{"4","5","6",left}, new String[]{"4","5","6",left.equals("←") ? "CURSOR_LEFT" : left}, null);
        row(new String[]{"7","8","9",right}, new String[]{"7","8","9",right.equals("→") ? "CURSOR_RIGHT" : right}, null);
        if (phone || date) {
            String extra = phone ? "*" : "-";
            row(new String[]{"⌄","0",extra,enterLabel}, new String[]{"HIDE","0",extra,"ENTER"}, null);
        } else row(new String[]{"⌄","0",enterLabel}, new String[]{"HIDE","0","ENTER"}, new float[]{1,1,2});
    }
    private static int mix(int a, int b, float amount) {
        return Color.rgb(Math.round(Color.red(a) * (1 - amount) + Color.red(b) * amount),
                Math.round(Color.green(a) * (1 - amount) + Color.green(b) * amount),
                Math.round(Color.blue(a) * (1 - amount) + Color.blue(b) * amount));
    }
    private Button small(String label, String key) {
        Button b = button(label, key, false); b.setTextSize(13); b.setBackgroundColor(Color.TRANSPARENT);
        b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(mix(surface, accent, .25f)), null, Ui.shape(Color.WHITE, 12, getContext())));
        return b;
    }
    private Button button(String label, String action, boolean special) {
        Context c = getContext(); KeyButton b = new KeyButton(c); b.command = action;
        b.setSoundEffectsEnabled(false); b.setHapticFeedbackEnabled(false); b.setText(label); b.setTextSize(18);
        b.setAllCaps(false); b.setSingleLine(true); b.setIncludeFontPadding(false); b.setTypeface(keyFace);
        b.setStateListAnimator(null); b.setTextColor(ink); b.setMinWidth(0); b.setMinimumWidth(0);
        b.setMinHeight(0); b.setMinimumHeight(0); b.setPadding(0, 0, 0, 0);
        int radius = profile.radiusFor(action);
        GradientDrawable normal = Ui.shape(special ? function : keyColor, radius, c);
        android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, Ui.shape(
                mix(function, accent, .35f), radius, c));
        states.addState(new int[]{}, normal); b.setBackground(states);
        b.setContentDescription(action.equals("BACKSPACE") ? "删除" : action.equals("SPACE") ? "空格或选择首候选" : action.equals("HIDE") ? "收起键盘" : label);
        b.setOnClickListener(v -> {
            if (!keys.physicalClick()) {
                if (action.equals("BACKSPACE") && heldDelete == v) keys.deleteTap();
                else keys.boundary();
                feedback.play(action);
            }
            if (action.equals("EXPAND")) { expanded = !expanded; updateExpanded(); }
            else if (action.equals("PICK_IME")) {
                android.view.inputmethod.InputMethodManager manager = c.getSystemService(android.view.inputmethod.InputMethodManager.class);
                if (manager != null) manager.showInputMethodPicker();
            }
            else if (action.equals("TOOLS")) togglePanel("tools");
            else if (action.equals("PROFILES")) showPanel("profiles");
            else if (action.equals("OPEN_SYMBOLS")) { closePanel(); actions.key("SYMBOL"); }
            else if (action.startsWith("PROFILE:")) { closePanel(); prefs.applyProfile(KeyboardProfile.from(action.substring(8))); }
            else if (action.equals("EDIT")) togglePanel("edit");
            else if (action.equals("EMOJI")) togglePanel("emoji");
            else if (action.equals("STICKERS")) showPanel("stickers");
            else if (action.equals("PANEL_BACK")) closePanel();
            else if (action.equals("RESIZE")) showPanel("resize");
            else if (action.startsWith("HAND:")) { prefs.hand(action.substring(5)); closePanel(); applyKeyboardPadding(); }
            else if (action.startsWith("EMOJI_PAGE:")) {
                int page = Integer.parseInt(action.substring(11));
                if (!panel.equals("emoji") || page != emojiPage) { emojiPage = page; showPanel("emoji"); }
            }
            else {
                if (action.equals("LAYOUT") || (action.equals("PRIVATE") && !panel.equals("tools")) || action.equals("HOME")
                        || action.equals("SETTINGS") || action.equals("MEMORY")) closePanel();
                actions.key(action);
            }
        });
        if (action.equals("NUMBER") && profile != KeyboardProfile.ZHIMO) {
            b.setOnLongClickListener(v -> { feedback.play("HOLD"); actions.key("SYMBOL"); return true; });
        }
        if (action.equals("，") || action.equals(",")) {
            String period = action.equals("，") ? "。" : ".";
            b.setContentDescription(label + "，长按输入" + period);
            b.setOnLongClickListener(v -> { feedback.play("HOLD"); actions.key(period); return true; });
        }
        if (action.equals("BACKSPACE")) b.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                stopRepeat();
                heldDelete = v;
                v.setPressed(true);
                // A click can synchronously replace this keyboard. Arm first so it can cancel us.
                handler.postDelayed(repeat, prefs.holdMillis());
                v.performClick();
                return true;
            }
            if (heldDelete != v) return true;
            if (event.getActionMasked() == MotionEvent.ACTION_MOVE && (event.getX() < -Ui.dp(c, 20)
                    || event.getX() > v.getWidth() + Ui.dp(c, 20) || event.getY() < -Ui.dp(c, 20)
                    || event.getY() > v.getHeight() + Ui.dp(c, 20))) stopRepeat();
            if (event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL
                    || event.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN || event.getActionMasked() == MotionEvent.ACTION_POINTER_UP)
                stopRepeat();
            return true;
        });
        return b;
    }
    private void row(String[] labels, String[] actions, float[] weights) {
        LinearLayout row = new LinearLayout(getContext());
        // Keep punctuation, CJK and icon-only key cells on the same vertical bounds.
        row.setBaselineAligned(false);
        for (int i = 0; i < labels.length; i++) {
            boolean spacer = actions[i].isEmpty();
            boolean special = actions[i].length() > 1 || profile == KeyboardProfile.IFLYTEK && actions[i].equals("'");
            View b = spacer ? new Space(getContext()) : button(labels[i], actions[i], special);
            String letter = actions[i].length() == 1 && actions[i].charAt(0) >= 'a'
                    && actions[i].charAt(0) <= 'z' ? actions[i] : "";
            LayoutParams params = new LayoutParams(0, -1, (weights == null ? 1 : weights[i]) + keys.widthDelta(letter));
            if (!spacer) {
                Button key = (Button)b;
                styleKey(key, actions[i]); String alt = alternate(actions[i]);
                if (actions[i].length() == 1 || actions[i].equals("SPACE")) {
                    ((KeyButton)key).hint = alt; keys.bind(key, alt, actions[i].equals("SPACE"), letter);
                }
            }
            row.addView(b, params);
        }
        keys.addView(row, new GridParams(-1, cellHeightPx(), 1, 0));
    }
    private void letters(String letters, boolean shift, boolean inset) {
        String[] labels = new String[letters.length()], actions = new String[letters.length()];
        float[] widths = new float[letters.length()]; java.util.Arrays.fill(widths, 1);
        for (int i = 0; i < letters.length(); i++) {
            actions[i] = String.valueOf(letters.charAt(i));
            labels[i] = shift ? actions[i].toUpperCase(java.util.Locale.ROOT) : actions[i];
        }
        if (inset) widths[0] = widths[widths.length - 1] = 1.5f;
        row(labels, actions, widths);
        if (inset) {
            LinearLayout line = (LinearLayout) keys.getChildAt(keys.getChildCount() - 1);
            ((KeyButton)line.getChildAt(0)).extendEdge(true);
            ((KeyButton)line.getChildAt(line.getChildCount() - 1)).extendEdge(false);
        }
    }
    private void t9Keys() {
        syllableKey = null;
        LinearLayout block = new LinearLayout(getContext());
        block.setWeightSum(1f);
        float rail = profile.railFraction();
        syllableDock.setBackground(Ui.shape(function, profile.radius, getContext()));
        block.addView(syllableDock, new GridParams(0, cellHeightPx(), 3, rail));
        LinearLayout main = Ui.column(getContext());
        block.addView(main, new LayoutParams(0, -2, 1f - rail * 2));
        LinearLayout side = Ui.column(getContext());
        block.addView(side, new LayoutParams(0, -2, rail));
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
            b.setAllCaps(true); ((KeyButton) b).hint = action; keys.bind(b, action, false, action);
            b.setTextSize(letterSize);
        } else if (action.length() == 1) keys.bind(b, "", false, "");
        styleKey(b, action);
        LayoutParams params = new GridParams(weighted ? 0 : -1, cellHeightPx(), 1, weighted ? 1 + keys.widthDelta(action) : 0);
        parent.addView(b, params);
    }
    private void renderSyllables(List<String> syllables, String prefix) {
        if (!t9Layout) return;
        String model = prefix + syllables;
        if (model.equals(syllableKey)) return;
        syllableKey = model; syllableRow.removeAllViews(); syllableRail.scrollTo(0, 0);
        int height = Math.max(Ui.dp(getContext(), 42), cellHeightPx() * 3 / 4);
        lockedSyllable.setVisibility(prefix.isEmpty() ? GONE : VISIBLE);
        if (!prefix.isEmpty()) {
            String[] locked = prefix.split("'");
            lockedSyllable.setText(locked[locked.length - 1] + "' ↶");
        }
        for (String syllable : syllables) {
            Button b = small(syllable, "SYLLABLE:" + syllable); b.setContentDescription("拼音 " + syllable);
            b.setAutoSizeTextTypeUniformWithConfiguration(10, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
            syllableRow.addView(b, new LayoutParams(-1, height));
        }
        if (prefix.isEmpty() && syllables.isEmpty()) {
            for (String symbol : new String[]{"？", "！", "、", "："}) {
                syllableRow.addView(small(symbol, symbol), new LayoutParams(-1, height));
            }
        }
    }
    void renderLayout(String mode, boolean t9, boolean shift, String enterLabel, boolean ascii, boolean caps, boolean numeric, int variation) {
        boolean landscape = getResources().getConfiguration().orientation == 2;
        int height = landscape ? Math.round(prefs.height() * 0.72f) : prefs.height();
        boolean calibration = keys.configure(profile.id, landscape, t9 && mode.equals("zh"),
                !privateDisplay && !sensitiveField && (mode.equals("zh") || mode.equals("en")));
        if (calibration) applyKeyboardPadding();
        if (!calibration && this.mode.equals(mode + enterLabel) && lastT9 == t9 && lastAscii == ascii && keyHeight == height && lastNumbers == prefs.numberRow() && numericField == numeric && fieldType == variation) {
            if (mode.equals("en") && (lastShift != shift || lastCaps != caps)) updateCase(keys, shift, caps);
            lastShift = shift; lastCaps = caps; return;
        }
        if (symbolPanel != null) { symbolGroup = symbolPanel.group(); symbolPanel = null; }
        fieldType = variation;
        this.mode = mode + enterLabel; lastT9 = t9; lastShift = shift; lastCaps = caps;
        lastNumbers = prefs.numberRow(); numericField = numeric;
        lastAscii = ascii; lastEnter = enterLabel; keyHeight = height;
        layoutRows = (mode.equals("en") || mode.equals("zh") && !t9) && lastNumbers ? 5 : 4;
        candidatePanel.setLayoutParams(new LayoutParams(-1, cellHeightPx() * layoutRows));
        utilityPanel.setLayoutParams(new LayoutParams(-1, cellHeightPx() * layoutRows));
        stopRepeat(); enterKey = null; keys.clearKeys();
        if (syllableDock.getParent() instanceof LinearLayout) ((LinearLayout) syllableDock.getParent()).removeView(syllableDock);
        boolean chinese = mode.equals("zh");
        chineseLayout = chinese; t9Layout = chinese && t9;
        icon(layout, t9 ? R.drawable.key_nine : profile == KeyboardProfile.IFLYTEK ? R.drawable.key_layout : R.drawable.key_keyboard);
        layout.setText(t9 ? "九宫格" : "全键盘");
        layout.setContentDescription(t9 ? "9 → 26" : "26 → 9");
        if (numeric) {
            numericKeys(enterLabel);
        } else if (mode.equals("number")) {
            // One shared set of column widths keeps zero below five in every preset.
            float[] pad = {.78f, 1.12f, 1.12f, 1.12f, .9f};
            row(new String[]{"+","1","2","3","⌫"}, new String[]{"+","1","2","3","BACKSPACE"}, pad);
            row(new String[]{"-","4","5","6","符"}, new String[]{"-","4","5","6","SYMBOL"}, pad);
            row(new String[]{"/","7","8","9","空格"}, new String[]{"/","7","8","9","SPACE"}, pad);
            row(new String[]{"返回",",","0",".",enterLabel}, new String[]{"BACK_MODE",",","0",".","ENTER"}, pad);
        } else if (mode.equals("symbol")) {
            symbolKeys(ascii, enterLabel);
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
                    new String[]{chinese ? "'":"SHIFT","z","x","c","v","b","n","m","BACKSPACE"},
                    new float[]{profile.thirdSideWeight(),1,1,1,1,1,1,1,profile.thirdSideWeight()});
            if (profile == KeyboardProfile.IFLYTEK) {
                LinearLayout third = (LinearLayout) keys.getChildAt(keys.getChildCount() - 1);
                ((KeyButton)third.getChildAt(0)).innerGutter(false);
                ((KeyButton)third.getChildAt(8)).innerGutter(true);
            }
            bottomRow(chinese, false, enterLabel);
        }
    }
    private void bottomRow(boolean chinese, boolean nine, String enterLabel) {
        String comma = chinese ? "，" : ",", period = chinese ? "。" : ".";
        String[] commands;
        switch (profile) {
            case IFLYTEK: case SOGOU: commands = new String[]{"SYMBOL","NUMBER",comma,"SPACE",period,"LANG","ENTER"}; break;
            case WETYPE: commands = new String[]{"NUMBER",comma,"SPACE","LANG","ENTER"}; break;
            case GBOARD: commands = new String[]{"NUMBER",comma,"LANG","SPACE",period,"ENTER"}; break;
            case SWIFTKEY: commands = new String[]{"NUMBER","LANG",comma,"SPACE",period,"ENTER"}; break;
            default: commands = nine ? new String[]{"NUMBER","LANG","SPACE","ENTER"}
                    : new String[]{"NUMBER","SYMBOL","LANG","SPACE",comma,"ENTER"};
        }
        int fieldVariation = fieldType & android.text.InputType.TYPE_MASK_VARIATION;
        if (fieldVariation == android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                || fieldVariation == android.text.InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS)
            commands = new String[]{"NUMBER","SYMBOL","@","SPACE",".","ENTER"};
        else if (fieldVariation == android.text.InputType.TYPE_TEXT_VARIATION_URI)
            commands = new String[]{"NUMBER","SYMBOL","/","SPACE",".","ENTER"};
        String[] labels = commands.clone(); float[] widths = new float[commands.length];
        for (int i = 0; i < commands.length; i++) {
            widths[i] = 1f;
            switch (commands[i]) {
                case "NUMBER": labels[i] = profile == KeyboardProfile.GBOARD ? "?123" : profile == KeyboardProfile.SWIFTKEY ? "123⁺" : "123"; widths[i] = 1.2f; break;
                case "SYMBOL": labels[i] = "符"; break;
                case "LANG": labels[i] = chinese ? "中/En" : "En/中"; widths[i] = 1.35f; break;
                case "SPACE": labels[i] = "空格"; widths[i] = profile.spaceWeight(); break;
                case "ENTER": labels[i] = enterLabel; widths[i] = profile == KeyboardProfile.WETYPE ? 1.9f : 1.6f; break;
            }
            widths[i] = profile == KeyboardProfile.IFLYTEK && commands.length == 7
                    ? IflyKeyboardMetrics.bottomWeight(commands[i]) : profile.bottomWeight(commands[i], widths[i]);
        }
        row(labels, commands, widths);
    }
    private void updateCase(android.view.ViewGroup group, boolean upper, boolean caps) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View view = group.getChildAt(i);
            if (view instanceof android.view.ViewGroup) { updateCase((android.view.ViewGroup)view, upper, caps); continue; }
            if (!(view instanceof KeyButton)) continue;
            KeyButton key = (KeyButton)view; String action = key.command, label;
            if (action.equals("SHIFT")) {
                label = caps ? "⇪" : upper ? "⇧" : "↑"; key.setTextColor(upper ? accent : ink);
                icon(key, caps ? R.drawable.key_caps : R.drawable.key_shift);
            } else if (action.length() == 1 && action.charAt(0) >= 'a' && action.charAt(0) <= 'z')
                label = upper ? action.toUpperCase(java.util.Locale.ROOT) : action;
            else continue;
            key.setText(label); key.setContentDescription(label);
        }
    }
    void state(String label, boolean privateMode, List<Candidate> candidates, long revision, boolean busy,
               boolean composing, boolean canUndo, List<String> syllables, String prefix, String rawCode) {
        if (!android.text.TextUtils.equals(status.getText(), label)) status.setText(label);
        updateEnterKey(composing, t9Layout && !rawCode.isEmpty() && rawCode.matches("[2-9']+"));
        privacySwitch(privacy);
        literal.setVisibility(composing ? VISIBLE : GONE);
        boolean predicting = !composing && !candidates.isEmpty();
        String clearLabel = predicting ? "×" : "清空", clearDescription = predicting ? "关闭联想" : "清空拼音";
        if (!android.text.TextUtils.equals(clear.getText(), clearLabel)) clear.setText(clearLabel);
        if (!android.text.TextUtils.equals(clear.getContentDescription(), clearDescription)) clear.setContentDescription(clearDescription);
        clear.setVisibility(composing || predicting ? VISIBLE : GONE);
        undo.setVisibility(canUndo ? VISIBLE : GONE);
        // Reserve the same height from the idle Chinese layout through composing
        // and undo, so the editor viewport doesn't jump at the first/last key.
        statusBar.setVisibility(composing || predicting || canUndo || !label.isEmpty() ? VISIBLE : GONE);
        idleUndo.setVisibility(canUndo ? VISIBLE : GONE);
        boolean reportStatus = !composing && !privateMode && candidates.isEmpty() && !label.isEmpty();
        idleStatus.setText(reportStatus ? label : ""); idleStatus.setVisibility(reportStatus ? VISIBLE : GONE);
        boolean clipActive = !prefs.incognito() && (!sensitiveField || prefs.sensitiveClips());
        toolbarClip.setEnabled(clipActive); toolbarClip.setAlpha(clipActive ? 1f : .4f);
        if (footClip != null) { footClip.setEnabled(clipActive); footClip.setAlpha(clipActive ? 1f : .4f); }
        renderSyllables(syllables, prefix);
        if (wordMenu != null && (busy || shownRevision != revision || privateMode)) {
            wordMenu.dismiss(); wordMenu = null;
        }
        expand.setEnabled(!busy && !candidates.isEmpty());
        if (candidates.isEmpty() || (composing && !label.equals(candidateQuery))) expanded = false;
        if (!label.equals(candidateQuery) || shownComposing != composing) {
            candidateQuery = label;
            candidateScroll.scrollTo(0, 0); candidatePanel.scrollTo(0, 0);
        }
        boolean changed = shown != candidates || shownRevision != revision || shownBusy != busy || shownComposing != composing;
        shown = candidates; shownRevision = revision; shownBusy = busy; shownComposing = composing;
        if (changed) {
            candidateGrid.removeAllViews();
            int count = Math.min(12, candidates.size());
            for (int i = 0; i < count; i++) {
                CandidateCell cell = (CandidateCell) candidateRow.getChildAt(i + 1);
                if (cell == null) {
                    cell = new CandidateCell(false, i == 0);
                    candidateRow.addView(cell, new LayoutParams(-2, -1));
                }
                cell.bind(candidates.get(i), revision);
            }
            // Remove references to old words on commit, focus and privacy boundaries.
            for (int i = candidateRow.getChildCount() - 1; i > count; i--)
                candidateRow.removeViewAt(i);
        }
        if (composing && candidates.isEmpty()) {
            if (!android.text.TextUtils.equals(rawChoice.getText(), rawCode)) {
                rawChoice.setText(rawCode); rawChoice.setContentDescription("原样输入 " + rawCode);
            }
            rawChoice.setVisibility(VISIBLE);
        } else {
            rawChoice.setVisibility(GONE);
            if (rawChoice.length() != 0) { rawChoice.setText(""); rawChoice.setContentDescription(null); }
        }
        updateExpanded();
    }

    private final class CandidateCell extends TextView {
        private final boolean detailed, first;
        private Candidate word;
        private long ticket, touchTicket;
        CandidateCell(boolean detailed, boolean first) {
            super(KeyboardView.this.getContext()); this.detailed = detailed; this.first = first;
            setTextSize(detailed ? choiceSize - 3 : choiceSize); setIncludeFontPadding(false);
            setTypeface(first ? Typeface.create(keyFace, Typeface.BOLD) : keyFace);
            setMaxLines(detailed ? 2 : 1); setEllipsize(android.text.TextUtils.TruncateAt.END);
            int pad = Ui.dp(getContext(), detailed ? 5 : profile == KeyboardProfile.SOGOU ? 8 : profile == KeyboardProfile.GBOARD ? 12 : 10);
            setPadding(pad, 0, pad, 0); setGravity(Gravity.CENTER);
            if (!detailed) setMinimumWidth(Math.min(Ui.dp(getContext(), 48), keyboardWidthPx() / 10));
            android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
            int radius = profile == KeyboardProfile.GBOARD ? 20 : profile.radius;
            int fill = detailed ? keyColor : first ? mix(surface, accent, profile == KeyboardProfile.WETYPE ? .06f : .11f) : Color.TRANSPARENT;
            states.addState(new int[]{android.R.attr.state_pressed}, Ui.shape(mix(surface, accent, .26f), radius, getContext()));
            android.graphics.drawable.Drawable normal = Ui.shape(fill, radius, getContext());
            if (!detailed && !first && profile == KeyboardProfile.SWIFTKEY) {
                android.graphics.drawable.LayerDrawable divider = new android.graphics.drawable.LayerDrawable(
                        new android.graphics.drawable.Drawable[]{normal, Ui.shape(mix(surface, ink, .22f), 0, getContext())});
                divider.setLayerGravity(1, Gravity.START | Gravity.CENTER_VERTICAL);
                divider.setLayerSize(1, Ui.dp(getContext(), 1), Ui.dp(getContext(), 16));
                normal = divider;
            }
            states.addState(new int[]{}, normal);
            setBackground(states);
            setSoundEffectsEnabled(false);
            setHapticFeedbackEnabled(false);
            setOnClickListener(v -> {
                if (!current()) return;
                boolean wasExpanded = expanded;
                expanded = false;
                keys.boundary();
                if (actions.pick(word, ticket)) feedback.play("PICK");
                else { expanded = wasExpanded; updateExpanded(); }
            });
            setOnLongClickListener(v -> showWordMenu(this));
        }
        private boolean current() { return !shownBusy && ticket >= 0 && ticket == shownRevision && shown.contains(word); }
        @Override public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) touchTicket = ticket;
            if (action == MotionEvent.ACTION_UP && touchTicket != ticket) {
                MotionEvent cancel = MotionEvent.obtain(event);
                cancel.setAction(MotionEvent.ACTION_CANCEL); super.onTouchEvent(cancel); cancel.recycle();
                return true;
            }
            return super.onTouchEvent(event);
        }
        void bind(Candidate candidate, long revision) {
            if (ticket != revision) { cancelLongPress(); setPressed(false); }
            word = candidate; ticket = revision; setEnabled(revision >= 0);
            if (!detailed) {
                int limit = Math.min(Ui.dp(getContext(), 220), keyboardWidthPx() / 2);
                if (getMaxWidth() != limit) setMaxWidth(limit);
            }
            boolean board = candidate.trend == Candidate.Trend.DOUYIN_BOARD;
            String note = candidate.english ? "英文候选" : board ? (candidate.personal ? "抖音热榜，个人记忆" : "抖音热榜") : candidate.personal ? "个人记忆" : candidate.prediction ? "联想" :
                    !candidate.correction.isEmpty() ? "纠错候选" : candidate.hotword ? "热词" : "候选";
            String label = board ? "热榜 " + candidate.text : candidate.text +
                    (candidate.personal ? " ·" : !candidate.correction.isEmpty() ? " ˇ" : candidate.hotword ? " ·热" : "");
            if (detailed && !candidate.pinyin.isEmpty()) label += "\n" + candidate.pinyin;
            if (!android.text.TextUtils.equals(getText(), label)) {
                if (board || (detailed && !candidate.pinyin.isEmpty())) {
                    android.text.SpannableString caption = new android.text.SpannableString(label);
                    if (board) {
                        caption.setSpan(new android.text.style.RelativeSizeSpan(.70f), 0, 2, 0);
                        caption.setSpan(new android.text.style.ForegroundColorSpan(accent), 0, 2, 0);
                    }
                    if (detailed && !candidate.pinyin.isEmpty()) {
                        int start = label.indexOf('\n') + 1;
                        caption.setSpan(new android.text.style.RelativeSizeSpan(.76f), start, label.length(), 0);
                        caption.setSpan(new android.text.style.ForegroundColorSpan(mix(ink, surface, .3f)), start, label.length(), 0);
                    }
                    setText(caption);
                } else setText(label);
            }
            setTextColor(first || candidate.personal ? accent : ink);
            String desc = candidate.text + "，" + note;
            if (!android.text.TextUtils.equals(getContentDescription(), desc)) setContentDescription(desc);
            setLongClickable(!privateDisplay && prefs.learning() && (candidate.personal || correctable(candidate)));
        }
    }
    private boolean correctable(Candidate word) {
        return !word.correction.isEmpty() && word.text.codePointCount(0, word.text.length()) <= 16;
    }
    private boolean showWordMenu(CandidateCell cell) {
        if (!cell.current() || privateDisplay || !prefs.learning()) return false;
        Candidate word = cell.word; long revision = cell.ticket;
        if (wordMenu != null) wordMenu.dismiss();
        PopupMenu menu = new PopupMenu(getContext(), cell); wordMenu = menu;
        if (correctable(word)) menu.getMenu().add(0, 1, 0, "隐藏这条纠错");
        if (word.personal) menu.getMenu().add(0, 2, 0, "删除个人记忆");
        menu.setOnMenuItemClickListener(entry -> {
            if (privateDisplay || !cell.current() || revision != cell.ticket || word != cell.word) return true;
            if (entry.getItemId() == 1) actions.reject(word, revision); else actions.key("FORGET:" + word.memoryId);
            return true;
        });
        menu.setOnDismissListener(popup -> { if (wordMenu == popup) wordMenu = null; });
        menu.show(); feedback.play("HOLD"); return true;
    }
    private void updateExpanded() {
        boolean showChoices = panel.isEmpty() && (shownComposing || !shown.isEmpty());
        toolbar.setVisibility(showChoices ? GONE : VISIBLE);
        candidateBar.setVisibility(showChoices ? VISIBLE : GONE);
        keys.setVisibility(expanded || !panel.isEmpty() ? GONE : VISIBLE);
        utilityPanel.setVisibility(panel.isEmpty() ? GONE : VISIBLE);
        candidatePanel.setVisibility(expanded && panel.isEmpty() ? VISIBLE : GONE);
        candidateScroll.setVisibility(expanded ? GONE : VISIBLE);
        expandedTitle.setVisibility(expanded ? VISIBLE : GONE);
        icon(expand, expanded ? R.drawable.key_up : R.drawable.key_down);
        String arrow = expanded ? "⌃" : "⌄", description = expanded ? "收起候选" : "展开候选";
        if (!android.text.TextUtils.equals(expand.getText(), arrow)) expand.setText(arrow);
        if (!android.text.TextUtils.equals(expand.getContentDescription(), description)) expand.setContentDescription(description);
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
            CandidateCell view = new CandidateCell(true, i == 0);
            view.bind(c, shownRevision);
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
    private void repeatBackspace() {
        if (heldDelete == null) return;
        keys.boundary();
        int press = deletePress;
        if (actions.repeatDelete(() -> deletePress == press)) feedback.playDeleteRepeat();
        if (heldDelete != null) handler.postDelayed(repeat, 65);
    }
    private void stopRepeat() {
        if (heldDelete == null) return;
        handler.removeCallbacks(repeat);
        heldDelete.setPressed(false);
        heldDelete = null;
        deletePress++;
    }
    private void styleKey(Button button, String action) {
        if (action.equals("SPACE")) button.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(function), Ui.shape(keyColor, profile.radius, getContext()), null));
        if (action.equals("ENTER")) {
            android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
            boolean neutral = profile == KeyboardProfile.IFLYTEK;
            int fill = neutral ? function : enterColor;
            states.addState(new int[]{android.R.attr.state_pressed}, Ui.shape(mix(fill, ink, .2f), profile.radiusFor(action), getContext()));
            states.addState(new int[]{}, Ui.shape(fill, profile.radiusFor(action), getContext()));
            button.setBackground(states); button.setTextColor(neutral ? ink : Color.WHITE);
        }
        KeyButton cap = (KeyButton)button;
        cap.face = button.getBackground();
        cap.updateInsets();
        if (action.equals("BACKSPACE")) icon(button, R.drawable.key_delete);
        if (action.equals("SHIFT")) icon(button, lastCaps ? R.drawable.key_caps : R.drawable.key_shift);
        if (action.equals("SPACE")) {
            icon(button, R.drawable.key_space); button.setTextColor(profile == KeyboardProfile.IFLYTEK ? ink : mix(ink, surface, .45f));
        }
        if (action.equals("ENTER")) { enterKey = (KeyButton)button; updateEnterKey(false, false); }
        if (action.length() > 1 && !action.matches("[2-9]")) button.setTextSize(14);
        if (action.matches("[a-z]")) button.setTextSize(letterSize);
        if (action.matches("[0-9]") && (numericField || mode.startsWith("number"))) button.setTextSize(letterSize + 4);
        if (profile == KeyboardProfile.IFLYTEK) {
            if (action.equals("SYMBOL") || action.equals("NUMBER") || action.equals("'")) button.setTextSize(letterSize - 4);
            if (action.equals("LANG")) {
                android.text.SpannableString label = new android.text.SpannableString(chineseLayout ? "中/英" : "英/中");
                label.setSpan(new android.text.style.RelativeSizeSpan(.62f), 1, label.length(), 0);
                label.setSpan(new android.text.style.ForegroundColorSpan(mix(ink, function, .55f)), 1, label.length(), 0);
                button.setTextSize(letterSize - 3);
                button.setText(label);
            }
        }
    }
    private void updateEnterKey(boolean composing, boolean digits) {
        if (enterKey == null) return;
        String label = composing && chineseLayout ? (digits ? "数字" : "英文") : lastEnter;
        if (!android.text.TextUtils.equals(enterKey.getText(), label)) enterKey.setText(label);
        String description = composing && chineseLayout ? (digits ? "输入原始数字" : "输入原始字母") : label;
        if (!android.text.TextUtils.equals(enterKey.getContentDescription(), description)) enterKey.setContentDescription(description);
        int resource;
        switch (label) {
            case "换行": resource = R.drawable.key_enter; break;
            case "下一项": case "前往": resource = R.drawable.key_next; break;
            case "搜索": resource = R.drawable.key_search; break;
            case "发送": resource = R.drawable.key_send; break;
            case "完成": resource = R.drawable.key_done; break;
            default: resource = 0;
        }
        if (resource != 0) icon(enterKey, resource);
        else if (enterKey.glyph != null) { enterKey.glyph = null; enterKey.iconId = 0; enterKey.invalidate(); }
    }
    /** The entire key cell accepts taps, including the small visual gutter. */
    private final class KeyButton extends Button {
        String hint = "", command = "";
        boolean tile, footerIcon;
        int iconId, edge, glyphTint, gutterOffset; android.graphics.drawable.Drawable glyph;
        private final Paint hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        KeyButton(Context context) { super(context); }
        android.graphics.drawable.Drawable face;
        int innerSide, lastGap = -1, lastInset = -1, lastExtra;
        void extendEdge(boolean left) { edge = left ? -1 : 1; lastGap = -1; updateInsets(); }
        void innerGutter(boolean left) { innerSide = left ? 1 : -1; updateInsets(); }
        private void updateInsets() {
            if (face == null) return;
            int gap = iflyPortrait() ? referencePx(IflyKeyboardMetrics.GAP_X)
                    : measuredPortrait() ? profilePx(profile.portrait.insetX) : Ui.dp(getContext(), profile.horizontalInset());
            if (wideKeycaps && gap > 1) gap = Math.max(1, gap - Ui.dp(getContext(), .65f));
            int inset = iflyPortrait() ? referencePx(IflyKeyboardMetrics.GAP_Y)
                    : measuredPortrait() ? profilePx(profile.portrait.insetY) : Ui.dp(getContext(), profile.verticalInset());
            int extra = innerSide * (iflyPortrait() ? referencePx(17) : Ui.dp(getContext(), 4));
            if (lastGap == gap && lastInset == inset && lastExtra == extra) return;
            lastGap = gap; lastInset = inset; lastExtra = extra;
            int before = Math.max(0, extra), after = Math.max(0, -extra);
            android.graphics.drawable.Drawable skin = new InsetDrawable(face, gap + before, inset, gap + after, inset);
            if (edge != 0) skin = new InsetDrawable(skin, edge < 0 ? 1f/3 : 0f, 0f, edge > 0 ? 1f/3 : 0f, 0f);
            setBackground(skin);
            if (edge != 0) setPadding(edge < 0 ? getWidth()/3 : 0, 0, edge > 0 ? getWidth()/3 : 0, 0);
            else if (extra != 0) setPadding(before, 0, after, 0);
            gutterOffset = extra / 2;
        }
        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            updateInsets();
            super.onMeasure(widthSpec, heightSpec);
        }
        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            super.onSizeChanged(w, h, oldW, oldH);
            if (edge != 0) setPadding(edge < 0 ? w / 3 : 0, 0, edge > 0 ? w / 3 : 0, 0);
        }
        @Override public void onInitializeAccessibilityNodeInfo(android.view.accessibility.AccessibilityNodeInfo node) {
            super.onInitializeAccessibilityNodeInfo(node);
            if ("PRIVATE".equals(command)) {
                node.setCheckable(true);
                node.setChecked(manualPrivacy);
            }
        }
        @Override protected void onDraw(Canvas canvas) {
            if (glyph != null) {
                if (tile && getHeight() < Ui.dp(getContext(), 39)) { super.onDraw(canvas); return; }
                int half = Ui.dp(getContext(), iconId == R.drawable.key_space ? 13 : 10);
                // A single-line TextView with centered gravity may scroll its very wide text layout.
                // Its canvas origin includes that scroll offset, including for icon-only buttons.
                int cx = getScrollX() + getWidth()/2 + gutterOffset, cy = getScrollY() + getHeight()/2;
                if (profile == KeyboardProfile.IFLYTEK && !tile) {
                    if (iconId == R.drawable.key_enter) half = Ui.dp(getContext(), 15);
                    if (iconId == R.drawable.key_delete) half = Ui.dp(getContext(), 12);
                    if (iconId == R.drawable.key_space && getWidth() > Ui.dp(getContext(), 74)) {
                        half = Ui.dp(getContext(), 19);
                        cy += Math.round(getHeight() * .08f);
                    }
                    if (footerIcon) {
                        half = Math.min(getHeight() / 2, referencePx(44));
                        cy = getScrollY() + Math.min(getHeight() - half, referencePx(85));
                    }
                }
                if (tile) {
                    half = Ui.dp(getContext(), 8); cy -= Math.round(getTextSize() * .62f);
                    android.text.TextPaint paint = getPaint(); paint.setColor(getCurrentTextColor());
                    CharSequence caption = android.text.TextUtils.ellipsize(getText(), paint, Math.max(1,getWidth()-Ui.dp(getContext(), 5)), android.text.TextUtils.TruncateAt.END);
                    String line = caption.toString();
                    canvas.drawText(line, cx - paint.measureText(line)/2, getScrollY() + getHeight()/2f + half - (paint.ascent()+paint.descent())/2, paint);
                }
                if (glyphTint != getCurrentTextColor()) { glyphTint = getCurrentTextColor(); glyph.setTint(glyphTint); }
                glyph.setBounds(cx-half,cy-half,cx+half,cy+half);
                glyph.draw(canvas); return;
            }
            boolean letterHint = command.length() == 1 && command.charAt(0) >= 'a' && command.charAt(0) <= 'z';
            int state = canvas.save();
            if (letterHint && iflyPortrait()) canvas.translate(0, referencePx(2));
            super.onDraw(canvas);
            canvas.restoreToCount(state);
            if (hint.isEmpty()) return;
            if (letterHint && !profile.showLetterHints()) return;
            boolean centered = letterHint && (profile == KeyboardProfile.IFLYTEK || profile.centeredHints());
            boolean iflyLetter = letterHint && profile == KeyboardProfile.IFLYTEK;
            hintPaint.setColor(Ui.dark(getContext()) ? 0xffacbbb3 : iflyLetter ? 0xffcccccc : 0xff728079);
            hintPaint.setTextSize(Ui.dp(getContext(), 10));
            hintPaint.setTypeface(Typeface.DEFAULT); hintPaint.setTextAlign(centered ? Paint.Align.CENTER : Paint.Align.RIGHT);
            float x = centered ? (getWidth() + getPaddingLeft() - getPaddingRight()) / 2f
                    : getWidth() - getPaddingRight() - Ui.dp(getContext(), 7);
            float baseline = iflyLetter ? getHeight() / 2f - getTextSize() * .60f : Ui.dp(getContext(), 14);
            if (iflyLetter && iflyPortrait()) baseline -= referencePx(1);
            canvas.drawText(hint, getScrollX() + x, getScrollY() + baseline, hintPaint);
        }
    }
    void closePanel() {
        if (stickerActionsOpen()) actions.cancelStickerRequests();
        keys.cancelPress(); stopRepeat(); panel = ""; stickerGrid = null;
        if (utilityPanel != null) { utilityPanel.removeAllViews(); updateExpanded(); }
        releaseClipboardPanel();
        updatePanelShortcuts();
    }
    boolean hasOpenPanel() { return !panel.isEmpty(); }
    private String panelShortcut() {
        switch (panel) {
            case "stickers": case "sticker_actions": return "emoji";
            case "profiles": case "resize": return "tools";
            default: return panel;
        }
    }
    private void togglePanel(String name) {
        if (name.equals(panelShortcut())) closePanel();
        else showPanel(name);
    }
    private void updatePanelShortcuts() {
        String active = panelShortcut();
        markShortcut(tools, active.equals("tools"), "工具", "收起工具");
        markShortcut(emoji, active.equals("emoji"), "表情", "收起表情");
        markShortcut(edit, active.equals("edit"), "编辑", "收起编辑");
        markShortcut(toolbarClip, active.equals("clipboard"), "打开私人剪贴板", "收起私人剪贴板");
        if (footClip != null) markShortcut(footClip, active.equals("clipboard"), "打开私人剪贴板", "收起私人剪贴板");
    }
    private void markShortcut(Button button, boolean selected, String openLabel, String closeLabel) {
        if (button.isSelected() == selected) return;
        button.setSelected(selected);
        button.setContentDescription(selected ? closeLabel : openLabel);
        int normal = profile == KeyboardProfile.IFLYTEK && !Ui.dark(getContext()) ? 0xff5c5c5c : ink;
        button.setTextColor(selected ? accent : normal);
    }
    void finishTouchSession() { keys.closeSession(); }
    void cancelTouches() {
        keys.cancelPress(); stopRepeat();
        if (stickerActionsOpen()) actions.cancelStickerRequests();
    }
    boolean stickerActionsOpen() { return panel.equals("stickers") || panel.equals("sticker_actions"); }
    PrivateClipboardPanel clipboardPanel() { return clipboard; }
    void openClipboard() { if (clipboard == null) showPanel("clipboard"); }
    private void releaseClipboardPanel() {
        if (clipboard != null) { clipboard = null; actions.clipboardClosed(); }
    }
    private void showPanel(String name) {
        showPanel(name, null);
    }
    private void showPanel(String name, StickerLibrary.Item firstSticker) {
        if (stickerActionsOpen()) actions.cancelStickerRequests();
        keys.cancelPress(); stopRepeat(); expanded = false; panel = name; utilityPanel.removeAllViews();
        stickerGrid = null;
        releaseClipboardPanel();
        LinearLayout heading = new LinearLayout(getContext()); heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.addView(small("返回", "PANEL_BACK"), new LayoutParams(Ui.dp(getContext(), 56), -1));
        String title = name.equals("tools") ? "键盘工具" : name.equals("edit") ? "文本编辑" : name.equals("emoji") ? "表情"
                : name.equals("stickers") ? "我的表情包" : name.equals("profiles") ? "输入习惯" : name.equals("clipboard") ? "私人剪贴板" : "键盘调整";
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
        } else if (name.equals("stickers")) {
            stickerShelf(heading, text, firstSticker);
        } else if (name.equals("emoji")) {
            heading.addView(small("表情包", "STICKERS"), new LayoutParams(Ui.dp(getContext(), 64), -1));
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
            reset.setOnClickListener(v -> { prefs.height(profile.height); prefs.bottomSpace(6); showPanel("resize"); });
            controls.addView(reset, new LayoutParams(-1, Ui.dp(getContext(), 40)));
        }
        updatePanelShortcuts();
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
    private void stickerShelf(LinearLayout heading, TextView title, StickerLibrary.Item first) {
        Context context = getContext();
        StickerGrid grid = new StickerGrid(context);
        stickerGrid = grid;
        String tapHint = actions.inWeChat() ? "GIF 插入当前聊天" : "点按发送 · 长按更多";
        boolean multiple = WeChatShare.supportsBatch(context);
        Button select = small("多选", ""), manage = small("添加 / 管理", "STICKER_MANAGE");
        Button send = small(WeChatShare.Destination.FRIENDS.label, "");
        if (multiple) heading.addView(select, new LayoutParams(Ui.dp(context, 48), -1));
        heading.addView(manage, new LayoutParams(Ui.dp(context, 88), -1));
        heading.addView(send, new LayoutParams(Ui.dp(context, 92), -1));
        utilityPanel.addView(grid, new LayoutParams(-1, 0, 1));
        Runnable update = () -> {
            boolean picking = grid.managing();
            int count = grid.selectionCount();
            title.setText(picking ? "已选 "+count+"/"+WeChatShare.FRIENDS_LIMIT : grid.getCount()==0 ? "从右侧添加表情" : tapHint);
            select.setText(picking ? "取消" : "多选");
            select.setContentDescription(select.getText());
            select.setEnabled(picking || grid.getCount()>0);
            send.setVisibility(picking ? VISIBLE : GONE);
            send.setEnabled(count>0 && grid.getCount()>0);
            manage.setVisibility(picking ? GONE : VISIBLE);
        };
        java.util.function.Consumer<StickerLibrary.Item> toggle = item -> {
            if (grid.selectionCount()>=WeChatShare.FRIENDS_LIMIT && !grid.isSelected(item.id)) {
                Toast.makeText(context,"微信每次最多发 "+WeChatShare.FRIENDS_LIMIT+" 张",Toast.LENGTH_SHORT).show();
                return;
            }
            grid.toggle(item.id);
            update.run();
        };
        grid.setItemActions(item -> {
            if (grid.managing()) toggle.accept(item); else actions.key("STICKER_TAP:"+item.id);
        }, item -> {
            if (grid.managing()) toggle.accept(item); else showStickerActions(item, StickerActions.MORE);
        });
        select.setOnClickListener(v -> {
            actions.cancelStickerRequests(); grid.setManaging(!grid.managing()); update.run();
        });
        send.setOnClickListener(v -> actions.key(WeChatShare.BATCH_COMMAND+String.join(",",grid.snapshot(false))));
        if (multiple && first!=null) { grid.setManaging(true); grid.toggle(first.id); }
        update.run();
        StickerFolder.refresh(context,()->{});
        grid.reload(n -> { update.run(); if (n<0) title.setText("暂时无法打开"); });
    }
    void shareSelectedStickers(String ids) {
        if (!panel.equals("stickers") || stickerGrid==null || !stickerGrid.managing()
                || ids.isEmpty() || !ids.equals(String.join(",",stickerGrid.snapshot(false)))) return;
        if (WeChatShare.openFriends(getContext(),stickerGrid.selectedItems())) closePanel();
        else Toast.makeText(getContext(),"当前微信无法接收这组图片，已保留选择",Toast.LENGTH_SHORT).show();
    }
    void stickerInserted() {
        if (panel.equals("sticker_actions")) showPanel("stickers");
    }
    enum StickerActions { MORE, INSERT_DECLINED, GIF_DECLINED }
    void showStickerActions(StickerLibrary.Item item, StickerActions reason) {
        if (!panel.equals("stickers") && !panel.equals("sticker_actions")) return;
        actions.cancelStickerRequests();
        stickerGrid = null;
        panel = "sticker_actions";
        utilityPanel.removeAllViews();
        LinearLayout heading = new LinearLayout(getContext());
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.addView(small("返回", "STICKERS"), new LayoutParams(Ui.dp(getContext(), 56), -1));
        String title = item.name;
        if (reason == StickerActions.GIF_DECLINED) title = "当前聊天未接收 GIF 原件";
        if (reason == StickerActions.INSERT_DECLINED) title = "此输入框未接收，可选择分享";
        TextView name = Ui.text(getContext(), title, 14, ink, true);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        heading.addView(name, new LayoutParams(0, -2, 1));
        if (WeChatShare.supportsBatch(getContext())) {
            Button select = small("多选", "");
            heading.addView(select, new LayoutParams(Ui.dp(getContext(), 48), -1));
            select.setOnClickListener(v -> showPanel("stickers", item));
        }
        utilityPanel.addView(heading, new LayoutParams(-1, Ui.dp(getContext(), 38)));
        java.util.EnumSet<WeChatShare.Destination> targets = WeChatShare.available(getContext(), item.mime);
        if (!targets.isEmpty()) {
            String[] labels = new String[targets.size()], commands = new String[targets.size()];
            int i = 0;
            for (WeChatShare.Destination destination : targets) {
                labels[i] = destination.label;
                commands[i++] = destination.command + item.id;
            }
            stickerActionRow(labels, commands);
        }
        if (reason == StickerActions.INSERT_DECLINED) {
            stickerActionRow(new String[]{"按图片分享", "发送原文件"},
                    new String[]{"STICKER_SHARE:" + item.id, "STICKER_SEND:" + item.id});
        } else {
            String insert = reason == StickerActions.GIF_DECLINED ? "按图片插入" : "插入输入框";
            stickerActionRow(new String[]{insert, "按图片分享", "发送原文件"},
                    new String[]{"STICKER_INSERT:" + item.id, "STICKER_SHARE:" + item.id, "STICKER_SEND:" + item.id});
        }
        utilityPanel.addView(StickerGrid.preview(getContext(), item), new LayoutParams(-1, 0, 1));
    }
    private void stickerActionRow(String[] labels, String[] commands) {
        panelRow(labels, commands);
        utilityPanel.getChildAt(utilityPanel.getChildCount()-1).setLayoutParams(new LayoutParams(-1, Ui.dp(getContext(), 48)));
    }
    private void panelRow(String[] labels, String[] commands) {
        LinearLayout row = new LinearLayout(getContext());
        for (int i = 0; i < labels.length; i++) {
            Button button = button(labels[i], commands[i], false);
            styleKey(button, commands[i]);
            if (panel.equals("tools")) {
                int image = toolIcon(commands[i]);
                if (image != 0) { ((KeyButton)button).tile = true; icon(button, image); button.setTextSize(12); }
            }
            if (commands[i].equals("PRIVATE")) privacySwitch(button);
            if (privateDisplay && commands[i].equals("MEMORY") || commands[i].startsWith("CLIP_") && (prefs.incognito() || sensitiveField && !prefs.sensitiveClips())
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
    private int toolIcon(String action) {
        switch (action) {
            case "LAYOUT": return R.drawable.key_keyboard;
            case "PRIVATE": return R.drawable.key_privacy;
            case "RESIZE": return R.drawable.key_size;
            case "HAND:full": return R.drawable.key_hand;
            case "HAND:left": return R.drawable.key_left;
            case "HAND:right": return R.drawable.key_right;
            case "PROFILES": return R.drawable.key_profile;
            case "OPEN_SYMBOLS": return R.drawable.key_symbols;
            case "EMOJI": return R.drawable.key_smile;
            case "EDIT": return R.drawable.key_edit;
            case "CLIP_OPEN": return R.drawable.key_clip;
            case "MEMORY": return R.drawable.key_bookmark;
            case "SETTINGS": return R.drawable.key_sliders;
            case "HOME": return R.drawable.key_home;
            default: return 0;
        }
    }
    @Override protected void onDetachedFromWindow() {
        if (stickerActionsOpen()) actions.cancelStickerRequests();
        if (previewInOverlay) { getOverlay().remove(preview); previewInOverlay = false; preview.setText(""); }
        stopRepeat(); if (clipboard != null) closePanel();
        feedback.release();
        if (wordMenu != null) wordMenu.dismiss(); super.onDetachedFromWindow();
    }
}
