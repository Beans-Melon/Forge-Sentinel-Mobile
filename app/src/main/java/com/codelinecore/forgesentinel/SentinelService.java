package com.codelinecore.forgesentinel;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import java.util.Locale;

/**
 * Persistent foreground service that keeps Forge Sentinel monitoring RAM, battery,
 * and thermal state in the background with a silent status notification.
 */
public class SentinelService extends Service {
    static final String ACTION_STOP = "com.codelinecore.forgesentinel.ACTION_STOP_MONITOR";
    private static final String CHANNEL_ID = "fs_bg_monitor";
    private static final int NOTIF_ID = 1001;
    private static final long BG_POLL_MS = 60000L;
    private static final long BG_IDLE_SCREEN_OFF_MS = 120000L;
    private static final String PREFS = "fs_bg_service";

    static volatile boolean running = false;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable pollTask = new Runnable() {
        @Override
        public void run() {
            if (running) {
                PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                boolean interactive = pm == null || pm.isInteractive();
                if (interactive) {
                    updateNotification();
                }
                long delay = interactive ? BG_POLL_MS : BG_IDLE_SCREEN_OFF_MS;
                handler.postDelayed(this, delay);
            }
        }
    };

    static boolean isStartOnBootEnabled(Context ctx) {
        return ctx.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("start_on_boot", false);
    }

    static void setStartOnBootEnabled(Context ctx, boolean enabled) {
        ctx.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("start_on_boot", enabled).apply();
    }

    static boolean wasBackgroundEnabled(Context ctx) {
        return ctx.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("bg_enabled", false);
    }

    static void setBackgroundEnabled(Context ctx, boolean enabled) {
        ctx.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("bg_enabled", enabled).apply();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        ensureChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            setBackgroundEnabled(this, false);
            running = false;
            handler.removeCallbacks(pollTask);
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return START_NOT_STICKY;
        }

        running = true;
        setBackgroundEnabled(this, true);
        Notification n = buildNotification("Starting background diagnostics…");
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, n);
        }

        handler.removeCallbacks(pollTask);
        handler.post(pollTask);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacks(pollTask);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void updateNotification() {
        DiagnosticSnapshot s = DiagnosticsReader.collect(this);
        String temp = s.hasTemperature ? String.format(Locale.US, " · %.1f °C", s.batteryTempC) : "";
        String summary = String.format(
                Locale.US,
                "RAM %d%% · Storage %d%% · Battery %d%%%s",
                s.memPercent,
                s.storagePercent,
                s.batteryPercent,
                temp
        );
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIF_ID, buildNotification(summary));
        }
    }

    private Notification buildNotification(String content) {
        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPi = PendingIntent.getActivity(
                this, 0, openIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent stopIntent = new Intent(this, SentinelService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(
                this, 1, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_fs)
                .setContentTitle("Forge Sentinel Active")
                .setContentText(content)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openPi)
                .addAction(new Notification.Action.Builder(null, "Stop", stopPi).build())
                .build();
    }

    private void ensureChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID,
                "Forge Sentinel Background Monitor",
                NotificationManager.IMPORTANCE_LOW
        );
        ch.setDescription("Silent persistent notification while Forge Sentinel monitors in the background.");
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
    }
}
