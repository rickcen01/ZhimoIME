package dev.zhimo.ime;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.provider.DocumentsContract;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Compares a temporarily granted tree. Only an explicit second picker can enroll a folder. */
public final class StickerPathActivity extends Activity {
    private static final int COMPARE_TREE=1, WATCH_FOLDER=2;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private Future<?> pending;
    private CancellationSignal signal;
    private Uri tree, suggested;
    private StickerPathProbe.Snapshot before;
    private List<StickerPathProbe.Match> matches=Collections.emptyList();
    private int visible;
    private Button choose, compare;
    private TextView status;
    private LinearLayout results;
    private boolean selecting, checkOnReturn;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout body=Ui.page(this);
        body.addView(Ui.text(this,"查找动图目录",25,Ui.INK,true)); Ui.gap(body,8);
        body.addView(Ui.text(this,"选一个本机共享目录。知墨会比较前后两次的文件，找出新增或内容变化的动图。",15,Ui.MUTED,false));
        Ui.gap(body,12);
        choose=Ui.button(this,"选择要比较的目录",true); body.addView(choose);
        choose.setOnClickListener(v->chooseTree(null));
        Ui.gap(body,8); status=Ui.text(this,"可从内部存储的 Pictures 或更小的图片目录开始。此次选择只用于比较。",15,Ui.INK,false);
        status.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE); body.addView(status);
        Ui.gap(body,8); compare=Ui.button(this,"查看变化",false); body.addView(compare);
        compare.setOnClickListener(v->compareTree());
        results=Ui.column(this); body.addView(results); Ui.gap(body,12);
        Button back=Ui.button(this,"返回表情包",false); body.addView(back); back.setOnClickListener(v->finish());
        if(state!=null) status.setText("请重新选择目录，建立新的比较起点。");
        updateControls();
    }

    private void chooseTree(Uri folder) {
        if(!available()) { status.setText("解锁设备并退出隐身模式后可以比较目录"); return; }
        Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).putExtra(Intent.EXTRA_LOCAL_ONLY,true)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if(folder!=null) {
            pick.putExtra(DocumentsContract.EXTRA_INITIAL_URI,folder);
            pick.addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        }
        selecting=true; suggested=folder;
        try { startActivityForResult(pick,folder==null?COMPARE_TREE:WATCH_FOLDER); }
        catch(ActivityNotFoundException e) { selecting=false; suggested=null; status.setText("系统文件选择器不可用"); }
    }

    @Override protected void onActivityResult(int request,int code,Intent data) {
        super.onActivityResult(request,code,data);
        selecting=false;
        if(code!=RESULT_OK || data==null || data.getData()==null) return;
        Uri selected=data.getData();
        if(request==COMPARE_TREE) {
            tree=selected; before=null; clearMatches();
            start("正在记录目录，完成后再去聊天应用…",cancel->{
                StickerPathProbe.Snapshot snapshot=StickerPathProbe.scan(this,selected,cancel);
                return ()->{before=snapshot; status.setText("目录已就绪。现在去聊天应用点一次「添加到表情」，然后回到这里查看变化。");};
            });
        } else if(request==WATCH_FOLDER && suggested!=null) {
            if(!DocumentsContract.isTreeUri(selected) || !java.util.Objects.equals(suggested.getAuthority(),selected.getAuthority()) ||
                    !DocumentsContract.getDocumentId(suggested).equals(DocumentsContract.getTreeDocumentId(selected))) {
                status.setText("所选位置与动图所在目录不同，请重新选择结果中的目录。"); return;
            }
            if(available() && StickerFolder.select(this,data)) {
                new Prefs(this).autoStickerCapture(true); StickerAlbumJob.reconcile(this); StickerFolder.refresh(this,null);
                status.setText("已授权自动收录该目录");
            } else status.setText("未取得目录读取授权");
            suggested=null;
        }
    }

    private void compareTree() {
        if(before==null || pending!=null) return;
        Uri selected=tree; StickerPathProbe.Snapshot snapshot=before;
        clearMatches();
        start("正在检查变化并核对动画帧…",cancel->{
            List<StickerPathProbe.Match> found=StickerPathProbe.changes(this,selected,snapshot,cancel);
            return ()->{
                matches=found;
                status.setText(found.isEmpty()?"所选目录中未发现新增或内容变化的动图。应用可能只更新了自己的表情列表，也可能使用了其他目录。可以稍后再查看。":
                        "查到 "+found.size()+" 个有变化的动图。请核对路径；同一时段其他应用也可能写入文件。");
                showMore();
            };
        });
    }

    private void clearMatches() { matches=Collections.emptyList(); visible=0; results.removeAllViews(); }

    private void showMore() {
        int end=Math.min(matches.size(),visible+12);
        while(visible<end) {
            StickerPathProbe.Match item=matches.get(visible++);
            Ui.gap(results,10); LinearLayout row=Ui.card(results);
            row.addView(Ui.text(this,item.format,14,Ui.GREEN,true));
            TextView path=Ui.text(this,item.path,16,Ui.INK,false);
            path.setTextIsSelectable(true); row.addView(path); Ui.gap(row,6);
            Button add=Ui.button(this,"收录这张动图",false); row.addView(add);
            add.setOnClickListener(v->start("正在核对并收录原文件…",cancel->{
                int count=StickerLibrary.get(this).importMatch(item,()->!cancel.isCanceled() && available());
                return ()->status.setText(count>0?"已收录这张动图":"这张动图已在表情包中");
            }));
            Ui.gap(row,5); Button watch=Ui.button(this,"长期收录所在目录",false); row.addView(watch);
            watch.setOnClickListener(v->{
                if(pending!=null) return;
                new AlertDialog.Builder(this).setTitle("长期收录所在目录")
                        .setMessage("请在系统选择器确认这个目录。启用后，知墨会收录其中已有及以后新增的图片，普通复制图片也按自动收录设置处理。")
                        .setNegativeButton("取消",null).setPositiveButton("选择并启用",(d,w)->chooseTree(item.folder)).show();
            });
        }
        if(visible<matches.size()) {
            Button more=Ui.button(this,"查看更多",false); results.addView(more);
            more.setOnClickListener(v->{results.removeView(v); showMore();});
        }
    }

    private interface Operation { Runnable run(CancellationSignal cancel) throws Exception; }
    private void start(String text,Operation operation) {
        if(pending!=null) return;
        if(!available()) { clearMatches(); status.setText("解锁设备并退出隐身模式后重试"); return; }
        status.setText(text);
        CancellationSignal cancel=new CancellationSignal(); signal=cancel;
        pending=worker.submit(()->{
            Runnable finish;
            try { finish=operation.run(cancel); }
            catch(Exception e) {
                String message=e instanceof IOException && e.getMessage()!=null ? e.getMessage() : "目录或文件无法读取，请重新选择目录";
                finish=()->status.setText(message);
            }
            Runnable result=finish;
            runOnUiThread(()->{
                if(isFinishing() || isDestroyed() || signal!=cancel) return;
                pending=null; signal=null;
                if(available()) result.run(); else { clearMatches(); status.setText("解锁设备并退出隐身模式后重试"); }
                updateControls();
            });
        });
        updateControls();
    }
    private boolean available() {
        KeyguardManager lock=getSystemService(KeyguardManager.class);
        return lock!=null && !lock.isDeviceLocked() && !new Prefs(this).incognito();
    }
    private void updateControls() {
        choose.setEnabled(pending==null); compare.setEnabled(pending==null && before!=null);
    }
    @Override protected void onStop() {
        super.onStop(); checkOnReturn=before!=null && pending==null && !selecting;
    }
    @Override protected void onStart() {
        super.onStart();
        if(checkOnReturn) { checkOnReturn=false; compareTree(); }
    }
    @Override protected void onDestroy() {
        if(signal!=null) signal.cancel();
        if(pending!=null) pending.cancel(true);
        worker.shutdownNow(); super.onDestroy();
    }
}
