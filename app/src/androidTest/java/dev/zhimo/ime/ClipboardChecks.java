package dev.zhimo.ime;

import android.content.Context;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

final class ClipboardChecks {
    private static final String SAMPLE = "  QA-clipboard-本机\n😀\t尾  ";
    private int checks;
    private void check(boolean ok) { if (!ok) throw new AssertionError("clipboard storage check " + (checks + 1)); checks++; }
    // Runs against the preceding, real alpha11 APK before covering it with alpha12.
    void seedLegacy(Context c) throws Exception {
        PrivateClipboard s = new PrivateClipboard(c); s.clear(); s.save(SAMPLE,()->true);
        SealedFile old = new SealedFile(c,"clipboard.zcv","zhimo.clipboard.v1","Zhimo private clipboard v1",2*1024*1024);
        ByteBuffer record=ByteBuffer.wrap(old.read()); check(record.getInt()==1);
        s.pin(new UUID(record.getLong(),record.getLong()));
    }
    int run(Context context, boolean reopen) throws Exception {
        PrivateClipboard s = new PrivateClipboard(context); Path root=context.getNoBackupFilesDir().toPath();
        if(reopen) {
            check(s.text(null).equals(SAMPLE)); check(s.page(0).rows.get(0).pinned);
            check(!Files.exists(root.resolve("clipboard.zcv"))); s.clear(); return checks;
        }
        s.clear(); s.save(SAMPLE,()->true);
        UUID id=s.page(0).rows.get(0).id; Path file=root.resolve("private-clips/items").resolve(id.toString());
        check(Files.isRegularFile(file)); check(Files.isRegularFile(root.resolve("clip-keys.zcv")));
        byte[] first=Files.readAllBytes(file);
        check(!new String(first,StandardCharsets.UTF_16BE).contains("QA-clipboard")); check(s.text(id).equals(SAMPLE));
        s.pin(id); s.save("second",()->true); s.save(SAMPLE,()->true);
        check(s.page(0).count==2 && s.page(0).rows.get(0).pinned && s.text(null).equals(SAMPLE));
        boolean canceled=false; try { s.save("canceled",()->false); } catch(PrivateClipboard.Problem expected) { canceled=true; }
        check(canceled && s.page(0).count==2);
        List<SystemClipImport.Part> parts=new ArrayList<>();
        for(int i=0;i<235;i++) parts.add(new SystemClipImport.Part("entry-"+i,null));
        s.save(new SystemClipImport.Snapshot(parts,0,false),()->true);
        check(s.page(0).count==237 && s.page(0).rows.size()==PrivateClipboard.PAGE_SIZE);
        check(s.page(192).rows.size()==45 && s.page(99999).offset==192);
        char[] large=new char[1_100_000]; Arrays.fill(large,'墨'); String text=new String(large);
        s.save(text,()->true); check(s.text(null).equals(text));
        s.saveText("QA marked password",true,()->true);
        check(s.page(0).rows.get(1).line.startsWith("••••") && s.text(null).equals("QA marked password"));
        s.save("QA marked password",()->true); check(s.page(0).rows.get(1).line.startsWith("••••"));
        byte[] broken=first.clone(); broken[broken.length-1]^=1; Files.write(file,broken);
        boolean detected=false;try{s.text(id);}catch(PrivateClipboard.Problem expected){detected=true;}check(detected);
        s.save(SAMPLE,()->true); check(s.text(null).equals(SAMPLE) && s.page(0).rows.get(0).pinned);
        s.remove(s.page(0).rows.get(0).id); check(!Files.exists(file)); s.clear();
        check(!Files.exists(root.resolve("clip-keys.zcv")) && !Files.exists(root.resolve("private-clips/index.db")));
        s.save(SAMPLE,()->true); s.pin(s.page(0).rows.get(0).id);
        check(new PrivateClipboard(context).text(null).equals(SAMPLE)); return checks;
    }
}
