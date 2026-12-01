package dev.zhimo.ime;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.view.accessibility.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

/** Exercises the real IME through Android's event dispatcher in a separate QA process. */
public final class UiSmokeInstrumentation extends Instrumentation {
    private Activity editor;
    private String mode, publicCode, publicTitle;
    private final List<String> passed = new ArrayList<>();
    @Override public void onCreate(Bundle args) { super.onCreate(args); mode = args == null ? "" : args.getString("mode", ""); publicCode = args == null ? "" : args.getString("code", ""); publicTitle = args == null ? "" : args.getString("title", ""); start(); }
    private void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name); passed.add(name);
        Bundle status = new Bundle(); status.putString("stream", "PASS " + name + "\n"); sendStatus(0, status);
    }
    @Override public void onStart() {
        Bundle report = new Bundle();
        try {
            AccessibilityServiceInfo info = getUiAutomation().getServiceInfo();
            info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS | AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
            getUiAutomation().setServiceInfo(info);
            editor = startActivitySync(new Intent().setClassName("dev.zhimo.ime.test", "dev.zhimo.ime.TestEditorActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            if (mode.equals("hot-fetch") || mode.equals("hot-enable") || mode.equals("hot-disable")) {
                getContext().startActivity(new Intent().setClassName("dev.zhimo.ime", "dev.zhimo.ime.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                waitNode("开始使用"); swipe(540, 1750, 540, 600); click("热词词库与更新"); click("联网更新抖音热词");
                waitNode("立即下载并应用");
                if (!mode.equals("hot-fetch")) {
                    boolean wanted = mode.equals("hot-enable");
                    if (waitNode("约每 6 小时自动更新").isChecked() != wanted) click("约每 6 小时自动更新");
                    check(waitNode("约每 6 小时自动更新").isChecked() == wanted, "scheduler preference applied");
                    click("返回键盘设置"); report.putString("stream","PASS scheduler setting"); finish(-1,report); return;
                }
                click("立即下载并应用"); waitNode("已更新本机热词"); capture("hotwords-updated");
                report.putString("stream","PASS live public board downloaded by companion and installed by IME\n"); finish(-1,report); return;
            }
            if (mode.equals("hot-input")) {
                focus(101); type(publicCode); click(publicTitle + "，热词"); waitText(101, publicTitle);
                report.putString("stream","PASS downloaded hotword commits in a real editor\n"); finish(-1,report); return;
            }
            if (mode.equals("cursor")) {
                focus(101);
                for (int i = 0; i < 15; i++) {
                    reset(101); type("nihao"); key(KeyEvent.KEYCODE_SPACE); waitText(101, "你好");
                    type("beijing"); waitText(101,"你好beijing"); runOnMainSync(() -> ((EditText)editor.findViewById(101)).setSelection(0));
                    SystemClock.sleep(80 + (i % 4) * 20); type("xiexie"); key(KeyEvent.KEYCODE_SPACE); waitText(101,"谢谢你好beijing");
                }
                report.putString("stream", "PASS 15 external cursor transitions"); finish(-1,report); return;
            }
            if (mode.equals("undo")) {
                focus(101); type("nihoa"); waitNode("你好，纠错候选"); click("展开候选"); click("你好 ˇ\nni'hao"); waitText(101, "你好");
                click("撤销选词"); waitText(101, "nihoa"); check(true, "focused undo regression");
                report.putString("stream", "PASS focused undo regression\n"); finish(-1, report); return;
            }
            focus(101);
            int idleKeyTop = bounds("q").top;
            int idleToolbarCenter = bounds("知墨").centerY();
            type("nihao"); waitNode("你好，候选"); capture("keyboard-pinyin");
            check(bounds("q").top == idleKeyTop, "composition does not move the QWERTY key row");
            check(Math.abs(bounds("键盘工具").centerY() - idleToolbarCenter) <= 1,
                    "candidate toolbar keeps its vertical position when composition starts");
            key(KeyEvent.KEYCODE_SPACE); waitText(101, "你好"); check(text(101).equals("你好"), "full pinyin commits Chinese");
            type("zhongguo"); key(KeyEvent.KEYCODE_SPACE); waitText(101, "你好中国");
            check(text(101).equals("你好中国"), "rapid space uses current candidate");
            String continuous = "你好中国";
            for (int burst = 0; burst < 8; burst++) {
                type("nihao"); sendKeyDownUpSync(KeyEvent.KEYCODE_COMMA); type("shijie"); sendKeyDownUpSync(KeyEvent.KEYCODE_SPACE);
                continuous += "你好,世界"; waitText(101, continuous);
            }
            check(text(101).equals(continuous), "typing ahead preserves punctuation and commit boundaries (8 bursts)");
            type("beijing"); runOnMainSync(() -> ((EditText) editor.findViewById(101)).setSelection(0)); SystemClock.sleep(150);
            type("xiexie"); key(KeyEvent.KEYCODE_SPACE); waitText(101, "谢谢" + continuous + "beijing");
            check(text(101).startsWith("谢谢"), "external cursor move cancels old composition");
            type("nihaoshijie"); focus(102); type("xiexie"); key(KeyEvent.KEYCODE_SPACE); waitText(102, "谢谢");
            check(text(102).equals("谢谢"), "focus change rejects stale commit");
            focus(103); waitNode("隐身 ✓"); type("abc"); key(KeyEvent.KEYCODE_SPACE);
            key(KeyEvent.KEYCODE_DEL); key(KeyEvent.KEYCODE_DEL);
            waitText(103, "ab");
            check(text(103).equals("ab"), "password uses direct ASCII and deletion");
            check(find("你好，个人记忆") == null, "password hides personal candidates");
            focus(104); type("shurufa"); key(KeyEvent.KEYCODE_SPACE); waitText(104, "输入法");
            check(text(104).equals("输入法") && find("隐身 ✓") != null, "no-learning flag retains public Chinese input");
            focus(105); type("beijing"); click("搜索"); waitText(105, "北京");
            AtomicReference<String> hint = new AtomicReference<>(); runOnMainSync(() -> hint.set(((EditText) editor.findViewById(105)).getHint().toString()));
            check(hint.get().equals("搜索动作已收到"), "enter dispatches search action");
            focus(106); click("1"); click("2"); click("3");
            check(text(106).equals("123"), "numeric keypad commits numbers");
            focus(102); switchLayout("26 → 9");
            check(Math.abs(bounds("abc").centerX() - bounds("jkl").centerX()) <= 1
                    && Math.abs(bounds("jkl").centerX() - bounds("tuv").centerX()) <= 1,
                    "T9 centre column is vertically aligned");
            check(Math.abs(bounds("def").centerX() - bounds("mno").centerX()) <= 1
                    && Math.abs(bounds("mno").centerX() - bounds("wxyz").centerX()) <= 1,
                    "T9 right letter column is vertically aligned");
            click("mno"); click("ghi"); click("ghi"); click("abc"); click("mno");
            waitNode("你好，个人记忆"); capture("keyboard-t9"); click("空格或选择首候选"); waitText(102, "谢谢你好");
            check(text(102).equals("谢谢你好"), "T9 touchscreen sequence commits Chinese");
            switchLayout("9 → 26"); click("隐身"); waitNode("隐身 ✓"); type("ceshi"); key(KeyEvent.KEYCODE_SPACE); waitText(102, "谢谢你好测试");
            check(text(102).equals("谢谢你好测试"), "manual incognito keeps typing usable"); click("隐身 ✓");
            click("符"); click("😊"); waitText(102, "谢谢你好测试😊");
            click("删除"); waitText(102, "谢谢你好测试");
            check(text(102).equals("谢谢你好测试"), "emoji deleted without broken surrogate"); click("返回");
            reset(101); type("nihoa"); waitNode("你好，纠错候选"); click("展开候选");
            waitNode("你好 ˇ\nni'hao"); capture("keyboard-expanded"); click("你好 ˇ\nni'hao"); waitText(101, "你好");
            check(text(101).equals("你好"), "expanded correction candidate consumes transposed input");
            click("撤销选词"); waitText(101, "nihoa"); waitNode("你好，纠错候选");
            check(text(101).equals("nihoa"), "undo restores original mistyped composition"); click("清空拼音"); waitText(101, "");
            type("nihap"); waitNode("你好，纠错候选"); longClick("你好，纠错候选"); waitNode("隐藏这条纠错");
            check(text(101).equals("nihap"), "long press opens actions without committing the candidate");
            click("隐藏这条纠错"); waitGone("你好，纠错候选");
            check(find("你好，纠错候选") == null, "long press rejects one correction without committing it");
            click("原样上屏"); waitText(101, "nihap"); check(text(101).equals("nihap"), "literal key commits original letters");
            reset(101); type("nihaoshijie"); click("展开候选"); click("你好，候选"); waitText(101, "你好shijie");
            key(KeyEvent.KEYCODE_SPACE); waitText(101, "你好世界");
            check(text(101).equals("你好世界"), "partial candidate selection preserves remaining pinyin");
            reset(101); type("nihaoshijie"); waitNode("你好世界，个人记忆"); key(KeyEvent.KEYCODE_SPACE); waitText(101, "你好世界");
            check(text(101).equals("你好世界"), "assembled phrase is recalled as local memory");
            reset(101); switchLayout("26 → 9"); type("9426"); click("拼音 xi"); waitNode("西安，候选");
            click("撤销音节"); waitNode("拼音 xian"); click("拼音 xi");
            capture("keyboard-t9-locked"); click("西安，候选"); waitText(101, "西安");
            check(text(101).equals("西安"), "T9 syllable choice and unlock resolve xian ambiguity");
            click("撤销选词"); waitText(101, "9426"); waitNode("xi' ↶");
            check(find("xi' ↶") != null, "undo restores T9 digits and locked syllable");
            click("清空拼音"); waitText(101, ""); type("64426"); click("拼音 ni"); click("拼音 hao");
            key(KeyEvent.KEYCODE_SPACE); waitText(101, "你好");
            check(text(101).equals("你好"), "T9 with all syllables confirmed commits without leftover digits");
            AccessibilityNodeInfo prediction = waitDescription("，联想"); String predicted = prediction.getContentDescription().toString().replace("，联想", "");
            prediction.performAction(AccessibilityNodeInfo.ACTION_CLICK); waitText(101, "你好" + predicted);
            check(text(101).equals("你好" + predicted), "session next-word prediction commits without raw input");
            focus(102); check(description("，联想") == null, "focus change clears previous session predictions");
            switchLayout("9 → 26"); reset(101);
            int defaultLeft = bounds("q").left;
            click("工具"); click("右手键盘");
            check(bounds("q").left > defaultLeft, "right-hand layout shifts keys toward the right");
            click("工具"); click("双手键盘");
            check(bounds("q").left == defaultLeft, "full-width layout restores the original key position");
            click("，"); waitText(101, "，");
            longClick("，"); waitText(101, "，。");
            check(text(101).equals("，。"), "comma tap and period long press remain reachable");
            reset(101); click("中/En");
            longClick("q"); waitText(101, "1"); check(text(101).equals("1"), "long-press top-row letter enters digit");
            reset(101); type("abcdef"); waitText(101, "abcdef");
            android.graphics.Rect space = new android.graphics.Rect(); waitNode("空格或选择首候选").getBoundsInScreen(space);
            drag(space.centerX(), space.centerY(), space.centerX() - 145, space.centerY());
            AtomicReference<Integer> cursor = new AtomicReference<>(); runOnMainSync(() -> cursor.set(((EditText) editor.findViewById(101)).getSelectionStart()));
            check(text(101).equals("abcdef") && cursor.get() < 6 && cursor.get() >= 0, "space drag moves cursor without inserting a space");
            type("z"); waitText(101, "abcdef".substring(0, cursor.get()) + "z" + "abcdef".substring(cursor.get()));
            reset(101); type("abc"); sendKeyDownUpSync(KeyEvent.KEYCODE_DEL); type("z"); waitText(101, "abz");
            check(text(101).equals("abz"), "asynchronous deletion preserves following key order");
            focus(103); click("符"); click("!"); waitText(103, "ab!");
            check(text(103).equals("ab!"), "password symbol panel enters ASCII punctuation");
            focus(101); click("En/中");
            reset(101); type("xi'an"); waitNode("西安，候选"); click("西安，候选"); waitText(101, "西安");
            reset(101); type("xi'an"); waitNode("西安，个人记忆"); longClick("西安，个人记忆"); click("删除个人记忆"); waitNode("西安，候选");
            check(find("西安，个人记忆") == null, "long-press personal candidate forgets preference"); click("清空拼音");
            click("知墨"); waitNode("开始使用"); capture("home");
            // MainActivity's public entry is exercised; no test-only API is added to production.
            swipe(540, 1730, 540, 630); click("打开我的记忆库  →"); waitNode("我的记忆库");
            waitNode("你好"); check(find("你好") != null, "learned words visible in memory manager");
            click("+  添加常用语"); setText("拼音或缩写，例如 zhimo", "changyong");
            setText("常用语，例如 知墨输入法", "知墨手动常用语"); click("保存"); waitNode("★  知墨手动常用语");
            check(find("★  知墨手动常用语") != null, "manual phrase can be added in UI");
            click("取消置顶"); waitNode("知墨手动常用语");
            check(find("★  知墨手动常用语") == null, "memory pin can be changed in UI");
            click("删除"); waitGone("知墨手动常用语"); check(find("知墨手动常用语") == null, "manual phrase can be deleted in UI");
            report.putString("stream", "PASS " + passed.size() + " IME/UI scenarios\n" + String.join("\n", passed) + "\n");
            finish(-1, report);
        } catch (Throwable error) {
            capture("qa-failure"); report.putString("stream", "FAIL " + error + "\nPassed: " + String.join(", ", passed) + "\n" + dump()); finish(1, report);
        }
    }
    private android.graphics.Rect bounds(String label) {
        android.graphics.Rect result = new android.graphics.Rect();
        waitNode(label).getBoundsInScreen(result);
        return result;
    }
    private void switchLayout(String label) {
        if (find(label) == null) click("键盘工具");
        click(label);
    }
    private void focus(int id) {
        waitForIdleSync();
        for (int attempt = 0; attempt < 40; attempt++) {
            runOnMainSync(() -> {
                EditText field = editor.findViewById(id); field.requestFocus();
                ((InputMethodManager) editor.getSystemService(Context.INPUT_METHOD_SERVICE)).showSoftInput(field, InputMethodManager.SHOW_IMPLICIT);
            });
            SystemClock.sleep(160);
            if (find("知墨") != null || find("键盘工具") != null) return;
        }
        throw new AssertionError("Keyboard did not open for field " + id);
    }
    private void reset(int id) {
        runOnMainSync(() -> {
            EditText field = editor.findViewById(id); field.setText(""); field.requestFocus();
            ((InputMethodManager) editor.getSystemService(Context.INPUT_METHOD_SERVICE)).restartInput(field);
        });
        focus(id); waitText(id, "");
    }
    private String text(int id) {
        AtomicReference<String> value = new AtomicReference<>(); runOnMainSync(() -> value.set(((EditText) editor.findViewById(id)).getText().toString())); return value.get();
    }
    private void waitText(int id, String expected) {
        for (int i = 0; i < 60; i++) { if (text(id).equals(expected)) return; SystemClock.sleep(50); }
        throw new AssertionError("Expected field " + id + " = " + expected + ", got " + text(id));
    }
    private void type(String text) { sendStringSync(text); }
    private void key(int code) { sendKeyDownUpSync(code); SystemClock.sleep(80); }
    private AccessibilityNodeInfo find(String label) {
        for (AccessibilityWindowInfo w : getUiAutomation().getWindows()) {
            AccessibilityNodeInfo match = walk(w.getRoot(), label); if (match != null) return match;
        }
        return null;
    }
    private AccessibilityNodeInfo walk(AccessibilityNodeInfo node, String label) {
        if (node == null) return null;
        // API 26 can retain old IME children after the editor/action changes.
        // Re-query the live view instead of acting on a cached key label.
        if (!node.refresh()) return null;
        if (label.contentEquals(node.getText() == null ? "" : node.getText())
                || label.contentEquals(node.getContentDescription() == null ? "" : node.getContentDescription())) return node;
        for (int i = 0; i < node.getChildCount(); i++) { AccessibilityNodeInfo match = walk(node.getChild(i), label); if (match != null) return match; }
        return null;
    }
    private AccessibilityNodeInfo waitNode(String label) {
        for (int i = 0; i < 80; i++) { AccessibilityNodeInfo node = find(label); if (node != null) return node; SystemClock.sleep(75); }
        throw new AssertionError("Missing UI: " + label);
    }
    private void click(String label) {
        AccessibilityNodeInfo node = waitNode(label);
        node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId());
        if (!node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) throw new AssertionError("Not clickable: " + label);
        SystemClock.sleep(140);
    }
    private void longClick(String label) {
        if (!waitNode(label).performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) throw new AssertionError("Not long-clickable: " + label);
        SystemClock.sleep(200);
    }
    private void waitGone(String label) {
        for (int i = 0; i < 80; i++) { if (find(label) == null) return; SystemClock.sleep(75); }
        throw new AssertionError("UI did not disappear: " + label);
    }
    private AccessibilityNodeInfo description(String suffix) {
        for (AccessibilityWindowInfo w : getUiAutomation().getWindows()) { AccessibilityNodeInfo n = description(w.getRoot(), suffix); if (n != null) return n; }
        return null;
    }
    private AccessibilityNodeInfo description(AccessibilityNodeInfo n, String suffix) {
        if (n == null || !n.refresh()) return null;
        if (n.isVisibleToUser() && n.getContentDescription() != null && n.getContentDescription().toString().endsWith(suffix)) return n;
        for (int i = 0; i < n.getChildCount(); i++) { AccessibilityNodeInfo found = description(n.getChild(i), suffix); if (found != null) return found; }
        return null;
    }
    private AccessibilityNodeInfo waitDescription(String suffix) {
        for (int i = 0; i < 80; i++) { AccessibilityNodeInfo n = description(suffix); if (n != null) return n; SystemClock.sleep(75); }
        throw new AssertionError("Missing description suffix: " + suffix);
    }
    private void setText(String label, String value) {
        Bundle arguments = new Bundle(); arguments.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value);
        if (!waitNode(label).performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)) throw new AssertionError("Cannot edit " + label);
        SystemClock.sleep(80);
    }
    private void swipe(int x, int y1, int ignored, int y2) {
        drag(x, y1, x, y2);
    }
    private void drag(int x1, int y1, int x2, int y2) {
        long now = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x1, y1, 0); down.setSource(InputDevice.SOURCE_TOUCHSCREEN); getUiAutomation().injectInputEvent(down, true); down.recycle();
        for (int i = 1; i <= 12; i++) {
            SystemClock.sleep(25); MotionEvent move = MotionEvent.obtain(now, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, x1 + (x2-x1)*i/12, y1 + (y2-y1)*i/12, 0);
            move.setSource(InputDevice.SOURCE_TOUCHSCREEN); getUiAutomation().injectInputEvent(move, true); move.recycle();
        }
        MotionEvent up = MotionEvent.obtain(now, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x2, y2, 0); up.setSource(InputDevice.SOURCE_TOUCHSCREEN); getUiAutomation().injectInputEvent(up, true); up.recycle(); SystemClock.sleep(300);
    }
    private void capture(String name) {
        try {
            android.graphics.Bitmap bitmap = getUiAutomation().takeScreenshot(); if (bitmap == null) return;
            File dir = getContext().getExternalFilesDir(null); if (dir == null) return;
            try (OutputStream out = new FileOutputStream(new File(dir, name + ".png"))) { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out); }
            bitmap.recycle();
        } catch (Exception ignored) {}
    }
    private String dump() {
        StringBuilder out = new StringBuilder();
        for (AccessibilityWindowInfo w : getUiAutomation().getWindows()) collect(w.getRoot(), out);
        return out.toString();
    }
    private void collect(AccessibilityNodeInfo n, StringBuilder out) {
        if (n == null || out.length() > 12000) return;
        if (n.getText() != null) out.append(n.getText()).append(" | ");
        for (int i = 0; i < n.getChildCount(); i++) collect(n.getChild(i), out);
    }
}
