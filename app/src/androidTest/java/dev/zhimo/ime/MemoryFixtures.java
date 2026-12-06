package dev.zhimo.ime;

import android.content.Context;
import dev.zhimo.ime.core.MemoryCodec;
import dev.zhimo.ime.core.MemoryEntry;
import java.lang.reflect.Field;
import java.util.*;

final class MemoryFixtures {
    static List<MemoryEntry> all(MemoryVault vault) {
        List<MemoryEntry> result = new ArrayList<>();
        MemoryDatabase.Position next = null;
        do {
            MemoryDatabase.Page page = vault.page("",next,() -> true);
            result.addAll(page.rows);
            next = page.next;
        } while (next != null);
        return result;
    }
    static void restart() throws Exception {
        Field singleton = MemoryVault.class.getDeclaredField("instance");
        singleton.setAccessible(true);
        MemoryVault vault = (MemoryVault)singleton.get(null);
        if (vault != null) {
            Field store = MemoryVault.class.getDeclaredField("store");
            store.setAccessible(true);
            MemoryDatabase data = (MemoryDatabase)store.get(vault);
            if (data != null) data.db.close();
        }
        singleton.set(null,null);
    }
    static void writeLegacy(Context c, List<MemoryEntry> entries) throws Exception {
        byte[] bytes = MemoryCodec.encode(entries);
        try {
            new SealedFile(c, "memory.zmv", "zhimo.memory.v1", "Zhimo memory version 1",
                    MemoryCodec.LEGACY_MAX_BYTES).writeLegacy(bytes);
        } finally { Arrays.fill(bytes,(byte)0); }
    }
}
