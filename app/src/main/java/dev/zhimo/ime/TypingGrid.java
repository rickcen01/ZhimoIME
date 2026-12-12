package dev.zhimo.ime;

import android.content.Context;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.Button;
import android.widget.LinearLayout;
import java.util.ArrayList;
import dev.zhimo.ime.core.TouchModel;

/** Touch handling for printable keys and space. Buttons retain native click and accessibility actions. */
final class TypingGrid extends LinearLayout {
    interface Feedback {
        void preview(Button key, String label);
        void literal(String text);
        void cursor(boolean right);
        boolean composing();
        void press(Button key, boolean space);
        void hold();
        void stopRepeat();
    }
    private static final class Key {
        final Button button;
        final String alt;
        final boolean space;
        final Rect bounds = new Rect();
        final int id, edge;
        Key(Button button, String alt, boolean space, int id) {
            this.button = button; this.alt = alt; this.space = space; this.id = id;
            edge = id == TouchModel.id('a') ? 1 : id == TouchModel.id('l') ? -1 : 0;
        }
        float dx(float x) {
            float fraction = (x - bounds.exactCenterX()) / bounds.width();
            return edge == 0 ? fraction : fraction * 1.5f - edge * .25f;
        }
        float dy(float y) { return (y - bounds.exactCenterY()) / bounds.height(); }
    }
    private final ArrayList<Key> keys = new ArrayList<>();
    private final Prefs prefs;
    private final Feedback feedback;
    private final int slop, step;
    private int pointer = -1, cursorSteps;
    private float downX, downY;
    private Key origin, current;
    private boolean swiped, changedKey, draggingSpace, physicalClick, holdArmed;
    private final Runnable longPress = () -> complete(true);

    TypingGrid(Context context, Prefs prefs, Feedback feedback) {
        super(context); setOrientation(VERTICAL);
        this.prefs = prefs; this.feedback = feedback;
        slop = ViewConfiguration.get(context).getScaledTouchSlop(); step = Ui.dp(context, 16);
    }
    private TouchModel model;
    private TouchModel.Layout layout = TouchModel.DEFAULT;
    private String scope;
    private int revision, unsaved;
    private boolean adjustSize, refreshLayout;
    private Key pendingTap;
    private float pendingX, pendingY;
    private long pendingTime;
    private boolean erased;

    boolean configure(String profile, boolean landscape, boolean nine, boolean enabled) {
        boolean learn = enabled && prefs.adaptiveTouch();
        String next = learn ? profile + "." + prefs.hand() + (landscape ? ".land" : ".port") + (nine ? ".9" : ".26") : null;
        boolean resize = learn && prefs.adaptiveSize();
        int generation = prefs.touchRevision();
        if (!refreshLayout && java.util.Objects.equals(scope, next) && revision == generation && adjustSize == resize) return false;
        closeSession();
        scope = next; adjustSize = resize; revision = generation; refreshLayout = false;
        model = scope == null ? null : TouchModel.decode(prefs.touch.getString(scope, null));
        layout = resize ? model.layout(nine) : TouchModel.DEFAULT;
        return true;
    }
    void closeSession() {
        boundary();
        persist();
        refreshLayout = model != null && adjustSize && model.samples() >= 64;
    }
    private void persist() {
        if (unsaved > 0 && model != null && revision == prefs.touchRevision())
            prefs.touch.edit().putString(scope, model.encode()).apply();
        unsaved = 0;
    }
    int heightDp() { return layout.heightDp; }
    int bottomDp() { return layout.bottomDp; }
    float widthDelta(String action) { return layout.extraWidth(identifier(action)); }
    private int identifier(String action) {
        return action.length() == 1 ? TouchModel.id(action.charAt(0)) : -1;
    }
    // Account for the small visible changes already applied this session. The
    // learnt centre is relative to the original layout, never a cumulative delta.
    private float shiftY(Key key) {
        float pitch = key.bounds.height() / getResources().getDisplayMetrics().density;
        return -(layout.bottomDp + (getHeight() - key.bounds.exactCenterY()) / key.bounds.height()
                * layout.heightDp) / Math.max(1, pitch);
    }
    private void observe(Key key, float x, float y, boolean corrected) {
        if (model == null || key.id < 0 || key.bounds.isEmpty()) return;
        float dx = key.dx(x) + layout.shift(key.id), dy = key.dy(y) + shiftY(key);
        if (model.observe(key.id, dx, dy, corrected) && ++unsaved >= 24) persist();
    }
    private void tap(Key key) {
        if (model == null || key.id < 0) { boundary(); return; }
        long now = SystemClock.uptimeMillis();
        if (pendingTap != null && erased && key != pendingTap && now - pendingTime <= 1300)
            observe(key, pendingX, pendingY, true);
        boundary();
        pendingTap = key; pendingX = downX; pendingY = downY; pendingTime = now;
    }
    void boundary() {
        if (pendingTap != null && !erased) observe(pendingTap, pendingX, pendingY, false);
        pendingTap = null; erased = false;
        pendingTime = 0; pendingX = pendingY = 0;
    }
    void deleteTap() {
        long now = SystemClock.uptimeMillis();
        if (pendingTap == null || erased || now - pendingTime > 850) { boundary(); return; }
        erased = true; pendingTime = now;
    }
    private float distance(Key key, float x, float y) {
        float dx = key.dx(x) + layout.shift(key.id) - model.offsetX(key.id);
        float dy = key.dy(y) + shiftY(key) - model.offsetY(key.id);
        return dx * dx + dy * dy;
    }
    private Key calibrated(Key hit, float x, float y) {
        if (model == null || hit.id < 0 || model.samples() < 3) return hit;
        float dx = Math.abs(hit.dx(x)), dy = Math.abs(hit.dy(y));
        if (Math.max(dx, dy) < .34f || dx > .51f) return hit;
        float base = distance(hit, x, y);
        Key best = hit;
        float bestScore = base - .015f;
        for (int i = 0; i < keys.size(); i++) {
            Key other = keys.get(i);
            if (other == hit || other.id < 0 || other.bounds.isEmpty()
                    || Math.abs(other.dx(x)) > .665f || Math.abs(other.dy(y)) > .665f) continue;
            // Staggered rows have non-rectangular Voronoi cells. A neighbour
            // must improve on the default geometry, not just the raw distance.
            float before = other.dx(x) * other.dx(x) + other.dy(y) * other.dy(y) - dx * dx - dy * dy;
            float score = distance(other, x, y) - Math.min(0, before);
            if (score < bestScore) { best = other; bestScore = score; }
        }
        return best;
    }
    void bind(Button button, String alternate, boolean space, String letter) {
        keys.add(new Key(button, alternate, space, identifier(letter)));
        // Physical input is resolved in grid coordinates, including motion into a neighbouring key.
        button.setOnTouchListener((v, event) -> true);
        if (!alternate.isEmpty()) button.setOnLongClickListener(v -> { feedback.literal(alternate); return true; });
    }
    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        for (Key key : keys) {
            key.button.getDrawingRect(key.bounds); offsetDescendantRectToMyCoords(key.button, key.bounds);
        }
    }
    void clearKeys() { boundary(); cancelPress(); keys.clear(); removeAllViews(); }
    boolean physicalClick() { return physicalClick; }
    private Key at(float x, float y) {
        int px = (int)Math.floor(x), py = (int)Math.floor(y);
        for (int i = 0; i < keys.size(); i++) {
            Key key = keys.get(i);
            if (key.bounds.contains(px, py)) return calibrated(key, x, y);
        }
        return null;
    }
    private void disarmHold() {
        if (holdArmed) { removeCallbacks(longPress); holdArmed = false; }
    }
    void cancelPress() {
        disarmHold();
        if (current != null) current.button.setPressed(false);
        feedback.preview(null, "");
        pointer = -1; origin = current = null; swiped = changedKey = draggingSpace = false; cursorSteps = 0;
    }
    private void select(Key key) {
        if (current != null) current.button.setPressed(false);
        current = key;
        if (key == null) { feedback.preview(null, ""); return; }
        key.button.setPressed(true);
        feedback.preview(key.space ? null : key.button, key.button.getText().toString());
    }
    private void complete(boolean held) {
        Key key = current; boolean alternate = held || swiped, cursorOnly = draggingSpace;
        boolean train = key != null && key == origin && !alternate && !changedKey && !cursorOnly;
        if (!train) boundary();
        cancelPress();
        if (key == null || cursorOnly || !key.button.isShown()) return;
        if (held && key.alt.isEmpty()) {
            key.button.performLongClick();
        } else if (alternate && !key.alt.isEmpty()) {
            if (held) feedback.hold();
            feedback.literal(key.alt);
        } else {
            if (train) tap(key);
            physicalClick = true;
            try { key.button.performClick(); } finally { physicalClick = false; }
        }
    }
    private void move(float x, float y) {
        if (origin == null) return;
        float dx = x - downX, dy = y - downY;
        boolean moved = dx * dx + dy * dy > slop * slop;
        if (moved) disarmHold();
        if (origin.space) {
            if (!draggingSpace && Math.abs(dy) > origin.bounds.height() && Math.abs(dy) > Math.abs(dx)) { cancelPress(); return; }
            if (feedback.composing()) return;
            if (Math.abs(dx) >= step * 1.4f) draggingSpace = true;
            if (draggingSpace) {
                int limit = getWidth() / step + 1;
                int target = Math.max(-limit, Math.min(limit, (int)(dx / step)));
                while (cursorSteps != target) { boolean right = target > cursorSteps; feedback.cursor(right); cursorSteps += right ? 1 : -1; }
            }
            return;
        }
        // A vertical flick is armed only on the original key. A diagonal correction stays a letter.
        if (!changedKey && !origin.alt.isEmpty() && prefs.flick() && -dy >= Math.max(slop * 2, origin.bounds.height() * .44f)
                && -dy > Math.abs(dx) * 1.4f) {
            if (!swiped) { disarmHold(); swiped = true; feedback.preview(origin.button, origin.alt); }
            return;
        }
        if (swiped) {
            if (Math.abs(dy) > slop) return;
            swiped = false; select(origin);
        }
        if (current != null) {
            // A tap on a seam can settle on either side by a few pixels. Once the
            // finger actually travels, let it correct into the visible neighbouring key.
            if (current == origin && !changedKey && !moved) return;
            Rect b = current.bounds;
            int horizontal = Math.min(slop, b.width() / 8);
            int vertical = Math.min(slop, b.height() / 8);
            if (x >= b.left - horizontal && x < b.right + horizontal && y >= b.top - vertical && y < b.bottom + vertical) return;
        }
        Key next = at(x, y); if (next != null && next.space) next = null;
        if (next != current) { changedKey = true; select(next); }
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked(), index = event.getActionIndex();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            float x = event.getX(index), y = event.getY(index);
            Key key = at(x, y);
            // Starting the younger finger's feedback must not wait for the previous
            // commit, which can synchronously replace views or call the editor.
            if (key != null) feedback.press(key.button, key.space);
            if (action == MotionEvent.ACTION_POINTER_DOWN) {
                feedback.stopRepeat();
                if (pointer >= 0) {
                    int older = event.findPointerIndex(pointer);
                    if (older >= 0) move(event.getX(older), event.getY(older));
                    complete(false);
                    // A previous action may have rebuilt the grid.
                    key = at(x, y);
                }
            } else if (pointer >= 0) cancelPress();
            if (key != null) {
                pointer = event.getPointerId(index); origin = key; downX = x; downY = y;
                select(key);
                if (!key.alt.isEmpty() || key.button.isLongClickable()) {
                    holdArmed = true;
                    long delay = event.getEventTime() + prefs.holdMillis() - SystemClock.uptimeMillis();
                    postDelayed(longPress, Math.max(0, delay));
                }
            }
        } else if (action == MotionEvent.ACTION_MOVE && pointer >= 0) {
            int pos = event.findPointerIndex(pointer); if (pos >= 0) move(event.getX(pos), event.getY(pos));
        } else if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) && event.getPointerId(index) == pointer) {
            if ((event.getFlags() & MotionEvent.FLAG_CANCELED) != 0) cancelPress();
            else { move(event.getX(index), event.getY(index)); complete(false); }
        } else if (action == MotionEvent.ACTION_CANCEL) cancelPress();
        return super.dispatchTouchEvent(event);
    }
    @Override protected void onDetachedFromWindow() { closeSession(); cancelPress(); super.onDetachedFromWindow(); }
}
