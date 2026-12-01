package dev.zhimo.hotwords;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.IOException;
import java.net.URL;

/** The selected source controls both metadata and APK requests, including scheduled checks. */
enum UpdateSource {
    AUTO("自动（优先 GitLab）"), GITLAB("GitLab"), GITHUB("GitHub");

    static final String GITLAB_FILES = "https://gitlab.com/api/v4/projects/rickcen01%2FZhimoIME/repository/files/";
    static final String GITHUB_INDEX = "https://raw.githubusercontent.com/rickcen01/ZhimoIME/main/updates/android-single.json";
    static final String GITHUB_DOWNLOAD = "https://github.com/rickcen01/ZhimoIME/releases/download/";
    final String label;

    UpdateSource(String label) { this.label = label; }

    static UpdateSource selected(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(SoftwareRelease.PREFS, 0);
        try { return valueOf(prefs.getString("source", AUTO.name())); }
        catch (IllegalArgumentException unknown) { return AUTO; }
    }

    void select(Context context) {
        context.getSharedPreferences(SoftwareRelease.PREFS, 0).edit().putString("source", name()).apply();
    }

    UpdateSource[] order(UpdateSource first) {
        if (this != AUTO) return new UpdateSource[]{this};
        if (first == GITHUB) return new UpdateSource[]{GITHUB, GITLAB};
        return new UpdateSource[]{GITLAB, GITHUB};
    }

    URL index() throws IOException {
        if (this == GITLAB) return new URL(GITLAB_FILES + "updates%2Fandroid-single.json/raw?ref=main");
        if (this == GITHUB) return new URL(GITHUB_INDEX);
        throw new IOException("请选择具体更新来源");
    }

    URL apk(String version, String filename) throws IOException {
        if (this == GITLAB) return new URL(GITLAB_FILES + filename + "/raw?ref=android-v" + version);
        if (this == GITHUB) return new URL(GITHUB_DOWNLOAD + "v" + version + "/" + filename);
        throw new IOException("请选择具体更新来源");
    }

    boolean permits(URL url) {
        if (!"https".equals(url.getProtocol()) || url.getUserInfo() != null
                || (url.getPort() != -1 && url.getPort() != 443)) return false;
        String host = url.getHost();
        if (this == GITLAB) return "gitlab.com".equals(host);
        return this == GITHUB && ("raw.githubusercontent.com".equals(host) || "github.com".equals(host)
                || "release-assets.githubusercontent.com".equals(host) || "objects.githubusercontent.com".equals(host)
                || "github-releases.githubusercontent.com".equals(host));
    }
}
