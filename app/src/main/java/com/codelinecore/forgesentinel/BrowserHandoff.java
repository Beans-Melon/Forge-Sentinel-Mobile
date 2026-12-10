package com.codelinecore.forgesentinel;

import java.net.URI;

/** Validates handoff destinations and recognizes the official Google sign-in host. */
final class BrowserHandoff {
    private BrowserHandoff() {}

    static URI httpsPage(String url) {
        if (url == null) return null;
        try {
            URI page = DownloadSource.webUrl(url);
            return "https".equalsIgnoreCase(page.getScheme())
                    && (page.getPort() == -1 || page.getPort() == 443) ? page : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    static boolean isGoogleAccountPage(String url) {
        URI page = httpsPage(url);
        return isGoogleAccountHost(page);
    }

    static boolean isGoogleSignIn(String url) {
        URI page = httpsPage(url);
        if (!isGoogleAccountHost(page)) return false;
        String path = page.getPath();
        return path.startsWith("/o/oauth2/") || path.startsWith("/gsi/")
                || path.startsWith("/signin/") || path.startsWith("/v3/signin/")
                || "/v3/signin".equals(path) || "/ServiceLogin".equals(path);
    }

    private static boolean isGoogleAccountHost(URI page) {
        return page != null && "accounts.google.com".equalsIgnoreCase(page.getHost());
    }
}
