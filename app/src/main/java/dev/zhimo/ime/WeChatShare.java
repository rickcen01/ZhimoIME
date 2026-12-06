package dev.zhimo.ime;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import java.util.EnumSet;
import java.util.List;

/** Public image-share destinations advertised by the installed WeChat client. */
final class WeChatShare {
    static final String PACKAGE = "com.tencent.mm";
    static final String BATCH_COMMAND = "STICKER_WX_BATCH:";
    // WeChat 8.0.80 explicitly limits its external friends share to nine images per request.
    static final int FRIENDS_LIMIT = 9;

    enum Destination {
        FRIENDS("微信发给朋友", "STICKER_WX_FRIENDS:", "com.tencent.mm.ui.tools.ShareImgUI"),
        PHOTO_ACCOUNT("微信贴图号", "STICKER_WX_PHOTO:", "com.tencent.mm.ui.tools.ShareToBizPhotoAccountUI");

        final String label;
        final String command;
        final ComponentName component;
        Destination(String label, String command, String activityName) {
            this.label = label;
            this.command = command;
            this.component = new ComponentName(PACKAGE, activityName);
        }
    }

    static EnumSet<Destination> available(Context context, String mime) {
        return available(context, Intent.ACTION_SEND, mime);
    }

    static boolean supportsBatch(Context context) {
        return available(context, Intent.ACTION_SEND_MULTIPLE, "image/*").contains(Destination.FRIENDS);
    }

    private static EnumSet<Destination> available(Context context, String action, String mime) {
        EnumSet<Destination> result = EnumSet.noneOf(Destination.class);
        Intent probe = new Intent(action).setPackage(PACKAGE).setType(mime);
        for (ResolveInfo match : context.getPackageManager().queryIntentActivities(probe, PackageManager.MATCH_DEFAULT_ONLY)) {
            ActivityInfo activity = match.activityInfo;
            if (activity == null || !activity.exported || !PACKAGE.equals(activity.packageName)) continue;
            if (activity.permission != null && context.checkSelfPermission(activity.permission) != PackageManager.PERMISSION_GRANTED) continue;
            for (Destination destination : Destination.values()) {
                if (destination.component.getClassName().equals(activity.name)) result.add(destination);
            }
        }
        return result;
    }

    static boolean open(Context context, StickerLibrary.Item item, Destination destination) {
        return open(context, MediaSend.shareIntent(item.uri(), item.mime, item.name), destination);
    }

    static boolean openFriends(Context context, List<StickerLibrary.Item> items) {
        if (items.isEmpty() || items.size() > FRIENDS_LIMIT) return false;
        if (items.size() == 1) return open(context, items.get(0), Destination.FRIENDS);
        return open(context, MediaSend.shareImages(items), Destination.FRIENDS);
    }

    private static boolean open(Context context, Intent send, Destination destination) {
        if (!available(context, send.getAction(), send.getType()).contains(destination)) return false;
        send.setComponent(destination.component);
        if (!(context instanceof Activity)) send.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(send);
            return true;
        } catch (ActivityNotFoundException | SecurityException noLongerAvailable) {
            return false;
        }
    }
}
