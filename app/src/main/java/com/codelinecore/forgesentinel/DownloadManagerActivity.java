package com.codelinecore.forgesentinel;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.URLUtil;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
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

    private enum Filter {
        ALL, MEDIA, TORRENTS, FILES
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private SegmentedDownloader.TransferControl transfer;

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

    private Filter activeFilter = Filter.ALL;
    private Button filterAllBtn;
    private Button filterMediaBtn;
    private Button filterTorrentBtn;
    private Button filterFilesBtn;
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

        LinearLayout root = UiTheme.vertical(this);
        root.setBackgroundColor(UiTheme.BG);
        int padH = UiTheme.dp(this, 14);
        int padTop = UiTheme.dp(this, 12);
        int padBot = UiTheme.dp(this, 14);
        root.setPadding(padH, padTop, padH, padBot);

        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets sys = insets.getInsets(WindowInsets.Type.systemBars());
                v.setPadding(padH + sys.left, padTop + sys.top, padH + sys.right, padBot + sys.bottom);
                return insets;
            });
        }

        // Top Bar
        LinearLayout topBar = UiTheme.horizontal(this);
        topBar.addView(UiTheme.compactButton(this, "← Back", this::finish));
        topBar.addView(UiTheme.brandIcon(this, 26));
        TextView title = UiTheme.text(this, " Download Manager", 18, UiTheme.TEXT_PRIMARY, true);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        topBar.addView(title, tLp);
        topBar.addView(UiTheme.badge(this, "32-SEG", UiTheme.ORANGE));
        UiTheme.add(this, root, topBar, 10);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout body = UiTheme.vertical(this);

        // New Download & Format Card
        LinearLayout dlCard = UiTheme.card(this);
        UiTheme.add(this, dlCard, UiTheme.text(this, "NEW 32-SEGMENT DOWNLOAD / TORRENT", 12, UiTheme.TEXT_MUTED, true), 6);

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
            fb.setTextSize(11);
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
            if (transfer != null) transfer.cancel();
            pauseBtn.setEnabled(false);
        });
        pauseBtn = UiTheme.secondaryButton(this, "Pause", () -> {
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

        // History Filter Bar
        LinearLayout filterBar = UiTheme.horizontal(this);
        filterBar.setBackground(UiTheme.rounded(UiTheme.CARD, 12, this));
        int p = UiTheme.dp(this, 4);
        filterBar.setPadding(p, p, p, p);
        filterAllBtn = createFilterBtn("All", () -> setFilter(Filter.ALL));
        filterMediaBtn = createFilterBtn("Media", () -> setFilter(Filter.MEDIA));
        filterTorrentBtn = createFilterBtn("Torrents", () -> setFilter(Filter.TORRENTS));
        filterFilesBtn = createFilterBtn("Files", () -> setFilter(Filter.FILES));
        Button[] fBtns = {filterAllBtn, filterMediaBtn, filterTorrentBtn, filterFilesBtn};
        for (int i = 0; i < fBtns.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = UiTheme.dp(this, 2);
            filterBar.addView(fBtns[i], lp);
        }
        UiTheme.add(this, body, filterBar, 8);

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
        setFilter(Filter.ALL);
        renderNativeTorrents();
    }

    @Override
    protected void onResume() {
        super.onResume();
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

    private Button createFilterBtn(String label, Runnable r) {
        Button b = UiTheme.compactButton(this, label, r);
        b.setTextSize(12);
        return b;
    }

    private void selectFormat(String fmt) {
        selectedFormat = fmt;
        for (int i = 0; i < formats.length; i++) {
            boolean sel = formats[i].equals(fmt);
            Button b = formatButtons.get(i);
            b.setBackground(sel
                    ? UiTheme.rounded(UiTheme.ORANGE, 10, this)
                    : UiTheme.outlinedRounded(UiTheme.CARD_ALT, UiTheme.BORDER, 10, this));
        }
        String currentName = nameInput.getText().toString().trim();
        if (!currentName.isEmpty() && !"Auto".equals(fmt) && !"Torrent".equals(fmt)) {
            int dot = currentName.lastIndexOf('.');
            String base = dot > 0 ? currentName.substring(0, dot) : currentName;
            nameInput.setText(base + "." + fmt.toLowerCase(Locale.US));
        }
    }

    private void setFilter(Filter f) {
        activeFilter = f;
        styleFilter(filterAllBtn, f == Filter.ALL);
        styleFilter(filterMediaBtn, f == Filter.MEDIA);
        styleFilter(filterTorrentBtn, f == Filter.TORRENTS);
        styleFilter(filterFilesBtn, f == Filter.FILES);
        renderHistory();
    }

    private void styleFilter(Button b, boolean sel) {
        b.setBackground(sel
                ? UiTheme.rounded(UiTheme.ORANGE, 10, this)
                : UiTheme.outlinedRounded(UiTheme.CARD, UiTheme.BORDER, 10, this));
    }

    private void onStartClick() {
        if (running || choosingDestination) return;
        String url = urlInput.getText().toString().trim();
        if (url.isEmpty()) {
            Toast.makeText(this, "Enter a URL or magnet link", Toast.LENGTH_SHORT).show();
            return;
        }
        String lower = url.toLowerCase(Locale.US);
        if (lower.startsWith("magnet:")) {
            executor.execute(() -> {
                try {
                    NativeTorrentEngine.getInstance().startMagnet(this, url);
                    handler.post(() -> {
                        DownloadHistory.add(this, "Magnet Torrent", url, "Started native BitTorrent download", true);
                        renderHistory();
                        statusText.setText("Native torrent started (fetching magnet metadata & peers)…");
                        renderNativeTorrents();
                        Toast.makeText(this, "Downloading torrent natively in FS", Toast.LENGTH_SHORT).show();
                    });
                } catch (Throwable e) {
                    handler.post(() -> {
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
        if ("Torrent".equals(selectedFormat) && !name.toLowerCase(Locale.US).endsWith(".torrent")) {
            name += ".torrent";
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
        }
    }

    private void run32SegmentDownload(String url, String fileName, Uri outputUri) {
        running = true;
        SegmentedDownloader.TransferControl control = new SegmentedDownloader.TransferControl();
        transfer = control;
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
                                handleDownloadedTorrent(outputUri);
                            }
                        });
                    }
                }));
    }

    private void handleDownloadedTorrent(Uri torrentUri) {
        startNativeTorrent(torrentUri);
    }

    private void startNativeTorrent(Uri torrentUri) {
        statusText.setText("Starting native BitTorrent swarm download…");
        executor.execute(() -> {
            try {
                String tName = NativeTorrentEngine.getInstance().startTorrentFile(this, torrentUri);
                DownloadHistory.add(this, tName != null ? tName : "Torrent", torrentUri.toString(),
                        "Native BitTorrent download started", true);
                handler.post(() -> {
                    statusText.setText("Native torrent active: " + (tName != null ? tName : "Swarm"));
                    renderHistory();
                    renderNativeTorrents();
                    Toast.makeText(this, "Downloading " + (tName != null ? tName : "torrent") + " natively in FS", Toast.LENGTH_SHORT).show();
                });
            } catch (Throwable e) {
                handler.post(() -> {
                    statusText.setText("Torrent start failed: " + e.getMessage());
                    Toast.makeText(this, "Could not start torrent: " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void renderNativeTorrents() {
        if (nativeTorrentsContainer == null) return;
        List<NativeTorrentEngine.TaskSnapshot> tasks = NativeTorrentEngine.getInstance().getSnapshots();
        nativeTorrentsContainer.removeAllViews();
        if (tasks.isEmpty()) return;

        UiTheme.add(this, nativeTorrentsContainer,
                UiTheme.text(this, "NATIVE BITTORRENT DOWNLOADS (" + tasks.size() + ")", 12, UiTheme.ORANGE, true), 6);

        for (NativeTorrentEngine.TaskSnapshot t : tasks) {
            LinearLayout card = UiTheme.card(this);
            LinearLayout hdr = UiTheme.horizontal(this);
            int badgeColor = t.finished ? UiTheme.GREEN : (t.paused ? UiTheme.AMBER : UiTheme.ORANGE);
            hdr.addView(UiTheme.badge(this, t.stateLabel, badgeColor));
            TextView nameTv = UiTheme.text(this, "  " + t.name, 14, UiTheme.TEXT_PRIMARY, true);
            hdr.addView(nameTv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            UiTheme.add(this, card, hdr, 6);

            ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            bar.setMax(1000);
            bar.setProgress(Math.round(Math.max(0f, Math.min(1f, t.progress)) * 1000f));
            UiTheme.add(this, card, bar, 4);

            String pct = String.format(Locale.US, "%.1f%%", t.progress * 100f);
            String sizeStr = MobileTools.formatSize(t.downloadedBytes)
                    + (t.totalBytes > 0 ? " / " + MobileTools.formatSize(t.totalBytes) : "");
            String stats = pct + " · " + sizeStr
                    + " · ↓ " + MobileTools.formatSize(t.downloadRate) + "/s"
                    + " · Peers " + t.peers + " (Seeds " + t.seeds + ")";
            UiTheme.add(this, card, UiTheme.text(this, stats, 11, UiTheme.TEXT_MUTED, false), 6);

            if (t.error != null && !t.error.isEmpty()) {
                UiTheme.add(this, card, UiTheme.text(this, "Error: " + t.error, 11, UiTheme.RED, false), 6);
            }

            Button pauseResumeBtn = UiTheme.compactButton(this, t.paused ? "Resume" : "Pause", () -> {
                if (t.paused) NativeTorrentEngine.getInstance().resume(t.infoHash);
                else NativeTorrentEngine.getInstance().pause(t.infoHash);
                renderNativeTorrents();
            });
            Button removeBtn = UiTheme.compactButton(this, "Remove", () -> {
                new AlertDialog.Builder(this)
                        .setTitle("Remove Torrent")
                        .setMessage("Remove " + t.name + "?")
                        .setPositiveButton("Remove & Delete Files", (d, w) -> {
                            NativeTorrentEngine.getInstance().remove(t.infoHash, true);
                            renderNativeTorrents();
                        })
                        .setNeutralButton("Remove Only", (d, w) -> {
                            NativeTorrentEngine.getInstance().remove(t.infoHash, false);
                            renderNativeTorrents();
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            });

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
        List<DownloadHistory.Entry> all = DownloadHistory.list(this);
        List<DownloadHistory.Entry> filtered = new ArrayList<>();
        for (DownloadHistory.Entry e : all) {
            String n = e.fileName.toLowerCase(Locale.US);
            String u = e.url.toLowerCase(Locale.US);
            boolean isTorrent = n.endsWith(".torrent") || u.startsWith("magnet:");
            boolean isMedia = n.endsWith(".mp4") || n.endsWith(".mp3") || n.endsWith(".m4a") || n.endsWith(".webm") || n.endsWith(".mkv");
            if (activeFilter == Filter.ALL
                    || (activeFilter == Filter.TORRENTS && isTorrent)
                    || (activeFilter == Filter.MEDIA && isMedia)
                    || (activeFilter == Filter.FILES && !isTorrent && !isMedia)) {
                filtered.add(e);
            }
        }

        if (filtered.isEmpty()) {
            LinearLayout card = UiTheme.card(this);
            UiTheme.add(this, card, UiTheme.text(this, "No downloads in this category yet.", 13, UiTheme.TEXT_MUTED, false), 0);
            UiTheme.add(this, historyContainer, card, 8);
            return;
        }

        for (DownloadHistory.Entry e : filtered) {
            LinearLayout card = UiTheme.card(this);
            LinearLayout hdr = UiTheme.horizontal(this);
            String nLower = e.fileName.toLowerCase(Locale.US);
            String tag = (nLower.endsWith(".torrent") || e.url.toLowerCase(Locale.US).startsWith("magnet:")) ? "TOR"
                    : (nLower.endsWith(".mp4") || nLower.endsWith(".mkv") ? "MP4"
                    : (nLower.endsWith(".mp3") || nLower.endsWith(".m4a") ? "AUDIO" : "FILE"));
            hdr.addView(UiTheme.badge(this, tag, e.success ? UiTheme.GREEN : UiTheme.RED));
            TextView title = UiTheme.text(this, "  " + e.fileName, 14, UiTheme.TEXT_PRIMARY, true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            hdr.addView(title, lp);
            UiTheme.add(this, card, hdr, 4);

            UiTheme.add(this, card, UiTheme.text(this,
                    DownloadHistory.formatTimestamp(e.timestampMs) + " · " + e.summary,
                    11, UiTheme.TEXT_MUTED, false), 6);

            UiTheme.add(this, card, UiTheme.row2(this,
                    UiTheme.compactButton(this, "Use / Re-download", () -> {
                        urlInput.setText(e.url);
                        nameInput.setText(e.fileName);
                    }),
                    UiTheme.compactButton(this, "Copy URL", () -> copyText("Download URL", e.url))), 0);
            UiTheme.add(this, historyContainer, card, 8);
        }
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
