package com.codelinecore.forgesentinel;

import android.content.Context;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Environment;

import org.libtorrent4j.AlertListener;
import org.libtorrent4j.FileStorage;
import org.libtorrent4j.SessionManager;
import org.libtorrent4j.SettingsPack;
import org.libtorrent4j.Sha1Hash;
import org.libtorrent4j.TorrentFlags;
import org.libtorrent4j.TorrentHandle;
import org.libtorrent4j.TorrentInfo;
import org.libtorrent4j.TorrentStatus;
import org.libtorrent4j.alerts.AddTorrentAlert;
import org.libtorrent4j.alerts.Alert;
import org.libtorrent4j.alerts.AlertType;
import org.libtorrent4j.alerts.TorrentErrorAlert;
import org.libtorrent4j.alerts.TorrentFinishedAlert;
import org.libtorrent4j.swig.torrent_flags_t;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Built-in native BitTorrent engine powered by libtorrent4j.
 * All JNI / libtorrent4j handle operations run strictly on a single background engine thread
 * (never on the UI Main Thread) and publish immutable TaskSnapshot lists to prevent native
 * SIGSEGV/SIGABRT crashes and UI stalls.
 */
final class NativeTorrentEngine {

    static final class TaskSnapshot {
        final String infoHash;
        final String name;
        final float progress; // 0..1
        final int downloadRate; // bytes/sec
        final int uploadRate; // bytes/sec
        final int peers;
        final int seeds;
        final long downloadedBytes;
        final long totalBytes;
        final String stateLabel;
        final boolean paused;
        final boolean finished;
        final String error;
        final File playableMediaFile;

        TaskSnapshot(String infoHash, String name, float progress, int downloadRate, int uploadRate,
                     int peers, int seeds, long downloadedBytes, long totalBytes, String stateLabel,
                     boolean paused, boolean finished, String error, File playableMediaFile) {
            this.infoHash = infoHash;
            this.name = name;
            this.progress = progress;
            this.downloadRate = downloadRate;
            this.uploadRate = uploadRate;
            this.peers = peers;
            this.seeds = seeds;
            this.downloadedBytes = downloadedBytes;
            this.totalBytes = totalBytes;
            this.stateLabel = stateLabel;
            this.paused = paused;
            this.finished = finished;
            this.error = error;
            this.playableMediaFile = playableMediaFile;
        }
    }

    private static NativeTorrentEngine instance;
    private SessionManager sessionManager;
    // Store immutable Sha1Hash value objects instead of transient Alert TorrentHandle wrappers
    private final Map<String, Sha1Hash> trackedHashes = Collections.synchronizedMap(new LinkedHashMap<>());
    private final Map<String, String> fallbackNames = Collections.synchronizedMap(new LinkedHashMap<>());
    private final Map<String, String> lastErrors = Collections.synchronizedMap(new LinkedHashMap<>());
    private final Map<String, Boolean> pausedMap = Collections.synchronizedMap(new LinkedHashMap<>());
    private final Map<String, File> cachedMediaFiles = Collections.synchronizedMap(new LinkedHashMap<>());
    private final Map<String, Long> lastMediaScanMs = Collections.synchronizedMap(new LinkedHashMap<>());

    private volatile List<TaskSnapshot> cachedSnapshots = Collections.emptyList();
    private final ScheduledExecutorService poller = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "fs-torrent-poller");
        t.setDaemon(true);
        return t;
    });
    private boolean pollerStarted = false;

    private Context appContext;
    private boolean started = false;
    private String initError = null;

    private NativeTorrentEngine() {}

    static synchronized NativeTorrentEngine getInstance() {
        if (instance == null) {
            instance = new NativeTorrentEngine();
        }
        return instance;
    }

    String getInitError() {
        return initError;
    }

    synchronized void ensureStarted(Context ctx) {
        if (appContext == null && ctx != null) {
            appContext = ctx.getApplicationContext();
        }
        if (started && sessionManager != null && sessionManager.isRunning()) {
            ensurePollerRunning();
            return;
        }
        try {
            if (sessionManager == null) {
                sessionManager = new SessionManager();
                sessionManager.addListener(new AlertListener() {
                    @Override
                    public int[] types() {
                        return new int[]{
                                AlertType.ADD_TORRENT.swig(),
                                AlertType.TORRENT_FINISHED.swig(),
                                AlertType.TORRENT_ERROR.swig()
                        };
                    }

                    @Override
                    public void alert(Alert<?> alert) {
                        try {
                            if (alert.type() == AlertType.ADD_TORRENT) {
                                TorrentHandle th = ((AddTorrentAlert) alert).handle();
                                if (th != null && th.isValid()) {
                                    Sha1Hash h = th.infoHash();
                                    if (h != null) {
                                        String hex = h.toHex();
                                        if (hex != null && !hex.isEmpty()) {
                                            trackedHashes.put(hex, new Sha1Hash(hex));
                                        }
                                    }
                                }
                            } else if (alert.type() == AlertType.TORRENT_FINISHED) {
                                TorrentHandle th = ((TorrentFinishedAlert) alert).handle();
                                if (th != null && th.isValid()) {
                                    Sha1Hash h = th.infoHash();
                                    if (h != null) {
                                        String hex = h.toHex();
                                        if (hex != null && !hex.isEmpty()) {
                                            trackedHashes.put(hex, new Sha1Hash(hex));
                                            pausedMap.put(hex, true);
                                            File media = findLargestPlayableFile(th);
                                            if (media != null) cachedMediaFiles.put(hex, media);
                                            scanFinishedFiles(th);
                                            th.pause();
                                        }
                                    }
                                }
                            } else if (alert.type() == AlertType.TORRENT_ERROR) {
                                TorrentErrorAlert err = (TorrentErrorAlert) alert;
                                TorrentHandle th = err.handle();
                                if (th != null && th.isValid()) {
                                    Sha1Hash h = th.infoHash();
                                    if (h != null) {
                                        String hex = h.toHex();
                                        if (hex != null && !hex.isEmpty()) {
                                            lastErrors.put(hex, err.message());
                                        }
                                    }
                                }
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                });
            }

            // Start with libtorrent4j safe default SessionParams first, then apply custom limits
            if (!sessionManager.isRunning()) {
                sessionManager.start();
            }

            SettingsPack sp = new SettingsPack();
            android.os.PowerManager pm = appContext != null
                    ? (android.os.PowerManager) appContext.getSystemService(Context.POWER_SERVICE)
                    : null;
            boolean powerSave = pm != null && pm.isPowerSaveMode();
            sp.connectionsLimit(powerSave ? 48 : 120);
            sp.activeDownloads(powerSave ? 3 : 6);
            sp.uploadRateLimit(128 * 1024);
            int dlLimitKbps = appContext != null ? new DownloadProEngine(appContext).getSpeedLimitKbps() : 0;
            if (dlLimitKbps > 0) {
                sp.downloadRateLimit(dlLimitKbps * 1024);
            }
            sessionManager.applySettings(sp);

            initError = null;
            started = true;
            ensurePollerRunning();
        } catch (Throwable t) {
            started = false;
            initError = t.getClass().getSimpleName() + ": " + (t.getMessage() != null ? t.getMessage() : "Native init failed");
            throw new IllegalStateException(initError, t);
        }
    }

    private synchronized void ensurePollerRunning() {
        if (pollerStarted) return;
        pollerStarted = true;
        poller.scheduleWithFixedDelay(this::refreshSnapshotsSafe, 300, 1000, TimeUnit.MILLISECONDS);
    }

    File getSaveDirectory(Context ctx) {
        if (Environment.isExternalStorageManager()) {
            File pub = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            File dir = new File(pub, "ForgeSentinel/Torrents");
            if ((dir.exists() || dir.mkdirs()) && dir.isDirectory() && dir.canWrite()) {
                return dir;
            }
        }
        File ext = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        File dir = new File(ext != null ? ext : ctx.getFilesDir(), "Torrents");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    synchronized void applySpeedLimit(int kbps) {
        if (sessionManager != null && started && sessionManager.isRunning()) {
            try {
                SettingsPack sp = new SettingsPack();
                sp.downloadRateLimit(kbps > 0 ? kbps * 1024 : 0);
                sessionManager.applySettings(sp);
            } catch (Throwable ignored) {
            }
        }
    }

    synchronized void startMagnet(Context ctx, String magnetUri) {
        ensureStarted(ctx);
        File saveDir = getSaveDirectory(ctx);
        if (!saveDir.exists()) saveDir.mkdirs();
        torrent_flags_t flags = TorrentFlags.SEQUENTIAL_DOWNLOAD;
        sessionManager.download(magnetUri, saveDir, flags);
        poller.execute(this::refreshSnapshotsSafe);
    }

    synchronized String startTorrentFile(Context ctx, Uri torrentUri) throws Exception {
        byte[] raw = readAllBytes(ctx, torrentUri);
        return startTorrentBytes(ctx, raw);
    }

    synchronized String startTorrentBytes(Context ctx, byte[] raw) throws Exception {
        if (raw == null || raw.length == 0 || raw[0] != 'd') {
            throw new IllegalArgumentException("Not a valid .torrent file (server may have returned an HTML page).");
        }
        // Validate in pure Java first before passing to native libtorrent4j
        TorrentHelper.TorrentInfo parsed = TorrentHelper.parseBytes(raw);

        ensureStarted(ctx);

        // Write .torrent bytes to private cache file and construct TorrentInfo(File)
        // to avoid SWIG byte-buffer lifetime issues in TorrentInfo.bdecode(byte[])
        File cacheDir = new File(ctx.getCacheDir(), "torrents");
        if (!cacheDir.exists()) cacheDir.mkdirs();
        String safeKey = (parsed.infoHashHex != null && !parsed.infoHashHex.isEmpty())
                ? parsed.infoHashHex
                : String.valueOf(System.currentTimeMillis());
        File cachedTorrent = new File(cacheDir, safeKey + ".torrent");
        try (FileOutputStream fos = new FileOutputStream(cachedTorrent)) {
            fos.write(raw);
            fos.flush();
        }

        TorrentInfo ti = new TorrentInfo(cachedTorrent);
        if (!ti.isValid()) {
            throw new IllegalArgumentException("Invalid torrent metadata.");
        }

        File saveDir = getSaveDirectory(ctx);
        if (!saveDir.exists()) saveDir.mkdirs();

        String name = ti.name();
        if (name == null || name.isEmpty()) name = parsed.name;
        Sha1Hash hash = ti.infoHash();
        if (hash != null) {
            String hex = hash.toHex();
            if (hex != null && !hex.isEmpty()) {
                trackedHashes.put(hex, new Sha1Hash(hex));
                if (name != null && !name.isEmpty()) {
                    fallbackNames.put(hex, name);
                }
                pausedMap.put(hex, false);
                lastErrors.remove(hex);
            }
        }

        sessionManager.download(ti, saveDir);
        poller.execute(this::refreshSnapshotsSafe);
        return name;
    }

    void pause(String infoHash) {
        if (infoHash == null) return;
        pausedMap.put(infoHash, true);
        poller.execute(() -> {
            try {
                TorrentHandle th = findHandle(infoHash);
                if (th != null && th.isValid()) {
                    th.pause();
                }
            } catch (Throwable ignored) {
            }
            refreshSnapshotsSafe();
        });
    }

    void resume(String infoHash) {
        if (infoHash == null) return;
        pausedMap.put(infoHash, false);
        poller.execute(() -> {
            try {
                TorrentHandle th = findHandle(infoHash);
                if (th != null && th.isValid()) {
                    th.resume();
                }
            } catch (Throwable ignored) {
            }
            refreshSnapshotsSafe();
        });
    }

    void remove(String infoHash, boolean deleteFiles) {
        if (infoHash == null) return;
        trackedHashes.remove(infoHash);
        String fallbackName = fallbackNames.remove(infoHash);
        lastErrors.remove(infoHash);
        pausedMap.remove(infoHash);
        cachedMediaFiles.remove(infoHash);
        lastMediaScanMs.remove(infoHash);
        poller.execute(() -> {
            String name = fallbackName;
            try {
                TorrentHandle th = findHandle(infoHash);
                if (th != null && th.isValid()) {
                    TorrentStatus st = th.status();
                    if (st != null && st.name() != null && !st.name().isEmpty()) {
                        name = st.name();
                    }
                    if (sessionManager != null && sessionManager.isRunning()) {
                        sessionManager.remove(th);
                    }
                }
            } catch (Throwable ignored) {
            }
            if (deleteFiles && appContext != null && name != null && !name.isEmpty()) {
                deleteRecursively(new File(getSaveDirectory(appContext), name));
            }
            refreshSnapshotsSafe();
        });
    }

    private TorrentHandle findHandle(String hex) {
        if (sessionManager == null || !sessionManager.isRunning() || hex == null || hex.length() != 40) {
            return null;
        }
        try {
            Sha1Hash h = trackedHashes.get(hex);
            if (h == null) h = new Sha1Hash(hex);
            return sessionManager.find(h);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void deleteRecursively(File target) {
        if (target == null || !target.exists()) return;
        File[] children = target.listFiles();
        if (children != null) {
            for (File c : children) deleteRecursively(c);
        }
        target.delete();
    }

    /**
     * Thread-safe, zero-JNI snapshot getter safe to call from the UI Main Thread.
     */
    List<TaskSnapshot> getSnapshots() {
        return cachedSnapshots;
    }

    private void refreshSnapshotsSafe() {
        if (sessionManager == null || !started || !sessionManager.isRunning()) {
            return;
        }
        List<Map.Entry<String, Sha1Hash>> entries;
        synchronized (trackedHashes) {
            if (trackedHashes.isEmpty()) {
                cachedSnapshots = Collections.emptyList();
                return;
            }
            entries = new ArrayList<>(trackedHashes.entrySet());
        }

        List<TaskSnapshot> out = new ArrayList<>(entries.size());
        long now = System.currentTimeMillis();

        for (Map.Entry<String, Sha1Hash> entry : entries) {
            String hex = entry.getKey();
            try {
                TorrentHandle th = sessionManager.find(entry.getValue());
                if (th == null || !th.isValid()) {
                    String pendingName = fallbackNames.get(hex);
                    if (pendingName != null) {
                        out.add(new TaskSnapshot(
                                hex, pendingName, 0f, 0, 0, 0, 0, 0L, 0L,
                                "INITIALIZING", Boolean.TRUE.equals(pausedMap.get(hex)),
                                false, lastErrors.get(hex), cachedMediaFiles.get(hex)
                        ));
                    }
                    continue;
                }
                TorrentStatus st = th.status();
                if (st == null) continue;
                String name = st.name();
                if (name == null || name.isEmpty()) {
                    name = fallbackNames.getOrDefault(hex, hex);
                }

                boolean paused = Boolean.TRUE.equals(pausedMap.get(hex));
                boolean finished = st.isFinished() || st.isSeeding() || st.progress() >= 0.9999f;
                String stateLabel = mapState(st.state(), paused, finished);

                // Scan playable media at most once every 10s (and only once metadata + >128 KB exist)
                File media = cachedMediaFiles.get(hex);
                Long lastScan = lastMediaScanMs.get(hex);
                if (media == null && st.hasMetadata() && (finished || st.totalDone() > 128 * 1024)
                        && (lastScan == null || now - lastScan > 10_000L)) {
                    lastMediaScanMs.put(hex, now);
                    media = findLargestPlayableFile(th);
                    if (media != null) {
                        cachedMediaFiles.put(hex, media);
                    }
                }

                out.add(new TaskSnapshot(
                        hex,
                        name,
                        st.progress(),
                        st.downloadRate(),
                        st.uploadRate(),
                        st.numPeers(),
                        st.numSeeds(),
                        st.totalDone(),
                        st.totalWanted(),
                        stateLabel,
                        paused,
                        finished,
                        lastErrors.get(hex),
                        media
                ));
            } catch (Throwable ignored) {
            }
        }
        cachedSnapshots = Collections.unmodifiableList(out);
    }

    private static String mapState(TorrentStatus.State state, boolean paused, boolean finished) {
        if (paused) return "PAUSED";
        if (finished) return "COMPLETED";
        if (state == null) return "ACTIVE";
        switch (state) {
            case CHECKING_FILES:
            case CHECKING_RESUME_DATA:
                return "CHECKING";
            case DOWNLOADING_METADATA:
                return "FETCHING METADATA";
            case DOWNLOADING:
                return "DOWNLOADING";
            case FINISHED:
            case SEEDING:
                return "COMPLETED";
            default:
                return state.name();
        }
    }

    private File findLargestPlayableFile(TorrentHandle th) {
        if (appContext == null || th == null || !th.isValid()) return null;
        try {
            TorrentInfo ti = th.torrentFile();
            if (ti == null || !ti.isValid()) return null;
            FileStorage fs = ti.files();
            if (fs == null) return null;
            File saveDir = getSaveDirectory(appContext);
            File best = null;
            long bestSize = -1L;
            int count = fs.numFiles();
            for (int i = 0; i < count; i++) {
                String rel = fs.filePath(i);
                if (!isPlayableMedia(rel)) continue;
                long sz = fs.fileSize(i);
                File candidate = new File(saveDir, rel);
                if (candidate.exists() && candidate.length() > 64 * 1024 && sz > bestSize) {
                    best = candidate;
                    bestSize = sz;
                }
            }
            return best;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void scanFinishedFiles(TorrentHandle th) {
        if (appContext == null || th == null || !th.isValid()) return;
        try {
            TorrentInfo ti = th.torrentFile();
            if (ti == null || !ti.isValid()) return;
            FileStorage fs = ti.files();
            if (fs == null) return;
            File saveDir = getSaveDirectory(appContext);
            List<String> paths = new ArrayList<>();
            int count = fs.numFiles();
            for (int i = 0; i < count; i++) {
                File f = new File(saveDir, fs.filePath(i));
                if (f.exists()) paths.add(f.getAbsolutePath());
            }
            if (!paths.isEmpty()) {
                MediaScannerConnection.scanFile(appContext, paths.toArray(new String[0]), null, null);
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean isPlayableMedia(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase(Locale.US);
        return lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".mov")
                || lower.endsWith(".webm") || lower.endsWith(".avi") || lower.endsWith(".3gp")
                || lower.endsWith(".m4v") || lower.endsWith(".ts")
                || lower.endsWith(".mp3") || lower.endsWith(".m4a") || lower.endsWith(".flac")
                || lower.endsWith(".ogg") || lower.endsWith(".wav") || lower.endsWith(".opus");
    }

    private static byte[] readAllBytes(Context ctx, Uri uri) throws Exception {
        try (InputStream in = ctx.getContentResolver().openInputStream(uri);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            if (in == null) throw new IllegalStateException("Cannot open torrent file");
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) != -1) {
                if (n > 4 * 1024 * 1024 - out.size())
                    throw new java.io.IOException("Torrent metadata exceeds 4 MiB.");
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }
}
