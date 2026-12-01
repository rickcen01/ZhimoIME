package dev.zhimo.ime;

import android.content.Context;
import android.graphics.*;
import android.view.MotionEvent;
import android.view.View;
import java.util.function.Consumer;

/** Selection coordinates always refer to source pixels; display insets and letterboxing do not change the crop. */
final class CaptureCropView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF image = new RectF(), region = new RectF(), start = new RectF();
    private final Consumer<Boolean> changed;
    private Bitmap frame;
    private float downX, downY, holdX, holdY;
    private int gesture;
    private static final int DRAW = 1, MOVE = 2, RESIZE = 3;

    CaptureCropView(Context context, Consumer<Boolean> changed) {
        super(context);
        this.changed = changed;
        setBackgroundColor(0xff151718);
        setContentDescription("预览，拖动框选要收录的区域");
    }

    void frame(Bitmap bitmap) {
        frame = bitmap;
        invalidate();
    }

    boolean hasSelection() { return region.width() >= 2 && region.height() >= 2; }

    void selectAll() {
        if (frame == null) return;
        region.set(0, 0, frame.getWidth(), frame.getHeight());
        notifyRegion();
    }

    Rect selection() {
        return new Rect((int)Math.floor(region.left), (int)Math.floor(region.top),
                Math.min(frame.getWidth(), (int)Math.ceil(region.right)),
                Math.min(frame.getHeight(), (int)Math.ceil(region.bottom)));
    }

    private void notifyRegion() {
        changed.accept(hasSelection());
        invalidate();
    }

    private float scale() { return image.width() / frame.getWidth(); }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (frame == null) return;
        float scale = Math.min((float)getWidth() / frame.getWidth(), (float)getHeight() / frame.getHeight());
        float w = frame.getWidth() * scale, h = frame.getHeight() * scale;
        image.set((getWidth()-w)/2, (getHeight()-h)/2, (getWidth()+w)/2, (getHeight()+h)/2);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xffffffff);
        canvas.drawBitmap(frame, null, image, paint);
        if (!hasSelection()) return;
        float l=image.left + region.left*scale, r=image.left + region.right*scale;
        float t=image.top + region.top*scale, b=image.top + region.bottom*scale;
        paint.setColor(0xa6000000);
        canvas.drawRect(image.left,image.top,image.right,t,paint);
        canvas.drawRect(image.left,b,image.right,image.bottom,paint);
        canvas.drawRect(image.left,t,l,b,paint);
        canvas.drawRect(r,t,image.right,b,paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Ui.dp(getContext(),2));
        paint.setColor(0xffffffff);
        canvas.drawRect(l,t,r,b,paint);
        paint.setStyle(Paint.Style.FILL);
        int radius=Ui.dp(getContext(),4);
        canvas.drawCircle(l,t,radius,paint); canvas.drawCircle(r,t,radius,paint);
        canvas.drawCircle(l,b,radius,paint); canvas.drawCircle(r,b,radius,paint);
    }

    private static float clamp(float v, float low, float high) { return Math.max(low, Math.min(high, v)); }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (frame == null || image.isEmpty() || !isEnabled()) return false;
        float x=clamp((event.getX()-image.left)/scale(), 0, frame.getWidth());
        float y=clamp((event.getY()-image.top)/scale(), 0, frame.getHeight());
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (!image.contains(event.getX(),event.getY())) return false;
                downX=x; downY=y; start.set(region);
                float near=Ui.dp(getContext(),24)/scale();
                boolean left=Math.abs(x-region.left) < Math.abs(x-region.right);
                boolean top=Math.abs(y-region.top) < Math.abs(y-region.bottom);
                if (hasSelection() && Math.abs(x-(left ? region.left : region.right)) <= near
                        && Math.abs(y-(top ? region.top : region.bottom)) <= near) {
                    gesture=RESIZE;
                    holdX=left ? region.right : region.left;
                    holdY=top ? region.bottom : region.top;
                } else if (hasSelection() && region.contains(x,y)) {
                    gesture=MOVE;
                } else {
                    gesture=DRAW; holdX=x; holdY=y; region.set(x,y,x,y); notifyRegion();
                }
                return true;
            case MotionEvent.ACTION_MOVE:
            case MotionEvent.ACTION_UP:
                if (gesture==0) return false;
                if (gesture==MOVE) {
                    region.set(start);
                    region.offset(clamp(x-downX,-start.left,frame.getWidth()-start.right),
                            clamp(y-downY,-start.top,frame.getHeight()-start.bottom));
                } else region.set(Math.min(x,holdX),Math.min(y,holdY),Math.max(x,holdX),Math.max(y,holdY));
                if (event.getActionMasked()==MotionEvent.ACTION_UP) {
                    gesture=0; performClick();
                }
                notifyRegion();
                return true;
            case MotionEvent.ACTION_CANCEL:
                region.set(start); gesture=0; notifyRegion(); return true;
            default: return true;
        }
    }

    @Override public boolean performClick() { return super.performClick(); }
}
