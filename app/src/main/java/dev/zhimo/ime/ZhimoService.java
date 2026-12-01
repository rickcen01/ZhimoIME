package dev.zhimo.ime;

import android.content.Intent;
import android.content.SharedPreferences;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import dev.zhimo.ime.core.*;
import java.util.*;
import java.util.concurrent.*;

public final class ZhimoService extends InputMethodService implements KeyboardView.Actions,
        SharedPreferences.OnSharedPreferenceChangeListener {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ScheduledThreadPoolExecutor worker = new ScheduledThreadPoolExecutor(1);
    private final ExecutorService learningWorker = Executors.newSingleThreadExecutor();
    private final SessionGate gate = new SessionGate();
    private final SelectionTracker selection = new SelectionTracker();
    private NativeEngine engine;
    private MemoryVault vault;
    private Prefs prefs;
    private KeyboardView keyboard;
    private Future<?> pending;
    private boolean ready, gru, failed, active, sensitive, forceAscii, numericField, shift, destroyed;
    private boolean capsLock;
    private long shiftPressedAt;
    private String buffer = "", mode = "zh", previousMode = "zh", scope = "", enterLabel = "换行";
    private String pendingSuffix;
    private boolean pendingEnter;
    private List<Candidate> candidates = Collections.emptyList();
    private long candidatesRevision = -1;
    private long focusSerial;
    private final ArrayDeque<String> deferredKeys = new ArrayDeque<>();
    private boolean drainingDeferred;
    private final T9Composer t9 = new T9Composer();
    private int[] contextTokens = new int[0];
    private String phraseText = "", phraseCode = "", phraseOriginal = "";
    private boolean phraseExplicit;
    private LastCommit lastCommit;
    private final ExecutorService editorWorker = Executors.newSingleThreadExecutor();
    private Object editorRead;
    private interface EditorRead { void accept(InputConnection connection, CharSequence selected, CharSequence before); }
    private void readEditor(int length, EditorRead action) {
        InputConnection connection = getCurrentInputConnection(); if (connection == null) return;
        Object token = new Object(); editorRead = token;
        final long focus = focusSerial;
        editorWorker.execute(() -> {
            CharSequence selected = null, before = null;
            try {
                selected = connection.getSelectedText(0);
                if (selected == null || selected.length() == 0) before = connection.getTextBeforeCursor(length, 0);
            } catch (RuntimeException ignored) { /* A closing editor must not break the keyboard. */ }
            final CharSequence selectionText = selected, precedingText = before;
            main.post(() -> {
                if (destroyed || editorRead != token) return;
                editorRead = null;
                if (active && focus == focusSerial) action.accept(connection, selectionText, precedingText);
                drainDeferred();
            });
        });
    }
    private static final class LastCommit {
        String text, code, prefix, phraseText, phraseCode, phraseOriginal;
        int[] context;
        boolean phraseExplicit;
        volatile boolean revoked;
        volatile List<MemoryVault.Receipt> receipts = Collections.emptyList();
    }
    private void resetContext() { contextTokens = new int[0]; lastCommit = null; }
    private void resetPhrase() { phraseText = phraseCode = phraseOriginal = ""; phraseExplicit = false; }
    private void appendContext(Candidate candidate) {
        if (privateMode() || !prefs.predictions() || candidate.tokens.length == 0) { contextTokens = new int[0]; return; }
        int[] all = new int[contextTokens.length + candidate.tokens.length];
        System.arraycopy(contextTokens, 0, all, 0, contextTokens.length);
        System.arraycopy(candidate.tokens, 0, all, contextTokens.length, candidate.tokens.length);
        contextTokens = Arrays.copyOfRange(all, Math.max(0, all.length - 8), all.length);
    }

    @Override public void onCreate() {
        super.onCreate(); prefs = new Prefs(this); vault = MemoryVault.get(this);
        worker.setRemoveOnCancelPolicy(true); prefs.data.registerOnSharedPreferenceChangeListener(this);
        worker.execute(() -> {
            boolean ok = false, hasGru = false;
            try { engine = new NativeEngine(); ok = engine.initialize(this); hasGru = ok && engine.hasGru(); }
            catch (Exception | LinkageError error) { /* No input text or paths in logs. */ }
            final boolean result = ok, neural = hasGru;
            main.post(() -> { if (destroyed) return; ready = result; gru = neural; failed = !result; if (active) requestCandidates(); else render(); });
        });
    }
    @Override public View onCreateInputView() {
        keyboard = new KeyboardView(this, this); render(); return keyboard;
    }
    @Override public boolean onEvaluateFullscreenMode() { return false; }
    @Override public void onStartInput(EditorInfo info, boolean restarting) {
        super.onStartInput(info, restarting);
        editorRead = null;
        invalidate(); focusSerial++; deferredKeys.clear(); active = true; buffer = ""; shift = false; capsLock = false;
        if (keyboard != null) keyboard.closePanel();
        resetContext(); resetPhrase(); t9.clear();
        int type = info == null ? 0 : info.inputType, options = info == null ? 0 : info.imeOptions;
        selection.reset(info == null ? -1 : info.initialSelStart, info == null ? -1 : info.initialSelEnd);
        sensitive = PrivacyPolicy.sensitive(type, options); forceAscii = PrivacyPolicy.ascii(type, options);
        numericField = (type & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_NUMBER
                || (type & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_PHONE
                || (type & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_DATETIME;
        mode = numericField ? "number" : forceAscii || prefs.english() ? "en" : "zh";
        previousMode = forceAscii || prefs.english() ? "en" : "zh";
        scope = info == null || info.packageName == null ? "" : info.packageName;
        enterLabel = actionLabel(info); render();
    }
    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        if (getWindow() != null) {
            updateNavigationColor();
            updateSecureWindow();
        }
        if (!buffer.isEmpty()) requestCandidates(); else render();
    }
    @Override public void onFinishInput() {
        editorRead = null;
        invalidate(); focusSerial++; deferredKeys.clear(); active = false; buffer = ""; scope = ""; sensitive = true;
        resetContext(); resetPhrase(); t9.clear();
        render(); super.onFinishInput();
    }
    @Override public void onFinishInputView(boolean finishingInput) {
        if (keyboard != null) keyboard.closePanel();
        editorRead = null;
        // Hide invalidates pending commits even if the editor connection remains alive.
        invalidate(); focusSerial++; deferredKeys.clear(); pendingSuffix = null; pendingEnter = false;
        resetContext(); resetPhrase(); t9.clear();
        super.onFinishInputView(finishingInput);
    }
    @Override public void onDestroy() {
        destroyed = true; invalidate(); active = false; prefs.data.unregisterOnSharedPreferenceChangeListener(this);
        worker.execute(() -> { if (engine != null) engine.close(); }); worker.shutdown();
        learningWorker.shutdown();
        editorWorker.shutdown();
        main.removeCallbacksAndMessages(null); super.onDestroy();
    }
    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (!destroyed && level >= TRIM_MEMORY_RUNNING_LOW) worker.execute(() -> { if (engine != null) engine.trimCaches(); });
    }
    private boolean privateMode() { return sensitive || prefs.incognito(); }
    private void updateNavigationColor() {
        if (keyboard != null && getWindow() != null && getWindow().getWindow() != null)
            getWindow().getWindow().setNavigationBarColor(keyboard.surfaceColor());
    }
    private void updateSecureWindow() {
        if (getWindow() == null || getWindow().getWindow() == null) return;
        if (privateMode()) getWindow().getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        else getWindow().getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }
    private void invalidate() {
        gate.advance(); if (pending != null) pending.cancel(false);
        candidates = Collections.emptyList(); candidatesRevision = -1; pendingSuffix = null; pendingEnter = false;
    }
    private void cancelComposition() {
        editorRead = null;
        boolean ownedComposition = !buffer.isEmpty();
        invalidate(); focusSerial++; deferredKeys.clear(); buffer = "";
        resetContext(); resetPhrase(); t9.clear();
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) {
            if (ownedComposition && ic.setComposingText("", 1)) selection.compose(0);
            ic.finishComposingText();
        }
        render();
    }
    @Override public void onSharedPreferenceChanged(SharedPreferences shared, String key) {
        if (keyboard != null && !keyboard.matchesStyle(prefs)) {
            keyboard = new KeyboardView(this, this); setInputView(keyboard); updateNavigationColor();
        }
        if ("incognito".equals(key) || "learning".equals(key)) {
            vault.invalidatePending();
            if (active) { cancelComposition(); updateSecureWindow(); }
        } else if ("t9".equals(key) && active) cancelComposition();
        else if (("predictions".equals(key) || "correction".equals(key) || "hotwords".equals(key) || "hotRevision".equals(key)) && active) {
            if (!prefs.predictions()) resetContext();
            requestCandidates();
        }
        render();
    }
    private void requestCandidates() {
        final String suffix = pendingSuffix; final boolean enter = pendingEnter;
        invalidate(); pendingSuffix = suffix; pendingEnter = enter;
        final long ticket = gate.current(); final String code = buffer, app = scope;
        final boolean numeric = code.matches("[2-9']+"), allowMemory = !privateMode() && prefs.learning();
        final String prefix = numeric ? t9.prefix() : "";
        final int[] context = privateMode() || !prefs.predictions() ? new int[0] : contextTokens.clone();
        final boolean prediction = code.isEmpty(), correct = prefs.correction(), hot = prefs.hotwords() && !privateMode();
        if (!active || (prediction && (context.length == 0 || !mode.equals("zh")))) { render(); return; }
        if (!ready) {
            if (failed && pendingSuffix != null) finishRaw();
            render(); return;
        }
        pending = worker.schedule(() -> {
            if (!gate.accepts(ticket)) return;
            List<Candidate> result;
            try {
                result = prediction ? engine.predictions(context) : engine.candidates(code, numeric, prefix, context, correct);
                if (hot && !prediction) result = HotWords.get(this).snapshot().rank(result, code, numeric, prefix, System.currentTimeMillis());
                // Memory reads as well as writes are disabled in private fields.
                if (allowMemory && !prediction) result = Personalizer.rank(result, vault.snapshot(), code, numeric, prefix, app, System.currentTimeMillis());
            } catch (RuntimeException error) { result = Collections.emptyList(); }
            final List<Candidate> choices = result;
            main.post(() -> {
                if (!active || !gate.accepts(ticket)) return;
                candidates = choices; candidatesRevision = ticket;
                if (pendingSuffix != null) {
                    if (!candidates.isEmpty()) select(candidates.get(0), ticket, false);
                    else finishRaw();
                } else render();
            });
        }, pendingSuffix == null ? 12 : 0, TimeUnit.MILLISECONDS);
        render();
    }
    @Override public void key(String key) {
        if (!active && !key.equals("SETTINGS")) return;
        if (editorRead != null && !Arrays.asList("PRIVATE", "HIDE", "SETTINGS", "MEMORY").contains(key)) {
            deferredKeys.addLast(key); return;
        }
        if (key.startsWith("SYLLABLE:")) {
            if (pendingSuffix == null && t9.choose(key.substring(9), buffer)) requestCandidates();
            return;
        }
        if (key.startsWith("FORGET:")) {
            if (!privateMode() && prefs.learning()) {
                String id = key.substring(7);
                if (candidates.stream().noneMatch(c -> id.equals(c.memoryId))) return;
                learningWorker.execute(() -> { vault.remove(id); main.post(() -> { if (active && !destroyed) requestCandidates(); }); });
                android.widget.Toast.makeText(this, "已删除这条个人记忆", android.widget.Toast.LENGTH_SHORT).show();
            }
            return;
        }
        // Preserve a space/punctuation boundary while decoding. Typing ahead must not
        // silently cancel the pending commit or swallow its punctuation.
        if (pendingSuffix != null && !Arrays.asList("PRIVATE", "HIDE", "SETTINGS", "MEMORY", "BACKSPACE").contains(key)) {
            deferredKeys.addLast(key); return;
        }
        if (key.equals("'") && mode.equals("zh") && prefs.t9()) {
            List<String> choices = t9.options(buffer, candidates);
            if (!choices.isEmpty() && t9.choose(choices.get(0), buffer)) requestCandidates();
            return;
        }
        switch (key) {
            case "UNDO": undoSelection(); return;
            case "LITERAL": flushRaw(); return;
            case "CLEAR": cancelComposition(); return;
            case "UNLOCK": if (t9.undo()) requestCandidates(); return;
            case "CURSOR_LEFT": case "CURSOR_RIGHT": case "CURSOR_UP": case "CURSOR_DOWN":
            case "CURSOR_HOME": case "CURSOR_END":
                if (!buffer.isEmpty()) { deferredKeys.addLast(key); commitTop("", false); return; }
                resetContext(); invalidate();
                int code;
                switch (key) {
                    case "CURSOR_LEFT": code = KeyEvent.KEYCODE_DPAD_LEFT; break;
                    case "CURSOR_RIGHT": code = KeyEvent.KEYCODE_DPAD_RIGHT; break;
                    case "CURSOR_UP": code = KeyEvent.KEYCODE_DPAD_UP; break;
                    case "CURSOR_DOWN": code = KeyEvent.KEYCODE_DPAD_DOWN; break;
                    case "CURSOR_HOME": code = KeyEvent.KEYCODE_MOVE_HOME; break;
                    default: code = KeyEvent.KEYCODE_MOVE_END;
                }
                sendDownUpKeyEvents(code); render();
                return;
            case "EDIT_SELECT_ALL": case "EDIT_COPY": case "EDIT_CUT": case "EDIT_PASTE":
                if (sensitive && !key.equals("EDIT_PASTE")) return;
                if (!buffer.isEmpty()) { deferredKeys.addLast(key); commitTop("", false); return; }
                resetContext(); resetPhrase(); invalidate();
                InputConnection connection = getCurrentInputConnection();
                if (connection != null) {
                    int action = key.equals("EDIT_SELECT_ALL") ? android.R.id.selectAll
                            : key.equals("EDIT_COPY") ? android.R.id.copy
                            : key.equals("EDIT_CUT") ? android.R.id.cut : android.R.id.paste;
                    if (!connection.performContextMenuAction(action))
                        android.widget.Toast.makeText(this, "当前输入框暂不支持此操作", android.widget.Toast.LENGTH_SHORT).show();
                }
                render(); return;
            case "HOME": open(MainActivity.class); return;
            case "STYLE_SETTINGS": open(ProfilesActivity.class); return;
            case "SETTINGS": open(SettingsActivity.class); return;
            case "MEMORY": if (!privateMode()) open(MemoryActivity.class); return;
            case "PRIVATE": prefs.put("incognito", !prefs.incognito()); return;
            case "HIDE": requestHideSelf(0); return;
            case "LAYOUT": if (!forceAscii && !numericField) { cancelComposition(); prefs.put("t9", !prefs.t9()); mode = "zh"; render(); } return;
            case "LANG": if (!forceAscii && !numericField) { flushRaw(); mode = mode.equals("en") ? "zh" : "en"; previousMode = mode; prefs.put("english", mode.equals("en")); render(); } return;
            case "NUMBER": case "SYMBOL":
                if (numericField) return;
                flushRaw(); if (mode.equals("zh") || mode.equals("en")) previousMode = mode;
                mode = key.equals("NUMBER") ? "number" : "symbol"; render(); return;
            case "BACK_MODE": if (!numericField) { mode = forceAscii ? "en" : previousMode; render(); } return;
            case "SHIFT":
                long now = android.os.SystemClock.uptimeMillis();
                if (capsLock) { shift = false; capsLock = false; }
                else if (shift && now - shiftPressedAt < 400) capsLock = true;
                else shift = !shift;
                shiftPressedAt = now; render(); return;
            case "BACKSPACE": backspace(); return;
            case "SPACE": if (!buffer.isEmpty()) commitTop("", false); else { commitDirect(" "); resetContext(); invalidate(); render(); } return;
            case "ENTER": if (!buffer.isEmpty()) commitTop("", true); else { sendEnter(); resetContext(); invalidate(); render(); } return;
        }
        boolean letter = key.length() == 1 && key.charAt(0) >= 'a' && key.charAt(0) <= 'z';
        boolean digit = key.length() == 1 && key.charAt(0) >= '2' && key.charAt(0) <= '9';
        if (mode.equals("zh") && (letter || (prefs.t9() && digit) || key.equals("'"))) {
            if (buffer.length() >= 80 || (key.equals("'") && (buffer.isEmpty() || buffer.endsWith("'")))) return;
            if (buffer.isEmpty()) { resetPhrase(); t9.clear(); lastCommit = null; }
            pendingSuffix = null; pendingEnter = false; buffer += key; composing(); requestCandidates();
        } else {
            String text = letter && shift && mode.equals("en") ? key.toUpperCase(Locale.ROOT) : key;
            if (!buffer.isEmpty()) commitTop(text, false); else { commitDirect(text); resetContext(); invalidate(); render(); }
            if (letter && mode.equals("en") && shift && !capsLock) { shift = false; render(); }
        }
    }
    private void composing() {
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) { if (ic.setComposingText(buffer, 1)) selection.compose(buffer.length()); if (buffer.isEmpty()) ic.finishComposingText(); }
    }
    private void commitTop(String suffix, boolean enter) {
        pendingSuffix = suffix; pendingEnter = enter;
        if (gate.accepts(candidatesRevision) && !candidates.isEmpty()) select(candidates.get(0), candidatesRevision, false);
        else requestCandidates();
    }
    @Override public void pick(Candidate candidate, long ticket) {
        select(candidate, ticket, true);
    }
    @Override public void reject(Candidate candidate, long ticket) {
        if (!active || privateMode() || !prefs.learning() || !gate.accepts(ticket) || !candidates.contains(candidate)
                || candidate.correction.isEmpty() || candidate.consumed != buffer.length()) return;
        final String original = buffer, app = scope;
        final long stamp = vault.generation();
        learningWorker.execute(() -> {
            boolean saved = prefs.learning() && !prefs.incognito() && vault.reject(original, candidate.text, app, stamp);
            main.post(() -> {
                if (!active || destroyed || !gate.accepts(ticket)) return;
                android.widget.Toast.makeText(this, saved ? "已隐藏这组纠错，可在记忆库恢复" : "未保存纠错偏好", android.widget.Toast.LENGTH_SHORT).show();
                if (saved) requestCandidates();
            });
        });
    }
    private void select(Candidate candidate, long ticket, boolean explicit) {
        if (!active || editorRead != null || !gate.accepts(ticket) || (candidate.prediction ? !buffer.isEmpty() : candidate.consumed < 1) || candidate.consumed > buffer.length()
                || !candidates.contains(candidate)) return;
        InputConnection ic = getCurrentInputConnection(); if (ic == null) return;
        String consumed = buffer.substring(0, candidate.consumed), remainder = buffer.substring(candidate.consumed);
        while (remainder.startsWith("'")) remainder = remainder.substring(1);
        String suffix = pendingSuffix; boolean enter = pendingEnter;
        boolean learn = !privateMode() && prefs.learning(); String app = scope;
        long memoryTicket = vault.generation();
        LastCommit record = new LastCommit();
        record.text = candidate.text; record.code = consumed; record.prefix = t9.prefix(); record.context = contextTokens.clone();
        record.phraseText = phraseText; record.phraseCode = phraseCode; record.phraseOriginal = phraseOriginal; record.phraseExplicit = phraseExplicit;
        String canonical = MemoryCodes.canonical(consumed, candidate);
        ic.beginBatchEdit();
        boolean committed;
        try {
            committed = ic.commitText(candidate.text, 1);
            if (committed) {
                selection.commit(candidate.text.length()); buffer = remainder; invalidate(); t9.clear();
                if (!buffer.isEmpty()) { if (ic.setComposingText(buffer, 1)) selection.compose(buffer.length()); }
                else ic.finishComposingText();
            }
        } finally { ic.endBatchEdit(); }
        if (!committed) return;
        appendContext(candidate);
        phraseText += candidate.text; phraseCode += (phraseCode.isEmpty() ? "" : "'") + canonical; phraseOriginal += consumed;
        phraseExplicit |= explicit;
        final String aggregateText = phraseText, aggregateCode = phraseCode, aggregateOriginal = phraseOriginal;
        final boolean aggregateExplicit = phraseExplicit, aggregate = buffer.isEmpty() && !record.phraseText.isEmpty();
        lastCommit = candidate.prediction || consumed.isEmpty() ? null : record;
        if (learn && !candidate.prediction) learningWorker.execute(() -> {
            if (prefs.learning() && !prefs.incognito() && !record.revoked) {
                List<MemoryVault.Receipt> receipts = new ArrayList<>();
                MemoryVault.Receipt receipt = candidate.memoryId != null ? vault.recordUse(candidate.memoryId, memoryTicket, explicit)
                        : vault.learn(canonical, consumed, candidate.text, app, memoryTicket, explicit);
                if (receipt != null) receipts.add(receipt);
                if (aggregate) {
                    receipt = vault.learn(aggregateCode, aggregateOriginal, aggregateText, app, memoryTicket, aggregateExplicit);
                    if (receipt != null) receipts.add(receipt);
                }
                record.receipts = receipts;
            }
        });
        if (buffer.isEmpty()) {
            resetPhrase();
            if (suffix != null && !suffix.isEmpty()) { commitDirect(suffix); resetContext(); }
            if (enter) { sendEnter(); resetContext(); }
            requestCandidates(); drainDeferred();
        } else {
            pendingSuffix = suffix; pendingEnter = enter; requestCandidates();
        }
    }
    private void revokeLearning(LastCommit record) {
        if (record == null) return;
        record.revoked = true;
        learningWorker.execute(() -> {
            for (int i = record.receipts.size() - 1; i >= 0; i--) vault.undo(record.receipts.get(i));
            main.post(() -> { if (active && !destroyed && editorRead == null && !buffer.isEmpty()) requestCandidates(); });
        });
    }
    private void undoSelection() {
        LastCommit record = lastCommit;
        if (record == null || !buffer.isEmpty()) return;
        // Editor reads may wait on IPC. Keep them off the UI thread and bind the
        // result to this editor session before editing; subsequent keys wait in order.
        readEditor(record.text.length(), (ic, selected, before) -> {
            if (record != lastCommit || (selected != null && selected.length() > 0) || before == null || !record.text.contentEquals(before)) { lastCommit = null; render(); return; }
            ic.beginBatchEdit();
            try {
                if (!ic.deleteSurroundingText(record.text.length(), 0)) return;
                selection.deleteBefore(record.text.length()); revokeLearning(record);
                buffer = record.code; contextTokens = record.context; t9.restore(record.prefix, buffer);
                phraseText = record.phraseText; phraseCode = record.phraseCode; phraseOriginal = record.phraseOriginal; phraseExplicit = record.phraseExplicit;
                lastCommit = null; composing();
            } finally { ic.endBatchEdit(); }
            requestCandidates();
        });
    }
    private void finishRaw() {
        String suffix = pendingSuffix; boolean enter = pendingEnter;
        flushRaw(); if (suffix != null && !suffix.isEmpty()) commitDirect(suffix); if (enter) sendEnter(); drainDeferred();
    }
    private void drainDeferred() {
        if (drainingDeferred) return;
        final long focus = focusSerial;
        // Drain in this same main-thread turn. Posting another turn lets a newly
        // delivered key overtake keys buffered before the candidate commit.
        drainingDeferred = true;
        try {
            while (active && focus == focusSerial && pendingSuffix == null && editorRead == null && !deferredKeys.isEmpty()) key(deferredKeys.removeFirst());
        } finally { drainingDeferred = false; }
    }
    private void flushRaw() {
        if (!buffer.isEmpty()) commitDirect(buffer);
        buffer = ""; invalidate(); InputConnection ic = getCurrentInputConnection(); if (ic != null) ic.finishComposingText(); render();
        resetContext(); resetPhrase(); t9.clear();
    }
    private boolean commitDirect(String text) {
        InputConnection ic = getCurrentInputConnection();
        boolean committed = ic != null && ic.commitText(text, 1);
        if (committed) selection.commit(text.length());
        return committed;
    }
    private void backspace() {
        if (pendingSuffix != null && !deferredKeys.isEmpty()) { deferredKeys.removeLast(); return; }
        pendingSuffix = null; pendingEnter = false;
        if (!buffer.isEmpty()) {
            buffer = buffer.substring(0, buffer.length() - 1); t9.adjust(buffer); composing(); requestCandidates(); return;
        }
        revokeLearning(lastCommit); resetContext(); invalidate(); render();
        readEditor(256, (ic, selected, before) -> {
            if (selected != null && selected.length() > 0) { commitDirect(""); return; }
            // ICU implements extended grapheme boundaries, including ZWJ emoji and combining marks.
            if (before == null || before.length() == 0) { ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL)); ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL)); return; }
            android.icu.text.BreakIterator iterator = android.icu.text.BreakIterator.getCharacterInstance();
            iterator.setText(before.toString()); int start = iterator.preceding(before.length());
            int units = start < 0 ? Character.charCount(Character.codePointBefore(before, before.length())) : before.length() - start;
            if (ic.deleteSurroundingText(units, 0)) selection.deleteBefore(units);
        });
    }
    private void sendEnter() {
        InputConnection ic = getCurrentInputConnection(); if (ic == null) return;
        if (!sendDefaultEditorAction(true)) {
            ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER));
            ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER));
        }
    }
    @Override public void onUpdateSelection(int oldStart, int oldEnd, int newStart, int newEnd, int candidatesStart, int candidatesEnd) {
        super.onUpdateSelection(oldStart, oldEnd, newStart, newEnd, candidatesStart, candidatesEnd);
        if (selection.acknowledge(newStart, newEnd, candidatesStart, candidatesEnd)) return;
        if (editorRead != null) { editorRead = null; focusSerial++; deferredKeys.clear(); }
        if (!buffer.isEmpty() && (newStart != newEnd || (candidatesEnd >= 0 && newEnd != candidatesEnd) || candidatesEnd < 0)) {
            // The app moved the cursor or took over composing. Never apply stale candidates there.
            buffer = ""; invalidate(); focusSerial++; deferredKeys.clear();
            resetContext(); resetPhrase(); t9.clear();
            InputConnection ic = getCurrentInputConnection();
            if (candidatesEnd >= 0 && ic != null && ic.finishComposingText()) selection.finishAt(newStart, newEnd);
            else selection.external(newStart, newEnd);
            render(); return;
        }
        if (buffer.isEmpty()) { selection.external(newStart, newEnd); resetContext(); resetPhrase(); t9.clear(); invalidate(); render(); }
    }
    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (!active || event.isCtrlPressed() || event.isAltPressed() || event.isMetaPressed()) return super.onKeyDown(keyCode, event);
        if (keyCode == KeyEvent.KEYCODE_DEL) { key("BACKSPACE"); return true; }
        if (keyCode == KeyEvent.KEYCODE_SPACE) { key("SPACE"); return true; }
        if (keyCode == KeyEvent.KEYCODE_ENTER && (!buffer.isEmpty() || editorRead != null)) { key("ENTER"); return true; }
        if (keyCode == KeyEvent.KEYCODE_ESCAPE && !buffer.isEmpty()) { cancelComposition(); return true; }
        int unicode = event.getUnicodeChar();
        if (editorRead != null && unicode >= 0x21 && unicode <= 0x7e) { key(Character.toString((char) unicode)); return true; }
        if (mode.equals("zh") && unicode >= 'a' && unicode <= 'z') { key(Character.toString((char) unicode)); return true; }
        if (mode.equals("zh") && prefs.t9() && unicode >= '2' && unicode <= '9') { key(Character.toString((char) unicode)); return true; }
        if (mode.equals("zh") && !buffer.isEmpty() && unicode >= 0x21 && unicode <= 0x7e) {
            key(Character.toString((char) unicode)); return true;
        }
        return super.onKeyDown(keyCode, event);
    }
    private void open(Class<?> target) {
        cancelComposition(); requestHideSelf(0); startActivity(new Intent(this, target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
    private void render() {
        if (keyboard == null) return;
        String status = failed ? "词库暂不可用，请重启输入法"
                : !ready ? "正在准备离线词库…"
                : privateMode() ? "隐身输入" : "";
        if (!buffer.isEmpty()) status = buffer;
        if (!t9.prefix().isEmpty() && !buffer.isEmpty()) status = t9.prefix() + buffer.substring(Math.min(buffer.length(), t9.consumed()));
        if (buffer.isEmpty() && !candidates.isEmpty() && candidates.get(0).prediction) status = "联想";
        keyboard.renderLayout(mode, prefs.t9(), shift, enterLabel, forceAscii || previousMode.equals("en"), capsLock, numericField);
        keyboard.state(status, privateMode(), candidates, candidatesRevision, !buffer.isEmpty() && candidatesRevision < 0,
                !buffer.isEmpty(), lastCommit != null && buffer.isEmpty(), t9.options(buffer, candidates), t9.prefix(), sensitive);
    }
    private static String actionLabel(EditorInfo info) {
        if (info == null || (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) return "换行";
        switch (info.imeOptions & EditorInfo.IME_MASK_ACTION) {
            case EditorInfo.IME_ACTION_SEARCH: return "搜索";
            case EditorInfo.IME_ACTION_SEND: return "发送";
            case EditorInfo.IME_ACTION_DONE: return "完成";
            case EditorInfo.IME_ACTION_NEXT: return "下一项";
            case EditorInfo.IME_ACTION_GO: return "前往";
            default: return "换行";
        }
    }
}
