package com.codelinecore.forgesentinel;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.IBinder;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Event-driven Foreground Service for Charge Sentinel (Battery Protection & Smart Plug Webhooks).
 * Listens for ACTION_BATTERY_CHANGED and ACTION_POWER_DISCONNECTED with zero polling.
 */
public class ChargeSentinelService extends Service {
    public static final String ACTION_STATE_CHANGED = "com.codelinecore.forgesentinel.CHARGE_SENTINEL_STATE";
    private static final String CHANNEL_ID = "fs_charge_sentinel";
    private static final String ALERT_CHANNEL_ID = "fs_charge_sentinel_alert";
    private static final int NOTIF_ID = 4201;
    private static final int ALERT_NOTIF_ID = 4202;

    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private boolean cutoffAlertPosted = false;
    private boolean webhookCutoffSent = false;

    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            String action = intent.getAction();
            if (Intent.ACTION_POWER_DISCONNECTED.equals(action)) {
                cutoffAlertPosted = false;
                webhookCutoffSent = false;
                disableBypassAndNotify("Charger disconnected — guard reset");
            } else if (Intent.ACTION_BATTERY_CHANGED.equals(action)) {
                evaluateState();
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        createChannels();
        startForeground(NOTIF_ID, buildStatusNotification("Monitoring battery & charge guard"));
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_BATTERY_CHANGED);
        filter.addAction(Intent.ACTION_POWER_DISCONNECTED);
        registerReceiver(batteryReceiver, filter);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        evaluateState();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        try {
            unregisterReceiver(batteryReceiver);
        } catch (Exception ignored) {
        }
        ChargeSentinelConfig.setBypassActive(this, false);
        ChargeSentinelConfig.setLastStatus(this, "Stopped — monitoring paused");
        bg.shutdownNow();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void evaluateState() {
        if (!ChargeSentinelConfig.isEnabled(this)) return;

        ChargeSentinelConfig.Telemetry t = ChargeSentinelConfig.readTelemetry(this);
        int cutoff = ChargeSentinelConfig.getCutoffPercent(this);
        int resume = ChargeSentinelConfig.getResumePercent(this);
        boolean thermalTrip = ChargeSentinelConfig.isThermalGuardEnabled(this) && t.tempC >= 40.0f;

        if (!t.plugged) {
            if (ChargeSentinelConfig.isBypassActive(this)) {
                disableBypassAndNotify("Unplugged — guard reset");
            }
            return;
        }

        // Safety floor: never engage cutoff below 25%
        boolean shouldCutoff = t.level >= 25 && (t.level >= cutoff || thermalTrip);
        boolean shouldResume = !thermalTrip && t.level <= resume;

        if (shouldCutoff) {
            String reason = thermalTrip ? ("Thermal Guard (" + t.tempC + "°C)") : ("Cutoff " + cutoff + "% reached");
            if (!ChargeSentinelConfig.getCutoffWebhook(this).isEmpty()) {
                if (!webhookCutoffSent) {
                    webhookCutoffSent = true;
                    fireWebhook(ChargeSentinelConfig.getCutoffWebhook(this), reason + " — Cutoff webhook fired");
                }
            } else if (!cutoffAlertPosted) {
                cutoffAlertPosted = true;
                ChargeSentinelConfig.setLastStatus(this, reason + " — Unplug alert sent");
                postCutoffAlertNotification(t.level, reason + " — Unplug charger or enable OEM 80% limit.");
                updateForegroundNotification(ChargeSentinelConfig.getLastStatus(this));
            }
        } else if (shouldResume) {
            cutoffAlertPosted = false;
            if (ChargeSentinelConfig.isBypassActive(this)) {
                disableBypassAndNotify("Hysteresis " + resume + "% — charging resumed");
            } else if (webhookCutoffSent && !ChargeSentinelConfig.getResumeWebhook(this).isEmpty()) {
                webhookCutoffSent = false;
                fireWebhook(ChargeSentinelConfig.getResumeWebhook(this), "Hysteresis " + resume + "% — Resume webhook fired");
            }
        }
    }

    private void disableBypassAndNotify(String statusMsg) {
        bg.execute(() -> {
            ChargeSentinelConfig.setBypassActive(this, false);
            ChargeSentinelConfig.setLastStatus(this, statusMsg);
            updateForegroundNotification(statusMsg);
            sendBroadcast(new Intent(ACTION_STATE_CHANGED));
        });
    }

    private void fireWebhook(String urlStr, String statusMsg) {
        bg.execute(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(6000);
                int code = conn.getResponseCode();
                conn.disconnect();
                ChargeSentinelConfig.setLastStatus(this, statusMsg + " (HTTP " + code + ")");
            } catch (Exception e) {
                ChargeSentinelConfig.setLastStatus(this, "Webhook error: " + e.getMessage());
            }
            updateForegroundNotification(ChargeSentinelConfig.getLastStatus(this));
            sendBroadcast(new Intent(ACTION_STATE_CHANGED));
        });
    }

    private void createChannels() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Charge Sentinel", NotificationManager.IMPORTANCE_LOW);
        nm.createNotificationChannel(ch);
        NotificationChannel alertCh = new NotificationChannel(ALERT_CHANNEL_ID, "Charge Cutoff Alerts", NotificationManager.IMPORTANCE_HIGH);
        nm.createNotificationChannel(alertCh);
    }

    private Notification buildStatusNotification(String text) {
        PendingIntent pi = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_fs)
                .setContentTitle("FS Charge Sentinel")
                .setContentText(text)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
    }

    private void updateForegroundNotification(String text) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.notify(NOTIF_ID, buildStatusNotification(text));
        }
    }

    private void postCutoffAlertNotification(int level, String text) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;
        PendingIntent pi = PendingIntent.getActivity(this, 1,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, ALERT_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_fs)
                .setContentTitle("Battery Protection (" + level + "%)")
                .setContentText(text)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build();
        nm.notify(ALERT_NOTIF_ID, n);
    }
}
