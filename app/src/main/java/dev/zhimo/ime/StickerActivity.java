package dev.zhimo.ime;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.content.pm.PackageManager;
import android.view.View;
import android.view.DragEvent;
import android.view.DragAndDropPermissions;
import android.provider.DocumentsContract;
import android.widget.*;
import java.util.*;

public final class StickerActivity extends Activity {
    private static final int IMAGES=1, IMPORT=2, EXPORT=3, FOLDER=4, EXPORT_ONE=5;
    private static final int CACHE_ENABLE=6, CACHE_SELECT_IMAGES=7, CACHE_SYSTEM_SETTINGS=8;
    private static final int COMPARE_ORIGINAL=9;
    private StickerGrid grid; private TextView status; private LinearLayout controls; private boolean busy;
    private StickerLibrary library;
    private boolean received, receivingShare;
    private final ArrayDeque<Runnable> waitingShares=new ArrayDeque<>();
    private String selectedFileId;
    private Button autoButton;
    private Button manageButton, selectAll, deleteSelected, clearLibrary, sendFriends;
    private boolean batchAvailable;
    private LinearLayout management;
    private String feedback="";
    private android.window.OnBackInvokedCallback managementBack;
    private Prefs prefs;
    private AlertDialog optionsDialog;
    private Switch cacheSwitch;
    private TextView cacheAccess;
    private TextView copyStatus;
    private Button cachePermission;
    private boolean cacheGrantDenied, updatingCache;
    private static final java.util.concurrent.ExecutorService cacheSettingsWorker=
            java.util.concurrent.Executors.newSingleThreadExecutor(task->new Thread(task,"sticker-cache-settings"));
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
        heading.addView(Ui.text(this,"我的表情包",23,Ui.INK,true),new LinearLayout.LayoutParams(0,-2,1));
        manageButton=Ui.button(this,"管理",false); manageButton.setMinimumWidth(0); manageButton.setMinWidth(0);
        heading.addView(manageButton);
        autoButton=Ui.button(this,"",false); heading.addView(autoButton); updateAutoButton();
        sendFriends=Ui.button(this,WeChatShare.Destination.FRIENDS.label,true); heading.addView(sendFriends);
        sendFriends.setOnClickListener(v->shareSelection());
        autoButton.setOnClickListener(v->collectionSettings()); Ui.gap(body,8);
        controls=new LinearLayout(this); body.addView(controls);
        action("添加文件",IMAGES); action("导入 ZIP",IMPORT); action("导出 ZIP",EXPORT);
        management=new LinearLayout(this); body.addView(management);
        selectAll=manageAction("全选"); deleteSelected=manageAction("删除所选"); clearLibrary=manageAction("清空表情库");
        LinearLayout feedbackRow=new LinearLayout(this);
        feedbackRow.setGravity(android.view.Gravity.CENTER_VERTICAL); body.addView(feedbackRow);
        status=Ui.text(this,"",14,Ui.MUTED,false); feedbackRow.addView(status,new LinearLayout.LayoutParams(0,-2,1));
        Button diagnosis=Ui.button(this,"转发诊断",false); feedbackRow.addView(diagnosis);
        diagnosis.setOnClickListener(v->ShareReception.showRecent(this)); Ui.gap(body,8);
        grid=new StickerGrid(this);
        grid.setItemActions(i->activate(i,false),i->activate(i,true));
        body.addView(grid,new LinearLayout.LayoutParams(-1,0,1));
        manageButton.setOnClickListener(v->setManaging(!grid.managing()));
        selectAll.setOnClickListener(v->{grid.selectAllOrNone(); feedback=""; updateManagement();});
        deleteSelected.setOnClickListener(v->confirmDelete(grid.snapshot(false),false));
        clearLibrary.setOnClickListener(v->confirmDelete(grid.snapshot(true),true));
        if(state!=null && state.getBoolean("managing")) {
            grid.setManaging(true);
            if(getLastNonConfigurationInstance() instanceof Selection) grid.restoreSelection(((Selection)getLastNonConfigurationInstance()).ids);
        }
        updateManagement();
        grid.setOnDragListener((v,event)->receiveDrop(event));
        received=state!=null && state.getBoolean("received");
        if(state!=null) selectedFileId=state.getString("exportSticker");
        reload("");
        if (!received) acceptShare(getIntent(),false);
        if(state!=null) {
            cacheGrantDenied=state.getBoolean("cacheGrantDenied");
            if(state.getBoolean("collectionSettings")) collectionSettings();
        }
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        acceptShare(intent,true);
    }
    private void acceptShare(Intent intent,boolean redelivered) {
        if (!IncomingShare.accepts(intent)) return;
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        java.util.function.Predicate<Uri> callerRead=Build.VERSION.SDK_INT>=35 ? ShareReception.callerRead(this,redelivered) : null;
        waitingShares.addLast(()->{
            setIntent(intent); received=false; receivingShare=true;
            new ShareReception(this,new IncomingShare(intent),callerRead).open();
        });
        nextShare();
    }
    private void nextShare() {
        if (busy || receivingShare || waitingShares.isEmpty() || isFinishing() || isDestroyed()) return;
        waitingShares.removeFirst().run();
    }
    private Button manageAction(String label) {
        Button button=Ui.button(this,label,false);
        management.addView(button,new LinearLayout.LayoutParams(0,-2,1)); return button;
    }
    private void setManaging(boolean value) {
        if(busy) return;
        grid.setManaging(value); feedback=""; updateManagement();
    }
    private void activate(StickerLibrary.Item item,boolean held) {
        if(busy) return;
        if(held && !grid.managing()) setManaging(true);
        if(grid.managing()) { grid.toggle(item.id); feedback=""; updateManagement(); }
        else menu(item);
    }
    private void updateManagement() {
        boolean managing=grid.managing(); int total=grid.getCount(), count=grid.selectionCount();
        manageButton.setText(managing?"完成":"管理"); manageButton.setEnabled(!busy && (total>0 || managing));
        autoButton.setVisibility(managing?View.GONE:View.VISIBLE);
        sendFriends.setVisibility(managing && batchAvailable?View.VISIBLE:View.GONE);
        sendFriends.setEnabled(!busy && count>0 && total>0);
        controls.setVisibility(managing?View.GONE:View.VISIBLE); management.setVisibility(managing?View.VISIBLE:View.GONE);
        selectAll.setText(total>0 && count==total?"取消全选":"全选"); selectAll.setEnabled(!busy && total>0);
        deleteSelected.setEnabled(!busy && count>0); clearLibrary.setEnabled(!busy && total>0);
        if(Build.VERSION.SDK_INT>=33) {
            if(managing && managementBack==null) {
                managementBack=()->setManaging(false);
                getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                        android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,managementBack);
            } else if(!managing && managementBack!=null) {
                getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(managementBack); managementBack=null;
            }
        }
        if(busy) return;
        String detail=managing?"已选 "+count+" / "+total+" 张":total==0?"添加 GIF、WebP、PNG、JPEG，也可从其他应用分享或拖入图片文件":"本机 "+total+" 张 · 点选发送方式";
        status.setText(feedback.isEmpty()?detail:feedback+" · "+detail);
    }
    private void shareSelection() {
        if(busy || grid.selectionCount()==0) return;
        List<StickerLibrary.Item> items=grid.selectedItems();
        if(items.isEmpty()) { notice("所选表情已变动，请重新选择"); return; }
        int limit=WeChatShare.FRIENDS_LIMIT;
        if(items.size()<=limit) { shareGroup(items); return; }
        String[] groups=new String[(items.size()-1)/limit+1];
        for(int i=0;i<groups.length;i++) {
            int first=i*limit+1, last=Math.min(first+limit-1,items.size());
            groups[i]=first==last?"第 "+first+" 张":"第 "+first+"–"+last+" 张";
        }
        new AlertDialog.Builder(this).setTitle("微信每次最多发 "+limit+" 张，选择一组")
                .setItems(groups,(dialog,index)->{
                    int start=index*limit;
                    shareGroup(items.subList(start,Math.min(start+limit,items.size())));
                }).setNegativeButton("取消",null).show();
    }
    private void shareGroup(List<StickerLibrary.Item> items) {
        for(StickerLibrary.Item item:items) {
            if(!grid.isSelected(item.id)) { notice("所选表情已变动，请重新选择"); return; }
        }
        if(!WeChatShare.openFriends(this,items)) notice("当前微信无法接收这组图片，已保留选择");
    }
    private void confirmDelete(Set<String> ids,boolean clear) {
        if(busy || ids.isEmpty()) return;
        String title=clear?"清空这 "+ids.size()+" 张表情？":"删除选中的 "+ids.size()+" 张表情？";
        new AlertDialog.Builder(this).setTitle(title)
                .setMessage("将删除知墨保存的原文件。相册里的源文件会保留，稍后新收录的表情也会保留。")
                .setNegativeButton("取消",null).setPositiveButton(clear?"清空":"删除",(dialog,which)->work(()->{
                    int count=library.removeItems(ids); return "已删除 "+count+" 张";
                })).show();
    }
    @Override public void onBackPressed() {
        if(grid!=null && grid.managing() && !busy) { setManaging(false); return; }
        super.onBackPressed();
    }
    private static final class Selection {
        final Set<String> ids;
        Selection(Set<String> ids) { this.ids=ids; }
    }
    @Override public Object onRetainNonConfigurationInstance() {
        return grid.managing()?new Selection(grid.snapshot(false)):null;
    }
    private void updateAutoButton() {
        boolean cache=StickerCacheWrites.enabled(this);
        boolean on=prefs.autoStickerCapture() || (cache && StickerCacheWrites.hasPermission(this));
        autoButton.setText(on?"自动收录 · 开":cache?"自动收录 · 待授权":"自动收录");
    }
    private void collectionSettings() {
        LinearLayout options=Ui.column(this);
        int pad=Ui.dp(this,20); options.setPadding(pad,pad/2,pad,pad/2);
        Switch enabled=new Switch(this); enabled.setText("自动收录表情"); enabled.setChecked(prefs.autoStickerCapture());
        options.addView(enabled);
        options.addView(Ui.text(this,"复制时，来源交出的图片文件或内嵌图片会按原字节收录。敏感复制按私人剪贴板设置处理。只有文字提示时，表情库不会新增图片。",14,Ui.MUTED,false));
        copyStatus=Ui.text(this,"",14,Ui.MUTED,false);
        options.addView(copyStatus); updateCopyStatus();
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
        addCacheSettings(options);
        enabled.setOnCheckedChangeListener((v,on)->{
            prefs.autoStickerCapture(on); add.setEnabled(on); updateAutoButton(); updateCopyStatus();
            StickerAlbumJob.reconcile(this); if(on) refreshFolders();
        });
        ScrollView scroll=new ScrollView(this); scroll.addView(options);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("自动收录").setView(scroll).setPositiveButton("完成",null).create();
        locate.setOnClickListener(v->{dialog.dismiss(); startActivity(new Intent(this,StickerPathActivity.class));});
        add.setOnClickListener(v->{
            try { startActivityForResult(StickerFolder.picker(),FOLDER); dialog.dismiss(); }
            catch(ActivityNotFoundException e) { Toast.makeText(this,"系统文件选择器不可用",Toast.LENGTH_SHORT).show(); }
        });
        optionsDialog=dialog;
        dialog.setOnDismissListener(d->{optionsDialog=null; cacheSwitch=null; cacheAccess=null; cachePermission=null; copyStatus=null;});
        dialog.show();
    }

    private void updateCopyStatus() {
        if (copyStatus == null) return;
        copyStatus.setVisibility(prefs.autoStickerCapture() ? View.VISIBLE : View.GONE);
        String selected = android.provider.Settings.Secure.getString(getContentResolver(),
                android.provider.Settings.Secure.DEFAULT_INPUT_METHOD);
        if (!new ComponentName(this, ZhimoService.class).equals(selected == null ? null : ComponentName.unflattenFromString(selected))) {
            copyStatus.setText("复制收录已暂停，请先将知墨设为默认输入法。");
        } else if (prefs.incognito()) {
            copyStatus.setText("复制收录已暂停，关闭全局隐身模式后恢复。");
        } else if (!prefs.autoClip()) {
            copyStatus.setText("复制收录已暂停，请在「键盘设置 → 私人剪贴板」开启「自动收存系统复制」。");
        } else {
            String last = AutoClipboard.lastCopyStatus();
            copyStatus.setText(last.isEmpty() ? "复制图片收录已就绪。可以留在来源应用里复制。" : last);
        }
    }

    private void addCacheSettings(LinearLayout options) {
        Ui.gap(options,12);
        cacheSwitch=new Switch(this); cacheSwitch.setText("收录微信和抖音动图");
        options.addView(cacheSwitch);
        String scope=Build.VERSION.SDK_INT>=29
                ?"扫描两款应用写入共享图片库的动图，应用私有缓存受系统保护。"
                :"扫描系统允许读取的微信和抖音表情缓存目录。";
        options.addView(Ui.text(this,scope+"开启后新写入或改写的完整动图会存到本机，包括只看过的表情。系统可能延后后台检查。",14,Ui.MUTED,false));
        cacheAccess=Ui.text(this,"",14,Ui.MUTED,false); options.addView(cacheAccess);
        cachePermission=Ui.button(this,"",false); options.addView(cachePermission);
        cacheSwitch.setOnClickListener(v->{
            boolean on=cacheSwitch.isChecked();
            if(on && !StickerCacheWrites.hasPermission(this)) {
                updateCacheControls();
                requestPermissions(StickerCacheWrites.permissionNames(),CACHE_ENABLE);
            } else setCacheEnabled(on);
        });
        cachePermission.setOnClickListener(v->{
            if(StickerCacheWrites.hasPermission(this)) {
                requestPermissions(StickerCacheWrites.permissionNames(),CACHE_SELECT_IMAGES);
            } else {
                Intent settings=new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package",getPackageName(),null));
                try { startActivityForResult(settings,CACHE_SYSTEM_SETTINGS); }
                catch(ActivityNotFoundException unavailable) { Toast.makeText(this,"请在系统设置中打开知墨的图片读取权限",Toast.LENGTH_LONG).show(); }
            }
        });
        updateCacheControls();
    }

    private void updateCacheControls() {
        if(cacheSwitch==null) return;
        boolean on=StickerCacheWrites.enabled(this), granted=StickerCacheWrites.hasPermission(this);
        boolean limited=granted && Build.VERSION.SDK_INT>=34 &&
                checkSelfPermission(android.Manifest.permission.READ_MEDIA_IMAGES)!=PackageManager.PERMISSION_GRANTED;
        cacheSwitch.setChecked(on);
        cacheSwitch.setEnabled(!updatingCache);
        boolean needsPermission=!granted && (on || cacheGrantDenied);
        String access=needsPermission?"等待系统图片读取权限":on?(limited?"仅能收录系统已授权的图片":"已获得图片读取权限"):"";
        if(updatingCache) access="正在应用设置…";
        cacheAccess.setText(access); cacheAccess.setVisibility(access.isEmpty()?View.GONE:View.VISIBLE);
        cachePermission.setText(needsPermission?"前往系统设置":"管理可读取的图片");
        cachePermission.setEnabled(!updatingCache);
        cachePermission.setVisibility(needsPermission || (on && limited)?View.VISIBLE:View.GONE);
    }

    private void setCacheEnabled(boolean on) {
        if(updatingCache) return;
        cacheGrantDenied=false;
        updatingCache=true; updateCacheControls();
        Context app=getApplicationContext();
        cacheSettingsWorker.execute(()->{
            try {
                // Enabling snapshots the current media generation on each mounted external volume.
                StickerCacheWrites.setEnabled(app,on);
                StickerAlbumJob.reconcile(app);
                if(on) StickerFolder.refreshCacheForJob(app,null);
            } catch(RuntimeException unavailable) {
                // The permission or a media volume may have disappeared before the baseline.
            } finally {
                runOnUiThread(()->{
                    if(isDestroyed() || isFinishing()) return;
                    updatingCache=false;
                    if(on!=StickerCacheWrites.enabled(this))
                        Toast.makeText(this,"设置未完成，请检查图片权限后重试",Toast.LENGTH_SHORT).show();
                    updateCacheControls(); updateAutoButton();
                });
            }
        });
    }

    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] result) {
        super.onRequestPermissionsResult(request,permissions,result);
        if(request!=CACHE_ENABLE && request!=CACHE_SELECT_IMAGES) return;
        if(StickerCacheWrites.hasPermission(this)) setCacheEnabled(true);
        else {
            cacheGrantDenied=true;
            updateCacheControls(); updateAutoButton(); StickerAlbumJob.reconcile(this);
        }
    }
    private void refreshFolders() { StickerFolder.refresh(this,()->{}); }
    @Override protected void onResume() { super.onResume(); batchAvailable=WeChatShare.supportsBatch(this); updateManagement(); updateAutoButton(); updateCacheControls(); updateCopyStatus(); StickerAlbumJob.reconcile(this); refreshFolders(); }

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
                    List<Uri> images=uris(dropped);
                    if(images.isEmpty()) { permission.release(); return false; }
                    importImages(images,false,permission);
                    return true;
                } catch(RuntimeException e) { permission.release(); return false; }
            default: return true;
        }
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state); state.putBoolean("received",received); state.putString("exportSticker",selectedFileId);
        state.putBoolean("collectionSettings",optionsDialog!=null && optionsDialog.isShowing());
        state.putBoolean("cacheGrantDenied",cacheGrantDenied);
        state.putBoolean("managing",grid.managing());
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
    private static List<Uri> uris(Intent data) {
        Set<Uri> set=new LinkedHashSet<>();
        if(data.getData()!=null) set.add(data.getData());
        if(data.getClipData()!=null) for(int i=0;i<data.getClipData().getItemCount();i++) {
            Uri u=data.getClipData().getItemAt(i).getUri(); if(u!=null) set.add(u);
        }
        set.removeIf(uri -> !"content".equals(uri.getScheme()));
        return new ArrayList<>(set);
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request==CACHE_SYSTEM_SETTINGS) {
            if(StickerCacheWrites.hasPermission(this)) setCacheEnabled(true);
            else updateCacheControls();
            return;
        }
        if(request==EXPORT_ONE || request==COMPARE_ORIGINAL) {
            String id=selectedFileId; selectedFileId=null;
            if(result==RESULT_OK && data!=null && data.getData()!=null && id!=null) {
                Uri selected=data.getData();
                if (request == COMPARE_ORIGINAL) {
                    work(() -> library.matchesOriginal(id,selected) ? "核对完成，两个文件的每个字节都相同" : "核对完成，两个文件的字节有差异");
                } else work(()->{library.exportOriginal(id,selected); return "已导出原文件";});
            }
            return;
        }
        if(result!=RESULT_OK || data==null) return;
        if(request==FOLDER) {
            if(StickerFolder.select(this,data)) { StickerAlbumJob.reconcile(this); refreshFolders(); reload("已添加相册目录"); }
            else reload("未取得目录读取授权，请选择本机图片目录");
        } else if(request==EXPORT && data.getData()!=null) {
            Uri dest=data.getData(); work(()->{library.exportTo(dest); return "已导出表情包 ZIP";});
        } else if(request==IMAGES || request==IMPORT) importImages(uris(data),request==IMPORT,null);
    }
    private void importImages(List<Uri> uris,boolean archive,DragAndDropPermissions permission) {
        work(()->{
            int added=0, failed=0;
            try {
                for(Uri uri:uris) try { added+=library.importFrom(uri,archive); } catch(Exception e) { failed++; }
            } finally { if(permission!=null) permission.release(); }
            String result=failed==0 && added==0?"已在我的表情包中":"已添加 "+added+" 张"+(failed==0?"":"，"+failed+" 个文件无法读取或格式不支持");
            return result;
        });
    }
    private void menu(StickerLibrary.Item i) {
        if(busy) return;
        List<WeChatShare.Destination> targets=new ArrayList<>(WeChatShare.available(this,i.mime));
        List<String> choices=new ArrayList<>();
        for(WeChatShare.Destination target:targets) choices.add(target.label);
        Collections.addAll(choices,"发送原文件","按图片分享","导出原文件","与原文件核对","从表情包删除");
        new AlertDialog.Builder(this).setTitle(i.name).setItems(choices.toArray(new String[0]),(d,selected)->{
            if(selected<targets.size()) {
                if(!WeChatShare.open(this,i,targets.get(selected))) notice("此微信入口暂不可用，可按图片分享");
                return;
            }
            int w=selected-targets.size();
            if(w<2) { MediaSend.shareSticker(this,i,w==0); return; }
            if(w==2 || w==3) {
                boolean compare = w == 3;
                Intent picker = new Intent(compare ? Intent.ACTION_OPEN_DOCUMENT : Intent.ACTION_CREATE_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType(compare ? "*/*" : i.mime);
                if (compare) picker.putExtra(Intent.EXTRA_LOCAL_ONLY,true);
                else picker.putExtra(Intent.EXTRA_TITLE,i.name);
                selectedFileId=i.id;
                try { startActivityForResult(picker,compare ? COMPARE_ORIGINAL : EXPORT_ONE); }
                catch(ActivityNotFoundException e) { selectedFileId=null; reload("系统文件选择器不可用"); }
                return;
            }
            confirmDelete(Collections.singleton(i.id),false);
        }).show();
    }
    void notice(String text) { Toast.makeText(this,text,Toast.LENGTH_SHORT).show(); }
    void incomingSaved(String result, boolean returnToSource) {
        if(returnToSource) notice(result);
        closeIncoming(returnToSource);
    }
    void closeIncoming(boolean returnToSource) {
        received=true; receivingShare=false;
        if(!waitingShares.isEmpty()) nextShare();
        else if(returnToSource) finish();
    }
    void work(java.util.concurrent.Callable<String> job) {
        if(busy) return; busy=true; status.setText("正在处理…"); updateManagement();
        for(int i=0;i<controls.getChildCount();i++) controls.getChildAt(i).setEnabled(false);
        new Thread(()->{
            String message;
            try { message=job.call(); } catch(Exception e) { message="操作未完成，请检查文件和可用空间"; }
            String result=message; runOnUiThread(()->{
                if(isDestroyed()||isFinishing())return; busy=false;
                for(int i=0;i<controls.getChildCount();i++) controls.getChildAt(i).setEnabled(true);
                reload(result); nextShare();
            });
        },"sticker-files").start();
    }
    private void reload(String msg) {
        feedback=msg;
        grid.reload(n->{
            updateManagement();
            if(n<0 && !busy) status.setText("无法打开表情包");
        });
    }
}
