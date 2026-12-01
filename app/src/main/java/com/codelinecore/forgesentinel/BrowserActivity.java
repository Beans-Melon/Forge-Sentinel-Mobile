package com.codelinecore.forgesentinel;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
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
    private static final String HOME_URL = "https://duckduckgo.com";
    private static final int REQ_SAVE_BROWSER_DOWNLOAD = 5101;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService dlExecutor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean dlCancel = new AtomicBoolean(false);
    private final Set<String> detectedMediaUrls = new LinkedHashSet<>();

    private EditText urlInput;
    private ProgressBar pageProgress;
    private WebView webView;
    private Button shieldBtn;
    private Button redirectBtn;
    private Button privateBtn;
    private Button mediaBtn;

    private LinearLayout downloadPanel;
    private SegmentProgressView downloadSegments;
    private TextView downloadStatus;
    private Button downloadCancelBtn;

    private String pendingDownloadUrl;
    private String pendingDownloadName = "download.bin";
    private String allowedHost = "duckduckgo.com";
    private boolean downloading;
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
        int padH = UiTheme.dp(this, 10);
        int padTop = UiTheme.dp(this, 10);
        int padBot = UiTheme.dp(this, 10);
        root.setPadding(padH, padTop, padH, padBot);

        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets sys = insets.getInsets(WindowInsets.Type.systemBars());
                v.setPadding(padH + sys.left, padTop + sys.top, padH + sys.right, padBot + sys.bottom);
                return insets;
            });
        }

        // Top Navigation & Feature Bar
        HorizontalScrollView navScroll = new HorizontalScrollView(this);
        navScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout navRow = UiTheme.horizontal(this);

        Button closeBtn = UiTheme.compactButton(this, "✕", this::finish);
        Button backBtn = UiTheme.compactButton(this, "←", () -> {
            if (webView.canGoBack()) webView.goBack();
        });
        Button fwdBtn = UiTheme.compactButton(this, "→", () -> {
            if (webView.canGoForward()) webView.goForward();
        });
        Button reloadBtn = UiTheme.compactButton(this, "↻", () -> webView.reload());
        shieldBtn = UiTheme.compactButton(this, "Shield: ON", this::toggleShield);
        redirectBtn = UiTheme.compactButton(this, "No-Redirect: ON", this::toggleRedirectGuard);
        privateBtn = UiTheme.compactButton(this, "Private: OFF", this::togglePrivateMode);
        mediaBtn = UiTheme.compactButton(this, "Media (0)", this::showDetectedMediaDialog);
        Button historyBtn = UiTheme.compactButton(this, "Downloads", this::showDownloadHistoryDialog);

        Button[] navBtns = {closeBtn, backBtn, fwdBtn, reloadBtn, shieldBtn, redirectBtn, privateBtn, mediaBtn, historyBtn};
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
        urlInput.setText(HOME_URL);
        urlInput.setHint("Enter URL or search…");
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

        // Quick Bookmarks Strip
        HorizontalScrollView bmScroll = new HorizontalScrollView(this);
        bmScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout bmRow = UiTheme.horizontal(this);
        addBookmarkChip(bmRow, "DuckDuckGo", "https://duckduckgo.com");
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

                if (lower.startsWith("magnet:")) {
                    handleMagnetLink(url);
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
                if (redirectGuardEnabled && !request.hasGesture() && !targetHost.isEmpty()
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
                    if (urlInput != null && url != null) urlInput.setText(url);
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
                    handler.post(BrowserActivity.this::updateMediaButton);
                }
                return super.shouldInterceptRequest(view, request);
            }

            @Override
            public void onLoadResource(WebView view, String url) {
                if (BrowserShield.isMediaUrl(url)) {
                    detectedMediaUrls.add(url);
                    updateMediaButton();
                }
                super.onLoadResource(view, url);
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

        // Docked 32-Segment Download Bar at Bottom
        downloadPanel = UiTheme.card(this);
        downloadPanel.setVisibility(View.GONE);
        UiTheme.add(this, downloadPanel, UiTheme.text(this, "32-SEGMENT ACCELERATED DOWNLOAD", 11, UiTheme.ORANGE, true), 4);
        downloadSegments = new SegmentProgressView(this);
        UiTheme.add(this, downloadPanel, downloadSegments, 6);
        downloadStatus = UiTheme.text(this, "Preparing 32 segments…", 12, UiTheme.TEXT_PRIMARY, false);
        UiTheme.add(this, downloadPanel, downloadStatus, 6);
        downloadCancelBtn = UiTheme.compactButton(this, "Cancel download", () -> dlCancel.set(true));
        UiTheme.add(this, downloadPanel, downloadCancelBtn, 0);
        LinearLayout.LayoutParams dpLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dpLp.topMargin = UiTheme.dp(this, 6);
        root.addView(downloadPanel, dpLp);

        setContentView(root);
        String initialUrl = getIntent() != null ? getIntent().getStringExtra(EXTRA_OPEN_URL) : null;
        webView.loadUrl(initialUrl != null && !initialUrl.trim().isEmpty() ? initialUrl.trim() : HOME_URL);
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

    private void showDetectedMediaDialog() {
        if (detectedMediaUrls.isEmpty()) {
            Toast.makeText(this, "No direct media streams detected on this page yet.", Toast.LENGTH_SHORT).show();
            return;
        }
        List<String> urls = new ArrayList<>(detectedMediaUrls);
        String[] labels = new String[urls.size()];
        for (int i = 0; i < urls.size(); i++) {
            String u = urls.get(i);
            String guess = URLUtil.guessFileName(u, null, null);
            labels[i] = guess + "\n" + u;
        }
        new AlertDialog.Builder(this)
                .setTitle("Detected Media Streams (" + urls.size() + ")")
                .setItems(labels, (d, which) -> {
                    String u = urls.get(which);
                    promptSave32Segment(u, URLUtil.guessFileName(u, null, null), "*/*");
                })
                .setPositiveButton("Close", null)
                .show();
    }

    private void showDownloadHistoryDialog() {
        List<DownloadHistory.Entry> items = DownloadHistory.list(this);
        if (items.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("32-Segment Download History")
                    .setMessage("No downloads recorded yet.")
                    .setPositiveButton("Close", null)
                    .show();
            return;
        }
        String[] labels = new String[items.size()];
        for (int i = 0; i < items.size(); i++) {
            DownloadHistory.Entry e = items.get(i);
            labels[i] = (e.success ? "✓ " : "✕ ") + e.fileName + " (" + DownloadHistory.formatTimestamp(e.timestampMs) + ")\n" + e.summary;
        }
        new AlertDialog.Builder(this)
                .setTitle("Download History (" + items.size() + ")")
                .setItems(labels, (d, which) -> {
                    DownloadHistory.Entry e = items.get(which);
                    if (e.url != null && !e.url.isEmpty()) {
                        promptSave32Segment(e.url, e.fileName, "*/*");
                    }
                })
                .setNeutralButton("Clear history", (d, w) -> DownloadHistory.clear(this))
                .setPositiveButton("Close", null)
                .show();
    }

    private void promptSave32Segment(String url, String fileName, String mimeType) {
        if (downloading) {
            Toast.makeText(this, "A 32-segment download is already running", Toast.LENGTH_SHORT).show();
            return;
        }
        pendingDownloadUrl = url;
        pendingDownloadName = fileName != null && !fileName.isEmpty() ? fileName : "download.bin";
        try {
            Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            save.addCategory(Intent.CATEGORY_OPENABLE);
            save.setType(mimeType != null && !mimeType.isEmpty() ? mimeType : "*/*");
            save.putExtra(Intent.EXTRA_TITLE, pendingDownloadName);
            startActivityForResult(save, REQ_SAVE_BROWSER_DOWNLOAD);
        } catch (Exception e) {
            Toast.makeText(this, "Could not open save dialog", Toast.LENGTH_SHORT).show();
        }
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
        String target;
        if (input.startsWith("http://") || input.startsWith("https://")) {
            target = input;
        } else if (input.contains(".") && !input.contains(" ")) {
            target = "https://" + input;
        } else {
            target = "https://duckduckgo.com/?q=" + Uri.encode(input);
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
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SAVE_BROWSER_DOWNLOAD && resultCode == RESULT_OK && data != null && data.getData() != null) {
            start32SegmentDownload(pendingDownloadUrl, pendingDownloadName, data.getData());
        }
    }

    private void start32SegmentDownload(String url, String fileName, Uri outputUri) {
        downloading = true;
        dlCancel.set(false);
        downloadPanel.setVisibility(View.VISIBLE);
        downloadSegments.reset();
        downloadCancelBtn.setVisibility(View.VISIBLE);
        downloadStatus.setText("Connecting 32 segments…");

        dlExecutor.execute(() -> SegmentedDownloader.download(this, url, outputUri, dlCancel,
                new SegmentedDownloader.Listener() {
                    @Override
                    public void onProgress(float[] segProgress, int[] segStates, long downloadedBytes, long totalBytes, double speedBytesPerSec) {
                        handler.post(() -> {
                            downloadSegments.updateSegments(segProgress, segStates);
                            String totalStr = totalBytes > 0 ? (" / " + MobileTools.formatSize(totalBytes)) : "";
                            downloadStatus.setText(MobileTools.formatSize(downloadedBytes) + totalStr
                                    + " · " + MobileTools.formatSize((long) speedBytesPerSec) + "/s");
                        });
                    }

                    @Override
                    public void onFinished(String summary, boolean success) {
                        DownloadHistory.add(BrowserActivity.this, fileName, url, summary, success);
                        handler.post(() -> {
                            downloading = false;
                            downloadCancelBtn.setVisibility(View.GONE);
                            downloadStatus.setText(summary);
                            Toast.makeText(BrowserActivity.this, summary, Toast.LENGTH_LONG).show();
                            if (success && fileName.toLowerCase(java.util.Locale.US).endsWith(".torrent")) {
                                showTorrentReadyDialog(outputUri);
                            }
                        });
                    }
                }));
    }

    private void showTorrentReadyDialog(Uri torrentUri) {
        try {
            TorrentHelper.TorrentInfo info = TorrentHelper.parseTorrent(this, torrentUri);
            String msg = "Name: " + info.name
                    + "\nSize: " + MobileTools.formatSize(info.totalBytes)
                    + "\nFiles: " + info.fileCount
                    + "\nInfo-Hash: " + info.infoHashHex;
            new AlertDialog.Builder(this)
                    .setTitle("Torrent Ready")
                    .setMessage(msg)
                    .setPositiveButton("Open in Torrent App", (d, w) -> {
                        if (!TorrentHelper.openMagnetInClient(this, info.magnetUri)) {
                            Toast.makeText(this, "No torrent client app installed. Magnet link copied!", Toast.LENGTH_LONG).show();
                            copyText("Magnet Link", info.magnetUri);
                        }
                    })
                    .setNeutralButton("Copy Magnet", (d, w) -> copyText("Magnet Link", info.magnetUri))
                    .setNegativeButton("Close", null)
                    .show();
        } catch (Exception e) {
            Toast.makeText(this, "Saved .torrent file", Toast.LENGTH_SHORT).show();
        }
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
    protected void onDestroy() {
        dlCancel.set(true);
        if (privateMode) {
            wipeBrowsingData();
        }
        if (webView != null) {
            webView.destroy();
        }
        super.onDestroy();
    }
}
