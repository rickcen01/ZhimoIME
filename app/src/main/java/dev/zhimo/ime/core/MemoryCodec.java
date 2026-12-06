package dev.zhimo.ime.core;

import java.io.*;
import java.util.*;

/** Reads v1–v3 snapshots for migration. New storage calls this codec for a single encrypted row. */
public final class MemoryCodec {
    public static final int LEGACY_MAX_ENTRIES = 2000;
    public static final int LEGACY_MAX_BYTES = 8 * 1024 * 1024;
    private MemoryCodec() {}
    public static byte[] encode(List<MemoryEntry> entries) throws IOException {
        if (entries.size() > LEGACY_MAX_ENTRIES) throw new IOException("Too many entries in legacy snapshot");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeInt(0x5a4d0003); out.writeInt(entries.size());
            for (MemoryEntry e : entries) {
                validate(e);
                out.writeUTF(e.id); out.writeUTF(e.code); out.writeUTF(e.text); out.writeUTF(e.scope);
                out.writeInt(e.uses); out.writeLong(e.updated); out.writeBoolean(e.manual); out.writeBoolean(e.pinned);
                out.writeInt(e.selectedUses); out.writeInt(e.aliases.size());
                for (String alias : e.aliases) out.writeUTF(alias);
                out.writeBoolean(e.rejected);
            }
        }
        return bytes.toByteArray();
    }
    public static List<MemoryEntry> decode(byte[] bytes) throws IOException {
        if (bytes.length > LEGACY_MAX_BYTES) throw new IOException("Memory snapshot too large");
        List<MemoryEntry> entries = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            int version = in.readInt();
            if (version < 0x5a4d0001 || version > 0x5a4d0003) throw new IOException("Unsupported memory format");
            int count = in.readInt();
            if (count < 0 || count > LEGACY_MAX_ENTRIES) throw new IOException("Invalid snapshot count");
            for (int i = 0; i < count; i++) {
                MemoryEntry e = new MemoryEntry(in.readUTF(), in.readUTF(), in.readUTF(), in.readUTF(),
                        in.readInt(), in.readLong(), in.readBoolean(), in.readBoolean());
                if (version >= 0x5a4d0002) {
                    int selected = in.readInt(), n = in.readInt();
                    if (n < 0 || n > 8) throw new IOException("Invalid aliases");
                    List<String> aliases = new ArrayList<>();
                    for (int j = 0; j < n; j++) aliases.add(in.readUTF());
                    e = new MemoryEntry(e.id, e.code, e.text, e.scope, e.uses, e.updated, e.manual, e.pinned, selected, aliases,
                            version == 0x5a4d0003 && in.readBoolean());
                }
                validate(e);
                if (!ids.add(e.id)) throw new IOException("Duplicate entry");
                entries.add(e);
            }
            if (in.available() != 0) throw new IOException("Trailing memory data");
        }
        return entries;
    }
    private static void validate(MemoryEntry e) throws IOException {
        if (e.id.length() > 64 || e.id.isEmpty() || !e.code.matches("[a-z2-9']{1,80}")
                || e.text.isEmpty() || e.text.length() > 400 || e.scope.length() > 256
                || e.scope.isEmpty() || e.uses < 0 || e.uses > 1000 || e.updated < 0
                || e.selectedUses < 0 || e.selectedUses > e.uses || e.aliases.size() > 8
                || (e.rejected && (e.manual || e.pinned || e.uses != 0 || !e.aliases.isEmpty()))
                || (!e.manual && e.scope.equals("*"))) throw new IOException("Invalid memory entry");
        for (String alias : e.aliases) if (!alias.matches("[a-z2-9']{1,80}")) throw new IOException("Invalid alias");
    }
}
