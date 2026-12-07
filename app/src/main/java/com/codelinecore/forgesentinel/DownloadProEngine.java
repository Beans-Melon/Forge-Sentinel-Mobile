package com.codelinecore.forgesentinel;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.webkit.URLUtil;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * FS Download Pro Engine for FS Browser Downloads:
 * - Smart FileType categorization (Videos, Music, Docs, Archives, APKs, Images, Torrents)
 * - Configurable threads (1-32), speed limit (KB/s), Wi-Fi only guard, auto-retry, User-Agent
 * - Persistent multi-item Download Queue & Batch Link Grabber
 * - Built-in MD5/SHA-256 checksum verifier & ZIP archive extractor
 * - Shared Browser Media Sniffer feed
 */
public final class DownloadProEngine {
    private static final String PREFS = "fs_download_pro";

    public static final String UA_ANDROID_CHROME =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36";
    public static final String UA_DESKTOP_CHROME =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36";

    public enum FileCategory {
        ALL("All"),
        VIDEOS("Videos"),
        MUSIC("Music"),
        DOCUMENTS("Docs"),
        ARCHIVES("Archives"),
        APKS("APKs"),
        IMAGES("Images"),
        TORRENTS("Torrents"),
        QUEUE("Queue");

        public final String label;

        FileCategory(String label) {
            this.label = label;
        }
    }

    public static final class QueueItem {
        public String id;
        public String url;
        public String filename;
        public String category;
        public String referer;
        public String cookie;
        public String status; // QUEUED, PAUSED, COMPLETED, ERROR
        public long addedAt;
    }

    public static final class SniffedMedia {
        public final String url;
        public final String filename;
        public final String kind;
        public final long detectedAt;

        public SniffedMedia(String url, String filename, String kind, long detectedAt) {
            this.url = url;
            this.filename = filename;
            this.kind = kind;
            this.detectedAt = detectedAt;
        }
    }

    private static final Pattern LINK_PATTERN = Pattern.compile(
            "(https?://[^\\s\"'<>]+|magnet:\\?xt=urn:btih:[^\\s\"'<>]+)",
            Pattern.CASE_INSENSITIVE);

    private static final Map<String, SniffedMedia> SNIFFED_MEDIA =
            Collections.synchronizedMap(new LinkedHashMap<>());

    private final SharedPreferences prefs;

    public DownloadProEngine(Context ctx) {
        this.prefs = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // --- Engine Settings ---

    public int getThreadCount() {
        return Math.max(1, Math.min(32, prefs.getInt("threads", 8)));
    }

    public void setThreadCount(int count) {
        prefs.edit().putInt("threads", Math.max(1, Math.min(32, count))).apply();
    }

    public int getSpeedLimitKbps() {
        return Math.max(0, prefs.getInt("speed_limit_kbps", 0));
    }

    public void setSpeedLimitKbps(int kbps) {
        prefs.edit().putInt("speed_limit_kbps", Math.max(0, kbps)).apply();
    }

    public boolean isWifiOnly() {
        return prefs.getBoolean("wifi_only", false);
    }

    public void setWifiOnly(boolean wifiOnly) {
        prefs.edit().putBoolean("wifi_only", wifiOnly).apply();
    }

    public int getAutoRetryCount() {
        return Math.max(0, Math.min(10, prefs.getInt("auto_retry", 3)));
    }

    public void setAutoRetryCount(int count) {
        prefs.edit().putInt("auto_retry", Math.max(0, Math.min(10, count))).apply();
    }

    public String getUserAgent() {
        return prefs.getString("user_agent", UA_ANDROID_CHROME);
    }

    public void setUserAgent(String ua) {
        prefs.edit().putString("user_agent", ua == null || ua.trim().isEmpty() ? UA_ANDROID_CHROME : ua.trim()).apply();
    }

    public static boolean isWifiConnected(Context ctx) {
        ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        Network net = cm.getActiveNetwork();
        if (net == null) return false;
        NetworkCapabilities caps = cm.getNetworkCapabilities(net);
        return caps != null && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET));
    }

    // --- Smart File Categorization ---

    public static FileCategory categorize(String filename, String url) {
        String lower = ((filename != null ? filename : "") + " " + (url != null ? url : "")).toLowerCase(Locale.ROOT);
        if (lower.startsWith("magnet:") || lower.contains(".torrent")) return FileCategory.TORRENTS;
        if (hasAnyExt(lower, ".mp4", ".mkv", ".webm", ".avi", ".mov", ".m3u8", ".ts", ".flv", ".3gp"))
            return FileCategory.VIDEOS;
        if (hasAnyExt(lower, ".mp3", ".m4a", ".flac", ".wav", ".ogg", ".aac", ".opus"))
            return FileCategory.MUSIC;
        if (hasAnyExt(lower, ".pdf", ".doc", ".docx", ".txt", ".csv", ".epub", ".xls", ".xlsx", ".ppt", ".pptx"))
            return FileCategory.DOCUMENTS;
        if (hasAnyExt(lower, ".zip", ".rar", ".7z", ".tar", ".gz", ".bz2"))
            return FileCategory.ARCHIVES;
        if (hasAnyExt(lower, ".apk", ".xapk", ".apkm", ".apks"))
            return FileCategory.APKS;
        if (hasAnyExt(lower, ".jpg", ".jpeg", ".png", ".webp", ".gif", ".bmp", ".svg"))
            return FileCategory.IMAGES;
        return FileCategory.ALL;
    }

    private static boolean hasAnyExt(String text, String... exts) {
        for (String e : exts) {
            if (text.contains(e)) return true;
        }
        return false;
    }

    // --- Persistent Queue ---

    public List<QueueItem> getQueue() {
        List<QueueItem> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs.getString("queue_json", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                QueueItem q = new QueueItem();
                q.id = o.optString("id", UUID.randomUUID().toString());
                q.url = o.optString("url", "");
                q.filename = o.optString("name", "download.bin");
                q.category = o.optString("cat", "All");
                q.referer = o.optString("ref", "");
                q.cookie = o.optString("cookie", "");
                q.status = o.optString("status", "QUEUED");
                q.addedAt = o.optLong("ts", 0L);
                if (!q.url.isEmpty()) out.add(q);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public QueueItem enqueue(String url, String filename, String referer, String cookie) {
        List<QueueItem> list = getQueue();
        String safeName = (filename == null || filename.trim().isEmpty())
                ? URLUtil.guessFileName(url, null, null)
                : filename.trim();
        QueueItem q = new QueueItem();
        q.id = UUID.randomUUID().toString().substring(0, 8);
        q.url = url.trim();
        q.filename = safeName;
        q.category = categorize(safeName, url).label;
        q.referer = referer != null ? referer : "";
        q.cookie = cookie != null ? cookie : "";
        q.status = "QUEUED";
        q.addedAt = System.currentTimeMillis();
        list.add(0, q);
        saveQueue(list);
        return q;
    }

    public void updateQueueStatus(String id, String status) {
        List<QueueItem> list = getQueue();
        for (QueueItem q : list) {
            if (q.id.equals(id)) {
                q.status = status;
                break;
            }
        }
        saveQueue(list);
    }

    public void removeQueueItem(String id) {
        List<QueueItem> list = getQueue();
        Iterator<QueueItem> it = list.iterator();
        while (it.hasNext()) {
            if (it.next().id.equals(id)) it.remove();
        }
        saveQueue(list);
    }

    public void clearCompletedQueue() {
        List<QueueItem> list = getQueue();
        Iterator<QueueItem> it = list.iterator();
        while (it.hasNext()) {
            if ("COMPLETED".equals(it.next().status)) it.remove();
        }
        saveQueue(list);
    }

    private void saveQueue(List<QueueItem> list) {
        try {
            JSONArray arr = new JSONArray();
            for (QueueItem q : list) {
                JSONObject o = new JSONObject();
                o.put("id", q.id);
                o.put("url", q.url);
                o.put("name", q.filename);
                o.put("cat", q.category);
                o.put("ref", q.referer);
                o.put("cookie", q.cookie);
                o.put("status", q.status);
                o.put("ts", q.addedAt);
                arr.put(o);
            }
            prefs.edit().putString("queue_json", arr.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    // --- Batch Link Grabber ---

    public static List<String> extractLinks(String rawText) {
        if (rawText == null || rawText.trim().isEmpty()) return Collections.emptyList();
        Set<String> unique = new LinkedHashSet<>();
        Matcher m = LINK_PATTERN.matcher(rawText);
        while (m.find()) {
            String link = m.group(1);
            if (link != null && !link.isEmpty()) {
                unique.add(link);
            }
        }
        return new ArrayList<>(unique);
    }

    // --- Browser Media Sniffer Store ---

    public static void addSniffedMedia(String url, String mimeHint) {
        if (url == null || url.isEmpty() || !url.startsWith("http")) return;
        String lower = url.toLowerCase(Locale.ROOT);
        boolean isMedia = hasAnyExt(lower, ".mp4", ".m3u8", ".webm", ".mkv", ".mp3", ".m4a",
                ".aac", ".flac", ".pdf", ".zip", ".rar", ".7z", ".apk", ".torrent");
        if (!isMedia && mimeHint != null) {
            String m = mimeHint.toLowerCase(Locale.ROOT);
            isMedia = m.startsWith("video/") || m.startsWith("audio/")
                    || m.contains("application/vnd.android.package-archive")
                    || m.contains("application/zip") || m.contains("application/pdf");
        }
        if (!isMedia) return;

        String name = URLUtil.guessFileName(url, null, mimeHint);
        String kind = categorize(name, url).label;
        if ("All".equals(kind)) kind = "Media";
        SNIFFED_MEDIA.put(url, new SniffedMedia(url, name, kind, System.currentTimeMillis()));
    }

    public static List<SniffedMedia> getSniffedMedia() {
        List<SniffedMedia> out = new ArrayList<>(SNIFFED_MEDIA.values());
        Collections.reverse(out);
        return out;
    }

    public static void clearSniffedMedia() {
        SNIFFED_MEDIA.clear();
    }

    // --- Checksum Verifier & ZIP Extractor ---

    public static String computeHashes(Context ctx, Uri uri) throws Exception {
        MessageDigest md5 = MessageDigest.getInstance("MD5");
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IllegalStateException("Cannot open file");
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) >= 0) {
                md5.update(buf, 0, n);
                sha.update(buf, 0, n);
            }
        }
        return "MD5:\n" + toHex(md5.digest()) + "\n\nSHA-256:\n" + toHex(sha.digest());
    }

    public static int extractZip(Context ctx, Uri zipUri, File targetDir) throws Exception {
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            throw new IllegalStateException("Failed to create folder: " + targetDir.getAbsolutePath());
        }
        String canonicalBase = targetDir.getCanonicalPath() + File.separator;
        int filesExtracted = 0;
        try (InputStream raw = ctx.getContentResolver().openInputStream(zipUri);
             ZipInputStream zis = new ZipInputStream(new BufferedInputStream(raw))) {
            ZipEntry entry;
            byte[] buf = new byte[16384];
            while ((entry = zis.getNextEntry()) != null) {
                File outFile = new File(targetDir, entry.getName());
                if (!outFile.getCanonicalPath().startsWith(canonicalBase)) {
                    throw new SecurityException("Blocked zip path traversal: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    outFile.mkdirs();
                } else {
                    File parent = outFile.getParentFile();
                    if (parent != null && !parent.exists()) parent.mkdirs();
                    try (FileOutputStream fos = new FileOutputStream(outFile)) {
                        int n;
                        while ((n = zis.read(buf)) >= 0) {
                            fos.write(buf, 0, n);
                        }
                    }
                    filesExtracted++;
                }
                zis.closeEntry();
            }
        }
        return filesExtracted;
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }
}
