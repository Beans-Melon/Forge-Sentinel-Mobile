package com.codelinecore.forgesentinel;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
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
import android.view.WindowInsets;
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
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.browser.customtabs.CustomTabsClient;
import androidx.browser.customtabs.CustomTabsIntent;

import java.io.ByteArrayInputStream;
import java.net.URI;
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
    private static final int REQ_PICK_WALLPAPER = 7301;
    private static final String WALLPAPER_FILE_NAME = "fs_browser_wallpaper.jpg";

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
    private LinearLayout browserMenuDrawer;
    private LinearLayout topChromeContainer;
    private boolean topChromeRolledUp;
    private float topChromeHiddenFraction;
    private ValueAnimator topChromeAnimator;
    private AlertDialog browserHandoffDialog;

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

        getWindow().setDecorFitsSystemWindows(false);

        FrameLayout rootFrame = new FrameLayout(this);
        rootFrame.setBackgroundColor(UiTheme.BG);

        topChromeContainer = UiTheme.vertical(this);
        topChromeContainer.setBackgroundColor(UiTheme.BG);
        topChromeContainer.setElevation(UiTheme.dp(this, 6));
        LinearLayout root = topChromeContainer;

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
        Button menuToggleBtn = UiTheme.compactButton(this, "☰ Menu", this::toggleBrowserMenuDrawer);
        Button settingsBtn = UiTheme.compactButton(this, "⚙ Settings", this::showBrowserUiSettingsDialog);

        Button[] navBtns = {closeBtn, homeBtn, backBtn, fwdBtn, reloadBtn, menuToggleBtn, shieldBtn, redirectBtn, privateBtn, mediaBtn, settingsBtn};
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

        // Collapsible Browser Menu Drawer (toggled via single "☰ Menu" button in the top bar)
        browserMenuDrawer = UiTheme.card(this);
        browserMenuDrawer.setVisibility(View.GONE);

        UiTheme.add(this, browserMenuDrawer, UiTheme.row2(this,
                UiTheme.compactButton(this, "Save bookmark", () -> { collapseBrowserMenuDrawer(); saveBookmark(); }),
                UiTheme.compactButton(this, "Saved bookmarks", () -> { collapseBrowserMenuDrawer(); showBookmarks(); })), 6);

        LinearLayout workspace = UiTheme.horizontal(this);
        Button[] workspaceButtons = {
                UiTheme.compactButton(this, "FS TUBE",
                        () -> { collapseBrowserMenuDrawer(); startActivity(new Intent(this, FsTubeActivity.class)); }),
                UiTheme.compactButton(this, "AI Companion",
                        () -> { collapseBrowserMenuDrawer(); webBrainCompanion.open(webView, privateMode); }),
                UiTheme.compactButton(this, "Downloads", () -> { collapseBrowserMenuDrawer(); showDownloadHistoryDialog(); })
        };
        for (Button action : workspaceButtons) {
            LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
            if (workspace.getChildCount() > 0) cell.leftMargin = UiTheme.dp(this, 6);
            workspace.addView(action, cell);
        }
        UiTheme.add(this, browserMenuDrawer, workspace, 6);
        UiTheme.add(this, browserMenuDrawer,
                UiTheme.compactButton(this, "Open in browser", () -> {
                    collapseBrowserMenuDrawer();
                    offerBrowserHandoff(webView.getUrl(), false);
                }), 6);

        // Quick Bookmarks Strip inside Drawer
        HorizontalScrollView bmScroll = new HorizontalScrollView(this);
        bmScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout bmRow = UiTheme.horizontal(this);
        Button searchTab = UiTheme.primaryButton(this, "Forge Sentinel Search", () -> { collapseBrowserMenuDrawer(); loadFsHome(); });
        bmRow.addView(searchTab);
        addBookmarkChip(bmRow, "Google", "https://www.google.com");
        addBookmarkChip(bmRow, "GitHub", "https://github.com");
        addBookmarkChip(bmRow, "Forge Sentinel", "https://forge-sentinel.vlmilan24.workers.dev/");
        bmScroll.addView(bmRow);
        UiTheme.add(this, browserMenuDrawer, bmScroll, 0);

        UiTheme.add(this, root, browserMenuDrawer, 6);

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

                if (request.isForMainFrame() && (request.hasGesture() || request.isRedirect())
                        && BrowserHandoff.isGoogleSignIn(url)
                        && !BrowserHandoff.isGoogleAccountPage(view.getUrl())) {
                    offerBrowserHandoff(view.getUrl(), true);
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
                rollTopPanelDown();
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
                    if ((url.startsWith("http://") || url.startsWith("https://")) && isAutoTranslateEnabled()) {
                        translateWebViewPage(view, false);
                    }
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                if (isUserGesture && !privateMode && BrowserHandoff.httpsPage(view.getUrl()) != null) {
                    offerBrowserHandoff(view.getUrl(), true);
                } else {
                    blockedCount++;
                    shieldBtn.setText("Shield (" + blockedCount + ")");
                    Toast.makeText(BrowserActivity.this, "Blocked popup window", Toast.LENGTH_SHORT).show();
                }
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

        final int scrollThresholdPx = UiTheme.dp(this, 16);
        final int minScrollPx = UiTheme.dp(this, 32);
        final int[] scrollDistance = {0};
        webView.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) -> {
            if (topChromeAnimator != null && topChromeAnimator.isRunning()) return;
            WindowInsets insets = rootFrame.getRootWindowInsets();
            if (urlInput.hasFocus() && insets != null && insets.isVisible(WindowInsets.Type.ime())) return;

            int delta = scrollY - oldScrollY;
            if (delta == 0) return;
            if (scrollY <= UiTheme.dp(this, 4)) {
                scrollDistance[0] = 0;
                rollTopPanelDown();
                return;
            }
            if (Integer.signum(delta) != Integer.signum(scrollDistance[0])) scrollDistance[0] = 0;
            scrollDistance[0] += delta;
            if (scrollDistance[0] >= scrollThresholdPx && scrollY > minScrollPx && !topChromeRolledUp) {
                scrollDistance[0] = 0;
                rollTopPanelUp();
            } else if (scrollDistance[0] <= -scrollThresholdPx && topChromeRolledUp) {
                scrollDistance[0] = 0;
                rollTopPanelDown();
            } else {
                scrollDistance[0] = Math.max(-scrollThresholdPx, Math.min(scrollDistance[0], scrollThresholdPx));
            }
        });

        // Double-tap anywhere on screen smoothly rolls the top panel out from the top
        final android.view.GestureDetector doubleTapDetector = new android.view.GestureDetector(
                this,
                new android.view.GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onDoubleTap(android.view.MotionEvent e) {
                        if (topChromeRolledUp) {
                            rollTopPanelDown();
                        }
                        return false;
                    }
                });
        webView.setOnTouchListener((v, event) -> {
            doubleTapDetector.onTouchEvent(event);
            return false;
        });

        rootFrame.addView(webView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        rootFrame.addView(topChromeContainer, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        topChromeContainer.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (b - t != oldB - oldT) applyChromeViewport();
        });

        rootFrame.setOnApplyWindowInsetsListener((view, insets) -> {
            android.graphics.Insets safe = insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return WindowInsets.CONSUMED;
        });

        setContentView(rootFrame);
        rootFrame.requestApplyInsets();
        applyTopChromeOffset();

        String initialUrl = getIntent() != null ? getIntent().getStringExtra(EXTRA_OPEN_URL) : null;
        if (initialUrl != null && !initialUrl.trim().isEmpty()) {
            navigateTo(initialUrl.trim(), false);
        } else {
            loadFsHome();
        }
    }

    private int getTopPanelOffsetDp() {
        return getSharedPreferences("fs_browser_ui", MODE_PRIVATE).getInt("top_panel_offset_dp", 6);
    }

    private void applyTopChromeOffset() {
        if (topChromeContainer == null) return;
        int padH = UiTheme.dp(this, 10);
        topChromeContainer.setPadding(
                padH, UiTheme.dp(this, getTopPanelOffsetDp()), padH, UiTheme.dp(this, 4));
    }

    private void rollTopPanelUp() {
        if (topChromeRolledUp) return;
        collapseBrowserMenuDrawer();
        animateTopPanel(true);
    }

    private void rollTopPanelDown() {
        if (topChromeRolledUp) animateTopPanel(false);
    }

    private void animateTopPanel(boolean hide) {
        topChromeRolledUp = hide;
        if (topChromeAnimator != null) topChromeAnimator.cancel();
        topChromeContainer.setVisibility(View.VISIBLE);
        topChromeAnimator = ValueAnimator.ofFloat(topChromeHiddenFraction, hide ? 1f : 0f);
        topChromeAnimator.setDuration(220L);
        topChromeAnimator.setInterpolator(new android.view.animation.DecelerateInterpolator());
        topChromeAnimator.addUpdateListener(animation -> {
            topChromeHiddenFraction = (Float) animation.getAnimatedValue();
            applyChromeViewport();
        });
        topChromeAnimator.start();
    }

    private void applyChromeViewport() {
        int height = topChromeContainer.getHeight();
        int visibleHeight = Math.round(height * (1f - topChromeHiddenFraction));
        topChromeContainer.setTranslationY(visibleHeight - height);
        topChromeContainer.setVisibility(topChromeHiddenFraction >= 1f ? View.INVISIBLE : View.VISIBLE);
        FrameLayout.LayoutParams page = (FrameLayout.LayoutParams) webView.getLayoutParams();
        // The WebView owns the remaining native viewport, including for fixed-position site headers.
        if (page.topMargin != visibleHeight) {
            page.topMargin = visibleHeight;
            webView.setLayoutParams(page);
        }
    }

    private void offerBrowserHandoff(String source, boolean forSignIn) {
        if (privateMode) {
            Toast.makeText(this, "Open this site from a regular tab to use another browser.", Toast.LENGTH_SHORT).show();
            return;
        }
        URI page = BrowserHandoff.httpsPage(source);
        if (page == null || BrowserHandoff.isGoogleSignIn(source)) {
            Toast.makeText(this, "Open a secure site before using another browser.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (isFinishing() || isDestroyed() || (browserHandoffDialog != null && browserHandoffDialog.isShowing())) return;
        browserHandoffDialog = new AlertDialog.Builder(this)
                .setTitle(forSignIn ? "Continue in a browser tab?" : "Open in a browser tab?")
                .setMessage("Open " + page.getHost() + " in a browser tab. "
                        + (forSignIn ? "Start sign-in again in the tab and keep it open to use the signed-in site. " : "")
                        + "Close the tab to return to this page in FS Browser.")
                .setPositiveButton("Open site", (dialog, button) -> openInExternalBrowser(page))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void openInExternalBrowser(URI page) {
        Uri url = Uri.parse(page.toASCIIString());
        String provider = CustomTabsClient.getPackageName(this, null);
        if (provider != null) {
            CustomTabsIntent tab = new CustomTabsIntent.Builder().setShowTitle(true).build();
            tab.intent.setPackage(provider);
            try {
                tab.launchUrl(this, url);
                return;
            } catch (ActivityNotFoundException | SecurityException unavailable) {
                // A browser without a working Custom Tabs provider can still open the site.
            }
        }
        Intent intent = new Intent(Intent.ACTION_VIEW, url);
        intent.addCategory(Intent.CATEGORY_BROWSABLE);
        // Resolve web browsers explicitly so verified app links do not change the sign-in destination.
        intent.setSelector(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER));
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            Toast.makeText(this, "No compatible browser is available.", Toast.LENGTH_LONG).show();
        }
    }

    private void loadFsHome() {
        allowedHost = "";
        if (urlInput != null) urlInput.setText("");
        webView.loadDataWithBaseURL(FS_HOME_URL, buildFsHomeHtml(), "text/html", "UTF-8", FS_HOME_URL);
    }

    private void toggleBrowserMenuDrawer() {
        if (browserMenuDrawer == null) return;
        boolean show = browserMenuDrawer.getVisibility() != View.VISIBLE;
        if (show) {
            browserMenuDrawer.setVisibility(View.VISIBLE);
            browserMenuDrawer.setAlpha(0f);
            browserMenuDrawer.setTranslationY(-UiTheme.dp(this, 10));
            browserMenuDrawer.animate().alpha(1f).translationY(0f).setDuration(200L).start();
        } else {
            collapseBrowserMenuDrawer();
        }
    }

    private void collapseBrowserMenuDrawer() {
        if (browserMenuDrawer == null || browserMenuDrawer.getVisibility() != View.VISIBLE) return;
        browserMenuDrawer.animate()
                .alpha(0f)
                .translationY(-UiTheme.dp(this, 8))
                .setDuration(150L)
                .withEndAction(() -> browserMenuDrawer.setVisibility(View.GONE))
                .start();
    }

    private int getQuickPanelBottomOffsetDp() {
        return getSharedPreferences("fs_browser_ui", MODE_PRIVATE).getInt("quick_panel_bottom_offset_dp", 16);
    }

    private boolean isQuickPanelDefaultExpanded() {
        return getSharedPreferences("fs_browser_ui", MODE_PRIVATE).getBoolean("quick_panel_default_expanded", false);
    }

    private int getWallpaperDimPercent() {
        return getSharedPreferences("fs_browser_ui", MODE_PRIVATE).getInt("wallpaper_dim_pct", 55);
    }

    private java.io.File getWallpaperFile() {
        return new java.io.File(getFilesDir(), WALLPAPER_FILE_NAME);
    }

    private void pickBrowserWallpaper() {
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        pick.setType("image/*");
        startActivityForResult(pick, REQ_PICK_WALLPAPER);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_WALLPAPER && resultCode == RESULT_OK && data != null && data.getData() != null) {
            saveWallpaperFromUri(data.getData());
        }
    }

    private void saveWallpaperFromUri(Uri uri) {
        try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) return;
            android.graphics.Bitmap decoded = android.graphics.BitmapFactory.decodeStream(in);
            if (decoded == null) {
                Toast.makeText(this, "Could not decode image.", Toast.LENGTH_SHORT).show();
                return;
            }
            int maxDim = 1440;
            int w = decoded.getWidth();
            int h = decoded.getHeight();
            android.graphics.Bitmap scaled = decoded;
            if (w > maxDim || h > maxDim) {
                float ratio = Math.min((float) maxDim / w, (float) maxDim / h);
                scaled = android.graphics.Bitmap.createScaledBitmap(
                        decoded, Math.max(1, Math.round(w * ratio)), Math.max(1, Math.round(h * ratio)), true);
                if (scaled != decoded) decoded.recycle();
            }
            java.io.File outFile = getWallpaperFile();
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(outFile)) {
                scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, fos);
            }
            scaled.recycle();
            Toast.makeText(this, "FS Browser wallpaper updated!", Toast.LENGTH_SHORT).show();
            String cur = webView != null ? webView.getUrl() : null;
            if (cur == null || cur.startsWith("fs://") || "about:blank".equals(cur)) {
                loadFsHome();
            }
        } catch (Exception e) {
            Toast.makeText(this, "Wallpaper save failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private String loadWallpaperBase64() {
        java.io.File f = getWallpaperFile();
        if (!f.exists() || f.length() <= 0) return null;
        try (java.io.FileInputStream fis = new java.io.FileInputStream(f);
             java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream()) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = fis.read(buf)) >= 0) bos.write(buf, 0, n);
            return android.util.Base64.encodeToString(bos.toByteArray(), android.util.Base64.NO_WRAP);
        } catch (Exception ignored) {
            return null;
        }
    }

    private void showBrowserUiSettingsDialog() {
        android.content.SharedPreferences prefs = getSharedPreferences("fs_browser_ui", MODE_PRIVATE);
        final int[] topOffsetDp = {getTopPanelOffsetDp()};
        final int[] bottomOffsetDp = {getQuickPanelBottomOffsetDp()};
        final int[] dimPct = {getWallpaperDimPercent()};
        final boolean[] startExpanded = {isQuickPanelDefaultExpanded()};
        final String[] selectedLangCode = {getPreferredLanguageCode()};
        final boolean[] autoTranslate = {isAutoTranslateEnabled()};

        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        LinearLayout box = UiTheme.vertical(this);
        box.setBackgroundColor(UiTheme.CARD);
        int pad = UiTheme.dp(this, 16);
        box.setPadding(pad, pad, pad, pad);
        scroll.addView(box);

        UiTheme.add(this, box, UiTheme.text(this, "FS BROWSER UI CUSTOMIZATION", 13, UiTheme.ORANGE, true), 4);
        UiTheme.add(this, box, UiTheme.text(this,
                "Customize home wallpaper and top/bottom panel offsets. Swipe up to hide the top bar. Swipe down or double-tap to bring it back.",
                11, UiTheme.TEXT_MUTED, false), 12);

        // Home Page Wallpaper section
        final AlertDialog[] dlgHolder = new AlertDialog[1];
        boolean hasWp = getWallpaperFile().exists();
        LinearLayout wpHdr = UiTheme.horizontal(this);
        wpHdr.addView(UiTheme.text(this, "Home Page Wallpaper", 12, UiTheme.TEXT_PRIMARY, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        wpHdr.addView(UiTheme.badge(this, hasWp ? "CUSTOM" : "DEFAULT", hasWp ? UiTheme.GREEN : UiTheme.TEXT_MUTED));
        UiTheme.add(this, box, wpHdr, 6);

        UiTheme.add(this, box, UiTheme.row2(this,
                UiTheme.primaryButton(this, "Choose Wallpaper", () -> {
                    if (dlgHolder[0] != null) dlgHolder[0].dismiss();
                    pickBrowserWallpaper();
                }),
                UiTheme.secondaryButton(this, "Clear Wallpaper", () -> {
                    getWallpaperFile().delete();
                    Toast.makeText(this, "Wallpaper cleared", Toast.LENGTH_SHORT).show();
                    if (dlgHolder[0] != null) dlgHolder[0].dismiss();
                    String cur = webView != null ? webView.getUrl() : null;
                    if (cur == null || cur.startsWith("fs://") || "about:blank".equals(cur)) {
                        loadFsHome();
                    }
                })), 10);

        LinearLayout dimHdr = UiTheme.horizontal(this);
        dimHdr.addView(UiTheme.text(this, "Wallpaper Dark Overlay", 12, UiTheme.TEXT_PRIMARY, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView dimBadge = UiTheme.badge(this, dimPct[0] + "%", UiTheme.ORANGE);
        dimHdr.addView(dimBadge);
        UiTheme.add(this, box, dimHdr, 6);

        android.widget.SeekBar dimSb = new android.widget.SeekBar(this);
        dimSb.setMax(90);
        dimSb.setProgress(dimPct[0]);
        dimSb.setProgressTintList(android.content.res.ColorStateList.valueOf(UiTheme.ORANGE));
        dimSb.setThumbTintList(android.content.res.ColorStateList.valueOf(UiTheme.ORANGE));
        dimSb.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(android.widget.SeekBar seekBar, int progress, boolean fromUser) {
                dimPct[0] = Math.max(15, progress);
                UiTheme.updateBadge(BrowserActivity.this, dimBadge, dimPct[0] + "%", UiTheme.ORANGE);
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(android.widget.SeekBar seekBar) {}
        });
        UiTheme.add(this, box, dimSb, 12);

        // Top Panel Offset Adjustment
        LinearLayout topOffHdr = UiTheme.horizontal(this);
        topOffHdr.addView(UiTheme.text(this, "Top Panel Offset Adjustment", 12, UiTheme.TEXT_PRIMARY, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView topOffBadge = UiTheme.badge(this, topOffsetDp[0] + " dp", UiTheme.ORANGE);
        topOffHdr.addView(topOffBadge);
        UiTheme.add(this, box, topOffHdr, 6);

        android.widget.SeekBar topSb = new android.widget.SeekBar(this);
        topSb.setMax(80);
        topSb.setProgress(topOffsetDp[0]);
        topSb.setProgressTintList(android.content.res.ColorStateList.valueOf(UiTheme.ORANGE));
        topSb.setThumbTintList(android.content.res.ColorStateList.valueOf(UiTheme.ORANGE));
        topSb.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(android.widget.SeekBar seekBar, int progress, boolean fromUser) {
                topOffsetDp[0] = progress;
                UiTheme.updateBadge(BrowserActivity.this, topOffBadge, progress + " dp", UiTheme.ORANGE);
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(android.widget.SeekBar seekBar) {}
        });
        UiTheme.add(this, box, topSb, 12);

        // Bottom Panel Offset Adjustment
        LinearLayout offHdr = UiTheme.horizontal(this);
        offHdr.addView(UiTheme.text(this, "Bottom Panel Offset Distance", 12, UiTheme.TEXT_PRIMARY, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView offBadge = UiTheme.badge(this, bottomOffsetDp[0] + " dp", UiTheme.ORANGE);
        offHdr.addView(offBadge);
        UiTheme.add(this, box, offHdr, 6);

        android.widget.SeekBar sb = new android.widget.SeekBar(this);
        sb.setMax(120);
        sb.setProgress(bottomOffsetDp[0]);
        sb.setProgressTintList(android.content.res.ColorStateList.valueOf(UiTheme.ORANGE));
        sb.setThumbTintList(android.content.res.ColorStateList.valueOf(UiTheme.ORANGE));
        sb.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(android.widget.SeekBar seekBar, int progress, boolean fromUser) {
                bottomOffsetDp[0] = progress;
                UiTheme.updateBadge(BrowserActivity.this, offBadge, progress + " dp", UiTheme.ORANGE);
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(android.widget.SeekBar seekBar) {}
        });
        UiTheme.add(this, box, sb, 12);

        android.widget.CheckBox expandCb = new android.widget.CheckBox(this);
        expandCb.setText("Start with Quick Panel rolled up (expanded)");
        expandCb.setTextColor(UiTheme.TEXT_PRIMARY);
        expandCb.setTextSize(12f);
        expandCb.setButtonTintList(android.content.res.ColorStateList.valueOf(UiTheme.ORANGE));
        expandCb.setChecked(startExpanded[0]);
        expandCb.setOnCheckedChangeListener((v, checked) -> startExpanded[0] = checked);
        UiTheme.add(this, box, expandCb, 12);

        // Language & Auto-Translate section
        UiTheme.add(this, box, UiTheme.text(this, "LANGUAGE & AUTO-TRANSLATE", 13, UiTheme.ORANGE, true), 4);
        LinearLayout langHdr = UiTheme.horizontal(this);
        langHdr.addView(UiTheme.text(this, "Preferred Language", 12, UiTheme.TEXT_PRIMARY, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView langBadge = UiTheme.badge(this, getLanguageDisplayName(selectedLangCode[0]), UiTheme.ORANGE);
        langHdr.addView(langBadge);
        UiTheme.add(this, box, langHdr, 6);

        UiTheme.add(this, box, UiTheme.row2(this,
                UiTheme.secondaryButton(this, "Choose Language", () -> {
                    int currentIdx = 0;
                    for (int i = 0; i < BROWSER_LANG_CODES.length; i++) {
                        if (BROWSER_LANG_CODES[i].equalsIgnoreCase(selectedLangCode[0])) {
                            currentIdx = i;
                            break;
                        }
                    }
                    new AlertDialog.Builder(this)
                            .setTitle("Preferred Browser Language")
                            .setSingleChoiceItems(BROWSER_LANG_NAMES, currentIdx, (ld, which) -> {
                                selectedLangCode[0] = BROWSER_LANG_CODES[which];
                                UiTheme.updateBadge(BrowserActivity.this, langBadge, BROWSER_LANG_NAMES[which], UiTheme.ORANGE);
                                ld.dismiss();
                            })
                            .setNegativeButton("Cancel", null)
                            .show();
                }),
                UiTheme.primaryButton(this, "Translate Page Now", () -> {
                    prefs.edit()
                            .putString("browser_language", selectedLangCode[0])
                            .putBoolean("auto_translate_pages", autoTranslate[0])
                            .apply();
                    if (dlgHolder[0] != null) dlgHolder[0].dismiss();
                    if (webView != null) translateWebViewPage(webView, true);
                })), 8);

        android.widget.CheckBox autoTrCb = new android.widget.CheckBox(this);
        autoTrCb.setText("Auto-translate pages in a different language");
        autoTrCb.setTextColor(UiTheme.TEXT_PRIMARY);
        autoTrCb.setTextSize(12f);
        autoTrCb.setButtonTintList(android.content.res.ColorStateList.valueOf(UiTheme.ORANGE));
        autoTrCb.setChecked(autoTranslate[0]);
        autoTrCb.setOnCheckedChangeListener((v, checked) -> autoTranslate[0] = checked);
        UiTheme.add(this, box, autoTrCb, 4);

        dlgHolder[0] = new AlertDialog.Builder(this)
                .setView(scroll)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save & Apply", (d, w) -> {
                    prefs.edit()
                            .putInt("top_panel_offset_dp", topOffsetDp[0])
                            .putInt("quick_panel_bottom_offset_dp", bottomOffsetDp[0])
                            .putInt("wallpaper_dim_pct", dimPct[0])
                            .putBoolean("quick_panel_default_expanded", startExpanded[0])
                            .putString("browser_language", selectedLangCode[0])
                            .putBoolean("auto_translate_pages", autoTranslate[0])
                            .apply();
                    applyTopChromeOffset();
                    String cur = webView != null ? webView.getUrl() : null;
                    if (cur == null || cur.startsWith("fs://") || "about:blank".equals(cur)) {
                        loadFsHome();
                    } else if (autoTranslate[0] && (cur.startsWith("http://") || cur.startsWith("https://"))) {
                        translateWebViewPage(webView, false);
                    }
                    Toast.makeText(this, "Browser settings saved (" + getLanguageDisplayName(selectedLangCode[0]) + ")", Toast.LENGTH_SHORT).show();
                })
                .create();
        dlgHolder[0].show();
    }

    private static final String[] BROWSER_LANG_CODES = {
            "en", "es", "fr", "de", "it", "pt", "nl", "pl", "ru", "ar",
            "tr", "hi", "id", "vi", "th", "tl", "ja", "ko", "zh-CN", "zh-TW"
    };
    private static final String[] BROWSER_LANG_NAMES = {
            "English", "Español (Spanish)", "Français (French)", "Deutsch (German)",
            "Italiano (Italian)", "Português (Portuguese)", "Nederlands (Dutch)", "Polski (Polish)",
            "Русский (Russian)", "العربية (Arabic)", "Türkçe (Turkish)", "हिन्दी (Hindi)",
            "Bahasa Indonesia", "Tiếng Việt (Vietnamese)", "ไทย (Thai)", "Filipino (Tagalog)",
            "日本語 (Japanese)", "한국어 (Korean)", "简体中文 (Chinese Simplified)", "繁體中文 (Chinese Traditional)"
    };

    private String getPreferredLanguageCode() {
        return getSharedPreferences("fs_browser_ui", MODE_PRIVATE).getString("browser_language", "en");
    }

    private boolean isAutoTranslateEnabled() {
        return getSharedPreferences("fs_browser_ui", MODE_PRIVATE).getBoolean("auto_translate_pages", true);
    }

    private static String getLanguageDisplayName(String code) {
        for (int i = 0; i < BROWSER_LANG_CODES.length; i++) {
            if (BROWSER_LANG_CODES[i].equalsIgnoreCase(code)) return BROWSER_LANG_NAMES[i];
        }
        return "English";
    }

    private void translateWebViewPage(WebView view, boolean force) {
        if (view == null) return;
        String targetCode = getPreferredLanguageCode();
        String targetName = getLanguageDisplayName(targetCode).replace("'", "\\'");
        String js = "(function(){"
                + "var target='" + targetCode + "';"
                + "var targetBase=target.toLowerCase().split('-')[0];"
                + "var force=" + (force ? "true" : "false") + ";"
                + "var docLang=(document.documentElement.lang||'').toLowerCase().split('-')[0];"
                + "if(!force && docLang && docLang===targetBase) return;"
                + "if(window.__fsTranslating) return; window.__fsTranslating=true;"
                + "var skip={SCRIPT:1,STYLE:1,NOSCRIPT:1,CODE:1,PRE:1,TEXTAREA:1,INPUT:1,SELECT:1,SVG:1};"
                + "var nodes=[]; var orig=[];"
                + "var w=document.createTreeWalker(document.body||document.documentElement,NodeFilter.SHOW_TEXT,null,false);"
                + "var n; while((n=w.nextNode()) && nodes.length<350){"
                + "  if(!n.parentElement || skip[n.parentElement.tagName]) continue;"
                + "  var t=(n.nodeValue||'').trim();"
                + "  if(t.length<2 || /^[0-9\\s\\W]+$/.test(t)) continue;"
                + "  nodes.push(n); orig.push(n.nodeValue);"
                + "}"
                + "if(!nodes.length){window.__fsTranslating=false;return;}"
                + "function showPill(){"
                + "  var old=document.getElementById('__fs_tr_pill'); if(old) old.remove();"
                + "  var p=document.createElement('div'); p.id='__fs_tr_pill';"
                + "  p.style.cssText='position:fixed;bottom:14px;right:14px;z-index:2147483647;background:#14181F;color:#F5F7FA;border:1px solid #FF6B00;border-radius:999px;padding:7px 12px;font:600 12px sans-serif;box-shadow:0 4px 16px rgba(0,0,0,0.45);display:flex;gap:8px;align-items:center;';"
                + "  p.innerHTML='<span>Translated to " + targetName + "</span><button id=\"__fs_tr_orig\" style=\"background:#FF6B00;color:#000;border:none;border-radius:999px;padding:3px 9px;font:700 11px sans-serif;cursor:pointer;\">Original</button>';"
                + "  document.body.appendChild(p);"
                + "  document.getElementById('__fs_tr_orig').onclick=function(){for(var i=0;i<nodes.length;i++){try{nodes[i].nodeValue=orig[i];}catch(e){}} p.remove();};"
                + "}"
                + "var batchSize=25; var idx=0; var changed=false;"
                + "function nextBatch(){"
                + "  if(idx>=nodes.length){window.__fsTranslating=false; if(changed) showPill(); return;}"
                + "  var slice=nodes.slice(idx, idx+batchSize);"
                + "  var joined=slice.map(function(nd){return nd.nodeValue.replace(/\\n/g,' ');}).join('\\n');"
                + "  var url='https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl='+encodeURIComponent(target)+'&dt=t&q='+encodeURIComponent(joined);"
                + "  fetch(url).then(function(r){return r.json();}).then(function(d){"
                + "    var srcLang=(d && d[2])?String(d[2]).toLowerCase().split('-')[0]:'';"
                + "    if(!force && idx===0 && srcLang && srcLang===targetBase){window.__fsTranslating=false;return;}"
                + "    var out=''; if(d && d[0]){for(var k=0;k<d[0].length;k++){if(d[0][k] && d[0][k][0]) out+=d[0][k][0];}}"
                + "    var lines=out.split('\\n');"
                + "    for(var j=0;j<slice.length && j<lines.length;j++){if(lines[j] && lines[j].trim()){slice[j].nodeValue=lines[j]; changed=true;}}"
                + "    idx+=batchSize; nextBatch();"
                + "  }).catch(function(){window.__fsTranslating=false;});"
                + "}"
                + "nextBatch();"
                + "})();";
        view.evaluateJavascript(js, null);
    }

    private String buildFsHomeHtml() {
        List<DownloadHistory.Entry> recent = DownloadHistory.list(this);
        StringBuilder dlRows = new StringBuilder();
        int max = Math.min(3, recent.size());
        if (max == 0) {
            dlRows.append("<div class='muted'>No downloads yet. Any download or magnet opens in 32-Segment Manager.</div>");
        } else {
            for (int i = 0; i < max; i++) {
                DownloadHistory.Entry e = recent.get(i);
                dlRows.append("<div class='item'><b>").append(escapeHtml(e.fileName))
                        .append("</b> · <span class='muted'>").append(escapeHtml(e.summary)).append("</span></div>");
            }
        }

        int bottomOffsetPx = getQuickPanelBottomOffsetDp();
        boolean openByDefault = isQuickPanelDefaultExpanded();
        String wpB64 = loadWallpaperBase64();
        float dimAlpha = getWallpaperDimPercent() / 100f;
        String bgCss = (wpB64 != null)
                ? "background:linear-gradient(rgba(11,13,16," + String.format(java.util.Locale.US, "%.2f", dimAlpha)
                + "),rgba(11,13,16," + String.format(java.util.Locale.US, "%.2f", Math.min(0.95f, dimAlpha + 0.15f))
                + ")),url('data:image/jpeg;base64," + wpB64 + "') center/cover no-repeat fixed;background-color:#0B0D10;"
                : "background:#0B0D10;";
        String cardBgCss = (wpB64 != null) ? "rgba(20,24,31,0.82)" : "#14181F";

        return "<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'/>"
                + "<style>"
                + "*{box-sizing:border-box;}"
                + "html,body{min-height:100vh;}"
                + "body{margin:0;padding:12px 16px " + (bottomOffsetPx + 84) + "px 16px;" + bgCss + "color:#F5F7FA;font-family:system-ui,sans-serif;color-scheme:dark;}"
                + ".logo{font-size:21px;font-weight:800;letter-spacing:0.6px;color:#F5F7FA;text-shadow:0 2px 10px rgba(0,0,0,0.65);}"
                + ".logo span{color:#FF6200;}"
                + ".sub{font-size:11px;color:#94A3B8;margin-top:4px;margin-bottom:12px;}"
                + ".pills{display:flex;flex-wrap:wrap;gap:6px;margin-bottom:14px;}"
                + ".pill{font-size:10px;font-weight:700;padding:4px 9px;border-radius:8px;background:" + cardBgCss + ";border:1px solid #2A313D;color:#4ADE80;backdrop-filter:blur(8px);}"
                + ".card{background:" + cardBgCss + ";border:1px solid #2A313D;border-radius:14px;padding:12px;margin-bottom:10px;backdrop-filter:blur(10px);}"
                + ".lbl{font-size:10px;font-weight:700;color:#94A3B8;margin-bottom:6px;letter-spacing:0.7px;}"
                + ".search{display:flex;gap:8px;}"
                + "input{flex:1;min-width:0;padding:10px 12px;border-radius:10px;border:1px solid #2A313D;background:#1E242E;color:#F5F7FA;font-size:13px;}"
                + "button{padding:10px 14px;border-radius:10px;border:0;background:#FF6200;color:#0B0D10;font-weight:800;font-size:13px;cursor:pointer;}"
                // Compact bottom dock with customizable offset + smooth roll-up drawer
                + ".dock{position:fixed;left:12px;right:12px;bottom:" + bottomOffsetPx + "px;z-index:50;}"
                + ".drawer{overflow:hidden;max-height:0;opacity:0;transform:translateY(14px);"
                + "transition:max-height 0.34s cubic-bezier(0.22,1,0.36,1),opacity 0.25s ease,transform 0.34s cubic-bezier(0.22,1,0.36,1);"
                + "background:#14181F;border:1px solid #2A313D;border-radius:14px;margin-bottom:8px;}"
                + ".drawer.open{max-height:260px;opacity:1;transform:translateY(0);}"
                + ".drawer-inner{padding:10px 12px;}"
                + ".grid{display:grid;grid-template-columns:1fr 1fr 1fr;gap:6px;margin-bottom:8px;}"
                + ".tile{display:block;text-decoration:none;background:#1E242E;border:1px solid #2A313D;border-radius:9px;padding:8px 6px;color:#F5F7FA;font-size:11px;font-weight:700;text-align:center;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;}"
                + ".tile.accent{background:#FF6200;border-color:#FF6200;color:#0B0D10;}"
                + ".item{padding:5px 0;border-top:1px solid #2A313D;font-size:11px;}"
                + ".muted{font-size:11px;color:#94A3B8;line-height:1.35;}"
                + ".toggle-bar{display:flex;justify-content:center;}"
                + ".toggle-btn{display:inline-flex;align-items:center;gap:6px;padding:8px 16px;border-radius:20px;background:#14181F;border:1px solid #FF6200;color:#F5F7FA;font-size:11px;font-weight:700;letter-spacing:0.4px;box-shadow:0 4px 16px rgba(0,0,0,0.55);}"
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
                + "<div class='dock'>"
                + "<div id='qpDrawer' class='drawer" + (openByDefault ? " open" : "") + "'>"
                + "<div class='drawer-inner'>"
                + "<div class='lbl'>QUICK ACCESS</div><div class='grid'>"
                + "<a class='tile accent' href='fs://downloads'>Downloads</a>"
                + "<a class='tile' href='https://forge-sentinel.vlmilan24.workers.dev/'>Forge Sentinel</a>"
                + "<a class='tile' href='https://github.com'>GitHub</a>"
                + "</div>"
                + "<div class='lbl' style='margin-top:4px;'>RECENT DOWNLOADS</div>" + dlRows
                + "</div></div>"
                + "<div class='toggle-bar'>"
                + "<button type='button' id='qpToggle' class='toggle-btn' onclick='toggleQp()'>"
                + (openByDefault ? "▼ Hide Quick Panel" : "▲ Quick Access & Downloads")
                + "</button></div>"
                + "</div>"
                + "<script>"
                + "function toggleQp(){"
                + "var d=document.getElementById('qpDrawer');"
                + "var b=document.getElementById('qpToggle');"
                + "var open=d.classList.toggle('open');"
                + "b.textContent=open?'▼ Hide Quick Panel':'▲ Quick Access & Downloads';"
                + "}"
                + "</script>"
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
        Button b = UiTheme.compactButton(this, label, () -> {
            collapseBrowserMenuDrawer();
            navigateTo(url, true);
        });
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
        if (topChromeAnimator != null) topChromeAnimator.cancel();
        if (browserHandoffDialog != null) browserHandoffDialog.dismiss();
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
