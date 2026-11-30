package dev.zhimo.ime;

import android.content.*;
import android.content.pm.PackageInfo;
import android.os.Build;

public final class SoftwareVersionReceiver extends BroadcastReceiver {
    static final String PREFS = "public-release";
    @Override public void onReceive(Context context, Intent intent) {
        if (!"dev.zhimo.ime.SOFTWARE_VERSION".equals(intent.getAction())) return;
        long code = intent.getLongExtra("versionCode", 0);
        String name = intent.getStringExtra("versionName");
        if (code <= 0 || name == null || name.length() > 64 || !name.matches("[0-9A-Za-z.-]+")) return;
        SharedPreferences prefs = context.getSharedPreferences(PREFS, 0);
        if (code >= prefs.getLong("code", 0)) prefs.edit().putLong("code", code).putString("name", name).apply();
    }
    static long code(PackageInfo info) {
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }
}
