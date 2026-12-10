package com.codelinecore.forgesentinel;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Random;
import java.util.HexFormat;
import java.security.MessageDigest;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

public final class SegmentedDownloaderHostTest {
    private static final byte[] DATA = new byte[320_117];
    private static final String ETAG = "\"fixture\"";

    private static final class Progress implements SegmentedDownloader.Listener {
        long received;
        long total;
        float[] segments;
        @Override public void onProgress(float[] values, int[] states, long bytes, long size, double rate) {
            received = bytes;
            total = size;
            segments = values;
        }
        @Override public void onFinished(String message, boolean success) {}
    }

    public static void main(String[] args) throws Exception {
        new Random(127).nextBytes(DATA);
        ServerSocket server = new ServerSocket();
        server.bind(new InetSocketAddress("127.0.0.1", 0));
        AtomicBoolean disconnected = new AtomicBoolean();
        AtomicBoolean resumedPartialRange = new AtomicBoolean();
        var fixtureThreads = Executors.newCachedThreadPool();
        fixtureThreads.execute(() -> {
            while (!server.isClosed()) {
                try {
                    Socket client = server.accept();
                    fixtureThreads.execute(() -> serve(client, disconnected, resumedPartialRange));
                } catch (IOException e) {
                    if (!server.isClosed()) throw new IllegalStateException(e);
                }
            }
        });
        File stage = File.createTempFile("fs-host-test-", ".part");
        try {
            String base = "http://127.0.0.1:" + server.getLocalPort();
            Class<?> sourceType = Class.forName(SegmentedDownloader.class.getName() + "$Source");
            Class<?> probeType = Class.forName(SegmentedDownloader.class.getName() + "$Probe");
            Class<?> limiterType = Class.forName(SegmentedDownloader.class.getName() + "$BandwidthLimiter");
            var sourceCtor = sourceType.getDeclaredConstructor(
                    URI.class, String.class, String.class, String.class, int.class, int.class, limiterType);
            sourceCtor.setAccessible(true);
            Method probe = method("probe", sourceType);
            Method parallel = method("parallel", sourceType, probeType, File.class, SegmentedDownloader.TransferControl.class, SegmentedDownloader.Listener.class);
            Method single = method("single", sourceType, File.class, SegmentedDownloader.TransferControl.class, SegmentedDownloader.Listener.class);
            SegmentedDownloader.TransferControl cancelled = new SegmentedDownloader.TransferControl();
            Progress progress = new Progress();
            for (String route : new String[]{"/ok", "/bad-range", "/ignore-range", "/short"}) {
                Object source = sourceCtor.newInstance(URI.create(base + route), null, null, null, 8, 3, null);
                Object metadata = probe.invoke(null, source);
                check(metadata != null, "range metadata for " + route);
                if (route.equals("/ok")) {
                    parallel.invoke(null, source, metadata, stage, cancelled, progress);
                    check(Arrays.equals(DATA, Files.readAllBytes(stage.toPath())), "32 ranges reconstruct exact bytes");
                    check(progress.received == DATA.length, "correct final staged byte count");
                } else {
                    expectFailure(parallel, route.equals("/ignore-range") ? "RangeUnavailable" : "IOException",
                            source, metadata, stage, cancelled, progress);
                    if (route.equals("/ignore-range")) {
                        single.invoke(null, source, stage, cancelled, progress);
                        check(Arrays.equals(DATA, Files.readAllBytes(stage.toPath())), "single GET replaces incomplete stage");
                    }
                }
            }
            Object resumeSource = sourceCtor.newInstance(URI.create(base + "/resume"), null, null, null, 8, 3, null);
            Object resumeProbe = probe.invoke(null, resumeSource);
            var control = new SegmentedDownloader.TransferControl();
            AtomicLong lastBytes = new AtomicLong();
            CountDownLatch didPause = new CountDownLatch(1);
            AtomicBoolean once = new AtomicBoolean();
            var listener = new SegmentedDownloader.Listener() {
                @Override public void onProgress(float[] values, int[] states, long bytes, long size, double rate) {
                    lastBytes.set(bytes);
                    if (bytes > 0 && bytes < size && once.compareAndSet(false, true)) {
                        control.setPaused(true);
                        didPause.countDown();
                    }
                }
                @Override public void onFinished(String message, boolean success) {}
            };
            var downloader = Executors.newSingleThreadExecutor();
            try {
                var download = downloader.submit(() -> parallel.invoke(null, resumeSource, resumeProbe, stage, control, listener));
                check(didPause.await(6, TimeUnit.SECONDS), "progress before pause");
                Thread.sleep(360);
                long stopped = lastBytes.get();
                Thread.sleep(450);
                check(stopped > 0 && stopped < DATA.length && lastBytes.get() == stopped && !download.isDone(),
                        "byte progress stops while paused");
                control.setPaused(false);
                download.get(45, TimeUnit.SECONDS);
                check(resumedPartialRange.get(), "interrupted range restarts at last written byte");
                check(lastBytes.get() == DATA.length, "complete progress after resume");
                check(digest(DATA).equals(digest(Files.readAllBytes(stage.toPath()))), "fixture SHA-256 after resume");
            } finally {
                control.cancel();
                downloader.shutdownNow();
            }
            Object unknown = sourceCtor.newInstance(URI.create(base + "/unknown"), null, null, null, 8, 3, null);
            single.invoke(null, unknown, stage, cancelled, progress);
            check(progress.total == -1 && progress.received == DATA.length, "unknown size reports bytes without percentage");
            for (float fill : progress.segments) check(fill == 0, "unknown-size fill remains empty");
            Object html = sourceCtor.newInstance(URI.create(base + "/html"), null, null, null, 8, 3, null);
            expectFailure(single, "IOException", html, stage, cancelled, progress);
            cancelled.cancel();
            expectFailure(single, "IOException", unknown, stage, cancelled, progress);
            check("YouTube".equals(DownloadSource.providerPage(URI.create("https://m.youtube.com/watch?v=test"))), "YouTube watch page");
            check("Instagram".equals(DownloadSource.providerPage(URI.create("https://www.instagram.com/reel/test"))), "Instagram reel page");
            check("X".equals(DownloadSource.providerPage(URI.create("https://x.com/example/status/1"))), "X post page");
            check(DownloadSource.providerPage(URI.create("https://video.twimg.com/sample.mp4")) == null, "direct media CDN accepted");
            check(!DownloadSource.sameOrigin(URI.create("https://example.com"), URI.create("https://example.com:8443")), "non-default port changes origin");
            System.out.println("PASS segmented transfers, single-stream fallback, response rejection, media routing and progress.");
        } finally {
            server.close();
            fixtureThreads.shutdownNow();
            Files.deleteIfExists(stage.toPath());
        }
    }

    private static void serve(Socket client, AtomicBoolean disconnected, AtomicBoolean resumedPartialRange) {
        try (client) {
            client.setSoTimeout(3000);
            BufferedReader input = new BufferedReader(new InputStreamReader(client.getInputStream(),
                    StandardCharsets.US_ASCII));
            String request = input.readLine();
            if (request == null) return;
            String[] fields = request.split(" ");
            if (fields.length != 3) return;
            String type = fields[1];
            String range = null;
            String header;
            while ((header = input.readLine()) != null && !header.isEmpty()) {
                if (header.regionMatches(true, 0, "Range: bytes=", 0, 13)) range = header.substring(13);
            }
            boolean head = fields[0].equals("HEAD");
            boolean partial = !head && range != null && !type.equals("/ignore-range");
            int start = 0, end = DATA.length - 1;
            if (partial) {
                String[] boundaries = range.split("-");
                start = Integer.parseInt(boundaries[0]);
                end = Integer.parseInt(boundaries[1]);
                if (type.equals("/bad-range")) end--;
            }
            int size = end - start + 1;
            String response = "HTTP/1.1 " + (partial ? "206 Partial Content" : "200 OK")
                    + "\r\nConnection: close\r\nAccept-Ranges: bytes\r\nETag: " + ETAG
                    + "\r\nContent-Type: " + (type.equals("/html") ? "text/html" : "application/octet-stream")
                    + "\r\n";
            if (partial) response += "Content-Range: bytes " + start + "-" + end + "/" + DATA.length + "\r\n";
            if (!type.equals("/unknown")) response += "Content-Length: " + size + "\r\n";
            OutputStream out = client.getOutputStream();
            out.write((response + "\r\n").getBytes(StandardCharsets.US_ASCII));
            if (head) return;
            boolean resumeTest = type.equals("/resume");
            if (resumeTest && start == 4096) resumedPartialRange.set(true);
            if (resumeTest && start == 0 && disconnected.compareAndSet(false, true)) {
                out.write(DATA, start, 4096);
            } else if (resumeTest) {
                for (int sent = 0; sent < size;) {
                    int count = Math.min(512, size - sent);
                    out.write(DATA, start + sent, count);
                    sent += count;
                    Thread.sleep(25);
                }
            } else {
                out.write(DATA, start, type.equals("/short") ? size - 1 : size);
            }
        } catch (IOException ignored) {
            // The client may cancel or reject an intentionally invalid response.
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }

    private static String digest(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static Method method(String name, Class<?>... arguments) throws Exception {
        Method method = SegmentedDownloader.class.getDeclaredMethod(name, arguments);
        method.setAccessible(true);
        return method;
    }

    private static void expectFailure(Method method, String expected, Object... arguments) throws Exception {
        try {
            method.invoke(null, arguments);
            throw new AssertionError("Expected " + expected);
        } catch (InvocationTargetException failure) {
            check(failure.getCause() instanceof IOException, "expected an I/O failure");
            if (!expected.equals("IOException"))
                check(failure.getCause().getClass().getSimpleName().equals(expected), "expected " + expected);
        }
    }

    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
    }
}
