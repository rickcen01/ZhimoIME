package dev.zhimo.ime;

import android.app.Instrumentation;
import android.os.Bundle;
import java.lang.reflect.*;
import java.util.*;

/** Uses only APIs present in alpha02; runs before and after an actual APK update. */
public final class UpgradeInstrumentation extends Instrumentation {
    private String mode;
    @Override public void onCreate(Bundle args) { super.onCreate(args); mode = args.getString("mode", "verify"); start(); }
    @Override public void onStart() {
        Bundle report = new Bundle();
        try {
            if (mode.startsWith("capacity-")) {
                String message;
                switch (mode) {
                    case "capacity-seed": message=MemoryCapacityChecks.seed(getTargetContext()); break;
                    case "capacity-grow": message=MemoryCapacityChecks.grow(getTargetContext()); break;
                    case "capacity-ui": message=MemoryCapacityChecks.ui(this); break;
                    case "capacity-verify": message=MemoryCapacityChecks.verify(getTargetContext()); break;
                    case "capacity-recovery": message=MemoryCapacityChecks.recovery(getTargetContext()); break;
                    default: throw new IllegalArgumentException(mode);
                }
                report.putString("stream",message); finish(-1,report); return;
            }
            Class<?> cls = Class.forName("dev.zhimo.ime.MemoryVault");
            Object vault = call(cls, null, "get", new Class<?>[]{android.content.Context.class}, getTargetContext());
            if (mode.equals("seed")) {
                require((Boolean) call(cls, vault, "clear", new Class<?>[]{}), "clear old fixture");
                require((Boolean) call(cls, vault, "add", new Class<?>[]{String.class,String.class,String.class}, "zhimo", "知墨升级保留", "*"), "old version adds phrase");
                call(cls, vault, "learn", new Class<?>[]{String.class,String.class,String.class,long.class}, "beijing", "北京", "upgrade.fixture", (Long) call(cls, vault, "generation", new Class<?>[]{}));
                call(cls, vault, "learn", new Class<?>[]{String.class,String.class,String.class,String.class,long.class,boolean.class},
                        "bei'jing","beijign","北京","upgrade.fixture",(Long)call(cls,vault,"generation",new Class<?>[]{}),true);
            }
            List<?> entries = mode.equals("seed") ? (List<?>) call(cls, vault, "snapshot", new Class<?>[]{})
                    : MemoryFixtures.all((MemoryVault)vault);
            require(entries.size() == 2, "both records survive");
            Object manual = null, auto = null;
            for (Object e : entries) { if ((Boolean) field(e,"manual")) manual = e; else auto = e; }
            require(manual != null && auto != null, "manual and automatic records exist");
            require(field(manual,"text").equals("知墨升级保留") && field(manual,"scope").equals("*") && (Boolean) field(manual,"pinned"), "manual content and pin survive");
            require(field(auto,"text").equals("北京") && field(auto,"scope").equals("upgrade.fixture") && (Integer) field(auto,"uses") == 2, "automatic content, app scope and frequency survive");
            if (!mode.equals("seed")) {
                require((Integer) field(auto,"selectedUses") == 1 && ((List<?>) field(auto,"aliases")).contains("beijign"), "v2 explicit correction and original alias survive");
                String id = (String) field(auto,"id");
                call(cls, vault, "recordUse", new Class<?>[]{String.class,long.class}, id, (Long) call(cls, vault, "generation", new Class<?>[]{}));
                MemoryFixtures.restart();
                vault = call(cls, null, "get", new Class<?>[]{android.content.Context.class}, getTargetContext());
                entries = MemoryFixtures.all((MemoryVault)vault);
                boolean updated = false;
                for (Object e : entries) if (field(e,"id").equals(id)) updated = (Integer) field(e,"uses") == 3;
                require(entries.size() == 2 && updated, "upgraded vault writes and reloads encrypted rows");
            }
            report.putString("stream", "PASS actual APK upgrade " + mode + ": encrypted memory and preferences preserved\n"); finish(-1, report);
        } catch (Throwable error) { report.putString("stream", "FAIL " + android.util.Log.getStackTraceString(error) + "\n"); finish(1, report); }
    }
    private static Object call(Class<?> cls, Object target, String name, Class<?>[] types, Object... args) throws Exception {
        Method method = cls.getDeclaredMethod(name, types); method.setAccessible(true); return method.invoke(target, args);
    }
    private static Object field(Object target, String name) throws Exception { return target.getClass().getField(name).get(target); }
    private static void require(boolean ok, String name) { if (!ok) throw new AssertionError(name); }
}
