package com.codelinecore.forgesentinel;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.webkit.URLUtil;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Full-window Download Manager for Forge Sentinel Mobile:
 * manages 32-segment HTTP downloads, format selection (Auto, MP4, MP3, M4A, PDF, Torrent),
 * download history filtering, and .torrent / magnet: client handoff.
 */
public class DownloadManagerActivity extends Activity {
    static final String EXTRA_URL = "dl_url";
    static final String EXTRA_FILENAME = "dl_filename";
    static final String EXTRA_MIME = "dl_mime";
    static final String EXTRA_COOKIE = "dl_cookie";
    static final String EXTRA_REFERER = "dl_referer";
    static final String EXTRA_TORRENT_URI = "dl_torrent_uri";
    private static final int REQ_SAVE_FILE = 5201;
    private static final int REQ_PICK_TORRENT = 5202;
    private static final int REQ_PICK_HASH_FILE = 5203;
    private static final int REQ_PICK_ZIP_FILE = 5204;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private SegmentedDownloader.TransferControl transfer;
    private DownloadProEngine dlPro;

    private EditText urlInput;
    private EditText nameInput;
    private String selectedFormat = "Auto";
    private final List<Button> formatButtons = new ArrayList<>();
    private final String[] formats = {"Auto", "MP4", "MP3", "M4A", "Torrent"};

    private SegmentProgressView segmentView;
    private TextView statusText;
    private Button startBtn;
    private Button cancelBtn;
    private Button pauseBtn;
    private LinearLayout transferActions;

    private DownloadProEngine.FileCategory activeCategory = DownloadProEngine.FileCategory.ALL;
    private final List<Button> categoryButtons = new ArrayList<>();
    private Button sniffedBtn;
    private LinearLayout nativeTorrentsContainer;
    private LinearLayout historyContainer;

    private final Runnable torrentRefreshTicker = new Runnable() {
        @Override
        public void run() {
            renderNativeTorrents();
            handler.postDelayed(this, 1000);
        }
    };

    private boolean running;
    private boolean activeTorrentMode;
    private String activeTorrentHash;
    private boolean choosingDestination;
    private String browserDownloadUrl = "";
    private String activeUrl = "";
    private String activeName = "download.bin";
    private String activeCookie = "";
    private String activeReferer = "";

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            activeUrl = savedInstanceState.getString("pendingUrl", "");
            activeName = savedInstanceState.getString("pendingName", "download.bin");
            choosingDestination = savedInstanceState.getBoolean("choosingDestination");
        }
        getWindow().setStatusBarColor(UiTheme.BG);
        getWindow().setNavigationBarColor(UiTheme.BG);
        dlPro = new DownloadProEngine(this);

        LinearLayout root = UiTheme.vertical(this);
        root.setBackgroundColor(UiTheme.BG);
        UiTheme.insetRoot(root, 14, 10, 14);

        // Top Bar
        LinearLayout topBar = UiTheme.horizontal(this);
        topBar.addView(UiTheme.compactButton(this, "← Back", this::finish));
        topBar.addView(UiTheme.brandIcon(this, 26));
        TextView title = UiTheme.text(this, "Downloads", 18, UiTheme.TEXT_PRIMARY, true);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        topBar.addView(title, tLp);
        topBar.addView(UiTheme.badge(this, "FS ENGINE", UiTheme.ORANGE));
        UiTheme.add(this, root, topBar, 2);
        root.addView(UiTheme.divider(this));

        sniffedBtn = UiTheme.miniPill(this, "Browser Media", this::showSniffedMediaDialog);
        UiTheme.add(this, root, UiTheme.horizontalRail(this,
                UiTheme.miniPill(this, "+ Batch Grab", this::showBatchGrabDialog),
                sniffedBtn,
                UiTheme.miniPill(this, "+ Queue", this::enqueueCurrentInputs),
                UiTheme.miniPill(this, "Engine Settings", this::showEngineSettingsDialog),
                UiTheme.miniPill(this, "Verify Hash", () -> pickFileForAction(REQ_PICK_HASH_FILE, "*/*")),
                UiTheme.miniPill(this, "Unzip", () -> pickFileForAction(REQ_PICK_ZIP_FILE, "application/zip"))), 8);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout body = UiTheme.vertical(this);

        // New Download & Format Card
        LinearLayout dlCard = UiTheme.card(this);
        UiTheme.add(this, dlCard, UiTheme.text(this, "New download", 12, UiTheme.TEXT_MUTED, true), 6);

        urlInput = new EditText(this);
        urlInput.setHint("Paste http(s):// or magnet: link");
        urlInput.setTextColor(UiTheme.TEXT_PRIMARY);
        urlInput.setHintTextColor(UiTheme.TEXT_MUTED);
        urlInput.setTextSize(13);
        urlInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        urlInput.setPadding(UiTheme.dp(this, 10), UiTheme.dp(this, 8), UiTheme.dp(this, 10), UiTheme.dp(this, 8));
        urlInput.setBackground(UiTheme.outlinedRounded(UiTheme.CARD_ALT, UiTheme.BORDER, 10, this));
        UiTheme.add(this, dlCard, urlInput, 6);

        nameInput = new EditText(this);
        nameInput.setHint("File name (e.g. video.mp4, audio.mp3)");
        nameInput.setTextColor(UiTheme.TEXT_PRIMARY);
        nameInput.setHintTextColor(UiTheme.TEXT_MUTED);
        nameInput.setTextSize(13);
        nameInput.setPadding(UiTheme.dp(this, 10), UiTheme.dp(this, 8), UiTheme.dp(this, 10), UiTheme.dp(this, 8));
        nameInput.setBackground(UiTheme.outlinedRounded(UiTheme.CARD_ALT, UiTheme.BORDER, 10, this));
        UiTheme.add(this, dlCard, nameInput, 8);

        UiTheme.add(this, dlCard, UiTheme.text(this, "FILENAME EXTENSION (NO CONVERSION)", 11, UiTheme.TEXT_MUTED, true), 4);
        LinearLayout fmtRow = UiTheme.horizontal(this);
        for (int i = 0; i < formats.length; i++) {
            String f = formats[i];
            Button fb = UiTheme.compactButton(this, f, () -> selectFormat(f));
            fb.setTextSize(12);
            fb.setPadding(0, fb.getPaddingTop(), 0, fb.getPaddingBottom());
            formatButtons.add(fb);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = UiTheme.dp(this, 4);
            fmtRow.addView(fb, lp);
        }
        UiTheme.add(this, dlCard, fmtRow, 10);

        segmentView = new SegmentProgressView(this);
        UiTheme.add(this, dlCard, segmentView, 8);
        statusText = UiTheme.text(this, "Ready · Select format and start download.", 12, UiTheme.TEXT_MUTED, false);
        UiTheme.add(this, dlCard, statusText, 8);

        startBtn = UiTheme.primaryButton(this, "Start Download", this::onStartClick);
        cancelBtn = UiTheme.secondaryButton(this, "Cancel", () -> {
            if (activeTorrentMode) {
                if (activeTorrentHash == null) return;
                NativeTorrentEngine.getInstance().remove(activeTorrentHash, false);
                activeTorrentHash = null;
                activeTorrentMode = false;
                running = false;
                startBtn.setEnabled(true);
                transferActions.setVisibility(View.GONE);
                segmentView.finishTransfer(false, true);
                statusText.setText("Torrent cancelled.");
                renderNativeTorrents();
                return;
            }
            if (transfer != null) transfer.cancel();
            pauseBtn.setEnabled(false);
        });
        pauseBtn = UiTheme.secondaryButton(this, "Pause", () -> {
            if (activeTorrentMode) {
                NativeTorrentEngine.TaskSnapshot last = activeTorrent(
                        NativeTorrentEngine.getInstance().getSnapshots());
                if (last == null) return;
                if (last.paused) {
                    NativeTorrentEngine.getInstance().resume(last.infoHash);
                    pauseBtn.setText("Pause");
                    segmentView.setAnimationPaused(false);
                    statusText.setText("Resuming torrent…");
                } else {
                    NativeTorrentEngine.getInstance().pause(last.infoHash);
                    pauseBtn.setText("Resume");
                    segmentView.setAnimationPaused(true);
                    statusText.setText("Torrent paused");
                }
                renderNativeTorrents();
                return;
            }
            if (transfer == null || transfer.isCancelled()) return;
            transfer.setPaused(!transfer.isPaused());
            pauseBtn.setText(transfer.isPaused() ? "Resume" : "Pause");
            if (transfer.isPaused()) {
                segmentView.setAnimationPaused(true);
                statusText.setText("Paused");
            } else {
                segmentView.setAnimationPaused(false);
                statusText.setText("Resuming…");
            }
        });
        transferActions = UiTheme.row2(this, pauseBtn, cancelBtn);
        transferActions.setVisibility(View.GONE);
        UiTheme.add(this, dlCard, UiTheme.row2(this,
                startBtn,
                UiTheme.secondaryButton(this, "Open .torrent File", this::pickLocalTorrentFile)), 6);
        UiTheme.add(this, dlCard, transferActions, 0);
        UiTheme.add(this, body, dlCard, 12);

        nativeTorrentsContainer = UiTheme.vertical(this);
        UiTheme.add(this, body, nativeTorrentsContainer, 10);

        // Smart Category Filter Rail (Roll-to-Side)
        List<View> catViews = new ArrayList<>();
        categoryButtons.clear();
        for (DownloadProEngine.FileCategory cat : DownloadProEngine.FileCategory.values()) {
            Button cb = UiTheme.miniPill(this, cat.label, () -> setCategory(cat));
            categoryButtons.add(cb);
            catViews.add(cb);
        }
        UiTheme.add(this, body, UiTheme.horizontalRail(this, catViews.toArray(new View[0])), 8);

        historyContainer = UiTheme.vertical(this);
        UiTheme.add(this, body, historyContainer, 10);

        UiTheme.add(this, body, UiTheme.compactButton(this, "Clear download history", () -> {
            DownloadHistory.clear(this);
            renderHistory();
        }), 0);

        scroll.addView(body);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(scroll, sLp);
        setContentView(root);

        applyIncomingExtras(savedInstanceState == null);
        selectFormat(selectedFormat);
        setCategory(DownloadProEngine.FileCategory.ALL);
        renderNativeTorrents();
        updateSniffedBadge();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateSniffedBadge();
        handler.removeCallbacks(torrentRefreshTicker);
        handler.post(torrentRefreshTicker);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(torrentRefreshTicker);
        super.onPause();
    }

    private void applyIncomingExtras(boolean firstLaunch) {
        Intent i = getIntent();
        if (i == null) return;
        String url = i.getStringExtra(EXTRA_URL);
        String name = i.getStringExtra(EXTRA_FILENAME);
        String mime = i.getStringExtra(EXTRA_MIME);
        browserDownloadUrl = url == null ? "" : url.trim();
        activeCookie = i.getStringExtra(EXTRA_COOKIE) != null ? i.getStringExtra(EXTRA_COOKIE) : "";
        activeReferer = i.getStringExtra(EXTRA_REFERER) != null ? i.getStringExtra(EXTRA_REFERER) : "";
        String torUri = i.getStringExtra(EXTRA_TORRENT_URI);
        if (torUri != null && !torUri.trim().isEmpty() && firstLaunch) {
            startNativeTorrent(Uri.parse(torUri.trim()));
        }
        if (url != null && !url.trim().isEmpty()) {
            urlInput.setText(url.trim());
            String lower = url.toLowerCase(Locale.US);
            if (lower.startsWith("magnet:") || "application/x-bittorrent".equalsIgnoreCase(mime)
                    || lower.split("[?#]", 2)[0].endsWith(".torrent")) {
                selectedFormat = "Torrent";
            }
        }
        if (name != null && !name.trim().isEmpty()) {
            nameInput.setText(name.trim());
        } else if (url != null && !url.trim().isEmpty()) {
            nameInput.setText(URLUtil.guessFileName(url, null, mime));
        }
    }

    private void setCategory(DownloadProEngine.FileCategory cat) {
        activeCategory = cat;
        DownloadProEngine.FileCategory[] all = DownloadProEngine.FileCategory.values();
        for (int i = 0; i < all.length && i < categoryButtons.size(); i++) {
            UiTheme.styleSelection(categoryButtons.get(i), all[i] == cat);
        }
        renderHistory();
    }

    private void updateSniffedBadge() {
        if (sniffedBtn != null) {
            int count = DownloadProEngine.getSniffedMedia().size();
            sniffedBtn.setText(count > 0 ? "Media (" + count + ")" : "Browser Media");
        }
    }

    private void selectFormat(String fmt) {
        selectedFormat = fmt;
        for (int i = 0; i < formats.length; i++) {
            boolean sel = formats[i].equals(fmt);
            UiTheme.styleSelection(formatButtons.get(i), sel);
        }
        String currentName = nameInput.getText().toString().trim();
        if (!currentName.isEmpty() && !"Auto".equals(fmt) && !"Torrent".equals(fmt)) {
            int dot = currentName.lastIndexOf('.');
            String base = dot > 0 ? currentName.substring(0, dot) : currentName;
            nameInput.setText(base + "." + fmt.toLowerCase(Locale.US));
        }
    }

    private void onStartClick() {
        if (running || choosingDestination) return;
        String url = urlInput.getText().toString().trim();
        if (url.isEmpty()) {
            Toast.makeText(this, "Enter a URL or magnet link", Toast.LENGTH_SHORT).show();
            return;
        }
        if (dlPro.isWifiOnly() && !DownloadProEngine.isWifiConnected(this)) {
            new AlertDialog.Builder(this)
                    .setTitle("Wi-Fi Only Mode Active")
                    .setMessage("You are currently on a non-Wi-Fi network. Download anyway or add to Queue?")
                    .setPositiveButton("Add to Queue", (d, w) -> enqueueCurrentInputs())
                    .setNeutralButton("Download Anyway", (d, w) -> proceedWithStart(url))
                    .setNegativeButton("Cancel", null)
                    .show();
            return;
        }
        proceedWithStart(url);
    }

    private void proceedWithStart(String url) {
        String lower = url.toLowerCase(Locale.US);
        if (lower.startsWith("magnet:")) {
            beginTorrent("Connecting magnet metadata & peers…");
            executor.execute(() -> {
                try {
                    NativeTorrentEngine.StartedTorrent started =
                            NativeTorrentEngine.getInstance().startMagnet(this, url);
                    recordStartedTorrent(started, url);
                } catch (Throwable e) {
                    handler.post(() -> {
                        activeTorrentMode = false;
                        running = false;
                        startBtn.setEnabled(true);
                        transferActions.setVisibility(View.GONE);
                        statusText.setText("Magnet error: " + e.getMessage());
                        Toast.makeText(this, "Magnet error: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    });
                }
            });
            return;
        }
        java.net.URI source;
        try {
            source = DownloadSource.webUrl(url);
        } catch (IllegalArgumentException invalid) {
            Toast.makeText(this, "Enter a valid file URL or magnet link.", Toast.LENGTH_SHORT).show();
            return;
        }
        String provider = DownloadSource.providerPage(source);
        if (provider != null || DownloadSource.playlist(source)) {
            new AlertDialog.Builder(this)
                    .setTitle(provider == null ? "Streaming playlist" : provider + " page")
                    .setMessage("Use the site's Download or Export option when available. Then open the exported file in FS, or paste a direct media file URL. Watch pages and streaming playlists are not downloadable files.")
                    .setPositiveButton(provider == null ? "OK" : "Open source page", (dialog, button) -> {
                        if (provider != null) {
                            Intent browser = new Intent(this, BrowserActivity.class);
                            browser.putExtra(BrowserActivity.EXTRA_OPEN_URL, url);
                            startActivity(browser);
                        }
                    })
                    .setNegativeButton("Close", null)
                    .show();
            return;
        }

        activeUrl = url;
        String name = nameInput.getText().toString().trim();
        if (name.isEmpty()) {
            name = URLUtil.guessFileName(url, null, null);
        }
        boolean isTorrentUrl = "Torrent".equals(selectedFormat)
                || lower.split("[?#]", 2)[0].endsWith(".torrent")
                || name.toLowerCase(Locale.US).endsWith(".torrent");
        if (isTorrentUrl) {
            // Fetch .torrent metadata directly in-app and start the native swarm without leaving FS Download
            startTorrentFromUrl(url);
            return;
        }
        activeName = name;

        try {
            Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            save.addCategory(Intent.CATEGORY_OPENABLE);
            save.setType("*/*");
            save.putExtra(Intent.EXTRA_TITLE, activeName);
            startActivityForResult(save, REQ_SAVE_FILE);
            choosingDestination = true;
        } catch (Exception e) {
            Toast.makeText(this, "Could not open save dialog", Toast.LENGTH_SHORT).show();
        }
    }

    private void pickLocalTorrentFile() {
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        pick.setType("*/*");
        try {
            startActivityForResult(pick, REQ_PICK_TORRENT);
        } catch (Exception e) {
            Toast.makeText(this, "Cannot open file picker", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SAVE_FILE) choosingDestination = false;
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        if (requestCode == REQ_SAVE_FILE) {
            run32SegmentDownload(activeUrl, activeName, data.getData());
        } else if (requestCode == REQ_PICK_TORRENT) {
            startNativeTorrent(data.getData());
        } else if (requestCode == REQ_PICK_HASH_FILE) {
            Uri uri = data.getData();
            Toast.makeText(this, "Computing MD5 & SHA-256…", Toast.LENGTH_SHORT).show();
            executor.execute(() -> {
                try {
                    String hashes = DownloadProEngine.computeHashes(this, uri);
                    handler.post(() -> new AlertDialog.Builder(this)
                            .setTitle("File Checksum")
                            .setMessage(hashes)
                            .setPositiveButton("Copy", (d, w) -> copyText("Checksums", hashes))
                            .setNegativeButton("Close", null)
                            .show());
                } catch (Exception ex) {
                    handler.post(() -> Toast.makeText(this, "Hash failed: " + ex.getMessage(), Toast.LENGTH_LONG).show());
                }
            });
        } else if (requestCode == REQ_PICK_ZIP_FILE) {
            Uri uri = data.getData();
            File dest = new File(android.os.Environment.getExternalStoragePublicDirectory(
                    android.os.Environment.DIRECTORY_DOWNLOADS), "FS-Extracted-" + System.currentTimeMillis());
            Toast.makeText(this, "Extracting ZIP…", Toast.LENGTH_SHORT).show();
            executor.execute(() -> {
                try {
                    int count = DownloadProEngine.extractZip(this, uri, dest);
                    handler.post(() -> new AlertDialog.Builder(this)
                            .setTitle("ZIP Extracted")
                            .setMessage("Extracted " + count + " file(s) to:\n" + dest.getAbsolutePath())
                            .setPositiveButton("OK", null)
                            .show());
                } catch (Exception ex) {
                    handler.post(() -> Toast.makeText(this, "Unzip failed: " + ex.getMessage(), Toast.LENGTH_LONG).show());
                }
            });
        }
    }

    private void run32SegmentDownload(String url, String fileName, Uri outputUri) {
        running = true;
        SegmentedDownloader.TransferControl control = new SegmentedDownloader.TransferControl();
        transfer = control;
        cancelBtn.setEnabled(true);
        segmentView.reset();
        segmentView.setAnimationPaused(false);
        startBtn.setEnabled(false);
        pauseBtn.setEnabled(true);
        pauseBtn.setText("Pause");
        transferActions.setVisibility(View.VISIBLE);
        statusText.setText("Connecting for " + fileName + "…");
        String cookie = url.equals(browserDownloadUrl) ? activeCookie : null;
        String referer = url.equals(browserDownloadUrl) ? activeReferer : null;

        executor.execute(() -> SegmentedDownloader.download(this, url, outputUri, cookie, referer, control,
                new SegmentedDownloader.Listener() {
                    @Override
                    public void onProgress(float[] segProgress, int[] segStates, long downloadedBytes, long totalBytes, double speedBytesPerSec) {
                        handler.post(() -> {
                            if (control.isPaused() || control.isCancelled() || isDestroyed()) return;
                            segmentView.updateSegments(segProgress, segStates);
                            String totalStr = totalBytes > 0 ? (" / " + MobileTools.formatSize(totalBytes)) : "";
                            if (totalBytes > 0 && downloadedBytes == totalBytes) {
                                statusText.setText("Finishing " + MobileTools.formatSize(downloadedBytes) + "…");
                            } else {
                                statusText.setText(MobileTools.formatSize(downloadedBytes) + totalStr
                                        + " · " + MobileTools.formatSize((long) speedBytesPerSec) + "/s");
                            }
                        });
                    }

                    @Override
                    public void onFinished(String summary, boolean success) {
                        DownloadHistory.add(DownloadManagerActivity.this, fileName, url, summary, success);
                        handler.post(() -> {
                            running = false;
                            startBtn.setEnabled(true);
                            transferActions.setVisibility(View.GONE);
                            transfer = null;
                            statusText.setText(summary);
                            renderHistory();
                            Toast.makeText(DownloadManagerActivity.this, summary, Toast.LENGTH_LONG).show();
                            segmentView.finishTransfer(success, control.isCancelled());
                            if (success && fileName.toLowerCase(Locale.US).endsWith(".torrent")) {
                                startNativeTorrent(outputUri);
                            }
                        });
                    }
                }));
    }

    private void handleDownloadedTorrent(Uri torrentUri) {
        startNativeTorrent(torrentUri);
    }

    private void startTorrentFromUrl(String url) {
        beginTorrent("Fetching .torrent metadata…");
        String cookie = url.equals(browserDownloadUrl) ? activeCookie : null;
        String referer = url.equals(browserDownloadUrl) ? activeReferer : null;
        executor.execute(() -> {
            try {
                java.net.HttpURLConnection conn = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                conn.setInstanceFollowRedirects(true);
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(20000);
                conn.setRequestProperty("User-Agent", dlPro.getUserAgent());
                if (cookie != null && !cookie.isEmpty()) conn.setRequestProperty("Cookie", cookie);
                if (referer != null && !referer.isEmpty()) conn.setRequestProperty("Referer", referer);
                int code = conn.getResponseCode();
                if (code < 200 || code >= 400) {
                    throw new java.io.IOException("HTTP " + code + " fetching .torrent");
                }
                byte[] raw;
                try (java.io.InputStream in = conn.getInputStream();
                     java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        if (n > 4 * 1024 * 1024 - out.size()) {
                            throw new java.io.IOException("Torrent metadata exceeds 4 MiB.");
                        }
                        out.write(buf, 0, n);
                    }
                    raw = out.toByteArray();
                } finally {
                    conn.disconnect();
                }
                NativeTorrentEngine.StartedTorrent started =
                        NativeTorrentEngine.getInstance().startTorrentBytes(getApplicationContext(), raw);
                recordStartedTorrent(started, url);
            } catch (Throwable e) {
                handler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    activeTorrentMode = false;
                    running = false;
                    startBtn.setEnabled(true);
                    transferActions.setVisibility(View.GONE);
                    String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                    statusText.setText("Torrent start failed: " + msg);
                    Toast.makeText(this, "Could not start torrent: " + msg, Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void startNativeTorrent(Uri torrentUri) {
        beginTorrent("Starting torrent swarm in FS Download System…");
        executor.execute(() -> {
            try {
                NativeTorrentEngine.StartedTorrent started =
                        NativeTorrentEngine.getInstance().startTorrentFile(getApplicationContext(), torrentUri);
                recordStartedTorrent(started, torrentUri.toString());
            } catch (Throwable e) {
                handler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    activeTorrentMode = false;
                    running = false;
                    startBtn.setEnabled(true);
                    transferActions.setVisibility(View.GONE);
                    String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                    statusText.setText("Torrent start failed: " + msg);
                    Toast.makeText(this, "Could not start torrent: " + msg, Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void beginTorrent(String message) {
        activeTorrentMode = true;
        activeTorrentHash = null;
        running = true;
        segmentView.updateTorrent(TorrentPieceProgress.EMPTY);
        segmentView.setContentDescription(null);
        segmentView.setAnimationPaused(false);
        startBtn.setEnabled(false);
        pauseBtn.setEnabled(false);
        cancelBtn.setEnabled(false);
        pauseBtn.setText("Pause");
        transferActions.setVisibility(View.VISIBLE);
        statusText.setText(message);
    }

    private void recordStartedTorrent(NativeTorrentEngine.StartedTorrent started, String source) {
        DownloadHistory.add(getApplicationContext(), started.name(), source, "Downloading via FS Torrent Engine", true);
        handler.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            activeTorrentHash = started.infoHash();
            pauseBtn.setEnabled(true);
            cancelBtn.setEnabled(true);
            renderHistory();
            renderNativeTorrents();
        });
    }

    private NativeTorrentEngine.TaskSnapshot activeTorrent(List<NativeTorrentEngine.TaskSnapshot> tasks) {
        if (!activeTorrentMode || activeTorrentHash == null) return null;
        for (NativeTorrentEngine.TaskSnapshot task : tasks) {
            if (activeTorrentHash.equals(task.infoHash)) return task;
        }
        return null;
    }

    private static String torrentPieceLabel(TorrentPieceProgress pieces) {
        if (pieces.pieceCount == 0) return "Waiting for piece map";
        return pieces.verifiedCount + "/" + pieces.pieceCount + " pieces verified · "
                + pieces.groupCount() + (pieces.groupCount() == 1 ? " segment" : " segments");
    }

    private void removeTorrent(String hash, boolean deleteFiles) {
        NativeTorrentEngine.getInstance().remove(hash, deleteFiles);
        if (activeTorrentMode && hash.equals(activeTorrentHash)) {
            activeTorrentHash = null;
            activeTorrentMode = false;
            running = false;
            startBtn.setEnabled(true);
            transferActions.setVisibility(View.GONE);
            segmentView.reset();
            statusText.setText("Torrent removed.");
        }
    }

    private void renderNativeTorrents() {
        if (nativeTorrentsContainer == null || isFinishing() || isDestroyed()) return;
        try {
            renderNativeTorrentsInternal();
        } catch (Throwable ignored) {
        }
    }

    private void renderNativeTorrentsInternal() {
        if (nativeTorrentsContainer == null) return;
        List<NativeTorrentEngine.TaskSnapshot> tasks = NativeTorrentEngine.getInstance().getSnapshots();
        NativeTorrentEngine.TaskSnapshot active = activeTorrent(tasks);
        if (active != null) {
            boolean saving = "SAVING FILES".equals(active.stateLabel);
            pauseBtn.setEnabled(!saving);
            cancelBtn.setEnabled(!saving);
            pauseBtn.setText("SAVE FAILED".equals(active.stateLabel) ? "Retry save" : active.paused ? "Resume" : "Pause");
            segmentView.setAnimationPaused(active.paused || active.finished);
            segmentView.updateTorrent(active.pieces);
            segmentView.setContentDescription(torrentPieceLabel(active.pieces));
            String sizeStr = MobileTools.formatSize(active.downloadedBytes)
                    + (active.totalBytes > 0 ? " / " + MobileTools.formatSize(active.totalBytes) : "");
            statusText.setText(active.name + " · " + sizeStr
                    + " · ↓ " + MobileTools.formatSize(active.downloadRate) + "/s · "
                    + active.peers + " peers · " + torrentPieceLabel(active.pieces)
                    + (saving ? " · Saving files…" : active.error == null ? "" : " · " + active.error));
            if (active.finished) {
                activeTorrentHash = null;
                activeTorrentMode = false;
                running = false;
                startBtn.setEnabled(true);
                transferActions.setVisibility(View.GONE);
                segmentView.finishTransfer(true, false);
                statusText.setText("Completed " + active.name + " (" + sizeStr + ") · " + torrentPieceLabel(active.pieces));
            }
        }
        nativeTorrentsContainer.removeAllViews();
        if (tasks.isEmpty()) return;

        UiTheme.add(this, nativeTorrentsContainer,
                UiTheme.text(this, "FS TORRENT & MAGNET QUEUE (" + tasks.size() + ")", 12, UiTheme.ORANGE, true), 6);

        for (NativeTorrentEngine.TaskSnapshot t : tasks) {
            LinearLayout card = UiTheme.card(this);
            LinearLayout hdr = UiTheme.horizontal(this);
            int badgeColor = t.finished ? UiTheme.GREEN : (t.paused ? UiTheme.AMBER : UiTheme.ORANGE);
            hdr.addView(UiTheme.badge(this, t.stateLabel, badgeColor));
            TextView nameTv = UiTheme.text(this, "  " + t.name, 14, UiTheme.TEXT_PRIMARY, true);
            hdr.addView(nameTv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            UiTheme.add(this, card, hdr, 6);

            if (t.pieces.groupCount() > 0) {
                SegmentProgressView bar = new SegmentProgressView(this);
                bar.setAnimationPaused(true);
                bar.updateTorrent(t.pieces);
                UiTheme.add(this, card, bar, 4);
            }

            String pct = String.format(Locale.US, "%.1f%%", t.progress * 100f);
            String sizeStr = MobileTools.formatSize(t.downloadedBytes)
                    + (t.totalBytes > 0 ? " / " + MobileTools.formatSize(t.totalBytes) : "");
            String stats = pct + " · " + sizeStr
                    + " · ↓ " + MobileTools.formatSize(t.downloadRate) + "/s"
                    + " · Peers " + t.peers + " (Seeds " + t.seeds + ")";
            UiTheme.add(this, card, UiTheme.text(this, stats, 11, UiTheme.TEXT_MUTED, false), 6);

            UiTheme.add(this, card, UiTheme.text(this, torrentPieceLabel(t.pieces), 11,
                    UiTheme.TEXT_MUTED, false), 6);

            if (t.error != null && !t.error.isEmpty()) {
                UiTheme.add(this, card, UiTheme.text(this, "Error: " + t.error, 11, UiTheme.RED, false), 6);
            }

            boolean saving = "SAVING FILES".equals(t.stateLabel);
            String action = "SAVE FAILED".equals(t.stateLabel) ? "Retry save" : t.paused ? "Resume" : "Pause";
            Button pauseResumeBtn = UiTheme.compactButton(this, action, () -> {
                if (t.paused) NativeTorrentEngine.getInstance().resume(t.infoHash);
                else NativeTorrentEngine.getInstance().pause(t.infoHash);
                renderNativeTorrents();
            });
            Button removeBtn = UiTheme.compactButton(this, "Remove", () -> {
                new AlertDialog.Builder(this)
                        .setTitle("Remove Torrent")
                        .setMessage("Remove " + t.name + "?")
                        .setPositiveButton("Remove & Delete Files", (d, w) -> {
                            removeTorrent(t.infoHash, true);
                            renderNativeTorrents();
                        })
                        .setNeutralButton("Remove Only", (d, w) -> {
                            removeTorrent(t.infoHash, false);
                            renderNativeTorrents();
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            });

            pauseResumeBtn.setEnabled(!saving && !t.finished);
            removeBtn.setEnabled(!saving);

            if (t.playableMediaFile != null) {
                Button playBtn = UiTheme.primaryButton(this, "Play in FS Media Player", () -> {
                    Intent playIntent = new Intent(this, MediaPlayerActivity.class);
                    playIntent.putExtra(MediaPlayerActivity.EXTRA_MEDIA_URI, Uri.fromFile(t.playableMediaFile).toString());
                    playIntent.putExtra(MediaPlayerActivity.EXTRA_MEDIA_TITLE, t.playableMediaFile.getName());
                    startActivity(playIntent);
                });
                UiTheme.add(this, card, playBtn, 6);
            }

            UiTheme.add(this, card, UiTheme.row2(this, pauseResumeBtn, removeBtn), 0);
            UiTheme.add(this, nativeTorrentsContainer, card, 8);
        }
    }

    private void renderHistory() {
        historyContainer.removeAllViews();
        if (activeCategory == DownloadProEngine.FileCategory.QUEUE) {
            renderQueueItems();
            return;
        }
        List<DownloadHistory.Entry> all = DownloadHistory.list(this);
        List<DownloadHistory.Entry> filtered = new ArrayList<>();
        for (DownloadHistory.Entry e : all) {
            DownloadProEngine.FileCategory cat = DownloadProEngine.categorize(e.fileName, e.url);
            if (activeCategory == DownloadProEngine.FileCategory.ALL || cat == activeCategory) {
                filtered.add(e);
            }
        }

        if (filtered.isEmpty()) {
            LinearLayout card = UiTheme.card(this);
            UiTheme.add(this, card, UiTheme.text(this, "No downloads in " + activeCategory.label + " yet.", 12, UiTheme.TEXT_MUTED, false), 0);
            UiTheme.add(this, historyContainer, card, 8);
            return;
        }

        for (DownloadHistory.Entry e : filtered) {
            LinearLayout card = UiTheme.card(this);
            LinearLayout hdr = UiTheme.horizontal(this);
            String tag = DownloadProEngine.categorize(e.fileName, e.url).label.toUpperCase(Locale.US);
            if ("ALL".equals(tag)) tag = "FILE";
            hdr.addView(UiTheme.badge(this, tag, e.success ? UiTheme.GREEN : UiTheme.RED));
            TextView title = UiTheme.text(this, "  " + e.fileName, 13, UiTheme.TEXT_PRIMARY, true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            hdr.addView(title, lp);
            UiTheme.add(this, card, hdr, 4);

            UiTheme.add(this, card, UiTheme.text(this,
                    DownloadHistory.formatTimestamp(e.timestampMs) + " · " + e.summary,
                    11, UiTheme.TEXT_MUTED, false), 6);

            UiTheme.add(this, card, UiTheme.row2(this,
                    UiTheme.compactButton(this, "Re-download", () -> {
                        urlInput.setText(e.url);
                        nameInput.setText(e.fileName);
                    }),
                    UiTheme.compactButton(this, "Copy URL", () -> copyText("Download URL", e.url))), 0);
            UiTheme.add(this, historyContainer, card, 8);
        }
    }

    private void renderQueueItems() {
        List<DownloadProEngine.QueueItem> qList = dlPro.getQueue();
        if (qList.isEmpty()) {
            LinearLayout card = UiTheme.card(this);
            UiTheme.add(this, card, UiTheme.text(this, "Download Queue is empty. Use + Queue or + Batch Grab.", 12, UiTheme.TEXT_MUTED, false), 0);
            UiTheme.add(this, historyContainer, card, 8);
            return;
        }
        for (DownloadProEngine.QueueItem q : qList) {
            LinearLayout card = UiTheme.card(this);
            LinearLayout hdr = UiTheme.horizontal(this);
            hdr.addView(UiTheme.badge(this, q.category.toUpperCase(Locale.US), UiTheme.ORANGE));
            hdr.addView(UiTheme.text(this, "  " + q.filename, 13, UiTheme.TEXT_PRIMARY, true),
                    new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            UiTheme.add(this, card, hdr, 4);
            UiTheme.add(this, card, UiTheme.text(this, q.url, 10, UiTheme.TEXT_MUTED, false), 6);
            UiTheme.add(this, card, UiTheme.row2(this,
                    UiTheme.primaryButton(this, "Start Now", () -> {
                        urlInput.setText(q.url);
                        nameInput.setText(q.filename);
                        activeReferer = q.referer;
                        activeCookie = q.cookie;
                        dlPro.removeQueueItem(q.id);
                        renderHistory();
                        onStartClick();
                    }),
                    UiTheme.compactButton(this, "Remove", () -> {
                        dlPro.removeQueueItem(q.id);
                        renderHistory();
                    })), 0);
            UiTheme.add(this, historyContainer, card, 8);
        }
    }

    private void enqueueCurrentInputs() {
        String url = urlInput.getText().toString().trim();
        if (url.isEmpty()) {
            Toast.makeText(this, "Enter a URL first", Toast.LENGTH_SHORT).show();
            return;
        }
        String name = nameInput.getText().toString().trim();
        dlPro.enqueue(url, name, activeReferer, activeCookie);
        Toast.makeText(this, "Added to Queue", Toast.LENGTH_SHORT).show();
        setCategory(DownloadProEngine.FileCategory.QUEUE);
    }

    private void showBatchGrabDialog() {
        EditText et = new EditText(this);
        et.setHint("Paste links (one per line or HTML snippet)…");
        et.setMinLines(5);
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip() != null && cm.getPrimaryClip().getItemCount() > 0) {
            CharSequence clip = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
            if (clip != null) et.setText(clip.toString());
        }
        new AlertDialog.Builder(this)
                .setTitle("Batch Link Grabber")
                .setView(et)
                .setPositiveButton("Grab All to Queue", (d, w) -> {
                    List<String> links = DownloadProEngine.extractLinks(et.getText().toString());
                    for (String link : links) {
                        dlPro.enqueue(link, "", "", "");
                    }
                    Toast.makeText(this, "Queued " + links.size() + " link(s)", Toast.LENGTH_SHORT).show();
                    setCategory(DownloadProEngine.FileCategory.QUEUE);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showSniffedMediaDialog() {
        List<DownloadProEngine.SniffedMedia> list = DownloadProEngine.getSniffedMedia();
        if (list.isEmpty()) {
            Toast.makeText(this, "No media sniffed yet. Browse a page in FS Browser first.", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] labels = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            labels[i] = "[" + list.get(i).kind + "] " + list.get(i).filename;
        }
        new AlertDialog.Builder(this)
                .setTitle("Detected Browser Media (" + list.size() + ")")
                .setItems(labels, (d, which) -> {
                    DownloadProEngine.SniffedMedia m = list.get(which);
                    urlInput.setText(m.url);
                    nameInput.setText(m.filename);
                    Toast.makeText(this, "Loaded " + m.filename, Toast.LENGTH_SHORT).show();
                })
                .setNeutralButton("Queue All", (d, w) -> {
                    for (DownloadProEngine.SniffedMedia m : list) {
                        dlPro.enqueue(m.url, m.filename, "", "");
                    }
                    setCategory(DownloadProEngine.FileCategory.QUEUE);
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void showEngineSettingsDialog() {
        LinearLayout box = UiTheme.vertical(this);
        box.setPadding(UiTheme.dp(this, 16), UiTheme.dp(this, 12), UiTheme.dp(this, 16), UiTheme.dp(this, 8));

        TextView threadTv = UiTheme.text(this, "Parallel Threads: " + dlPro.getThreadCount(), 12, UiTheme.TEXT_PRIMARY, true);
        UiTheme.add(this, box, threadTv, 4);
        List<View> tPills = new ArrayList<>();
        for (int t : new int[]{1, 4, 8, 16, 32}) {
            tPills.add(UiTheme.miniPill(this, t + "T", () -> {
                dlPro.setThreadCount(t);
                threadTv.setText("Parallel Threads: " + t);
            }));
        }
        UiTheme.add(this, box, UiTheme.horizontalRail(this, tPills.toArray(new View[0])), 8);

        TextView speedTv = UiTheme.text(this, "Speed Limit: " + (dlPro.getSpeedLimitKbps() == 0 ? "Unlimited" : dlPro.getSpeedLimitKbps() + " KB/s"),
                12, UiTheme.TEXT_PRIMARY, true);
        UiTheme.add(this, box, speedTv, 4);
        List<View> sPills = new ArrayList<>();
        for (int kb : new int[]{0, 256, 512, 1024, 2048, 5120}) {
            String lbl = kb == 0 ? "Max" : (kb >= 1024 ? (kb / 1024) + "MB/s" : kb + "KB/s");
            sPills.add(UiTheme.miniPill(this, lbl, () -> {
                dlPro.setSpeedLimitKbps(kb);
                NativeTorrentEngine.getInstance().applySpeedLimit(kb);
                speedTv.setText("Speed Limit: " + (kb == 0 ? "Unlimited" : kb + " KB/s"));
            }));
        }
        UiTheme.add(this, box, UiTheme.horizontalRail(this, sPills.toArray(new View[0])), 8);

        android.widget.CheckBox wifiCb = new android.widget.CheckBox(this);
        wifiCb.setText("Wi-Fi Only Downloads");
        wifiCb.setChecked(dlPro.isWifiOnly());
        wifiCb.setOnCheckedChangeListener((v, checked) -> dlPro.setWifiOnly(checked));
        UiTheme.add(this, box, wifiCb, 6);

        UiTheme.add(this, box, UiTheme.row2(this,
                UiTheme.compactButton(this, "UA: Android", () -> {
                    dlPro.setUserAgent(DownloadProEngine.UA_ANDROID_CHROME);
                    Toast.makeText(this, "User-Agent: Android Chrome", Toast.LENGTH_SHORT).show();
                }),
                UiTheme.compactButton(this, "UA: Desktop", () -> {
                    dlPro.setUserAgent(DownloadProEngine.UA_DESKTOP_CHROME);
                    Toast.makeText(this, "User-Agent: Desktop Chrome", Toast.LENGTH_SHORT).show();
                })), 0);

        new AlertDialog.Builder(this)
                .setTitle("FS Download Engine Settings")
                .setView(box)
                .setPositiveButton("Done", null)
                .show();
    }

    private void pickFileForAction(int reqCode, String mime) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(mime);
        startActivityForResult(i, reqCode);
    }

    private void copyText(String label, String val) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText(label, val));
            Toast.makeText(this, label + " copied", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (choosingDestination) {
            state.putString("pendingUrl", activeUrl);
            state.putString("pendingName", activeName);
            state.putBoolean("choosingDestination", true);
        }
    }

    @Override
    protected void onDestroy() {
        if (transfer != null) transfer.cancel();
        handler.removeCallbacksAndMessages(null);
        executor.shutdownNow();
        super.onDestroy();
    }
}
