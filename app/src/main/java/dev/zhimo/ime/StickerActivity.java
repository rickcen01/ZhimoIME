package dev.zhimo.ime;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.widget.*;
import java.util.*;

public final class StickerActivity extends Activity {
    private static final int IMAGES=1, IMPORT=2, EXPORT=3;
    private StickerGrid grid; private TextView status; private LinearLayout controls; private boolean busy;
    private StickerLibrary library;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state); library=StickerLibrary.get(this);
        LinearLayout body=Ui.column(this); body.setBackgroundColor(Ui.color(this,Ui.BG));
        int pad=Ui.dp(this,14); body.setPadding(pad,pad,pad,pad); setContentView(body);
        body.setOnApplyWindowInsetsListener((v,insets)->{
            if(android.os.Build.VERSION.SDK_INT>=30) {
                android.graphics.Insets safe=insets.getInsets(android.view.WindowInsets.Type.systemBars());
                v.setPadding(pad+safe.left,pad+safe.top,pad+safe.right,pad+safe.bottom);
            } else v.setPadding(pad+insets.getSystemWindowInsetLeft(),pad+insets.getSystemWindowInsetTop(),
                    pad+insets.getSystemWindowInsetRight(),pad+insets.getSystemWindowInsetBottom());
            return insets;
        });body.requestApplyInsets();
        body.addView(Ui.text(this,"我的表情包",25,Ui.INK,true)); Ui.gap(body,8);
        controls=new LinearLayout(this); body.addView(controls);
        action("添加图片",IMAGES); action("导入 ZIP",IMPORT); action("导出 ZIP",EXPORT);
        status=Ui.text(this,"",14,Ui.MUTED,false); body.addView(status); Ui.gap(body,8);
        grid=new StickerGrid(this,this::menu,this::menu); body.addView(grid,new LinearLayout.LayoutParams(-1,0,1));
        reload("");
        String action=getIntent().getAction();
        if (state==null && (Intent.ACTION_SEND.equals(action)||Intent.ACTION_SEND_MULTIPLE.equals(action))) {
            try {
                List<Uri> images=uris(getIntent(),true);
                if (!images.isEmpty()) new AlertDialog.Builder(this).setTitle("保存到我的表情包")
                    .setMessage("将分享的 "+images.size()+" 张图片保存在这台设备。").setNegativeButton("取消",(d,w)->finish())
                    .setPositiveButton("保存", (d,w)->importImages(images,false)).setOnCancelListener(d->finish()).show();
            } catch(RuntimeException e) { status.setText("未收到可读取的图片"); }
        }
    }
    private void action(String title,int request) {
        Button b=Ui.button(this,title,request==IMAGES); controls.addView(b,new LinearLayout.LayoutParams(0,-2,1));
        b.setOnClickListener(v->{
            Intent i=new Intent(request==EXPORT?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE); i.setType(request==IMAGES?"image/*":"application/zip");
            if(request==IMAGES) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
            if(request==EXPORT) i.putExtra(Intent.EXTRA_TITLE,"知墨表情包.zip");
            try { startActivityForResult(i,request); } catch(ActivityNotFoundException e) { status.setText("系统文件选择器不可用"); }
        });
    }
    private static List<Uri> uris(Intent data,boolean sharing) {
        Set<Uri> set=new LinkedHashSet<>();
        if(!sharing && data.getData()!=null) set.add(data.getData());
        if(data.getClipData()!=null) for(int i=0;i<data.getClipData().getItemCount();i++) {
            Uri u=data.getClipData().getItemAt(i).getUri(); if(u!=null) set.add(u);
        }
        if(sharing && Intent.ACTION_SEND.equals(data.getAction())) {
            Uri u=data.getParcelableExtra(Intent.EXTRA_STREAM); if(u!=null) set.add(u);
        } else if(sharing) {
            ArrayList<Uri> items=data.getParcelableArrayListExtra(Intent.EXTRA_STREAM); if(items!=null) for(Uri u:items) if(u!=null)set.add(u);
        }
        return new ArrayList<>(set);
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data); if(result!=RESULT_OK || data==null) return;
        if(request==EXPORT && data.getData()!=null) {
            Uri dest=data.getData(); work(()->{library.exportTo(dest); return "已导出表情包 ZIP";});
        } else if(request==IMAGES || request==IMPORT) importImages(uris(data,false),request==IMPORT);
    }
    private void importImages(List<Uri> uris,boolean archive) {
        work(()->{
            int added=0, failed=0;
            for(Uri uri:uris) try { added+=library.importFrom(uri,archive); } catch(Exception e) { failed++; }
            return "已添加 "+added+" 张"+(failed==0?"，重复图片已跳过":"，"+failed+" 个文件读取失败");
        });
    }
    private void menu(StickerLibrary.Item i) {
        if(busy) return;
        new AlertDialog.Builder(this).setTitle(i.name).setItems(new String[]{"分享图片","从表情包删除"},(d,w)->{
            if(w==0) { MediaSend.share(this,i.uri(),i.mime); return; }
            new AlertDialog.Builder(this).setMessage("从本机表情包删除这张图片？").setNegativeButton("取消",null)
                .setPositiveButton("删除",(dialog,which)->work(()->{ library.remove(i.id); return "已删除"; })).show();
        }).show();
    }
    private void work(java.util.concurrent.Callable<String> job) {
        if(busy) return; busy=true; status.setText("正在处理…");
        for(int i=0;i<controls.getChildCount();i++) controls.getChildAt(i).setEnabled(false);
        new Thread(()->{
            String message;
            try { message=job.call(); } catch(Exception e) { message="操作未完成，请检查文件和可用空间"; }
            String result=message; runOnUiThread(()->{
                if(isDestroyed()||isFinishing())return; busy=false;
                for(int i=0;i<controls.getChildCount();i++) controls.getChildAt(i).setEnabled(true);
                reload(result);
            });
        },"sticker-files").start();
    }
    private void reload(String msg) {
        grid.reload(n->{if(!busy)status.setText((msg.isEmpty()?"":msg+" · ")+(n<0?"无法打开表情包":n==0?"可从相册添加，或从其他应用分享图片到知墨":"本机 "+n+" 张 · 在键盘「表情包」点选发送"));});
    }
}
