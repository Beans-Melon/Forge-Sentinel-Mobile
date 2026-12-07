package com.codelinecore.forgesentinel;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.IBinder;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * Local Wi-Fi HTTP companion server (port 8765) for pairing Forge Sentinel Mobile
 * with Forge Sentinel (Windows) over the same LAN using a 6-digit pairing PIN.
 */
public class LanSyncService extends Service {
    static final String ACTION_STOP = "com.codelinecore.forgesentinel.ACTION_STOP_LAN_SYNC";
    static final int PORT = 8765;
    private static final String CHANNEL_ID = "fs_lan_sync";
    private static final int NOTIF_ID = 4004;

    static volatile boolean running = false;
    static volatile String activePin = "";

    private ServerSocket serverSocket;
    private Thread acceptThread;

    static String getLocalIpAddress() {
        try {
            for (NetworkInterface nif : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nif.isUp() || nif.isLoopback()) continue;
                for (InetAddress addr : Collections.list(nif.getInetAddresses())) {
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        return addr.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {}
        return "127.0.0.1";
    }

    @Override
    public void onCreate() {
        super.onCreate();
        ensureChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopServer();
            return START_NOT_STICKY;
        }
        if (running) return START_STICKY;

        activePin = String.format(Locale.US, "%06d", new Random().nextInt(1000000));
        running = true;

        Notification n = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_fs)
                .setContentTitle("Forge Sentinel Wi-Fi Companion")
                .setContentText("Listening on " + getLocalIpAddress() + ":" + PORT + " · PIN: " + activePin)
                .setOngoing(true)
                .build();

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, n);
        }

        acceptThread = new Thread(this::serveLoop, "fs-lan-sync");
        acceptThread.start();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        stopServer();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void stopServer() {
        running = false;
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (Exception ignored) {}
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void serveLoop() {
        try {
            serverSocket = new ServerSocket(PORT);
            while (running) {
                Socket client = serverSocket.accept();
                new Thread(() -> handleClient(client), "fs-lan-client").start();
            }
        } catch (Exception ignored) {
        } finally {
            running = false;
        }
    }

    private void handleClient(Socket client) {
        try (Socket s = client) {
            s.setSoTimeout(15000);
            BufferedInputStream in = new BufferedInputStream(s.getInputStream());
            OutputStream out = s.getOutputStream();

            String requestLine = readLine(in);
            if (requestLine == null || requestLine.isEmpty()) return;
            String[] parts = requestLine.split(" ");
            if (parts.length < 2) return;
            String method = parts[0];
            String fullTarget = parts[1];

            Map<String, String> headers = new HashMap<>();
            String hLine;
            while ((hLine = readLine(in)) != null && !hLine.isEmpty()) {
                int idx = hLine.indexOf(':');
                if (idx > 0) {
                    headers.put(hLine.substring(0, idx).trim().toLowerCase(Locale.US),
                            hLine.substring(idx + 1).trim());
                }
            }

            String path = fullTarget;
            Map<String, String> query = new HashMap<>();
            int qIdx = fullTarget.indexOf('?');
            if (qIdx >= 0) {
                path = fullTarget.substring(0, qIdx);
                parseQuery(fullTarget.substring(qIdx + 1), query);
            }

            String pin = query.getOrDefault("pin", headers.getOrDefault("x-fs-pin", ""));
            if (!activePin.equals(pin)) {
                writeResponse(out, 401, "text/plain", "Unauthorized: append ?pin=<6-digit-pin>".getBytes(StandardCharsets.UTF_8));
                return;
            }

            if ("GET".equals(method) && "/api/status".equals(path)) {
                DiagnosticSnapshot snap = DiagnosticsReader.collect(this);
                JSONObject json = new JSONObject();
                json.put("device", snap.manufacturer + " " + snap.model);
                json.put("android", snap.androidVersion);
                json.put("ram_percent", snap.memPercent);
                json.put("storage_percent", snap.storagePercent);
                json.put("battery_percent", snap.batteryPercent);
                json.put("battery_temp_c", snap.hasTemperature ? snap.batteryTempC : JSONObject.NULL);
                writeResponse(out, 200, "application/json", json.toString().getBytes(StandardCharsets.UTF_8));
            } else if ("GET".equals(method) && "/report.txt".equals(path)) {
                DiagnosticSnapshot snap = DiagnosticsReader.collect(this);
                String report = ReportFormatter.format(snap, "mobile");
                writeResponse(out, 200, "text/plain; charset=utf-8", report.getBytes(StandardCharsets.UTF_8));
            } else if ("GET".equals(method) && "/open".equals(path)) {
                String url = query.getOrDefault("url", "");
                if (!url.isEmpty()) {
                    Intent b = new Intent(this, BrowserActivity.class);
                    b.putExtra(BrowserActivity.EXTRA_OPEN_URL, url);
                    b.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(b);
                }
                writeResponse(out, 200, "text/plain", "Opened in FS Browser".getBytes(StandardCharsets.UTF_8));
            } else if ("POST".equals(method) && "/upload".equals(path)) {
                int len = 0;
                try {
                    len = Integer.parseInt(headers.getOrDefault("content-length", "0"));
                } catch (Exception ignored) {}
                String name = query.getOrDefault("name", "pc_transfer_" + System.currentTimeMillis() + ".bin");
                name = new File(name).getName();
                File dir = Environment.isExternalStorageManager()
                        ? new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "ForgeSentinel")
                        : new File(getFilesDir(), "companion_inbox");
                dir.mkdirs();
                File dest = new File(dir, name);
                byte[] buf = new byte[16384];
                int remaining = len;
                try (FileOutputStream fos = new FileOutputStream(dest)) {
                    while (remaining > 0) {
                        int r = in.read(buf, 0, Math.min(buf.length, remaining));
                        if (r <= 0) break;
                        fos.write(buf, 0, r);
                        remaining -= r;
                    }
                }
                writeResponse(out, 200, "text/plain", ("Saved to " + dest.getAbsolutePath()).getBytes(StandardCharsets.UTF_8));
            } else {
                DiagnosticSnapshot snap = DiagnosticsReader.collect(this);
                String html = "<!doctype html><html><body style='background:#000000;color:#fff;font-family:sans-serif;padding:24px'>"
                        + "<h2 style='color:#ff6600'>Forge Sentinel Mobile — Windows Companion</h2>"
                        + "<p><b>Device:</b> " + snap.manufacturer + " " + snap.model + " (Android " + snap.androidVersion + ")</p>"
                        + "<p><b>RAM:</b> " + snap.memPercent + "% &nbsp;|&nbsp; <b>Storage:</b> " + snap.storagePercent + "% &nbsp;|&nbsp; <b>Battery:</b> " + snap.batteryPercent + "%</p>"
                        + "<p><a style='color:#ff6600' href='/report.txt?pin=" + activePin + "'>Download Diagnostic Report</a> &nbsp;|&nbsp; "
                        + "<a style='color:#ff6600' href='/api/status?pin=" + activePin + "'>JSON Telemetry</a></p>"
                        + "<form action='/open' method='get'><input type='hidden' name='pin' value='" + activePin + "'/>"
                        + "<input name='url' placeholder='Push URL to FS Browser' style='padding:8px;width:280px'/>"
                        + "<button type='submit' style='padding:8px 14px;background:#ff6600;color:#fff;border:0'>Open on Phone</button></form>"
                        + "</body></html>";
                writeResponse(out, 200, "text/html; charset=utf-8", html.getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {}
    }

    private static void parseQuery(String q, Map<String, String> out) {
        for (String pair : q.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                try {
                    String k = URLDecoder.decode(pair.substring(0, eq), "UTF-8");
                    String v = URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
                    out.put(k, v);
                } catch (Exception ignored) {}
            }
        }
    }

    private static String readLine(InputStream in) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') break;
            if (b != '\r') bos.write(b);
        }
        if (b == -1 && bos.size() == 0) return null;
        return bos.toString(StandardCharsets.UTF_8.name());
    }

    private static void writeResponse(OutputStream out, int code, String contentType, byte[] body) throws Exception {
        String status = code == 200 ? "OK" : "Unauthorized";
        String hdr = "HTTP/1.1 " + code + " " + status + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Connection: close\r\n\r\n";
        out.write(hdr.getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
    }

    private void ensureChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID,
                "Forge Sentinel Wi-Fi Companion",
                NotificationManager.IMPORTANCE_LOW
        );
        nm.createNotificationChannel(ch);
    }
}
