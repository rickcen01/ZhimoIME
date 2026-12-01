package dev.zhimo.ime;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.content.pm.PackageManager;
import android.view.DragEvent;
import android.view.DragAndDropPermissions;
import android.provider.DocumentsContract;
import android.widget.*;
import java.util.*;

public final class StickerActivity extends Activity {
    private static final int IMAGES=1, IMPORT=2, EXPORT=3, FOLDER=4, EXPORT_ONE=5;
    private StickerGrid grid; private TextView status; private LinearLayout controls; private boolean busy;
    private StickerLibrary library;
    private boolean received;
    private String exportId;
    private Button autoButton;
    private Prefs prefs;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state); library=StickerLibrary.get(this); prefs=new Prefs(this);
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
        LinearLayout heading=new LinearLayout(this); heading.setGravity(android.view.Gravity.CENTER_VERTICAL);
        body.addView(heading);
        heading.addView(Ui.text(this,"我的表情包",25,Ui.INK,true),new LinearLayout.LayoutParams(0,-2,1));
        autoButton=Ui.button(this,"",false); heading.addView(autoButton); updateAutoButton();
        autoButton.setOnClickListener(v->collectionSettings()); Ui.gap(body,8);
        controls=new LinearLayout(this); body.addView(controls);
        action("添加文件",IMAGES); action("导入 ZIP",IMPORT); action("导出 ZIP",EXPORT);
        status=Ui.text(this,"",14,Ui.MUTED,false); body.addView(status); Ui.gap(body,8);
        grid=new StickerGrid(this,this::menu,this::menu); body.addView(grid,new LinearLayout.LayoutParams(-1,0,1));
        grid.setOnDragListener((v,event)->receiveDrop(event));
        String action=getIntent().getAction();
        String message="";
        received=state!=null && state.getBoolean("received");
        if(state!=null) exportId=state.getString("exportSticker");
        if (!received && (Intent.ACTION_SEND.equals(action)||Intent.ACTION_SEND_MULTIPLE.equals(action)||Intent.ACTION_VIEW.equals(action))) {
            try {
                List<Uri> images=uris(getIntent(),true);
                if (!images.isEmpty() && canAutoReceive(getIntent(),images)) {
                    importImages(images,false,true,true,null);
                } else if (!images.isEmpty()) new AlertDialog.Builder(this).setTitle("保存到我的表情包")
                    .setMessage("将 "+images.size()+" 个原文件存入知墨，保留动图。").setNegativeButton("取消",(d,w)->finish())
                    .setPositiveButton("保存", (d,w)->importImages(images,false,true,false,null)).setOnCancelListener(d->finish()).show();
                else message="来源没有提供图片文件，请在来源选择分享文件或发送原图";
            } catch(RuntimeException e) { message="未收到可读取的文件"; }
        }
        reload(message);
    }
    private void updateAutoButton() {
        autoButton.setText(prefs.autoStickerCapture()?"自动收录 · 开":"自动收录");
    }
    private void collectionSettings() {
        LinearLayout options=Ui.column(this);
        int pad=Ui.dp(this,20); options.setPadding(pad,pad/2,pad,pad/2);
        Switch enabled=new Switch(this); enabled.setText("自动收录表情"); enabled.setChecked(prefs.autoStickerCapture());
        options.addView(enabled);
        options.addView(Ui.text(this,"普通复制图片会另存为可发送的表情；带有敏感标记的复制内容仅按私人剪贴板设置处理。把图片文件分享到知墨后直接收录。",14,Ui.MUTED,false));
        Ui.gap(options,12);
        options.addView(Ui.text(this,"相册目录",17,Ui.INK,true));
        options.addView(Ui.text(this,"只选存放表情的本机目录。系统报告相册有变化时自动收录；打开表情面板也会补收已有和新保存的图片。",14,Ui.MUTED,false));
        for(Uri tree:StickerFolder.entries(this)) {
            Button row=Ui.button(this,"移除 · "+DocumentsContract.getTreeDocumentId(tree),false); options.addView(row);
            row.setOnClickListener(v->{StickerFolder.remove(this,tree); StickerAlbumJob.reconcile(this); options.removeView(row);});
        }
        Button add=Ui.button(this,"添加相册目录",false); options.addView(add); add.setEnabled(enabled.isChecked());
        Ui.gap(options,8);
        Button locate=Ui.button(this,"查找动图目录",false); options.addView(locate);
        enabled.setOnCheckedChangeListener((v,on)->{
            prefs.autoStickerCapture(on); add.setEnabled(on); updateAutoButton();
            StickerAlbumJob.reconcile(this); if(on) refreshFolders();
        });
        ScrollView scroll=new ScrollView(this); scroll.addView(options);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("自动收录").setView(scroll).setPositiveButton("完成",null).create();
        locate.setOnClickListener(v->{dialog.dismiss(); startActivity(new Intent(this,StickerPathActivity.class));});
        add.setOnClickListener(v->{
            try { startActivityForResult(StickerFolder.picker(),FOLDER); dialog.dismiss(); }
            catch(ActivityNotFoundException e) { Toast.makeText(this,"系统文件选择器不可用",Toast.LENGTH_SHORT).show(); }
        });
        dialog.show();
    }
    private void refreshFolders() { StickerFolder.refresh(this,()->{}); }
    @Override protected void onResume() { super.onResume(); updateAutoButton(); StickerAlbumJob.reconcile(this); refreshFolders(); }

    private boolean canAutoReceive(Intent data,List<Uri> files) {
        if(!prefs.autoStickerCapture() || !allowAutomatic(data.getClipData()==null?null:data.getClipData().getDescription())
                || !(Intent.ACTION_SEND.equals(data.getAction()) || Intent.ACTION_SEND_MULTIPLE.equals(data.getAction()))
                || (data.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION)==0) return false;
        // Android checks the sender's ability to delegate URIs carried in ClipData/data.
        // An EXTRA_STREAM alone must never reuse an older grant held by the receiver.
        Set<Uri> delegated=new HashSet<>(uris(data,false));
        for(Uri uri:files) if(!delegated.contains(uri) || !readableShare(uri)) return false;
        return true;
    }
    private boolean readableShare(Uri uri) {
        if(checkUriPermission(uri,android.os.Process.myPid(),android.os.Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION)==PackageManager.PERMISSION_GRANTED) return true;
        // Android may omit a redundant URI grant for a provider that anyone can already read.
        android.content.pm.ProviderInfo provider=getPackageManager().resolveContentProvider(uri.getAuthority(),0);
        return provider!=null && provider.exported && provider.applicationInfo.uid!=android.os.Process.myUid()
                && provider.readPermission==null && (provider.pathPermissions==null || provider.pathPermissions.length==0);
    }
    private boolean allowAutomatic(ClipDescription description) {
        KeyguardManager lock=getSystemService(KeyguardManager.class);
        return !prefs.incognito() && (lock==null || !lock.isDeviceLocked()) && (description==null ||
                description.getExtras()==null || !description.getExtras().getBoolean("android.content.extra.IS_SENSITIVE",false));
    }
    private boolean receiveDrop(DragEvent event) {
        ClipDescription description=event.getClipDescription();
        switch(event.getAction()) {
            case DragEvent.ACTION_DRAG_STARTED:
                return !busy && allowAutomatic(description) && description!=null &&
                        (description.hasMimeType("image/*") || description.hasMimeType("application/octet-stream") ||
                                description.hasMimeType("text/uri-list"));
            case DragEvent.ACTION_DROP:
                if(busy || !allowAutomatic(description) || event.getClipData()==null) return false;
                DragAndDropPermissions permission=requestDragAndDropPermissions(event);
                if(permission==null) return false;
                try {
                    Intent dropped=new Intent(); dropped.setClipData(event.getClipData());
                    List<Uri> images=uris(dropped,false);
                    if(images.isEmpty()) { permission.release(); return false; }
                    importImages(images,false,false,false,permission);
                    return true;
                } catch(RuntimeException e) { permission.release(); return false; }
            default: return true;
        }
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state); state.putBoolean("received",received); state.putString("exportSticker",exportId);
    }
    private void action(String title,int request) {
        Button b=Ui.button(this,title,request==IMAGES); controls.addView(b,new LinearLayout.LayoutParams(0,-2,1));
        b.setOnClickListener(v->{
            Intent i=new Intent(request==EXPORT?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE); i.setType(request==IMAGES?"*/*":"application/zip");
            if(request==IMAGES) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
            if(request==EXPORT) i.putExtra(Intent.EXTRA_TITLE,"知墨表情包.zip");
            try { startActivityForResult(i,request); } catch(ActivityNotFoundException e) { status.setText("系统文件选择器不可用"); }
        });
    }
    private static List<Uri> uris(Intent data,boolean sharing) {
        Set<Uri> set=new LinkedHashSet<>();
        if(data.getData()!=null) set.add(data.getData());
        if(data.getClipData()!=null) for(int i=0;i<data.getClipData().getItemCount();i++) {
            Uri u=data.getClipData().getItemAt(i).getUri(); if(u!=null) set.add(u);
        }
        if(sharing && Intent.ACTION_SEND.equals(data.getAction())) {
            Uri u=data.getParcelableExtra(Intent.EXTRA_STREAM); if(u!=null) set.add(u);
        } else if(sharing && Intent.ACTION_SEND_MULTIPLE.equals(data.getAction())) {
            ArrayList<Uri> items=data.getParcelableArrayListExtra(Intent.EXTRA_STREAM); if(items!=null) for(Uri u:items) if(u!=null)set.add(u);
        }
        set.removeIf(uri -> !"content".equals(uri.getScheme()));
        return new ArrayList<>(set);
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request==EXPORT_ONE) {
            String id=exportId; exportId=null;
            if(result==RESULT_OK && data!=null && data.getData()!=null && id!=null) {
                Uri destination=data.getData();
                work(()->{library.exportOriginal(id,destination); return "已导出原文件";});
            }
            return;
        }
        if(result!=RESULT_OK || data==null) return;
        if(request==FOLDER) {
            if(StickerFolder.select(this,data)) { StickerAlbumJob.reconcile(this); refreshFolders(); reload("已添加相册目录"); }
            else reload("未取得目录读取授权，请选择本机图片目录");
        } else if(request==EXPORT && data.getData()!=null) {
            Uri dest=data.getData(); work(()->{library.exportTo(dest); return "已导出表情包 ZIP";});
        } else if(request==IMAGES || request==IMPORT) importImages(uris(data,false),request==IMPORT,false,false,null);
    }
    private void importImages(List<Uri> uris,boolean archive,boolean incoming,boolean returnToSource,DragAndDropPermissions permission) {
        work(()->{
            int added=0, failed=0;
            try {
                for(Uri uri:uris) try { added+=library.importFrom(uri,archive); } catch(Exception e) { failed++; }
            } finally { if(permission!=null) permission.release(); }
            String result=failed==0 && added==0?"已在我的表情包中":"已添加 "+added+" 张"+(failed==0?"":"，"+failed+" 个文件无法读取或格式不支持");
            if(incoming && failed==0) runOnUiThread(()->{
                received=true;
                if(returnToSource && !isDestroyed() && !isFinishing()) {
                    Toast.makeText(this,result,Toast.LENGTH_SHORT).show(); finish();
                }
            });
            return result;
        });
    }
    private void menu(StickerLibrary.Item i) {
        if(busy) return;
        new AlertDialog.Builder(this).setTitle(i.name).setItems(new String[]{"发送原文件","按图片分享","导出原文件","从表情包删除"},(d,w)->{
            if(w<2) { MediaSend.shareSticker(this,i,w==0); return; }
            if(w==2) {
                Intent save=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType(i.mime).putExtra(Intent.EXTRA_TITLE,i.name);
                exportId=i.id;
                try { startActivityForResult(save,EXPORT_ONE); }
                catch(ActivityNotFoundException e) { exportId=null; reload("系统文件选择器不可用"); }
                return;
            }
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
        grid.reload(n->{if(!busy)status.setText((msg.isEmpty()?"":msg+" · ")+(n<0?"无法打开表情包":n==0?"添加 GIF、WebP、PNG、JPEG，也可从其他应用分享或拖入图片文件":"本机 "+n+" 张 · 点选发送原文件"));});
    }
}
