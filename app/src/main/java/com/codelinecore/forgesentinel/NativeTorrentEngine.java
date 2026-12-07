package com.codelinecore.forgesentinel;

import android.content.Context;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Environment;

import org.libtorrent4j.AlertListener;
import org.libtorrent4j.SessionManager;
import org.libtorrent4j.SessionParams;
import org.libtorrent4j.SettingsPack;
import org.libtorrent4j.TorrentFlags;
import org.libtorrent4j.TorrentHandle;
import org.libtorrent4j.TorrentInfo;
import org.libtorrent4j.TorrentStatus;
import org.libtorrent4j.FileStorage;
import org.libtorrent4j.alerts.AddTorrentAlert;
import org.libtorrent4j.alerts.Alert;
import org.libtorrent4j.alerts.AlertType;
import org.libtorrent4j.alerts.TorrentErrorAlert;
import org.libtorrent4j.alerts.TorrentFinishedAlert;
import org.libtorrent4j.swig.torrent_flags_t;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Built-in native BitTorrent engine powered by libtorrent4j.
 * Downloads .torrent files and magnet: links directly inside Forge Sentinel Mobile
 * into Downloads/ForgeSentinel/Torrents without requiring external torrent apps.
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
    private final Map<String, TorrentHandle> handles = Collections.synchronizedMap(new LinkedHashMap<>());
    private final Map<String, String> lastErrors = Collections.synchronizedMap(new LinkedHashMap<>());
    private final Map<String, Boolean> pausedMap = Collections.synchronizedMap(new LinkedHashMap<>());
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
        if (started) return;
        try {
            if (sessionManager == null) {
                sessionManager = new SessionManager();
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
                                handles.put(th.infoHash().toHex(), th);
                            }
                        } else if (alert.type() == AlertType.TORRENT_FINISHED) {
                            TorrentHandle th = ((TorrentFinishedAlert) alert).handle();
                            if (th != null && th.isValid()) {
                                String hash = th.infoHash().toHex();
                                handles.put(hash, th);
                                scanFinishedFiles(th);
                                th.pause();
                                pausedMap.put(hash, true);
                            }
                        } else if (alert.type() == AlertType.TORRENT_ERROR) {
                            TorrentErrorAlert err = (TorrentErrorAlert) alert;
                            TorrentHandle th = err.handle();
                            if (th != null && th.isValid()) {
                                lastErrors.put(th.infoHash().toHex(), err.message());
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });

            sessionManager.start(new SessionParams(sp));
            initError = null;
            started = true;
        } catch (Throwable t) {
            initError = t.getClass().getSimpleName() + ": " + (t.getMessage() != null ? t.getMessage() : "Native init failed");
            throw new IllegalStateException(initError, t);
        }
    }

    File getSaveDirectory(Context ctx) {
        if (Environment.isExternalStorageManager()) {
            File pub = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            File dir = new File(pub, "ForgeSentinel/Torrents");
            if ((dir.exists() || dir.mkdirs()) && dir.canWrite()) {
                return dir;
            }
        }
        File ext = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        File dir = new File(ext != null ? ext : ctx.getFilesDir(), "Torrents");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    synchronized void applySpeedLimit(int kbps) {
        if (sessionManager != null && started) {
            SettingsPack sp = new SettingsPack();
            sp.downloadRateLimit(kbps > 0 ? kbps * 1024 : 0);
            sessionManager.applySettings(sp);
        }
    }

    synchronized void startMagnet(Context ctx, String magnetUri) {
        ensureStarted(ctx);
        File saveDir = getSaveDirectory(ctx);
        torrent_flags_t flags = TorrentFlags.SEQUENTIAL_DOWNLOAD;
        sessionManager.download(magnetUri, saveDir, flags);
    }

    synchronized String startTorrentFile(Context ctx, Uri torrentUri) throws Exception {
        ensureStarted(ctx);
        byte[] raw = readAllBytes(ctx, torrentUri);
        if (raw.length == 0 || raw[0] != 'd') {
            throw new IllegalArgumentException("Not a valid .torrent file (server may have returned an HTML page).");
        }
        TorrentInfo ti = TorrentInfo.bdecode(raw);
        File saveDir = getSaveDirectory(ctx);
        sessionManager.download(ti, saveDir);
        return ti.name();
    }

    synchronized void pause(String infoHash) {
        TorrentHandle th = handles.get(infoHash);
        if (th != null && th.isValid()) {
            th.pause();
            pausedMap.put(infoHash, true);
        }
    }

    synchronized void resume(String infoHash) {
        TorrentHandle th = handles.get(infoHash);
        if (th != null && th.isValid()) {
            th.resume();
            pausedMap.put(infoHash, false);
        }
    }

    synchronized void remove(String infoHash, boolean deleteFiles) {
        TorrentHandle th = handles.remove(infoHash);
        lastErrors.remove(infoHash);
        pausedMap.remove(infoHash);
        String name = null;
        if (th != null && th.isValid()) {
            name = th.status().name();
            sessionManager.remove(th);
        }
        if (deleteFiles && appContext != null && name != null && !name.isEmpty()) {
            deleteRecursively(new File(getSaveDirectory(appContext), name));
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

    List<TaskSnapshot> getSnapshots() {
        List<TaskSnapshot> out = new ArrayList<>();
        List<TorrentHandle> copy;
        synchronized (handles) {
            copy = new ArrayList<>(handles.values());
        }
        for (TorrentHandle th : copy) {
            try {
                if (th == null || !th.isValid()) continue;
                String hash = th.infoHash().toHex();
                TorrentStatus st = th.status();
                String name = st.name();
                if (name == null || name.isEmpty()) name = hash;

                boolean paused = Boolean.TRUE.equals(pausedMap.get(hash));
                boolean finished = st.isFinished() || st.isSeeding() || st.progress() >= 0.9999f;
                String stateLabel = mapState(st.state(), paused, finished);
                File media = findLargestPlayableFile(th);

                out.add(new TaskSnapshot(
                        hash,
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
                        lastErrors.get(hash),
                        media
                ));
            } catch (Throwable ignored) {
            }
        }
        return out;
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
        if (appContext == null) return null;
        try {
            TorrentInfo ti = th.torrentFile();
            if (ti == null) return null;
            FileStorage fs = ti.files();
            File saveDir = getSaveDirectory(appContext);
            File best = null;
            long bestSize = -1L;
            for (int i = 0; i < fs.numFiles(); i++) {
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
        } catch (Exception ignored) {
            return null;
        }
    }

    private void scanFinishedFiles(TorrentHandle th) {
        if (appContext == null) return;
        try {
            TorrentInfo ti = th.torrentFile();
            if (ti == null) return;
            FileStorage fs = ti.files();
            File saveDir = getSaveDirectory(appContext);
            List<String> paths = new ArrayList<>();
            for (int i = 0; i < fs.numFiles(); i++) {
                File f = new File(saveDir, fs.filePath(i));
                if (f.exists()) paths.add(f.getAbsolutePath());
            }
            if (!paths.isEmpty()) {
                MediaScannerConnection.scanFile(appContext, paths.toArray(new String[0]), null, null);
            }
        } catch (Exception ignored) {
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
