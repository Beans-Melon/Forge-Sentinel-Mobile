package com.codelinecore.forgesentinel;

import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * Optional NotificationListenerService that allows Forge Sentinel Mobile
 * to clear all dismissible notifications across the device when the user
 * grants Notification Access in Android Settings.
 */
public class SentinelNotificationListener extends NotificationListenerService {

    private static volatile SentinelNotificationListener activeInstance;

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        activeInstance = this;
    }

    @Override
    public void onListenerDisconnected() {
        if (activeInstance == this) {
            activeInstance = null;
        }
        super.onListenerDisconnected();
    }

    static boolean isConnected() {
        return activeInstance != null;
    }

    /**
     * Clears all dismissible notifications across the device.
     * @return number of active notifications present before clearing, or -1 if listener is not connected.
     */
    static int clearAllDeviceNotifications() {
        SentinelNotificationListener svc = activeInstance;
        if (svc == null) return -1;
        int count = 0;
        try {
            StatusBarNotification[] active = svc.getActiveNotifications();
            count = active != null ? active.length : 0;
            svc.cancelAllNotifications();
        } catch (Exception ignored) {
        }
        return count;
    }
}
