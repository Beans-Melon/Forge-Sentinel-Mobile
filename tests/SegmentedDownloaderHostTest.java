package com.codelinecore.forgesentinel;

import com.sun.net.httpserver.HttpServer;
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
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicBoolean disconnected = new AtomicBoolean();
        AtomicBoolean resumedPartialRange = new AtomicBoolean();
        var fixtureThreads = Executors.newCachedThreadPool();
        server.setExecutor(fixtureThreads);
        server.createContext("/", exchange -> {
            try {
                String type = exchange.getRequestURI().getPath();
                String range = exchange.getRequestHeaders().getFirst("Range");
                exchange.getResponseHeaders().set("ETag", ETAG);
                exchange.getResponseHeaders().set("Accept-Ranges", "bytes");
                exchange.getResponseHeaders().set("Content-Type",
                        type.equals("/html") ? "text/html" : "application/octet-stream");
                if (exchange.getRequestMethod().equals("HEAD")) {
                    exchange.getResponseHeaders().set("Content-Length", Integer.toString(DATA.length));
                    exchange.sendResponseHeaders(200, -1);
                } else if (range == null || type.equals("/ignore-range")) {
                    exchange.sendResponseHeaders(200, type.equals("/unknown") ? 0 : DATA.length);
                    exchange.getResponseBody().write(DATA);
                } else {
                    String[] boundaries = range.substring(6).split("-");
                    int start = Integer.parseInt(boundaries[0]);
                    int end = Integer.parseInt(boundaries[1]);
                    if (type.equals("/bad-range")) end--;
                    int size = end - start + 1;
                    exchange.getResponseHeaders().set("Content-Range", "bytes " + start + "-" + end + "/" + DATA.length);
                    boolean resumeTest = type.equals("/resume");
                    boolean drop = resumeTest && start == 0 && disconnected.compareAndSet(false, true);
                    if (resumeTest && start == 4096) resumedPartialRange.set(true);
                    if (drop || type.equals("/short")) exchange.getResponseHeaders().set("Connection", "close");
                    exchange.sendResponseHeaders(206, size);
                    if (drop) {
                        exchange.getResponseBody().write(DATA, start, 4096);
                        exchange.getResponseBody().flush();
                    } else if (resumeTest) {
                        for (int sent = 0; sent < size;) {
                            int count = Math.min(512, size - sent);
                            exchange.getResponseBody().write(DATA, start + sent, count);
                            exchange.getResponseBody().flush();
                            sent += count;
                            try { Thread.sleep(25); } catch (InterruptedException stop) {
                                Thread.currentThread().interrupt();
                                return;
                            }
                        }
                    } else {
                        exchange.getResponseBody().write(DATA, start, type.equals("/short") ? size - 1 : size);
                    }
                }
            } finally {
                exchange.close();
            }
        });
        server.start();
        File stage = File.createTempFile("fs-host-test-", ".part");
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            Class<?> sourceType = Class.forName(SegmentedDownloader.class.getName() + "$Source");
            Class<?> probeType = Class.forName(SegmentedDownloader.class.getName() + "$Probe");
            var sourceCtor = sourceType.getDeclaredConstructor(URI.class, String.class, String.class);
            sourceCtor.setAccessible(true);
            Method probe = method("probe", sourceType);
            Method parallel = method("parallel", sourceType, probeType, File.class, SegmentedDownloader.TransferControl.class, SegmentedDownloader.Listener.class);
            Method single = method("single", sourceType, File.class, SegmentedDownloader.TransferControl.class, SegmentedDownloader.Listener.class);
            SegmentedDownloader.TransferControl cancelled = new SegmentedDownloader.TransferControl();
            Progress progress = new Progress();
            for (String route : new String[]{"/ok", "/bad-range", "/ignore-range", "/short"}) {
                Object source = sourceCtor.newInstance(URI.create(base + route), null, null);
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
            Object resumeSource = sourceCtor.newInstance(URI.create(base + "/resume"), null, null);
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
            Object unknown = sourceCtor.newInstance(URI.create(base + "/unknown"), null, null);
            single.invoke(null, unknown, stage, cancelled, progress);
            check(progress.total == -1 && progress.received == DATA.length, "unknown size reports bytes without percentage");
            for (float fill : progress.segments) check(fill == 0, "unknown-size fill remains empty");
            Object html = sourceCtor.newInstance(URI.create(base + "/html"), null, null);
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
            server.stop(0);
            fixtureThreads.shutdownNow();
            Files.deleteIfExists(stage.toPath());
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
