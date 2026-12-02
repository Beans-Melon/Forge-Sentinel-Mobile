package com.codelinecore.forgesentinel;

import android.net.Uri;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Lightweight tracker/ad host blocker and suspicious URL safety checker for FS Browser.
 */
final class BrowserShield {
    private static final Set<String> TRACKER_HOSTS = new HashSet<>(Arrays.asList(
            "doubleclick.net",
            "googlesyndication.com",
            "google-analytics.com",
            "googletagmanager.com",
            "googleadservices.com",
            "facebook.net",
            "connect.facebook.net",
            "ads.yahoo.com",
            "adnxs.com",
            "taboola.com",
            "outbrain.com",
            "scorecardresearch.com",
            "criteo.com",
            "pubmatic.com",
            "openx.net",
            "rubiconproject.com",
            "adsrvr.org",
            "moatads.com",
            "quantserve.com",
            "hotjar.com",
            "mixpanel.com"
    ));

    private static final Pattern IPV4_HOST = Pattern.compile("^\\d{1,3}(\\.\\d{1,3}){3}$");

    private BrowserShield() {}

    static boolean isTrackerHost(String url) {
        if (url == null) return false;
        try {
            String host = Uri.parse(url).getHost();
            if (host == null) return false;
            String lower = host.toLowerCase(Locale.US);
            for (String blocked : TRACKER_HOSTS) {
                if (lower.equals(blocked) || lower.endsWith("." + blocked)) {
                    return true;
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    static boolean isMediaUrl(String url) {
        if (url == null) return false;
        String lower = url.toLowerCase(Locale.US);
        if (lower.startsWith("blob:") || lower.startsWith("data:")) return false;
        String pathOnly = lower;
        int q = pathOnly.indexOf('?');
        if (q >= 0) pathOnly = pathOnly.substring(0, q);
        if (pathOnly.endsWith(".mp4") || pathOnly.endsWith(".m4a")
                || pathOnly.endsWith(".mp3") || pathOnly.endsWith(".webm")
                || pathOnly.endsWith(".mkv") || pathOnly.endsWith(".mov")
                || pathOnly.endsWith(".aac") || pathOnly.endsWith(".ogg")
                || pathOnly.endsWith(".opus") || pathOnly.endsWith(".wav")
                || pathOnly.endsWith(".flac") || pathOnly.endsWith(".m3u8")
                || pathOnly.endsWith(".mpd") || pathOnly.endsWith(".torrent")) {
            return true;
        }
        return lower.contains("mime=video%2f") || lower.contains("mime=video/")
                || lower.contains("mime=audio%2f") || lower.contains("mime=audio/");
    }

    static String guessMediaFormatTag(String url) {
        if (url == null) return "MEDIA";
        String lower = url.toLowerCase(Locale.US);
        int q = lower.indexOf('?');
        String pathOnly = q >= 0 ? lower.substring(0, q) : lower;
        if (pathOnly.endsWith(".mp4") || lower.contains("video/mp4") || lower.contains("video%2fmp4")) return "MP4";
        if (pathOnly.endsWith(".mp3") || lower.contains("audio/mpeg") || lower.contains("audio%2fmpeg")) return "MP3";
        if (pathOnly.endsWith(".m4a") || lower.contains("audio/mp4") || lower.contains("audio%2fmp4")) return "M4A";
        if (pathOnly.endsWith(".webm") || lower.contains("webm")) return "WEBM";
        if (pathOnly.endsWith(".mkv")) return "MKV";
        if (pathOnly.endsWith(".mov")) return "MOV";
        if (pathOnly.endsWith(".aac")) return "AAC";
        if (pathOnly.endsWith(".ogg") || pathOnly.endsWith(".opus")) return "OGG";
        if (pathOnly.endsWith(".wav")) return "WAV";
        if (pathOnly.endsWith(".flac")) return "FLAC";
        if (pathOnly.endsWith(".m3u8")) return "HLS/M3U8";
        if (pathOnly.endsWith(".mpd")) return "DASH/MPD";
        if (pathOnly.endsWith(".torrent")) return "TORRENT";
        return "MEDIA";
    }

    /**
     * Returns null if URL looks clean, or a human-readable warning if suspicious patterns exist.
     */
    static String checkUrlSafety(String rawUrl) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) return null;
        try {
            Uri uri = Uri.parse(rawUrl.trim());
            String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.US) : "";
            String host = uri.getHost() != null ? uri.getHost().toLowerCase(Locale.US) : "";
            String userInfo = uri.getUserInfo();

            if (userInfo != null && !userInfo.isEmpty()) {
                return "URL contains '@' userinfo (" + userInfo + "), which can disguise the real destination.";
            }
            if (host.contains("xn--")) {
                return "Punycode / internationalized domain detected (" + host + ") — verify for lookalike spoofing.";
            }
            if (IPV4_HOST.matcher(host).matches() && !host.startsWith("192.168.") && !host.startsWith("10.")) {
                return "Direct public IP address link (" + host + ") instead of a verified domain name.";
            }
            if ("http".equals(scheme) && !host.startsWith("192.168.") && !host.startsWith("10.") && !"localhost".equals(host)) {
                return "Unencrypted HTTP connection — traffic is not protected by TLS/HTTPS.";
            }
        } catch (Exception ignored) {}
        return null;
    }
}
