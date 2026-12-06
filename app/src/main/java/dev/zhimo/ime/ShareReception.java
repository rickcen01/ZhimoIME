package dev.zhimo.ime;

import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.net.Uri;
import android.os.Process;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/** One Android share session. Only a redacted, replaceable receipt outlives this activity. */
final class ShareReception {
    private final StickerActivity host;
    private final IncomingShare share;
    private final Predicate<Uri> callerRead;
    private final List<Uri> pendingFiles;
    private final List<String> pendingTexts;
    private final Set<String> formats = new LinkedHashSet<>();
    private final String id = UUID.randomUUID().toString();
    private final String receivedAt = java.text.DateFormat.getDateTimeInstance(
            java.text.DateFormat.SHORT, java.text.DateFormat.MEDIUM).format(new java.util.Date());
    private int added, duplicates, privateFiles, privateTexts;

    ShareReception(StickerActivity host, IncomingShare share, Predicate<Uri> callerRead) {
        this.host = host;
        this.share = share;
        this.callerRead = callerRead;
        pendingFiles = new ArrayList<>(share.files.keySet());
        pendingTexts = share.values();
    }
    @android.annotation.TargetApi(35)
    static Predicate<Uri> callerRead(StickerActivity host, boolean redelivered) {
        android.app.ComponentCaller caller = redelivered ? host.getCurrentCaller() : host.getInitialCaller();
        return uri -> {
            try {
                return caller != null && caller.checkContentUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        == PackageManager.PERMISSION_GRANTED;
            } catch (IllegalArgumentException | SecurityException unavailable) { return false; }
        };
    }
    private static boolean unlocked(Context context) {
        KeyguardManager lock = context.getSystemService(KeyguardManager.class);
        return lock != null && !lock.isKeyguardLocked() && !new Prefs(context).incognito();
    }
    private boolean permitted() {
        return !host.isDestroyed() && !host.isFinishing() && unlocked(host);
    }
    private static SharedPreferences receipts(Context context) {
        return context.getSharedPreferences("recent-forward", Context.MODE_PRIVATE);
    }
    private void record(String result, boolean first) {
        if (share.sensitive || !permitted()) return;
        SharedPreferences prefs = receipts(host);
        synchronized (ShareReception.class) {
            if (first || id.equals(prefs.getString("id", ""))) {
                String types = formats.isEmpty() ? "" : "\n文件格式　" + String.join("、", formats);
                prefs.edit().putString("id", id).putString("report", receivedAt + "\n" + share.description() + types + "\n" + result).apply();
            }
        }
    }
    static void showRecent(StickerActivity host) {
        if (!unlocked(host)) { host.notice("解锁并关闭隐身后可查看转发诊断"); return; }
        SharedPreferences prefs = receipts(host);
        String viewedId = prefs.getString("id", "");
        String report = prefs.getString("report", "");
        TextView body = Ui.text(host, report.isEmpty()
                ? "暂无转发记录。在来源应用的系统分享面板选择「存入知墨」后，可在这里查看传来的格式。" : report, 15, Ui.INK, false);
        int pad = Ui.dp(host, 20);
        body.setPadding(pad, pad / 2, pad, pad / 2);
        body.setTextIsSelectable(true);
        ScrollView scroll = new ScrollView(host);
        scroll.addView(body);
        AlertDialog.Builder dialog = new AlertDialog.Builder(host).setTitle("最近一次转发").setView(scroll)
                .setPositiveButton("完成", null);
        if (!report.isEmpty()) dialog.setNeutralButton("清除", (d, w) -> {
            synchronized (ShareReception.class) {
                if (viewedId.equals(prefs.getString("id", ""))) prefs.edit().clear().apply();
            }
        });
        dialog.show();
    }
    void open() {
        if (!permitted()) { host.notice("解锁设备并关闭隐身后可接收转发"); host.closeIncoming(true); return; }
        if (pendingFiles.isEmpty() && pendingTexts.isEmpty()) {
            String result = "来源没有交出可保存的文件或文字";
            record(result, true);
            new AlertDialog.Builder(host).setTitle("转发内容").setMessage(share.description() + "\n\n" + result)
                    .setPositiveButton("完成", (d,w) -> host.closeIncoming(true)).setOnCancelListener(d -> host.closeIncoming(true)).show();
            return;
        }
        record("已收到，等待收存", true);
        if (share.imageOnlyOffer() && share.readFlag && new Prefs(host).autoStickerCapture()) save(false, true);
        else prompt("");
    }
    private void prompt(String lastResult) {
        if (!permitted()) { host.closeIncoming(true); return; }
        boolean files = !pendingFiles.isEmpty() || share.mayContainImage();
        String detail = share.sensitive ? "此分享只可手动加密私存。"
                : files ? "图片原文件存入表情库，其他文件和文字加密存入私人剪贴板。"
                : "加密存入本机私人剪贴板，列表隐藏正文。";
        AlertDialog.Builder dialog = new AlertDialog.Builder(host).setTitle("存入知墨")
                .setMessage(share.description() + "\n\n" + detail + (lastResult.isEmpty() ? "" : "\n" + lastResult))
                .setPositiveButton(files ? "保存" : pendingTexts.size() == 1 && share.texts.size() == 1 ? "保存选中文字" : "保存到私人剪贴板",
                        (d,w) -> save(share.sensitive, false))
                .setNegativeButton("取消", (d,w) -> cancel(lastResult)).setOnCancelListener(d -> cancel(lastResult));
        if (files && !share.sensitive) dialog.setNeutralButton("全部私存", (d,w) -> save(true, false));
        dialog.show();
    }
    private void cancel(String lastResult) {
        record(lastResult.isEmpty() ? "已取消收存" : lastResult + "\n已结束本次收存", false);
        host.closeIncoming(true);
    }
    private boolean mayRead(Uri uri) throws IOException {
        MediaUris.external(host, uri);
        // API 35 can check the sender's access to this exact launch URI, including an EXTRA_STREAM.
        if (callerRead != null) return callerRead.test(uri);
        if (!share.readFlag || !Boolean.TRUE.equals(share.files.get(uri))) return false;
        if (host.checkUriPermission(uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        == PackageManager.PERMISSION_GRANTED) return true;
        // A public provider can omit grants. Never substitute Zhimo's storage or persisted SAF permissions.
        ProviderInfo p = host.getPackageManager().resolveContentProvider(uri.getAuthority(), 0);
        return p != null && p.exported && p.applicationInfo.uid != Process.myUid() && p.readPermission == null
                && (p.applicationInfo.flags & (android.content.pm.ApplicationInfo.FLAG_SYSTEM
                        | android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) == 0
                && (p.pathPermissions == null || p.pathPermissions.length == 0);
    }
    private static String headerType(byte[] b, int n) {
        if (StickerFileFormat.supportedHeader(b,n)) {
            if (b[0] == 'G') return "image/gif";
            if (b[0] == 'R') return "image/webp";
            return b[0] == (byte)0xff ? "image/jpeg" : "image/png";
        }
        if (n >= 5 && b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F' && b[4] == '-') return "application/pdf";
        return "";
    }
    private void store(InputStream stream, String name, String type, boolean sticker) throws Exception {
        if (formats.size() < 8) formats.add(type);
        if (sticker) {
            // Choosing Zhimo is an explicit import, including when the confirmation is skipped.
            int count = StickerLibrary.get(host).importShared(stream, name, false, this::permitted);
            if (count > 0) added++; else duplicates++;
        } else {
            PrivateClipboard.get(host).saveSharedFile(stream, type, name, this::permitted);
            privateFiles++;
        }
    }
    private boolean file(Uri uri, boolean forcePrivate, boolean automatic) throws Exception {
        String name = MediaUris.name(host, uri, "附件");
        try (InputStream source = host.getContentResolver().openInputStream(uri)) {
            if (source == null) throw new IOException();
            BufferedInputStream stream = new BufferedInputStream(source);
            byte[] header = new byte[StickerFileFormat.HEADER_BYTES];
            stream.mark(header.length);
            int n = 0, next;
            while (n < header.length && (next = stream.read()) != -1) header[n++] = (byte)next;
            stream.reset();
            String type = headerType(header, n);
            boolean sticker = type.startsWith("image/");
            if (type.isEmpty()) {
                type = MediaUris.type(host, uri);
                if (type.equals("application/octet-stream") && share.files.size() == 1
                        && share.declared.contains("/") && !share.declared.contains("*")) type = share.declared;
            }
            if (automatic && !sticker) return false;
            store(stream, name, type, sticker && !forcePrivate);
            return true;
        }
    }
    private void save(boolean forcePrivate, boolean automatic) {
        host.work(() -> {
            int denied = 0, failed = 0, deferred = 0;
            for (Uri uri : new ArrayList<>(pendingFiles)) {
                if (!permitted()) break;
                try {
                    if (!mayRead(uri)) { denied++; continue; }
                    if (file(uri, forcePrivate, automatic)) pendingFiles.remove(uri); else deferred++;
                } catch (SecurityException e) { denied++; }
                catch (Exception e) { failed++; }
            }
            ClipboardImages inline = new ClipboardImages();
            for (String text : new ArrayList<>(pendingTexts)) {
                if (!permitted()) break;
                try {
                    PrivateClipboard.get(host).saveText(text, true, this::permitted);
                    ClipboardImages.Contents contents = share.html.contains(text) ? inline.read(null, text) : inline.read(text, null);
                    try {
                        for (ClipboardImages.Image image : contents.images) {
                            store(new ByteArrayInputStream(image.bytes), "转发表情." + StickerLibrary.extension(image.mime),
                                    image.mime, !forcePrivate);
                        }
                    } finally {
                        for (ClipboardImages.Image image : contents.images) Arrays.fill(image.bytes, (byte)0);
                    }
                    privateTexts++;
                    pendingTexts.remove(text);
                } catch (Exception unavailable) { failed++; }
            }
            boolean complete = pendingFiles.isEmpty() && pendingTexts.isEmpty();
            String result = "表情新增 " + added + " · 已有或略过 " + duplicates + " · 文件私存 " + privateFiles + " · 文字私存 " + privateTexts
                    + (denied > 0 ? "\n未获文件读取权限 " + denied + "，请从来源选择分享文件或原图。" : "")
                    + (failed > 0 ? "\n读取或保存失败 " + failed + (forcePrivate ? "，请检查原文件和本机存储。" : "，可尝试全部私存。") : "")
                    + (deferred > 0 ? "\n有 " + deferred + " 个其他格式文件待确认私存" : "");
            record(result, false);
            host.runOnUiThread(() -> {
                if (!permitted()) { host.closeIncoming(true); return; }
                if (complete) host.incomingSaved(result, automatic || added + duplicates == 0);
                else prompt(result);
            });
            return result;
        });
    }
}
