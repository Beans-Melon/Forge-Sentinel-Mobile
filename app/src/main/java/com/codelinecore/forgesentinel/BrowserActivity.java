package com.codelinecore.forgesentinel;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.webkit.URLUtil;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Built-in FS Browser for Forge Sentinel Mobile with automatic 32-segment download acceleration.
 */
public class BrowserActivity extends Activity {
    private static final String HOME_URL = "https://duckduckgo.com";
    private static final int REQ_SAVE_BROWSER_DOWNLOAD = 5101;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService dlExecutor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean dlCancel = new AtomicBoolean(false);

    private EditText urlInput;
    private ProgressBar pageProgress;
    private WebView webView;

    private LinearLayout downloadPanel;
    private SegmentProgressView downloadSegments;
    private TextView downloadStatus;
    private Button downloadCancelBtn;

    private String pendingDownloadUrl;
    private boolean downloading;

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

        // Top Navigation Bar
        LinearLayout navRow = UiTheme.horizontal(this);
        Button closeBtn = UiTheme.compactButton(this, "✕", this::finish);
        Button backBtn = UiTheme.compactButton(this, "←", () -> {
            if (webView.canGoBack()) webView.goBack();
        });
        Button fwdBtn = UiTheme.compactButton(this, "→", () -> {
            if (webView.canGoForward()) webView.goForward();
        });
        Button reloadBtn = UiTheme.compactButton(this, "↻", () -> webView.reload());

        Button[] navBtns = {closeBtn, backBtn, fwdBtn, reloadBtn};
        for (int i = 0; i < navBtns.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            if (i > 0) lp.leftMargin = UiTheme.dp(this, 4);
            navRow.addView(navBtns[i], lp);
        }

        TextView titleBadge = UiTheme.badge(this, "FS BROWSER", UiTheme.ORANGE);
        LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        tbLp.leftMargin = UiTheme.dp(this, 8);
        navRow.addView(titleBadge, tbLp);
        UiTheme.add(this, root, navRow, 6);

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
                navigateTo(urlInput.getText().toString());
                return true;
            }
            return false;
        });

        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        addrRow.addView(urlInput, uLp);

        Button goBtn = UiTheme.primaryButton(this, "Go", () -> navigateTo(urlInput.getText().toString()));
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

        // Page loading progress
        pageProgress = UiTheme.meter(this);
        pageProgress.setVisibility(View.GONE);
        UiTheme.add(this, root, pageProgress, 4);

        // WebView
        webView = new WebView(this);
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setBuiltInZoomControls(true);
        ws.setDisplayZoomControls(false);
        ws.setUseWideViewPort(true);
        ws.setLoadWithOverviewMode(true);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                if (urlInput != null && url != null) {
                    urlInput.setText(url);
                }
            }
        });
        webView.setWebChromeClient(new WebChromeClient() {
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

        // Intercept all file downloads and route through Forge Sentinel's 32-Segment Accelerator
        webView.setDownloadListener((url, userAgent, contentDisposition, mimeType, contentLength) -> {
            if (downloading) {
                Toast.makeText(this, "A 32-segment download is already running", Toast.LENGTH_SHORT).show();
                return;
            }
            pendingDownloadUrl = url;
            String fileName = URLUtil.guessFileName(url, contentDisposition, mimeType);
            try {
                Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                save.addCategory(Intent.CATEGORY_OPENABLE);
                save.setType(mimeType != null && !mimeType.isEmpty() ? mimeType : "*/*");
                save.putExtra(Intent.EXTRA_TITLE, fileName);
                startActivityForResult(save, REQ_SAVE_BROWSER_DOWNLOAD);
            } catch (Exception e) {
                Toast.makeText(this, "Could not open save dialog", Toast.LENGTH_SHORT).show();
            }
        });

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
        webView.loadUrl(HOME_URL);
    }

    private void addBookmarkChip(LinearLayout row, String label, String url) {
        Button b = UiTheme.compactButton(this, label, () -> navigateTo(url));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.rightMargin = UiTheme.dp(this, 6);
        row.addView(b, lp);
    }

    private void navigateTo(String raw) {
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
        webView.loadUrl(target);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SAVE_BROWSER_DOWNLOAD && resultCode == RESULT_OK && data != null && data.getData() != null) {
            start32SegmentDownload(pendingDownloadUrl, data.getData());
        }
    }

    private void start32SegmentDownload(String url, Uri outputUri) {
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
                        handler.post(() -> {
                            downloading = false;
                            downloadCancelBtn.setVisibility(View.GONE);
                            downloadStatus.setText(summary);
                            Toast.makeText(BrowserActivity.this, summary, Toast.LENGTH_LONG).show();
                        });
                    }
                }));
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
        if (webView != null) {
            webView.destroy();
        }
        super.onDestroy();
    }
}
