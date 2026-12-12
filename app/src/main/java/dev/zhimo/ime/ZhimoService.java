package dev.zhimo.ime;

import android.content.Intent;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.ContextThemeWrapper;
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
    private EnglishLexicon englishLexicon;
    private boolean loadingEnglish;
    // English mode displays the typed spelling in the editor, never auto-replaces it.
    private String latinTail = "";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ScheduledThreadPoolExecutor worker = new ScheduledThreadPoolExecutor(1);
    private final ExecutorService learningWorker = Executors.newSingleThreadExecutor();
    private final SessionGate gate = new SessionGate();
    private final SelectionTracker selection = new SelectionTracker();
    private NativeEngine engine;
    private MemoryVault vault;
    private PrivateClipboard clips;
    private AutoClipboard autoClipboard;
    private boolean protectedClipField;
    private volatile Object clipboardJob, clipboardListJob;
    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (Intent.ACTION_USER_PRESENT.equals(action) || Intent.ACTION_SCREEN_ON.equals(action)) {
                autoClipboard.resumeIfUnlocked(); return;
            }
            if (Intent.ACTION_INPUT_METHOD_CHANGED.equals(action)) { autoClipboard.inputMethodChanged(); return; }
            autoClipboard.screenOff(); cancelClipboardJob(); if (keyboard != null) { keyboard.cancelTouches(); keyboard.clearSymbolSession(); if (keyboard.clipboardPanel() != null) keyboard.closePanel(); }
        }
    };
    private Prefs prefs;
    private KeyboardView keyboard;
    private Future<?> pending;
    private boolean ready, gru, failed, active, sensitive, forceAscii, numericField, shift, destroyed;
    private boolean capsLock;
    private boolean communityLoadStarted;
    private final java.util.HashSet<Long> composingReturns = new java.util.HashSet<>();
    private int fieldType;

    private String buffer = "", mode = "zh", previousMode = "zh", scope = "", enterLabel = "换行";
    private String pendingSuffix;
    private List<Candidate> candidates = Collections.emptyList();
    private long candidatesRevision = -1;
    private long focusSerial;
    private final ArrayDeque<String> deferredKeys = new ArrayDeque<>();
    private boolean drainingDeferred;
    private final T9Composer t9 = new T9Composer();
    private int[] contextTokens = new int[0];
    private String phraseText = "", phraseCode = "", phraseOriginal = "";
    private boolean phraseExplicit, privateSpelling;
    private LastCommit lastCommit;
    private final ExecutorService editorWorker = Executors.newSingleThreadExecutor();
    private final ExecutorService clipboardWorker = Executors.newSingleThreadExecutor();
    private final ExecutorService stickerWorker = Executors.newSingleThreadExecutor();
    private volatile Object stickerRequest;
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
                if (active && focus == focusSerial && connection == getCurrentInputConnection())
                    action.accept(connection, selectionText, precedingText);
                drainDeferred();
            });
        });
    }
    private static final class LastCommit {
        String text, code, prefix, phraseText, phraseCode, phraseOriginal;
        int[] context;
        boolean phraseExplicit, privateSpelling;
        volatile boolean revoked;
        volatile List<MemoryVault.Receipt> receipts = Collections.emptyList();
    }
    private void resetContext() { contextTokens = new int[0]; lastCommit = null; }
    private void resetPhrase() { phraseText = phraseCode = phraseOriginal = ""; phraseExplicit = false; }
    private void appendContext(Candidate candidate, boolean protectedInput) {
        if (protectedInput || !prefs.predictions() || candidate.tokens.length == 0) { contextTokens = new int[0]; return; }
        int[] all = new int[contextTokens.length + candidate.tokens.length];
        System.arraycopy(contextTokens, 0, all, 0, contextTokens.length);
        System.arraycopy(candidate.tokens, 0, all, contextTokens.length, candidate.tokens.length);
        contextTokens = Arrays.copyOfRange(all, Math.max(0, all.length - 8), all.length);
    }

    @Override public void onCreate() {
        super.onCreate(); prefs = new Prefs(this); vault = MemoryVault.get(this);
        clips = PrivateClipboard.get(this);
        autoClipboard = new AutoClipboard(this, prefs, clips, main, clipboardWorker, this::refreshClips);
        autoClipboard.configure(false);
        IntentFilter off = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        off.addAction(Intent.ACTION_USER_PRESENT);
        off.addAction(Intent.ACTION_SCREEN_ON);
        off.addAction(Intent.ACTION_INPUT_METHOD_CHANGED);
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(screenOff, off, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(screenOff, off);
        worker.setRemoveOnCancelPolicy(true); prefs.data.registerOnSharedPreferenceChangeListener(this);
        warmCommunityWords();
        warmEnglish();
        warmLargeWords();
        worker.execute(() -> {
            boolean ok = false, hasGru = false;
            try { engine = new NativeEngine(); ok = engine.initialize(this); hasGru = ok && engine.hasGru(); }
            catch (Exception | LinkageError error) { /* No input text or paths in logs. */ }
            final boolean result = ok, neural = hasGru;
            main.post(() -> { if (destroyed) return; ready = result; gru = neural; failed = !result; if (active) requestCandidates(); else render(); });
        });
    }
    private void warmEnglish() {
        if (loadingEnglish || englishLexicon != null || !prefs.englishCandidates()) return;
        loadingEnglish = true;
        new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            EnglishLexicon loaded;
            try { loaded = new EnglishLexicon(getAssets().open("english.trie.gz")); }
            catch (java.io.IOException | RuntimeException ignored) { loaded = null; }
            final EnglishLexicon result = loaded;
            main.post(() -> {
                loadingEnglish = false;
                if (destroyed || !prefs.englishCandidates()) return;
                englishLexicon = result;
                if (active && result != null && (!buffer.isEmpty() || !latinTail.isEmpty())) requestCandidates();
            });
        }, "english-dictionary-load").start();
    }
    private void warmCommunityWords() {
        if (communityLoadStarted || !prefs.communityWords()) return;
        communityLoadStarted = true;
        CommunityWords store = CommunityWords.get(this);
        if (store.available() != CommunityLexicon.EMPTY) return;
        new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            store.snapshot();
            main.post(() -> {
                if (!destroyed && active && !buffer.isEmpty() && prefs.communityWords() && !protectedComposition())
                    requestCandidates();
            });
        }, "community-dictionary-load").start();
    }
    private void warmLargeWords() {
        if (!prefs.largeWords()) return;
        learningWorker.execute(() -> {
            LargeWords store = LargeWords.get(this);
            store.restore();
            if (store.available() != null) main.post(() -> {
                if (!destroyed && active && prefs.largeWords() && !buffer.isEmpty() && !protectedComposition()) requestCandidates();
            });
        });
    }
    @Override public View onCreateInputView() {
        keyboard = createKeyboard();
        render();
        return keyboard;
    }
    private KeyboardView createKeyboard() {
        return new KeyboardView(new ContextThemeWrapper(this, R.style.KeyboardSurface), this);
    }
    @Override public boolean onEvaluateFullscreenMode() { return false; }
    @Override public void onStartInput(EditorInfo info, boolean restarting) {
        super.onStartInput(info, restarting);
        if (!restarting && keyboard != null) keyboard.finishTouchSession();
        cancelClipboardJob();
        editorRead = null;
        invalidate(); focusSerial++; deferredKeys.clear(); active = true; buffer = ""; latinTail = ""; shift = false; capsLock = false;
        if (keyboard != null) { keyboard.closePanel(); keyboard.clearSymbolSession(); }
        resetContext(); resetPhrase(); t9.clear();
        int type = info == null ? 0 : info.inputType, options = info == null ? 0 : info.imeOptions;
        selection.reset(info == null ? -1 : info.initialSelStart, info == null ? -1 : info.initialSelEnd);
        sensitive = PrivacyPolicy.sensitive(type, options); forceAscii = PrivacyPolicy.ascii(type, options);
        // Android also binds its default IME to a dummy TYPE_NULL editor in reading apps.
        protectedClipField = sensitive && ((type & InputType.TYPE_MASK_CLASS) != InputType.TYPE_NULL
                || (options & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0);
        autoClipboard.configure(protectedClipField);
        autoClipboard.resumeIfUnlocked();
        autoClipboard.reconcile();
        fieldType = type;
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
        warmEnglish();
        if (keyboard != null) keyboard.refreshBottomInsets();
        autoClipboard.reconcile();
        if (getWindow() != null) {
            updateNavigationColor();
            updateSecureWindow();
        }
        if (!buffer.isEmpty()) requestCandidates(); else render();
    }
    @Override public void onFinishInput() {
        protectedClipField = false; autoClipboard.configure(false);
        cancelClipboardJob(); if (keyboard != null && keyboard.clipboardPanel() != null) keyboard.closePanel();
        editorRead = null;
        invalidate(); focusSerial++; deferredKeys.clear(); active = false; buffer = ""; latinTail = ""; scope = ""; sensitive = true;
        resetContext(); resetPhrase(); t9.clear();
        render(); super.onFinishInput();
    }
    @Override public void onFinishInputView(boolean finishingInput) {
        cancelClipboardJob();
        if (keyboard != null) { keyboard.closePanel(); keyboard.clearSymbolSession(); }
        editorRead = null;
        // Hide invalidates pending commits even if the editor connection remains alive.
        invalidate(); focusSerial++; deferredKeys.clear(); pendingSuffix = null;
        // The framework finishes the editor's composing span on hide. Leave
        // its text in place, but never replay the old spelling after reopening.
        buffer = ""; latinTail = ""; selection.finishComposition();
        resetContext(); resetPhrase(); t9.clear();
        if (keyboard != null) keyboard.finishTouchSession();
        super.onFinishInputView(finishingInput);
    }
    @Override public void onDestroy() {
        autoClipboard.close();
        cancelClipboardJob(); unregisterReceiver(screenOff);
        destroyed = true; invalidate(); active = false; prefs.data.unregisterOnSharedPreferenceChangeListener(this);
        worker.execute(() -> { if (engine != null) engine.close(); }); worker.shutdown();
        learningWorker.shutdown();
        cancelStickerRequests();
        editorWorker.shutdown(); clipboardWorker.shutdown(); stickerWorker.shutdown();
        main.removeCallbacksAndMessages(null); super.onDestroy();
    }
    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (!active && level >= TRIM_MEMORY_BACKGROUND) englishLexicon = null;
        if (!destroyed && level >= TRIM_MEMORY_RUNNING_LOW) worker.execute(() -> { if (engine != null) engine.trimCaches(); });
    }
    private boolean privateMode() { return sensitive || prefs.incognito(); }
    // A spelling that crossed a privacy boundary stays excluded from learning through its final pick or undo.
    private boolean protectedComposition() { return privateMode() || (!buffer.isEmpty() && privateSpelling); }
    private void updateNavigationColor() {
        if (keyboard != null && getWindow() != null && getWindow().getWindow() != null)
            getWindow().getWindow().setNavigationBarColor(keyboard.surfaceColor());
    }
    private void updateSecureWindow() {
        if (getWindow() == null || getWindow().getWindow() == null) return;
        android.view.Window window = getWindow().getWindow();
        boolean required = protectedComposition() || keyboard != null && keyboard.clipboardPanel() != null;
        int flag = WindowManager.LayoutParams.FLAG_SECURE;
        if (((window.getAttributes().flags & flag) != 0) != required)
            window.setFlags(required ? flag : 0, flag);
    }
    private void advanceQuery() {
        gate.advance();
        if (pending != null) pending.cancel(false);
        candidatesRevision = -1;
    }
    private void invalidate() {
        advanceQuery(); candidates = Collections.emptyList(); pendingSuffix = null;
    }
    private void cancelComposition() {
        cancelClipboardJob();
        editorRead = null;
        finishLatin();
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
        if (key != null && key.startsWith("clipSession.")) return;
        if ("englishCandidates".equals(key)) {
            if (prefs.englishCandidates()) warmEnglish();
            else { finishLatin(); englishLexicon = null; }
            if (active) requestCandidates();
            return;
        }
        if ("communityWords".equals(key)) warmCommunityWords();
        if ("largeWords".equals(key)) warmLargeWords();
        if ("autoStickerCapture".equals(key)) autoClipboard.invalidateStickerCapture();
        if ("sensitiveClips".equals(key)) {
            autoClipboard.invalidate();
            if (!prefs.sensitiveClips()) {
                cancelClipboardJob();
                if (sensitive && keyboard != null && keyboard.clipboardPanel() != null) keyboard.closePanel();
            }
        }
        if ("autoClip".equals(key) || "sensitiveClips".equals(key) || "incognito".equals(key)) autoClipboard.configure(protectedClipField);
        if (keyboard != null && !keyboard.matchesStyle(prefs)) {
            keyboard.finishTouchSession();
            keyboard = createKeyboard(); setInputView(keyboard); updateNavigationColor();
        }
        if (keyboard != null && ("hand".equals(key) || "bottomSpace".equals(key))) keyboard.applyKeyboardPadding();
        if ("incognito".equals(key) || "learning".equals(key)) {
            finishLatin();
            cancelClipboardJob(); if (keyboard != null && keyboard.clipboardPanel() != null) keyboard.closePanel();
            vault.invalidatePending();
            if (active) {
                if ("incognito".equals(key)) {
                    editorRead = null; focusSerial++; deferredKeys.clear();
                    invalidate(); resetContext(); resetPhrase();
                    privateSpelling = !buffer.isEmpty();
                    updateSecureWindow();
                    requestCandidates();
                    return;
                }
                cancelComposition(); updateSecureWindow();
            }
        } else if ("t9".equals(key) && active) cancelComposition();
        else if (("predictions".equals(key) || "correction".equals(key) || "hotwords".equals(key) || "hotRevision".equals(key)
                || "communityWords".equals(key) || "communityRevision".equals(key)
                || "largeWords".equals(key) || "largeRevision".equals(key)) && active) {
            if (!prefs.predictions()) resetContext();
            requestCandidates();
        }
        render();
    }
    private boolean canSuggestEnglish() {
        return prefs.englishCandidates() && !protectedComposition() && !forceAscii
                && (fieldType & InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) == 0;
    }
    private void requestCandidates() {
        if (!latinTail.isEmpty()) { suggestLatin(); return; }
        advanceQuery();
        // A new ticket disables the still-painted cells. Swap them directly for
        // the remainder or next-word results, including across a successful pick.
        final long ticket = gate.current(); final String code = buffer.toLowerCase(Locale.ROOT), app = scope;
        final boolean protectedInput = protectedComposition();
        final boolean numeric = code.matches("[2-9']+"), allowMemory = !protectedInput && prefs.learning();
        final String prefix = numeric ? t9.prefix() : "";
        final int[] context = protectedInput || !prefs.predictions() ? new int[0] : contextTokens.clone();
        final boolean prediction = code.isEmpty(), correct = prefs.correction(), hot = prefs.hotwords() && !protectedInput;
        final boolean community = !prediction && !protectedInput && prefs.communityWords();
        final boolean large = !prediction && !protectedInput && prefs.largeWords();
        final String spelling = buffer;
        final EnglishLexicon english = !prediction && prefix.isEmpty() && canSuggestEnglish() ? englishLexicon : null;
        if (!active || (prediction && (context.length == 0 || !mode.equals("zh")))) {
            candidates = Collections.emptyList(); render(); return;
        }
        if (!ready) {
            if (failed && pendingSuffix != null) finishRaw();
            render(); return;
        }
        pending = worker.schedule(() -> {
            if (!gate.accepts(ticket)) return;
            List<Candidate> result;
            try {
                result = prediction ? engine.predictions(context) : engine.candidates(code, numeric, prefix, context, correct);
                HotWords.Pack board = hot && !prediction ? HotWords.get(this).snapshot() : null;
                long now = System.currentTimeMillis();
                if (board != null && !board.isDouyinBoard()) result = board.rank(result, code, numeric, prefix, now);
                // Memory reads as well as writes are disabled in private fields.
                Set<String> rejected = Collections.emptySet();
                if (allowMemory && !prediction) {
                    if (!gate.accepts(ticket)) return;
                    List<MemoryEntry> memories = vault.candidates(code, numeric, app, correct);
                    rejected = Personalizer.rejectedTexts(memories, code, app);
                    result = Personalizer.rank(result, memories, code, numeric, prefix, app, now, correct, rejected);
                }
                if (correct && !numeric && !prediction && (hot || allowMemory)) result = TypoCandidates.afterLocalRanking(result);
                if (community || large) {
                    LargeLexicon disk = large ? LargeWords.get(this).available() : null;
                    CommunityLexicon local = community ? CommunityWords.get(this).available() : CommunityLexicon.EMPTY;
                    result = local.rank(result, code, numeric, prefix, correct, rejected, disk == null ? null :
                            (hits, raw, flat, digits, locked, repair) -> disk.query(hits, raw, flat, digits, locked, repair, () -> gate.accepts(ticket)));
                }
                if (board != null && board.isDouyinBoard()) result = board.rank(result, code, numeric, prefix, now);
            } catch (RuntimeException error) { result = Collections.emptyList(); }
            if (english != null && gate.accepts(ticket)) {
                try { result = english.mix(result, spelling, numeric, correct); }
                catch (RuntimeException ignored) { /* Keep the Chinese ranking available. */ }
            }
            final List<Candidate> choices = result;
            main.post(() -> {
                if (!active || !gate.accepts(ticket)) return;
                candidates = choices; candidatesRevision = ticket;
                if (pendingSuffix != null) {
                    if (!candidates.isEmpty()) select(candidates.get(0), ticket, false);
                    else finishRaw();
                } else render();
            });
        }, pendingSuffix == null && !prediction ? 12 : 0, TimeUnit.MILLISECONDS);
        render();
    }
    private void suggestLatin() {
        advanceQuery();
        final EnglishLexicon dictionary = englishLexicon;
        final String spelling = latinTail;
        if (spelling.length() < 2 || dictionary == null || !canSuggestEnglish()) {
            candidates = Collections.emptyList(); render(); return;
        }
        final long ticket = gate.current();
        final boolean correct = prefs.correction();
        pending = worker.schedule(() -> {
            if (!gate.accepts(ticket)) return;
            List<Candidate> words = new ArrayList<>();
            for (String word : dictionary.suggest(spelling, false, correct))
                if (!word.equals(spelling)) words.add(Candidate.english(word, spelling.length()));
            main.post(() -> {
                if (!active || !gate.accepts(ticket) || !spelling.equals(latinTail)) return;
                candidates = words; candidatesRevision = ticket; render();
            });
        }, 12, TimeUnit.MILLISECONDS);
        render();
    }
    private boolean composeLatin(String spelling) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null || !ic.setComposingText(spelling, 1)) { finishLatin(); return false; }
        selection.compose(spelling.length());
        latinTail = spelling;
        resetContext();
        if (spelling.isEmpty()) { ic.finishComposingText(); selection.finishComposition(); }
        suggestLatin();
        return true;
    }
    private void finishLatin() {
        if (latinTail.isEmpty()) return;
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) ic.finishComposingText();
        selection.finishComposition(); latinTail = "";
        invalidate(); render();
    }
    @Override public void key(String key) {
        if (!active && !key.equals("SETTINGS")) return;
        if (mode.equals("en") && editorRead == null && buffer.isEmpty()) {
            if (key.length() == 1 && key.charAt(0) >= 'a' && key.charAt(0) <= 'z' && canSuggestEnglish()) {
                String letter = shift ? key.toUpperCase(Locale.ROOT) : key;
                if (latinTail.length() >= 24) finishLatin();
                if (composeLatin(latinTail + letter)) return;
            } else if (!key.equals("SHIFT") && !key.equals("BACKSPACE") && !key.equals("HARD_DELETE")) finishLatin();
        }
        if (key.equals("CLIP_OPEN")) {
            if (keyboard.clipboardPanel() != null) keyboard.closePanel();
            else if (clipboardAllowed()) {
                // Secure the window before constructing previews or requesting their contents.
                getWindow().getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
                keyboard.openClipboard();
                autoClipboard.reconcile();
                refreshClips();
            }
            return;
        }
        if (editorRead != null && !Arrays.asList("PRIVATE", "HIDE", "SETTINGS", "MEMORY").contains(key)) {
            deferredKeys.addLast(key); return;
        }
        if (key.startsWith("SYLLABLE:")) {
            if (pendingSuffix == null && t9.choose(key.substring(9), buffer)) requestCandidates();
            return;
        }
        if (key.startsWith("FORGET:")) {
            if (!protectedComposition() && prefs.learning()) {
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
            List<String> choices = t9.options(buffer, candidatesRevision >= 0 ? candidates : Collections.emptyList());
            if (!choices.isEmpty() && t9.choose(choices.get(0), buffer)) requestCandidates();
            return;
        }
        if (key.startsWith(WeChatShare.BATCH_COMMAND)) {
            if (!buffer.isEmpty()) { deferredKeys.addLast(key); commitTop(""); return; }
            if (keyboard != null && isInputViewShown()) keyboard.shareSelectedStickers(key.substring(WeChatShare.BATCH_COMMAND.length()));
            return;
        }
        if (key.startsWith("STICKER_TAP:") || key.startsWith("STICKER_SEND:") || key.startsWith("STICKER_SHARE:") || key.startsWith("STICKER_INSERT:")
                || key.startsWith("STICKER_WX_FRIENDS:") || key.startsWith("STICKER_WX_PHOTO:")) {
            if (!buffer.isEmpty()) { deferredKeys.addLast(key); commitTop(""); return; }
            final long focus = focusSerial; final InputConnection target = getCurrentInputConnection();
            final KeyboardView origin = keyboard;
            if (origin == null || !origin.stickerActionsOpen() || !isInputViewShown() || deviceLocked()) return;
            // Resolve off the clipboard queue. A newer tap supersedes an unresolved
            // lookup, and changing panels cancels it even within the same editor.
            final Object request = new Object();
            stickerRequest = request;
            stickerWorker.execute(() -> {
                if (request != stickerRequest) return;
                StickerLibrary.Item found;
                try {
                    found = StickerLibrary.get(this).item(key.substring(key.indexOf(':') + 1));
                } catch (Exception e) { found = null; }
                final StickerLibrary.Item item = found;
                main.post(() -> {
                    if (stickerRequest != request) return;
                    stickerRequest = null;
                    if (!active || destroyed || focus != focusSerial || getCurrentInputConnection() != target
                            || keyboard != origin || !origin.stickerActionsOpen() || !isInputViewShown() || deviceLocked()) return;
                    if (item == null) { clipNotice("这张表情暂时无法读取"); return; }
                    if (key.startsWith("STICKER_TAP:") || key.startsWith("STICKER_INSERT:")) {
                        insertSticker(item, key.startsWith("STICKER_TAP:"));
                    } else if (key.startsWith("STICKER_WX_")) {
                        WeChatShare.Destination destination = key.startsWith("STICKER_WX_FRIENDS:")
                                ? WeChatShare.Destination.FRIENDS : WeChatShare.Destination.PHOTO_ACCOUNT;
                        if (!WeChatShare.open(this, item, destination)) {
                            clipNotice("此微信入口暂不可用，可按图片分享");
                            origin.showStickerActions(item, KeyboardView.StickerActions.MORE);
                        }
                    } else MediaSend.shareSticker(this, item, key.startsWith("STICKER_SEND:"));
                });
            });
            return;
        }
        if (key.startsWith("CLIP_")) { clipboardAction(key); return; }
        if (key.startsWith("INSERT:")) {
            String literal = key.substring(7);
            if (!buffer.isEmpty()) commitTop(literal);
            else { commitDirect(literal); resetContext(); invalidate(); render(); }
            return;
        }
        switch (key) {
            case "DISMISS_PREDICTIONS":
                if (buffer.isEmpty()) { contextTokens = new int[0]; invalidate(); render(); }
                return;
            case "UNDO": undoSelection(); return;
            case "LITERAL": flushRaw(); return;
            case "CLEAR": cancelComposition(); return;
            case "UNLOCK": if (t9.undo()) requestCandidates(); return;
            case "CURSOR_LEFT": case "CURSOR_RIGHT": case "CURSOR_UP": case "CURSOR_DOWN":
            case "CURSOR_HOME": case "CURSOR_END":
                if (!buffer.isEmpty()) { deferredKeys.addLast(key); commitTop(""); return; }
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
            case "EDIT_SELECT_ALL": case "SYSTEM_PASTE":
                if (sensitive && key.equals("EDIT_SELECT_ALL")) return;
                if (!buffer.isEmpty()) { deferredKeys.addLast(key); commitTop(""); return; }
                resetContext(); resetPhrase(); invalidate();
                InputConnection connection = getCurrentInputConnection();
                if (connection != null) {
                    int action = key.equals("EDIT_SELECT_ALL") ? android.R.id.selectAll : android.R.id.paste;
                    if (!connection.performContextMenuAction(action))
                        android.widget.Toast.makeText(this, "当前输入框暂不支持此操作", android.widget.Toast.LENGTH_SHORT).show();
                }
                render(); return;
            case "STICKER_MANAGE": cancelStickerRequests(); open(StickerActivity.class); return;
            case "HOME": open(MainActivity.class); return;
            case "STYLE_SETTINGS": open(ProfilesActivity.class); return;
            case "SETTINGS": open(SettingsActivity.class); return;
            case "MEMORY": if (!privateMode()) open(MemoryActivity.class); return;
            case "PRIVATE": prefs.put("incognito", !prefs.incognito()); return;
            case "HIDE": cancelClipboardJob(); requestHideSelf(0); return;
            case "LAYOUT": if (!forceAscii && !numericField) { cancelComposition(); prefs.put("t9", !prefs.t9()); mode = "zh"; render(); } return;
            case "LANG": if (!forceAscii && !numericField && flushRaw()) { mode = mode.equals("en") ? "zh" : "en"; previousMode = mode; prefs.put("english", mode.equals("en")); render(); } return;
            case "NUMBER": case "SYMBOL":
                if (numericField) return;
                if (!flushRaw()) return;
                if (mode.equals("zh") || mode.equals("en")) previousMode = mode;
                mode = key.equals("NUMBER") ? "number" : "symbol"; render(); return;
            case "BACK_MODE": if (!numericField) { mode = forceAscii ? "en" : previousMode; render(); } return;
            case "SHIFT":
                capsLock = !capsLock; shift = capsLock; render(); return;
            case "BACKSPACE": case "HARD_DELETE": backspace(() -> true); return;
            case "SPACE": if (!buffer.isEmpty()) commitTop(""); else { commitDirect(" "); resetContext(); invalidate(); render(); } return;
            case "ENTER": if (!buffer.isEmpty()) flushRaw(); else { sendEnter(); resetContext(); invalidate(); render(); } return;
        }
        boolean letter = key.length() == 1 && key.charAt(0) >= 'a' && key.charAt(0) <= 'z';
        boolean upperLetter = key.length() == 1 && key.charAt(0) >= 'A' && key.charAt(0) <= 'Z';
        boolean digit = key.length() == 1 && key.charAt(0) >= '2' && key.charAt(0) <= '9';
        if (mode.equals("zh") && (letter || upperLetter || (prefs.t9() && digit) || key.equals("'"))) {
            if (buffer.length() >= 80 || (key.equals("'") && (buffer.isEmpty() || buffer.endsWith("'")))) return;
            if (buffer.isEmpty()) { resetPhrase(); t9.clear(); lastCommit = null; privateSpelling = privateMode(); }
            pendingSuffix = null; buffer += key; composing(); requestCandidates();
        } else {
            String text = letter && shift && mode.equals("en") ? key.toUpperCase(Locale.ROOT) : key;
            if (!buffer.isEmpty()) commitTop(text); else { commitDirect(text); resetContext(); invalidate(); render(); }
        }
    }
    @Override public boolean inWeChat() { return WeChatShare.PACKAGE.equals(scope); }
    @Override public void cancelStickerRequests() {
        stickerRequest = null;
        deferredKeys.removeIf(key -> key.startsWith("STICKER_"));
    }
    private void insertSticker(StickerLibrary.Item item, boolean tileTap) {
        boolean weChat = inWeChat();
        boolean currentChatGif = tileTap && weChat && "image/gif".equals(item.mime);
        boolean inserted = currentChatGif ? insertWeChatGif(item) : insertMedia(item.uri(), item.mime, item.name);
        if (inserted) {
            if (keyboard != null) keyboard.stickerInserted();
            return;
        }
        if (tileTap && weChat && !currentChatGif && !protectedComposition() && !deviceLocked()
                && WeChatShare.open(this, item, WeChatShare.Destination.FRIENDS)) return;
        if (keyboard != null) keyboard.showStickerActions(item, currentChatGif
                ? KeyboardView.StickerActions.GIF_DECLINED : KeyboardView.StickerActions.INSERT_DECLINED);
    }
    private boolean insertWeChatGif(StickerLibrary.Item item) {
        EditorInfo editor = getCurrentInputEditorInfo();
        if (MediaSend.accepts(editor, MediaUris.FILE_MIME))
            return insertMedia(item.gifFileUri(), MediaUris.FILE_MIME, item.name);
        // A generic image editor may flatten GIFs. Use image delivery automatically only for an explicit GIF type.
        return editor != null && editor.contentMimeTypes != null
                && Arrays.asList(editor.contentMimeTypes).contains("image/gif")
                && insertMedia(item.uri(), item.mime, item.name);
    }
    private boolean insertMedia(android.net.Uri uri, String mime, String name) {
        if (!MediaSend.commit(getCurrentInputEditorInfo(), getCurrentInputConnection(), uri, mime, name)) return false;
        resetContext(); resetPhrase(); invalidate(); render();
        return true;
    }
    private boolean deviceLocked() {
        KeyguardManager guard = getSystemService(KeyguardManager.class);
        return guard == null || guard.isKeyguardLocked();
    }
    private boolean clipboardAllowed() { return active && !destroyed && !prefs.incognito() && (!sensitive || prefs.sensitiveClips()) && !deviceLocked() && isInputViewShown(); }
    private void cancelClipboardJob() {
        if (clipboardJob != null && editorRead == clipboardJob) { editorRead = null; deferredKeys.clear(); }
        clipboardJob = null; clipboardListJob = null;
    }
    @Override public void clipboardClosed() { cancelClipboardJob(); updateSecureWindow(); }
    private void clipNotice(String message) {
        PrivateClipboardPanel panel = keyboard == null ? null : keyboard.clipboardPanel();
        if (panel != null) panel.notifyUser(message);
        else android.widget.Toast.makeText(getApplicationContext(), message, android.widget.Toast.LENGTH_SHORT).show();
    }
    private void refreshClips() {
        PrivateClipboardPanel panel = keyboard == null ? null : keyboard.clipboardPanel();
        if (panel == null || !clipboardAllowed()) return;
        long offset = panel.offset(); Object token = new Object(); clipboardListJob = token;
        boolean pinnedFirst = panel.pinnedFirst();
        clipboardWorker.execute(() -> {
            if (clipboardListJob != token) return;
            try {
                PrivateClipboard.Page rows = clips.page(offset, pinnedFirst);
                main.post(() -> { if (clipboardListJob == token && clipboardAllowed()) panel.show(rows); });
            } catch (PrivateClipboard.Problem error) {
                main.post(() -> { if (clipboardListJob == token && clipboardAllowed()) panel.failed(error.getMessage()); });
            }
        });
    }
    private void clipboardAction(String command) {
        if (!clipboardAllowed()) return;
        if (command.equals("CLIP_PREV") || command.equals("CLIP_NEXT") || command.equals("CLIP_ORDER")) {
            PrivateClipboardPanel panel = keyboard.clipboardPanel();
            if (panel != null) {
                if (command.equals("CLIP_ORDER")) panel.toggleOrder();
                else panel.move(command.equals("CLIP_NEXT"));
                refreshClips();
            }
            return;
        }
        boolean paste = command.equals("CLIP_LATEST") || command.startsWith("CLIP_PASTE:");
        boolean capture = command.equals("CLIP_COPY") || command.equals("CLIP_CUT");
        if (!capture && !command.equals("CLIP_LATEST") && keyboard.clipboardPanel() == null) return;
        if (paste && !buffer.isEmpty()) { deferredKeys.addLast(command); commitTop(""); return; }
        // Queue an outstanding system copy before looking up the most recent
        // private entry. Both operations run in order on clipboardWorker.
        if (command.equals("CLIP_LATEST")) autoClipboard.reconcile();
        InputConnection connection = getCurrentInputConnection();
        if (connection == null) return;
        int expectedLength = selection.selectedLength(); final boolean secretSelection = sensitive;
        final SystemClipImport importer;
        try { importer = command.equals("CLIP_IMPORT") ? new SystemClipImport(this) : null; }
        catch (RuntimeException e) { clipNotice("系统剪贴板暂不可用"); return; }
        Object token = new Object(); clipboardJob = token; editorRead = token;
        clipboardWorker.execute(() -> {
            String notice = null, insertion = null; boolean cut = false; PrivateClipboard.Entry attachment = null;
            try {
                if (!currentClipboardJob(token)) return;
                int separator = command.indexOf(':');
                UUID id = separator < 0 ? null : UUID.fromString(command.substring(separator + 1));
                if (capture) {
                    CharSequence selected = connection.getSelectedText(0);
                    if (selected == null || selected.length() == 0) throw new PrivateClipboard.Problem("请先选中要保存的文字");
                    if (expectedLength > 0 && selected.length() != expectedLength)
                        throw new PrivateClipboard.Problem("输入框只返回了部分选区，请分段保存");
                    String original = selected.toString();
                    clips.saveText(original, secretSelection, () -> currentClipboardJob(token));
                    if (command.equals("CLIP_CUT") && currentClipboardJob(token)) {
                        cut = expectedLength == original.length() && android.text.TextUtils.equals(original, connection.getSelectedText(0));
                    }
                    notice = command.equals("CLIP_CUT") && !cut ? "已保存，选区未能核对，原文已保留" : "已长期保存到私人剪贴板";
                } else if (paste) {
                    PrivateClipboard.Entry entry = clips.entry(id);
                    if (entry.attachment) attachment = entry;
                    else insertion = clips.text(entry.id);
                }
                else if (command.equals("CLIP_IMPORT")) {
                    SystemClipImport.Snapshot source = importer.snapshot();
                    SystemClipImport.Snapshot stored = source.forStorage(secretSelection);
                    PrivateClipboard.Saved result = clips.capture(stored,
                            () -> currentClipboardJob(token) && (!stored.sensitive || prefs.sensitiveClips()));
                    notice = result.complete ? "已加密收存" : "有附件暂不可读，系统副本已保留";
                    if (result.complete && prefs.clearSystemClip()) main.post(() -> {
                        if (prefs.clearSystemClip() && currentClipboardJob(token)) {
                            try { importer.clearIfCurrent(source); } catch (Exception changed) { }
                        }
                    });
                } else if (command.equals("CLIP_CLEAR")) { clips.clear(); notice = "私人剪贴板已清空"; }
                else if (command.startsWith("CLIP_DELETE:")) clips.remove(id);
                else if (command.startsWith("CLIP_PIN:")) clips.pin(id);
            } catch (PrivateClipboard.Problem error) { notice = error.getMessage(); }
            catch (RuntimeException error) { notice = "当前输入框或系统剪贴板暂不可用"; }
            finally {
                final PrivateClipboard.Entry media = attachment; final String text = insertion, message = notice; final boolean eraseSelection = cut;
                main.post(() -> {
                    if (clipboardJob != token || editorRead != token) return;
                    clipboardJob = null; editorRead = null;
                    if (clipboardAllowed() && getCurrentInputConnection() == connection) {
                        if (media != null) {
                            if (!insertMedia(media.uri(), media.mime, media.name)) MediaSend.share(this, media.uri(), media.mime);
                        }
                        if (text != null || eraseSelection) {
                            resetContext(); resetPhrase(); invalidate();
                            boolean ok = commitDirect(eraseSelection ? "" : text);
                            if (!ok) clipNotice(eraseSelection ? "已保存，输入框未执行剪切" : "输入框未接受粘贴");
                            if (ok && text != null && keyboard.clipboardPanel() != null) keyboard.closePanel();
                            render();
                        }
                        if (message != null && !eraseSelection) clipNotice(message);
                        if (!paste) refreshClips();
                    }
                    drainDeferred();
                });
            }
        });
    }
    private boolean currentClipboardJob(Object token) { return clipboardJob == token && !prefs.incognito() && !deviceLocked(); }
    private void composing() {
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) { if (ic.setComposingText(buffer, 1)) selection.compose(buffer.length()); if (buffer.isEmpty()) ic.finishComposingText(); }
    }
    private void commitTop(String suffix) {
        pendingSuffix = suffix;
        if (gate.accepts(candidatesRevision) && !candidates.isEmpty()) select(candidates.get(0), candidatesRevision, false);
        else requestCandidates();
    }
    @Override public boolean pick(Candidate candidate, long ticket) {
        return select(candidate, ticket, true);
    }
    @Override public void reject(Candidate candidate, long ticket) {
        if (!active || protectedComposition() || !prefs.learning() || !gate.accepts(ticket) || !candidates.contains(candidate)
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
    private boolean select(Candidate candidate, long ticket, boolean explicit) {
        if (candidate.english && !latinTail.isEmpty()) {
            if (!active || editorRead != null || !explicit || !gate.accepts(ticket) || !candidates.contains(candidate)
                    || !canSuggestEnglish() || !commitDirect(candidate.text)) return false;
            finishLatin();
            return true;
        }
        if (!active || editorRead != null || !gate.accepts(ticket) || (candidate.prediction ? !buffer.isEmpty() : candidate.consumed < 1) || candidate.consumed > buffer.length()
                || !candidates.contains(candidate)) return false;
        if (candidate.english && !explicit) { finishRaw(); return true; }
        InputConnection ic = getCurrentInputConnection(); if (ic == null) return abortCommit();
        String original = buffer.substring(0, candidate.consumed), consumed = original.toLowerCase(Locale.ROOT), remainder = buffer.substring(candidate.consumed);
        while (remainder.startsWith("'")) remainder = remainder.substring(1);
        String suffix = pendingSuffix;
        boolean protectedInput = protectedComposition();
        boolean learn = !candidate.english && !protectedInput && prefs.learning(); String app = scope;
        long memoryTicket = vault.generation();
        LastCommit record = new LastCommit();
        record.privateSpelling = protectedInput;
        record.text = candidate.text; record.code = original; record.prefix = t9.prefix(); record.context = contextTokens.clone();
        record.phraseText = phraseText; record.phraseCode = phraseCode; record.phraseOriginal = phraseOriginal; record.phraseExplicit = phraseExplicit;
        String canonical = MemoryCodes.canonical(consumed, candidate);
        ic.beginBatchEdit();
        boolean committed;
        try {
            committed = ic.commitText(candidate.text, 1);
            if (committed) {
                selection.commit(candidate.text.length()); buffer = remainder; advanceQuery(); pendingSuffix = null; t9.clear();
                if (!buffer.isEmpty()) { if (ic.setComposingText(buffer, 1)) selection.compose(buffer.length()); }
                else ic.finishComposingText();
            }
        } finally { ic.endBatchEdit(); }
        if (!committed) return abortCommit();
        appendContext(candidate, protectedInput);
        phraseText += candidate.text; phraseCode += (phraseCode.isEmpty() ? "" : "'") + canonical; phraseOriginal += consumed;
        phraseExplicit |= explicit;
        final String aggregateText = phraseText, aggregateCode = phraseCode, aggregateOriginal = phraseOriginal;
        final boolean aggregateExplicit = phraseExplicit, aggregate = buffer.isEmpty() && !record.phraseText.isEmpty();
        lastCommit = candidate.prediction || consumed.isEmpty() ? null : record;
        if (learn && !candidate.prediction) learningWorker.execute(() -> {
            if (prefs.learning() && !prefs.incognito() && !record.revoked) {
                List<MemoryVault.Receipt> receipts = new ArrayList<>();
                MemoryVault.Receipt receipt = candidate.memoryId != null ? vault.recordUse(candidate.memoryId, memoryTicket, explicit, canonical, consumed)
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
            requestCandidates(); drainDeferred();
        } else {
            pendingSuffix = suffix; requestCandidates();
        }
        return true;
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
                buffer = record.code; privateSpelling = record.privateSpelling || privateMode(); contextTokens = record.context; t9.restore(record.prefix, buffer);
                phraseText = record.phraseText; phraseCode = record.phraseCode; phraseOriginal = record.phraseOriginal; phraseExplicit = record.phraseExplicit;
                lastCommit = null; composing();
            } finally { ic.endBatchEdit(); }
            requestCandidates();
        });
    }
    private void finishRaw() {
        String suffix = pendingSuffix;
        if (!flushRaw()) return;
        if (suffix != null && !suffix.isEmpty()) commitDirect(suffix);
        drainDeferred();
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
    private boolean abortCommit() {
        // The editor refused this boundary. Keep the spelling for retry, but
        // don't strand later keystrokes behind it or replay them into another field.
        pendingSuffix = null; deferredKeys.clear();
        return false;
    }
    private boolean flushRaw() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null && !buffer.isEmpty()) return abortCommit();
        if (ic != null) {
            ic.beginBatchEdit();
            try {
                if (!buffer.isEmpty() && !commitDirect(buffer)) return abortCommit();
                ic.finishComposingText();
            } finally { ic.endBatchEdit(); }
        }
        buffer = ""; invalidate(); resetContext(); resetPhrase(); t9.clear(); render();
        return true;
    }
    private boolean commitDirect(String text) {
        InputConnection ic = getCurrentInputConnection();
        boolean committed = ic != null && ic.commitText(text, 1);
        if (committed) selection.commit(text.length());
        return committed;
    }
    @Override public boolean repeatDelete(java.util.function.BooleanSupplier stillHeld) {
        // Timer ticks are expendable. Physical taps still go through key() in order.
        if (!active || editorRead != null || pendingSuffix != null || !deferredKeys.isEmpty()) return false;
        backspace(stillHeld);
        return true;
    }
    private void backspace(java.util.function.BooleanSupplier stillHeld) {
        if (!latinTail.isEmpty() && composeLatin(latinTail.substring(0, latinTail.length() - 1))) return;
        if (pendingSuffix != null && !deferredKeys.isEmpty()) { deferredKeys.removeLast(); return; }
        pendingSuffix = null;
        if (!buffer.isEmpty()) {
            buffer = buffer.substring(0, buffer.length() - 1); t9.adjust(buffer); composing(); requestCandidates(); return;
        }
        revokeLearning(lastCommit); resetContext(); invalidate(); render();
        readEditor(256, (ic, selected, before) -> {
            if (!stillHeld.getAsBoolean()) return;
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
        if (editorRead != null && (oldStart != newStart || oldEnd != newEnd)) {
            cancelClipboardJob(); editorRead = null; focusSerial++; deferredKeys.clear();
        }
        if (!latinTail.isEmpty()) {
            latinTail = ""; invalidate();
            InputConnection ic = getCurrentInputConnection();
            if (candidatesEnd >= 0 && ic != null && ic.finishComposingText()) selection.finishAt(newStart, newEnd);
            else selection.external(newStart, newEnd);
            render(); return;
        }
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
        if (!latinTail.isEmpty() && !KeyEvent.isModifierKey(keyCode)) finishLatin();
        if (active && keyboard != null && keyboard.hasOpenPanel()
                && !event.isCtrlPressed() && !event.isAltPressed() && !event.isMetaPressed()) {
            if (keyCode == KeyEvent.KEYCODE_ESCAPE) { keyboard.closePanel(); return true; }
            if (event.isPrintingKey() || keyCode == KeyEvent.KEYCODE_SPACE || keyCode == KeyEvent.KEYCODE_DEL
                    || keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)
                keyboard.closePanel();
        }
        if (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            long id = ((long) event.getDeviceId() << 32) | keyCode;
            if (event.getRepeatCount() > 0 && composingReturns.contains(id)) return true;
            composingReturns.remove(id);
            if (active && !event.isCtrlPressed() && !event.isAltPressed() && !event.isMetaPressed()
                    && (!buffer.isEmpty() || editorRead != null || pendingSuffix != null)) {
                composingReturns.add(id); key("ENTER"); return true;
            }
        }
        if (!active || event.isCtrlPressed() || event.isAltPressed() || event.isMetaPressed()) return super.onKeyDown(keyCode, event);
        if (keyCode == KeyEvent.KEYCODE_DEL) {
            // An English hardware keyboard sends printable keys straight to the editor. Let the
            // same editor handle its delete in order, unless an IME operation is already pending.
            if (mode.equals("en") && buffer.isEmpty() && editorRead == null) return super.onKeyDown(keyCode, event);
            key("HARD_DELETE"); return true;
        }
        if (keyCode == KeyEvent.KEYCODE_SPACE) { key("SPACE"); return true; }
        if (keyCode == KeyEvent.KEYCODE_ESCAPE && !buffer.isEmpty()) { cancelComposition(); return true; }
        int unicode = event.getUnicodeChar();
        if (editorRead != null && unicode >= 0x21 && unicode <= 0x7e) { key(Character.toString((char) unicode)); return true; }
        if (mode.equals("zh") && ((unicode >= 'a' && unicode <= 'z') || (unicode >= 'A' && unicode <= 'Z'))) { key(Character.toString((char) unicode)); return true; }
        if (mode.equals("zh") && prefs.t9() && unicode >= '2' && unicode <= '9') { key(Character.toString((char) unicode)); return true; }
        if (mode.equals("zh") && !buffer.isEmpty() && unicode >= 0x21 && unicode <= 0x7e) {
            key(Character.toString((char) unicode)); return true;
        }
        return super.onKeyDown(keyCode, event);
    }
    @Override public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            long id = ((long) event.getDeviceId() << 32) | keyCode;
            // Soft and injected keyboards may give UP a fresh timestamp. A new DOWN
            // resets the latch, including when the next Enter belongs to the editor.
            if (composingReturns.remove(id)) return true;
        }
        return super.onKeyUp(keyCode, event);
    }
    private void open(Class<?> target) {
        cancelComposition(); requestHideSelf(0); startActivity(new Intent(this, target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
    private void render() {
        if (keyboard == null) return;
        updateSecureWindow();
        String status = failed ? "词库暂不可用，请重启输入法"
                : !ready ? "正在准备离线词库…"
                : privateMode() ? "隐身输入" : "";
        if (!buffer.isEmpty()) status = buffer;
        if (!t9.prefix().isEmpty() && !buffer.isEmpty()) status = t9.prefix() + buffer.substring(Math.min(buffer.length(), t9.consumed()));
        if (buffer.isEmpty() && !candidates.isEmpty() && (candidates.get(0).prediction || contextTokens.length > 0)) status = "联想";
        keyboard.preparePrivacy(protectedComposition(), sensitive);
        keyboard.renderLayout(mode, prefs.t9(), shift, enterLabel, forceAscii || previousMode.equals("en"), capsLock, numericField, fieldType);
        keyboard.state(status, protectedComposition(), candidates, candidatesRevision, candidatesRevision < 0 && (!buffer.isEmpty() || !candidates.isEmpty()),
                !buffer.isEmpty(), lastCommit != null && buffer.isEmpty(), t9.options(buffer, candidatesRevision >= 0 ? candidates : Collections.emptyList()), t9.prefix(), buffer);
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
