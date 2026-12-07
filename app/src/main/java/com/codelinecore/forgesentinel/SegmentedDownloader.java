package com.codelinecore.forgesentinel;

import android.content.Context;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicLongArray;

final class SegmentedDownloader {
    static final int SEGMENTS = 32;
    private static final int POOL_SIZE = 8;
    private static final long MIN_SEGMENTED_BYTES = 256 * 1024;
    private static final int IDLE = SegmentProgressView.STATE_IDLE;
    private static final int ACTIVE = SegmentProgressView.STATE_ACTIVE;
    private static final int DONE = SegmentProgressView.STATE_DONE;
    private static final int ERROR = SegmentProgressView.STATE_ERROR;

    interface Listener {
        void onProgress(float[] progress, int[] states, long downloaded, long total, double bytesPerSecond);
        void onFinished(String summary, boolean success);
    }

    static final class TransferControl {
        private volatile boolean cancelled;
        private volatile boolean paused;

        boolean isCancelled() { return cancelled; }
        boolean isPaused() { return paused; }

        synchronized void setPaused(boolean value) {
            if (!cancelled) paused = value;
            notifyAll();
        }

        synchronized void cancel() {
            cancelled = true;
            notifyAll();
        }

        synchronized void awaitRunning() throws IOException {
            while (paused && !cancelled) {
                try {
                    wait();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Download interrupted.", e);
                }
            }
            checkCancelled(this);
        }
    }

    private static final class BandwidthLimiter {
        private final long bytesPerSecond;
        private long windowStartNs = System.nanoTime();
        private long bytesInWindow = 0L;

        BandwidthLimiter(long bytesPerSecond) {
            this.bytesPerSecond = bytesPerSecond;
        }

        synchronized void consume(int bytes) {
            if (bytesPerSecond <= 0 || bytes <= 0) return;
            long now = System.nanoTime();
            long elapsedNs = now - windowStartNs;
            if (elapsedNs >= 1_000_000_000L) {
                windowStartNs = now;
                bytesInWindow = 0L;
            }
            bytesInWindow += bytes;
            if (bytesInWindow > bytesPerSecond) {
                long remainingNs = 1_000_000_000L - (System.nanoTime() - windowStartNs);
                if (remainingNs > 0) {
                    try {
                        Thread.sleep(remainingNs / 1_000_000L, (int) (remainingNs % 1_000_000L));
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
                windowStartNs = System.nanoTime();
                bytesInWindow = 0L;
            }
        }
    }

    private static final class RetryRange extends IOException {
        RetryRange(IOException cause) { super("Segment connection was interrupted.", cause); }
    }

    private record Probe(long length, String etag, String resource) {}
    private record Source(URI url, String cookie, String referer, String userAgent,
                          int maxThreads, int maxRetries, BandwidthLimiter limiter) {}
    private static final class RangeUnavailable extends IOException {
        RangeUnavailable() { super("Server declined a validated byte range."); }
    }

    private SegmentedDownloader() {}

    static void download(Context context, String url, Uri output, String cookie, String referer,
                         TransferControl control, Listener listener) {
        DownloadProEngine pro = new DownloadProEngine(context);
        long limitBytes = pro.getSpeedLimitKbps() > 0 ? pro.getSpeedLimitKbps() * 1024L : 0L;
        Source source = new Source(
                DownloadSource.webUrl(url),
                cookie,
                referer,
                pro.getUserAgent(),
                pro.getThreadCount(),
                pro.getAutoRetryCount(),
                limitBytes > 0 ? new BandwidthLimiter(limitBytes) : null);
        downloadWithSource(context, source, output, control, listener);
    }

    private static void downloadWithSource(Context context, Source source, Uri output,
                                           TransferControl control, Listener listener) {
        File stage = null;
        boolean saved = false;
        boolean segmented = false;
        String summary;
        try {
            stage = File.createTempFile("fs-download-", ".part", context.getCacheDir());
            checkCancelled(control);
            Probe probe = probe(source);
            if (probe != null) {
                try {
                    parallel(source, probe, stage, control, listener);
                    segmented = true;
                } catch (RangeUnavailable unavailable) {
                    checkCancelled(control);
                }
            }
            if (!segmented) single(source, stage, control, listener);
            control.awaitRunning();
            try (InputStream in = new FileInputStream(stage);
                 OutputStream out = context.getContentResolver().openOutputStream(output, "wt")) {
                if (out == null) throw new IOException("Could not open the chosen destination.");
                byte[] buffer = new byte[32768];
                int count;
                while ((count = in.read(buffer)) >= 0) {
                    checkCancelled(control);
                    out.write(buffer, 0, count);
                }
                out.flush();
            }
            checkCancelled(control);
            saved = true;
            long length = stage.length();
            finishedProgress(listener, length);
            summary = "Completed " + MobileTools.formatSize(length)
                    + (segmented ? " · 32 segments" : " · single connection");
        } catch (Exception error) {
            summary = control.isCancelled() ? "Download cancelled." : "Download failed: " + error.getMessage();
        } finally {
            if (stage != null) stage.delete();
        }
        if (!saved) {
            try {
                if (!DocumentsContract.deleteDocument(context.getContentResolver(), output))
                    summary += " Check the selected destination for a partial file.";
            } catch (Exception ignored) {
                summary += " Check the selected destination for a partial file.";
            }
        }
        listener.onFinished(summary, saved);
    }

    private static Probe probe(Source source) {
        HttpURLConnection connection = null;
        try {
            connection = connect(source, "HEAD", null, null);
            if (connection.getResponseCode() != 200 || !identity(connection)) return null;
            long length = connection.getContentLengthLong();
            String tag = connection.getHeaderField("ETag");
            return length >= MIN_SEGMENTED_BYTES && DownloadSource.strongEtag(tag)
                    && "bytes".equalsIgnoreCase(connection.getHeaderField("Accept-Ranges"))
                    ? new Probe(length, tag, connection.getURL().toExternalForm()) : null;
        } catch (IOException ignored) {
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static void parallel(Source source, Probe probe, File stage, TransferControl control,
                                 Listener listener) throws Exception {
        try (RandomAccessFile file = new RandomAccessFile(stage, "rw")) {
            file.setLength(probe.length);
        }
        AtomicLongArray received = new AtomicLongArray(SEGMENTS);
        AtomicIntegerArray states = new AtomicIntegerArray(SEGMENTS);
        ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, Math.min(32, source.maxThreads)));
        ExecutorCompletionService<Void> completed = new ExecutorCompletionService<>(pool);
        List<Future<Void>> jobs = new ArrayList<>();
        long started = System.nanoTime();
        try {
            for (int i = 0; i < SEGMENTS; i++) {
                int index = i;
                long chunk = probe.length / SEGMENTS;
                long start = index * chunk;
                long end = index == SEGMENTS - 1 ? probe.length - 1 : start + chunk - 1;
                jobs.add(completed.submit(() -> {
                    states.set(index, ACTIVE);
                    try {
                        segment(source, probe, stage, start, end, index, received, control);
                        states.set(index, DONE);
                    } catch (IOException error) {
                        states.set(index, ERROR);
                        throw error;
                    }
                    return null;
                }));
            }
            int remaining = SEGMENTS;
            while (remaining > 0) {
                checkCancelled(control);
                Future<Void> next = completed.poll(120, TimeUnit.MILLISECONDS);
                if (next != null) {
                    next.get();
                    remaining--;
                }
                emitRanges(probe.length, received, states, listener, started);
            }
        } catch (ExecutionException error) {
            emitRanges(probe.length, received, states, listener, started);
            if (error.getCause() instanceof RangeUnavailable unavailable) throw unavailable;
            if (error.getCause() instanceof IOException failure) throw failure;
            throw new IOException("A download worker failed.", error.getCause());
        } finally {
            for (Future<Void> job : jobs) job.cancel(true);
            pool.shutdownNow();
            // The staged file must not be reused or removed while any worker can still write.
            boolean interrupted = Thread.interrupted();
            while (!pool.isTerminated()) {
                try {
                    pool.awaitTermination(1, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    private static void segment(Source source, Probe probe, File stage, long start, long end,
                                int index, AtomicLongArray received, TransferControl control) throws IOException {
        for (int attempt = 0; ; attempt++) {
            control.awaitRunning();
            try {
                readSegment(source, probe, stage, start, end, index, received, control);
                return;
            } catch (RetryRange interrupted) {
                if (attempt >= source.maxRetries) throw interrupted;
            }
        }
    }

    private static void readSegment(Source source, Probe probe, File stage, long start, long end,
                                    int index, AtomicLongArray received, TransferControl control) throws IOException {
        long offset = start + received.get(index);
        HttpURLConnection connection;
        try {
            connection = connect(source, "GET", "bytes=" + offset + "-" + end, probe.etag);
        } catch (IOException disconnected) {
            throw new RetryRange(disconnected);
        }
        try {
            int status = connection.getResponseCode();
            if (status == 200 || status == 416) throw new RangeUnavailable();
            if (status != 206 || !identity(connection)
                    || !probe.resource.equals(connection.getURL().toExternalForm())
                    || !DownloadSource.exactRange(connection.getHeaderField("Content-Range"), offset, end, probe.length)
                    || !probe.etag.equals(connection.getHeaderField("ETag"))
                    || !DownloadSource.playableFile(connection.getContentType())) {
                throw new IOException("Invalid or inconsistent segment response (HTTP " + status + ").");
            }
            long expected = end - start + 1;
            byte[] buffer = new byte[16384];
            try (InputStream in = connection.getInputStream();
                 RandomAccessFile out = new RandomAccessFile(stage, "rw")) {
                out.seek(offset);
                long count = offset - start;
                while (count < expected) {
                    control.awaitRunning();
                    int n;
                    try {
                        n = in.read(buffer, 0, (int) Math.min(buffer.length, expected - count));
                        if (n < 0) throw new java.io.EOFException("A segment ended before all bytes arrived.");
                        if (source.limiter != null) source.limiter.consume(n);
                    } catch (IOException disconnected) {
                        throw new RetryRange(disconnected);
                    }
                    control.awaitRunning();
                    out.write(buffer, 0, n);
                    count += n;
                    received.set(index, count);
                }
                if (in.read() != -1) throw new IOException("A segment exceeded its declared range.");
            }
        } finally {
            connection.disconnect();
        }
    }

    private static void single(Source source, File stage, TransferControl control, Listener listener)
            throws IOException {
        emitSingle(listener, 0, -1, System.nanoTime());
        HttpURLConnection connection = connect(source, "GET", null, null);
        try {
            int status = connection.getResponseCode();
            if (status != 200) throw new IOException("Server returned HTTP " + status + ".");
            if (!DownloadSource.playableFile(connection.getContentType()))
                throw new IOException("This link returned a web page or streaming playlist. Choose a direct file download.");
            if (!identity(connection)) throw new IOException("Server returned an unexpected content encoding.");
            long expected = connection.getContentLengthLong();
            long started = System.nanoTime();
            long lastUpdate = 0;
            long count = 0;
            byte[] buffer = new byte[32768];
            try (InputStream in = connection.getInputStream(); OutputStream out = new FileOutputStream(stage)) {
                while (true) {
                    control.awaitRunning();
                    int n = in.read(buffer);
                    if (n < 0) break;
                    if (source.limiter != null) source.limiter.consume(n);
                    control.awaitRunning();
                    count += n;
                    if (expected >= 0 && count > expected) throw new IOException("File exceeded its declared length.");
                    out.write(buffer, 0, n);
                    long now = System.nanoTime();
                    if (now - lastUpdate >= 120_000_000L) {
                        emitSingle(listener, count, expected, started);
                        lastUpdate = now;
                    }
                }
            }
            if (expected >= 0 && count != expected) throw new IOException("File ended before all bytes arrived.");
            emitSingle(listener, count, expected, started);
        } finally {
            connection.disconnect();
        }
    }

    private static HttpURLConnection connect(Source source, String method, String range, String etag)
            throws IOException {
        URI url = source.url;
        boolean sendSiteHeaders = "https".equalsIgnoreCase(url.getScheme());
        for (int hop = 0; hop < 6; hop++) {
            HttpURLConnection connection = (HttpURLConnection) url.toURL().openConnection();
            boolean keep = false;
            try {
                connection.setInstanceFollowRedirects(false);
                connection.setRequestMethod(method);
                connection.setConnectTimeout(12000);
                connection.setReadTimeout(15000);
                connection.setRequestProperty("Accept-Encoding", "identity");
                if (source.userAgent != null && !source.userAgent.isEmpty())
                    connection.setRequestProperty("User-Agent", source.userAgent);
                if (range != null) connection.setRequestProperty("Range", range);
                if (etag != null) connection.setRequestProperty("If-Range", etag);
                if (sendSiteHeaders) {
                    if (source.cookie != null && !source.cookie.isEmpty())
                        connection.setRequestProperty("Cookie", source.cookie);
                    if (source.referer != null && !source.referer.isEmpty())
                        connection.setRequestProperty("Referer", source.referer);
                }
                int status = connection.getResponseCode();
                if (status != 301 && status != 302 && status != 303 && status != 307 && status != 308) {
                    keep = true;
                    return connection;
                }
                String location = connection.getHeaderField("Location");
                if (location == null) throw new IOException("Redirect lacks a destination.");
                URI next = DownloadSource.webUrl(url.resolve(location).toString());
                if ("https".equalsIgnoreCase(url.getScheme()) && !"https".equalsIgnoreCase(next.getScheme()))
                    throw new IOException("The server redirected to an insecure connection.");
                sendSiteHeaders &= DownloadSource.sameOrigin(url, next);
                url = next;
            } finally {
                if (!keep) connection.disconnect();
            }
        }
        throw new IOException("Too many download redirects.");
    }

    private static boolean identity(HttpURLConnection connection) {
        String encoding = connection.getContentEncoding();
        return encoding == null || "identity".equalsIgnoreCase(encoding);
    }

    private static void checkCancelled(TransferControl control) throws IOException {
        if (control.isCancelled() || Thread.currentThread().isInterrupted()) throw new IOException("Download interrupted.");
    }

    private static void emitRanges(long total, AtomicLongArray received, AtomicIntegerArray states,
                                   Listener listener, long started) {
        float[] progress = new float[SEGMENTS];
        int[] display = new int[SEGMENTS];
        long count = 0;
        long chunk = total / SEGMENTS;
        for (int i = 0; i < SEGMENTS; i++) {
            int state = states.get(i);
            long bytes = received.get(i);
            progress[i] = (float) bytes / (i == SEGMENTS - 1 ? total - i * chunk : chunk);
            display[i] = state;
            count += bytes;
        }
        listener.onProgress(progress, display, count, total, rate(count, started));
    }

    private static void emitSingle(Listener listener, long count, long total, long started) {
        float[] progress = new float[SEGMENTS];
        int[] states = new int[SEGMENTS];
        if (total > 0) {
            double scaled = Math.min((double) SEGMENTS, (double) count * SEGMENTS / total);
            for (int i = 0; i < SEGMENTS; i++) {
                progress[i] = (float) Math.max(0, Math.min(1, scaled - i));
                states[i] = progress[i] == 1f ? DONE : i == (int) scaled ? ACTIVE : IDLE;
            }
        } else {
            states[0] = ACTIVE;
        }
        listener.onProgress(progress, states, count, total, rate(count, started));
    }

    private static void finishedProgress(Listener listener, long length) {
        float[] progress = new float[SEGMENTS];
        int[] states = new int[SEGMENTS];
        java.util.Arrays.fill(progress, 1f);
        java.util.Arrays.fill(states, DONE);
        listener.onProgress(progress, states, length, length, 0);
    }

    private static double rate(long count, long started) {
        return count / Math.max(0.1, (System.nanoTime() - started) / 1_000_000_000.0);
    }
}
