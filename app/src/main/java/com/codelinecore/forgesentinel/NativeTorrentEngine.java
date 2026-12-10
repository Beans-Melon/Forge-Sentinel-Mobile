package com.codelinecore.forgesentinel;

import android.app.ActivityManager;
import android.content.Context;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Environment;
import android.os.PowerManager;
import android.util.Log;

import org.libtorrent4j.AddTorrentParams;
import org.libtorrent4j.AlertListener;
import org.libtorrent4j.FileStorage;
import org.libtorrent4j.MoveFlags;
import org.libtorrent4j.PartialPieceInfo;
import org.libtorrent4j.PieceIndexBitfield;
import org.libtorrent4j.SessionHandle;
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
import org.libtorrent4j.alerts.StorageMovedAlert;
import org.libtorrent4j.alerts.StorageMovedFailedAlert;
import org.libtorrent4j.alerts.TorrentAlert;
import org.libtorrent4j.swig.status_flags_t;
import org.libtorrent4j.swig.torrent_flags_t;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Built-in native BitTorrent engine powered by libtorrent4j.
 * All JNI / libtorrent4j handle operations run strictly on a single background engine thread
 * (never on the UI Main Thread) and publish immutable TaskSnapshot lists to prevent native
 * SIGSEGV/SIGABRT crashes and UI stalls.
 */
final class NativeTorrentEngine {

    record StartedTorrent(String infoHash, String name) {}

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
        final TorrentPieceProgress pieces;

        TaskSnapshot(String infoHash, String name, float progress, int downloadRate, int uploadRate,
                     int peers, int seeds, long downloadedBytes, long totalBytes, String stateLabel,
                     boolean paused, boolean finished, String error, File playableMediaFile,
                     TorrentPieceProgress pieces) {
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
            this.pieces = pieces;
        }
    }

    private static NativeTorrentEngine instance;
    private SessionManager sessionManager;
    private status_flags_t snapshotFlags;
    // Store immutable Sha1Hash value objects instead of transient Alert TorrentHandle wrappers
    private final Map<String, Sha1Hash> trackedHashes = Collections.synchronizedMap(new LinkedHashMap<>());
    private final Map<String, String> fallbackNames = Collections.synchronizedMap(new LinkedHashMap<>());
    private final Map<String, String> lastErrors = Collections.synchronizedMap(new LinkedHashMap<>());
    private final Map<String, Boolean> pausedMap = Collections.synchronizedMap(new LinkedHashMap<>());
    private final Map<String, File> cachedMediaFiles = Collections.synchronizedMap(new LinkedHashMap<>());
    private final Map<String, Long> lastMediaScanMs = new LinkedHashMap<>();
    private final Map<String, StorageMove> moves = new LinkedHashMap<>();
    private final Set<String> exported = new HashSet<>();
    private final Set<String> configuredHandles = new HashSet<>();
    private final Set<String> trackerReady = new HashSet<>();
    private record StorageMove(File source, File destination) {}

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
                snapshotFlags = TorrentHandle.QUERY_NAME.or_(TorrentHandle.QUERY_PIECES);
                sessionManager.addListener(new AlertListener() {
                    @Override
                    public int[] types() {
                        return new int[]{
                                AlertType.ADD_TORRENT.swig(),
                                AlertType.STORAGE_MOVED.swig(),
                                AlertType.STORAGE_MOVED_FAILED.swig(),
                                AlertType.TORRENT_ERROR.swig()
                        };
                    }

                    @Override
                    public void alert(Alert<?> alert) {
                        try {
                            dispatchAlert(alert);
                        } catch (RuntimeException failure) {
                            Log.w("FSTorrent", "Could not read native torrent alert", failure);
                        }
                    }
                });
            }

            if (!sessionManager.isRunning()) {
                // Bootstrap with the same default native disk backend as the tested pre-refactor path.
                sessionManager.start();
                PowerManager power = appContext.getSystemService(PowerManager.class);
                ActivityManager memory = appContext.getSystemService(ActivityManager.class);
                int memoryClass = memory != null ? memory.getMemoryClass() : 128;
                int limit = new DownloadProEngine(appContext).getSpeedLimitKbps();
                sessionManager.applySettings(TorrentSessionSettings.create(limit, memoryClass,
                        power != null && power.isPowerSaveMode()));
            }

            initError = null;
            started = true;
            ensurePollerRunning();
        } catch (Throwable t) {
            started = false;
            initError = t.getClass().getSimpleName() + ": " + (t.getMessage() != null ? t.getMessage() : "Native init failed");
            throw new IllegalStateException(initError, t);
        }
    }

    private void dispatchAlert(Alert<?> alert) {
        if (alert instanceof AddTorrentAlert added) {
            if (added.error().getValue() != 0) {
                AddTorrentParams params = added.params();
                TorrentInfo metadata = params.getTorrentInfo();
                String hash = (metadata != null ? metadata.infoHashes() : params.getInfoHashes()).getBest().toHex();
                String error = added.error().getMessage();
                poller.execute(() -> handleTorrentError(hash, error));
            }
            return;
        }
        if (!(alert instanceof TorrentAlert<?> event)) return;
        TorrentHandle handle = event.handle();
        if (handle == null || !handle.isValid()) return;
        String hash = handle.infoHash().toHex();
        if (event instanceof StorageMovedAlert) {
            poller.execute(() -> completeMove(hash, null));
        } else if (event instanceof StorageMovedFailedAlert failure) {
            String message = failure.error().getMessage();
            poller.execute(() -> completeMove(hash, message));
        } else if (event instanceof TorrentErrorAlert) {
            String message = event.message();
            poller.execute(() -> handleTorrentError(hash, message));
        }
    }

    private synchronized void ensurePollerRunning() {
        if (pollerStarted) return;
        pollerStarted = true;
        poller.scheduleWithFixedDelay(this::refreshSnapshotsSafe, 300, 1000, TimeUnit.MILLISECONDS);
    }

    private File getCompletedDirectory(Context ctx) {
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
                sp.downloadRateLimit(TorrentSessionSettings.toBytesPerSecond(kbps));
                sessionManager.applySettings(sp);
            } catch (Throwable ignored) {
            }
        }
    }

    synchronized StartedTorrent startMagnet(Context ctx, String magnetUri) throws IOException {
        ensureStarted(ctx);
        AddTorrentParams magnet = AddTorrentParams.parseMagnetUri(magnetUri);
        return enqueueTorrent(magnet.getInfoHashes().getBest(), magnet.getName(),
                path -> sessionManager.download(magnetUri, path, new torrent_flags_t()));
    }

    synchronized StartedTorrent startTorrentFile(Context ctx, Uri torrentUri) throws Exception {
        byte[] raw = readAllBytes(ctx, torrentUri);
        return startTorrentBytes(ctx, raw);
    }

    synchronized StartedTorrent startTorrentBytes(Context ctx, byte[] raw) throws Exception {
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

        String name = ti.name();
        return enqueueTorrent(ti.infoHashes().getBest(), name == null || name.isEmpty() ? parsed.name : name,
                path -> sessionManager.download(ti, path));
    }

    private StartedTorrent enqueueTorrent(Sha1Hash hash, String name, Consumer<File> submit) throws IOException {
        String hex = hash.toHex();
        String displayName = name == null || name.isEmpty() ? "Torrent" : name;
        if (trackedHashes.containsKey(hex) && !lastErrors.containsKey(hex)) {
            return new StartedTorrent(hex, displayName);
        }

        File external = appContext.getExternalFilesDir(null);
        File root = new File(external == null ? appContext.getFilesDir() : external, "torrent-staging");
        File staging = new File(root, hex);
        Files.createDirectories(staging.toPath());
        TorrentTransferService.startForTransfer(appContext);

        // libtorrent4j queues its own add parameters with sparse storage and normal piece ordering.
        // Register the hash before submission so an immediate native error can be displayed.
        trackedHashes.put(hex, hash);
        fallbackNames.put(hex, displayName);
        lastErrors.remove(hex);
        pausedMap.remove(hex);
        try {
            submit.accept(staging);
        } catch (RuntimeException failure) {
            trackedHashes.remove(hex);
            fallbackNames.remove(hex);
            throw new IOException("Could not enqueue torrent", failure);
        }
        poller.execute(this::refreshSnapshotsSafe);
        return new StartedTorrent(hex, displayName);
    }

    synchronized void pause(String hash) {
        if (hash == null || !trackedHashes.containsKey(hash) || moves.containsKey(hash)) return;
        pausedMap.put(hash, true);
        poller.execute(() -> {
            synchronized (this) {
                pauseHandle(findHandle(hash));
                refreshSnapshotsSafe();
            }
        });
    }

    synchronized void resume(String hash) {
        if (hash == null || !trackedHashes.containsKey(hash) || moves.containsKey(hash) || exported.contains(hash)) return;
        try {
            TorrentTransferService.startForTransfer(appContext);
        } catch (IllegalStateException | SecurityException unavailable) {
            lastErrors.put(hash, "Open FS Download to resume this torrent");
            refreshSnapshotsSafe();
            return;
        }
        poller.execute(() -> {
            synchronized (this) {
                TorrentHandle handle = findHandle(hash);
                if (handle == null) return;
                pausedMap.put(hash, false);
                lastErrors.remove(hash);
                handle.swig().clear_error();
                handle.setFlags(TorrentFlags.AUTO_MANAGED);
                handle.resume();
                refreshSnapshotsSafe();
            }
        });
    }

    void pauseForSystemLimit(String reason) {
        poller.execute(() -> {
            synchronized (this) {
                for (String hash : trackedHashes.keySet()) {
                    if (exported.contains(hash) || moves.containsKey(hash)) continue;
                    if (Boolean.TRUE.equals(pausedMap.put(hash, true))) continue;
                    lastErrors.put(hash, reason);
                    pauseHandle(findHandle(hash));
                }
                refreshSnapshotsSafe();
            }
        });
    }

    private static void pauseHandle(TorrentHandle handle) {
        if (handle != null && handle.isValid()) {
            handle.unsetFlags(TorrentFlags.AUTO_MANAGED);
            handle.pause();
        }
    }

    void remove(String hash, boolean deleteFiles) {
        poller.execute(() -> {
            synchronized (this) {
                if (moves.containsKey(hash)) return;
                TorrentHandle handle = findHandle(hash);
                trackedHashes.remove(hash);
                fallbackNames.remove(hash);
                lastErrors.remove(hash);
                pausedMap.remove(hash);
                cachedMediaFiles.remove(hash);
                lastMediaScanMs.remove(hash);
                trackerReady.remove(hash);
                configuredHandles.remove(hash);
                exported.remove(hash);
                if (handle != null && handle.isValid()) {
                    if (deleteFiles) sessionManager.remove(handle, SessionHandle.DELETE_FILES);
                    else sessionManager.remove(handle);
                }
                refreshSnapshotsSafe();
            }
        });
    }

    private synchronized void handleTorrentError(String hash, String error) {
        if (!trackedHashes.containsKey(hash)) return;
        lastErrors.put(hash, error);
        pausedMap.put(hash, true);
        pauseHandle(findHandle(hash));
        refreshSnapshotsSafe();
    }

    private void beginMove(String hash, TorrentHandle handle) {
        pauseHandle(handle);
        pausedMap.put(hash, true);
        File destination = null;
        try {
            File source = new File(handle.savePath());
            File target = getCompletedDirectory(appContext);
            destination = Files.createTempDirectory(target.toPath(), hash.substring(0, 12) + "-").toFile();
            moves.put(hash, new StorageMove(source, destination));
            cachedMediaFiles.remove(hash);
            lastMediaScanMs.remove(hash);
            // libtorrent performs the move on its disk I/O threads and reports the final outcome.
            handle.moveStorage(destination.getAbsolutePath(), MoveFlags.FAIL_IF_EXIST);
        } catch (IOException | RuntimeException error) {
            moves.remove(hash);
            if (destination != null) destination.delete();
            lastErrors.put(hash, "Could not save completed files: " + error.getMessage());
        }
    }

    private synchronized void completeMove(String hash, String failure) {
        StorageMove move = moves.remove(hash);
        if (move == null) return;
        if (failure == null) {
            exported.add(hash);
            move.source().delete(); // Only remove the now-empty staging directory.
            TorrentHandle handle = findHandle(hash);
            if (handle != null) scanFinishedFiles(handle);
        } else {
            move.destination().delete(); // Retain any data that a failed move may have left here.
            lastErrors.put(hash, "Could not save completed files: " + failure);
        }
        refreshSnapshotsSafe();
    }

    private TorrentHandle findHandle(String hex) {
        if (sessionManager == null || !sessionManager.isRunning() || hex == null || hex.isEmpty()) {
            return null;
        }
        try {
            Sha1Hash h = trackedHashes.get(hex);
            if (h == null) return null;
            return sessionManager.find(h);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Thread-safe, zero-JNI snapshot getter safe to call from the UI Main Thread.
     */
    List<TaskSnapshot> getSnapshots() {
        return cachedSnapshots;
    }

    private synchronized void refreshSnapshotsSafe() {
        if (sessionManager == null || !started || !sessionManager.isRunning()) {
            return;
        }
        List<Map.Entry<String, Sha1Hash>> entries;
        synchronized (trackedHashes) {
            if (trackedHashes.isEmpty()) {
                cachedSnapshots = Collections.emptyList();
                TorrentTransferService.signalStateChange();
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
                                lastErrors.containsKey(hex) ? "START FAILED" : "INITIALIZING",
                                Boolean.TRUE.equals(pausedMap.get(hex)),
                                false, lastErrors.get(hex), cachedMediaFiles.get(hex), TorrentPieceProgress.EMPTY
                        ));
                    }
                    continue;
                }
                if (configuredHandles.add(hex)) {
                    th.swig().set_max_connections(200);
                    if (Boolean.TRUE.equals(pausedMap.get(hex))) pauseHandle(th);
                }
                TorrentStatus st = th.status(snapshotFlags);
                String name = st.name();
                if (name == null || name.isEmpty()) {
                    name = fallbackNames.getOrDefault(hex, hex);
                }

                boolean payloadFinished = st.isFinished() || st.isSeeding();
                if (st.hasMetadata() && trackerReady.add(hex)) {
                    TorrentPublicTrackers.addToVerifiedPublicTorrent(th);
                }
                if (payloadFinished && !exported.contains(hex) && !moves.containsKey(hex)
                        && !lastErrors.containsKey(hex)) {
                    beginMove(hex, th);
                }
                boolean saving = moves.containsKey(hex);
                boolean paused = Boolean.TRUE.equals(pausedMap.get(hex));
                boolean finished = exported.contains(hex);
                TorrentPieceProgress pieces = readPieceProgress(th, st, paused, payloadFinished);
                String stateLabel = saving ? "SAVING FILES" : lastErrors.containsKey(hex)
                        ? (payloadFinished ? "SAVE FAILED" : "PAUSED") : mapState(st.state(), paused, finished);

                // Scan playable media at most once every 10s (and only once metadata + >128 KB exist)
                File media = cachedMediaFiles.get(hex);
                Long lastScan = lastMediaScanMs.get(hex);
                if (!saving && media == null && st.hasMetadata() && (finished || st.totalDone() > 128 * 1024)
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
                        st.downloadPayloadRate(),
                        st.uploadRate(),
                        st.numPeers(),
                        st.numSeeds(),
                        st.totalWantedDone(),
                        st.totalWanted(),
                        stateLabel,
                        paused,
                        finished,
                        lastErrors.get(hex),
                        media,
                        pieces
                ));
            } catch (RuntimeException error) {
                Log.w("FSTorrent", "Could not refresh torrent status", error);
            }
        }
        cachedSnapshots = Collections.unmodifiableList(out);
        TorrentTransferService.signalStateChange();
    }

    private static TorrentPieceProgress readPieceProgress(TorrentHandle handle, TorrentStatus status,
                                                          boolean paused, boolean finished) {
        if (!status.hasMetadata()) return TorrentPieceProgress.EMPTY;

        PieceIndexBitfield bits = status.pieces();
        return TorrentPieceProgress.read(bits.size(), bits.count(), bits::getBit, activePiece -> {
            if (paused || finished || status.state() != TorrentStatus.State.DOWNLOADING) return;
            for (PartialPieceInfo piece : handle.getDownloadQueue()) {
                if (piece.requested() > 0 || piece.writing() > 0) {
                    activePiece.accept(piece.pieceIndex());
                }
            }
        });
    }

    private static String mapState(TorrentStatus.State state, boolean paused, boolean finished) {
        if (finished) return "COMPLETED";
        if (paused) return "PAUSED";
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
            File saveDir = new File(th.savePath());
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
            File saveDir = new File(th.savePath());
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
