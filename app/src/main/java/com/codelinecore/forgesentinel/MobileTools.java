package com.codelinecore.forgesentinel;

import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Utility toolkit for Forge Sentinel Mobile: network inspection, latency test,
 * file hashing (SHA-256 / MD5), and large-file discovery.
 */
final class MobileTools {
    static final class LargeFile {
        final String name;
        final long sizeBytes;
        final String mimeType;
        final String path;

        LargeFile(String name, long sizeBytes, String mimeType, String path) {
            this.name = name;
            this.sizeBytes = sizeBytes;
            this.mimeType = mimeType;
            this.path = path;
        }
    }

    static final class FileHashes {
        final String fileName;
        final long sizeBytes;
        final String sha256;
        final String md5;

        FileHashes(String fileName, long sizeBytes, String sha256, String md5) {
            this.fileName = fileName;
            this.sizeBytes = sizeBytes;
            this.sha256 = sha256;
            this.md5 = md5;
        }
    }

    private MobileTools() {}

    static String inspectNetwork(Context ctx) {
        ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) {
            return "Connectivity service unavailable.";
        }
        Network active = cm.getActiveNetwork();
        if (active == null) {
            return "Status: Offline (no active network)";
        }
        NetworkCapabilities caps = cm.getNetworkCapabilities(active);
        LinkProperties lp = cm.getLinkProperties(active);

        StringBuilder sb = new StringBuilder();
        if (caps != null) {
            List<String> transports = new ArrayList<>();
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) transports.add("Wi-Fi");
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) transports.add("Cellular");
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) transports.add("VPN");
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) transports.add("Ethernet");
            sb.append("Transport: ").append(transports.isEmpty() ? "Other" : String.join(" + ", transports)).append("\n");
            boolean metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
            boolean validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
            sb.append("Validated: ").append(validated ? "Yes" : "No")
                    .append(" · Metered: ").append(metered ? "Yes" : "No").append("\n");
            sb.append("Link speed est.: ↓ ")
                    .append(caps.getLinkDownstreamBandwidthKbps() / 1000).append(" Mbps / ↑ ")
                    .append(caps.getLinkUpstreamBandwidthKbps() / 1000).append(" Mbps\n");
        }

        if (lp != null) {
            sb.append("Interface: ").append(lp.getInterfaceName() != null ? lp.getInterfaceName() : "Unknown").append("\n");
            List<String> ips = new ArrayList<>();
            for (LinkAddress la : lp.getLinkAddresses()) {
                if (la.getAddress() != null) {
                    ips.add(la.getAddress().getHostAddress());
                }
            }
            if (!ips.isEmpty()) {
                sb.append("Local IPs: ").append(String.join(", ", ips)).append("\n");
            }
            List<String> dns = new ArrayList<>();
            for (InetAddress d : lp.getDnsServers()) {
                if (d.getHostAddress() != null) {
                    dns.add(d.getHostAddress());
                }
            }
            if (!dns.isEmpty()) {
                sb.append("DNS: ").append(String.join(", ", dns));
            }
        }
        return sb.toString().trim();
    }

    static String testConnectivityLatency() {
        long start = System.currentTimeMillis();
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL("https://api.github.com").openConnection();
            conn.setRequestMethod("HEAD");
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            int code = conn.getResponseCode();
            conn.disconnect();
            long ms = System.currentTimeMillis() - start;
            return "GitHub API reachable (HTTP " + code + ") in " + ms + " ms";
        } catch (Exception e) {
            return "Reachability check failed: " + (e.getMessage() != null ? e.getMessage() : "No connection");
        }
    }

    static String runSpeedAndPingTest() {
        try {
            long minPing = Long.MAX_VALUE;
            long pingSum = 0L;
            int pingOk = 0;
            for (int i = 0; i < 3; i++) {
                long t0 = System.currentTimeMillis();
                HttpURLConnection c = (HttpURLConnection) new URL("https://speed.cloudflare.com/__down?bytes=0").openConnection();
                c.setRequestMethod("GET");
                c.setConnectTimeout(5000);
                c.setReadTimeout(5000);
                c.getResponseCode();
                c.disconnect();
                long dt = System.currentTimeMillis() - t0;
                if (dt < minPing) minPing = dt;
                pingSum += dt;
                pingOk++;
            }

            long dlStart = System.currentTimeMillis();
            HttpURLConnection dl = (HttpURLConnection) new URL("https://speed.cloudflare.com/__down?bytes=2000000").openConnection();
            dl.setConnectTimeout(8000);
            dl.setReadTimeout(15000);
            long totalBytes = 0L;
            byte[] buf = new byte[16384];
            try (InputStream in = dl.getInputStream()) {
                int r;
                while ((r = in.read(buf)) != -1) {
                    totalBytes += r;
                }
            } finally {
                dl.disconnect();
            }
            double sec = Math.max(0.05, (System.currentTimeMillis() - dlStart) / 1000.0);
            double mbps = (totalBytes * 8.0) / (sec * 1_000_000.0);
            long avgPing = pingOk > 0 ? (pingSum / pingOk) : 0L;
            return String.format(Locale.US,
                    "Ping: %d ms (min %d ms)\nDownload: %.2f Mbps (%s in %.2fs)",
                    avgPing, minPing == Long.MAX_VALUE ? 0 : minPing, mbps, formatSize(totalBytes), sec);
        } catch (Exception e) {
            return "Speed test failed: " + (e.getMessage() != null ? e.getMessage() : "Network error");
        }
    }

    static String generatePassword(int length, boolean upper, boolean lower, boolean digits, boolean symbols) {
        StringBuilder pool = new StringBuilder();
        if (upper) pool.append("ABCDEFGHJKLMNPQRSTUVWXYZ");
        if (lower) pool.append("abcdefghijkmnopqrstuvwxyz");
        if (digits) pool.append("23456789");
        if (symbols) pool.append("!@#$%^&*-_+=?");
        if (pool.length() == 0) pool.append("abcdefghijkmnopqrstuvwxyz23456789");

        SecureRandom rnd = new SecureRandom();
        StringBuilder out = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            out.append(pool.charAt(rnd.nextInt(pool.length())));
        }
        return out.toString();
    }

    static File exportAppApk(Context ctx, String packageName) throws Exception {
        PackageManager pm = ctx.getPackageManager();
        ApplicationInfo ai = pm.getApplicationInfo(packageName, 0);
        File src = new File(ai.sourceDir);
        if (!src.exists()) throw new IllegalStateException("Source APK not readable.");

        CharSequence rawLabel = pm.getApplicationLabel(ai);
        String safeName = (rawLabel != null ? rawLabel.toString() : packageName)
                .replaceAll("[^a-zA-Z0-9._-]", "_");

        File outDir = Environment.isExternalStorageManager()
                ? new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "ForgeSentinel/APK_Backups")
                : new File(ctx.getFilesDir(), "apk_backups");
        outDir.mkdirs();

        File dest = new File(outDir, safeName + ".apk");
        byte[] buf = new byte[32768];
        try (FileInputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dest)) {
            int r;
            while ((r = in.read(buf)) != -1) {
                out.write(buf, 0, r);
            }
            out.flush();
        }
        return dest;
    }

    static List<LargeFile> findLargestFiles(Context ctx, int limit) {
        List<LargeFile> list = new ArrayList<>();
        String[] projection = {
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.MIME_TYPE,
                MediaStore.MediaColumns.DATA
        };
        Uri collection = MediaStore.Files.getContentUri("external");
        try (Cursor c = ctx.getContentResolver().query(
                collection,
                projection,
                MediaStore.MediaColumns.SIZE + " >= ?",
                new String[]{String.valueOf(10L * 1024L * 1024L)},
                MediaStore.MediaColumns.SIZE + " DESC"
        )) {
            if (c == null) return list;
            int nameCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME);
            int sizeCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE);
            int mimeCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE);
            int dataCol = c.getColumnIndex(MediaStore.MediaColumns.DATA);
            while (c.moveToNext() && list.size() < limit) {
                String name = c.getString(nameCol);
                long size = c.getLong(sizeCol);
                String mime = c.getString(mimeCol);
                String path = dataCol >= 0 ? c.getString(dataCol) : "";
                if (name != null && size > 0) {
                    list.add(new LargeFile(name, size, mime != null ? mime : "file", path != null ? path : ""));
                }
            }
        } catch (SecurityException ignored) {
            return Collections.emptyList();
        }
        return list;
    }

    static FileHashes computeFileHashes(Context ctx, Uri uri) throws Exception {
        ContentResolver cr = ctx.getContentResolver();
        String name = "Selected file";
        long size = 0L;
        try (Cursor c = cr.query(uri, new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int nIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int sIdx = c.getColumnIndex(OpenableColumns.SIZE);
                if (nIdx >= 0 && c.getString(nIdx) != null) name = c.getString(nIdx);
                if (sIdx >= 0) size = c.getLong(sIdx);
            }
        }

        MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
        MessageDigest md5 = MessageDigest.getInstance("MD5");
        byte[] buf = new byte[16384];
        long readTotal = 0L;

        try (InputStream in = cr.openInputStream(uri)) {
            if (in == null) throw new IllegalStateException("Cannot open file stream.");
            int read;
            while ((read = in.read(buf)) != -1) {
                sha256.update(buf, 0, read);
                md5.update(buf, 0, read);
                readTotal += read;
            }
        }
        if (size <= 0) size = readTotal;
        return new FileHashes(name, size, toHex(sha256.digest()), toHex(md5.digest()));
    }

    static String formatSize(long bytes) {
        if (bytes >= 1073741824L) {
            return String.format(Locale.US, "%.2f GiB", bytes / 1073741824.0);
        }
        if (bytes >= 1048576L) {
            return String.format(Locale.US, "%.1f MiB", bytes / 1048576.0);
        }
        if (bytes >= 1024L) {
            return String.format(Locale.US, "%.1f KiB", bytes / 1024.0);
        }
        return bytes + " B";
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format(Locale.US, "%02x", b));
        }
        return sb.toString();
    }
}
