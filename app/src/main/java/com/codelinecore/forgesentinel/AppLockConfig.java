package com.codelinecore.forgesentinel;

import android.content.Context;
import android.content.SharedPreferences;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Configuration & session state for FS App Locker (AppLock Pro-inspired).
 */
final class AppLockConfig {

    enum RelockMode {
        IMMEDIATE("Immediate"),
        SCREEN_OFF("Until Screen Off"),
        FIVE_MIN("5 Minutes");

        final String label;
        RelockMode(String label) { this.label = label; }
    }

    private static final String PREFS = "fs_applock";
    private static final ConcurrentHashMap<String, Long> UNLOCKED_UNTIL = new ConcurrentHashMap<>();

    private AppLockConfig() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean isEnabled(Context ctx) {
        return prefs(ctx).getBoolean("enabled", false);
    }

    static void setEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean("enabled", enabled).apply();
    }

    static boolean hasPin(Context ctx) {
        return !prefs(ctx).getString("pin_hash", "").isEmpty();
    }

    static void setPin(Context ctx, String pin) {
        prefs(ctx).edit().putString("pin_hash", hashPin(pin)).apply();
    }

    static boolean verifyPin(Context ctx, String pin) {
        String stored = prefs(ctx).getString("pin_hash", "");
        return !stored.isEmpty() && stored.equals(hashPin(pin));
    }

    static boolean isBiometricEnabled(Context ctx) {
        return prefs(ctx).getBoolean("biometric", true);
    }

    static void setBiometricEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean("biometric", enabled).apply();
    }

    static boolean isFakeCrashEnabled(Context ctx) {
        return prefs(ctx).getBoolean("fake_crash", false);
    }

    static void setFakeCrashEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean("fake_crash", enabled).apply();
    }

    static boolean isIntruderWatchEnabled(Context ctx) {
        return prefs(ctx).getBoolean("intruder_watch", true);
    }

    static void setIntruderWatchEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean("intruder_watch", enabled).apply();
    }

    static RelockMode getRelockMode(Context ctx) {
        int ord = prefs(ctx).getInt("relock_mode", RelockMode.SCREEN_OFF.ordinal());
        RelockMode[] all = RelockMode.values();
        return (ord >= 0 && ord < all.length) ? all[ord] : RelockMode.SCREEN_OFF;
    }

    static void setRelockMode(Context ctx, RelockMode mode) {
        prefs(ctx).edit().putInt("relock_mode", mode.ordinal()).apply();
    }

    static Set<String> getLockedPackages(Context ctx) {
        return new HashSet<>(prefs(ctx).getStringSet("locked_pkgs", Collections.emptySet()));
    }

    static boolean isPackageLocked(Context ctx, String pkg) {
        if (pkg == null) return false;
        return prefs(ctx).getStringSet("locked_pkgs", Collections.emptySet()).contains(pkg);
    }

    static void setPackageLocked(Context ctx, String pkg, boolean locked) {
        Set<String> set = getLockedPackages(ctx);
        if (locked) set.add(pkg);
        else set.remove(pkg);
        prefs(ctx).edit().putStringSet("locked_pkgs", set).apply();
    }

    static void markUnlocked(Context ctx, String pkg) {
        RelockMode mode = getRelockMode(ctx);
        long until;
        if (mode == RelockMode.IMMEDIATE) {
            until = System.currentTimeMillis() + 8_000L; // brief grace to avoid re-prompt loop
        } else if (mode == RelockMode.FIVE_MIN) {
            until = System.currentTimeMillis() + 300_000L;
        } else {
            until = Long.MAX_VALUE; // cleared on screen off
        }
        UNLOCKED_UNTIL.put(pkg, until);
    }

    static boolean isTemporarilyUnlocked(String pkg) {
        Long until = UNLOCKED_UNTIL.get(pkg);
        if (until == null) return false;
        if (System.currentTimeMillis() > until) {
            UNLOCKED_UNTIL.remove(pkg);
            return false;
        }
        return true;
    }

    static void clearAllTemporaryUnlocks() {
        UNLOCKED_UNTIL.clear();
    }

    private static String hashPin(String pin) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(("FS_APPLOCK_SALT:" + pin).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(String.format(Locale.US, "%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return pin;
        }
    }
}
