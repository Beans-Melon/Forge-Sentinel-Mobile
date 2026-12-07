package com.codelinecore.forgesentinel;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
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
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

/**
 * Checks GitHub /releases/latest, downloads the APK asset, verifies the asset digest, package identity, version and signer,
 * and launches Android's package installer — mirroring Forge Sentinel's one-press updater.
 */
final class UpdateManager {
    static final String DEFAULT_REPO = "Beans-Melon/Forge-Sentinel-Mobile";
    private static final String SMOKE_ORIGIN = "http://localhost:8765";
    private static final String PREFS = "fs_updater";
    private static final long MAX_APK_BYTES = 256L * 1024L * 1024L;
    private static final String EXPOSED_DEBUG_CERT =
            "59129700c2609a517b8629d92fb2c44fefc9b6965b5178688e45a8481f0acf99";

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
        requireTrustedInstalledSigner(ctx);
        String repo = getRepo(ctx);
        if (!repo.matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"))
            throw new IllegalArgumentException("Enter a GitHub repository as owner/name.");
        String apiOrigin = BuildConfig.UPDATE_SMOKE ? SMOKE_ORIGIN : "https://api.github.com";
        String apiUrl = apiOrigin + "/repos/" + repo + "/releases/latest";
        HttpURLConnection conn;
        try {
            conn = openApiConn(ctx, apiUrl, currentVersion);
        } catch (java.net.UnknownHostException | java.net.ConnectException | java.net.SocketTimeoutException netEx) {
            throw new IllegalStateException("Offline or GitHub unreachable. Check your connection and retry.", netEx);
        }

        int code = conn.getResponseCode();
        String rateRem = conn.getHeaderField("X-RateLimit-Remaining");
        InputStream stream = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
        String body = readAll(stream);
        conn.disconnect();

        if (code == 403 || code == 429 || "0".equals(rateRem)) {
            throw new IllegalStateException("GitHub API rate limit reached (HTTP " + code + "). Add an optional token in Update Settings or retry later.");
        }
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
        String listUrl = apiOrigin + "/repos/" + repo + "/releases?per_page=10";
        HttpURLConnection listConn = openApiConn(ctx, listUrl, currentVersion);
        int listCode = listConn.getResponseCode();
        InputStream listStream = listCode >= 200 && listCode < 300 ? listConn.getInputStream() : listConn.getErrorStream();
        String listBody = readAll(listStream);
        listConn.disconnect();

        if (listCode == 403 || listCode == 429) {
            throw new IllegalStateException("GitHub API rate limit reached (HTTP " + listCode + "). Add an optional token in Update Settings or retry later.");
        }
        if (listCode == 404) {
            throw new IllegalStateException("No published release found for " + repo + ".");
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
        conn.setInstanceFollowRedirects(false);
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(15000);
        conn.setRequestProperty("Accept", "application/vnd.github+json");
        conn.setRequestProperty("User-Agent", "Forge-Sentinel-Mobile/" + normalizeVersion(currentVersion));
        if (!BuildConfig.UPDATE_SMOKE) applyAuth(ctx, conn);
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

        if (!tagName.matches("v[0-9]+(?:\\.[0-9]+){1,2}") || json.optBoolean("prerelease", false))
            return null;

        JSONArray assets = json.optJSONArray("assets");
        if (assets == null) return null;
        String baseOrigin = (BuildConfig.UPDATE_SMOKE ? SMOKE_ORIGIN : "https://github.com") + "/" + repo + "/releases/download/" + tagName + "/";
        String[] candidateNames = new String[]{
                "Forge-Sentinel-Mobile-v" + remoteVersion + ".apk",
                "Forge-Sentinel-Mobile-v" + remoteVersion + "-release.apk"
        };
        for (String expectedName : candidateNames) {
            String expectedUrl = baseOrigin + expectedName;
            for (int i = 0; i < assets.length(); i++) {
                JSONObject asset = assets.getJSONObject(i);
                if (!expectedName.equals(asset.optString("name"))
                        || !expectedUrl.equals(asset.optString("browser_download_url"))) continue;
                long size = asset.optLong("size", 0L);
                String digest = asset.optString("digest", "").toLowerCase(Locale.ROOT);
                if (size <= 0 || size > MAX_APK_BYTES || !digest.matches("sha256:[0-9a-f]{64}")) continue;
                String url = expectedUrl;
                if (!BuildConfig.UPDATE_SMOKE && !getToken(ctx).isEmpty()) {
                    long assetId = asset.optLong("id", 0);
                    if (assetId <= 0) continue;
                    url = "https://api.github.com/repos/" + repo + "/releases/assets/" + assetId;
                }
                boolean newer = compareVersions(remoteVersion, normalizeVersion(currentVersion)) > 0;
                return new ReleaseInfo(tagName, remoteVersion, title, notes, htmlUrl, expectedName,
                        url, size, digest.substring(7), newer);
            }
        }
        return null;
    }

    static Uri downloadAndVerifySync(Context ctx, ReleaseInfo release, String currentVersion,
                                     DownloadListener listener) throws Exception {
        Signature currentSigner = requireTrustedInstalledSigner(ctx);
        if (!release.updateAvailable || release.sizeBytes <= 0 || release.sizeBytes > MAX_APK_BYTES
                || release.expectedSha256 == null || !release.expectedSha256.matches("[0-9a-f]{64}")) {
            throw new SecurityException("The release is missing valid update metadata.");
        }
        File updates = new File(ctx.getCacheDir(), "updates");
        if (!updates.isDirectory() && !updates.mkdirs() && !updates.isDirectory())
            throw new IllegalStateException("Could not create the updates cache.");
        File stage = File.createTempFile("update-", ".part", updates);
        try {
            URL url = new URL(release.downloadUrl);
            HttpURLConnection connection = connectAsset(ctx, url, currentVersion);
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            long size = 0;
            try (InputStream in = connection.getInputStream();
                 FileOutputStream out = new FileOutputStream(stage)) {
                byte[] buf = new byte[32768];
                int count;
                while ((count = in.read(buf)) != -1) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                    size += count;
                    if (size > release.sizeBytes) throw new SecurityException("APK exceeds the declared size.");
                    out.write(buf, 0, count);
                    sha.update(buf, 0, count);
                    listener.onProgress((int) (100 * size / release.sizeBytes), size, release.sizeBytes);
                }
            } finally {
                connection.disconnect();
            }
            if (size != release.sizeBytes || !release.expectedSha256.equals(toHex(sha.digest())))
                throw new SecurityException("APK size or SHA-256 verification failed.");

            PackageManager manager = ctx.getPackageManager();
            PackageInfo installed = manager.getPackageInfo(ctx.getPackageName(), 0);
            PackageInfo candidate = manager.getPackageArchiveInfo(stage.getAbsolutePath(),
                    PackageManager.GET_SIGNING_CERTIFICATES);
            if (candidate == null || !ctx.getPackageName().equals(candidate.packageName)
                    || candidate.getLongVersionCode() <= installed.getLongVersionCode()
                    || !release.version.equals(candidate.versionName)
                    || !currentSigner.equals(currentSigner(candidate))) {
                throw new SecurityException("APK package, version, or signing certificate did not match.");
            }
            File verified = new File(updates, "verified-" + stage.getName() + ".apk");
            if (!stage.renameTo(verified)) throw new IllegalStateException("Could not stage the verified APK.");
            return ApkFileProvider.uriForUpdateApk(ctx.getPackageName(), verified.getName());
        } finally {
            stage.delete();
        }
    }

    private static Signature requireTrustedInstalledSigner(Context ctx) throws Exception {
        PackageInfo self = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(),
                PackageManager.GET_SIGNING_CERTIFICATES);
        Signature signer = currentSigner(self);
        if (signer == null || EXPOSED_DEBUG_CERT.equals(
                toHex(MessageDigest.getInstance("SHA-256").digest(signer.toByteArray())))) {
            throw new SecurityException("This installation needs a trusted signed build before it can use in-app updates.");
        }
        return signer;
    }

    private static Signature currentSigner(PackageInfo app) {
        if (app.signingInfo == null) return null;
        Signature[] signers = app.signingInfo.getApkContentsSigners();
        return signers != null && signers.length == 1 ? signers[0] : null;
    }

    private static HttpURLConnection connectAsset(Context ctx, URL initial, String version) throws Exception {
        URL url = initial;
        for (int hop = 0; hop < 6; hop++) {
            URI uri = url.toURI();
            String host = uri.getHost();
            boolean loopback = BuildConfig.UPDATE_SMOKE && "http".equals(uri.getScheme())
                    && "localhost".equals(host) && uri.getPort() == 8765 && uri.getUserInfo() == null;
            if (!loopback && (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getUserInfo() != null
                    || (uri.getPort() != -1 && uri.getPort() != 443)
                    || !("api.github.com".equals(host) || "github.com".equals(host)
                    || "release-assets.githubusercontent.com".equals(host)
                    || "objects.githubusercontent.com".equals(host)))) {
                throw new SecurityException("APK download left the supported GitHub HTTPS hosts.");
            }
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            boolean keep = false;
            try {
                connection.setInstanceFollowRedirects(false);
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(60000);
                connection.setRequestProperty("User-Agent", "Forge-Sentinel-Mobile/" + normalizeVersion(version));
                connection.setRequestProperty("Accept-Encoding", "identity");
                if (hop == 0 && "api.github.com".equals(host)) {
                    connection.setRequestProperty("Accept", "application/octet-stream");
                    applyAuth(ctx, connection);
                }
                int status = connection.getResponseCode();
                if (status == 200) {
                    keep = true;
                    return connection;
                }
                if (status != 301 && status != 302 && status != 303 && status != 307 && status != 308)
                    throw new IllegalStateException("APK download returned HTTP " + status + ".");
                String redirect = connection.getHeaderField("Location");
                if (redirect == null) throw new IllegalStateException("APK redirect had no destination.");
                if (loopback) throw new SecurityException("Smoke fixture redirects are disabled.");
                url = uri.resolve(redirect).toURL();
            } finally {
                if (!keep) connection.disconnect();
            }
        }
        throw new IllegalStateException("Too many APK download redirects.");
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
