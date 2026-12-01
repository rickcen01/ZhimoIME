package dev.zhimo.hotwords;

import java.net.URL;

/** Exercise the production redirect policy, which the local HTTP installation test replaces. */
public final class UpdateSourceChecks {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    public static String run() throws Exception {
        UpdateSource lab = UpdateSource.GITLAB;
        UpdateSource hub = UpdateSource.GITHUB;
        check(lab.permits(lab.index()) && lab.permits(lab.apk("1.2.3", "ZhimoIME-1.2.3.apk")), "GitLab endpoints");
        check(hub.permits(hub.index()) && hub.permits(hub.apk("1.2.3", "ZhimoIME-1.2.3.apk")), "GitHub endpoints");
        check(!lab.permits(hub.index()) && !hub.permits(lab.index()), "cross-platform redirect");
        check(hub.permits(new URL("https://release-assets.githubusercontent.com/file")), "GitHub asset CDN");
        String[] refused = {"http://gitlab.com/file", "https://gitlab.com:8443/file",
                "https://user@gitlab.com/file", "https://gitlab.com.example.invalid/file"};
        for (String address : refused) check(!lab.permits(new URL(address)), address);
        return "PASS production HTTPS endpoints and allowed redirects for both sources";
    }
}
