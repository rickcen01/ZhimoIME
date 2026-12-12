package dev.zhimo.ime;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import dev.zhimo.ime.core.Candidate;
import java.util.Collections;

/** Resize one existing keyboard, as a split-window IME host does, without restarting its editor. */
final class WindowGeometryChecks {
    private static final KeyboardView.Actions actions = new KeyboardView.Actions() {
        public void key(String key) {}
        public boolean pick(Candidate word, long revision) { return false; }
        public void reject(Candidate word, long revision) {}
        public void clipboardClosed() {}
        public boolean repeatDelete(java.util.function.BooleanSupplier stillHeld) { return true; }
        public void cancelStickerRequests() {}
        public boolean inWeChat() { return false; }
    };

    static void run(Context target) {
        Configuration config = new Configuration(target.getResources().getConfiguration());
        config.orientation = Configuration.ORIENTATION_PORTRAIT;
        Context context = new ContextThemeWrapper(target.createConfigurationContext(config), android.R.style.Theme_Material_Light_NoActionBar) {
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return target.getSharedPreferences("qa.window." + name, mode);
            }
        };
        Prefs prefs = new Prefs(context);
        prefs.data.edit().clear().putBoolean("haptic", false).putBoolean("sound", false).commit();
        for (KeyboardProfile profile : KeyboardProfile.values()) {
            prefs.applyProfile(profile); prefs.hand("full");
            KeyboardView board = new KeyboardView(context, actions);
            board.renderLayout("zh", false, false, "换行", false, false, false, 1);
            String letter = profile.uppercase ? "Q" : "q";
            View q = require(board, letter);
            int wide = 0, narrow = 0;
            for (int width : new int[]{400, 320, 280, 400}) {
                measure(board, width);
                float ratio = profile == KeyboardProfile.IFLYTEK ? 181f / 1200 : profile.referenceRowRatio();
                int expected = ratio == 0 ? Ui.dp(context, prefs.height() + profile.rowExtraDp())
                        : Math.round(Ui.dp(context, Math.max(320, width)) * ratio);
                check(require(board, letter) == q && Math.abs(q.getHeight() - expected) <= 1, profile + " window " + width);
                if (width == 400) wide = q.getWidth();
                if (width == 320) narrow = q.getWidth();
            }
            int pitch = q.getHeight();
            prefs.hand("left");
            board.renderLayout("zh", false, false, "换行", false, false, false, 1);
            measure(board, 400);
            // A different hand selects a separate calibration and may replace the keys.
            // Compare the live Q with the full-width height measured before that swap.
            q = require(board, letter);
            check(q.getWidth() < wide && q.getWidth() >= narrow && q.getHeight() == pitch, profile + " one-hand pitch");
        }

        prefs.applyProfile(KeyboardProfile.IFLYTEK); prefs.hand("full");
        // Existing installations could pin the old menu to the left edge.
        prefs.put(KeyboardProfile.IFLYTEK.setting("candidateToolsLeft"), true);
        KeyboardView board = new KeyboardView(context, actions);
        board.renderLayout("zh", false, false, "换行", false, false, false, 1);
        Candidate word = new Candidate("你好", "ni'hao", 5);
        board.state("n", false, Collections.emptyList(), -1, true, true, false,
                Collections.emptyList(), "", "n");
        require(board, "原样输入 n"); noCandidateShortcuts(board);
        board.state("nihao", false, Collections.singletonList(word), -1, true, true, false,
                Collections.emptyList(), "", "nihao");
        check(!require(board, "你好，候选").isEnabled(), "stale cell while waiting for the next revision");
        noCandidateShortcuts(board);
        board.state("nihao", false, Collections.singletonList(word), 1, false, true, false,
                Collections.emptyList(), "", "nihao");
        measure(board, 400);
        noCandidateShortcuts(board);
        require(board, "展开候选").performClick(); measure(board, 320);
        require(board, "收起候选").performClick();
        require(board, "输入原始字母"); require(board, "你好，候选");
        board.state("联想", false, Collections.singletonList(word.predicted()), 2, false, false, true,
                Collections.emptyList(), "", "");
        require(board, "关闭联想"); noCandidateShortcuts(board);
        board.state("", false, Collections.emptyList(), 2, false, false, false, Collections.emptyList(), "", "");
        require(board, "开启隐身");
        require(board, "工具").performClick();
        View openPanel = require(board, "返回"); measure(board, 400);
        check(openPanel == require(board, "返回"), "open panel survives resize");
        board.closePanel();

        board.renderLayout("symbol", false, false, "换行", false, false, false, 1);
        measure(board, 400);
        require(board, "数学符号").performClick();
        require(board, "下一页符号").performClick();
        String anchor = SymbolCatalog.symbols("数学", false).get(18);
        measure(board, 320); require(board, anchor);
        check(require(board, "数学符号").isSelected() && require(board, "上一页符号").isEnabled(), "symbol category and page anchor");
        prefs.data.edit().clear().commit();
    }

    private static void measure(KeyboardView board, int dpWidth) {
        int width = Ui.dp(board.getContext(), dpWidth);
        board.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        board.layout(0, 0, width, board.getMeasuredHeight());
    }
    private static void noCandidateShortcuts(KeyboardView board) {
        for (String label : new String[]{"工具", "键盘工具", "开启隐身", "关闭隐身"})
            check(find(board, label) == null, "unexpected shortcut in candidate strip: " + label);
    }
    private static View require(View root, String label) {
        View found = find(root, label);
        if (found == null) throw new AssertionError("Missing " + label);
        return found;
    }
    private static View find(View view, String label) {
        if (view.getVisibility() != View.VISIBLE) return null;
        if (label.contentEquals(view.getContentDescription() == null ? "" : view.getContentDescription())
                || view instanceof TextView && label.contentEquals(((TextView)view).getText())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = find(group.getChildAt(i), label);
                if (found != null) return found;
            }
        }
        return null;
    }
    private static void check(boolean condition, String what) { if (!condition) throw new AssertionError(what); }
}
