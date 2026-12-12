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
    void verifyClearRace(Context context) throws Exception {
        android.content.ClipboardManager manager = context.getSystemService(android.content.ClipboardManager.class);
        SystemClipImport importer = new SystemClipImport(context);
        PrivateClipboard vault = PrivateClipboard.get(context);
        manager.setPrimaryClip(android.content.ClipData.newPlainText("QA", "first"));
        SystemClipImport.Snapshot first = importer.snapshot();
        vault.save(first, () -> true);
        manager.setPrimaryClip(android.content.ClipData.newPlainText("QA", "next"));
        SystemClipImport.Snapshot next = importer.snapshot();
        importer.clearIfCurrent(first);
        check(importer.snapshot().parts.equals(next.parts));
        // Even identical clock stamps cannot authorize clearing different text.
        importer.clearIfCurrent(new SystemClipImport.Snapshot(first.parts, next.timestamp, first.sensitive));
        check(importer.snapshot().parts.equals(next.parts));
        vault.save(next, () -> true);
        importer.clearIfCurrent(next, () -> false);
        check(importer.snapshot().parts.equals(next.parts));
        android.os.SystemClock.sleep(5);
        importer.clearIfCurrent(next, () -> {
            manager.setPrimaryClip(android.content.ClipData.newPlainText("QA", "arrived during clear"));
            return true;
        });
        SystemClipImport.Snapshot during = importer.snapshot();
        check("arrived during clear".equals(during.parts.get(0).text));
        vault.save(during, () -> true);
        importer.clearIfCurrent(during);
        android.content.ClipData last = manager.getPrimaryClip();
        check(last == null || "".contentEquals(last.getItemAt(0).getText()));
        check("arrived during clear".equals(vault.text(null)));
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
        check(s.page(0,false).rows.get(0).line.startsWith("••••") && s.page(0).rows.get(0).pinned);
        SystemClipImport.Snapshot plain = new SystemClipImport.Snapshot(java.util.Collections.singletonList(
                new SystemClipImport.Part("QA manual import",null)), 53, false);
        check(plain.forStorage(true).sensitive && !plain.sensitive && plain.forStorage(false) == plain);
        check(plain.forStorage(true).forStorage(false).sensitive);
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
