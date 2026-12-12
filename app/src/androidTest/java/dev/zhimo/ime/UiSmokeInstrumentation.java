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
    private String mode, publicCode;
    private final List<String> passed = new ArrayList<>();
    @Override public void onCreate(Bundle args) { super.onCreate(args); mode = args == null ? "" : args.getString("mode", ""); publicCode = args == null ? "" : args.getString("code", ""); start(); }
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
            if (mode.equals("english-touch")) {
                englishTouch();
                report.putString("stream", "PASS " + passed.size() + " English and adaptive typing checks");
                finish(-1, report); return;
            }
            if (mode.startsWith("feedback-choice-")) {
                // Keep the guest mixer awake so that a silent negative has actual
                // zero-valued PCM packets, even before the IME's first audible key.
                android.media.AudioTrack clock = silentMixerTrack();
                try { feedbackChoice(); } finally { clock.stop(); clock.release(); }
                report.putString("stream", "PASS feedback choices"); finish(-1, report); return;
            }
            if (mode.equals("light-tap-seed") || mode.equals("light-tap")) {
                report.putString("metrics", lightTap(mode.endsWith("-seed")).toString());
                report.putString("stream", "PASS " + passed.size() + " light tap checks");
                finish(-1, report); return;
            }
            if (mode.equals("long-vibration-seed") || mode.equals("long-vibration")) {
                report.putString("metrics", longVibration(mode.endsWith("-seed")).toString());
                report.putString("stream", "PASS " + passed.size() + " long vibration checks");
                finish(-1, report); return;
            }
            if (mode.startsWith("haptic-choices")) {
                report.putString("metrics", hapticChoices(mode.endsWith("-baseline")).toString());
                report.putString("stream", "PASS " + passed.size() + " feedback checks"); finish(-1, report); return;
            }
            if (mode.equals("touch-response") || mode.equals("touch-response-baseline")) {
                report.putString("metrics", touchResponse(mode.endsWith("baseline")).toString());
                report.putString("stream", "PASS " + passed.size() + " touch response scenarios");
                finish(-1, report); return;
            }
            if (mode.equals("toolbar-panels") || mode.equals("toolbar-profiles")) {
                if (mode.equals("toolbar-panels")) toolbarPanels(); else toolbarProfiles();
                report.putString("stream", "PASS " + String.join(" / ", passed));
                finish(-1, report); return;
            }
            if (mode.equals("community-input") || mode.equals("large-input")) {
                String[] fixture = mode.equals("large-input") ? publicCode.split(",", 2) : new String[]{"chengxsf", "成像算法"};
                communityInput(fixture[0], fixture[1]);
                report.putString("stream", "PASS " + String.join(" / ", passed));
                finish(-1, report); return;
            }
            if (mode.equals("privacy-toggle")) {
                privacyToggle();
                report.putString("stream", "PASS " + String.join(" / ", passed));
                finish(-1, report); return;
            }
            if (mode.equals("delete-pcm")) {
                deletePcm();
                report.putString("stream", "PASS rendered delete gestures\n"); finish(-1, report); return;
            }
            if (mode.equals("typing-tone-routing")) {
                verifyToneRouting();
                report.putString("stream", "PASS " + String.join(" / ", passed)); finish(-1, report); return;
            }
            if (mode.equals("typing-pcm") || mode.equals("typing-warm-pcm") || mode.equals("typing-system-pcm")) {
                typingPcm(mode.equals("typing-warm-pcm"), mode.equals("typing-system-pcm"));
                report.putString("stream", "PASS rendered typing gestures\n"); finish(-1, report); return;
            }
            if (mode.equals("delete-feedback") || mode.equals("delete-feedback-baseline") || mode.equals("delete-feedback-local") || mode.equals("delete-feedback-crisp") || mode.equals("delete-feedback-zero")) {
                deleteFeedback(mode.endsWith("-baseline"));
                report.putString("stream", "PASS " + String.join(" / ", passed));
                finish(-1, report); return;
            }
            if (mode.equals("profile-geometry")) {
                profileGeometry();
                report.putString("stream", "PASS " + String.join(" / ", passed));
                finish(-1, report); return;
            }
            if (mode.equals("t9-shortcuts")) {
                reset(101); switchLayout("26 → 9");
                for (String digits : new String[]{"96773","946773"}) {
                    reset(101); type(digits);
                    click("知墨输入法，个人记忆"); waitText(101,"知墨输入法");
                    check(true,"T9 " + digits + " recalls and commits a five-syllable personal word");
                }
                reset(101); switchLayout("9 → 26");
                report.putString("stream","PASS " + String.join(" / ",passed)); finish(-1,report); return;
            }
            if (mode.equals("editor-lifecycle")) {
                editorLifecycle();
                report.putString("stream", "PASS " + String.join(" / ", passed));
                finish(-1, report); return;
            }
            if (mode.equals("fast-input") || mode.equals("repeat-input")) {
                if (mode.equals("repeat-input")) repeatInput(); else fastInput();
                report.putString("stream", "PASS " + String.join(" / ", passed));
                finish(-1, report); return;
            }
            if (mode.equals("short-input")) {
                reset(101);
                for (String label : new String[]{"b", "e", "j"}) {
                    android.graphics.Rect letter = bounds(label);
                    tap(letter.centerX(), letter.centerY());
                }
                android.graphics.Rect lastKey = bounds("i");
                long start = SystemClock.elapsedRealtime();
                tap(lastKey.centerX(), lastKey.centerY());
                android.graphics.Rect target = bounds("背景，候选");
                long observedMs = SystemClock.elapsedRealtime() - start;
                check(bounds("北京，候选").left < target.left, "fresh mixed input shows a competing conversion ahead of the selected word");
                tap(target.centerX(), target.centerY()); waitText(101, "背景");
                reset(101); type("beij"); waitNode("背景，个人记忆");
                key(KeyEvent.KEYCODE_SPACE); waitText(101, "背景");
                reset(101); type("bj"); waitNode("背景，个人记忆");
                key(KeyEvent.KEYCODE_SPACE); waitText(101, "背景");
                reset(101); type("beji"); key(KeyEvent.KEYCODE_ENTER); waitText(101, "beji");
                check(find("清空拼音") == null, "Enter commits the typed ASCII without an active composition");
                report.putString("stream", "PASS real QWERTY taps beji, choose 背景, recall at first rank via beij and bj, raw Enter. Last tap to accessible candidate: " + observedMs + " ms");
                finish(-1, report); return;
            }
            if (mode.equals("hot-fetch") || mode.equals("hot-enable") || mode.equals("hot-disable")) {
                getContext().startActivity(new Intent().setClassName("dev.zhimo.ime", "dev.zhimo.ime.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                waitNode("开始使用"); swipe(540, 1750, 540, 600); click("热词词库与更新");
                for (int i = 0; i < 4 && find("联网更新抖音热词") == null; i++) swipe(540, 1750, 540, 600);
                click("联网更新抖音热词");
                waitNode("立即下载并应用");
                if (!mode.equals("hot-fetch")) {
                    boolean wanted = mode.equals("hot-enable");
                    if (waitNode("约每 6 小时自动更新").isChecked() != wanted) click("约每 6 小时自动更新");
                    check(waitNode("约每 6 小时自动更新").isChecked() == wanted, "scheduler preference applied");
                    click("返回键盘设置"); report.putString("stream","PASS scheduler setting"); finish(-1,report); return;
                }
                click("立即下载并应用"); waitNode("已更新本机热词"); capture("hotwords-updated");
                report.putString("stream","PASS live public board downloaded and applied by the keyboard APK\n"); finish(-1,report); return;
            }
            if (mode.equals("hot-input")) {
                report.putString("stream", "COMMIT_JSON" + checkBoardInput() + "END_COMMIT");
                finish(-1,report); return;
            }
            if (mode.equals("cursor")) {
                focus(101);
                for (int i = 0; i < 15; i++) {
                    reset(101); type("nihao"); key(KeyEvent.KEYCODE_SPACE); waitText(101, "你好");
                    type("beijing"); waitText(101, "你好beijing");
                    runOnMainSync(() -> ((EditText) editor.findViewById(101)).setSelection(0));
                    waitNode("工具");
                    type("xiexie"); key(KeyEvent.KEYCODE_SPACE); waitText(101, "谢谢你好beijing");
                }
                report.putString("stream", "PASS 15 external cursor transitions"); finish(-1,report); return;
            }
            if (mode.equals("undo")) {
                focus(101); type("nihoa"); waitNode("你好，纠错候选"); click("展开候选"); click("你好 ˇ\nni'hao"); waitText(101, "你好");
                click("撤销选词"); waitText(101, "nihoa"); check(true, "focused undo regression");
                report.putString("stream", "PASS focused undo regression\n"); finish(-1, report); return;
            }
            if (mode.equals("ergonomics")) { ergonomics(); report.putString("stream", "PASS " + passed.size() + " keyboard ergonomics scenarios\n"); finish(-1, report); return; }
            if (mode.equals("details")) { compositionDetails(); report.putString("stream", "PASS " + passed.size() + " composition and symbol scenarios\n"); finish(-1, report); return; }
            if (mode.equals("symbol-viewport")) { symbolViewport(); report.putString("stream", "PASS responsive symbol viewport\n"); finish(-1, report); return; }
            if (mode.equals("icons")) { focus(101); keyboardIcons(); capture("keyboard-idle"); report.putString("stream", "PASS visible keyboard icons\n"); finish(-1, report); return; }
            if (mode.equals("touch")) { touchKeyboard(); report.putString("stream", "PASS " + passed.size() + " touch keyboard scenarios\n"); finish(-1, report); return; }
            if (mode.equals("clipboard")) { privateClipboard(); report.putString("stream", "PASS " + passed.size() + " private clipboard scenarios\n"); finish(-1, report); return; }
            if (mode.equals("cold-copy") || mode.startsWith("cold-copy-")) {
                coldCopy(mode);
                report.putString("stream", "PASS " + String.join(" / ",passed)); finish(-1,report); return;
            }
            if (mode.equals("clipboard-delivery") || mode.equals("clipboard-delivery-baseline")) {
                report.putString("metrics", clipboardDelivery(mode.endsWith("-baseline")).toString());
                report.putString("stream", "PASS hidden-keyboard clipboard delivery");
                finish(-1, report); return;
            }
            if (mode.equals("auto-clip") || mode.equals("auto-clear")) {
                autoClipboard(mode.equals("auto-clear"));
                report.putString("stream", "PASS " + passed.size() + " automatic clipboard scenarios\n"); finish(-1, report); return;
            }
            if (mode.equals("copy-once") || mode.equals("copy-once-clear") || mode.equals("copy-once-password")) {
                if (mode.equals("copy-once-password")) missedPasswordCopy();
                else firstCopy(mode.equals("copy-once-clear"));
                report.putString("stream", "PASS " + passed.size() + " first-copy scenarios\n"); finish(-1, report); return;
            }
            if (mode.equals("profiles")) { profiles(); report.putString("stream", "PASS " + passed.size() + " live profile scenarios\n"); finish(-1, report); return; }
            if (mode.equals("copied-images-write")) {
                focus(101); SystemClock.sleep(450);
                CopiedImageChecks.write(clip -> {
                    runOnMainSync(() -> editor.getSystemService(ClipboardManager.class).setPrimaryClip(clip));
                    for (int i = 0; i < 100 && readPublicClipPresent(); i++) SystemClock.sleep(80);
                    check(!readPublicClipPresent(), "sample archived and cleared " + passed.size());
                });
                CopiedImageChecks.missing(clip -> runOnMainSync(() -> editor.getSystemService(ClipboardManager.class).setPrimaryClip(clip)));
                SystemClock.sleep(2300);
                check(readPublicClipPresent(), "missing attachment retains the system copy");
                runOnMainSync(() -> editor.startActivity(new Intent().setClassName("dev.zhimo.ime","dev.zhimo.ime.StickerActivity")));
                click("自动收录 · 开");
                waitNode("上一次普通复制有附件暂不可读，已保留系统副本。");
                report.putString("stream", "PASS independent clipboard writer"); finish(-1,report); return;
            }
            if (mode.equals("forward-write")) {
                forwardReceive();
                report.putString("stream","PASS " + String.join("; ",passed)); finish(-1, report); return;
            }
            if (mode.equals("sticker-auto-ui")) {
                autoStickerUi(); report.putString("stream","PASS "+String.join("; ",passed)); finish(-1,report); return;
            }
            if (mode.equals("daily-media") || mode.equals("transferred-media")) {
                dailyMedia(mode.equals("daily-media")); report.putString("stream","PASS "+passed.size()+" media scenarios");
                finish(-1,report); return;
            }
            if (mode.startsWith("wechat-share-")) {
                verifyWeChatShare(mode.substring("wechat-share-".length()));
                report.putString("stream","PASS " + String.join("; ",passed)); finish(-1,report); return;
            }
            if (mode.startsWith("sticker-tap-")) {
                verifyStickerTap();
                report.putString("stream", "PASS " + String.join("; ", passed));
                finish(-1, report); return;
            }
            if (mode.startsWith("sticker-share-")) {
                boolean asImage = mode.equals("sticker-share-image");
                if (mode.equals("sticker-share-capable")) gifEditor(); else focus(101);
                click("表情"); click("表情包");
                if (asImage || mode.equals("sticker-share-capable")) longClick("表情包 fixture.gif");
                else click("表情包 fixture.gif");
                click(asImage ? "按图片分享" : "发送原文件");
                String receipt=asImage ? "QA received original GIF" : "QA received original file";
                for (int attempt=0; attempt<45; attempt++) {
                    if (find(receipt)!=null) break;
                    if (find("QA stickers")!=null) { click("QA stickers"); break; }
                    SystemClock.sleep(80);
                }
                waitNode(receipt);
                check(((TestEditorActivity)editor).receivedMedia == null, "sharesheet delivery bypasses editor MIME handling");
                report.putString("stream", "PASS external receiver verified original bytes, filename, format and read-only file grant\n");
                finish(-1, report); return;
            }
            if (mode.equals("sticker-picker")) {
                stickerPicker(); report.putString("stream", "PASS system file picker delivered all three original animated files\n");
                finish(-1, report); return;
            }
            if (mode.equals("private-intents")) {
                privateIntents(); report.putString("stream", "PASS selection menu and text share preserve the public clipboard\n");
                finish(-1, report); return;
            }
            if (mode.equals("daily-keys")) {
                reset(101); chooseProfile("知墨默认");
                if (find("9 → 26") != null) switchLayout("9 → 26");
                type("nihao"); android.graphics.Rect pick=new android.graphics.Rect(); waitNihao().getBoundsInScreen(pick); tap(pick.centerX(),pick.centerY()); waitText(101,"你好"); click("关闭联想"); waitNode("工具");
                check(text(101).equals("你好"),"dismiss predictions leaves committed editor text intact");
                click("123"); android.graphics.Rect zero=bounds("0"), two=bounds("2"),eight=bounds("8");
                check(Math.abs(zero.centerX()-two.centerX())<3 && Math.abs(eight.centerX()-two.centerX())<3,"number pad aligns 2, 5, 8 and 0");
                capture("daily-number-pad"); click("1");click("2");click("0");waitText(101,"你好120");click("返回");
                for(String name:new String[]{"知墨默认","讯飞习惯","搜狗习惯","微信习惯","Gboard 习惯","SwiftKey 习惯"}) {
                    reset(101);chooseProfile(name);if(find("9 → 26")!=null)switchLayout("9 → 26");
                    type("nihao");android.graphics.Rect first=new android.graphics.Rect();waitNihao().getBoundsInScreen(first);
                    android.graphics.Rect q=bounds(find("Q")!=null?"Q":"q");
                    check(first.left<=q.centerX() && first.right>=q.centerX(),name+" first candidate is above Q");
                }
                report.putString("stream","PASS "+passed.size()+" daily keyboard scenarios");finish(-1,report);return;
            }
            if (mode.equals("candidate-profiles")) {
                for (String[] profile : new String[][]{{"zhimo","知墨默认"},{"iflytek","讯飞习惯"},{"sogou","搜狗习惯"},
                        {"wetype","微信习惯"},{"gboard","Gboard 习惯"},{"swiftkey","SwiftKey 习惯"}}) {
                    reset(101); chooseProfile(profile[1]);
                    if (find("9 → 26") != null) switchLayout("9 → 26");
                    type("nihao");
                    android.graphics.Rect bounds = new android.graphics.Rect(); waitNihao().getBoundsInScreen(bounds);
                    capture("composing-" + profile[0]);
                    tap(bounds.centerX(), bounds.centerY()); waitText(101, "你好"); waitDescription("，联想");
                    check(true, profile[1] + " commits a tap and displays next words");
                }
                report.putString("stream", "PASS 6 composing profiles\n"); finish(-1, report); return;
            }
            if (mode.equals("viewport")) {
                focus(101); chooseProfile("微信习惯"); SystemClock.sleep(500);
                android.graphics.Point display = new android.graphics.Point();
                java.util.concurrent.atomic.AtomicInteger nav = new java.util.concurrent.atomic.AtomicInteger();
                runOnMainSync(() -> {
                    editor.getWindowManager().getDefaultDisplay().getRealSize(display);
                    android.view.WindowInsets insets = editor.getWindow().getDecorView().getRootWindowInsets();
                    if (insets != null) nav.set(insets.getStableInsetBottom());
                });
                android.graphics.Rect n = bounds("N"), space = bounds("空格或选择首候选");
                check(n.left >= 0 && space.bottom <= display.y - nav.get() + 1 && space.width() > n.width(),
                        "bottom row clears system navigation at " + display.x + "x" + display.y);
                click("N"); click("I"); type("hao"); click("空格或选择首候选"); waitText(101,"你好");
                reset(101); switchLayout("26 → 9"); click("mno"); click("ghi"); click("ghi"); click("abc"); click("mno");
                capture("keyboard-viewport"); click("空格或选择首候选"); waitText(101,"你好");
                reset(101); switchLayout("9 → 26"); chooseProfile("知墨默认");
                report.putString("stream", "PASS viewport input and navigation clearance"); finish(-1,report); return;
            }
            focus(101);
            SystemClock.sleep(350); // Let the system finish its initial IME inset animation.
            int idleKeyTop = bounds("q").top;
            int idleToolbarCenter = bounds("工具").centerY();
            capture("keyboard-idle");
            type("nihao"); waitNode("你好，候选"); capture("keyboard-pinyin");
            check(bounds("q").top == idleKeyTop, "composition does not move the QWERTY key row (" + idleKeyTop + " to " + bounds("q").top + ")");
            check(Math.abs(bounds("展开候选").centerY() - idleToolbarCenter) <= 1,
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
            type("beijing"); waitText(101, continuous + "beijing");
            runOnMainSync(() -> ((EditText) editor.findViewById(101)).setSelection(0));
            waitNode("工具");
            type("xiexie"); key(KeyEvent.KEYCODE_SPACE); waitText(101, "谢谢" + continuous + "beijing");
            check(text(101).startsWith("谢谢"), "external cursor move cancels old composition");
            type("nihaoshijie"); focus(102); type("xiexie"); key(KeyEvent.KEYCODE_SPACE); waitText(102, "谢谢");
            check(text(102).equals("谢谢"), "focus change rejects stale commit");
            focus(103); waitNode("本框受保护"); type("abc"); key(KeyEvent.KEYCODE_SPACE);
            key(KeyEvent.KEYCODE_DEL); key(KeyEvent.KEYCODE_DEL);
            waitText(103, "ab");
            check(text(103).equals("ab"), "password uses direct ASCII and deletion");
            check(find("你好，个人记忆") == null, "password hides personal candidates");
            focus(104); type("shurufa"); key(KeyEvent.KEYCODE_SPACE); waitText(104, "输入法");
            check(text(104).equals("输入法") && find("本框受保护") != null, "no-learning flag retains public Chinese input");
            focus(105); type("beijing"); click("空格或选择首候选"); waitText(105, "北京"); click("搜索");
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
            reset(101);
            for (int i = 0; i < 8; i++) { type("abc"); sendKeyDownUpSync(KeyEvent.KEYCODE_DEL); type("z"); }
            waitText(101, "abzabzabzabzabzabzabzabz");
            check(true, "English hardware delete preserves following key order across eight bursts");
            focus(103); click("符"); click("!"); waitText(103, "ab!");
            check(text(103).equals("ab!"), "password symbol panel enters ASCII punctuation");
            focus(101); click("En/中");
            reset(101); type("xi'an"); waitNode("西安，候选"); click("西安，候选"); waitText(101, "西安");
            reset(101); type("xi'an"); waitNode("西安，个人记忆"); longClick("西安，个人记忆"); click("删除个人记忆"); waitNode("西安，候选");
            check(find("西安，个人记忆") == null, "long-press personal candidate forgets preference"); click("清空拼音");
            click("工具"); click("知墨主页"); waitNode("开始使用"); capture("home");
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
    private void toggleAt(String before, String after, boolean checkedAfter) {
        android.graphics.Rect pos = bounds(before);
        AccessibilityNodeInfo initial = waitNode(before);
        if (!initial.isCheckable() || initial.isChecked() == checkedAfter)
            throw new AssertionError("Wrong switch state: " + before);
        tap(pos.centerX(), pos.centerY());
        AccessibilityNodeInfo current = waitNode(after);
        if (!current.isCheckable() || current.isChecked() != checkedAfter || !bounds(after).contains(pos.centerX(), pos.centerY()))
            throw new AssertionError("Switch moved or did not toggle: " + after);
    }
    private void communityInput(String code, String word) {
        reset(101);
        boolean initiallyPrivate = find("关闭隐身") != null;
        try {
            if (!initiallyPrivate) toggleAt("开启隐身", "关闭隐身", true);
            type(code); waitText(101, code); openReadyCandidates();
            check(find(word + "，候选") == null && find(word + "，个人记忆") == null
                            && find(word + "，纠错候选") == null,
                    "incognito hides the supplemental candidate " + code);
            reset(101); toggleAt("关闭隐身", "开启隐身", false);
            for (char key : code.toCharArray()) {
                android.graphics.Rect pos = bounds(String.valueOf(key));
                tap(pos.centerX(), pos.centerY());
            }
            waitText(101, code); openReadyCandidates();
            String match = find(word + "，个人记忆") == null ? word + "，候选" : word + "，个人记忆";
            click(match); waitText(101, word);
            check(true, "keyboard taps " + code + " and commits " + word + " to the normal editor");
        } finally {
            reset(101);
            if (initiallyPrivate && find("开启隐身") != null) toggleAt("开启隐身", "关闭隐身", true);
            if (!initiallyPrivate && find("关闭隐身") != null) toggleAt("关闭隐身", "开启隐身", false);
        }
    }

    private void editorLifecycle() {
        reset(101);
        type("nihao"); waitNihao(); key(KeyEvent.KEYCODE_SPACE);
        waitText(101, "你好"); waitNode("关闭联想"); click("删除");
        SystemClock.sleep(550);
        boolean firstDelete = text(101).equals("你");
        reset(101);
        type("nihao"); waitNihao(); key(KeyEvent.KEYCODE_SPACE);
        waitNode("关闭联想"); click("关闭联想"); waitText(101,"你好");
        check(find("工具") != null, "dismissing predictions keeps committed text");
        reset(101);
        type("beij"); waitText(101,"beij"); waitNode("清空拼音");
        runOnMainSync(() -> editor.getSystemService(InputMethodManager.class)
                .hideSoftInputFromWindow(editor.getWindow().getDecorView().getWindowToken(), 0));
        waitGone("清空拼音"); SystemClock.sleep(250); focus(101);
        boolean fresh = find("清空拼音") == null && text(101).equals("beij");
        key(KeyEvent.KEYCODE_ENTER);
        reset(101);
        TestEditorActivity target = (TestEditorActivity) editor;
        runOnMainSync(() -> {
            EditText field = editor.findViewById(101);
            field.setText("0123456789012345678901234567890123456789");
            field.setSelection(field.length());
        });
        SystemClock.sleep(250);
        android.graphics.Rect delete = bounds("删除");
        target.editorDelayMs = 220;
        target.deletes = 0;
        int atRelease, afterRelease;
        try {
            long down = SystemClock.uptimeMillis();
            points(down, MotionEvent.ACTION_DOWN, delete.centerX(), delete.centerY());
            SystemClock.sleep(1320);
            points(down, MotionEvent.ACTION_UP, delete.centerX(), delete.centerY());
            atRelease = target.deletes;
            SystemClock.sleep(1450);
            afterRelease = target.deletes - atRelease;
        } finally { target.editorDelayMs = 0; }
        check(firstDelete && fresh && atRelease >= 2 && afterRelease <= 1,
                "first backspace edits text=" + firstDelete + ", fresh composition after hide=" + fresh
                        + ", slow-editor deletes by release=" + atRelease + ", after release=" + afterRelease);
        reset(101); type("nihao"); waitNihao(); key(KeyEvent.KEYCODE_SPACE); waitText(101,"你好");
        waitNode("关闭联想"); click("删除"); waitText(101,"你");
        click("删除"); waitText(101,"");
        check(true, "separate delete taps remain distinct after predictions");
    }

    private void toolbarPanels() {
        reset(101);
        boolean initiallyPrivate = find("关闭隐身") != null;
        if (initiallyPrivate) toggleAt("关闭隐身", "开启隐身", false);
        try {
            String[] buttons = {"工具", "编辑", "表情", "打开私人剪贴板"};
            String[] selected = {"收起工具", "收起编辑", "收起表情", "收起私人剪贴板"};
            String[] controls = {"键盘调整", "全选", "手势", "从系统收存"};
            android.graphics.Rect[] locations = new android.graphics.Rect[buttons.length];
            for (int i = 0; i < buttons.length; i++) locations[i] = bounds(buttons[i]);
            for (int i = 0; i < buttons.length; i++) {
                panelTap(locations[i]); waitNode(controls[i]);
                check(waitNode(selected[i]).isSelected(), "active " + buttons[i] + " shortcut announces its collapse action");
                if (i == 3) check(secureImeWindow(), "clipboard open secures the IME surface");
                panelTap(locations[i]); waitGone(controls[i]); waitNode("空格或选择首候选");
                check(text(101).isEmpty(), "second tap on " + buttons[i] + " restores keys without editing text");
            }
            check(!secureImeWindow(), "closing the clipboard restores the normal field's window flags");
            panelTap(locations[0]); click("输入习惯"); waitNode("字号与布局文件");
            check(waitNode(selected[0]).isSelected(), "profile selection belongs to the tools shortcut");
            panelTap(locations[0]); waitNode("空格或选择首候选"); waitGone("字号与布局文件");
            panelTap(locations[0]); click("键盘调整"); waitNode("恢复默认尺寸");
            panelTap(locations[0]); waitNode("空格或选择首候选"); waitGone("恢复默认尺寸");
            check(true, "one tools tap closes its nested profiles and resize panels");

            panelTap(locations[0]); waitNode("键盘调整");
            panelTap(locations[1]); waitNode("全选"); waitGone("键盘调整");
            panelTap(locations[2]); waitNode("手势"); waitGone("全选");
            click("笑脸"); waitNode("😀"); click("手势"); waitNode("👍");
            click("手势"); waitNode("👍"); click("生活"); waitNode("🐱");
            click("🐱"); waitText(101, "🐱"); waitNode("手势");
            check(true, "tools, editing and emoji switch directly; category changes and repeated tabs keep emoji usable");
            panelTap(locations[3]); waitNode("从系统收存"); waitGone("手势");
            check(secureImeWindow(), "switching from emoji to the clipboard protects its previews");
            panelTap(locations[1]); waitNode("全选"); waitGone("从系统收存");
            check(!secureImeWindow(), "switching directly away from the clipboard releases its secure surface");
            panelTap(locations[1]); waitGone("全选"); waitNode("空格或选择首候选"); waitText(101, "🐱");
            check(true, "closing the last panel returns to the same editor with its emoji intact");

            panelTap(locations[2]); click("表情包");
            String tile = "表情包 " + new String(android.util.Base64.decode(publicCode, android.util.Base64.DEFAULT),
                    java.nio.charset.StandardCharsets.UTF_8);
            waitNode(tile); longClick(tile); waitNode("发送原文件");
            check(waitNode(selected[2]).isSelected(), "sticker actions belong to the emoji shortcut");
            click("返回"); waitGone("发送原文件"); waitNode(tile); waitNode("添加 / 管理");
            longClick(tile); waitNode("发送原文件"); panelTap(locations[2]);
            waitNode("空格或选择首候选"); waitGone("发送原文件"); waitText(101, "🐱");
            check(true, "sticker back returns to the collection and tapping the emoji shortcut closes sticker actions");

            panelTap(locations[0]); waitNode("键盘调整"); type("n"); waitText(101, "🐱n");
            waitNode("清空拼音"); waitGone("键盘调整");
            check(find("收起工具") == null, "hardware letter closes the tools panel and shows the live candidate bar");
            click("清空拼音"); waitText(101, "🐱");
            reset(101); chooseProfile("讯飞习惯"); type("nihao"); waitNihao();
            android.graphics.Rect footer = bounds("打开私人剪贴板");
            panelTap(footer); waitNode("从系统收存"); waitText(101, "nihao");
            panelTap(footer); waitGone("从系统收存"); waitNihao(); waitText(101, "nihao");
            check(find("工具") == null, "closing iFlytek footer clipboard restores composition candidates and keeps the idle toolbar hidden");
        } finally {
            if (initiallyPrivate) {
                if (find("返回") != null) click("返回");
                if (find("开启隐身") != null) toggleAt("开启隐身", "关闭隐身", true);
            }
        }
    }
    private void panelTap(android.graphics.Rect rect) { tap(rect.centerX(), rect.centerY()); }
    private void toolbarProfiles() {
        for (String profile : new String[]{"讯飞习惯", "搜狗习惯", "微信习惯", "Gboard 习惯", "SwiftKey 习惯", "知墨默认"}) {
            reset(101); chooseProfile(profile); waitNode("空格或选择首候选");
            android.graphics.Rect emoji = bounds("表情"), clips = bounds("打开私人剪贴板"), edit = bounds("编辑");
            panelTap(emoji); waitNode("手势"); panelTap(emoji); waitGone("手势"); waitNode("空格或选择首候选");
            panelTap(clips); waitNode("从系统收存"); panelTap(clips); waitGone("从系统收存"); waitNode("空格或选择首候选");
            panelTap(emoji); waitNode("手势"); panelTap(edit); waitNode("全选"); waitGone("手势");
            type("n"); waitText(101, "n"); waitGone("全选"); waitNode("清空拼音"); click("清空拼音"); waitText(101, "");
            check(true, profile + " opens and collapses emoji/clipboard and accepts typing after switching to edit");
        }
    }

    private void privacyToggle() {
        reset(101);
        for (String name : new String[]{"知墨默认", "讯飞习惯", "搜狗习惯", "微信习惯", "Gboard 习惯", "SwiftKey 习惯"}) {
            chooseProfile(name);
            toggleAt("开启隐身", "关闭隐身", true);
            toggleAt("关闭隐身", "开启隐身", false);
            check(true, name + " toggles at the same touch position");
            type("n"); waitText(101, "n"); waitNode("清空拼音");
            check(candidateControlsOnly(), name + " hides tools and privacy from the first letter");
            type("ihao"); waitNihao();
            check(candidateControlsOnly(), name + " keeps the completed spelling free of shortcuts");
            click("清空拼音"); waitNode("开启隐身");
        }
        chooseProfile("讯飞习惯");
        click("工具");
        toggleAt("工具面板，开启隐身", "工具面板，关闭隐身", true);
        toggleAt("工具面板，关闭隐身", "工具面板，开启隐身", false);
        click("返回");
        check(true, "the tools tile remains open and switches both ways");
        toggleAt("开启隐身", "关闭隐身", true);
        type("xigua"); waitNode("西瓜，候选");
        click("展开候选"); waitNode("收起候选");
        check(candidateControlsOnly(), "expanded private spelling has no menu or shield");
        click("收起候选");
        click("西瓜，候选"); waitText(101, "西瓜");
        toggleAt("关闭隐身", "开启隐身", false);
        check(true, "private spelling commits and restores the active shield at idle");
        reset(101); type("fanqie"); click("番茄，候选"); waitText(101, "番茄");
        waitDescription("，联想"); check(candidateControlsOnly(), "next-word suggestions have no menu or shield");
        click("关闭联想"); waitText(101, "番茄"); waitNode("开启隐身"); waitNode("工具");
        check(true, "dismissing suggestions restores the toolbar and preserves committed text");
        switchLayout("26 → 9");
        click("mno"); waitText(101, "番茄6"); waitNode("清空拼音");
        check(candidateControlsOnly(), "nine-key composition hides shortcuts from the first digit");
        click("ghi"); click("ghi"); click("abc"); click("mno"); waitNihao();
        click("展开候选"); waitNode("收起候选");
        check(candidateControlsOnly(), "nine-key expanded candidates contain no shortcuts");
        click("收起候选"); click("删除"); waitText(101, "番茄6442");
        check(candidateControlsOnly(), "deleting within a spelling keeps the candidate strip");
        click("清空拼音"); waitText(101, "番茄"); waitNode("开启隐身");
        switchLayout("9 → 26");
        focus(103);
        String off = "开启隐身，此输入框始终受保护", on = "关闭隐身，此输入框始终受保护";
        toggleAt(off, on, true);
        toggleAt(on, off, false);
        check(secureImeWindow(), "password protection survives switching global incognito off");
        focus(104); waitNode(off);
        type("xigua"); key(KeyEvent.KEYCODE_SPACE); waitText(104, "西瓜");
        check(secureImeWindow(), "no-personalized-learning input keeps its independent protection");
        chooseProfile("知墨默认");
        reset(101);
        click("工具"); click("设置"); waitNode("键盘设置");
        for (int i = 0; i < 10 && find("全局隐身模式") == null; i++) swipe(540, 1750, 540, 680);
        if (waitNode("全局隐身模式").isChecked()) throw new AssertionError("unexpected global setting");
        click("全局隐身模式");
        if (!waitNode("全局隐身模式").isChecked()) throw new AssertionError("setting did not switch on");
        for (int i = 0; i < 10 && find("返回") == null; i++) swipe(540, 680, 540, 1750);
        click("返回"); reset(101);
        toggleAt("关闭隐身", "开启隐身", false);
        check(true, "keyboard and settings share the global switch");
    }
    private boolean candidateControlsOnly() {
        return find("工具") == null && find("键盘工具") == null
                && find("开启隐身") == null && find("关闭隐身") == null;
    }
    private void profileGeometry() {
        runOnMainSync(() -> {
            EditText field = editor.findViewById(101);
            field.setSingleLine(false);
            field.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_NONE);
        });
        reset(101);
        chooseProfile("讯飞习惯");
        waitNode("Q");
        SystemClock.sleep(350);
        capture("profile-geometry");
        if ("reference".equals(publicCode)) {
            // Centres measured on a 1200 x 2670 portrait reference, independent of this IME's Views.
            tap(68, 1862); tap(128, 2043); tap(246, 2224);
            waitText(101, "qaz");
            tap(1101, 2405); waitText(101, "qaz");
            waitGone("清空拼音");
            tap(384, 2405); tap(815, 2405); waitText(101, "qaz，。");
            check(true, "Q, A, Z, raw Enter, comma and period accept the reference touch coordinates");
            reset(101);
            check(bounds("切换系统输入法").left < 200 && bounds("打开私人剪贴板").left > 800,
                    "the input picker and private clipboard are available in the footer");
            click("开启隐身");
            check(!waitNode("打开私人剪贴板").isEnabled(), "incognito disables the footer clipboard");
            click("关闭隐身");
            click("打开私人剪贴板");
            check(secureImeWindow(), "the footer opens the private clipboard in a secure window");
            click("返回");
        } else if ("viewport".equals(publicCode)) {
            for (String letter : new String[]{"Q","A","Z"}) {
                android.graphics.Rect key = bounds(letter);
                tap(key.centerX(), key.centerY());
            }
            waitText(101, "qaz"); click("输入原始字母"); waitText(101, "qaz");
            check(true, "visible letter centres commit the typed text on this viewport");
        }
        check(true, "captured idle QWERTY in the test editor");
    }
    private void englishTouch() {
        reset(101);
        type("nihao"); waitNihao(); key(KeyEvent.KEYCODE_SPACE); waitText(101, "你好");
        check(true, "Pinyin Space retains the Chinese top choice");
        reset(101); type("hellp"); waitNode("hello，英文候选"); SystemClock.sleep(240); capture("mixed-english");
        tapKey("hello，英文候选"); waitText(101, "hello");
        check(true, "English spelling correction can be picked from Pinyin");
        reset(101); type("recieve"); click("receive，英文候选"); waitText(101, "receive");
        reset(101); type("gith"); click("GitHub，英文候选"); waitText(101, "GitHub");
        check(true, "transposition and mixed-case brand completion");
        reset(101); type("wrold"); waitNode("world，英文候选"); key(KeyEvent.KEYCODE_ENTER); waitText(101, "wrold");
        check(true, "Enter keeps the original spelling");
        reset(101); switchLayout("26 → 9"); waitNode("abc");
        for (String name : new String[]{"ghi", "def", "jkl", "jkl", "mno"}) tapKey(name);
        click("hello，英文候选"); waitText(101, "hello");
        check(true, "T9 43556 finds hello");
        reset(101); switchLayout("9 → 26"); waitNode("q"); click("中/En"); waitNode("En/中");
        for (char c : "wrold".toCharArray()) tapKey(String.valueOf(c));
        waitText(101, "wrold"); click("world，英文候选"); waitText(101, "world");
        check(true, "English soft input replaces only the composing span");
        tapKey("空格或选择首候选");
        for (char c : "hellp".toCharArray()) tapKey(String.valueOf(c));
        waitNode("hello，英文候选"); click("关闭联想"); waitText(101, "world hellp");
        tapKey("删除"); waitText(101, "world hell");
        check(true, "dismissing English suggestions preserves typed text and deletion");

        reset(101);
        android.graphics.Rect q = bounds("q"), w = bounds("w"), del = bounds("删除");
        capture("touch-initial");
        int seam = w.left + Math.max(1, w.width() / 40);
        tap(seam, w.centerY()); waitText(101, "w");
        for (int i = 0; i < 2; i++) {
            tap(del.centerX(), del.centerY()); waitText(101, i == 0 ? "" : "q");
            tap(q.centerX(), q.centerY());
            if (i == 0) { tap(seam, w.centerY()); waitText(101, "qw"); }
        }
        tap(seam, w.centerY()); tap(w.centerX(), w.centerY()); waitText(101, "qqqw");
        check(true, "two immediate delete and retype corrections recover Q on the W seam and preserve W centre");
        reset(104); tap(seam, w.centerY()); waitText(104, "w");
        for (char c : "rold".toCharArray()) tapKey(String.valueOf(c));
        waitText(104, "wrold");
        check(find("world，英文候选") == null, "no-personalization field uses the default grid with no English predictions");
        reset(103); tap(seam, w.centerY()); waitText(103, "w");
        check(true, "password field uses the original boundary");
        reset(101); tap(seam, w.centerY()); waitText(101, "q");
        check(true, "calibration survives editor changes");
        reset(101);
        android.graphics.Rect a = bounds("a"), z = bounds("z");
        for (int i = 0; i < 23; i++) {
            tap(q.centerX() + q.width() / 4, q.centerY() - q.height() / 5);
            tap(a.centerX(), a.centerY());
            tap(z.centerX(), z.centerY() + z.height() / 5);
        }
        check(q.equals(bounds("q")), "key positions remain stable while typing");
        reset(102); SystemClock.sleep(350);
        android.graphics.Rect adapted = bounds("q");
        capture("touch-adjusted");
        check(adapted.width() > q.width() && adapted.height() > q.height(),
                "new session applies bounded key width and height adjustments " + q + " -> " + adapted);
        tapKey("q"); tapKey("w"); waitText(102, "qw");
        check(true, "adjusted key centres insert their visible labels");
        click("En/中"); reset(101);
        openTools(); click("设置"); waitNode("键盘设置");
        String reset = "重置触控学习";
        for (int i = 0; i < 5 && find(reset) == null; i++) swipe(540, 1700, 540, 1040);
        click(reset); click("重置"); waitNode("尚无触控样本");
        if (!getUiAutomation().performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK))
            throw new AssertionError("cannot leave settings");
        SystemClock.sleep(400);
        reset(101); waitNode("中/En"); SystemClock.sleep(350);
        android.graphics.Rect restored = bounds("q");
        capture("touch-reset");
        check(restored.width() == q.width() && restored.height() == q.height(),
                "reset restores manual key dimensions " + q + " -> " + restored);
        check(Math.abs(q.top - restored.top) <= 1, "vertical position restored after Settings " + q + " -> " + restored);
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            android.view.WindowMetrics screen = editor.getSystemService(android.view.WindowManager.class).getCurrentWindowMetrics();
            int usable = screen.getBounds().bottom - screen.getWindowInsets().getInsetsIgnoringVisibility(android.view.WindowInsets.Type.navigationBars()).bottom;
            int spaceBottom = bounds("空格或选择首候选").bottom;
            check(spaceBottom <= usable, "space stays above navigation after settings " + spaceBottom + " <= " + usable);
        }
        tap(seam, restored.centerY()); waitText(101, "w");
        check(true, "reset invalidates the active session and its corrected boundary");
        reset(101); click("隐身"); waitNode("隐身 ✓"); type("hellp"); waitText(101, "hellp");
        SystemClock.sleep(350);
        check(find("hello，英文候选") == null, "incognito suppresses mixed English lookup");
        click("清空拼音"); click("隐身 ✓");
    }
    private void fastInput() {
        reset(101);
        fastCorrectionSetting(false);
        type("yiqiam"); waitNode("一千名，候选");
        check(find("以前，纠错候选") == null, "disabling correction shows the ordinary conversion only");
        click("清空拼音");
        fastCorrectionSetting(true);
        for (char key : "yiqiam".toCharArray()) {
            android.graphics.Rect letter = bounds(String.valueOf(key));
            tap(letter.centerX(), letter.centerY());
        }
        android.graphics.Rect repaired = bounds("以前，纠错候选");
        android.graphics.Rect ordinary = bounds("一千名，候选");
        check(repaired.left < ordinary.left, "以前 precedes the still-available 一千名 for yiqiam");
        tap(repaired.centerX(), repaired.centerY()); waitText(101, "以前");
        check(true, "tapping the correction commits 以前 to the editor");
        reset(101); type("yiqianming"); waitNode("一千名，候选");
        key(KeyEvent.KEYCODE_SPACE); waitText(101, "一千名");
        check(true, "the correctly typed yiqianming still commits 一千名 with Space");
    }
    private void repeatInput() {
        reset(101);
        fastCorrectionSetting(false);
        String keys = "buchuobuchuo";
        type(keys); waitNode("不辍不辍，候选");
        check(find("不错不错，纠错候选") == null, "disabled correction keeps the exact 不辍不辍 conversion");
        key(KeyEvent.KEYCODE_ENTER); waitText(101, keys);
        check(true, "Enter commits the original repeated keystrokes");

        reset(101);
        fastCorrectionSetting(true);
        for (char key : keys.toCharArray()) {
            android.graphics.Rect letter = bounds(String.valueOf(key));
            tap(letter.centerX(), letter.centerY());
        }
        android.graphics.Rect repaired = bounds("不错不错，纠错候选");
        waitNode("不辍不辍，候选");
        tap(repaired.centerX(), repaired.centerY()); waitText(101, "不错不错");
        check(true, "the repair and the exact reading are both available and the repair commits the whole phrase");
        reset(101); type(keys); waitNode("不错不错，个人记忆");
        key(KeyEvent.KEYCODE_SPACE); waitText(101, "不错不错");
        check(true, "the explicitly selected phrase is learned for these keystrokes in this editor");
        reset(101); type(keys); waitNode("不辍不辍，候选"); click("不辍不辍，候选"); waitText(101, "不辍不辍");
        check(true, "the original ordinary candidate can still be selected");
    }
    private void fastCorrectionSetting(boolean enabled) {
        openTools(); click("设置");
        waitNode("键盘设置");
        String option = "离线拼音纠错";
        for (int i = 0; i < 9 && find(option) == null; i++) swipe(540, 1750, 540, 680);
        if (waitNode(option).isChecked() != enabled) click(option);
        check(waitNode(option).isChecked() == enabled, "offline correction setting " + (enabled ? "enabled" : "disabled"));
        key(KeyEvent.KEYCODE_BACK);
        reset(101);
    }
    private void switchLayout(String label) {
        if (find(label) == null) leavePredictions();
        click(label);
    }
    private void leavePredictions() {
        if (find("关闭联想") != null) click("关闭联想");
    }
    private void openTools() {
        leavePredictions();
        click("工具");
    }
    private void focus(int id) {
        waitForIdleSync();
        for (int attempt = 0; attempt < 40; attempt++) {
            // On API 26 a just-rebound IME window can be drawn but absent
            // from UiAutomation's window list. Reopen the same editor once.
            if (attempt == 20 && android.os.Build.VERSION.SDK_INT == 26) {
                runOnMainSync(() -> editor.getSystemService(InputMethodManager.class)
                        .hideSoftInputFromWindow(editor.getWindow().getDecorView().getWindowToken(), 0));
                SystemClock.sleep(350);
            }
            boolean touchField = attempt == 3 || attempt == 12;
            android.graphics.Rect bounds = new android.graphics.Rect();
            runOnMainSync(() -> {
                EditText field = editor.findViewById(id); field.requestFocus();
                ((InputMethodManager) editor.getSystemService(Context.INPUT_METHOD_SERVICE)).showSoftInput(field, InputMethodManager.SHOW_IMPLICIT);
                if (touchField && field.hasWindowFocus()) field.getGlobalVisibleRect(bounds);
            });
            if (!bounds.isEmpty()) tap(bounds.centerX(), bounds.centerY());
            SystemClock.sleep(160);
            if (find("工具") != null || find("展开候选") != null || find("收起候选") != null) return;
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
    private org.json.JSONObject checkBoardInput() throws Exception {
        final String badge = "，抖音热榜";
        for (String code : publicCode.split(",")) {
            reset(101); type(code); waitText(101, code);
            openReadyCandidates();
            AccessibilityNodeInfo choice = description(badge);
            if (choice == null) continue;
            String label = choice.getContentDescription().toString();
            String title = label.substring(0, label.length() - badge.length());
            click(label); waitText(101, title);
            reset(101); toggleAt("开启隐身", "关闭隐身", true);
            try {
                type(code); waitText(101, code); openReadyCandidates();
                check(description(badge) == null, "incognito suppresses downloaded board suggestions");
            } finally {
                reset(101); toggleAt("关闭隐身", "开启隐身", false);
            }
            reset(104); type(code); waitText(104, code); openReadyCandidates();
            check(description(badge) == null, "no-personalized-learning editor suppresses downloaded board suggestions");
            return new org.json.JSONObject().put("title", title).put("code", code);
        }
        throw new AssertionError("No downloaded topic matched the tested prefixes at rank three");
    }
    private void openReadyCandidates() {
        for (int i = 0; i < 80; i++) {
            AccessibilityNodeInfo expand = find("展开候选");
            if (expand != null && expand.isEnabled()) {
                click("展开候选"); waitNode("收起候选"); return;
            }
            SystemClock.sleep(75);
        }
        throw new AssertionError("Local decoding did not finish");
    }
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
        // Platform popup menus expose their label as a non-clickable child on some API levels.
        while (!node.isClickable() && node.getParent() != null) node = node.getParent();
        if (!node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) throw new AssertionError("Not clickable: " + label);
        SystemClock.sleep(140);
    }
    private void chooseProfile(String name) {
        openTools(); click("输入习惯"); click(name);
    }
    private void profiles() {
        String[] names = {"知墨默认","讯飞习惯","搜狗习惯","微信习惯","Gboard 习惯","SwiftKey 习惯"};
        String[] ids = {"zhimo","iflytek","sogou","wetype","gboard","swiftkey"};
        focus(101);
        for (int i = 0; i < names.length; i++) {
            reset(101); chooseProfile(names[i]); String n = i >= 1 && i <= 3 ? "N" : "n";
            waitNode(n); capture("keyboard-profile-" + ids[i]);
            int space = bounds("空格或选择首候选").centerX(), lang = bounds("中/En").centerX();
            check((space < lang) == (i == 1 || i == 2 || i == 3), names[i] + " language and space positions");
            click(n); click(n.equals("N") ? "I" : "i"); type("hao"); waitText(101, "nihao");
            click("空格或选择首候选"); waitText(101, "你好");
            check(true, names[i] + " touch pinyin and selection");
            reset(101); switchLayout("26 → 9"); click("mno"); click("ghi"); click("ghi"); click("abc"); click("mno");
            waitText(101, "64426");
            if (i >= 1 && i <= 3) { click("分词"); click("撤销音节"); waitText(101, "64426"); }
            if (i == 2) { click("重输"); waitText(101, ""); type("64426"); }
            click("空格或选择首候选"); waitText(101, "你好");
            check(true, names[i] + " nine-key re-entry and selection");
            reset(101); switchLayout("9 → 26");
        }
        reset(101); type("niha"); click("清空拼音"); chooseProfile("微信习惯"); type("niha"); click("O");
        click("空格或选择首候选"); waitText(101, "你好");
        check(true, "after clearing a spelling the toolbar switches profile in the same editor");
        reset(101); longClick("123"); click("！"); waitText(101, "！"); click("返回");
        check(find("N") != null, "compact bottom row retains long-press symbols and Chinese return mode");
        click("123"); click("符"); click("？"); waitText(101, "！？"); click("返回");
        check(find("N") != null, "numbers and symbols share a visible route back to Chinese");
        chooseProfile("知墨默认");
    }
    private void gifEditor() {
        mediaEditor("image/gif", false);
    }
    private void mediaEditor(String mime, boolean decline) {
        focus(101);
        TestEditorActivity target = (TestEditorActivity) editor;
        runOnMainSync(() -> {
            target.advertisedMime = mime;
            target.rejectContent = decline;
            target.receivedMedia = null;
            target.receivedMime = null;
            target.receivedUri = null;
            target.receivedFlags = 0;
            target.commitAttempts = 0;
            EditText input = target.findViewById(101);
            target.getSystemService(InputMethodManager.class).restartInput(input);
        });
        SystemClock.sleep(350);
    }
    private void verifyWeChatShare(String scenario) {
        String tile = "表情包 fixture.gif";
        if (scenario.startsWith("batch-")) { verifyWeChatBatch(scenario); return; }
        if (scenario.startsWith("gallery-")) {
            Intent gallery = new Intent().setClassName("dev.zhimo.ime","dev.zhimo.ime.StickerActivity");
            runOnMainSync(() -> editor.startActivity(gallery));
            click(tile);
            boolean photo = scenario.endsWith("photo");
            click(photo ? "微信贴图号" : "微信发给朋友");
            waitNode(photo ? "QA photo account received original GIF" : "QA friends received original GIF");
            check(true, "gallery opens the explicitly selected " + scenario + " with one read-only original GIF");
            return;
        }
        if (scenario.equals("outside") || scenario.equals("long-photo")) focus(101);
        else openQaChat(scenario);
        click("表情"); click("表情包");
        if (scenario.equals("long-photo")) {
            longClick(tile); click("微信贴图号"); waitNode("QA photo account received original GIF");
            check(true,"photo-account share requires explicit selection");
        } else {
            click(scenario.equals("png-in-chat") ? "表情包 tap-still.png" : tile);
            if (scenario.equals("current-file")) {
                waitNode("QA current editor received original GIF file");
                check(true, "active editor receives exact GIF bytes, name and size with a single read-only file grant");
            } else if (scenario.equals("png-in-chat")) {
                waitNode("QA inline received original PNG"); check(true,"static image stays on the current editor's image route");
            } else if (scenario.equals("image-only")) {
                waitNode("当前聊天未接收 GIF 原件"); click("按图片插入");
                waitNode("QA inline received original GIF");
                check(true, "a wildcard image editor receives GIF bytes only after explicit image insertion");
            } else if (scenario.equals("file-declined") || scenario.equals("decline")) {
                waitNode("当前聊天未接收 GIF 原件");
                waitStickerPreview();
                waitNode("QA declined " + (scenario.equals("file-declined") ? "application/octet-stream" : "image/gif") + " attempt 1");
                click("微信发给朋友"); waitNode("QA friends received original GIF");
                check(true, "decline offers manual forwarding without a second submission or automatic recipient picker");
            } else if (scenario.equals("outside") || scenario.equals("missing") || scenario.equals("password") || scenario.equals("plain")) {
                waitNode("按图片分享"); waitNode("微信贴图号");
                if (!scenario.equals("outside")) waitNode("当前聊天未接收 GIF 原件");
                check((find("微信发给朋友") == null) == scenario.equals("missing"),
                        scenario + " stays in keyboard with only the currently available destinations");
            } else if (scenario.equals("inline")) {
                waitNode("QA inline received original GIF"); check(true,"current chat editor accepted the original bytes directly");
            } else throw new AssertionError(scenario);
        }
    }
    private void openQaChat(String mode) {
        Intent target = new Intent().setClassName("com.tencent.mm", "dev.zhimo.ime.QaWeChatEditor").putExtra("mode", mode);
        runOnMainSync(() -> editor.startActivity(target));
        waitNode("QA WeChat editor");
        for (int attempt = 0; attempt < 6 && find("表情") == null; attempt++) {
            android.graphics.Rect field = bounds("QA chat input");
            tap(field.centerX(), field.centerY());
            SystemClock.sleep(300);
        }
    }
    private void verifyWeChatBatch(String scenario) {
        String friends="微信发给朋友", gif="表情包 fixture.gif", still="表情包 tap-still.png";
        if(scenario.equals("batch-groups")) {
            Intent gallery=new Intent().setClassName("dev.zhimo.ime","dev.zhimo.ime.StickerActivity");
            runOnMainSync(()->editor.startActivity(gallery));
            waitNode("表情包 batch-10.gif"); click("管理"); click("全选"); waitNode("已选 10 / 10 张");
            click(friends); waitNode("第 1–9 张"); click("取消"); waitNode("已选 10 / 10 张");
            click(friends); click("第 1–9 张");
            List<String> expected=new ArrayList<>();
            for(int i=10;i>=2;i--) expected.add(String.format(Locale.ROOT,"batch-%02d.gif",i));
            waitNode("QA friends batch "+String.join(", ",expected));
            check(getUiAutomation().performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK),
                    "return from the separate receiving app");
            waitNode("已选 10 / 10 张"); click(friends); click("第 10 张");
            waitNode("QA friends single batch-01.gif");
            check(true,"ten original GIFs split into nine and one, selection survived returning from the recipient");
            return;
        }
        openQaChat("plain"); click("表情"); click("表情包");
        if(scenario.equals("batch-single-only")) {
            waitNode(gif); check(find("多选")==null,"a single-image-only friends target offers no batch action");
            longClick(gif); waitNode(friends); check(find("多选")==null,"a competing multiple-image receiver is ignored");
        } else if(scenario.equals("batch-single")) {
            longClick(gif); click("多选"); waitNode("已选 1/9");
            check(waitNode(gif).isChecked(),"long-pressed image is preselected");
            click(friends); waitNode("QA friends received original GIF");
            check(true,"one selected image preserves the single-share contract");
        } else if(scenario.equals("batch-mixed")) {
            click("多选"); waitNode("已选 0/9"); check(!waitNode(friends).isEnabled(),"empty selection cannot send");
            click(still); click(gif); click(still); click(still); waitNode("已选 2/9"); click(friends);
            waitNode("QA friends batch fixture.gif, tap-still.png");
            check(true,"keyboard sends one ordered multi-share with original mixed MIME files and exact read-only grants");
        } else if(scenario.equals("batch-limit")) {
            click("多选");
            AccessibilityNodeInfo list=waitNode("表情包 batch-10.gif");
            while(list!=null && !"android.widget.GridView".contentEquals(String.valueOf(list.getClassName()))) list=list.getParent();
            for(int i=10;i>=1;i--) {
                String label=String.format(Locale.ROOT,"表情包 batch-%02d.gif",i);
                if(find(label)==null && list!=null) { list.refresh(); list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD); SystemClock.sleep(350); }
                click(label);
            }
            waitNode("已选 9/9");
            check(!waitNode("表情包 batch-01.gif").isChecked(),"tenth keyboard selection stays unchecked");
            click("取消"); click("多选"); waitNode("已选 0/9");
            check(!waitNode(friends).isEnabled(),"cancel clears the pending selection");
        } else throw new AssertionError(scenario);
    }
    private void verifyStickerTap() {
        boolean still = mode.equals("sticker-tap-png");
        boolean mismatch = mode.equals("sticker-tap-mismatch");
        boolean decline = mode.equals("sticker-tap-declined");
        boolean longPress = mode.equals("sticker-tap-long");
        TestEditorActivity target = (TestEditorActivity) editor;
        String mime = still ? "image/png" : "image/gif";
        String tile = still ? "表情包 tap-still.png" : "表情包 fixture.gif";
        mediaEditor(mismatch ? "image/png" : mime, decline);
        click("表情"); click("表情包");
        if (longPress) {
            longClick(tile);
            waitNode("发送原文件"); waitNode("按图片分享"); waitNode("插入输入框");
            waitStickerPreview();
            check(target.commitAttempts == 0, "long press previews the chosen sticker and offers all three actions before sending any content");
            click("插入输入框");
        } else click(tile);
        if (mismatch || decline) {
            AccessibilityNodeInfo share = waitNode("按图片分享");
            AccessibilityNodeInfo file = waitNode("发送原文件");
            boolean inKeyboard = false;
            for (AccessibilityWindowInfo window : getUiAutomation().getWindows()) {
                if (window.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD
                        && window.getId() == share.getWindowId() && window.getId() == file.getWindowId()) inKeyboard = true;
            }
            check(inKeyboard && editor.hasWindowFocus(), "both fallback actions remain in the keyboard over the original editor");
            check(target.commitAttempts == (decline ? 1 : 0) && target.receivedMedia == null && text(101).isEmpty(),
                    decline ? "editor declined the only attempt and no substitute was inserted"
                            : "GIF is never flattened, renamed or committed to a PNG-only editor");
            return;
        }
        for (int i = 0; i < 70 && target.receivedMedia == null; i++) SystemClock.sleep(100);
        check(Arrays.equals(still ? QaMedia.STILL_PNG : QaMedia.GIF, target.receivedMedia),
                "external editor reads byte-identical original " + mime);
        check(target.commitAttempts == 1 && mime.equals(target.receivedMime)
                        && target.receivedUri != null && "dev.zhimo.ime.media".equals(target.receivedUri.getAuthority())
                        && (target.receivedFlags & android.view.inputmethod.InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION) != 0,
                "one commit advertises the original format and offers a URI read grant");
    }
    private void verifyGif(String why) {
        TestEditorActivity target=(TestEditorActivity)editor;
        for(int i=0;i<70 && target.receivedMedia==null;i++) SystemClock.sleep(100);
        check(java.util.Arrays.equals(target.receivedMedia,QaMedia.GIF),why);
    }
    private void dailyMedia(boolean add) {
        if(add) {
            Intent send=new Intent(Intent.ACTION_SEND).setType("application/octet-stream").setPackage("dev.zhimo.ime")
                    .putExtra(Intent.EXTRA_STREAM,QaMedia.uri("fixture.bin")).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            runOnMainSync(()->editor.startActivity(send));click("保存"); waitNode("表情包 fixture.gif");
            check(true,"generic file share identifies GIF by content and corrects .bin extension");
            key(KeyEvent.KEYCODE_BACK);
            Intent open = new Intent(Intent.ACTION_VIEW).setDataAndType(QaMedia.uri("motion.jpg"), "application/octet-stream")
                    .setPackage("dev.zhimo.ime").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            runOnMainSync(()->editor.startActivity(open)); click("保存"); waitNode("表情包 motion.webp"); key(KeyEvent.KEYCODE_BACK);
            ArrayList<android.net.Uri> originals = new ArrayList<>(Arrays.asList(QaMedia.uri("motion.jpg"), QaMedia.uri("animated")));
            Intent batch = new Intent(Intent.ACTION_SEND_MULTIPLE).setType("application/octet-stream").setPackage("dev.zhimo.ime")
                    .putParcelableArrayListExtra(Intent.EXTRA_STREAM, originals).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            runOnMainSync(()->editor.startActivity(batch)); click("保存"); waitNode("表情包 animated.png");
            check(true,"Open with and multi-file share preserve WebP and APNG and repair misleading or missing filenames");
            capture("daily-sticker-library"); key(KeyEvent.KEYCODE_BACK);
            SystemClock.sleep(450);
        }
        if (add) {
            try {
                byte[] digest=java.security.MessageDigest.getInstance("SHA-256").digest(QaMedia.GIF);
                StringBuilder id=new StringBuilder(); for(byte b:digest) id.append(String.format(java.util.Locale.ROOT,"%02x",b & 255));
                android.net.Uri uri=android.net.Uri.parse("content://dev.zhimo.ime.media/sticker/"+id);
                boolean blocked=false; try(java.io.InputStream in=editor.getContentResolver().openInputStream(uri)) { }
                catch(SecurityException denied) { blocked=true; }
                check(blocked,"ungranted editor cannot open a known sticker URI");
            } catch(java.security.NoSuchAlgorithmException | java.io.IOException e) { throw new AssertionError(e); }
        }
        gifEditor();click("表情");click("表情包");click("表情包 fixture.gif");
        verifyGif("MIME-matching external editor receives byte-identical animated GIF through a temporary grant");
        if(add) {
            click("返回");
            gifEditor();
            runOnMainSync(()->editor.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newUri(
                    editor.getContentResolver(),"file",QaMedia.uri("fixture.gif"))));
            for(int i=0;i<80 && readPublicClipPresent();i++) SystemClock.sleep(80);
            check(!readPublicClipPresent(),"system file copy is cleared after encrypted storage");
            focus(101);click("打开私人剪贴板");waitNode("粘贴第 1 条");click("粘贴第 1 条");
            verifyGif("encrypted file still pastes after the original system copy is gone");
        }
    }
    private void waitForwardText(String expected) {
        for (int i = 0; i < 80; i++) {
            if (dump().contains(expected)) return;
            SystemClock.sleep(90);
        }
        throw new AssertionError("Forward UI missing " + expected + ": " + dump());
    }
    private void forwardLaunch(Intent intent) {
        runOnMainSync(() -> editor.startActivity(intent.setPackage("dev.zhimo.ime")));
    }
    private void forwardReceive() {
        String pkg = "dev.zhimo.ime";
        android.content.pm.PackageManager pm = editor.getPackageManager();
        for (String action : new String[]{Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE}) {
            for (String type : new String[]{"text/plain","text/html","image/gif","image/avif","video/mp4","audio/ogg",
                    "application/pdf","application/zip","application/vnd.zhimo.qa","model/gltf-binary","*/*",null}) {
                Intent route = new Intent(action).setPackage(pkg).setType(type);
                List<android.content.pm.ResolveInfo> matches = pm.queryIntentActivities(route, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
                if (matches.size() != 1 || !matches.get(0).activityInfo.name.endsWith(".StickerActivity"))
                    throw new AssertionError("Wrong share targets: " + action + " " + type + " count=" + matches.size());
            }
        }
        android.net.Uri link = android.net.Uri.parse("https://example.invalid/zhimo-forward-qa");
        Intent web = new Intent(Intent.ACTION_VIEW,link).setPackage(pkg);
        check(pm.resolveActivity(web,0) == null && pm.resolveActivity(new Intent(Intent.ACTION_VIEW)
                .setDataAndType(QaMedia.uri("paper.pdf"), "application/pdf").setPackage(pkg),0) != null,
                "24 single/multiple MIME routes and local Open With, web browsing stays outside the receiver");

        Intent image = new Intent(Intent.ACTION_SEND).setType("application/octet-stream")
                .putExtra(Intent.EXTRA_STREAM, QaMedia.uri("fixture.bin")).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        runOnMainSync(() -> editor.startActivity(Intent.createChooser(image,"QA forward")));
        for (int i = 0; i < 80 && find("存入知墨") == null && find("知墨输入法") == null; i++) SystemClock.sleep(100);
        click(find("存入知墨") != null ? "存入知墨" : "知墨输入法"); click("保存"); waitNode("表情包 fixture.gif"); backToEditor();
        check(true,"selected Zhimo in Android Sharesheet and imported a GIF labelled as generic binary");

        ArrayList<android.net.Uri> files = new ArrayList<>();
        ClipData clips = ClipData.newRawUri("qa",QaMedia.uri("fixture.bin"));
        files.add(QaMedia.uri("fixture.bin"));
        for (String leaf : new String[]{"paper.pdf","payload.qz","empty.dat"}) {
            android.net.Uri uri = QaMedia.uri(leaf); files.add(uri); clips.addItem(new ClipData.Item(uri));
        }
        Intent batch = new Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM,files)
                .putExtra(Intent.EXTRA_TEXT,"forward-caption-qa https://example.invalid/clip").putExtra(Intent.EXTRA_HTML_TEXT,"<b>forward-html-qa</b>")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        batch.setClipData(clips); forwardLaunch(batch); waitForwardText("文件 4 · 文字 1"); waitForwardText("正文或 HTML 中含网页链接"); click("保存");
        waitForwardText("文件私存 3 · 文字私存 2"); click("转发诊断"); waitForwardText("application/vnd.zhimo.qa");
        check(!dump().contains("forward-caption-qa") && !dump().contains("paper.pdf") && !dump().contains("content://"),
                "mixed attachment and HTML routing, duplicate carriers collapsed, diagnostic redaction");
        click("完成"); backToEditor();

        Intent privateGif = new Intent(Intent.ACTION_SEND).setType("image/gif")
                .putExtra(Intent.EXTRA_STREAM,QaMedia.uri("fixture.gif")).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        forwardLaunch(privateGif); click("全部私存"); waitNode("知墨 · 输入兼容性验证");
        forwardLaunch(new Intent(Intent.ACTION_SEND,link)); waitNode("保存到私人剪贴板");
        Intent next = new Intent(Intent.ACTION_SEND).setType("application/pdf").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        next.setClipData(ClipData.newRawUri("qa",QaMedia.uri("paper.pdf")));
        forwardLaunch(next); click("保存到私人剪贴板"); click("保存");
        if (Build.VERSION.SDK_INT < 35) { waitForwardText("未获文件读取权限 1"); click("取消"); }
        waitNode("知墨 · 输入兼容性验证");
        check(true,"two successive forwards preserved and this sender's file access checked for this delivery");
        String inline = "data:image/png;base64," + android.util.Base64.encodeToString(QaMedia.APNG,android.util.Base64.NO_WRAP);
        forwardLaunch(new Intent(Intent.ACTION_SEND).setType("text/html").putExtra(Intent.EXTRA_TEXT,"forward-inline-qa").putExtra(Intent.EXTRA_HTML_TEXT,"<img src='" + inline + "'>"));
        click("保存"); waitNode("表情包 转发表情.png"); backToEditor();

        Intent denied = new Intent(Intent.ACTION_SEND).setType("image/gif").putExtra(Intent.EXTRA_STREAM,StickerDragSource.uri(UUID.randomUUID()));
        denied.setClipData(ClipData.newPlainText("qa",""));
        forwardLaunch(denied); click("保存"); waitForwardText("未获文件读取权限 1"); click("取消");
        forwardLaunch(new Intent(Intent.ACTION_SEND).putExtra("dev.source.CARD","never-log-this-qa-value"));
        waitForwardText("含来源自定义字段"); waitForwardText("来源没有交出可保存的文件或文字");
        check(!dump().contains("never-log-this-qa-value"),"missing grant and app-only card give actionable redacted results");
        click("完成");

        ClipData sensitive = ClipData.newPlainText("qa","forward-sensitive-qa");
        android.os.PersistableBundle flags = new android.os.PersistableBundle();
        flags.putBoolean("android.content.extra.IS_SENSITIVE",true); sensitive.getDescription().setExtras(flags);
        Intent last = new Intent(Intent.ACTION_SEND).setType("text/plain"); last.setClipData(sensitive);
        forwardLaunch(last); waitForwardText("此分享只可手动加密私存"); click("保存选中文字"); waitNode("知墨 · 输入兼容性验证");
        runOnMainSync(() -> editor.startActivity(new Intent().setClassName(pkg,pkg + ".StickerActivity")));
        click("转发诊断"); waitForwardText("含来源自定义字段");
        check(!dump().contains("forward-sensitive-qa"),"sensitive forwarding preserves the last non-sensitive receipt");
        click("清除"); click("转发诊断"); waitForwardText("暂无转发记录"); click("完成"); backToEditor();
        check(true,"private-only files, URL-only send, inline APNG, sensitive text and receipt deletion");
    }
    private void autoStickerUi() {
        Intent manage=new Intent().setClassName("dev.zhimo.ime","dev.zhimo.ime.StickerActivity");
        runOnMainSync(()->editor.startActivity(manage));
        waitNode("我的表情包");
        click(find("自动收录 · 开")==null?"自动收录":"自动收录 · 开");
        if(!waitNode("添加相册目录").isEnabled()) click(find("自动收录表情 OFF")!=null?"自动收录表情 OFF":"自动收录表情");
        click("完成"); waitNode("自动收录 · 开");
        backToEditor();
        for(int i=0;i<2;i++) {
            Intent send=new Intent(Intent.ACTION_SEND).setType("application/octet-stream").setPackage("dev.zhimo.ime")
                    .putExtra(Intent.EXTRA_STREAM,QaMedia.uri("motion.jpg")).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            runOnMainSync(()->editor.startActivity(send));
            SystemClock.sleep(550);
            waitNode("知墨 · 输入兼容性验证");
        }
        runOnMainSync(()->editor.startActivity(manage)); waitNode("表情包 motion.webp");
        check(true,"shared WebP collected without confirmation and returned to sender, including duplicate");
        backToEditor(); focus(101);
        for(String leaf:new String[]{"fixture.gif","animated"}) {
            runOnMainSync(()->{
                ClipData clip=ClipData.newUri(editor.getContentResolver(),"file",QaMedia.uri(leaf));
                if(leaf.equals("animated")) {
                    android.os.PersistableBundle marks=new android.os.PersistableBundle();
                    marks.putBoolean("android.content.extra.IS_SENSITIVE",true); clip.getDescription().setExtras(marks);
                }
                editor.getSystemService(ClipboardManager.class).setPrimaryClip(clip);
            });
            for(int i=0;i<110 && readPublicClipPresent();i++) SystemClock.sleep(80);
            check(!readPublicClipPresent(),"system copy cleared after vault write: "+leaf);
        }
        runOnMainSync(()->editor.startActivity(manage)); waitNode("表情包 fixture.gif"); waitNode("表情包 motion.webp");
        click("自动收录 · 开"); waitNode("添加相册目录");
        click(find("自动收录表情 ON")!=null?"自动收录表情 ON":"自动收录表情"); click("完成"); waitNode("自动收录");
        backToEditor();
    }
    private void backToEditor() {
        check(getUiAutomation().performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK),"system back to source");
        waitNode("知墨 · 输入兼容性验证");
    }
    private void stickerPicker() throws Exception {
        final String authority = "dev.zhimo.ime.stickers.documents";
        android.net.Uri root = android.provider.DocumentsContract.buildDocumentUri(authority, "stickers");
        android.net.Uri children = android.provider.DocumentsContract.buildChildDocumentsUri(authority, "stickers");
        boolean blocked = false;
        try (android.database.Cursor list = editor.getContentResolver().query(children, null, null, null, null)) { }
        catch (SecurityException denied) { blocked = true; }
        check(blocked, "ordinary app cannot enumerate the sticker library without system picker consent");
        TestEditorActivity target=(TestEditorActivity)editor;
        String[] names = {"fixture.gif", "motion.webp", "animated.png"};
        byte[][] expected = {QaMedia.GIF, QaMedia.WEBP, QaMedia.APNG};
        for (int i=0;i<names.length;i++) {
            target.pickedSticker=null;
            Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                    .putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI, root);
            runOnMainSync(()->editor.startActivityForResult(pick,77));
            for (int n=0; n<30 && find(names[i])==null; n++) SystemClock.sleep(120);
            if (find(names[i])==null) {
                click("Show roots");
                AccessibilityNodeInfo album=null;
                for(int n=0; n<40 && album==null; n++) {
                    for(AccessibilityWindowInfo window:getUiAutomation().getWindows()) {
                        AccessibilityNodeInfo tree=window.getRoot();
                        if(tree==null) continue;
                        for(AccessibilityNodeInfo roots:tree.findAccessibilityNodeInfosByViewId("com.android.documentsui:id/roots_list")) {
                            album=walk(roots,"知墨表情包"); if(album!=null) break;
                        }
                        if(album!=null) break;
                    }
                    if(album==null) SystemClock.sleep(100);
                }
                if(album==null) throw new AssertionError("Sticker album missing from DocumentsUI drawer");
                android.graphics.Rect hit=new android.graphics.Rect();
                album.getBoundsInScreen(hit); tap(hit.centerX(),hit.centerY());
            }
            // Oreo's DocumentsUI exposes file labels as non-clickable children of a touch-handled list.
            android.graphics.Rect fileRow=bounds(names[i]);
            tap(fileRow.centerX(),fileRow.centerY());
            for(int n=0;n<50 && target.pickedSticker==null;n++) SystemClock.sleep(100);
            android.net.Uri uri=target.pickedSticker;
            check(uri != null && authority.equals(uri.getAuthority()),"picker grants the selected sticker " + names[i]);
            try(InputStream input=editor.getContentResolver().openInputStream(uri); ByteArrayOutputStream out=new ByteArrayOutputStream()) {
                byte[] buf=new byte[256]; int n; while((n=input.read(buf))!=-1) out.write(buf,0,n);
                check(Arrays.equals(expected[i],out.toByteArray()),"file attachment byte-for-byte matches " + names[i]);
            }
            boolean readOnly=false;
            try (ParcelFileDescriptor ignored=editor.getContentResolver().openFileDescriptor(uri,"rw")) { }
            catch (FileNotFoundException | SecurityException denied) { readOnly=true; }
            check(readOnly,"selected attachment cannot be opened for writing");
        }
    }
    private void privateIntents() {
        reset(101); publicClip("public sentinel",false);
        long stamp=editor.getSystemService(ClipboardManager.class).getPrimaryClipDescription().getTimestamp();
        String selected="privateselection";
        runOnMainSync(()->((EditText)editor.findViewById(101)).setText(selected));
        android.graphics.Rect rect=bounds(selected);
        int x=rect.left+35, y=rect.centerY();
        long down=SystemClock.uptimeMillis(); points(down,MotionEvent.ACTION_DOWN,x,y);
        SystemClock.sleep(800); points(down,MotionEvent.ACTION_UP,x,y); SystemClock.sleep(350);
        if(find("存入知墨")==null && find("More options")!=null) click("More options");
        // Oreo framework EditText may omit foreign PROCESS_TEXT actions. Exercise its visible share option.
        if (Build.VERSION.SDK_INT <= 27 && find("存入知墨") == null) click("SHARE");
        click("存入知墨"); click("保存选中文字"); focus(101); waitText(101,selected);
        reset(102); click("编辑"); click("粘贴最近"); waitText(102,selected);
        check(readPublicClip().equals("public sentinel"),"long-press selection saves privately without copying");
        String shared="shared privately 😀\nsecond line";
        Intent send=new Intent(Intent.ACTION_SEND).setPackage("dev.zhimo.ime").setType("text/plain");
        send.setClipData(ClipData.newPlainText("selection",shared));
        runOnMainSync(()->editor.startActivity(send)); click("保存选中文字");
        reset(102); click("打开私人剪贴板"); clipCount(2); click("粘贴第 1 条"); waitText(102,shared);
        check(stamp==editor.getSystemService(ClipboardManager.class).getPrimaryClipDescription().getTimestamp()
                && readPublicClip().equals("public sentinel"),"private text share and paste preserve original clipboard bytes and timestamp");
    }
    private boolean readPublicClipPresent() {
        AtomicReference<Boolean> has=new AtomicReference<>(false);
        runOnMainSync(()->{
            ClipData c=editor.getSystemService(ClipboardManager.class).getPrimaryClip();
            if(c!=null && c.getItemCount()>0) {
                ClipData.Item i=c.getItemAt(0);has.set(i.getUri()!=null || i.getIntent()!=null || i.getText()!=null && i.getText().length()>0);
            }
        });return has.get();
    }
    private void publicClip(String text, boolean sensitive) {
        runOnMainSync(() -> {
            ClipData data = ClipData.newPlainText("QA", text);
            PersistableBundle extras = new PersistableBundle(); extras.putBoolean("android.content.extra.IS_SENSITIVE", sensitive);
            data.getDescription().setExtras(extras);
            editor.getSystemService(ClipboardManager.class).setPrimaryClip(data);
        });
    }
    private String readPublicClip() {
        AtomicReference<String> result = new AtomicReference<>("");
        runOnMainSync(() -> {
            ClipData clip = editor.getSystemService(ClipboardManager.class).getPrimaryClip();
            if (clip != null) result.set(clip.getItemAt(0).getText().toString());
        });
        return result.get();
    }
    private void openClips() { openTools(); click("私人剪贴板"); }
    private boolean secureImeWindow() {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new ParcelFileDescriptor.AutoCloseInputStream(
                getUiAutomation().executeShellCommand("dumpsys window windows"))))) {
            boolean ime = false; Boolean secure = null; String line;
            while ((line = reader.readLine()) != null) {
                // Drain dumpsys to EOF. API 26 disconnects UiAutomation if its writer hits a closed pipe.
                if (secure != null) continue;
                if (line.trim().startsWith("Window #")) ime = line.contains(" InputMethod}");
                if (!ime) continue;
                if (line.trim().startsWith("fl=")) {
                    secure = Arrays.asList(line.trim().substring(3).split(" ")).contains("SECURE");
                } else {
                    java.util.regex.Matcher hex = java.util.regex.Pattern.compile(" fl=#([0-9a-fA-F]+)").matcher(line);
                    if (hex.find()) secure = (Long.parseLong(hex.group(1),16) & WindowManager.LayoutParams.FLAG_SECURE) != 0;
                }
            }
            return Boolean.TRUE.equals(secure);
        } catch (IOException e) { throw new AssertionError("Cannot inspect fixture window flags"); }
    }
    private void clipCount(int count) { waitNode("已存 " + count + " 条 · 点击粘贴"); }
    private boolean clipboardIsolatedFromEditor() {
        try {
            android.content.pm.ApplicationInfo keyboard = editor.getPackageManager().getApplicationInfo("dev.zhimo.ime", 0);
            File vault = new File(keyboard.dataDir, "no_backup/private-clips/index.db");
            java.security.KeyStore keys = java.security.KeyStore.getInstance("AndroidKeyStore");
            keys.load(null);
            return keyboard.uid != android.os.Process.myUid() && !vault.canRead() && !keys.containsAlias("zhimo.clipboard.v2");
        } catch (Exception failure) { throw new AssertionError("Could not inspect test editor's sandbox", failure); }
    }
    private void autoClipboard(boolean clear) {
        reset(101); type("nihao"); waitNihao(); click("输入原始字母"); waitText(101, "nihao");
        click("打开私人剪贴板"); waitNode("从系统收存");
        check(waitNode("自动收存 ✓") != null, "automatic capture enabled by default");
        click("返回");
        runOnMainSync(() -> {
            EditText field = editor.findViewById(101);
            editor.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(field.getWindowToken(), 0);
        });
        SystemClock.sleep(360);
        publicClip("public text from foreground app", false);
        if (clear) {
            for (int i = 0; i < 60 && !readPublicClip().isEmpty(); i++) SystemClock.sleep(80);
            check(readPublicClip().isEmpty(), "successful encrypted save clears the shared clip for the foreground app");
        } else {
            SystemClock.sleep(400);
            check(readPublicClip().equals("public text from foreground app"), "standard capture preserves Android paste");
        }
        focus(101); click("打开私人剪贴板"); clipCount(1);
        check(true, "new copy reaches the vault with the keyboard hidden");
        publicClip("marked secret", true); clipCount(2);
        check(readPublicClip().equals(clear ? "" : "marked secret"), "labeled password is privately saved with the chosen clearing policy");
        click("返回"); focus(103); publicClip("password-field copy", false);
        SystemClock.sleep(450); focus(101); click("打开私人剪贴板"); clipCount(3);
        check(readPublicClip().equals(clear ? "" : "password-field copy"), "an explicitly copied password-field item is captured");
        click("返回"); click("隐身"); publicClip("incognito copy", false); SystemClock.sleep(2600);
        click("隐身 ✓"); click("打开私人剪贴板"); clipCount(3);
        check(readPublicClip().equals("incognito copy"), "incognito suspends listener without importing old text on resume");
        click("自动收存 ✓"); publicClip("manual only", false); SystemClock.sleep(2600); clipCount(3);
        check(readPublicClip().equals("manual only"), "disabling stops capture and clearing immediately");
        click("返回");
        Intent action = new Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain")
                .setClassName("dev.zhimo.ime","dev.zhimo.ime.SaveSelectionActivity")
                .putExtra(Intent.EXTRA_PROCESS_TEXT, "selected without public copy");
        runOnMainSync(() -> editor.startActivity(action)); click("保存选中文字");
        focus(101); click("打开私人剪贴板"); clipCount(4);
        check(readPublicClip().equals("manual only"), "Android selection action saves without writing a system copy");
    }
    private String shellOutput(String command) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new ParcelFileDescriptor.AutoCloseInputStream(
                getUiAutomation().executeShellCommand(command))))) {
            StringBuilder output = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) output.append(line).append('\n');
            return output.toString();
        } catch (IOException failure) { throw new AssertionError(failure); }
    }
    private String clipAppOp(String command) { return shellOutput("cmd appops " + command); }
    private final String op = "dev.zhimo.ime READ_CLIPBOARD";
    private String readOpMode() {
        return clipboardOpMode("READ_CLIPBOARD");
    }
    private String clipboardOpMode(String operation) {
        String previous = clipAppOp("get dev.zhimo.ime " + operation);
        java.util.regex.Matcher mode = java.util.regex.Pattern.compile("(?:" + operation + ": |Default mode: )(allow|foreground)").matcher(previous);
        if (!mode.find()) throw new AssertionError("Clipboard access must initially be allowed on the QA AVD: " + previous);
        return mode.group(1);
    }
    private long waitForPublicClear(long start, long timeout) {
        while (!readPublicClip().isEmpty()) {
            if (SystemClock.elapsedRealtime() - start >= timeout) return -1;
            SystemClock.sleep(10);
        }
        return SystemClock.elapsedRealtime() - start;
    }
    private void coldCopy(String mode) {
        final String text = "跨应用第一次复制 QA 😀";
        if (mode.equals("cold-copy-before")) {
            reset(101);
            EditText source = editor.findViewById(101);
            runOnMainSync(() -> {
                source.setText(text); source.selectAll();
                editor.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(source.getWindowToken(),0);
            });
            SystemClock.sleep(1200);
            check(find("工具") == null && editor.hasWindowFocus(), "copy source has focus with the keyboard hidden");
            runOnMainSync(() -> {
                if (!source.onTextContextMenuItem(android.R.id.copy)) throw new AssertionError("Copy failed");
            });
            check(text.equals(readPublicClip()), "one editor copy reaches Android during a missed notification");
            return;
        }
        boolean baseline = mode.endsWith("-baseline");
        reset(102); click("打开私人剪贴板");
        String empty = "选中文字后可存入。内容会保留到你手动删除。";
        if (mode.equals("cold-copy-remove")) {
            clipCount(1); click("删除第 1 条"); click("确认删除"); waitNode(empty);
            check(text.equals(readPublicClip()), "retention setting leaves the system copy unchanged");
            return;
        }
        if (mode.equals("cold-copy-deleted") || mode.equals("cold-copy-disabled")) {
            waitNode(empty); SystemClock.sleep(1700);
            boolean deleted = mode.equals("cold-copy-deleted");
            check(find("粘贴第 1 条") == null && (deleted ? text : "qa-disabled-period").equals(readPublicClip()),
                    deleted ? "restarting does not resurrect a deleted entry" : "restarting skips a copy made while disabled");
            if (deleted) {
                click("自动收存 ✓"); publicClip("qa-disabled-period",false); click("自动收存");
                SystemClock.sleep(450);
            }
            return;
        }
        if (baseline) {
            SystemClock.sleep(2200);
            check(find("粘贴第 1 条") == null && text.equals(readPublicClip()), "alpha41 misses the first copy still on Android");
            publicClip(text, false);
        }
        clipCount(1);
        check(waitForPublicClear(SystemClock.elapsedRealtime(), 4500) >= 0, "archived text clears the matching public copy");
        click("粘贴第 1 条"); waitText(102,text);
        check(true, baseline ? "second copy is required on alpha41" : "the original pastes after a single copy");
    }
    private org.json.JSONObject clipboardDelivery(boolean baseline) throws Exception {
        reset(101);
        runOnMainSync(() -> editor.getSystemService(InputMethodManager.class)
                .hideSoftInputFromWindow(editor.findViewById(101).getWindowToken(), 0));
        SystemClock.sleep(2200);
        check(find("工具") == null && editor.hasWindowFocus(), "source stays focused with the keyboard hidden");
        org.json.JSONArray samples = new org.json.JSONArray();
        for (int i = 0; i < 8; i++) {
            long start = SystemClock.elapsedRealtime();
            publicClip("知墨 QA " + i + "\n保留原文 😀", false);
            long elapsed = waitForPublicClear(start, 5000);
            check(elapsed >= 0, "one ordinary copy archived and cleared " + (i + 1));
            samples.put(elapsed);
        }
        SystemClock.sleep(2200);
        String original = readOpMode();
        try {
            clipAppOp("set " + op + " ignore");
            publicClip("qa-hidden-first-copy", false);
            SystemClock.sleep(250);
        } finally { clipAppOp("set " + op + " " + original); }
        long recovered = waitForPublicClear(SystemClock.elapsedRealtime(), 4500);
        check(baseline ? recovered == -1 : recovered >= 0, "hidden keyboard after Android suppresses one notification");

        String write = "dev.zhimo.ime WRITE_CLIPBOARD", originalWrite = clipboardOpMode("WRITE_CLIPBOARD");
        try {
            clipAppOp("set " + write + " ignore");
            publicClip("qa-first-while-clear-denied", false);
            SystemClock.sleep(700);
            publicClip("qa-next-while-clear-denied", false);
            SystemClock.sleep(700);
            check(readPublicClip().equals("qa-next-while-clear-denied"), "newer copy remains while system denies clearing");
        } finally { clipAppOp("set " + write + " " + originalWrite); }
        long cleared = waitForPublicClear(SystemClock.elapsedRealtime(), 4500);
        check(baseline ? cleared == -1 : cleared >= 0, "previously denied clear after access returns");
        return new org.json.JSONObject().put("copyToClearedMs", samples).put("missedNotificationRecoveryMs", recovered)
                .put("deniedClearRecoveryMs", cleared).put("recoveryTimeoutMs", 4500);
    }
    private void missedPasswordCopy() {
        reset(101); focus(103);
        String original = readOpMode();
        try {
            clipAppOp("set " + op + " ignore");
            publicClip("qa-missed-password", false);
            focus(101);
        } finally { clipAppOp("set " + op + " " + original); }
        click("打开私人剪贴板"); clipCount(1);
        check(secureImeWindow(), "a missed unmarked copy from the password editor is recovered after leaving the field");
    }
    private void firstCopy(boolean clear) {
        reset(101);
        String original = readOpMode();
        String first = "qa-first-copy";
        final EditText source = editor.findViewById(101);
        runOnMainSync(() -> { source.setText(first); source.selectAll(); });
        try {
            clipAppOp("set " + op + " ignore");
            if (!clipAppOp("get " + op).contains("READ_CLIPBOARD: ignore")) throw new AssertionError("Cannot suspend Android clipboard delivery");
            runOnMainSync(() -> {
                if (!source.onTextContextMenuItem(android.R.id.copy)) throw new AssertionError("Editor copy failed");
                editor.startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS));
            });
            boolean settingsVisible = false;
            for (int i = 0; i < 100 && !settingsVisible; i++) {
                AccessibilityNodeInfo active = getUiAutomation().getRootInActiveWindow();
                settingsVisible = active != null && "com.android.settings".contentEquals(active.getPackageName());
                if (!settingsVisible) SystemClock.sleep(80);
            }
            check(settingsVisible, "switched to Android Settings immediately after one editor copy");
        } finally { clipAppOp("set " + op + " " + original); }
        shellOutput("am start -W --activity-reorder-to-front --activity-single-top -n dev.zhimo.ime.test/dev.zhimo.ime.TestEditorActivity");
        for (int i = 0; i < 100 && !editor.hasWindowFocus(); i++) SystemClock.sleep(80);
        if (!editor.hasWindowFocus()) throw new AssertionError("Could not return to original copy source");
        focus(101); click("打开私人剪贴板"); clipCount(1);
        check(true, "focus and panel opening recover the first copy without another copy or manual import");
        if (clear) {
            for (int i = 0; i < 60 && !readPublicClip().isEmpty(); i++) SystemClock.sleep(50);
            check(readPublicClip().isEmpty(), "recovered copy clears the system clipboard after saving");
        } else {
            check(first.equals(readPublicClip()), "keep-system policy retains the original shared clip");
            click("删除第 1 条"); click("确认删除");
            click("返回"); click("打开私人剪贴板"); waitNode("选中文字后可存入。内容会保留到你手动删除。");
            SystemClock.sleep(400);
            check(find("删除第 1 条") == null && first.equals(readPublicClip()), "opening again does not resurrect a deleted item from the system clipboard");
            publicClip(first, false); clipCount(1);
        }
        publicClip("qa-second", false); clipCount(2);
        publicClip(first, false);
        if (clear) {
            for (int i = 0; i < 60 && !readPublicClip().isEmpty(); i++) SystemClock.sleep(50);
        } else SystemClock.sleep(300);
        clipCount(2);
        runOnMainSync(() -> source.setSelection(source.length()));
        click("粘贴第 1 条"); waitText(101, first + first);
        check(true, "open list updates and copying identical text again makes it newest without a duplicate row");
        try {
            clipAppOp("set " + op + " ignore");
            publicClip("qa-transient-read", false);
            click("打开私人剪贴板"); waitNode("从系统收存");
        } finally { clipAppOp("set " + op + " " + original); }
        clipCount(3);
        check(true, "visible clipboard recovers from a temporarily denied read without tapping again");
        click("自动收存 ✓"); publicClip("qa-while-disabled", false); click("自动收存");
        click("返回"); click("打开私人剪贴板"); clipCount(3);
        check("qa-while-disabled".equals(readPublicClip()), "re-enabling auto capture does not save or clear the disabled-period copy");
        click("返回");
    }
    private void waitStickerPreview() {
        waitNode((android.os.Build.VERSION.SDK_INT >= 28 ? "动图预览 " : "表情预览 ") + "fixture.gif");
    }
    private void privateClipboard() {
        final String saved = "仅保存在测试设备 😀", sentinel = "system-fixture";
        reset(101); publicClip(sentinel, false);
        runOnMainSync(() -> { EditText e = editor.findViewById(101); e.setText(saved); e.selectAll(); });
        SystemClock.sleep(250); click("编辑"); click("私密复制"); click("私密剪切"); waitText(101, "");
        check(readPublicClip().equals(sentinel), "private copy and cut leave the system clipboard intact");
        click("粘贴最近"); waitText(101, saved); check(readPublicClip().equals(sentinel), "recent paste uses only the selected editor");
        reset(101); openClips(); clipCount(1);
        check(clipboardIsolatedFromEditor(), "foreground editor has no access to the private file or the IME key");
        check(find(saved) == null, "private previews omit text from accessibility metadata");
        check(secureImeWindow(), "private panel sets the Android secure window flag");
        click("置顶第 1 条"); waitNode("取消置顶第 1 条");
        click("从系统收存"); clipCount(2); waitNode("取消置顶第 1 条");
        check(true, "explicit import preserves the pinned group");
        click("按时间"); waitNode("取消置顶第 2 条"); waitNode("粘贴第 1 条");
        click("置顶优先"); waitNode("取消置顶第 1 条");
        check(true, "temporary chronological order exposes a new clip without unpinning the older one");
        publicClip("another-system-copy", false); SystemClock.sleep(300); clipCount(2);
        publicClip("sensitive-fixture", true); click("从系统收存"); SystemClock.sleep(350); clipCount(2);
        check(true, "no passive history and marked-sensitive imports are refused");
        // Touch the preview itself. Sensitive accessibility nodes intentionally omit the actual text.
        android.graphics.Rect pin = bounds("取消置顶第 1 条"); tap(pin.left - 20, pin.centerY()); waitText(101, saved);
        check(readPublicClip().equals("sensitive-fixture"), "pinned item inserts without replacing system content");
        reset(101); click("编辑"); click("粘贴最近"); waitText(101, sentinel);
        check(true, "recent paste respects copy order independently of pinning");
        runOnMainSync(() -> { ((TestEditorActivity)editor).shortSelection = true; ((EditText)editor.findViewById(101)).selectAll(); });
        SystemClock.sleep(250); click("私密剪切"); SystemClock.sleep(300);
        check(text(101).equals(sentinel), "cut preserves the source when an editor returns only part of a selection");
        runOnMainSync(() -> ((TestEditorActivity)editor).shortSelection = false);
        reset(101); openClips(); click("删除第 2 条"); click("取消"); clipCount(2);
        click("删除第 2 条"); click("确认删除"); clipCount(1);
        click("清空"); click("取消"); clipCount(1); check(true, "delete and clear require explicit confirmation");
        focus(103); click("编辑");
        check(!waitNode("私密复制").isEnabled() && !waitNode("私密剪切").isEnabled() && !waitNode("粘贴最近").isEnabled()
                && !waitNode("私人剪贴板").isEnabled(), "password editor blocks access to saved clips");
        focus(101); click("隐身"); click("编辑"); check(!waitNode("私人剪贴板").isEnabled(), "incognito blocks private history");
        click("返回"); click("隐身 ✓"); openClips(); clipCount(1); click("清空"); click("确认清空");
        waitNode("选中文字后可存入。内容会保留到你手动删除。"); check(true, "explicit clear removes pinned contents too");
    }
    private void ergonomics() {
        focus(101); SystemClock.sleep(350);
        click("中/En"); reset(101);
        android.graphics.Rect q = bounds("q");
        tap(q.left + 1, q.top + 1); waitText(101, "q");
        check(text(101).equals("q"), "key visual gutters accept touch input");
        reset(101); click("↑"); click("A"); click("B"); waitText(101, "AB");
        check(find("⇪") != null, "one tap locks English uppercase");
        click("⇪"); click("c"); click("d"); waitText(101, "ABcd");
        check(find("a") != null, "a second tap restores lowercase");
        reset(101); type("abc"); waitText(101, "abc"); click("编辑"); capture("keyboard-editor");
        click("全选"); click("私密复制"); click("移到行尾"); click("粘贴最近"); waitText(101, "abcabc");
        check(text(101).equals("abcabc"), "editor panel selects copies and pastes on explicit action");
        click("全选"); click("私密剪切"); waitText(101, ""); click("粘贴最近"); waitText(101, "abcabc");
        check(text(101).equals("abcabc"), "editor panel cut and paste preserve the selected text");
        click("返回"); click("表情"); capture("keyboard-emoji"); click("😀"); waitText(101, "abcabc😀");
        click("手势"); click("👍"); waitText(101, "abcabc😀👍"); click("返回");
        click("删除"); waitText(101, "abcabc😀");
        check(text(101).equals("abcabc😀"), "emoji categories insert symbols and backspace deletes a complete emoji");
        click("工具"); capture("keyboard-tools"); click("键盘调整"); capture("keyboard-resize"); click("恢复默认尺寸"); click("返回");
        check(find("q") != null, "keyboard resizing controls return to the live layout");
        click("工具"); click("设置"); waitNode("键盘设置"); capture("keyboard-settings"); click("独立数字行"); click("返回");
        focus(101); reset(101); click("1"); click("2"); waitText(101, "12");
        check(text(101).equals("12") && find("q") != null, "optional number row is reachable above the alphabet keyboard");
        click("工具"); click("设置"); click("独立数字行"); click("返回"); focus(101);
        focus(103); click("编辑");
        check(!waitNode("私密复制").isEnabled() && !waitNode("私密剪切").isEnabled(), "sensitive fields disable copy and cut controls");
        focus(101); click("En/中");
    }
    private void points(long down, int action, int... xy) {
        int size = xy.length / 2;
        MotionEvent.PointerProperties[] fingers = new MotionEvent.PointerProperties[size];
        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[size];
        for (int i = 0; i < size; i++) {
            fingers[i] = new MotionEvent.PointerProperties(); fingers[i].id = i; fingers[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            coords[i] = new MotionEvent.PointerCoords(); coords[i].x = xy[2*i]; coords[i].y = xy[2*i+1]; coords[i].pressure = 1; coords[i].size = 1;
        }
        MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, size, fingers, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
        try { if (!getUiAutomation().injectInputEvent(event, true)) throw new AssertionError("Touch injection failed"); }
        finally { event.recycle(); }
    }
    private void overlap(android.graphics.Rect first, android.graphics.Rect second) {
        long down = SystemClock.uptimeMillis(); int x = first.centerX(), y = first.centerY(), u = second.centerX(), v = second.centerY();
        points(down, MotionEvent.ACTION_DOWN, x, y);
        points(down, MotionEvent.ACTION_POINTER_DOWN | 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT, x, y, u, v);
        points(down, MotionEvent.ACTION_POINTER_UP | 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT, x, y, u, v);
        points(down, MotionEvent.ACTION_UP, x, y);
    }
    private void stroke(int x, int y, int u, int v) {
        long down = SystemClock.uptimeMillis(); points(down, MotionEvent.ACTION_DOWN, x, y);
        points(down, MotionEvent.ACTION_MOVE, (x+u)/2, (y+v)/2);
        points(down, MotionEvent.ACTION_MOVE, u, v); points(down, MotionEvent.ACTION_UP, u, v);
    }
    private void editorType(int type) {
        runOnMainSync(() -> { EditText field = editor.findViewById(101); field.setInputType(type); });
        reset(101);
    }
    private AccessibilityNodeInfo waitNihao() {
        for (int i = 0; i < 60; i++) {
            AccessibilityNodeInfo n = find("你好，候选");
            if (n == null) n = find("你好，个人记忆");
            if (n != null) return n;
            SystemClock.sleep(70);
        }
        throw new AssertionError("Expected 你好 in the candidate strip");
    }
    private void symbolViewport() {
        reset(101); chooseProfile("讯飞习惯");
        if (find("9 → 26") != null) switchLayout("9 → 26");
        if (find("En/中") != null) click("En/中");
        type("nihao");
        android.graphics.Rect first = new android.graphics.Rect(); waitNihao().getBoundsInScreen(first);
        check(first.contains(bounds("Q").centerX(), first.centerY()) && candidateControlsOnly(),
                "candidate starts at Q at this viewport width");
        click("输入原始字母"); waitText(101, "nihao"); click("符");
        click("全部符号分类");
        AccessibilityNodeInfo menu = waitNode("常用");
        if (find("数学") == null) {
            while (menu != null && !menu.isScrollable()) menu = menu.getParent();
            if (menu == null || !menu.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD))
                throw new AssertionError("Category menu did not scroll in landscape");
        }
        click("数学"); click("+"); click("下一页符号");
        String sample = null;
        for (String symbol : new String[]{"∓", "√", "∑", "%"}) if (find(symbol) != null) { sample = symbol; break; }
        check(sample != null, "second symbol page exposes usable keys");
        click(sample); waitText(101, "nihao+" + sample);
        android.graphics.Point display = new android.graphics.Point();
        java.util.concurrent.atomic.AtomicInteger nav = new java.util.concurrent.atomic.AtomicInteger();
        runOnMainSync(() -> {
            editor.getWindowManager().getDefaultDisplay().getRealSize(display);
            android.view.WindowInsets insets = editor.getWindow().getDecorView().getRootWindowInsets();
            if (insets != null) nav.set(insets.getStableInsetBottom());
        });
        android.graphics.Rect next = bounds("下一页符号"), back = bounds("返回");
        check(next.height() > 0 && back.bottom <= display.y - nav.get() + 1,
                "symbol navigation clears system bars at " + display.x + "x" + display.y);
        capture("keyboard-symbol-viewport"); click("返回"); waitNode("Q");
    }
    private void compositionDetails() {
        reset(101); chooseProfile("讯飞习惯");
        if (find("9 → 26") != null) switchLayout("9 → 26");
        if (find("En/中") != null) click("En/中");
        type("nihao"); waitNihao();
        android.graphics.Rect q = bounds("Q"), first = new android.graphics.Rect(); waitNihao().getBoundsInScreen(first);
        check(first.left <= q.centerX() && first.right > q.centerX() && candidateControlsOnly(),
                "iFlytek first candidate covers Q with no menu or privacy shortcut");
        capture("keyboard-iflytek-composing");
        click("输入原始字母"); waitText(101, "nihao"); waitNode("下一项");
        check(text(101).equals("nihao"), "soft return commits raw pinyin once and restores editor action");
        reset(101); type("github"); key(KeyEvent.KEYCODE_ENTER); type("nihao"); key(KeyEvent.KEYCODE_SPACE);
        waitText(101, "github你好"); check(true, "hardware return and space keep literal and Chinese boundaries");
        reset(101); type("GitHub"); key(KeyEvent.KEYCODE_NUMPAD_ENTER); waitText(101, "GitHub"); waitNode("下一项");
        check(true, "keypad enter preserves mixed-case raw letters");
        reset(101); type("xi"); sendKeyDownUpSync(KeyEvent.KEYCODE_APOSTROPHE); type("an"); key(KeyEvent.KEYCODE_ENTER);
        waitText(101,"xi'an"); check(true, "literal return preserves explicit pinyin apostrophe");
        focus(105); type("beijing"); click("输入原始字母"); waitText(105,"beijing");
        AtomicReference<String> hint = new AtomicReference<>();
        runOnMainSync(() -> hint.set(((EditText)editor.findViewById(105)).getHint().toString()));
        check(!"搜索动作已收到".equals(hint.get()), "first return in search does not trigger search");
        click("搜索"); runOnMainSync(() -> hint.set(((EditText)editor.findViewById(105)).getHint().toString()));
        check("搜索动作已收到".equals(hint.get()), "next return executes the real search action");
        reset(101); type("ni"); AccessibilityNodeInfo old = waitDescription("，候选");
        android.graphics.Rect oldRect = new android.graphics.Rect(); old.getBoundsInScreen(oldRect);
        long down = SystemClock.uptimeMillis();
        points(down, MotionEvent.ACTION_DOWN, oldRect.centerX(), oldRect.centerY());
        type("hao"); waitNihao();
        points(down, MotionEvent.ACTION_UP, oldRect.centerX(), oldRect.centerY());
        check(text(101).equals("nihao"), "finger held across a result revision cannot commit a replacement word");
        click("清空拼音"); waitText(101, ""); switchLayout("26 → 9"); type("64426");
        click("输入原始数字"); waitText(101, "64426");
        check(true,"nine-key return commits the original digits");
        switchLayout("9 → 26"); reset(101); click("符"); click("数学符号"); click("下一页符号"); click("∫");
        waitText(101, "∫"); check(true, "next page commits an integral without leaving the symbol panel");
        click("上一页符号"); android.graphics.Rect plus = bounds("+"), ge = bounds("≥");
        drag(ge.centerX(),plus.centerY(),plus.centerX(),plus.centerY()); waitNode("∫");
        check(text(101).equals("∫"), "swiping across symbol keys changes pages without inserting a symbol");
        click("全部符号分类"); click("序号"); click("①"); waitText(101,"∫①");
        capture("keyboard-symbol-library");
        check(true, "category menu opens a distant category and inserts a circled number");
        click("全部符号分类"); click("最近"); click("∫"); waitText(101,"∫①∫");
        check(true, "recent symbol can be inserted repeatedly within the same editor");
        click("返回"); focus(103); click("符"); click("全部符号分类");
        check(find("最近") == null && find("序号") == null && find("编程") != null,
                "password symbols offer ASCII categories and hide recent picks");
        click("英文"); click("返回");
        reset(101); chooseProfile("知墨默认");
    }
    private int capWidth(android.graphics.Rect key) {
        android.graphics.Bitmap screen = getUiAutomation().takeScreenshot();
        if (screen == null) throw new AssertionError("Cannot capture key surface");
        try {
            // On the test AVD the light iFly cap is white and the surrounding keyboard is grey.
            int y = key.top + key.height() / 3;
            int first = key.right, last = key.left - 1;
            for (int x = key.left; x < key.right; x++) {
                int pixel = screen.getPixel(x, y);
                if (android.graphics.Color.red(pixel) >= 248 && android.graphics.Color.green(pixel) >= 248
                        && android.graphics.Color.blue(pixel) >= 248) {
                    first = Math.min(first, x); last = x;
                }
            }
            if (last < first) throw new AssertionError("White key face not detected");
            return last - first + 1;
        } finally { screen.recycle(); }
    }
    private String hapticHistory() {
        String dump = shellOutput("dumpsys vibrator_manager");
        int begin = dump.indexOf("Recent vibrations:"), end = dump.indexOf("Aggregated vibration history:", begin);
        if (begin < 0 || end <= begin) throw new AssertionError("Missing API 35 vibration history");
        StringBuilder history = new StringBuilder();
        for (String line : dump.substring(begin, end).split("\n"))
            if (line.contains("dev.zhimo.ime (uid=")) history.append(line.trim()).append('\n');
        return history.toString();
    }
    private String measureHaptic(org.json.JSONObject result, String name, Runnable action, boolean expected) throws Exception {
        SystemClock.sleep(400);
        List<String> prior = Arrays.asList(hapticHistory().split("\n"));
        action.run();
        SystemClock.sleep(360);
        List<String> newEntries = new ArrayList<>();
        for (String record : hapticHistory().split("\n"))
            if (!record.isEmpty() && !prior.contains(record)) newEntries.add(record);
        check(newEntries.size() == (expected ? 1 : 0), name + " vibration records: " + newEntries);
        String effect = "none";
        if (expected) {
            String record = newEntries.get(0);
            int start = record.indexOf("played: "), end = record.indexOf(" | original:", start);
            if (start < 0 || end <= start) throw new AssertionError("No played effect: " + record);
            effect = record.substring(start + 8, end);
        }
        result.put(name, effect);
        return effect;
    }
    private void hapticSettings(String current) {
        openTools(); click("设置"); waitNode("键盘设置");
        String button = "触感方式  ·  " + current;
        for (int i = 0; i < 9 && find(button) == null; i++) swipe(540, 1720, 540, 810);
        waitNode(button);
    }
    private void tapKey(String name) {
        android.graphics.Rect key = bounds(name);
        tap(key.centerX(), key.centerY());
    }
    private org.json.JSONObject hapticChoices(boolean baseline) throws Exception {
        org.json.JSONObject observations = new org.json.JSONObject();
        final String firm = "清脆加强", pulse = "强劲短振", control = "触感方式  ·  ";
        reset(101);
        String initial = defaultFeel();
        hapticSettings(initial);
        if (!initial.equals(firm)) { click(control + initial); click(firm); }
        if (waitNode("按键轻触反馈").isChecked()) click("按键轻触反馈");
        click(control + firm);
        String nativeEffect = measureHaptic(observations, "selectFirmFromOff", () -> click(firm), !baseline);
        check(waitNode("按键轻触反馈").isChecked() != baseline, "choosing a style sets switch " + !baseline);
        if (baseline) click("按键轻触反馈");
        key(KeyEvent.KEYCODE_BACK); reset(101);
        String firmKey = measureHaptic(observations, "firmKey", () -> tapKey("q"), true);
        waitText(101, "q");
        if (baseline) return observations;
        check(nativeEffect.equals(firmKey), "firm preview and Q use identical effect");
        reset(101); hapticSettings(firm); click(control + firm);
        String pulseEffect = measureHaptic(observations, "selectPulse", () -> click(pulse), true);
        check(!nativeEffect.equals(pulseEffect), "pulse is different from native click");
        key(KeyEvent.KEYCODE_BACK); reset(101);
        String ordinary = measureHaptic(observations, "pulseKey", () -> tapKey("q"), true);
        waitText(101, "q");
        check(pulseEffect.equals(ordinary), "pulse preview and Q use identical effect");
        reset(101); click("En/中"); type("nihao");
        String label = find("你好，个人记忆") == null ? "你好，候选" : "你好，个人记忆";
        waitNode(label);
        String picked = measureHaptic(observations, "candidate", () -> tapKey(label), true);
        waitText(101, "你好");
        check(picked.equals(ordinary), "successful candidate uses strong pulse");
        reset(101); click("中/En");
        shellOutput("settings put system keyboard_vibration_enabled 0"); SystemClock.sleep(400);
        measureHaptic(observations, "keyWithKeyboardVibrationOff", () -> tapKey("q"), false);
        waitText(101, "q"); reset(101); hapticSettings(pulse); click(control + pulse);
        String hint = "请在系统设置中开启触感和键盘振动";
        measureHaptic(observations, "previewWithKeyboardVibrationOff", () -> {
            click(pulse);
            boolean visible = find(hint) != null || shellOutput("dumpsys notification --noredact").contains(hint);
            check(visible, "disabled keyboard vibration shows a settings hint");
        }, false);
        observations.put("disabledPreviewHint", hint);
        return observations;
    }
    private org.json.JSONObject lightTap(boolean seed) throws Exception {
        org.json.JSONObject result = new org.json.JSONObject();
        reset(101);
        if (seed) {
            hapticSettings("长振动");
            click("振动时长  ·  60 毫秒"); click("40 毫秒");
            click("触感方式  ·  长振动"); click("标准");
            check(!waitNode("按键音").isChecked(), "old Standard profile is silent");
            key(KeyEvent.KEYCODE_BACK); reset(101);
            measureHaptic(result, "standardQ", () -> tapKey("q"), true);
            return result;
        }
        String tap = measureHaptic(result, "upgradedQ", () -> tapKey("q"), true);
        checkLightEffect(tap);
        waitText(101, "q"); reset(101); hapticSettings("轻巧点按");
        check(!waitNode("按键音").isChecked() && find("振动时长  ·  40 毫秒") == null,
                "Standard upgrades to silent Light Tap; long duration is hidden");
        click("按键音"); click("触感方式  ·  轻巧点按");
        check(measureHaptic(result, "preview", () -> click("轻巧点按"), true).equals(tap),
                "preview matches the real key");
        check(!waitNode("按键音").isChecked(), "choosing Light Tap turns sound off");
        key(KeyEvent.KEYCODE_BACK); reset(101); click("En/中"); type("nihao");
        String candidate = find("你好，个人记忆") == null ? "你好，候选" : "你好，个人记忆";
        waitNode(candidate);
        check(measureHaptic(result, "pick", () -> tapKey(candidate), true).equals(tap),
                "one light tap on a successful pick");
        waitText(101, "你好"); reset(101); click("中/En");
        repeatAndMuteChecks(result, tap);
        return result;
    }
    private void checkLightEffect(String effect) {
        android.os.Vibrator motor = editor.getSystemService(android.os.Vibrator.class);
        if (motor.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK))
            check(effect.contains("TICK(scale=0.40"), "scaled light tick");
        else if (motor.areAllEffectsSupported(VibrationEffect.EFFECT_TICK) == android.os.Vibrator.VIBRATION_EFFECT_SUPPORT_YES)
            check(effect.contains("TICK"), "hardware tick");
        else if (motor.hasAmplitudeControl()) check(effect.contains("Step=8ms(amplitude=0.25"), "short low-amplitude fallback");
    }
    private org.json.JSONObject longVibration(boolean seed) throws Exception {
        org.json.JSONObject result = new org.json.JSONObject();
        reset(101);
        if (seed) {
            hapticSettings("清脆加强"); click("触感方式  ·  清脆加强"); click("强劲短振");
            check(waitNode("按键轻触反馈").isChecked(), "alpha31 firm haptics enabled");
            key(KeyEvent.KEYCODE_BACK); reset(101); keyboardSound(true);
            String old = measureHaptic(result, "previousKey", () -> tapKey("q"), true);
            check(old.contains("Step=26ms"), "alpha31 key used its 26 ms pulse");
            return result;
        }
        String migrated = measureHaptic(result, "migratedKey", () -> tapKey("q"), true);
        boolean lightDefault = defaultFeel().equals("轻巧点按");
        check(migrated.contains(lightDefault ? "Step=26ms" : "Step=60ms"), "upgraded key uses expected effect");
        waitText(101, "q"); reset(101);
        if (lightDefault) {
            hapticSettings("强劲短振"); click("触感方式  ·  强劲短振"); click("长振动");
        } else hapticSettings("长振动");
        int current = 60;
        for (int duration : new int[]{40, 80, 100}) {
            String control = "振动时长  ·  " + current + " 毫秒";
            for (int i = 0; i < 7 && find(control) == null; i++) swipe(540, 1720, 540, 800);
            click(control);
            String effect = measureHaptic(result, "preview" + duration, () -> click(duration + " 毫秒"), true);
            check(effect.contains("Step=" + duration + "ms"), "trial duration matches " + duration);
            current = duration;
        }
        key(KeyEvent.KEYCODE_BACK); reset(101);
        String keyPulse = measureHaptic(result, "key100", () -> tapKey("q"), true);
        check(keyPulse.contains("Step=100ms"), "Q uses chosen 100 ms"); waitText(101, "q");
        reset(101); click("En/中"); type("nihao");
        String candidate = find("你好，个人记忆") == null ? "你好，候选" : "你好，个人记忆";
        waitNode(candidate);
        check(measureHaptic(result, "candidate100", () -> tapKey(candidate), true).equals(keyPulse),
                "candidate pulse matches Q");
        waitText(101, "你好"); reset(101); click("中/En");
        repeatAndMuteChecks(result, keyPulse);
        return result;
    }
    private void repeatAndMuteChecks(org.json.JSONObject result, String expectedEffect) throws Exception {
        // Fill the synthetic editor directly so only the ensuing gesture can produce a new haptic.
        String digits = "1234567890123456789012345678901234567890";
        runOnMainSync(() -> {
            EditText field = editor.findViewById(101);
            field.setText(digits); field.setSelection(digits.length());
        });
        android.graphics.Rect delete = bounds("删除");
        SystemClock.sleep(380);
        List<String> before = Arrays.asList(hapticHistory().split("\n"));
        long down = SystemClock.uptimeMillis();
        points(down, MotionEvent.ACTION_DOWN, delete.centerX(), delete.centerY());
        SystemClock.sleep(1350);
        points(down, MotionEvent.ACTION_UP, delete.centerX(), delete.centerY());
        SystemClock.sleep(180);
        String settled = hapticHistory(), afterText = text(101);
        int repeatPulses = 0;
        for (String line : settled.split("\n")) {
            if (line.isEmpty() || before.contains(line)) continue;
            check(line.contains(expectedEffect), "delete uses selected effect");
            repeatPulses++;
        }
        int removed = digits.length() - afterText.length();
        check(repeatPulses >= 3 && repeatPulses < removed, "held delete pulses are spaced, removed=" + removed + " pulses=" + repeatPulses);
        result.put("heldDeleteCharacters", removed); result.put("heldDeletePulses", repeatPulses);
        SystemClock.sleep(500);
        check(settled.equals(hapticHistory()) && afterText.equals(text(101)), "no further deletion or haptic after release");
        result.put("quietAfterReleaseMs", 500);
        for (String systemSwitch : new String[]{"keyboard_vibration_enabled", "haptic_feedback_enabled"}) {
            shellOutput("settings put system " + systemSwitch + " 0"); SystemClock.sleep(400);
            try {
                reset(101); measureHaptic(result, systemSwitch + "Off", () -> tapKey("q"), false);
                waitText(101, "q");
            } finally {
                shellOutput("settings put system " + systemSwitch + " 1"); SystemClock.sleep(350);
            }
        }
    }
    private void responsePhase(org.json.JSONObject result, String key, boolean downExpected) throws Exception {
        android.graphics.Rect target = bounds(key);
        SystemClock.sleep(360);
        String prior = hapticHistory(), starting = text(101);
        long down = SystemClock.uptimeMillis(); points(down, MotionEvent.ACTION_DOWN, target.centerX(), target.centerY());
        boolean gotDown;
        try {
            SystemClock.sleep(260);
            gotDown = !hapticHistory().equals(prior);
            check(text(101).equals(starting), key + " does not commit before release");
        } finally { points(down, MotionEvent.ACTION_UP, target.centerX(), target.centerY()); }
        waitText(101, starting + key);
        SystemClock.sleep(360);
        check(gotDown == downExpected && !hapticHistory().equals(prior),
                key + " vibration requested on " + (gotDown ? "press" : "release"));
        result.put(key, gotDown ? "down" : "up");
    }
    private org.json.JSONArray commitTimes(android.graphics.Rect key) throws Exception {
        EditText field = editor.findViewById(101);
        java.util.concurrent.BlockingQueue<Long> edits = new java.util.concurrent.LinkedBlockingQueue<>();
        android.text.TextWatcher watcher = new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (count == 1) edits.offer(SystemClock.uptimeMillis());
            }
            public void afterTextChanged(android.text.Editable editable) { }
        };
        runOnMainSync(() -> field.addTextChangedListener(watcher));
        org.json.JSONArray samples = new org.json.JSONArray();
        try {
            for (int i = 0; i < 36; i++) {
                long down = SystemClock.uptimeMillis(); points(down, MotionEvent.ACTION_DOWN, key.centerX(), key.centerY());
                long up = SystemClock.uptimeMillis(); points(down, MotionEvent.ACTION_UP, key.centerX(), key.centerY());
                Long changed = edits.poll(2, java.util.concurrent.TimeUnit.SECONDS);
                if (changed == null || changed < up) throw new AssertionError("Missing release commit");
                if (i >= 4) samples.put(changed - up);
            }
        } finally { runOnMainSync(() -> field.removeTextChangedListener(watcher)); }
        return samples;
    }
    private String defaultFeel() throws android.content.pm.PackageManager.NameNotFoundException {
        int version = editor.getPackageManager().getPackageInfo("dev.zhimo.ime", 0).versionCode;
        if (version >= 33) return "轻巧点按";
        return version == 32 ? "长振动" : "清脆加强";
    }
    private void defaultHaptic(org.json.JSONObject result, android.graphics.Rect key, boolean baseline) throws Exception {
        SystemClock.sleep(360);
        String prior = hapticHistory();
        tap(key.centerX(), key.centerY());
        SystemClock.sleep(380);
        String after = hapticHistory().trim();
        check(!after.equals(prior.trim()), "system vibrator registered the default Q key effect");
        String last = after.substring(after.lastIndexOf('\n') + 1);
        int start = last.indexOf("played: "), end = last.indexOf(" | original:", start);
        if (start < 0 || end < 0) throw new AssertionError("Missing played vibration: " + last);
        String effect = last.substring(start + "played: ".length(), end);
        result.put("defaultVibrationEffect", effect);
        android.os.Vibrator vibrator = editor.getSystemService(android.os.Vibrator.class);
        if (defaultFeel().equals("轻巧点按")) {
            checkLightEffect(effect);
        } else if (defaultFeel().equals("长振动")) {
            check(effect.contains("Step=60ms"), "default long pulse requests 60 ms");
        } else if (!baseline && vibrator.areEffectsSupported(android.os.VibrationEffect.EFFECT_HEAVY_CLICK)[0]
                == android.os.Vibrator.VIBRATION_EFFECT_SUPPORT_YES)
            check(effect.contains("HEAVY_CLICK"), "strong preset selects the HAL-supported HEAVY_CLICK");
        final String setting = "system keyboard_vibration_enabled";
        String original = shellOutput("settings get " + setting).trim();
        try {
            shellOutput("settings put " + setting + " 0"); SystemClock.sleep(250);
            String muted = hapticHistory();
            tap(key.centerX(), key.centerY()); SystemClock.sleep(380);
            String mutedAfter = hapticHistory();
            boolean registered = !muted.equals(mutedAfter);
            if (baseline) {
                String entry = mutedAfter.trim();
                result.put("systemMutedBaselineRecord", registered
                        ? entry.substring(entry.lastIndexOf('\n') + 1).split("\\|")[2].trim() : "none");
            } else check(!registered, "system keyboard-vibration switch stops requests");
            result.put("newVibrationRecordWhileSystemMuted", registered);
        } finally {
            shellOutput(original.equals("null") ? "settings delete " + setting : "settings put " + setting + " " + original);
            SystemClock.sleep(220);
        }
    }
    private org.json.JSONObject touchResponse(boolean baseline) throws Exception {
        reset(101); waitNode("q");
        android.graphics.Rect q = bounds("q"), w = bounds("w"), e = bounds("e"), a = bounds("a");
        org.json.JSONObject result = new org.json.JSONObject();
        result.put("qCellWidthPx", q.width()); result.put("qFaceWidthPx", capWidth(q));
        result.put("qCellLeftPx", q.left);
        int width = editor.getResources().getDisplayMetrics().widthPixels;
        int edge = Math.round(width * 10f / 1200) - 1;
        tap(edge, q.centerY()); tap(width - edge - 1, q.centerY());
        String outside = text(101);
        check(outside.equals(baseline ? "" : "qp"), "tap just outside original outer columns commits " + (outside.isEmpty() ? "nothing" : outside));
        result.put("originalOuterEdgeHits", outside.length());
        reset(101);
        // Sample both halves of a vertical, horizontal and staggered visual gutter.
        tap(q.right - 1, q.centerY()); tap(w.left, w.centerY());
        tap(q.centerX(), q.bottom - 1); tap(a.centerX(), a.top);
        tap(a.left, a.centerY()); tap(a.right - 1, a.centerY());
        waitText(101, "qwqaaa"); check(true, "6/6 seam and staggered-edge taps resolved");

        reset(101); long down = SystemClock.uptimeMillis();
        points(down, MotionEvent.ACTION_DOWN, q.right - 1, q.centerY());
        points(down, MotionEvent.ACTION_UP, w.left + 1, w.centerY()); waitText(101, "q");
        int distance = Math.min(ViewConfiguration.get(editor).getScaledTouchSlop() - 2, w.width() / 6);
        stroke(q.centerX(), q.centerY(), w.left + distance, w.centerY());
        String crossing = textAfterSettling(2);
        result.put("shallowSlide", crossing.substring(1));
        result.put("slideDistanceIntoWpx", distance);
        check((baseline ? crossing.equals("qq") || crossing.equals("qw") : crossing.equals("qw")),
                "2px jitter stays on Q; intentional shallow crossing at " + distance + "px chooses " + crossing.substring(1));
        org.json.JSONObject sweep = new org.json.JSONObject(); result.put("smallCorrectionSweep", sweep);
        for (int dx = 0; dx <= 20; dx += 2) {
            stroke(q.centerX(), q.centerY(), w.left + dx, w.centerY());
            String after = textAfterSettling(3 + dx / 2);
            sweep.put(String.valueOf(dx), after.substring(after.length() - 1));
        }

        reset(101); down = SystemClock.uptimeMillis();
        points(down, MotionEvent.ACTION_DOWN, q.centerX(), q.centerY());
        // InputDispatcher reports every active pointer on POINTER_DOWN even when MOVE was coalesced.
        points(down, MotionEvent.ACTION_POINTER_DOWN | 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT,
                w.centerX(), w.centerY(), e.centerX(), e.centerY());
        points(down, MotionEvent.ACTION_POINTER_UP | 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT,
                w.centerX(), w.centerY(), e.centerX(), e.centerY());
        points(down, MotionEvent.ACTION_UP, w.centerX(), w.centerY());
        String roll = textAfterSettling(2); result.put("coalescedRoll", roll);
        check(roll.equals(baseline ? "qe" : "we"), "older finger position at rollover yields " + roll);
        for (int i = 0; i < 5; i++) overlap(q, w);
        waitText(101, roll + "qwqwqwqwqw"); check(true, "10/10 letters retained on reversed two-finger lift order");

        reset(101); down = SystemClock.uptimeMillis();
        points(down, MotionEvent.ACTION_DOWN, q.centerX(), q.centerY());
        points(down, MotionEvent.ACTION_CANCEL, q.centerX(), q.centerY());
        stroke(q.centerX(), q.centerY(), q.centerX(), q.centerY() - q.height() * 2 / 3);
        waitText(101, "1"); check(true, "cancel commits nothing and upward flick commits its alternate exactly once");
        result.put("releaseToEditorMs", commitTimes(q));
        defaultHaptic(result, q, baseline);
        org.json.JSONObject phase = new org.json.JSONObject(); result.put("hapticRequestPhase", phase);
        responsePhase(phase, ",", !baseline); responsePhase(phase, ".", !baseline);
        String prior = text(101); android.graphics.Rect comma = bounds(",");
        down = SystemClock.uptimeMillis(); points(down, MotionEvent.ACTION_DOWN, comma.centerX(), comma.centerY());
        SystemClock.sleep(900); points(down, MotionEvent.ACTION_UP, comma.centerX(), comma.centerY());
        waitText(101, prior + "."); check(true, "holding the comma inserts one period and no comma");
        click("123"); responsePhase(phase, "5", !baseline); click("返回");
        click("En/中"); switchLayout("26 → 9"); reset(101);
        android.graphics.Rect abc = bounds("abc"), def = bounds("def");
        tap(abc.right - 1, abc.centerY()); tap(def.left, def.centerY()); waitText(101, "23");
        check(true, "T9 seam hits both adjoining keys in order");
        if (!baseline) {
            reset(101); switchLayout("9 → 26"); click("中/En");
            click("工具"); click("设置"); waitNode("键盘设置");
            if (!waitNode("略宽键帽").isChecked()) throw new AssertionError("Wide keycaps not enabled");
            click("略宽键帽"); click("返回"); reset(101);
            android.graphics.Rect original = bounds("q");
            int normal = capWidth(original); result.put("originalQFaceWidthPx", normal);
            check(normal < result.getInt("qFaceWidthPx") && original.height() == q.height(),
                    "switching off wide keycaps restores the narrower face at the same row height");
        }
        return result;
    }
    private String textAfterSettling(int length) {
        for (int i = 0; i < 60 && text(101).length() < length; i++) SystemClock.sleep(20);
        return text(101);
    }
    private void touchKeyboard() {
        reset(101); chooseProfile("知墨默认");
        if (find("9 → 26") != null) switchLayout("9 → 26");
        if (find("中/En") != null) click("中/En");
        keyboardIcons(); check(true, "toolbar, space, delete and editor action have visible glyphs in the screenshot");
        android.graphics.Rect a = bounds("a"), l = bounds("l"), q = bounds("q"), w = bounds("w");
        tap(a.left + 1, a.centerY()); tap(l.right - 1, l.centerY()); waitText(101, "al");
        check(a.left == q.left && l.width() > w.width(), "staggered row outer margins accept A and L");
        reset(101); for (int i = 0; i < 5; i++) overlap(q, w);
        waitText(101, "qwqwqwqwqw"); check(true, "reversed two-finger lift order keeps ten letters in press order");
        reset(101); click("↑"); overlap(q,w); waitText(101, "QW"); click("⇪");
        check(true, "caps lock changes case without discarding the overlapping finger");
        reset(101); overlap(q, bounds("空格或选择首候选")); overlap(bounds("空格或选择首候选"), w);
        waitText(101, "q  w"); check(true, "overlapping letters and spaces preserve both boundaries");
        reset(101); long t = SystemClock.uptimeMillis();
        points(t, MotionEvent.ACTION_DOWN, q.right - 2, q.centerY()); points(t, MotionEvent.ACTION_MOVE, q.right + 2, q.centerY());
        points(t, MotionEvent.ACTION_UP, q.right + 2, q.centerY()); waitText(101, "q");
        stroke(q.centerX(), q.centerY(), w.centerX(), w.centerY()); waitText(101, "qw");
        check(true, "edge jitter keeps the key and intentional slide selects its neighbour");
        reset(101); t = SystemClock.uptimeMillis(); points(t, MotionEvent.ACTION_DOWN, q.centerX(), q.centerY());
        points(t, MotionEvent.ACTION_CANCEL, q.centerX(), q.centerY()); SystemClock.sleep(100);
        check(text(101).isEmpty(), "canceled touch commits no text");
        stroke(q.centerX(), q.centerY(), q.centerX(), q.centerY() - q.height()*2/3); waitText(101, "1");
        t = SystemClock.uptimeMillis(); points(t, MotionEvent.ACTION_DOWN, a.centerX(), a.centerY());
        SystemClock.sleep(ViewConfiguration.getLongPressTimeout() + 150);
        points(t, MotionEvent.ACTION_UP, a.centerX(), a.centerY()); waitText(101, "1@");
        check(true, "flick and timed hold insert one literal alternate each");
        click("En/中"); switchLayout("26 → 9"); reset(101);
        android.graphics.Rect abc = bounds("abc");
        stroke(abc.centerX(), abc.centerY(), abc.centerX(), abc.centerY()-abc.height()*2/3); waitText(101, "2");
        check(find("展开候选") == null, "nine-key flick inserts a literal digit");
        click("mno"); click("ghi"); click("ghi"); click("abc"); click("mno"); click("空格或选择首候选"); waitText(101, "2你好");
        check(true, "normal nine-key taps immediately resume pinyin after a flick");
        switchLayout("9 → 26"); reset(101); click("符"); click("数学符号"); click("≠"); click("单位符号"); click("℃");
        click("编程符号"); click("{"); waitText(101, "≠℃{"); capture("keyboard-symbols"); click("返回"); waitNode("q");
        check(true, "symbol categories insert exact literals and return to the keyboard");
        int cls = android.text.InputType.TYPE_CLASS_TEXT;
        editorType(cls | android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        click("@"); click("."); waitText(101, "@."); check(find("中/En") == null, "email field offers direct at sign and dot");
        editorType(cls | android.text.InputType.TYPE_TEXT_VARIATION_URI); click("/"); click("."); waitText(101, "/.");
        check(true, "URI field offers slash and dot");
        editorType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_SIGNED | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        click("-"); click("2"); click("."); click("5"); waitText(101, "-2.5"); check(true, "signed decimal field accepts its sign and separator");
        editorType(android.text.InputType.TYPE_CLASS_PHONE); click("+"); click("1"); click("*"); click("#"); waitText(101, "+1*#");
        check(true, "phone keypad enters international prefix and dial symbols");
        editorType(cls);
    }
    // Leave a quiet interval around each gesture for the emulator's guest-output PCM probe.
    private void typingPcm(boolean warm, boolean systemTone) {
        reset(101); chooseProfile("知墨默认");
        boolean previousSound = keyboardSound(true);
        boolean previousTone = systemTone && selectSystemTone(true);
        try {
            if (find("En/中") != null) click("En/中");
            if (find("9 → 26") != null) switchLayout("9 → 26");
            if (warm) {
                if (find("中/En") != null) click("中/En");
                android.graphics.Rect key = bounds("q");
                tap(key.centerX(), key.centerY());
                SystemClock.sleep(240);
                for (int i = 0; i < 8; i++) {
                    long downMs = System.currentTimeMillis(), touch = SystemClock.uptimeMillis();
                    points(touch, MotionEvent.ACTION_DOWN, key.centerX(), key.centerY());
                    SystemClock.sleep(35);
                    long upMs = System.currentTimeMillis();
                    points(touch, MotionEvent.ACTION_UP, key.centerX(), key.centerY());
                    check(true, "typing-pcm warm" + i + " downMs=" + downMs + " upMs=" + upMs);
                    SystemClock.sleep(200);
                }
                waitText(101, "qqqqqqqqq"); click("En/中");
                return;
            }
            for (String gesture : new String[]{"letter", "space", "comma", "number", "pick", "appMuted"}) {
                if (gesture.equals("appMuted")) keyboardSound(false);
                reset(101);
                android.graphics.Rect target;
                String expected;
                switch (gesture) {
                    case "space": target = bounds("空格或选择首候选"); expected = " "; break;
                    case "comma": target = bounds("，"); expected = "，"; break;
                    case "number": click("123"); target = bounds("5"); expected = "5"; break;
                    case "pick":
                        type("nihao"); target = new android.graphics.Rect();
                        waitNihao().getBoundsInScreen(target); expected = "你好"; break;
                    default: target = bounds("q"); expected = "q";
                }
                SystemClock.sleep(650);
                long downMs = System.currentTimeMillis(), touch = SystemClock.uptimeMillis();
                points(touch, MotionEvent.ACTION_DOWN, target.centerX(), target.centerY());
                SystemClock.sleep(210);
                long upMs = System.currentTimeMillis();
                points(touch, MotionEvent.ACTION_UP, target.centerX(), target.centerY());
                waitText(101, expected);
                SystemClock.sleep(560);
                check(true, "typing-pcm " + gesture + " downMs=" + downMs + " upMs=" + upMs);
                if (gesture.equals("number")) click("返回");
            }
        } finally {
            reset(101);
            if (systemTone) selectSystemTone(previousTone);
            keyboardSound(previousSound);
        }
    }
    private android.media.AudioTrack silentMixerTrack() {
        int frames = 24000;
        android.media.AudioTrack track = new android.media.AudioTrack(android.media.AudioManager.STREAM_MUSIC, 48000,
                android.media.AudioFormat.CHANNEL_OUT_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT,
                frames * 2, android.media.AudioTrack.MODE_STATIC);
        if (track.write(new short[frames], 0, frames) != frames || track.setLoopPoints(0, frames, -1) != 0)
            throw new AssertionError("Unable to hold a silent guest output stream");
        track.play(); return track;
    }
    private void openSoundSettings() {
        openTools(); click("设置"); waitNode("键盘设置");
        for (int i = 0; i < 9 && find("按键音") == null; i++) swipe(540, 1750, 540, 680);
        waitNode("按键音");
    }
    private void markedSound(String label, Runnable action) {
        SystemClock.sleep(650);
        long begin = System.currentTimeMillis();
        action.run();
        long end = System.currentTimeMillis();
        SystemClock.sleep(560);
        check(true, "audio-window " + label + " " + begin + " " + end);
    }
    private void probeLetter(String label) {
        reset(101);
        android.graphics.Rect key = bounds("q");
        markedSound(label, () -> tap(key.centerX(), key.centerY()));
        waitText(101, "q"); reset(101);
    }
    private void feedbackChoice() throws Exception {
        if (mode.contains("-vibration-")) {
            vibrationOnlySound();
            return;
        }
        reset(101); openSoundSettings();
        if (mode.startsWith("feedback-choice-inspect-")) {
            boolean expect = mode.endsWith("-on");
            check(waitNode("按键音").isChecked() == expect, "upgraded sound switch " + expect);
            click("返回"); probeLetter("upgraded"); return;
        }
        boolean old = mode.endsWith("-baseline") || mode.contains("-seed-");
        String crisp = "键音音色  ·  清脆短音";
        check(!waitNode("按键音").isChecked(), "clean install sound starts disabled");
        for (int i = 0; i < 5 && find(crisp) == null; i++) swipe(540, 1750, 540, 850);
        click(crisp);
        markedSound("selectCrisp", () -> click("清脆短音"));
        check(waitNode("按键音").isChecked() == !old, "sound switch after choosing crisp " + !old);
        if (mode.contains("-seed-")) {
            if (mode.endsWith("-muted")) { click("按键音"); click("按键音"); }
            return;
        }
        if (!old) {
            for (int i = 0; i < 5 && find("试听按键音") == null; i++) swipe(540, 1750, 540, 850);
            markedSound("preview", () -> click("试听按键音"));
        }
        click("返回"); probeLetter("selected");
        keyboardSound(true);
        probeLetter("explicitCrispSystemOff");
        shellOutput("settings put system sound_effects_enabled 1"); SystemClock.sleep(400);
        probeLetter("crispSystemOn");
        shellOutput("settings put system sound_effects_enabled 0"); SystemClock.sleep(400);
        selectSystemTone(true); probeLetter("systemToneSystemOff");
        selectSystemTone(false); keyboardSound(false); probeLetter("appMuted");
    }
    private void vibrationOnlySound() throws Exception {
        reset(101);
        openSoundSettings();
        if (mode.endsWith("-seed")) {
            click("触感方式  ·  清脆加强"); click("清脆加强");
            click("键音音色  ·  清脆短音"); click("清脆短音");
            check(waitNode("按键音").isChecked(), "alpha31 sound enabled");
            click("返回"); probeLetter("previousKey");
            return;
        }
        check(!waitNode("按键音").isChecked(), "upgraded keyboard starts silent");
        check(find("键音音色  ·  清脆短音") == null, "tone selection hidden while silent");
        boolean lightAvailable = defaultFeel().equals("轻巧点按");
        if (lightAvailable) {
            click("触感方式  ·  清脆加强"); click("轻巧点按");
            check(!waitNode("按键音").isChecked(), "Light Tap is silent");
        }
        click("返回");
        probeLetter("letter");
        if (find("En/中") != null) click("En/中");
        type("nihao");
        android.graphics.Rect choice = new android.graphics.Rect();
        waitNihao().getBoundsInScreen(choice);
        markedSound("candidate", () -> tap(choice.centerX(), choice.centerY()));
        waitText(101, "你好");
        reset(101);
        markedSound("symbols", () -> {
            click("符"); click("全部符号分类"); click("序号"); click("①");
        });
        waitText(101, "①"); click("返回"); reset(101);
        String original = "123456789012345678901234567890";
        runOnMainSync(() -> {
            EditText field = editor.findViewById(101);
            field.setText(original); field.setSelection(original.length());
        });
        android.graphics.Rect delete = bounds("删除");
        markedSound("holdDelete", () -> {
            long down = SystemClock.uptimeMillis();
            points(down, MotionEvent.ACTION_DOWN, delete.centerX(), delete.centerY());
            SystemClock.sleep(920);
            points(down, MotionEvent.ACTION_UP, delete.centerX(), delete.centerY());
        });
        check(original.length() - text(101).length() > 2, "hold really removed multiple characters");
        reset(101); openSoundSettings();
        markedSound("duration", () -> {
            if (lightAvailable) { click("触感方式  ·  轻巧点按"); click("长振动"); }
            click("振动时长  ·  60 毫秒"); click("80 毫秒");
        });
        waitNode("振动时长  ·  80 毫秒");
        click("按键音");
        check(waitNode("按键音").isChecked(), "explicitly enabled audio");
        click("返回"); probeLetter("optedIn");
        openSoundSettings();
        markedSound("durationAfterSound", () -> {
            click("振动时长  ·  80 毫秒"); click("100 毫秒");
        });
        check(!waitNode("按键音").isChecked(), "selecting a duration returns to vibration only");
        click("返回"); probeLetter("silentAgain");
    }
    private boolean selectSystemTone(boolean system) {
        String crisp = "键音音色  ·  清脆短音", original = "键音音色  ·  系统原声";
        openTools(); click("设置"); waitNode("键盘设置");
        for (int i = 0; i < 9 && find(crisp) == null && find(original) == null; i++)
            swipe(540, 1750, 540, 680);
        boolean previous = find(original) != null;
        click(previous ? original : crisp);
        click(system ? "系统原声" : "清脆短音");
        waitNode(system ? original : crisp);
        click("返回"); reset(101);
        return previous;
    }
    private void verifyToneRouting() throws Exception {
        reset(101); chooseProfile("知墨默认");
        boolean sound = keyboardSound(true);
        boolean oldTone = selectSystemTone(true);
        try {
            if (find("En/中") != null) click("En/中");
            if (find("9 → 26") != null) switchLayout("9 → 26");
            DeleteAudioTrace trace = new DeleteAudioTrace(getUiAutomation(), editor);
            for (boolean system : new boolean[]{true, false}) {
                if (!system) selectSystemTone(false);
                for (String key : new String[]{"q", "空格或选择首候选", "，", "5"}) {
                    if (key.equals("5")) click("123");
                    android.graphics.Rect target = bounds(key);
                    SystemClock.sleep(240);
                    trace.start();
                    int requests;
                    try {
                        long t = SystemClock.uptimeMillis();
                        points(t, MotionEvent.ACTION_DOWN, target.centerX(), target.centerY());
                        SystemClock.sleep(100);
                        // A canceled tap has no click/commit phase: every sound came from DOWN.
                        points(t, MotionEvent.ACTION_CANCEL, target.centerX(), target.centerY());
                        SystemClock.sleep(210);
                    } finally { requests = trace.stop(); }
                    check(text(101).isEmpty() && requests == (system ? 1 : 0) && trace.trackStarts == (system ? 0 : 1),
                            (system ? "system" : "crisp") + " " + key + " down system=" + requests + " local=" + trace.trackStarts);
                    if (key.equals("5")) click("返回");
                }
            }
        } finally {
            reset(101); selectSystemTone(oldTone); keyboardSound(sound);
        }
    }
    private void deletePcm() {
        reset(101);
        boolean originalSound = keyboardSound(true);
        try {
            for (String gesture : new String[]{"tap", "hold", "appMuted"}) {
                if (gesture.equals("appMuted")) keyboardSound(false);
                String original = "0123456789012345678901234567890123456789";
                runOnMainSync(() -> {
                    EditText field = editor.findViewById(101);
                    field.setText(original); field.setSelection(original.length());
                });
                android.graphics.Rect key = bounds("删除");
                SystemClock.sleep(650);
                long start = System.currentTimeMillis();
                long down = SystemClock.uptimeMillis();
                points(down, MotionEvent.ACTION_DOWN, key.centerX(), key.centerY());
                SystemClock.sleep(gesture.equals("tap") ? 35 : 1250);
                points(down, MotionEvent.ACTION_UP, key.centerX(), key.centerY());
                long end = System.currentTimeMillis();
                SystemClock.sleep(600);
                int removed = original.length() - text(101).length();
                check(gesture.equals("tap") ? removed == 1 : removed >= 4,
                        "pcm " + gesture + " deleted=" + removed + " startMs=" + start + " endMs=" + end);
            }
        } finally {
            keyboardSound(originalSound);
        }
    }
    private boolean keyboardSound(boolean enabled) {
        openTools(); click("设置"); waitNode("键盘设置");
        for (int i = 0; i < 8 && find("按键音") == null; i++) swipe(540, 1750, 540, 680);
        boolean previous = waitNode("按键音").isChecked();
        if (previous != enabled) click("按键音");
        if (waitNode("按键音").isChecked() != enabled) throw new AssertionError("Sound setting did not change");
        click("返回"); reset(101); waitNode("删除");
        return previous;
    }
    private void deleteFeedback(boolean baseline) throws Exception {
        reset(101);
        boolean previous = keyboardSound(true);
        try {
            DeleteAudioTrace audio = new DeleteAudioTrace(getUiAutomation(), editor);
            boolean zero = mode.equals("delete-feedback-zero");
            boolean crisp = mode.equals("delete-feedback-crisp");
            boolean local = mode.equals("delete-feedback-local") || crisp || zero;
            if (crisp) selectSystemTone(false);
            String[] gestures = zero ? new String[]{"zero volume"} : local
                    ? new String[]{"tap", "release", "cancel", "slide out", "composing", "silent ringer", "system sounds off", "sound off"}
                    : new String[]{"tap", "release", "cancel", "slide out", "system sounds off", "sound off"};
            for (String gesture : gestures) {
                boolean systemMuted = gesture.equals("system sounds off"), appMuted = gesture.equals("sound off");
                boolean tap = gesture.equals("tap"), slide = gesture.equals("slide out");
                if (appMuted) keyboardSound(false);
                int ringer = audio.ringer();
                boolean silentRinger = gesture.equals("silent ringer");
                boolean composing = gesture.equals("composing");
                String original = composing ? "nihaonihaonihaonihaonihaonihaonihao" : "0123456789012345678901234567890123456789";
                if (composing) {
                    reset(101); type(original); waitText(101, original); waitNode("展开候选");
                } else runOnMainSync(() -> {
                    EditText field = editor.findViewById(101);
                    field.setText(original); field.setSelection(original.length());
                });
                android.graphics.Rect key = bounds("删除");
                int x = key.centerX(), y = key.centerY();
                audio.start();
                int sounds;
                try {
                    if (systemMuted) audio.systemSounds(false);
                    if (silentRinger) audio.ringer(android.media.AudioManager.RINGER_MODE_SILENT);
                    long down = SystemClock.uptimeMillis();
                    points(down, MotionEvent.ACTION_DOWN, x, y);
                    SystemClock.sleep(tap ? 30 : 1050);
                    if (slide) {
                        x = key.left - key.width();
                        points(down, MotionEvent.ACTION_MOVE, x, y);
                    } else {
                        points(down, gesture.equals("cancel") ? MotionEvent.ACTION_CANCEL : MotionEvent.ACTION_UP, x, y);
                    }
                    SystemClock.sleep(180);
                    String stopped = text(101);
                    SystemClock.sleep(330);
                    if (!stopped.equals(text(101))) throw new AssertionError("Deletion continued after " + gesture);
                    if (slide) points(down, MotionEvent.ACTION_UP, x, y);
                } finally {
                    sounds = audio.stop();
                    if (systemMuted) audio.systemSounds(true);
                    if (silentRinger) audio.ringer(ringer);
                }
                int deleted = original.length() - text(101).length();
                if (composing) reset(101);
                boolean muted = appMuted || (systemMuted && !crisp) || zero || silentRinger;
                int expected = muted || crisp ? 0 : local || baseline ? 1 : deleted;
                int expectedTracks = local && !muted ? (crisp ? deleted : deleted - 1) : 0;
                check((tap ? deleted == 1 : deleted >= 3) && sounds == expected && (!local || audio.trackStarts == expectedTracks),
                        gesture + " deleted=" + deleted + " systemSoundRequests=" + sounds + " localTrackStarts=" + audio.trackStarts);
            }
        } finally {
            keyboardSound(previous);
        }
    }
    private void keyboardIcons() {
        String[] buttons = {"工具","打开私人剪贴板","空格或选择首候选","删除","下一项"};
        android.graphics.Rect[] boxes = new android.graphics.Rect[buttons.length];
        for (int i = 0; i < buttons.length; i++) boxes[i] = bounds(buttons[i]);
        SystemClock.sleep(250);
        android.graphics.Bitmap screen = getUiAutomation().takeScreenshot();
        if (screen == null) throw new AssertionError("Fixture screenshot unavailable");
        try {
            for (int i = 0; i < boxes.length; i++) {
                android.graphics.Rect b = boxes[i];
                int radius = Math.min(b.width(),b.height()) / 3, count = 0;
                int bg = screen.getPixel(b.centerX()-radius,b.centerY()-radius);
                for (int y=b.centerY()-radius; y<b.centerY()+radius; y++) {
                    for (int x=b.centerX()-radius; x<b.centerX()+radius; x++) {
                        int color = screen.getPixel(x,y);
                        if (Math.abs(android.graphics.Color.red(bg)-android.graphics.Color.red(color))
                                + Math.abs(android.graphics.Color.green(bg)-android.graphics.Color.green(color))
                                + Math.abs(android.graphics.Color.blue(bg)-android.graphics.Color.blue(color)) > 120) count++;
                    }
                }
                if (count < 10) throw new AssertionError("Missing visible glyph: " + buttons[i]);
            }
        } finally { screen.recycle(); }
    }
    private void tap(int x, int y) {
        long now = SystemClock.uptimeMillis();
        for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            MotionEvent event = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, x, y, 0);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN); getUiAutomation().injectInputEvent(event, true); event.recycle();
        }
        SystemClock.sleep(45);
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
