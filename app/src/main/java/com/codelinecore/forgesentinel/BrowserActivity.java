package com.codelinecore.forgesentinel;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.webkit.CookieManager;
import android.webkit.URLUtil;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Built-in FS Browser with 32-segment download acceleration, tracker shield,
 * media stream detector, private mode, URL safety check, and download history.
 */
public class BrowserActivity extends Activity {
    static final String EXTRA_OPEN_URL = "open_url";
    private static final String FS_HOME_URL = "fs://home";

    private final WebBrainCompanion webBrainCompanion = new WebBrainCompanion(this);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Set<String> detectedMediaUrls = new LinkedHashSet<>();

    private EditText urlInput;
    private ProgressBar pageProgress;
    private WebView webView;
    private Button shieldBtn;
    private Button redirectBtn;
    private Button privateBtn;
    private Button mediaBtn;

    private String allowedHost = "";
    private boolean shieldEnabled = true;
    private boolean redirectGuardEnabled = true;
    private boolean privateMode = false;
    private int blockedCount = 0;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(UiTheme.BG);
        getWindow().setNavigationBarColor(UiTheme.BG);

        LinearLayout root = UiTheme.vertical(this);
        root.setBackgroundColor(UiTheme.BG);
        UiTheme.insetRoot(root, 10, 8, 10);

        // Top Navigation & Feature Bar
        HorizontalScrollView navScroll = new HorizontalScrollView(this);
        navScroll.setHorizontalScrollBarEnabled(true);
        LinearLayout navRow = UiTheme.horizontal(this);
        android.widget.ImageView fsLogo = UiTheme.brandIcon(this, 24);
        fsLogo.setOnClickListener(v -> loadFsHome());
        navRow.addView(fsLogo);

        Button closeBtn = UiTheme.compactButton(this, "✕", this::finish);
        Button homeBtn = UiTheme.compactButton(this, "🏠", this::loadFsHome);
        Button backBtn = UiTheme.compactButton(this, "←", () -> {
            if (webView.canGoBack()) webView.goBack();
        });
        Button fwdBtn = UiTheme.compactButton(this, "→", () -> {
            if (webView.canGoForward()) webView.goForward();
        });
        Button reloadBtn = UiTheme.compactButton(this, "↻", () -> {
            String cur = webView.getUrl();
            if (cur == null || cur.startsWith("fs://") || "about:blank".equals(cur)) {
                loadFsHome();
            } else {
                webView.reload();
            }
        });
        shieldBtn = UiTheme.compactButton(this, "Shield: ON", this::toggleShield);
        redirectBtn = UiTheme.compactButton(this, "No-Redirect: ON", this::toggleRedirectGuard);
        privateBtn = UiTheme.compactButton(this, "Private: OFF", this::togglePrivateMode);
        mediaBtn = UiTheme.compactButton(this, "Media (0)", this::showDetectedMediaDialog);

        Button[] navBtns = {closeBtn, homeBtn, backBtn, fwdBtn, reloadBtn, shieldBtn, redirectBtn, privateBtn, mediaBtn};
        for (int i = 0; i < navBtns.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            if (i > 0) lp.leftMargin = UiTheme.dp(this, 4);
            navRow.addView(navBtns[i], lp);
        }
        navScroll.addView(navRow);
        UiTheme.add(this, root, navScroll, 6);

        // Address Bar + Go
        LinearLayout addrRow = UiTheme.horizontal(this);
        urlInput = new EditText(this);
        urlInput.setText("");
        urlInput.setHint("Search or enter URL…");
        urlInput.setTextColor(UiTheme.TEXT_PRIMARY);
        urlInput.setHintTextColor(UiTheme.TEXT_MUTED);
        urlInput.setTextSize(13);
        urlInput.setSingleLine(true);
        urlInput.setImeOptions(EditorInfo.IME_ACTION_GO);
        urlInput.setPadding(UiTheme.dp(this, 10), UiTheme.dp(this, 8), UiTheme.dp(this, 10), UiTheme.dp(this, 8));
        urlInput.setBackground(UiTheme.outlinedRounded(UiTheme.CARD, UiTheme.BORDER, 10, this));
        urlInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_GO
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                navigateTo(urlInput.getText().toString(), false);
                return true;
            }
            return false;
        });

        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        addrRow.addView(urlInput, uLp);

        Button goBtn = UiTheme.primaryButton(this, "Go", () -> navigateTo(urlInput.getText().toString(), false));
        goBtn.setTextSize(13);
        goBtn.setPadding(UiTheme.dp(this, 12), UiTheme.dp(this, 8), UiTheme.dp(this, 12), UiTheme.dp(this, 8));
        LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        gLp.leftMargin = UiTheme.dp(this, 6);
        addrRow.addView(goBtn, gLp);
        UiTheme.add(this, root, addrRow, 6);

        UiTheme.add(this, root, UiTheme.row2(this,
                UiTheme.compactButton(this, "Save bookmark", this::saveBookmark),
                UiTheme.compactButton(this, "Saved bookmarks", this::showBookmarks)), 4);

        LinearLayout workspace = UiTheme.horizontal(this);
        Button[] workspaceButtons = {
                UiTheme.compactButton(this, "FS TUBE",
                        () -> startActivity(new Intent(this, FsTubeActivity.class))),
                UiTheme.compactButton(this, "AI Companion",
                        () -> webBrainCompanion.open(webView, privateMode)),
                UiTheme.compactButton(this, "Downloads", this::showDownloadHistoryDialog)
        };
        for (Button action : workspaceButtons) {
            LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
            if (workspace.getChildCount() > 0) cell.leftMargin = UiTheme.dp(this, 6);
            workspace.addView(action, cell);
        }
        UiTheme.add(this, root, workspace, 6);

        // Quick Bookmarks Strip
        HorizontalScrollView bmScroll = new HorizontalScrollView(this);
        bmScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout bmRow = UiTheme.horizontal(this);
        Button searchTab = UiTheme.primaryButton(this, "Forge Sentinel Search", this::loadFsHome);
        bmRow.addView(searchTab);
        addBookmarkChip(bmRow, "Google", "https://www.google.com");
        addBookmarkChip(bmRow, "GitHub", "https://github.com");
        addBookmarkChip(bmRow, "Forge Sentinel", "https://forge-sentinel.vlmilan24.workers.dev/");
        bmScroll.addView(bmRow);
        UiTheme.add(this, root, bmScroll, 6);

        pageProgress = UiTheme.meter(this);
        pageProgress.setVisibility(View.GONE);
        UiTheme.add(this, root, pageProgress, 4);

        // WebView (Hardened like Forge Sentinel Desktop)
        webView = new WebView(this);
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setBuiltInZoomControls(true);
        ws.setDisplayZoomControls(false);
        ws.setUseWideViewPort(true);
        ws.setLoadWithOverviewMode(true);
        ws.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        ws.setAllowFileAccess(false);
        ws.setAllowContentAccess(false);
        ws.setGeolocationEnabled(false);
        ws.setSaveFormData(false);
        ws.setSafeBrowsingEnabled(true);
        ws.setJavaScriptCanOpenWindowsAutomatically(false);
        ws.setSupportMultipleWindows(true);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (request == null || request.getUrl() == null) return false;
                String url = request.getUrl().toString();
                String lower = url.toLowerCase(java.util.Locale.US);

                if (lower.startsWith("fs://downloads")) {
                    openDownloadManager("", "", "");
                    return true;
                }
                if ("fs".equals(request.getUrl().getScheme()) && "go".equals(request.getUrl().getHost())) {
                    if (!request.isForMainFrame() || !FS_HOME_URL.equals(view.getUrl())) return true;
                    String q = request.getUrl().getQueryParameter("q");
                    if (q != null) navigateTo(q, false);
                    return true;
                }
                if (lower.startsWith("magnet:")) {
                    openDownloadManager(url, "Magnet Link", "application/x-bittorrent");
                    return true;
                }
                if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
                    blockedCount++;
                    handler.post(() -> {
                        shieldBtn.setText("Shield (" + blockedCount + ")");
                        Toast.makeText(BrowserActivity.this, "Blocked external scheme redirect", Toast.LENGTH_SHORT).show();
                    });
                    return true;
                }

                String targetHost = request.getUrl().getHost() != null ? request.getUrl().getHost().toLowerCase(java.util.Locale.US) : "";
                boolean isDownloadRedirect = lower.contains(".torrent") || lower.contains("torrent")
                        || lower.endsWith(".mp4") || lower.endsWith(".mp3") || lower.endsWith(".m4a")
                        || lower.endsWith(".zip") || lower.endsWith(".apk") || lower.endsWith(".pdf");
                if (redirectGuardEnabled && !request.hasGesture() && !request.isRedirect()
                        && !isDownloadRedirect && !targetHost.isEmpty()
                        && !targetHost.equals(allowedHost) && !targetHost.endsWith("." + allowedHost)) {
                    blockedCount++;
                    handler.post(() -> {
                        shieldBtn.setText("Shield (" + blockedCount + ")");
                        Toast.makeText(BrowserActivity.this, "Blocked auto-redirect to " + targetHost, Toast.LENGTH_SHORT).show();
                    });
                    return true;
                }

                if (request.hasGesture() && !targetHost.isEmpty()) {
                    allowedHost = targetHost;
                }
                return false;
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                detectedMediaUrls.clear();
                handler.post(() -> {
                    if (urlInput != null) {
                        if (url == null || url.startsWith("fs://") || "about:blank".equals(url)) {
                            urlInput.setText("");
                        } else {
                            urlInput.setText(url);
                        }
                    }
                    updateMediaButton();
                });
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                String reqUrl = request != null && request.getUrl() != null ? request.getUrl().toString() : null;
                if (shieldEnabled && BrowserShield.isTrackerHost(reqUrl)) {
                    blockedCount++;
                    handler.post(() -> shieldBtn.setText("Shield (" + blockedCount + ")"));
                    return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
                }
                if (BrowserShield.isMediaUrl(reqUrl)) {
                    detectedMediaUrls.add(reqUrl);
                    DownloadProEngine.addSniffedMedia(reqUrl, null);
                    handler.post(BrowserActivity.this::updateMediaButton);
                }
                return super.shouldInterceptRequest(view, request);
            }

            @Override
            public void onLoadResource(WebView view, String url) {
                if (BrowserShield.isMediaUrl(url)) {
                    detectedMediaUrls.add(url);
                    DownloadProEngine.addSniffedMedia(url, null);
                    updateMediaButton();
                }
                super.onLoadResource(view, url);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (url != null && !url.startsWith("fs://")) {
                    scanPageForMedia(null);
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                blockedCount++;
                handler.post(() -> {
                    shieldBtn.setText("Shield (" + blockedCount + ")");
                    Toast.makeText(BrowserActivity.this, "Blocked popup window", Toast.LENGTH_SHORT).show();
                });
                return false;
            }

            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                if (newProgress < 100) {
                    pageProgress.setVisibility(View.VISIBLE);
                    pageProgress.setProgress(newProgress);
                } else {
                    pageProgress.setVisibility(View.GONE);
                }
            }
        });

        webView.setDownloadListener((url, userAgent, contentDisposition, mimeType, contentLength) ->
                promptSave32Segment(url, URLUtil.guessFileName(url, contentDisposition, mimeType), mimeType));

        LinearLayout.LayoutParams wvLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(webView, wvLp);

        setContentView(root);
        String initialUrl = getIntent() != null ? getIntent().getStringExtra(EXTRA_OPEN_URL) : null;
        if (initialUrl != null && !initialUrl.trim().isEmpty()) {
            navigateTo(initialUrl.trim(), false);
        } else {
            loadFsHome();
        }
    }

    private void loadFsHome() {
        allowedHost = "";
        if (urlInput != null) urlInput.setText("");
        webView.loadDataWithBaseURL(FS_HOME_URL, buildFsHomeHtml(), "text/html", "UTF-8", FS_HOME_URL);
    }

    private String buildFsHomeHtml() {
        List<DownloadHistory.Entry> recent = DownloadHistory.list(this);
        StringBuilder dlRows = new StringBuilder();
        int max = Math.min(4, recent.size());
        if (max == 0) {
            dlRows.append("<div class='muted'>No downloads yet. Any download link or magnet opens in 32-Segment Download Manager.</div>");
        } else {
            for (int i = 0; i < max; i++) {
                DownloadHistory.Entry e = recent.get(i);
                dlRows.append("<div class='item'><b>").append(escapeHtml(e.fileName))
                        .append("</b><br/><span class='muted'>").append(escapeHtml(e.summary)).append("</span></div>");
            }
        }

        return "<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'/>"
                + "<style>"
                + "body{margin:0;padding:18px;background:#08090b;color:#f2f2f2;font-family:system-ui,sans-serif;color-scheme:dark;}"
                + ".logo{font-size:22px;font-weight:800;letter-spacing:0.5px;color:#f2f2f2;}"
                + ".logo span{color:#ff6400;}"
                + ".sub{font-size:12px;color:#abb2be;margin-top:4px;margin-bottom:14px;}"
                + ".pills{display:flex;flex-wrap:wrap;gap:6px;margin-bottom:16px;}"
                + ".pill{font-size:11px;font-weight:700;padding:4px 9px;border-radius:8px;background:#14171c;border:1px solid #2f343e;color:#7cedaa;}"
                + ".card{background:#14171c;border:1px solid #2f343e;border-radius:10px;padding:14px;margin-bottom:12px;}"
                + ".lbl{font-size:11px;font-weight:700;color:#abb2be;margin-bottom:8px;letter-spacing:0.5px;}"
                + ".search{display:flex;gap:8px;}"
                + "input{flex:1;min-width:0;padding:11px 12px;border-radius:10px;border:1px solid #2f343e;background:#1b1f26;color:#f2f2f2;font-size:14px;}"
                + "button{padding:11px 16px;border-radius:10px;border:0;background:#ff6400;color:#08090b;font-weight:700;font-size:14px;}"
                + ".grid{display:grid;grid-template-columns:1fr 1fr;gap:8px;}"
                + ".tile{display:block;text-decoration:none;background:#1b1f26;border:1px solid #2f343e;border-radius:10px;padding:12px;color:#f2f2f2;font-size:13px;font-weight:700;text-align:center;}"
                + ".tile.accent{background:#ff6400;border-color:#ff6400;color:#08090b;}"
                + ".item{padding:8px 0;border-top:1px solid #2f343e;font-size:13px;}"
                + ".muted{font-size:12px;color:#abb2be;}"
                + "</style></head><body>"
                + "<div class='logo'>FORGE <span>SENTINEL</span> BROWSER</div>"
                + "<div class='sub'>Mobile Hardened WebView · Anti-Redirect · 32-Segment Engine</div>"
                + "<div class='pills'>"
                + "<div class='pill'>Shield: " + (shieldEnabled ? "ON" : "OFF") + "</div>"
                + "<div class='pill'>No-Redirect: " + (redirectGuardEnabled ? "ON" : "OFF") + "</div>"
                + "<div class='pill'>32-Seg Accelerator</div>"
                + "</div>"
                + "<div class='card'><div class='lbl'>FORGE SENTINEL SEARCH</div>"
                + "<form class='search' action='fs://go' method='get'>"
                + "<input name='q' aria-label='Forge Sentinel Search' placeholder='Search the web or enter an address'/>"
                + "<button type='submit'>Search</button></form></div>"
                + "<div class='card'><div class='lbl'>QUICK ACCESS</div><div class='grid'>"
                + "<a class='tile accent' href='fs://downloads'>Download Manager</a>"
                + "<a class='tile' href='https://forge-sentinel.vlmilan24.workers.dev/'>Forge Sentinel</a>"
                + "<a class='tile' href='https://github.com'>GitHub</a>"
                + "</div></div>"
                + "<div class='card'><div class='lbl'>RECENT DOWNLOADS</div>" + dlRows + "</div>"
                + "</body></html>";
    }

    private static String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void toggleShield() {
        shieldEnabled = !shieldEnabled;
        shieldBtn.setText(shieldEnabled ? "Shield (" + blockedCount + ")" : "Shield: OFF");
        Toast.makeText(this, shieldEnabled ? "Tracker Shield enabled" : "Tracker Shield paused", Toast.LENGTH_SHORT).show();
    }

    private void toggleRedirectGuard() {
        redirectGuardEnabled = !redirectGuardEnabled;
        redirectBtn.setText(redirectGuardEnabled ? "No-Redirect: ON" : "No-Redirect: OFF");
        Toast.makeText(this, redirectGuardEnabled ? "Anti-Redirect Guard ON" : "Anti-Redirect Guard OFF", Toast.LENGTH_SHORT).show();
    }

    private void handleMagnetLink(String magnetUrl) {
        new AlertDialog.Builder(this)
                .setTitle("Magnet / Torrent Link")
                .setMessage(magnetUrl)
                .setPositiveButton("Open in Torrent App", (d, w) -> {
                    if (!TorrentHelper.openMagnetInClient(this, magnetUrl)) {
                        Toast.makeText(this, "No torrent client app installed on this device. Magnet copied instead.", Toast.LENGTH_LONG).show();
                        copyText("Magnet Link", magnetUrl);
                    }
                })
                .setNeutralButton("Copy Magnet", (d, w) -> copyText("Magnet Link", magnetUrl))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void copyText(String label, String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText(label, text));
            Toast.makeText(this, label + " copied to clipboard", Toast.LENGTH_SHORT).show();
        }
    }

    private void togglePrivateMode() {
        privateMode = !privateMode;
        privateBtn.setText(privateMode ? "Private: ON" : "Private: OFF");
        if (privateMode) {
            Toast.makeText(this, "Private mode ON — history & cookies cleared on exit", Toast.LENGTH_SHORT).show();
        } else {
            wipeBrowsingData();
            Toast.makeText(this, "Private mode OFF — session data wiped", Toast.LENGTH_SHORT).show();
        }
    }

    private void wipeBrowsingData() {
        try {
            webView.clearHistory();
            webView.clearCache(true);
            webView.clearFormData();
            CookieManager.getInstance().removeAllCookies(null);
            CookieManager.getInstance().flush();
            WebStorage.getInstance().deleteAllData();
        } catch (Exception ignored) {}
    }

    private void updateMediaButton() {
        if (mediaBtn != null) {
            mediaBtn.setText("Media (" + detectedMediaUrls.size() + ")");
        }
    }

    private void scanPageForMedia(Runnable afterScan) {
        if (webView == null) {
            if (afterScan != null) afterScan.run();
            return;
        }
        String js = "(function(){var r=[];var els=document.querySelectorAll('video,audio,source,a[href]');"
                + "for(var i=0;i<els.length;i++){var u=els[i].currentSrc||els[i].src||els[i].href||'';"
                + "if(u&&(u.indexOf('http')===0||u.indexOf('magnet:')===0))r.push(u);}"
                + "var m=document.querySelector('meta[property=\"og:video\"],meta[property=\"og:audio\"]');"
                + "if(m&&m.content)r.push(m.content);"
                + "return JSON.stringify(r.slice(0,80));})();";
        webView.evaluateJavascript(js, value -> {
            try {
                if (value != null && !"null".equals(value)) {
                    String unquoted = new org.json.JSONTokener(value).nextValue().toString();
                    org.json.JSONArray arr = new org.json.JSONArray(unquoted);
                    for (int i = 0; i < arr.length(); i++) {
                        String u = arr.optString(i, "");
                        if (u.startsWith("magnet:") || BrowserShield.isMediaUrl(u)) {
                            detectedMediaUrls.add(u);
                        }
                    }
                    updateMediaButton();
                }
            } catch (Exception ignored) {}
            if (afterScan != null) afterScan.run();
        });
    }

    private void showDetectedMediaDialog() {
        scanPageForMedia(() -> {
            if (detectedMediaUrls.isEmpty()) {
                Toast.makeText(this, "No downloadable media links detected on this page yet. Start playing a video/audio or tap a link.", Toast.LENGTH_LONG).show();
                return;
            }
            List<String> urls = new ArrayList<>(detectedMediaUrls);
            String[] labels = new String[urls.size()];
            for (int i = 0; i < urls.size(); i++) {
                String u = urls.get(i);
                String tag = BrowserShield.guessMediaFormatTag(u);
                String guess = u.startsWith("magnet:") ? "Magnet Link" : URLUtil.guessFileName(u, null, null);
                labels[i] = "[" + tag + "] " + guess + "\n" + u;
            }
            new AlertDialog.Builder(this)
                    .setTitle("Send Media to Downloads (" + urls.size() + ")")
                    .setItems(labels, (d, which) -> {
                        String u = urls.get(which);
                        String guess = u.startsWith("magnet:") ? "Magnet Link" : URLUtil.guessFileName(u, null, null);
                        openDownloadManager(u, guess, "*/*");
                    })
                    .setPositiveButton("Close", null)
                    .show();
        });
    }

    private void showDownloadHistoryDialog() {
        openDownloadManager("", "", "");
    }

    private void promptSave32Segment(String url, String fileName, String mimeType) {
        openDownloadManager(url, fileName, mimeType);
    }

    private void openDownloadManager(String url, String fileName, String mimeType) {
        Intent i = new Intent(this, DownloadManagerActivity.class);
        if (url != null && !url.isEmpty()) {
            i.putExtra(DownloadManagerActivity.EXTRA_URL, url);
            try {
                String cookie = !privateMode && url.startsWith("https://")
                        ? CookieManager.getInstance().getCookie(url) : null;
                if (cookie != null && !cookie.isEmpty()) {
                    i.putExtra(DownloadManagerActivity.EXTRA_COOKIE, cookie);
                }
            } catch (Exception ignored) {}
            if (!privateMode && webView != null && webView.getUrl() != null) {
                try {
                    java.net.URI file = DownloadSource.webUrl(url);
                    java.net.URI page = DownloadSource.webUrl(webView.getUrl());
                    if (DownloadSource.sameOrigin(file, page)) {
                        i.putExtra(DownloadManagerActivity.EXTRA_REFERER,
                                page.getScheme() + "://" + page.getAuthority() + "/");
                    }
                } catch (IllegalArgumentException ignored) {
                    // Built-in pages and magnets have no HTTP origin.
                }
            }
        }
        if (fileName != null && !fileName.isEmpty()) i.putExtra(DownloadManagerActivity.EXTRA_FILENAME, fileName);
        if (mimeType != null && !mimeType.isEmpty()) i.putExtra(DownloadManagerActivity.EXTRA_MIME, mimeType);
        startActivity(i);
    }

    private static final String BOOKMARK_PREFS = "fs_browser_bookmarks";
    private static final String BOOKMARK_URLS = "saved_urls";

    private java.util.Set<String> bookmarks() {
        return new java.util.TreeSet<>(getSharedPreferences(BOOKMARK_PREFS, MODE_PRIVATE)
                .getStringSet(BOOKMARK_URLS, java.util.Collections.emptySet()));
    }

    private void persistBookmarks(java.util.Set<String> entries) {
        getSharedPreferences(BOOKMARK_PREFS, MODE_PRIVATE).edit()
                .putStringSet(BOOKMARK_URLS, entries).apply();
    }

    private void saveBookmark() {
        if (privateMode) {
            Toast.makeText(this, "Bookmarks are disabled in private mode.", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            String url = DownloadSource.webUrl(urlInput.getText().toString().trim()).toASCIIString();
            if (url.length() > 4096) throw new IllegalArgumentException("Address is too long");
            java.util.Set<String> entries = bookmarks();
            if (entries.size() >= 500 && !entries.contains(url)) {
                Toast.makeText(this, "Remove a bookmark before adding another.", Toast.LENGTH_SHORT).show();
                return;
            }
            entries.add(url);
            persistBookmarks(entries);
            Toast.makeText(this, "Bookmark saved", Toast.LENGTH_SHORT).show();
        } catch (IllegalArgumentException invalid) {
            Toast.makeText(this, "Enter a complete HTTP or HTTPS address first.", Toast.LENGTH_SHORT).show();
        }
    }

    private void showBookmarks() {
        String[] urls = bookmarks().toArray(new String[0]);
        AlertDialog.Builder list = new AlertDialog.Builder(this).setTitle("Saved bookmarks")
                .setNegativeButton("Close", null);
        if (urls.length == 0) {
            list.setMessage("No saved bookmarks. Enter a URL and tap Save bookmark.");
        } else {
            list.setItems(urls, (dialog, index) -> new AlertDialog.Builder(this)
                    .setTitle("Bookmark").setMessage(urls[index])
                    .setPositiveButton("Open", (d, w) -> navigateTo(urls[index], false))
                    .setNeutralButton("Remove", (d, w) -> {
                        java.util.Set<String> entries = bookmarks();
                        entries.remove(urls[index]);
                        persistBookmarks(entries);
                        showBookmarks();
                    }).setNegativeButton("Cancel", null).show());
        }
        list.show();
    }

    private void addBookmarkChip(LinearLayout row, String label, String url) {
        Button b = UiTheme.compactButton(this, label, () -> navigateTo(url, true));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.rightMargin = UiTheme.dp(this, 6);
        row.addView(b, lp);
    }

    private void navigateTo(String raw, boolean skipSafetyPrompt) {
        if (raw == null) return;
        String input = raw.trim();
        if (input.isEmpty()) return;
        if (input.regionMatches(true, 0, "magnet:", 0, 7)) {
            openDownloadManager("magnet:" + input.substring(7), "Magnet Link", "application/x-bittorrent");
            return;
        }
        String target;
        if (input.startsWith("http://") || input.startsWith("https://")) {
            target = input;
        } else if (input.contains(".") && !input.contains(" ")) {
            target = "https://" + input;
        } else {
            target = "https://www.google.com/search?q=" + Uri.encode(input);
        }

        if (!skipSafetyPrompt) {
            String warning = BrowserShield.checkUrlSafety(target);
            if (warning != null) {
                new AlertDialog.Builder(this)
                        .setTitle("Link Safety Warning")
                        .setMessage(warning + "\n\nURL: " + target)
                        .setPositiveButton("Open anyway", (d, w) -> {
                            updateAllowedHost(target);
                            webView.loadUrl(target);
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
                return;
            }
        }
        updateAllowedHost(target);
        webView.loadUrl(target);
    }

    private void updateAllowedHost(String url) {
        try {
            String h = Uri.parse(url).getHost();
            if (h != null && !h.isEmpty()) {
                allowedHost = h.toLowerCase(java.util.Locale.US);
            }
        } catch (Exception ignored) {}
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) {
            webView.onResume();
            webView.resumeTimers();
        }
    }

    @Override
    protected void onPause() {
        if (webView != null) {
            webView.onPause();
            webView.pauseTimers();
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        webBrainCompanion.close();
        handler.removeCallbacksAndMessages(null);
        if (privateMode) {
            wipeBrowsingData();
        }
        if (webView != null) {
            webView.stopLoading();
            webView.removeAllViews();
            webView.destroy();
        }
        super.onDestroy();
    }
}
