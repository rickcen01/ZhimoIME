package dev.zhimo.ime;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.WindowManager;

/** External test surface. All visible content and clipboard data are synthetic. */
public final class CaptureFixtureActivity extends Activity {
    private static final String MARKER = "zhimo-screen-fixture";
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (getIntent().getBooleanExtra("secure", false)) getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        setContentView(new View(this) {
            final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas) {
                float w=getWidth(), h=getHeight();
                canvas.drawColor(Color.WHITE);
                paint.setColor(SystemClock.elapsedRealtime()/340 % 2 == 0 ? 0xffe22335 : 0xff194cc7);
                canvas.drawRect(.23f*w,.28f*h,.77f*w,.42f*h,paint);
                paint.setColor(Color.BLACK); paint.setTextAlign(Paint.Align.CENTER);
                paint.setTypeface(Typeface.DEFAULT); paint.setTextSize(w*.09f);
                canvas.drawText("中文识别", w/2,h*.53f,paint);
                paint.setTextSize(w*.075f); canvas.drawText("OFFLINE 2026",w/2,h*.64f,paint);
                postInvalidateDelayed(90);
            }
        });
    }
    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (!focus) return;
        ClipboardManager clipboard=getSystemService(ClipboardManager.class);
        if (getIntent().getBooleanExtra("seed",false)) {
            getIntent().removeExtra("seed");
            clipboard.setPrimaryClip(ClipData.newPlainText("fixture",MARKER));
            getPreferences(0).edit().putLong("stamp",clipboard.getPrimaryClipDescription().getTimestamp()).commit();
        } else if (getIntent().getBooleanExtra("verify",false)) {
            ClipData clip=clipboard.getPrimaryClip();
            boolean intact=clip!=null && clip.getItemCount()==1 && MARKER.contentEquals(clip.getItemAt(0).getText())
                    && clip.getDescription().getTimestamp()==getPreferences(0).getLong("stamp",-1);
            android.widget.TextView result=new android.widget.TextView(this);
            result.setText(intact?"PASS clipboard unchanged":"FAIL clipboard changed"); setContentView(result);
        }
    }
}
