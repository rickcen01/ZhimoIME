package dev.zhimo.ime;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.*;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.*;

/** Actual management screen and storage checks with a temporary shelf in the QA process. */
final class StickerManagementChecks {
    private static void check(boolean ok,String message) {
        if(!ok) throw new AssertionError(message);
    }
    private static String add(StickerLibrary library, byte[] bytes, String name, boolean background) throws Exception {
        int added=background?library.importCaptured(new ByteArrayInputStream(bytes),name,()->true)
                :library.importCaptured(new ByteArrayInputStream(bytes),name);
        check(added==1,"fixture added: "+name);
        return library.list().get(0).id;
    }
    private static AccessibilityNodeInfo node(Instrumentation test,String label,boolean exact) {
        long until=SystemClock.uptimeMillis()+6000;
        do {
            AccessibilityNodeInfo root=test.getUiAutomation().getRootInActiveWindow();
            if(root!=null) for(AccessibilityNodeInfo n:root.findAccessibilityNodeInfosByText(label)) {
                if(!exact || label.contentEquals(String.valueOf(n.getText())) ||
                        label.contentEquals(String.valueOf(n.getContentDescription()))) return n;
            }
            SystemClock.sleep(80);
        } while(SystemClock.uptimeMillis()<until);
        throw new AssertionError("Missing screen node: "+label);
    }
    private static void click(Instrumentation test,String label) {
        check(node(test,label,true).performAction(AccessibilityNodeInfo.ACTION_CLICK),"Could not click "+label);
    }
    private static void storage(StickerLibrary library,File state) throws Exception {
        String gif=add(library,QaMedia.GIF,"take.gif",false);
        String webp=add(library,QaMedia.WEBP,"keep.webp",false);
        try { library.removeItems(Arrays.asList(gif,"../invalid")); throw new AssertionError("invalid ID accepted"); }
        catch(FileNotFoundException expected) { check(library.list().size()==2 && library.file(gif).exists(),"rollback leaves originals"); }
        check(library.removeItems(Arrays.asList(gif,gif))==1 && !library.file(gif).exists(),"batch deduplicates IDs and unlinks");
        check(library.removeItems(Collections.singleton(gif))==0,"delete retry");
        check(Arrays.equals(Files.readAllBytes(library.file(webp).toPath()),QaMedia.WEBP),"unselected bytes preserved");
        check(library.importCaptured(new ByteArrayInputStream(QaMedia.GIF),"other-source.gif",()->true)==0,"old bytes from another automatic source suppressed");
        check(add(library,QaMedia.GIF,"manual.gif",false).equals(gif),"explicit re-import allowed");
        // Simulate death after metadata commit and before file cleanup.
        File database=new File(new File(state,"stickers"),"library.db");
        try(SQLiteDatabase db=SQLiteDatabase.openDatabase(database.getPath(),null,SQLiteDatabase.OPEN_READWRITE)) {
            db.beginTransaction();
            try {
                db.delete("stickers","id=?",new String[]{gif});
                db.execSQL("INSERT INTO dismissed(id,pending) VALUES(?,1)",new Object[]{gif}); db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
        }
        check(library.list().size()==1 && !library.file(gif).exists(),"recover interrupted unlink");
        List<String> many=new ArrayList<>();
        try(SQLiteDatabase db=SQLiteDatabase.openDatabase(database.getPath(),null,SQLiteDatabase.OPEN_READWRITE)) {
            db.beginTransaction();
            try {
                for(int i=0;i<1100;i++) {
                    String id=String.format(Locale.US,"%064x",i); many.add(id);
                    db.execSQL("INSERT INTO stickers VALUES(?, 'fixture.gif','image/gif')",new Object[]{id});
                }
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
        }
        check(library.removeItems(many)==1100 && library.list().size()==1,"large snapshot preserves unselected ID");
        check(library.removeItems(Collections.singleton(webp))==1,"empty shelf for UI");
    }
    static String run(Instrumentation test) throws Exception {
        Context target=test.getTargetContext();
        File state=Files.createTempDirectory(target.getCacheDir().toPath(),"sticker-manage-qa").toFile();
        Context isolated=new ContextWrapper(target) {
            @Override public File getNoBackupFilesDir() { return state; }
        };
        StickerLibrary library=new StickerLibrary(isolated);
        // Only the instrumented process resolves the screen's singleton to this fixture.
        Field field=StickerLibrary.class.getDeclaredField("instance"); field.setAccessible(true);
        StickerLibrary previous; synchronized(StickerLibrary.class) { previous=(StickerLibrary)field.get(null); field.set(null,library); }
        Activity screen=null;
        try {
            storage(library,state);
            add(library,QaMedia.GIF,"choose.gif",false); add(library,QaMedia.WEBP,"remain.webp",false);
            screen=test.startActivitySync(new Intent(target,StickerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
            node(test,"本机 2 张",false);
            click(test,"管理"); click(test,"全选"); node(test,"已选 2 / 2 张",false);
            click(test,"取消全选"); node(test,"已选 0 / 2 张",false);
            click(test,"表情包 choose.gif"); node(test,"已选 1 / 2 张",false);
            check(node(test,"表情包 choose.gif",true).isChecked(),"selection announced");
            click(test,"删除所选"); click(test,"取消");
            check(library.list().size()==2,"cancel leaves both files");
            Activity active=screen;
            test.runOnMainSync(()->active.setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE));
            test.waitForIdleSync(); node(test,"已选 1 / 2 张",false);
            click(test,"删除所选"); click(test,"删除");
            node(test,"已选 0 / 1 张",false); check(library.list().get(0).name.equals("remain.webp"),"selected-only deletion");
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK); node(test,"本机 1 张",false);
            check(node(test,"表情包 remain.webp",true).performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK),"long press selects");
            node(test,"已选 1 / 1 张",false); click(test,"清空表情库"); click(test,"取消");
            check(library.list().size()==1,"cancel clear leaves content");
            click(test,"清空表情库"); node(test,"清空这 1 张表情？",true);
            String arrival=add(library,QaMedia.APNG,"new.png",true);
            click(test,"清空"); node(test,"已选 0 / 1 张",false);
            check(library.list().size()==1 && library.item(arrival).name.equals("new.png"),"clear snapshot preserves new automatic item");
            click(test,"清空表情库"); click(test,"清空"); node(test,"已选 0 / 0 张",false);
            check(!node(test,"清空表情库",true).isEnabled() && !node(test,"删除所选",true).isEnabled(),"empty actions disabled");
            click(test,"完成"); node(test,"添加 GIF",false);
            return "PASS management screen select all, deselect, cancel both dialogs, selected deletion, rotation request, back, long press, "
                    +"clear with concurrent auto import, empty controls; 1100 IDs, rollback, crash cleanup, suppression and explicit re-import";
        } finally {
            if(screen!=null) { Activity active=screen; test.runOnMainSync(active::finish); test.waitForIdleSync(); }
            synchronized(StickerLibrary.class) { field.set(null,previous); }
            File dir=new File(state,"stickers"); File[] files=dir.listFiles();
            if(files!=null) for(File file:files) file.delete();
            dir.delete(); state.delete();
        }
    }
}
