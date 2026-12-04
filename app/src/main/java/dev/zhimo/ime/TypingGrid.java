package dev.zhimo.ime;

import android.content.Context;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.Button;
import android.widget.LinearLayout;
import java.util.ArrayList;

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
        Key(Button button, String alt, boolean space) { this.button = button; this.alt = alt; this.space = space; }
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
    void bind(Button button, String alternate, boolean space) {
        keys.add(new Key(button, alternate, space));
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
    void clearKeys() { cancelPress(); keys.clear(); removeAllViews(); }
    boolean physicalClick() { return physicalClick; }
    private Key at(float x, float y) {
        int px = (int)Math.floor(x), py = (int)Math.floor(y);
        for (int i = 0; i < keys.size(); i++) {
            Key key = keys.get(i);
            if (key.bounds.contains(px, py)) return key;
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
        cancelPress();
        if (key == null || cursorOnly || !key.button.isShown()) return;
        if (held && key.alt.isEmpty()) {
            key.button.performLongClick();
        } else if (alternate && !key.alt.isEmpty()) {
            if (held) feedback.hold();
            feedback.literal(key.alt);
        } else {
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
    @Override protected void onDetachedFromWindow() { cancelPress(); super.onDetachedFromWindow(); }
}
