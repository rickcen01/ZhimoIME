package dev.zhimo.hotwords;

import android.content.Context;
import android.content.pm.*;
import android.os.Build;
import java.io.*;
import java.util.Arrays;
import java.util.HashSet;

final class SoftwareInstaller {
    private static Signature[] signers(PackageInfo info) {
        if (Build.VERSION.SDK_INT >= 28) return info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners();
        return info.signatures;
    }

    static int stage(Context context, SoftwareRelease release, SoftwareRelease.Item item, File apk) throws Exception {
        PackageManager pm = context.getPackageManager();
        int flags = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        PackageInfo archive = pm.getPackageArchiveInfo(apk.getPath(), flags);
        PackageInfo installed = pm.getPackageInfo(item.pkg, flags);
        if (archive == null || !item.pkg.equals(archive.packageName) || !release.version.equals(archive.versionName)
                || SoftwareRelease.code(archive) != release.code || SoftwareRelease.code(installed) >= release.code)
            throw new IOException("安装包名称或版本与待更新应用不符");
        Signature[] actual = signers(archive), expected = signers(installed);
        if (pm.checkSignatures(item.pkg, context.getPackageName()) != PackageManager.SIGNATURE_MATCH
                || actual == null || expected == null || actual.length == 0
                || !new HashSet<>(Arrays.asList(actual)).equals(new HashSet<>(Arrays.asList(expected))))
            throw new IOException("安装包签名与已安装的知墨不一致");

        PackageInstaller installer = pm.getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(item.pkg);
        params.setSize(item.size);
        if (Build.VERSION.SDK_INT >= 31)
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
        int id = installer.createSession(params);
        try (PackageInstaller.Session session = installer.openSession(id);
             InputStream in = new FileInputStream(apk);
             OutputStream out = session.openWrite("base.apk", 0, item.size)) {
            byte[] buffer = new byte[65536];
            for (int n; (n = in.read(buffer)) != -1;) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                out.write(buffer, 0, n);
            }
            session.fsync(out);
        } catch (Exception e) {
            installer.abandonSession(id);
            throw e;
        }
        return id;
    }
}
