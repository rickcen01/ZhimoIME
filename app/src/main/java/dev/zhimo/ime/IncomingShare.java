package dev.zhimo.ime;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Reads the standard share envelope. Never coerces a URI to text or opens a nested intent. */
final class IncomingShare {
    final LinkedHashMap<Uri, Boolean> files = new LinkedHashMap<>();
    final Set<String> texts = new LinkedHashSet<>(), html = new LinkedHashSet<>(), links = new LinkedHashSet<>();
    private static final Pattern WEB_LINK = Pattern.compile("https?://[^\\s\\p{Z}<>、，。；！？“”\"']+", Pattern.CASE_INSENSITIVE);
    private final Set<String> carriers = new LinkedHashSet<>(), types = new LinkedHashSet<>();
    private static final Set<String> STANDARD = new HashSet<>(Arrays.asList(Intent.EXTRA_STREAM,
            Intent.EXTRA_TEXT, Intent.EXTRA_HTML_TEXT, Intent.EXTRA_SUBJECT, Intent.EXTRA_TITLE));
    final boolean readFlag;
    final String action, declared;
    int customFields;
    boolean sensitive, embeddedLink, nested, malformed, unsupportedUri;

    static boolean accepts(Intent intent) {
        return Intent.ACTION_SEND.equals(intent.getAction()) || Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())
                || (Intent.ACTION_VIEW.equals(intent.getAction()) && "content".equals(intent.getScheme()));
    }

    IncomingShare(Intent intent) {
        readFlag = (intent.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0;
        action = Intent.ACTION_VIEW.equals(intent.getAction()) ? "VIEW"
                : Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction()) ? "SEND_MULTIPLE" : "SEND";
        declared = mime(intent.getType());
        try {
            if (intent.getData() != null) {
                carriers.add("Intent.data");
                uri(intent.getData(), true);
            }
            ClipData clip = intent.getClipData();
            if (clip != null) {
                carriers.add("ClipData");
                ClipDescription d = clip.getDescription();
                sensitive = d.getExtras() != null && d.getExtras().getBoolean("android.content.extra.IS_SENSITIVE", false);
                for (int i = 0; i < d.getMimeTypeCount() && types.size() < 6; i++) types.add(mime(d.getMimeType(i)));
                for (int i = 0; i < clip.getItemCount(); i++) {
                    ClipData.Item item = clip.getItemAt(i);
                    uri(item.getUri(), true);
                    addText(item.getText(), false);
                    addText(item.getHtmlText(), true);
                    nested |= item.getIntent() != null;
                }
            }
            Bundle extras = intent.getExtras();
            if (extras != null) {
                for (String key : extras.keySet()) if (!STANDARD.contains(key)) customFields++;
                read(extras, Intent.EXTRA_STREAM);
                read(extras, Intent.EXTRA_TEXT);
                read(extras, Intent.EXTRA_HTML_TEXT);
                read(extras, Intent.EXTRA_SUBJECT);
                if (files.isEmpty() && values().isEmpty()) read(extras, Intent.EXTRA_TITLE);
            }
        } catch (RuntimeException badEnvelope) {
            malformed = true;
            sensitive = true;
        }
    }
    private static String mime(String raw) {
        if (raw == null) return "未声明";
        return raw.length() <= 96 && raw.matches("[A-Za-z0-9!#$&^_.+*%-]+/[A-Za-z0-9!#$&^_.+*%-]+")
                ? raw.toLowerCase(Locale.ROOT) : "非标准";
    }
    private void read(Bundle extras, String key) {
        if (!extras.containsKey(key)) return;
        carriers.add(key.substring(key.lastIndexOf('.') + 1));
        Object value = extras.get(key);
        if (value instanceof List<?>) for (Object item : (List<?>)value) extra(key, item);
        else if (value instanceof Object[]) for (Object item : (Object[])value) extra(key, item);
        else extra(key, value);
    }
    private void extra(String key, Object item) {
        if (item == null) return;
        if (Intent.EXTRA_STREAM.equals(key) && item instanceof Uri) uri((Uri)item, false);
        else if (!Intent.EXTRA_STREAM.equals(key) && item instanceof CharSequence)
            addText((CharSequence)item, Intent.EXTRA_HTML_TEXT.equals(key));
        else malformed = true;
    }
    private void uri(Uri uri, boolean inGrantEnvelope) {
        if (uri == null) return;
        if ("content".equals(uri.getScheme()) && uri.getAuthority() != null && uri.getUserInfo() == null)
            files.put(uri, inGrantEnvelope || Boolean.TRUE.equals(files.get(uri)));
        else if ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
            addText(uri.toString(), false);
        else unsupportedUri = true;
    }
    private void addText(CharSequence value, boolean rich) {
        if (value == null || value.length() == 0) return;
        String s = value.toString();
        if (!rich && WEB_LINK.matcher(s).matches()) links.add(s);
        else {
            if (rich) html.add(s); else texts.add(s);
            embeddedLink |= WEB_LINK.matcher(s).find();
        }
    }
    List<String> values() {
        Set<String> all = new LinkedHashSet<>(texts);
        all.addAll(links);
        all.addAll(html);
        return new ArrayList<>(all);
    }
    boolean mayContainImage() {
        for (String text : texts) {
            String value = text.trim();
            if (value.regionMatches(true, 0, "data:image/", 0, 11) || value.startsWith("R0lG")
                    || value.startsWith("UklG") || value.startsWith("iVBOR") || value.startsWith("/9j/")) return true;
        }
        for (String markup : html) if (markup.toLowerCase(Locale.ROOT).contains("data:image/")) return true;
        return false;
    }
    boolean imageOnlyOffer() {
        return !action.equals("VIEW") && !sensitive && !malformed && !unsupportedUri && !nested && !files.isEmpty()
                && values().isEmpty() && (declared.startsWith("image/") || declared.equals("application/octet-stream"));
    }
    String description() {
        StringBuilder b = new StringBuilder(action).append(" · ").append(declared);
        if (!types.isEmpty()) b.append("\nClipData 格式　").append(String.join("、", types));
        b.append("\n传递方式　").append(carriers.isEmpty() ? "未提供标准字段" : String.join("、", carriers));
        b.append("\n文件 ").append(files.size()).append(" · 文字 ").append(texts.size())
                .append(" · 网页链接 ").append(links.size()).append(" · HTML ").append(html.size());
        if (!files.isEmpty()) b.append("\n临时读取标记　").append(readFlag ? "有" : "无");
        if (embeddedLink) b.append("\n正文或 HTML 中含网页链接");
        if (customFields > 0) b.append("\n含来源自定义字段 ").append(customFields).append(" 项");
        if (nested) b.append("\n含应用内部操作");
        if (unsupportedUri) b.append("\n含不能作为共享文件读取的地址");
        if (malformed) b.append("\n部分字段格式异常");
        return b.toString();
    }
}
