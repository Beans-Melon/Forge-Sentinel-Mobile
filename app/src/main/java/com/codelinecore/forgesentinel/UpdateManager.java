package com.codelinecore.forgesentinel;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

/**
 * Checks GitHub /releases/latest, downloads the APK asset, verifies SHA-256 if provided,
 * and launches Android's package installer — mirroring Forge Sentinel's one-press updater.
 */
final class UpdateManager {
    static final String DEFAULT_REPO = "Beans-Melon/Forge-Sentinel-Mobile";
    private static final String PREFS = "fs_updater";

    static final class ReleaseInfo {
        final String tagName;
        final String version;
        final String title;
        final String notes;
        final String htmlUrl;
        final String apkName;
        final String downloadUrl;
        final long sizeBytes;
        final String expectedSha256;
        final boolean updateAvailable;

        ReleaseInfo(
                String tagName,
                String version,
                String title,
                String notes,
                String htmlUrl,
                String apkName,
                String downloadUrl,
                long sizeBytes,
                String expectedSha256,
                boolean updateAvailable
        ) {
            this.tagName = tagName;
            this.version = version;
            this.title = title;
            this.notes = notes;
            this.htmlUrl = htmlUrl;
            this.apkName = apkName;
            this.downloadUrl = downloadUrl;
            this.sizeBytes = sizeBytes;
            this.expectedSha256 = expectedSha256;
            this.updateAvailable = updateAvailable;
        }
    }

    interface CheckListener {
        void onResult(ReleaseInfo release, String error);
    }

    interface DownloadListener {
        void onProgress(int percent, long downloadedBytes, long totalBytes);
        void onComplete(Uri apkUri, String error);
    }

    private UpdateManager() {}

    static String getRepo(Context ctx) {
        String r = prefs(ctx).getString("repo", DEFAULT_REPO);
        return r.trim().isEmpty() ? DEFAULT_REPO : r.trim();
    }

    static String getToken(Context ctx) {
        return prefs(ctx).getString("token", "");
    }

    static void setConfig(Context ctx, String repo, String token) {
        prefs(ctx).edit()
                .putString("repo", repo.trim().isEmpty() ? DEFAULT_REPO : repo.trim())
                .putString("token", token.trim())
                .apply();
    }

    static ReleaseInfo checkLatestSync(Context ctx, String currentVersion) throws Exception {
        String repo = getRepo(ctx);
        String apiUrl = "https://api.github.com/repos/" + repo + "/releases/latest";
        HttpURLConnection conn = openApiConn(ctx, apiUrl, currentVersion);

        int code = conn.getResponseCode();
        InputStream stream = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
        String body = readAll(stream);
        conn.disconnect();

        if (code >= 200 && code < 300) {
            JSONObject json = new JSONObject(body);
            ReleaseInfo info = parseReleaseObject(ctx, repo, json, currentVersion);
            if (info != null) {
                return info;
            }
        } else if (code != 404) {
            throw new IllegalStateException("GitHub API returned HTTP " + code);
        }

        // Fallback: scan recent releases for an .apk asset (e.g. if latest is a Windows release or tag is prerelease)
        String listUrl = "https://api.github.com/repos/" + repo + "/releases?per_page=10";
        HttpURLConnection listConn = openApiConn(ctx, listUrl, currentVersion);
        int listCode = listConn.getResponseCode();
        InputStream listStream = listCode >= 200 && listCode < 300 ? listConn.getInputStream() : listConn.getErrorStream();
        String listBody = readAll(listStream);
        listConn.disconnect();

        if (listCode == 404) {
            throw new IllegalStateException("Repo " + repo + " not found or is private. Add a GitHub token in Update source settings.");
        }
        if (listCode < 200 || listCode >= 300) {
            throw new IllegalStateException("GitHub API returned HTTP " + listCode);
        }

        JSONArray arr = new JSONArray(listBody);
        for (int i = 0; i < arr.length(); i++) {
            ReleaseInfo info = parseReleaseObject(ctx, repo, arr.getJSONObject(i), currentVersion);
            if (info != null) {
                return info;
            }
        }
        throw new IllegalStateException("No published release with an .apk asset found in " + repo + ".");
    }

    private static HttpURLConnection openApiConn(Context ctx, String apiUrl, String currentVersion) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(apiUrl).openConnection();
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(15000);
        conn.setRequestProperty("Accept", "application/vnd.github+json");
        conn.setRequestProperty("User-Agent", "Forge-Sentinel-Mobile/" + normalizeVersion(currentVersion));
        applyAuth(ctx, conn);
        return conn;
    }

    private static ReleaseInfo parseReleaseObject(Context ctx, String repo, JSONObject json, String currentVersion) throws Exception {
        if (json.optBoolean("draft", false)) {
            return null;
        }

        String tagName = json.optString("tag_name", "");
        String remoteVersion = normalizeVersion(tagName);
        String title = json.optString("name", tagName);
        String notes = json.optString("body", "");
        String htmlUrl = json.optString("html_url", "https://github.com/" + repo + "/releases");

        JSONArray assets = json.optJSONArray("assets");
        String apkName = null;
        String downloadUrl = null;
        long sizeBytes = 0L;
        String expectedSha256 = null;

        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject a = assets.getJSONObject(i);
                String name = a.optString("name", "");
                if (!name.toLowerCase(Locale.US).endsWith(".apk")) continue;
                boolean preferred = name.toLowerCase(Locale.US).contains("release")
                        || name.toLowerCase(Locale.US).contains("forge-sentinel");
                if (downloadUrl == null || preferred) {
                    apkName = name;
                    downloadUrl = a.optString("browser_download_url", "");
                    String apiAssetUrl = a.optString("url", "");
                    if (!getToken(ctx).isEmpty() && !apiAssetUrl.isEmpty()) {
                        downloadUrl = apiAssetUrl;
                    }
                    sizeBytes = a.optLong("size", 0L);
                    String digest = a.optString("digest", "");
                    if (digest.startsWith("sha256:")) {
                        expectedSha256 = digest.substring("sha256:".length()).trim().toLowerCase(Locale.US);
                    }
                    if (preferred) break;
                }
            }
        }

        if (downloadUrl == null || downloadUrl.isEmpty()) {
            return null;
        }

        boolean newer = compareVersions(remoteVersion, normalizeVersion(currentVersion)) > 0;
        return new ReleaseInfo(tagName, remoteVersion, title, notes, htmlUrl, apkName, downloadUrl, sizeBytes, expectedSha256, newer);
    }

    static Uri downloadAndVerifySync(Context ctx, ReleaseInfo release, String currentVersion, DownloadListener listener) throws Exception {
        File updatesDir = new File(ctx.getCacheDir(), "updates");
        if (!updatesDir.exists() && !updatesDir.mkdirs()) {
            throw new IllegalStateException("Could not create updates cache directory.");
        }
        File outFile = new File(updatesDir, "forge-sentinel-update.apk");

        HttpURLConnection conn = (HttpURLConnection) new URL(release.downloadUrl).openConnection();
        conn.setInstanceFollowRedirects(true);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(60000);
        conn.setRequestProperty("User-Agent", "Forge-Sentinel-Mobile/" + normalizeVersion(currentVersion));
        if (!getToken(ctx).isEmpty()) {
            conn.setRequestProperty("Accept", "application/octet-stream");
            applyAuth(ctx, conn);
        }

        int code = conn.getResponseCode();
        if (code < 200 || code >= 300) {
            conn.disconnect();
            throw new IllegalStateException("Download failed with HTTP " + code);
        }

        long total = conn.getContentLengthLong();
        if (total <= 0) total = release.sizeBytes;

        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        long downloaded = 0L;
        byte[] buf = new byte[16384];

        try (InputStream in = conn.getInputStream();
             FileOutputStream out = new FileOutputStream(outFile, false)) {
            int read;
            while ((read = in.read(buf)) != -1) {
                out.write(buf, 0, read);
                sha.update(buf, 0, read);
                downloaded += read;
                int pct = total > 0 ? (int) Math.min(100, Math.round(100.0 * downloaded / total)) : 0;
                listener.onProgress(pct, downloaded, total);
            }
            out.flush();
        } finally {
            conn.disconnect();
        }

        if (release.expectedSha256 != null && !release.expectedSha256.isEmpty()) {
            String actual = toHex(sha.digest());
            if (!release.expectedSha256.equalsIgnoreCase(actual)) {
                outFile.delete();
                throw new SecurityException("SHA-256 verification failed for downloaded APK.");
            }
        }

        return ApkFileProvider.uriForUpdateApk(ctx.getPackageName(), outFile.getName());
    }

    static boolean canInstallPackages(Context ctx) {
        return ctx.getPackageManager().canRequestPackageInstalls();
    }

    static Intent installPermissionIntent(Context ctx) {
        Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES);
        i.setData(Uri.parse("package:" + ctx.getPackageName()));
        return i;
    }

    static Intent installApkIntent(Uri apkUri) {
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(apkUri, "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        return i;
    }

    static int compareVersions(String a, String b) {
        String[] pa = normalizeVersion(a).split("\\.");
        String[] pb = normalizeVersion(b).split("\\.");
        int len = Math.max(pa.length, pb.length);
        for (int i = 0; i < len; i++) {
            int va = i < pa.length ? parseIntSafe(pa[i]) : 0;
            int vb = i < pb.length ? parseIntSafe(pb[i]) : 0;
            if (va != vb) return Integer.compare(va, vb);
        }
        return 0;
    }

    private static String normalizeVersion(String v) {
        if (v == null) return "0";
        String s = v.trim();
        if (s.startsWith("v") || s.startsWith("V")) {
            s = s.substring(1);
        }
        int dash = s.indexOf('-');
        if (dash >= 0) {
            s = s.substring(0, dash);
        }
        return s;
    }

    private static int parseIntSafe(String s) {
        try {
            return Integer.parseInt(s.replaceAll("[^0-9]", ""));
        } catch (Exception e) {
            return 0;
        }
    }

    private static void applyAuth(Context ctx, HttpURLConnection conn) {
        String token = getToken(ctx);
        if (!token.isEmpty()) {
            conn.setRequestProperty("Authorization", "Bearer " + token);
        }
    }

    private static String readAll(InputStream in) throws Exception {
        if (in == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line);
            }
        }
        return sb.toString();
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format(Locale.US, "%02x", b));
        }
        return sb.toString();
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
