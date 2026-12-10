package com.codelinecore.forgesentinel;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

public final class TorrentTransferService extends Service {
    private static final String CHANNEL = "torrent_transfers";
    private static final int NOTIFICATION_ID = 7864;
    private static final long START_GRACE_MS = 12_000L;
    private static volatile TorrentTransferService running;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresh = this::refreshStatus;
    private PowerManager.WakeLock cpuLock;
    private WifiManager.WifiLock wifiLock;
    private NotificationManager notifications;
    private long startupDeadline;
    private String lastStatus = "";

    static void startForTransfer(Context context) {
        if (running == null) {
            context.startForegroundService(new Intent(context, TorrentTransferService.class));
        } else {
            signalStateChange();
        }
    }

    static void signalStateChange() {
        TorrentTransferService service = running;
        if (service != null) {
            service.handler.removeCallbacks(service.refresh);
            service.handler.post(service.refresh);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(
                CHANNEL, "Torrent transfers", NotificationManager.IMPORTANCE_LOW));
        PowerManager power = getSystemService(PowerManager.class);
        if (power != null) {
            try {
                cpuLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ForgeSentinel:TorrentTransfer");
                cpuLock.setReferenceCounted(false);
            } catch (RuntimeException unavailable) {
                Log.w("FSTorrent", "Could not create optional CPU wake lock", unavailable);
            }
        }
        WifiManager wifi = getApplicationContext().getSystemService(WifiManager.class);
        if (wifi != null) {
            // On older Android the high-performance lock also works when the screen is off.
            int mode = Build.VERSION.SDK_INT >= 34
                    ? WifiManager.WIFI_MODE_FULL_LOW_LATENCY : WifiManager.WIFI_MODE_FULL_HIGH_PERF;
            try {
                wifiLock = wifi.createWifiLock(mode, "ForgeSentinel:TorrentTransfer");
                wifiLock.setReferenceCounted(false);
            } catch (RuntimeException unavailable) {
                Log.w("FSTorrent", "Could not create optional Wi-Fi lock", unavailable);
            }
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startupDeadline = SystemClock.elapsedRealtime() + START_GRACE_MS;
        try {
            startForeground(NOTIFICATION_ID, createNotification("Preparing torrent transfer"),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } catch (RuntimeException unavailable) {
            Log.w("FSTorrent", "Foreground service is unavailable", unavailable);
            NativeTorrentEngine.getInstance().pauseForSystemLimit("Android could not start background transfers");
            stopSelf();
            return START_NOT_STICKY;
        }
        running = this;
        signalStateChange();
        return START_NOT_STICKY;
    }

    private Notification createNotification(String status) {
        Intent open = new Intent(this, DownloadManagerActivity.class);
        PendingIntent content = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setContentTitle("FS Torrent")
                .setContentText(status)
                .setContentIntent(content)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .build();
    }

    private void refreshStatus() {
        if (running != this) return;
        int downloads = 0;
        int saving = 0;
        for (NativeTorrentEngine.TaskSnapshot task : NativeTorrentEngine.getInstance().getSnapshots()) {
            if ("SAVING FILES".equals(task.stateLabel)) saving++;
            else if (!task.paused && !task.finished && task.error == null) downloads++;
        }

        updateLocks(downloads > 0);
        if (downloads == 0 && saving == 0 && SystemClock.elapsedRealtime() >= startupDeadline) {
            running = null;
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return;
        }

        if (downloads > 0 || saving > 0) startupDeadline = 0;
        String status = downloads + (downloads == 1 ? " active torrent" : " active torrents");
        if (saving > 0) status += " · Saving " + saving;
        if (!status.equals(lastStatus)) {
            notifications.notify(NOTIFICATION_ID, createNotification(status));
            lastStatus = status;
        }
        handler.postDelayed(refresh, 1000);
    }

    private void updateLocks(boolean downloading) {
        ConnectivityManager network = getSystemService(ConnectivityManager.class);
        NetworkCapabilities capabilities = downloading && network != null
                ? network.getNetworkCapabilities(network.getActiveNetwork()) : null;
        boolean wifi = capabilities != null && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        try {
            if (cpuLock != null && downloading != cpuLock.isHeld()) {
                if (downloading) cpuLock.acquire();
                else cpuLock.release();
            }
        } catch (RuntimeException error) {
            Log.w("FSTorrent", "Could not update torrent wake lock", error);
        }
        try {
            if (wifiLock != null && wifi != wifiLock.isHeld()) {
                if (wifi) wifiLock.acquire();
                else wifiLock.release();
            }
        } catch (RuntimeException error) {
            Log.w("FSTorrent", "Could not update torrent Wi-Fi lock", error);
        }
    }

    @Override
    public void onTimeout(int startId, int foregroundServiceType) {
        running = null;
        handler.removeCallbacks(refresh);
        updateLocks(false);
        NativeTorrentEngine.getInstance().pauseForSystemLimit(
                "Android’s background transfer time limit was reached. Resume with the app open.");
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        if (running == this) running = null;
        handler.removeCallbacks(refresh);
        updateLocks(false);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
