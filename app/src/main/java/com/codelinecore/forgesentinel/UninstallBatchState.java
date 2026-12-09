package com.codelinecore.forgesentinel;

import android.content.Context;
import android.provider.Settings;
import android.text.TextUtils;

/**
 * Strict session state guard for UninstallAccessibilityService.
 * Ensures auto-tap ONLY fires during an active FS Uninstaller batch session
 * within a bounded per-app timeout (5 seconds), never interfering with normal phone usage.
 */
public final class UninstallBatchState {

    private static final long PER_APP_TIMEOUT_MS = 5500L;
    private static final long MIN_TAP_COOLDOWN_MS = 500L;

    private static volatile boolean batchUninstalling = false;
    private static volatile long currentItemStartedAtMs = 0L;
    private static volatile long lastTapAtMs = 0L;
    private static volatile String activePackageName = "";

    private UninstallBatchState() {}

    public static synchronized void beginBatch() {
        batchUninstalling = true;
        currentItemStartedAtMs = System.currentTimeMillis();
        lastTapAtMs = 0L;
        activePackageName = "";
    }

    public static synchronized void markDispatchingPackage(String packageName) {
        batchUninstalling = true;
        activePackageName = packageName == null ? "" : packageName;
        currentItemStartedAtMs = System.currentTimeMillis();
        lastTapAtMs = 0L;
    }

    public static synchronized void endBatch() {
        batchUninstalling = false;
        currentItemStartedAtMs = 0L;
        lastTapAtMs = 0L;
        activePackageName = "";
    }

    public static boolean isBatchUninstalling() {
        return batchUninstalling;
    }

    public static synchronized boolean canAutoTapNow() {
        if (!batchUninstalling) return false;
        long now = System.currentTimeMillis();
        if (currentItemStartedAtMs <= 0L || (now - currentItemStartedAtMs) > PER_APP_TIMEOUT_MS) {
            return false;
        }
        return (now - lastTapAtMs) >= MIN_TAP_COOLDOWN_MS;
    }

    public static synchronized void recordAutoTap() {
        lastTapAtMs = System.currentTimeMillis();
    }

    public static String getActivePackageName() {
        return activePackageName;
    }

    /**
     * Checks whether UninstallAccessibilityService is enabled in Android Accessibility Settings.
     */
    public static boolean isAccessibilityServiceEnabled(Context context) {
        try {
            int enabled = Settings.Secure.getInt(
                    context.getContentResolver(),
                    Settings.Secure.ACCESSIBILITY_ENABLED,
                    0);
            if (enabled != 1) return false;

            String services = Settings.Secure.getString(
                    context.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (TextUtils.isEmpty(services)) return false;

            String expectedFull = context.getPackageName() + "/" + UninstallAccessibilityService.class.getName();
            String expectedShort = context.getPackageName() + "/." + UninstallAccessibilityService.class.getSimpleName();
            TextUtils.SimpleStringSplitter splitter = new TextUtils.SimpleStringSplitter(':');
            splitter.setString(services);
            while (splitter.hasNext()) {
                String comp = splitter.next();
                if (expectedFull.equalsIgnoreCase(comp) || expectedShort.equalsIgnoreCase(comp)) {
                    return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }
}
