package com.codelinecore.forgesentinel;

import java.net.URI;
import java.util.Locale;

final class DownloadSource {
    private DownloadSource() {}

    static URI webUrl(String value) {
        URI uri = URI.create(value);
        String scheme = uri.getScheme();
        if (uri.getHost() == null || uri.getUserInfo() != null
                || !("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))) {
            throw new IllegalArgumentException("Enter a valid HTTP or HTTPS file URL without credentials.");
        }
        return uri;
    }

    static boolean sameOrigin(URI a, URI b) {
        return a.getScheme().equalsIgnoreCase(b.getScheme())
                && a.getHost().equalsIgnoreCase(b.getHost())
                && port(a) == port(b);
    }

    private static int port(URI uri) {
        if (uri.getPort() != -1) return uri.getPort();
        return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }

    static String providerPage(URI uri) {
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        if (site(host, "youtube.com") || site(host, "youtu.be")) return "YouTube";
        if (site(host, "instagram.com")) return "Instagram";
        if (site(host, "x.com") || site(host, "twitter.com")) return "X";
        return null;
    }

    private static boolean site(String host, String domain) {
        return host.equals(domain) || host.endsWith("." + domain);
    }

    static boolean playlist(URI uri) {
        String path = uri.getPath().toLowerCase(Locale.ROOT);
        return path.endsWith(".m3u8") || path.endsWith(".mpd");
    }

    static boolean playableFile(String mime) {
        if (mime == null) return true;
        String type = mime.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        return !type.equals("text/html") && !type.equals("application/xhtml+xml")
                && !type.contains("mpegurl") && !type.equals("application/dash+xml");
    }

    static boolean exactRange(String contentRange, long start, long end, long total) {
        return ("bytes " + start + "-" + end + "/" + total).equals(contentRange);
    }

    static boolean strongEtag(String tag) {
        return tag != null && tag.length() >= 2 && tag.startsWith("\"") && tag.endsWith("\"");
    }
}
