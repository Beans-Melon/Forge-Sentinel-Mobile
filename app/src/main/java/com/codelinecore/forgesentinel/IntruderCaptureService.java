package com.codelinecore.forgesentinel;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.location.Location;
import android.location.LocationManager;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.util.Size;
import android.view.Surface;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Foreground service triggered after repeated failed unlock attempts (or manual test).
 * Sequentially captures front photo, rear photo, 5-second video clip, GPS location,
 * saves local evidence, and dispatches an optional HTTPS webhook alert.
 */
public class IntruderCaptureService extends Service {
    static final String EXTRA_ATTEMPTS = "attempts";
    static final String EXTRA_SIMULATED = "simulated";

    private static final String CHANNEL_ID = "fs_intruder_guard";
    private static final int NOTIF_ID = 2002;

    private HandlerThread camThread;
    private Handler camHandler;

    @Override
    public void onCreate() {
        super.onCreate();
        ensureChannel();
        camThread = new HandlerThread("fs-intruder-cam");
        camThread.start();
        camHandler = new Handler(camThread.getLooper());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        int attempts = intent != null ? intent.getIntExtra(EXTRA_ATTEMPTS, 3) : 3;
        boolean simulated = intent != null && intent.getBooleanExtra(EXTRA_SIMULATED, false);

        Notification notif = buildNotification("Capturing security evidence…");
        if (Build.VERSION.SDK_INT >= 34) {
            int fgsType = computeAllowedFgsTypes();
            if (fgsType != 0) {
                startForeground(NOTIF_ID, notif, fgsType);
            } else {
                startForeground(NOTIF_ID, notif);
            }
        } else {
            startForeground(NOTIF_ID, notif);
        }

        new Thread(() -> {
            try {
                executeCapturePipeline(attempts, simulated);
            } finally {
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf(startId);
            }
        }, "fs-intruder-worker").start();

        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        if (camThread != null) {
            camThread.quitSafely();
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private int computeAllowedFgsTypes() {
        int type = 0;
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
        }
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
        }
        return type;
    }

    private void executeCapturePipeline(int attempts, boolean simulated) {
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        File eventDir = new File(IntruderConfig.evidenceDir(this), stamp);
        eventDir.mkdirs();

        boolean hasCamera = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
        boolean frontOk = false;
        boolean rearOk = false;
        boolean videoOk = false;

        if (hasCamera) {
            frontOk = capturePhoto(CameraCharacteristics.LENS_FACING_FRONT, new File(eventDir, "front.jpg"));
            rearOk = capturePhoto(CameraCharacteristics.LENS_FACING_BACK, new File(eventDir, "rear.jpg"));
            videoOk = recordFiveSecondVideo(CameraCharacteristics.LENS_FACING_FRONT, new File(eventDir, "video_5s.mp4"));
        }

        Location loc = readBestLocation();
        String locSummary = loc != null
                ? String.format(Locale.US, "%.6f, %.6f (±%.0fm)", loc.getLatitude(), loc.getLongitude(), loc.getAccuracy())
                : "Unavailable (location permission missing or disabled)";
        String mapsUrl = loc != null
                ? String.format(Locale.US, "https://maps.google.com/?q=%.6f,%.6f", loc.getLatitude(), loc.getLongitude())
                : "";

        String report = "Forge Sentinel Intruder Alert\n"
                + "Timestamp: " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()) + "\n"
                + "Trigger: " + (simulated ? "Manual Security Test" : attempts + " failed unlock attempts") + "\n"
                + "Device: " + Build.MANUFACTURER + " " + Build.MODEL + " (Android " + Build.VERSION.RELEASE + ")\n"
                + "Location: " + locSummary + "\n"
                + (mapsUrl.isEmpty() ? "" : "Maps: " + mapsUrl + "\n")
                + "Front Photo: " + (frontOk ? "Captured (front.jpg)" : "Skipped/Unavailable") + "\n"
                + "Rear Photo: " + (rearOk ? "Captured (rear.jpg)" : "Skipped/Unavailable") + "\n"
                + "5s Video: " + (videoOk ? "Captured (video_5s.mp4)" : "Skipped/Unavailable") + "\n";

        File reportFile = new File(eventDir, "report.txt");
        try (FileOutputStream fos = new FileOutputStream(reportFile)) {
            fos.write(report.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {}

        dispatchWebhookAlert(attempts, simulated, locSummary, mapsUrl, frontOk, rearOk, videoOk);
        dispatchEmailAlert(eventDir, report, attempts, simulated);
    }

    private void dispatchEmailAlert(File eventDir, String reportBody, int attempts, boolean simulated) {
        String toEmail = IntruderConfig.getAlertEmail(this);
        String smtpUser = IntruderConfig.getSmtpUser(this);
        String smtpPass = IntruderConfig.getSmtpPassword(this);
        if (toEmail.isEmpty() || smtpUser.isEmpty() || smtpPass.isEmpty()) {
            return;
        }
        try {
            java.util.List<File> files = Arrays.asList(
                    new File(eventDir, "front.jpg"),
                    new File(eventDir, "rear.jpg"),
                    new File(eventDir, "video_5s.mp4"),
                    new File(eventDir, "report.txt")
            );
            String subject = (simulated ? "[TEST] " : "[ALERT] ")
                    + "Forge Sentinel Intruder Capture (" + attempts + " wrong attempts)";
            EmailSender.sendWithAttachments(
                    IntruderConfig.getSmtpHost(this),
                    IntruderConfig.getSmtpPort(this),
                    smtpUser,
                    smtpPass,
                    toEmail,
                    subject,
                    reportBody,
                    files
            );
        } catch (Exception ignored) {}
    }

    private boolean capturePhoto(int lensFacing, File outFile) {
        CameraManager cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
        if (cm == null) return false;
        String camId = findCameraId(cm, lensFacing);
        if (camId == null) return false;

        final boolean[] saved = {false};
        CountDownLatch latch = new CountDownLatch(1);
        final CameraDevice[] opened = new CameraDevice[1];
        ImageReader reader = ImageReader.newInstance(1280, 720, ImageFormat.JPEG, 2);

        reader.setOnImageAvailableListener(r -> {
            try (Image img = r.acquireLatestImage()) {
                if (img != null) {
                    ByteBuffer buf = img.getPlanes()[0].getBuffer();
                    byte[] bytes = new byte[buf.remaining()];
                    buf.get(bytes);
                    try (FileOutputStream fos = new FileOutputStream(outFile)) {
                        fos.write(bytes);
                    }
                    saved[0] = true;
                }
            } catch (Exception ignored) {
            } finally {
                latch.countDown();
            }
        }, camHandler);

        try {
            cm.openCamera(camId, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice camera) {
                    opened[0] = camera;
                    try {
                        Surface surface = reader.getSurface();
                        CaptureRequest.Builder req = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
                        req.addTarget(surface);
                        req.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
                        camera.createCaptureSession(Collections.singletonList(surface), new CameraCaptureSession.StateCallback() {
                            @Override
                            public void onConfigured(CameraCaptureSession session) {
                                try {
                                    session.capture(req.build(), null, camHandler);
                                } catch (Exception e) {
                                    latch.countDown();
                                }
                            }

                            @Override
                            public void onConfigureFailed(CameraCaptureSession session) {
                                latch.countDown();
                            }
                        }, camHandler);
                    } catch (Exception e) {
                        latch.countDown();
                    }
                }

                @Override
                public void onDisconnected(CameraDevice camera) {
                    camera.close();
                    latch.countDown();
                }

                @Override
                public void onError(CameraDevice camera, int error) {
                    camera.close();
                    latch.countDown();
                }
            }, camHandler);
            latch.await(6, TimeUnit.SECONDS);
        } catch (SecurityException | Exception ignored) {
        } finally {
            if (opened[0] != null) opened[0].close();
            reader.close();
        }
        return saved[0];
    }

    private boolean recordFiveSecondVideo(int preferredFacing, File outFile) {
        CameraManager cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
        if (cm == null) return false;
        String camId = findCameraId(cm, preferredFacing);
        if (camId == null) camId = findCameraId(cm, CameraCharacteristics.LENS_FACING_BACK);
        if (camId == null) return false;

        boolean hasMic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        MediaRecorder recorder = new MediaRecorder();
        final CameraDevice[] opened = new CameraDevice[1];
        CountDownLatch readyLatch = new CountDownLatch(1);
        final boolean[] started = {false};

        try {
            if (hasMic) {
                recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            }
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setOutputFile(outFile.getAbsolutePath());
            recorder.setVideoEncodingBitRate(1500000);
            recorder.setVideoFrameRate(24);
            Size sz = new Size(1280, 720);
            recorder.setVideoSize(sz.getWidth(), sz.getHeight());
            recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
            if (hasMic) {
                recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            }
            recorder.setMaxDuration(5000);
            recorder.prepare();

            Surface recSurface = recorder.getSurface();
            cm.openCamera(camId, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice camera) {
                    opened[0] = camera;
                    try {
                        CaptureRequest.Builder req = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
                        req.addTarget(recSurface);
                        camera.createCaptureSession(Arrays.asList(recSurface), new CameraCaptureSession.StateCallback() {
                            @Override
                            public void onConfigured(CameraCaptureSession session) {
                                try {
                                    session.setRepeatingRequest(req.build(), null, camHandler);
                                    recorder.start();
                                    started[0] = true;
                                } catch (Exception ignored) {}
                                readyLatch.countDown();
                            }

                            @Override
                            public void onConfigureFailed(CameraCaptureSession session) {
                                readyLatch.countDown();
                            }
                        }, camHandler);
                    } catch (Exception e) {
                        readyLatch.countDown();
                    }
                }

                @Override
                public void onDisconnected(CameraDevice camera) {
                    camera.close();
                    readyLatch.countDown();
                }

                @Override
                public void onError(CameraDevice camera, int error) {
                    camera.close();
                    readyLatch.countDown();
                }
            }, camHandler);

            readyLatch.await(4, TimeUnit.SECONDS);
            if (started[0]) {
                Thread.sleep(5200);
            }
        } catch (SecurityException | Exception ignored) {
        } finally {
            try {
                if (started[0]) recorder.stop();
            } catch (Exception ignored) {}
            try {
                recorder.release();
            } catch (Exception ignored) {}
            if (opened[0] != null) opened[0].close();
        }
        return outFile.exists() && outFile.length() > 0;
    }

    private String findCameraId(CameraManager cm, int lensFacing) {
        try {
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics cc = cm.getCameraCharacteristics(id);
                Integer facing = cc.get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == lensFacing) {
                    return id;
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    private Location readBestLocation() {
        boolean fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean coarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        if (!fine && !coarse) return null;

        LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) return null;
        Location best = null;
        try {
            for (String provider : Arrays.asList(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
                if (!lm.isProviderEnabled(provider)) continue;
                Location l = lm.getLastKnownLocation(provider);
                if (l != null && (best == null || l.getTime() > best.getTime())) {
                    best = l;
                }
            }
        } catch (SecurityException ignored) {}
        return best;
    }

    private void dispatchWebhookAlert(int attempts, boolean simulated, String location, String mapsUrl,
                                      boolean frontOk, boolean rearOk, boolean videoOk) {
        String webhook = IntruderConfig.getAlertWebhookUrl(this);
        if (webhook.isEmpty()) return;
        try {
            JSONObject payload = new JSONObject();
            payload.put("event", "forge_sentinel_intruder_alert");
            payload.put("simulated", simulated);
            payload.put("failed_attempts", attempts);
            payload.put("device", Build.MANUFACTURER + " " + Build.MODEL);
            payload.put("location", location);
            payload.put("maps_url", mapsUrl);
            payload.put("front_photo", frontOk);
            payload.put("rear_photo", rearOk);
            payload.put("video_5s", videoOk);

            HttpURLConnection conn = (HttpURLConnection) new URL(webhook).openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(15000);
            conn.setRequestProperty("Content-Type", "application/json");
            try (OutputStream out = conn.getOutputStream()) {
                out.write(payload.toString().getBytes(StandardCharsets.UTF_8));
            }
            conn.getResponseCode();
            conn.disconnect();
        } catch (Exception ignored) {}
    }

    private Notification buildNotification(String text) {
        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.fs_icon)
                .setContentTitle("Forge Sentinel Security Guard")
                .setContentText(text)
                .setOngoing(true)
                .build();
    }

    private void ensureChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID,
                "Forge Sentinel Intruder Guard",
                NotificationManager.IMPORTANCE_LOW
        );
        nm.createNotificationChannel(ch);
    }
}
