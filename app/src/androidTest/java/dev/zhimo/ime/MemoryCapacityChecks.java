package dev.zhimo.ime;

import android.content.Context;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import dev.zhimo.ime.core.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/** Synthetic history used on both sides of a real APK replacement on a disposable emulator. */
final class MemoryCapacityChecks {
    private static final String APP = "org.example.private_memory_fixture";
    private static final String OLD = "旧词保留";
    private static final int ADDED = 8001;
    private static final String LONG = new String(new char[378]).replace('\0','词');
    private static void check(boolean ok, String why) { if (!ok) throw new AssertionError(why); }

    static String seed(Context c) throws Exception {
        MemoryVault v = MemoryVault.get(c);
        check(v.clear(),"clean old fixture");
        List<MemoryEntry> items = new ArrayList<>();
        items.add(new MemoryEntry("oldest","jiu'ci",OLD,APP,37,1,false,false,8,Arrays.asList("jc","jiuci")));
        items.add(new MemoryEntry("manual","shou'dong","手动常用语","*",3,2,true,true));
        items.add(new MemoryEntry("hidden","nihap","你好",APP,0,3,false,false,0,Collections.emptyList(),true));
        items.add(new MemoryEntry("repair","bu'cuo","不错",APP,7,4,false,false,4,Collections.singletonList("buchuo")));
        for (int i = items.size(); i < 2000; i++) items.add(new MemoryEntry("old-"+i,code(i),"学"+(char)(0x4e00+i),"app.qa",1,i,false,i==4));
        MemoryFixtures.writeLegacy(c,items);
        // The installed alpha34 must actually be able to read all 2,000 before the upgrade.
        java.lang.reflect.Field instance = MemoryVault.class.getDeclaredField("instance");
        instance.setAccessible(true); instance.set(null,null);
        java.lang.reflect.Method snapshot = MemoryVault.class.getDeclaredMethod("snapshot");
        snapshot.setAccessible(true);
        check(((List<?>)snapshot.invoke(MemoryVault.get(c))).size()==2000,"old APK opens its encrypted snapshot");
        return "PASS alpha34 read 2000 records";
    }
    private static String code(int i) {
        return "q" + (char)('a'+i/676%26) + (char)('a'+i/26%26) + (char)('a'+i%26);
    }
    private static String phrase(int i) { return LONG+"末"+i; }
    static String ui(android.app.Instrumentation runner) throws Exception {
        android.content.Intent intent = new android.content.Intent(runner.getTargetContext(),MemoryActivity.class)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        android.app.Activity activity = runner.startActivitySync(intent);
        try {
            android.view.View root=activity.getWindow().getDecorView();
            String last="★  "+phrase(ADDED-1);
            awaitText(runner,root,last);
            awaitText(runner,root,"共 10003 条 · 无条数上限 · 本机加密保存");
            runner.runOnMainSync(() -> find(root,"下一页").performClick());
            awaitText(runner,root,"上一页");
            runner.runOnMainSync(() -> {
                check(find(root,last)==null,"first page cards released");
                find(root,"上一页").performClick();
            });
            awaitText(runner,root,last);
            runner.runOnMainSync(() -> ((android.widget.EditText)find(root,"搜索内容或拼音")).setText(OLD));
            awaitText(runner,root,OLD);
            runner.runOnMainSync(() -> check(find(root,last)==null,"search replaced earlier cards"));
            return "PASS settings view shows 10003, next and previous pages, searches oldest word";
        } finally { runner.runOnMainSync(activity::finish); }
    }
    private static android.view.View find(android.view.View view,String label) {
        if (view instanceof android.widget.TextView) {
            android.widget.TextView text=(android.widget.TextView)view;
            if (!(text instanceof android.widget.EditText) && label.contentEquals(text.getText())) return view;
            if (text.getHint()!=null && label.contentEquals(text.getHint())) return view;
        }
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group=(android.view.ViewGroup)view;
            for (int i=0;i<group.getChildCount();i++) {
                android.view.View match=find(group.getChildAt(i),label);
                if (match!=null) return match;
            }
        }
        return null;
    }
    private static void awaitText(android.app.Instrumentation runner,android.view.View root,String label) {
        long until=android.os.SystemClock.elapsedRealtime()+60000;
        boolean[] found=new boolean[1];
        do {
            runner.runOnMainSync(() -> found[0]=find(root,label)!=null);
            if (found[0]) return;
            android.os.SystemClock.sleep(50);
        } while (android.os.SystemClock.elapsedRealtime()<until);
        throw new AssertionError("memory page did not finish rendering");
    }
    private static void oldRecords(MemoryVault v) {
        for (String input : Arrays.asList("jiuci","jiuc","jc",Personalizer.t9("jiuci"))) {
            boolean numeric = Character.isDigit(input.charAt(0));
            List<MemoryEntry> hits = v.candidates(input,numeric,APP,true);
            MemoryEntry e = hits.stream().filter(x -> x.id.equals("oldest")).findFirst().orElseThrow(AssertionError::new);
            check(e.uses==37 && e.selectedUses==8 && e.updated==1 && !e.pinned
                    && e.aliases.equals(Arrays.asList("jc","jiuci")),"legacy fields");
            check(Personalizer.rank(Collections.emptyList(),hits,input,numeric,APP,123).get(0).text.equals(OLD),"full/mixed/T9 recall");
        }
        check(v.candidates("jiuci",false,"other.scope",true).isEmpty(),"scope isolation");
        check(v.candidates("shoudong",false,"other.scope",false).stream().anyMatch(e -> e.manual && e.pinned),"global manual phrase and pin");
        check(v.candidates("nihap",false,APP,true).stream().anyMatch(e -> e.rejected && e.id.equals("hidden")),"correction rejection");
        String repeat="buchuobuchuo";
        check(Personalizer.rank(Collections.emptyList(),v.candidates(repeat,false,APP,true),repeat,false,APP,123)
                .get(0).text.equals("不错不错"),"repeated typo uses smaller unit");
    }
    static String grow(Context c) throws Exception {
        MemoryVault v=MemoryVault.get(c);
        check(v.count()==2000 && v.healthy(),"automatic migration");
        check(!new File(c.getNoBackupFilesDir(),"memory.zmv").exists(),"retired legacy snapshot");
        oldRecords(v);
        long start=System.nanoTime();
        for (int i=0;i<ADDED;i++) check(v.add(code(i),phrase(i),"*"),"manual write "+i);
        check(v.learn("xin'ci","xc","新词",APP,v.generation(),true)!=null,"automatic write above cap");
        check(v.reject("cuowu","误词",APP,v.generation()),"negative preference above cap");
        check(v.count()==2000L+ADDED+2,"nothing evicted");
        oldRecords(v);
        return "PASS "+v.count()+" rows via ordinary writes in "+(System.nanoTime()-start)/1_000_000+" ms";
    }
    static String verify(Context c) throws Exception {
        MemoryVault v=MemoryVault.get(c);
        long total=2000L+ADDED+2;
        check(v.count()==total && v.healthy(),"persistent row count after process restart");
        oldRecords(v);
        check(v.candidates("xc",false,APP,true).stream().anyMatch(e->e.text.equals("新词")),"new automatic recall");
        check(v.candidates("cuowu",false,APP,true).stream().anyMatch(e->e.rejected),"new rejection persists");
        String last=phrase(ADDED-1);
        List<MemoryEntry> hits=v.candidates(code(ADDED-1),false,APP,true);
        check(hits.size()<4 && hits.stream().anyMatch(e->e.text.equals(last)),"selective indexed recall of late entry");
        Set<String> seen=new HashSet<>();
        MemoryDatabase.Position cursor=null;
        do {
            MemoryDatabase.Page page=v.page("",cursor,()->true);
            check(page.total==total && page.rows.size()<=25,"bounded page");
            for (MemoryEntry e:page.rows) check(seen.add(e.id),"duplicate while paging");
            cursor=page.next;
        } while(cursor!=null);
        check(seen.size()==total && seen.contains("oldest"),"every entry accessible by paging");
        check(v.page(OLD,null,()->true).rows.get(0).id.equals("oldest"),"find oldest through text search");
        check(v.page("jiuci",null,()->true).rows.get(0).id.equals("oldest"),"search alias");
        check(v.add(code(ADDED-1),last,"*") && v.count()==total,"manual replacement at large size");
        check(v.pin("oldest",true) && v.page(OLD,null,()->true).rows.get(0).pinned,"pin old word");
        MemoryVault.Receipt first=v.recordUse("oldest",v.generation(),true), second=v.recordUse("oldest",v.generation(),true);
        check(first!=null && second!=null && !v.undo(first) && v.undo(second) && v.undo(first),"revision-checked chained undo");
        check(v.remove("oldest") && v.count()==total-1 && !v.undo(first),"deleted entry stays deleted");
        File dbFile=new File(c.getNoBackupFilesDir(),"memory-rows.db");
        long logical;
        try(SQLiteDatabase db=SQLiteDatabase.openDatabase(dbFile.getPath(),null,SQLiteDatabase.OPEN_READONLY)) {
            logical=DatabaseUtils.longForQuery(db,"SELECT SUM(length(body)-28) FROM entries",null);
        }
        check(logical>8L*1024*1024,"active data exceeds whole-snapshot limit");
        for (String suffix:new String[]{"","-wal","-journal"}) {
            File side=new File(dbFile+suffix);
            if (side.exists()) checkPrivate(side);
        }
        return "PASS reopened "+total+" rows, scanned every page, indexed lookup and search, pin, undo and delete, "+logical+" encoded bytes";
    }
    private static void checkPrivate(File file) throws Exception {
        String[] markers={APP,"buchuo",new String("手动常用语".getBytes(StandardCharsets.UTF_8),StandardCharsets.ISO_8859_1)};
        try(InputStream input=new FileInputStream(file)) {
            byte[] block=new byte[32768]; String tail=""; int n;
            while ((n=input.read(block))!=-1) {
                String part=tail+new String(block,0,n,StandardCharsets.ISO_8859_1);
                for (String marker:markers) check(!part.contains(marker),"plaintext on disk");
                tail=part.substring(Math.max(0,part.length()-64));
            }
        }
    }
    static String recovery(Context c) throws Exception {
        MemoryVault v=MemoryVault.get(c); check(v.clear(),"explicit reset");
        List<MemoryEntry> sample=Collections.singletonList(new MemoryEntry("one","ceshi","旧文件恢复","*",1,12,true,true));
        MemoryFixtures.writeLegacy(c,sample);
        File file=new File(c.getNoBackupFilesDir(),"memory.zmv");
        byte[] original=Files.readAllBytes(file.toPath()),damaged=original.clone();damaged[damaged.length-1]^=1;
        Files.write(file.toPath(),damaged);
        check(!v.healthy() && !v.add("ce","测试","*") && Arrays.equals(damaged,Files.readAllBytes(file.toPath())),"failed migration retains ciphertext");
        Files.write(file.toPath(),original);MemoryFixtures.restart();v=MemoryVault.get(c);
        check(v.healthy() && v.count()==1 && v.remove("one"),"retry migration after restored input");
        MemoryFixtures.writeLegacy(c,sample);MemoryFixtures.restart();v=MemoryVault.get(c);
        check(v.count()==0 && !file.exists(),"committed migration cannot replay old deletions");
        check(v.clear(),"key reset");
        List<MemoryEntry> large = new ArrayList<>();
        for (int i=0;i<200;i++) large.add(new MemoryEntry("large-"+i,code(i),phrase(i),"*",1,i,true,false));
        check(MemoryCodec.encode(large).length>128*1024,"large legacy fixture");
        MemoryFixtures.writeLegacy(c,large);
        check(v.count()==large.size() && v.candidates(code(199),false,APP,false).stream().anyMatch(e -> e.text.equals(phrase(199))),
                "authenticated large legacy memory round trip");
        check(v.clear() && v.count()==0,"final reset");
        return "PASS failed migration preserves original, committed migration is idempotent, authenticated large snapshot, reset";
    }
}
