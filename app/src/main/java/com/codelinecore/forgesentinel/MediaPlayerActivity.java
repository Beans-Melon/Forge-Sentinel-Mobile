package com.codelinecore.forgesentinel;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PictureInPictureParams;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Color;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.media.audiofx.LoudnessEnhancer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Rational;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * FS Media Player — built-in multi-format local & stream video/audio player
 * Full-screen local media player with speed control, aspect-ratio scaling, track selection,
 * A-B loop, loudness boost, brightness/volume controls, touch lock, sleep timer,
 * MediaStore library browser, and Picture-in-Picture support.
 */
public class MediaPlayerActivity extends Activity implements SurfaceHolder.Callback {

    public static final String EXTRA_MEDIA_URI = "extra_media_uri";
    public static final String EXTRA_MEDIA_TITLE = "extra_media_title";

    private static final int REQ_OPEN_MEDIA = 4101;
    private static final float[] SPEEDS = {0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f};
    private static final String[] ASPECT_LABELS = {"Fit", "Fill", "16:9", "4:3"};
    private static final int[] BOOST_MB = {0, 600, 1200};
    private static final int[] SLEEP_MINUTES = {0, 15, 30, 60};

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private MediaPlayer mediaPlayer;
    private LoudnessEnhancer loudnessEnhancer;
    private SurfaceView surfaceView;
    private FrameLayout videoFrame;
    private boolean surfaceReady = false;

    private LinearLayout topBar;
    private LinearLayout controlsPanel;
    private LinearLayout audioOverlay;
    private TextView audioOverlayTitle;
    private TextView audioOverlaySub;
    private TextView titleView;
    private TextView statusBadge;
    private TextView timeElapsedView;
    private TextView timeTotalView;
    private TextView metaView;
    private SeekBar seekBar;
    private Button playPauseBtn;
    private Button speedBtn;
    private Button aspectBtn;
    private Button loopBtn;
    private Button boostBtn;
    private Button bgAudioBtn;
    private Button sleepBtn;
    private Button lockBtn;
    private Button unlockOverlayBtn;

    private Uri currentUri;
    private String currentTitle = "No media loaded";
    private int videoWidth = 0;
    private int videoHeight = 0;
    private boolean isPrepared = false;
    private boolean userSeeking = false;
    private boolean touchLocked = false;
    private boolean controlsVisible = true;
    private boolean backgroundAudio = false;

    private int speedIndex = 2; // 1.0x
    private int aspectIndex = 0; // Fit
    private int boostIndex = 0; // 0 dB
    private int sleepIndex = 0; // Off
    private long sleepDeadlineMs = 0L;

    // Loop modes: 0 = Off, 1 = Repeat One, 2 = Set A, 3 = A-B Active
    private int loopMode = 0;
    private int loopStartMs = -1;
    private int loopEndMs = -1;

    private float currentBrightness = -1f; // system default

    private final Runnable progressTicker = new Runnable() {
        @Override
        public void run() {
            updateProgress();
            if (mediaPlayer != null && isPrepared && mediaPlayer.isPlaying()) {
                handler.postDelayed(this, 1000);
            }
        }
    };

    private static final class MediaItem {
        final Uri uri;
        final String title;
        final long durationMs;
        final long sizeBytes;
        final boolean isVideo;

        MediaItem(Uri uri, String title, long durationMs, long sizeBytes, boolean isVideo) {
            this.uri = uri;
            this.title = title;
            this.durationMs = durationMs;
            this.sizeBytes = sizeBytes;
            this.isVideo = isVideo;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(UiTheme.BG);
        getWindow().setNavigationBarColor(UiTheme.BG);

        buildUi();
        handleIncomingIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
    }

    private void buildUi() {
        LinearLayout root = UiTheme.vertical(this);
        root.setBackgroundColor(UiTheme.BG);
        UiTheme.insetRoot(root, 0, 0, 0);

        // Top bar
        topBar = UiTheme.vertical(this);
        topBar.setBackgroundColor(UiTheme.CARD);
        int pad = UiTheme.dp(this, 10);
        topBar.setPadding(pad, pad, pad, pad);

        LinearLayout headerRow = UiTheme.horizontal(this);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        Button backBtn = UiTheme.compactButton(this, "←", this::finish);
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(
                UiTheme.dp(this, 48), UiTheme.dp(this, 48));
        backBtn.setContentDescription("Back");
        backLp.rightMargin = UiTheme.dp(this, 8);
        headerRow.addView(backBtn, backLp);
        headerRow.addView(UiTheme.brandIcon(this, 26));

        LinearLayout titleCol = UiTheme.vertical(this);
        TextView brand = UiTheme.text(this, "FS MEDIA PLAYER", 12, UiTheme.ORANGE, true);
        titleView = UiTheme.text(this, currentTitle, 14, UiTheme.TEXT_PRIMARY, true);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleCol.addView(brand);
        titleCol.addView(titleView);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.rightMargin = UiTheme.dp(this, 8);
        headerRow.addView(titleCol, titleLp);

        statusBadge = UiTheme.badge(this, "IDLE", UiTheme.TEXT_MUTED);
        headerRow.addView(statusBadge);
        topBar.addView(headerRow);

        // Quick source + window row
        LinearLayout sourceRow = UiTheme.horizontal(this);
        LinearLayout.LayoutParams srcRowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        srcRowLp.topMargin = UiTheme.dp(this, 8);

        Button openFileBtn = UiTheme.compactButton(this, "File", this::openFilePicker);
        Button openUrlBtn = UiTheme.compactButton(this, "Stream URL", this::openUrlDialog);
        Button libraryBtn = UiTheme.compactButton(this, "Library", this::openLibraryDialog);
        Button pipBtn = UiTheme.compactButton(this, "PiP", this::enterPipMode);
        lockBtn = UiTheme.compactButton(this, "Lock", this::toggleTouchLock);

        addWeightedButton(sourceRow, openFileBtn, 4);
        addWeightedButton(sourceRow, openUrlBtn, 4);
        addWeightedButton(sourceRow, libraryBtn, 4);
        addWeightedButton(sourceRow, pipBtn, 4);
        addWeightedButton(sourceRow, lockBtn, 0);
        topBar.addView(sourceRow, srcRowLp);

        root.addView(topBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // Video stage
        videoFrame = new FrameLayout(this);
        videoFrame.setBackgroundColor(Color.BLACK);
        videoFrame.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> applyAspectRatio());

        surfaceView = new SurfaceView(this);
        surfaceView.getHolder().addCallback(this);
        FrameLayout.LayoutParams surfLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER);
        videoFrame.addView(surfaceView, surfLp);

        // Audio / Idle overlay
        audioOverlay = UiTheme.vertical(this);
        audioOverlay.setGravity(Gravity.CENTER);
        audioOverlay.setPadding(UiTheme.dp(this, 24), UiTheme.dp(this, 24), UiTheme.dp(this, 24), UiTheme.dp(this, 24));
        audioOverlay.setBackgroundColor(UiTheme.withAlpha(UiTheme.CARD, 0xCC));

        TextView iconLabel = UiTheme.text(this, "FS MEDIA", 22, UiTheme.ORANGE, true);
        iconLabel.setGravity(Gravity.CENTER);
        audioOverlayTitle = UiTheme.text(this, "Open a video, audio file, or stream URL", 15, UiTheme.TEXT_PRIMARY, true);
        audioOverlayTitle.setGravity(Gravity.CENTER);
        audioOverlaySub = UiTheme.text(this,
                "Supports MP4, MKV, WebM, MOV, 3GP, MP3, M4A, FLAC, OGG, WAV, HLS (.m3u8)",
                12, UiTheme.TEXT_MUTED, false);
        audioOverlaySub.setGravity(Gravity.CENTER);

        UiTheme.add(this, audioOverlay, iconLabel, 8);
        UiTheme.add(this, audioOverlay, audioOverlayTitle, 6);
        UiTheme.add(this, audioOverlay, audioOverlaySub, 0);
        videoFrame.addView(audioOverlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Unlock button for touch-lock mode
        unlockOverlayBtn = UiTheme.compactButton(this, "Unlock Screen", this::toggleTouchLock);
        unlockOverlayBtn.setVisibility(View.GONE);
        FrameLayout.LayoutParams unlockLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
        unlockLp.setMargins(pad, pad, pad, pad);
        videoFrame.addView(unlockOverlayBtn, unlockLp);

        videoFrame.setOnClickListener(v -> {
            if (touchLocked) {
                Toast.makeText(this, "Screen locked — tap Unlock Screen", Toast.LENGTH_SHORT).show();
                return;
            }
            controlsVisible = !controlsVisible;
            int vis = controlsVisible ? View.VISIBLE : View.GONE;
            topBar.setVisibility(vis);
            controlsPanel.setVisibility(vis);
        });

        root.addView(videoFrame, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // Controls panel
        controlsPanel = UiTheme.vertical(this);
        controlsPanel.setBackgroundColor(UiTheme.CARD);
        controlsPanel.setPadding(pad, pad, pad, pad);

        metaView = UiTheme.text(this, "Ready — tap File, Stream URL, or Library", 11, UiTheme.TEXT_MUTED, false);
        UiTheme.add(this, controlsPanel, metaView, 4);

        // Seek row
        LinearLayout seekRow = UiTheme.horizontal(this);
        seekRow.setGravity(Gravity.CENTER_VERTICAL);
        timeElapsedView = UiTheme.text(this, "00:00", 11, UiTheme.TEXT_PRIMARY, true);
        timeTotalView = UiTheme.text(this, "00:00", 11, UiTheme.TEXT_MUTED, false);
        seekBar = new SeekBar(this);
        seekBar.setMax(1000);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser && mediaPlayer != null && isPrepared) {
                    int dur = mediaPlayer.getDuration();
                    if (dur > 0) {
                        int target = (int) ((progress / 1000.0) * dur);
                        timeElapsedView.setText(formatTime(target));
                    }
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
                userSeeking = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                userSeeking = false;
                if (mediaPlayer != null && isPrepared) {
                    int dur = mediaPlayer.getDuration();
                    if (dur > 0) {
                        int target = (int) ((bar.getProgress() / 1000.0) * dur);
                        mediaPlayer.seekTo(target);
                    }
                }
            }
        });
        seekRow.addView(timeElapsedView);
        LinearLayout.LayoutParams seekLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        seekLp.leftMargin = UiTheme.dp(this, 6);
        seekLp.rightMargin = UiTheme.dp(this, 6);
        seekRow.addView(seekBar, seekLp);
        seekRow.addView(timeTotalView);
        UiTheme.add(this, controlsPanel, seekRow, 8);

        // Transport row
        LinearLayout transportRow = UiTheme.horizontal(this);
        Button rwBtn = UiTheme.secondaryButton(this, "-10s", () -> seekBy(-10_000));
        playPauseBtn = UiTheme.primaryButton(this, "Play", this::togglePlayPause);
        Button ffBtn = UiTheme.secondaryButton(this, "+10s", () -> seekBy(10_000));
        Button stopBtn = UiTheme.secondaryButton(this, "Stop", this::stopPlayback);
        addWeightedButton(transportRow, rwBtn, 6);
        addWeightedButton(transportRow, playPauseBtn, 6);
        addWeightedButton(transportRow, ffBtn, 6);
        addWeightedButton(transportRow, stopBtn, 0);
        UiTheme.add(this, controlsPanel, transportRow, 8);

        // Keep optional controls in one scrollable row so the video retains space.
        LinearLayout moreControls = UiTheme.horizontal(this);
        speedBtn = UiTheme.compactButton(this, "1.0x", this::cycleSpeed);
        aspectBtn = UiTheme.compactButton(this, "Fit", this::cycleAspectRatio);
        Button tracksBtn = UiTheme.compactButton(this, "Tracks", this::showTracksDialog);
        loopBtn = UiTheme.compactButton(this, "Loop: Off", this::cycleLoopMode);
        boostBtn = UiTheme.compactButton(this, "Boost 0dB", this::cycleBoost);
        Button brightBtn = UiTheme.compactButton(this, "Bright", this::adjustBrightnessDialog);
        Button volBtn = UiTheme.compactButton(this, "Volume", this::adjustVolumeDialog);
        bgAudioBtn = UiTheme.compactButton(this, "BG: Off", this::toggleBackgroundAudio);
        sleepBtn = UiTheme.compactButton(this, "Sleep: Off", this::cycleSleepTimer);
        Button[] optionalControls = {speedBtn, aspectBtn, tracksBtn, loopBtn, boostBtn,
                brightBtn, volBtn, bgAudioBtn, sleepBtn};
        for (Button button : optionalControls) {
            LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cell.rightMargin = UiTheme.dp(this, 4);
            moreControls.addView(button, cell);
        }
        HorizontalScrollView controlsScroll = new HorizontalScrollView(this);
        controlsScroll.addView(moreControls);
        UiTheme.add(this, controlsPanel, controlsScroll, 0);

        root.addView(controlsPanel, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        setContentView(root);
    }

    private void addWeightedButton(LinearLayout row, Button btn, int rightMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        if (rightMarginDp > 0) {
            lp.rightMargin = UiTheme.dp(this, rightMarginDp);
        }
        row.addView(btn, lp);
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent == null) return;
        Uri uri = null;
        String extraUri = intent.getStringExtra(EXTRA_MEDIA_URI);
        if (extraUri != null && !extraUri.trim().isEmpty()) {
            uri = Uri.parse(extraUri.trim());
        } else if (intent.getData() != null) {
            uri = intent.getData();
        }
        String title = intent.getStringExtra(EXTRA_MEDIA_TITLE);
        if (uri != null) {
            loadMedia(uri, title);
        }
    }

    private void openFilePicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"video/*", "audio/*", "application/octet-stream"});
        try {
            startActivityForResult(intent, REQ_OPEN_MEDIA);
        } catch (Exception e) {
            Toast.makeText(this, "Cannot open file picker: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OPEN_MEDIA && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {
            }
            loadMedia(uri, null);
        }
    }

    private void openUrlDialog() {
        EditText input = new EditText(this);
        input.setHint("https://example.com/video.mp4 or .m3u8");
        input.setSingleLine(true);
        input.setTextColor(UiTheme.TEXT_PRIMARY);
        input.setHintTextColor(UiTheme.TEXT_MUTED);
        int p = UiTheme.dp(this, 14);
        input.setPadding(p, p, p, p);

        new AlertDialog.Builder(this)
                .setTitle("Open Network Stream")
                .setView(input)
                .setPositiveButton("Play", (d, w) -> {
                    String url = input.getText().toString().trim();
                    if (!url.isEmpty()) {
                        loadMedia(Uri.parse(url), url);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void openLibraryDialog() {
        Toast.makeText(this, "Scanning device videos & audio...", Toast.LENGTH_SHORT).show();
        executor.execute(() -> {
            List<MediaItem> items = queryDeviceMedia();
            handler.post(() -> showLibraryPicker(items));
        });
    }

    private List<MediaItem> queryDeviceMedia() {
        List<MediaItem> list = new ArrayList<>();
        String[] vCols = {
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.SIZE
        };
        try (Cursor c = getContentResolver().query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI, vCols, null, null,
                MediaStore.Video.Media.DATE_MODIFIED + " DESC")) {
            if (c != null) {
                int idIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID);
                int nameIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME);
                int durIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION);
                int sizeIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE);
                while (c.moveToNext() && list.size() < 150) {
                    Uri u = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, c.getLong(idIdx));
                    list.add(new MediaItem(u, c.getString(nameIdx), c.getLong(durIdx), c.getLong(sizeIdx), true));
                }
            }
        } catch (Exception ignored) {
        }

        String[] aCols = {
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.SIZE
        };
        try (Cursor c = getContentResolver().query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, aCols, null, null,
                MediaStore.Audio.Media.DATE_MODIFIED + " DESC")) {
            if (c != null) {
                int idIdx = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID);
                int nameIdx = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME);
                int durIdx = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION);
                int sizeIdx = c.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE);
                while (c.moveToNext() && list.size() < 250) {
                    Uri u = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.getLong(idIdx));
                    list.add(new MediaItem(u, c.getString(nameIdx), c.getLong(durIdx), c.getLong(sizeIdx), false));
                }
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    private void showLibraryPicker(List<MediaItem> allItems) {
        if (allItems.isEmpty()) {
            Toast.makeText(this, "No local video/audio files found (check storage permission)", Toast.LENGTH_LONG).show();
            return;
        }
        LinearLayout box = UiTheme.vertical(this);
        box.setPadding(UiTheme.dp(this, 12), UiTheme.dp(this, 8), UiTheme.dp(this, 12), UiTheme.dp(this, 8));

        EditText filter = new EditText(this);
        filter.setHint("Filter by filename...");
        filter.setSingleLine(true);
        UiTheme.add(this, box, filter, 8);

        ScrollView scroll = new ScrollView(this);
        LinearLayout listLayout = UiTheme.vertical(this);
        scroll.addView(listLayout);
        box.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, UiTheme.dp(this, 360)));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Device Media Library (" + allItems.size() + ")")
                .setView(box)
                .setNegativeButton("Close", null)
                .create();

        Runnable render = () -> {
            listLayout.removeAllViews();
            String q = filter.getText().toString().trim().toLowerCase(Locale.US);
            for (MediaItem item : allItems) {
                String name = item.title != null ? item.title : "Untitled";
                if (!q.isEmpty() && !name.toLowerCase(Locale.US).contains(q)) continue;
                String label = (item.isVideo ? "[VID] " : "[AUD] ") + name
                        + "  (" + formatTime((int) item.durationMs) + " • " + MobileTools.formatSize(item.sizeBytes) + ")";
                Button rowBtn = UiTheme.compactButton(this, label, () -> {
                    dialog.dismiss();
                    loadMedia(item.uri, name);
                });
                rowBtn.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                UiTheme.add(this, listLayout, rowBtn, 6);
            }
        };
        render.run();

        filter.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { render.run(); }
            @Override public void afterTextChanged(Editable s) {}
        });

        dialog.show();
    }

    private void loadMedia(Uri uri, String explicitTitle) {
        currentUri = uri;
        currentTitle = (explicitTitle != null && !explicitTitle.trim().isEmpty())
                ? explicitTitle.trim()
                : resolveDisplayName(uri);
        titleView.setText(currentTitle);
        audioOverlayTitle.setText(currentTitle);
        audioOverlaySub.setText("Loading media...");
        audioOverlay.setVisibility(View.VISIBLE);
        updateBadge("LOADING", UiTheme.AMBER);

        resetLoopState();
        releasePlayer();

        if (surfaceReady) {
            preparePlayer();
        }
    }

    private void preparePlayer() {
        if (currentUri == null) return;
        try {
            mediaPlayer = new MediaPlayer();
            mediaPlayer.setAudioAttributes(new AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build());
            mediaPlayer.setDisplay(surfaceView.getHolder());
            mediaPlayer.setScreenOnWhilePlaying(true);

            mediaPlayer.setOnPreparedListener(mp -> {
                isPrepared = true;
                videoWidth = mp.getVideoWidth();
                videoHeight = mp.getVideoHeight();
                applyAspectRatio();
                applySpeed();
                applyBoost();

                int dur = Math.max(0, mp.getDuration());
                timeTotalView.setText(formatTime(dur));
                seekBar.setEnabled(dur > 0);

                if (videoWidth > 0 && videoHeight > 0) {
                    audioOverlay.setVisibility(View.GONE);
                    metaView.setText(String.format(Locale.US, "Video %dx%d • Speed %.2fx", videoWidth, videoHeight, SPEEDS[speedIndex]));
                } else {
                    audioOverlay.setVisibility(View.VISIBLE);
                    audioOverlaySub.setText("Audio Playback • " + formatTime(dur));
                    metaView.setText(String.format(Locale.US, "Audio Track • Speed %.2fx", SPEEDS[speedIndex]));
                }

                mp.start();
                playPauseBtn.setText("Pause");
                updateBadge("PLAYING", UiTheme.GREEN);
                handler.removeCallbacks(progressTicker);
                handler.post(progressTicker);
            });

            mediaPlayer.setOnVideoSizeChangedListener((mp, w, h) -> {
                videoWidth = w;
                videoHeight = h;
                if (w > 0 && h > 0) {
                    audioOverlay.setVisibility(View.GONE);
                }
                applyAspectRatio();
            });

            mediaPlayer.setOnCompletionListener(mp -> {
                if (loopMode == 1) {
                    mp.seekTo(0);
                    mp.start();
                } else {
                    playPauseBtn.setText("Play");
                    updateBadge("ENDED", UiTheme.TEXT_MUTED);
                }
            });

            mediaPlayer.setOnErrorListener((mp, what, extra) -> {
                isPrepared = false;
                updateBadge("ERROR", UiTheme.RED);
                audioOverlay.setVisibility(View.VISIBLE);
                audioOverlaySub.setText("Playback error (" + what + "/" + extra + "). Codec or source may not be supported by this device.");
                metaView.setText("Playback failed (" + what + "/" + extra + ")");
                playPauseBtn.setText("Play");
                return true;
            });

            mediaPlayer.setDataSource(this, currentUri);
            mediaPlayer.prepareAsync();
        } catch (Exception e) {
            isPrepared = false;
            updateBadge("ERROR", UiTheme.RED);
            audioOverlay.setVisibility(View.VISIBLE);
            audioOverlaySub.setText("Cannot open source: " + e.getMessage());
            metaView.setText("Error: " + e.getMessage());
        }
    }

    private void togglePlayPause() {
        if (mediaPlayer == null || !isPrepared) {
            if (currentUri != null) preparePlayer();
            return;
        }
        if (mediaPlayer.isPlaying()) {
            mediaPlayer.pause();
            handler.removeCallbacks(progressTicker);
            playPauseBtn.setText("Play");
            updateBadge("PAUSED", UiTheme.AMBER);
        } else {
            mediaPlayer.start();
            handler.removeCallbacks(progressTicker);
            handler.post(progressTicker);
            playPauseBtn.setText("Pause");
            updateBadge("PLAYING", UiTheme.GREEN);
        }
    }

    private void stopPlayback() {
        releasePlayer();
        videoWidth = 0;
        videoHeight = 0;
        seekBar.setProgress(0);
        timeElapsedView.setText("00:00");
        timeTotalView.setText("00:00");
        playPauseBtn.setText("Play");
        audioOverlay.setVisibility(View.VISIBLE);
        audioOverlaySub.setText("Stopped");
        updateBadge("STOPPED", UiTheme.TEXT_MUTED);
    }

    private void seekBy(int deltaMs) {
        if (mediaPlayer == null || !isPrepared) return;
        int dur = mediaPlayer.getDuration();
        int next = Math.max(0, mediaPlayer.getCurrentPosition() + deltaMs);
        if (dur > 0) next = Math.min(dur, next);
        mediaPlayer.seekTo(next);
        updateProgress();
    }

    private void cycleSpeed() {
        speedIndex = (speedIndex + 1) % SPEEDS.length;
        speedBtn.setText(String.format(Locale.US, "%.2gx", SPEEDS[speedIndex]));
        applySpeed();
    }

    private void applySpeed() {
        if (mediaPlayer == null || !isPrepared) return;
        try {
            PlaybackParams params = mediaPlayer.getPlaybackParams();
            params.setSpeed(SPEEDS[speedIndex]);
            mediaPlayer.setPlaybackParams(params);
        } catch (Exception e) {
            Toast.makeText(this, "Speed unsupported for this stream", Toast.LENGTH_SHORT).show();
        }
    }

    private void cycleAspectRatio() {
        aspectIndex = (aspectIndex + 1) % ASPECT_LABELS.length;
        aspectBtn.setText(ASPECT_LABELS[aspectIndex]);
        applyAspectRatio();
    }

    private void applyAspectRatio() {
        int containerW = videoFrame.getWidth();
        int containerH = videoFrame.getHeight();
        if (containerW <= 0 || containerH <= 0) return;

        int targetW = containerW;
        int targetH = containerH;

        float ratio;
        if (aspectIndex == 2) {
            ratio = 16f / 9f;
        } else if (aspectIndex == 3) {
            ratio = 4f / 3f;
        } else if (videoWidth > 0 && videoHeight > 0) {
            ratio = (float) videoWidth / (float) videoHeight;
        } else {
            ratio = (float) containerW / (float) containerH;
        }

        float containerRatio = (float) containerW / (float) containerH;
        if (aspectIndex == 1) { // Fill / crop
            if (containerRatio > ratio) {
                targetW = containerW;
                targetH = Math.round(containerW / ratio);
            } else {
                targetH = containerH;
                targetW = Math.round(containerH * ratio);
            }
        } else { // Fit / 16:9 / 4:3
            if (containerRatio > ratio) {
                targetH = containerH;
                targetW = Math.round(containerH * ratio);
            } else {
                targetW = containerW;
                targetH = Math.round(containerW / ratio);
            }
        }

        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) surfaceView.getLayoutParams();
        lp.width = targetW;
        lp.height = targetH;
        lp.gravity = Gravity.CENTER;
        surfaceView.setLayoutParams(lp);
    }

    private void showTracksDialog() {
        if (mediaPlayer == null || !isPrepared) {
            Toast.makeText(this, "Load media first", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            MediaPlayer.TrackInfo[] tracks = mediaPlayer.getTrackInfo();
            if (tracks == null || tracks.length == 0) {
                Toast.makeText(this, "No selectable tracks reported", Toast.LENGTH_SHORT).show();
                return;
            }
            List<String> labels = new ArrayList<>();
            List<Integer> indices = new ArrayList<>();
            for (int i = 0; i < tracks.length; i++) {
                int type = tracks[i].getTrackType();
                if (type == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO
                        || type == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT
                        || type == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_SUBTITLE) {
                    String kind = (type == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO) ? "Audio" : "Subtitle";
                    String lang = tracks[i].getLanguage();
                    if (lang == null || lang.isEmpty()) lang = "und";
                    labels.add(kind + " #" + i + " (" + lang + ")");
                    indices.add(i);
                }
            }
            if (labels.isEmpty()) {
                Toast.makeText(this, "Single default track only", Toast.LENGTH_SHORT).show();
                return;
            }
            new AlertDialog.Builder(this)
                    .setTitle("Audio & Subtitle Tracks")
                    .setItems(labels.toArray(new String[0]), (d, which) -> {
                        try {
                            mediaPlayer.selectTrack(indices.get(which));
                            Toast.makeText(this, "Selected " + labels.get(which), Toast.LENGTH_SHORT).show();
                        } catch (Exception ex) {
                            Toast.makeText(this, "Cannot switch track: " + ex.getMessage(), Toast.LENGTH_SHORT).show();
                        }
                    })
                    .setNegativeButton("Close", null)
                    .show();
        } catch (Exception e) {
            Toast.makeText(this, "Tracks unavailable: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void cycleLoopMode() {
        if (mediaPlayer == null || !isPrepared) {
            loopMode = (loopMode + 1) % 2;
            loopBtn.setText(loopMode == 1 ? "Loop: One" : "Loop: Off");
            return;
        }
        if (loopMode == 0) {
            loopMode = 1;
            loopBtn.setText("Loop: One");
        } else if (loopMode == 1) {
            loopMode = 2;
            loopStartMs = mediaPlayer.getCurrentPosition();
            loopBtn.setText("A=" + formatTime(loopStartMs) + "→B");
            Toast.makeText(this, "A-B Loop start set. Tap again to set B.", Toast.LENGTH_SHORT).show();
        } else if (loopMode == 2) {
            int pos = mediaPlayer.getCurrentPosition();
            if (pos > loopStartMs + 500) {
                loopEndMs = pos;
                loopMode = 3;
                loopBtn.setText("A-B Loop");
                Toast.makeText(this, "Looping " + formatTime(loopStartMs) + " – " + formatTime(loopEndMs), Toast.LENGTH_SHORT).show();
            } else {
                resetLoopState();
            }
        } else {
            resetLoopState();
        }
    }

    private void resetLoopState() {
        loopMode = 0;
        loopStartMs = -1;
        loopEndMs = -1;
        if (loopBtn != null) loopBtn.setText("Loop: Off");
    }

    private void cycleBoost() {
        boostIndex = (boostIndex + 1) % BOOST_MB.length;
        int db = BOOST_MB[boostIndex] / 100;
        boostBtn.setText("Boost " + db + "dB");
        applyBoost();
    }

    private void applyBoost() {
        if (mediaPlayer == null || !isPrepared) return;
        try {
            if (loudnessEnhancer == null) {
                loudnessEnhancer = new LoudnessEnhancer(mediaPlayer.getAudioSessionId());
            }
            int gainMb = BOOST_MB[boostIndex];
            loudnessEnhancer.setTargetGain(gainMb);
            loudnessEnhancer.setEnabled(gainMb > 0);
        } catch (Exception ignored) {
        }
    }

    private void adjustBrightnessDialog() {
        SeekBar bar = new SeekBar(this);
        bar.setMax(100);
        int cur = currentBrightness < 0f ? 50 : Math.round(currentBrightness * 100f);
        bar.setProgress(cur);
        int p = UiTheme.dp(this, 16);
        bar.setPadding(p, p, p, p);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                currentBrightness = Math.max(0.05f, progress / 100f);
                WindowManager.LayoutParams lp = getWindow().getAttributes();
                lp.screenBrightness = currentBrightness;
                getWindow().setAttributes(lp);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        new AlertDialog.Builder(this)
                .setTitle("Player Brightness")
                .setView(bar)
                .setNeutralButton("Auto", (d, w) -> {
                    currentBrightness = -1f;
                    WindowManager.LayoutParams lp = getWindow().getAttributes();
                    lp.screenBrightness = -1f;
                    getWindow().setAttributes(lp);
                })
                .setPositiveButton("Done", null)
                .show();
    }

    private void adjustVolumeDialog() {
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);

        SeekBar bar = new SeekBar(this);
        bar.setMax(Math.max(1, max));
        bar.setProgress(cur);
        int p = UiTheme.dp(this, 16);
        bar.setPadding(p, p, p, p);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) am.setStreamVolume(AudioManager.STREAM_MUSIC, progress, 0);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        new AlertDialog.Builder(this)
                .setTitle("Media Volume")
                .setView(bar)
                .setPositiveButton("Done", null)
                .show();
    }

    private void toggleBackgroundAudio() {
        backgroundAudio = !backgroundAudio;
        bgAudioBtn.setText(backgroundAudio ? "BG: On" : "BG: Off");
        Toast.makeText(this, backgroundAudio ? "Audio keeps playing in background" : "Pauses when leaving player", Toast.LENGTH_SHORT).show();
    }

    private void cycleSleepTimer() {
        sleepIndex = (sleepIndex + 1) % SLEEP_MINUTES.length;
        int mins = SLEEP_MINUTES[sleepIndex];
        if (mins == 0) {
            sleepDeadlineMs = 0L;
            sleepBtn.setText("Sleep: Off");
        } else {
            sleepDeadlineMs = System.currentTimeMillis() + (mins * 60_000L);
            sleepBtn.setText("Sleep: " + mins + "m");
            Toast.makeText(this, "Playback will pause in " + mins + " minutes", Toast.LENGTH_SHORT).show();
        }
    }

    private void toggleTouchLock() {
        touchLocked = !touchLocked;
        int chromeVis = touchLocked ? View.GONE : View.VISIBLE;
        topBar.setVisibility(chromeVis);
        controlsPanel.setVisibility(chromeVis);
        unlockOverlayBtn.setVisibility(touchLocked ? View.VISIBLE : View.GONE);
        controlsVisible = !touchLocked;
    }

    private void enterPipMode() {
        try {
            Rational aspect = (videoWidth > 0 && videoHeight > 0)
                    ? new Rational(videoWidth, videoHeight)
                    : new Rational(16, 9);
            PictureInPictureParams params = new PictureInPictureParams.Builder()
                    .setAspectRatio(aspect)
                    .build();
            enterPictureInPictureMode(params);
        } catch (Exception e) {
            Toast.makeText(this, "PiP unavailable: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode, Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        int vis = isInPictureInPictureMode ? View.GONE : View.VISIBLE;
        if (!touchLocked) {
            topBar.setVisibility(vis);
            controlsPanel.setVisibility(vis);
        }
        if (isInPictureInPictureMode) {
            unlockOverlayBtn.setVisibility(View.GONE);
        } else if (touchLocked) {
            unlockOverlayBtn.setVisibility(View.VISIBLE);
        }
    }

    private void updateProgress() {
        if (sleepDeadlineMs > 0L && System.currentTimeMillis() >= sleepDeadlineMs) {
            sleepDeadlineMs = 0L;
            sleepIndex = 0;
            sleepBtn.setText("Sleep: Off");
            if (mediaPlayer != null && mediaPlayer.isPlaying()) {
                mediaPlayer.pause();
                playPauseBtn.setText("Play");
                updateBadge("SLEEP", UiTheme.AMBER);
            }
        }

        if (mediaPlayer == null || !isPrepared) return;
        int pos = mediaPlayer.getCurrentPosition();
        int dur = mediaPlayer.getDuration();

        if (loopMode == 3 && loopEndMs > loopStartMs && pos >= loopEndMs) {
            mediaPlayer.seekTo(loopStartMs);
            pos = loopStartMs;
        }

        if (!userSeeking) {
            timeElapsedView.setText(formatTime(pos));
            if (dur > 0) {
                seekBar.setProgress((int) ((pos * 1000L) / dur));
            }
        }
    }

    private void updateBadge(String text, int color) {
        statusBadge.setText(text);
        statusBadge.setTextColor(color);
        statusBadge.setBackground(UiTheme.outlinedRounded(UiTheme.CARD_ALT, color, 8, this));
    }

    private String resolveDisplayName(Uri uri) {
        if (uri == null) return "Unknown";
        if ("content".equalsIgnoreCase(uri.getScheme())) {
            try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    String name = c.getString(0);
                    if (name != null && !name.trim().isEmpty()) return name;
                }
            } catch (Exception ignored) {
            }
        }
        String seg = uri.getLastPathSegment();
        return (seg != null && !seg.trim().isEmpty()) ? seg : uri.toString();
    }

    private static String formatTime(int ms) {
        if (ms < 0) ms = 0;
        int totalSec = ms / 1000;
        int h = totalSec / 3600;
        int m = (totalSec % 3600) / 60;
        int s = totalSec % 60;
        if (h > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        }
        return String.format(Locale.US, "%02d:%02d", m, s);
    }

    private void releasePlayer() {
        handler.removeCallbacks(progressTicker);
        isPrepared = false;
        if (loudnessEnhancer != null) {
            try { loudnessEnhancer.release(); } catch (Exception ignored) {}
            loudnessEnhancer = null;
        }
        if (mediaPlayer != null) {
            try { mediaPlayer.reset(); } catch (Exception ignored) {}
            try { mediaPlayer.release(); } catch (Exception ignored) {}
            mediaPlayer = null;
        }
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        surfaceReady = true;
        if (mediaPlayer != null) {
            mediaPlayer.setDisplay(holder);
        } else if (currentUri != null) {
            preparePlayer();
        }
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        applyAspectRatio();
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        surfaceReady = false;
        if (mediaPlayer != null) {
            try { mediaPlayer.setDisplay(null); } catch (Exception ignored) {}
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (!isInPictureInPictureMode() && !backgroundAudio && mediaPlayer != null && mediaPlayer.isPlaying()) {
            mediaPlayer.pause();
            playPauseBtn.setText("Play");
            updateBadge("PAUSED", UiTheme.AMBER);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        releasePlayer();
        executor.shutdownNow();
    }
}
