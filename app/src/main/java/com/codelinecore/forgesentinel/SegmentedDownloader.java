package com.codelinecore.forgesentinel;

import android.content.Context;
import android.net.Uri;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 32-segment parallel HTTP Range download accelerator, adapted from Forge Sentinel Browser.
 */
final class SegmentedDownloader {
    static final int SEGMENTS = 32;
    private static final int POOL_SIZE = 16;

    interface Listener {
        void onProgress(float[] segProgress, int[] segStates, long downloadedBytes, long totalBytes, double speedBytesPerSec);
        void onFinished(String summary, boolean success);
    }

    private SegmentedDownloader() {}

    static void download(Context ctx, String urlStr, Uri outputUri, AtomicBoolean cancelFlag, Listener listener) {
        download(ctx, urlStr, outputUri, null, null, cancelFlag, listener);
    }

    static void download(Context ctx, String urlStr, Uri outputUri, String cookie, String referer,
                         AtomicBoolean cancelFlag, Listener listener) {
        File tempFile = new File(ctx.getCacheDir(), "fs_32seg_" + System.currentTimeMillis() + ".tmp");
        float[] segProgress = new float[SEGMENTS];
        int[] segStates = new int[SEGMENTS];
        AtomicLong totalDownloaded = new AtomicLong(0L);
        long startTimeMs = System.currentTimeMillis();

        try {
            URL url = new URL(urlStr);
            HttpURLConnection probe = (HttpURLConnection) url.openConnection();
            probe.setRequestMethod("HEAD");
            probe.setInstanceFollowRedirects(true);
            probe.setConnectTimeout(12000);
            probe.setReadTimeout(12000);
            applyHeaders(probe, cookie, referer);
            int code = probe.getResponseCode();
            long totalBytes = probe.getContentLengthLong();
            String acceptRanges = probe.getHeaderField("Accept-Ranges");
            probe.disconnect();

            if (code >= 400 || totalBytes <= 0) {
                // Fallback single-stream download with 32-segment visual mapping
                singleStreamFallback(ctx, urlStr, outputUri, cookie, referer, cancelFlag, listener, segProgress, segStates, startTimeMs);
                return;
            }

            boolean supportsRange = "bytes".equalsIgnoreCase(acceptRanges) && totalBytes >= SEGMENTS * 1024L;
            if (!supportsRange) {
                singleStreamFallback(ctx, urlStr, outputUri, cookie, referer, cancelFlag, listener, segProgress, segStates, startTimeMs);
                return;
            }

            try (RandomAccessFile raf = new RandomAccessFile(tempFile, "rw")) {
                raf.setLength(totalBytes);
            }

            long chunkSize = totalBytes / SEGMENTS;
            ExecutorService pool = Executors.newFixedThreadPool(POOL_SIZE);
            try {
                List<Future<?>> futures = new ArrayList<>();

                for (int i = 0; i < SEGMENTS; i++) {
                    final int idx = i;
                    final long start = i * chunkSize;
                    final long end = (i == SEGMENTS - 1) ? (totalBytes - 1) : ((i + 1) * chunkSize - 1);
                    final long segLen = (end - start) + 1;

                    futures.add(pool.submit(() -> {
                        if (cancelFlag.get()) return;
                        segStates[idx] = SegmentProgressView.STATE_ACTIVE;
                        try {
                            HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
                            conn.setInstanceFollowRedirects(true);
                            conn.setConnectTimeout(15000);
                            conn.setReadTimeout(30000);
                            applyHeaders(conn, cookie, referer);
                            conn.setRequestProperty("Range", "bytes=" + start + "-" + end);

                            int c = conn.getResponseCode();
                            if (c != 206 && c != 200) {
                                conn.disconnect();
                                segStates[idx] = SegmentProgressView.STATE_ERROR;
                                return;
                            }

                            long segRead = 0L;
                            byte[] buf = new byte[16384];
                            try (InputStream in = conn.getInputStream();
                                 RandomAccessFile raf = new RandomAccessFile(tempFile, "rw")) {
                                raf.seek(start);
                                int r;
                                while (!cancelFlag.get() && (r = in.read(buf)) != -1) {
                                    int toWrite = (int) Math.min(r, segLen - segRead);
                                    if (toWrite <= 0) break;
                                    raf.write(buf, 0, toWrite);
                                    segRead += toWrite;
                                    segProgress[idx] = (float) segRead / segLen;
                                    totalDownloaded.addAndGet(toWrite);
                                }
                            } finally {
                                conn.disconnect();
                            }
                            if (!cancelFlag.get() && segRead >= segLen) {
                                segProgress[idx] = 1f;
                                segStates[idx] = SegmentProgressView.STATE_DONE;
                            }
                        } catch (Exception e) {
                            segStates[idx] = SegmentProgressView.STATE_ERROR;
                        }
                    }));
                }

                // Progress ticker while 32 segments run
                while (true) {
                    boolean allDone = true;
                    for (Future<?> f : futures) {
                        if (!f.isDone()) {
                            allDone = false;
                            break;
                        }
                    }
                    long dl = totalDownloaded.get();
                    double elapsedSec = Math.max(0.1, (System.currentTimeMillis() - startTimeMs) / 1000.0);
                    listener.onProgress(segProgress.clone(), segStates.clone(), dl, totalBytes, dl / elapsedSec);
                    if (allDone || cancelFlag.get()) break;
                    Thread.sleep(120);
                }
            } finally {
                pool.shutdownNow();
            }

            if (cancelFlag.get()) {
                listener.onFinished("Download cancelled.", false);
                return;
            }

            // Copy assembled temp file to user's chosen output Uri
            try (FileInputStream in = new FileInputStream(tempFile);
                 OutputStream out = ctx.getContentResolver().openOutputStream(outputUri)) {
                if (out == null) throw new IllegalStateException("Cannot open destination file.");
                byte[] buf = new byte[32768];
                int r;
                while ((r = in.read(buf)) != -1) {
                    out.write(buf, 0, r);
                }
                out.flush();
            }

            double sec = Math.max(0.1, (System.currentTimeMillis() - startTimeMs) / 1000.0);
            String summary = String.format(Locale.US, "Completed %s in %.1fs (%s/s, 32 segments)",
                    MobileTools.formatSize(totalBytes), sec, MobileTools.formatSize((long) (totalBytes / sec)));
            listener.onFinished(summary, true);
        } catch (Exception e) {
            listener.onFinished("Download failed: " + (e.getMessage() != null ? e.getMessage() : "Error"), false);
        } finally {
            if (tempFile.exists()) {
                tempFile.delete();
            }
        }
    }

    private static void applyHeaders(HttpURLConnection conn, String cookie, String referer) {
        conn.setRequestProperty("User-Agent", "Forge-Sentinel-Mobile/0.32");
        if (cookie != null && !cookie.isEmpty()) {
            conn.setRequestProperty("Cookie", cookie);
        }
        if (referer != null && !referer.isEmpty()) {
            conn.setRequestProperty("Referer", referer);
        }
    }

    private static void singleStreamFallback(
            Context ctx,
            String urlStr,
            Uri outputUri,
            String cookie,
            String referer,
            AtomicBoolean cancelFlag,
            Listener listener,
            float[] segProgress,
            int[] segStates,
            long startTimeMs
    ) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setInstanceFollowRedirects(true);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        applyHeaders(conn, cookie, referer);
        int code = conn.getResponseCode();
        if (code < 200 || code >= 300) {
            conn.disconnect();
            throw new IllegalStateException("HTTP " + code);
        }
        long total = conn.getContentLengthLong();
        long dl = 0L;
        byte[] buf = new byte[16384];
        try (InputStream in = conn.getInputStream();
             OutputStream out = ctx.getContentResolver().openOutputStream(outputUri)) {
            if (out == null) throw new IllegalStateException("Cannot open destination file.");
            int r;
            long lastEmit = 0;
            while (!cancelFlag.get() && (r = in.read(buf)) != -1) {
                out.write(buf, 0, r);
                dl += r;
                long now = System.currentTimeMillis();
                if (now - lastEmit >= 120) {
                    lastEmit = now;
                    float frac = total > 0 ? Math.min(1f, (float) dl / total) : 0.5f;
                    float scaled = frac * SEGMENTS;
                    for (int i = 0; i < SEGMENTS; i++) {
                        if (scaled >= i + 1) {
                            segProgress[i] = 1f;
                            segStates[i] = SegmentProgressView.STATE_DONE;
                        } else if (scaled > i) {
                            segProgress[i] = scaled - i;
                            segStates[i] = SegmentProgressView.STATE_ACTIVE;
                        } else {
                            segProgress[i] = 0f;
                            segStates[i] = SegmentProgressView.STATE_IDLE;
                        }
                    }
                    double sec = Math.max(0.1, (now - startTimeMs) / 1000.0);
                    listener.onProgress(segProgress.clone(), segStates.clone(), dl, total, dl / sec);
                }
            }
            out.flush();
        } finally {
            conn.disconnect();
        }
        if (cancelFlag.get()) {
            listener.onFinished("Download cancelled.", false);
            return;
        }
        for (int i = 0; i < SEGMENTS; i++) {
            segProgress[i] = 1f;
            segStates[i] = SegmentProgressView.STATE_DONE;
        }
        listener.onProgress(segProgress, segStates, dl, dl, 0);
        listener.onFinished("Completed " + MobileTools.formatSize(dl) + " (single-stream fallback)", true);
    }
}
