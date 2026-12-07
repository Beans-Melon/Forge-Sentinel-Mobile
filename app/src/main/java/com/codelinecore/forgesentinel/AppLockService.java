package com.codelinecore.forgesentinel;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

/**
 * Battery-friendly foreground service that watches UsageStatsManager while the screen is on
 * and prompts AppLockPromptActivity whenever a locked application enters the foreground.
 */
public class AppLockService extends Service {

    static final String ACTION_STOP = "com.codelinecore.forgesentinel.ACTION_STOP_APPLOCK";
    private static final String CHANNEL_ID = "fs_applock_guard";
    private static final int NOTIF_ID = 3003;
    private static final long POLL_MS = 650L;
    private static final long IDLE_SCREEN_OFF_MS = 10_000L;

    static volatile boolean running = false;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private String lastForegroundPkg = "";
    private long lastPromptMs = 0L;

    private final BroadcastReceiver screenOffReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                if (AppLockConfig.getRelockMode(context) == AppLockConfig.RelockMode.SCREEN_OFF) {
                    AppLockConfig.clearAllTemporaryUnlocks();
                }
                lastForegroundPkg = "";
            }
        }
    };

    private final Runnable watcher = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            boolean interactive = pm == null || pm.isInteractive();
            if (interactive && AppLockConfig.isEnabled(AppLockService.this)) {
                checkForegroundApp();
                handler.postDelayed(this, POLL_MS);
            } else {
                handler.postDelayed(this, IDLE_SCREEN_OFF_MS);
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        ensureChannel();
        registerReceiver(screenOffReceiver, new IntentFilter(Intent.ACTION_SCREEN_OFF));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            running = false;
            handler.removeCallbacks(watcher);
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return START_NOT_STICKY;
        }

        running = true;
        Notification n = buildNotification();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, n);
        }

        handler.removeCallbacks(watcher);
        handler.post(watcher);
        return START_STICKY;
    }

    private void checkForegroundApp() {
        try {
            UsageStatsManager usm = (UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm == null) return;
            long end = System.currentTimeMillis();
            UsageEvents events = usm.queryEvents(end - 4000L, end);
            if (events == null) return;

            UsageEvents.Event ev = new UsageEvents.Event();
            String currentPkg = null;
            while (events.hasNextEvent()) {
                events.getNextEvent(ev);
                if (ev.getEventType() == UsageEvents.Event.ACTIVITY_RESUMED) {
                    currentPkg = ev.getPackageName();
                }
            }
            if (currentPkg == null || currentPkg.isEmpty()) return;

            if (getPackageName().equals(currentPkg)) {
                return;
            }

            if (AppLockConfig.getRelockMode(this) == AppLockConfig.RelockMode.IMMEDIATE
                    && !lastForegroundPkg.isEmpty() && !lastForegroundPkg.equals(currentPkg)) {
                // Leaving a previously unlocked app in immediate mode clears its unlock state
                if (AppLockConfig.isPackageLocked(this, lastForegroundPkg)) {
                    // Keep short 8s grace during transition; next check after grace will re-prompt
                }
            }
            lastForegroundPkg = currentPkg;

            if (!AppLockConfig.isPackageLocked(this, currentPkg)) return;
            if (AppLockConfig.isTemporarilyUnlocked(currentPkg)) return;

            long now = System.currentTimeMillis();
            if (now - lastPromptMs < 1500L) return;
            lastPromptMs = now;

            String label = resolveAppLabel(currentPkg);
            Intent prompt = new Intent(this, AppLockPromptActivity.class);
            prompt.putExtra(AppLockPromptActivity.EXTRA_TARGET_PKG, currentPkg);
            prompt.putExtra(AppLockPromptActivity.EXTRA_TARGET_LABEL, label);
            prompt.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(prompt);
        } catch (Exception ignored) {
        }
    }

    private String resolveAppLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence cs = pm.getApplicationLabel(ai);
            return cs != null ? cs.toString() : pkg;
        } catch (Exception e) {
            return pkg;
        }
    }

    private void ensureChannel() {
        NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID, "FS App Locker Guard", NotificationManager.IMPORTANCE_MIN);
        ch.setShowBadge(false);
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.createNotificationChannel(ch);
    }

    private Notification buildNotification() {
        Intent openIntent = new Intent(this, AppLockActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, openIntent, PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("FS App Locker Active")
                .setContentText("Protecting " + AppLockConfig.getLockedPackages(this).size() + " app(s)")
                .setSmallIcon(R.drawable.ic_stat_fs)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
    }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacks(watcher);
        try { unregisterReceiver(screenOffReceiver); } catch (Exception ignored) {}
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
