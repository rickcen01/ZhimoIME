package dev.zhimo.ime;

import android.content.Context;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Explicitly saved text, newest first. No clock, expiry, automatic eviction or plaintext cache. */
final class PrivateClipboard {
    static final int MAX_ITEMS = 200, MAX_UNITS = 32768, MAX_BYTES = 2 * 1024 * 1024;
    private static PrivateClipboard instance;
    static synchronized PrivateClipboard get(Context context) {
        if (instance == null) instance = new PrivateClipboard(context.getApplicationContext());
        return instance;
    }
    static final class Problem extends Exception { Problem(String message) { super(message); } }
    static final class Preview {
        final UUID id; final String line; final boolean pinned;
        Preview(Item item) {
            id = item.id; pinned = item.pinned;
            int end = Math.min(90, item.text.length());
            if (end < item.text.length() && Character.isHighSurrogate(item.text.charAt(end - 1))) end--;
            line = item.text.substring(0, end).replace('\n', ' ').replace('\r', ' ').replace('\t', ' ')
                    + (end < item.text.length() ? "…" : "");
        }
    }
    private static final class Item {
        final UUID id; final String text; boolean pinned;
        Item(UUID id, String text, boolean pinned) { this.id = id; this.text = text; this.pinned = pinned; }
    }
    private final SealedFile file;
    PrivateClipboard(Context context) {
        file = new SealedFile(context, "clipboard.zcv", "zhimo.clipboard.v1", "Zhimo private clipboard v1", MAX_BYTES);
    }
    private List<Item> read() throws Problem {
        byte[] bytes = null;
        try {
            bytes = file.read();
            List<Item> items = new ArrayList<>();
            if (bytes == null) return items;
            ByteBuffer input = ByteBuffer.wrap(bytes);
            int count = input.getInt(); Set<UUID> ids = new HashSet<>();
            if (count < 0 || count > MAX_ITEMS) throw new IOException();
            for (int i = 0; i < count; i++) {
                UUID id = new UUID(input.getLong(), input.getLong()); byte pin = input.get();
                int length = input.getInt();
                if (pin < 0 || pin > 1 || !ids.add(id) || length <= 0 || length > MAX_UNITS
                        || input.remaining() < length * 2) throw new IOException();
                char[] chars = new char[length]; input.asCharBuffer().get(chars); input.position(input.position() + length * 2);
                items.add(new Item(id, new String(chars), pin == 1)); Arrays.fill(chars, '\0');
            }
            if (input.hasRemaining()) throw new IOException();
            return items;
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            throw new Problem("暂时无法解密，请重试。需要重置时可手动清空。");
        } finally { if (bytes != null) Arrays.fill(bytes, (byte) 0); }
    }
    private void write(List<Item> items) throws Problem {
        if (items.isEmpty()) { clear(); return; }
        int size = 4;
        for (Item item : items) size += 21 + 2 * item.text.length();
        if (size > MAX_BYTES || items.size() > MAX_ITEMS) throw new Problem("私人剪贴板已满，请先删除一些内容");
        ByteBuffer out = ByteBuffer.allocate(size);
        try {
            out.putInt(items.size());
            for (Item item : items) {
                out.putLong(item.id.getMostSignificantBits()).putLong(item.id.getLeastSignificantBits());
                out.put((byte) (item.pinned ? 1 : 0)).putInt(item.text.length());
                out.asCharBuffer().put(item.text); out.position(out.position() + 2 * item.text.length());
            }
            file.writeSnapshot(out.array());
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            throw new Problem("保存失败，请检查本机存储后重试");
        } finally { Arrays.fill(out.array(), (byte) 0); }
    }
    synchronized void save(CharSequence source, BooleanSupplier current) throws Problem {
        if (source == null || source.length() == 0) throw new Problem("请先选中要保存的文字");
        if (source.length() > MAX_UNITS) throw new Problem("单条文字过长，请分段保存");
        String text = source.toString(); // Strip spans and preserve every UTF-16 unit, including whitespace.
        List<Item> items = read(); Item match = null;
        for (Item item : items) if (item.text.equals(text)) { match = item; break; }
        if (match != null) items.remove(match);
        items.add(0, match != null ? match : new Item(UUID.randomUUID(), text, false));
        if (!current.getAsBoolean()) throw new Problem("已取消保存");
        write(items);
    }
    synchronized List<Preview> previews() throws Problem {
        List<Preview> rows = new ArrayList<>();
        for (Item item : read()) rows.add(new Preview(item));
        rows.sort((a, b) -> Boolean.compare(b.pinned, a.pinned)); // stable within each section
        return rows;
    }
    synchronized String text(UUID id) throws Problem {
        for (Item item : read()) if (id == null || id.equals(item.id)) return item.text;
        throw new Problem(id == null ? "私人剪贴板为空" : "这条内容已删除");
    }
    synchronized void pin(UUID id) throws Problem {
        List<Item> items = read();
        for (Item item : items) if (item.id.equals(id)) { item.pinned = !item.pinned; write(items); return; }
    }
    synchronized void remove(UUID id) throws Problem {
        List<Item> items = read(); if (items.removeIf(item -> item.id.equals(id))) write(items);
    }
    synchronized void clear() throws Problem {
        try { file.erase(); } catch (IOException | GeneralSecurityException | RuntimeException e) { throw new Problem("清空失败，请重试"); }
    }
}
