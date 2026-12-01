package dev.zhimo.ime;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.*;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** User confirms a region before any part of the capture can enter the sticker library or the OCR screen. */
public final class CaptureReviewActivity extends Activity {
    private CaptureFrames content;
    private CaptureCropView crop;
    private Button save;
    private TextView message;
    private int frameIndex;
    private boolean playing = true;
    private volatile boolean closed;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable expire = this::finish;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!playing || content==null || content.frames.size()<2) return;
            frameIndex=(frameIndex+1)%content.frames.size();
            crop.frame(content.frames.get(frameIndex));
            main.postDelayed(this,content.frameDelayMs);
        }
    };

    static Intent intent(Context context,String token) {
        return new Intent(context,CaptureReviewActivity.class).putExtra("capture_id",token);
    }

    private boolean allowed() {
        return CaptureActivity.permitted(this);
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        String id=getIntent().getStringExtra("capture_id");
        if(!allowed()) { CaptureFrames.discard(id); finish(); return; }
        content=CaptureFrames.take(id);
        if(content==null) { notice("画面已过期，请重新采集"); finish(); return; }
        CaptureService.dismissReviewNotification(this);
        boolean animation=content.mode.equals("animation"), recognition=content.mode.equals("text");
        LinearLayout body=Ui.column(this);
        body.setBackgroundColor(Ui.color(this,Ui.BG));
        int margin=Ui.dp(this,12);
        body.setPadding(margin,margin,margin,margin);
        body.setOnApplyWindowInsetsListener((v,insets)->{
            if(Build.VERSION.SDK_INT>=30) {
                android.graphics.Insets safe=insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(margin+safe.left,margin+safe.top,margin+safe.right,margin+safe.bottom);
            } else v.setPadding(margin+insets.getSystemWindowInsetLeft(),margin+insets.getSystemWindowInsetTop(),
                    margin+insets.getSystemWindowInsetRight(),margin+insets.getSystemWindowInsetBottom());
            return insets;
        });
        setContentView(body); body.requestApplyInsets();
        body.addView(Ui.text(this,animation ? "裁剪录制的动图" : recognition ? "框选要识别的文字" : "裁剪表情",22,Ui.INK,true));
        message=Ui.text(this,"拖动框选范围，可拖动四角调整。",14,Ui.MUTED,false);
        body.addView(message); Ui.gap(body,4);
        crop=new CaptureCropView(this,selected->save.setEnabled(selected));
        crop.frame(content.frames.get(0));
        body.addView(crop,new LinearLayout.LayoutParams(-1,0,1));
        Ui.gap(body,6);
        LinearLayout buttons=new LinearLayout(this); body.addView(buttons);
        Button all=Ui.button(this,"全图",false);
        buttons.addView(all,new LinearLayout.LayoutParams(-2,-2));
        all.setOnClickListener(v->crop.selectAll());
        if(animation) {
            Button pause=Ui.button(this,"暂停",false);
            buttons.addView(pause);
            pause.setOnClickListener(v->{
                playing=!playing;
                pause.setText(playing ? "暂停" : "播放");
                restartPreview();
            });
        }
        Button cancel=Ui.button(this,"取消",false);
        buttons.addView(cancel); cancel.setOnClickListener(v->finish());
        save=Ui.button(this,recognition ? "识别文字" : animation ? "保存 GIF" : "保存表情",true);
        buttons.addView(save,new LinearLayout.LayoutParams(0,-2,1));
        save.setEnabled(false); save.setFilterTouchesWhenObscured(true);
        save.setOnClickListener(v->{
            if(content==null || !crop.hasSelection()) return;
            for(int i=0;i<buttons.getChildCount();i++) buttons.getChildAt(i).setEnabled(false);
            Rect region=crop.selection();
            CaptureFrames owned=content;
            main.removeCallbacks(tick);
            crop.frame(null); crop.setEnabled(false); content=null;
            message.setText(recognition ? "正在提取所选区域…" : "正在保存所选区域…");
            new Thread(()->process(owned,region,recognition),"zhimo-crop").start();
        });
    }

    private void restartPreview() {
        main.removeCallbacks(tick);
        if(playing && content!=null && content.frames.size()>1) main.postDelayed(tick,content.frameDelayMs);
    }

    private void checkActive() throws IOException {
        if(closed || !allowed()) throw new IOException("采集已取消");
    }

    private Bitmap copyRegion(Bitmap frame,Rect region) {
        // Bitmap.createBitmap may alias its input for a full-frame crop. OCR takes ownership independently.
        Bitmap bitmap=Bitmap.createBitmap(region.width(),region.height(),Bitmap.Config.ARGB_8888);
        new Canvas(bitmap).drawBitmap(frame,region,new Rect(0,0,region.width(),region.height()),null);
        return bitmap;
    }

    private void process(CaptureFrames owned,Rect region,boolean recognition) {
        try {
            checkActive();
            if(recognition) {
                Bitmap result=copyRegion(owned.frames.get(0),region);
                main.post(()->{
                    if(closed || isFinishing() || !allowed()) { result.recycle(); finish(); return; }
                    OcrReview.show(this,result);
                });
            } else {
                boolean animation=owned.frames.size()>1;
                String name=new SimpleDateFormat("yyyyMMdd-HHmmss",Locale.ROOT).format(new Date());
                int count;
                File empty=File.createTempFile("zhimo-crop-", ".tmp",getCacheDir());
                try(RandomAccessFile output=new RandomAccessFile(empty,"rw")) {
                    // Unlink while still empty. Encoding/reading uses the open descriptor even after process death cleanup.
                    if(!empty.delete()) throw new IOException("无法准备私有缓存");
                    try(FileOutputStream raw=new FileOutputStream(output.getFD());
                        BufferedOutputStream encoded=new BufferedOutputStream(raw)) {
                        if(animation) {
                            StickerGif.write(encoded,region.width(),region.height(),owned.frames.size(),owned.frameDelayMs,
                                    (index,pixels)->{
                                        checkActive();
                                        owned.frames.get(index).getPixels(pixels,0,region.width(),region.left,region.top,region.width(),region.height());
                                    });
                        } else {
                            Bitmap part=copyRegion(owned.frames.get(0),region);
                            try { if(!part.compress(Bitmap.CompressFormat.PNG,100,encoded)) throw new IOException("图片编码失败"); }
                            finally { part.recycle(); }
                        }
                        encoded.flush();
                        output.seek(0); checkActive();
                        try(FileInputStream input=new FileInputStream(output.getFD())) {
                            count=StickerLibrary.get(this).importCaptured(input,"采集-"+name+(animation?".gif":".png"));
                        }
                    }
                } finally { if(empty.exists()) empty.delete(); }
                String info=count==0 ? "这张表情已在本机库中" : "已保存到我的表情包";
                main.post(()->{ if(!closed) { notice(info); finish(); } });
            }
        } catch(Exception | OutOfMemoryError failure) {
            main.post(()->{ if(!closed) { notice("处理未完成，请重新采集较小的区域"); finish(); } });
        } finally { owned.recycle(); }
    }

    private void notice(String text) { Toast.makeText(this,text,Toast.LENGTH_SHORT).show(); }

    @Override protected void onResume() {
        super.onResume();
        if(!allowed()) { finish(); return; }
        main.removeCallbacks(expire); restartPreview();
    }
    @Override protected void onStop() {
        super.onStop();
        main.removeCallbacks(tick);
        if(!allowed()) finish();
        else main.postDelayed(expire,180_000);
    }
    @Override protected void onDestroy() {
        closed=true; main.removeCallbacksAndMessages(null);
        if(crop!=null) crop.frame(null);
        if(content!=null) { content.recycle(); content=null; }
        super.onDestroy();
    }
}
