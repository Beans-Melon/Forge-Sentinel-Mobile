package com.codelinecore.forgesentinel;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.BatteryManager;

import rikka.shizuku.Shizuku;

/**
 * Configuration, Shizuku status helpers, and live BatteryManager telemetry reader
 * for Charge Sentinel (Bypass & Battery Protection).
 */
final class ChargeSentinelConfig {
    private static final String PREFS = "fs_charge_sentinel";

    static final class Telemetry {
        int level;
        int currentMa;
        int voltageMv;
        float tempC;
        boolean plugged;
        String chargerType;
        boolean bypassLikely;
    }

    private ChargeSentinelConfig() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean isEnabled(Context ctx) {
        return prefs(ctx).getBoolean("enabled", false);
    }

    static void setEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean("enabled", enabled).apply();
    }

    static int getCutoffPercent(Context ctx) {
        return Math.max(60, Math.min(95, prefs(ctx).getInt("cutoff", 80)));
    }

    static void setCutoffPercent(Context ctx, int pct) {
        int c = Math.max(60, Math.min(95, pct));
        int r = Math.min(getResumePercent(ctx), c - 3);
        prefs(ctx).edit().putInt("cutoff", c).putInt("resume", Math.max(50, r)).apply();
    }

    static int getResumePercent(Context ctx) {
        int c = getCutoffPercent(ctx);
        int r = prefs(ctx).getInt("resume", 75);
        return Math.max(50, Math.min(Math.min(90, c - 3), r));
    }

    static void setResumePercent(Context ctx, int pct) {
        int c = getCutoffPercent(ctx);
        int clamped = Math.max(50, Math.min(Math.min(90, c - 3), pct));
        prefs(ctx).edit().putInt("resume", clamped).apply();
    }

    static boolean isThermalGuardEnabled(Context ctx) {
        return prefs(ctx).getBoolean("thermal_guard", true);
    }

    static void setThermalGuardEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean("thermal_guard", enabled).apply();
    }

    static String getCutoffWebhook(Context ctx) {
        return prefs(ctx).getString("webhook_cutoff", "");
    }

    static void setCutoffWebhook(Context ctx, String url) {
        prefs(ctx).edit().putString("webhook_cutoff", url == null ? "" : url.trim()).apply();
    }

    static String getResumeWebhook(Context ctx) {
        return prefs(ctx).getString("webhook_resume", "");
    }

    static void setResumeWebhook(Context ctx, String url) {
        prefs(ctx).edit().putString("webhook_resume", url == null ? "" : url.trim()).apply();
    }

    static boolean isBypassActive(Context ctx) {
        return prefs(ctx).getBoolean("bypass_active", false);
    }

    static void setBypassActive(Context ctx, boolean active) {
        prefs(ctx).edit().putBoolean("bypass_active", active).apply();
    }

    static String getLastStatus(Context ctx) {
        return prefs(ctx).getString("last_status", "Idle");
    }

    static void setLastStatus(Context ctx, String status) {
        prefs(ctx).edit().putString("last_status", status).apply();
    }

    static boolean isShizukuAlive() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean isShizukuGranted() {
        try {
            return isShizukuAlive() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean isShizukuInstalled(Context ctx) {
        try {
            ctx.getPackageManager().getPackageInfo("moe.shizuku.privileged.api", 0);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    static String getModeLabel(Context ctx) {
        if (isShizukuGranted()) return "SHIZUKU BYPASS READY";
        if (!getCutoffWebhook(ctx).isEmpty() || !getResumeWebhook(ctx).isEmpty()) {
            return "SMART PLUG WEBHOOK";
        }
        return "MONITOR & ALERT ONLY";
    }

    static Telemetry readTelemetry(Context ctx) {
        Telemetry t = new Telemetry();
        Intent sticky = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (sticky != null) {
            int level = sticky.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = sticky.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            t.level = (level >= 0 && scale > 0) ? (level * 100 / scale) : 0;
            t.voltageMv = sticky.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
            t.tempC = sticky.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0f;
            int plugged = sticky.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
            t.plugged = plugged != 0;
            if ((plugged & BatteryManager.BATTERY_PLUGGED_AC) != 0) {
                t.chargerType = "AC / USB-PD";
            } else if ((plugged & BatteryManager.BATTERY_PLUGGED_USB) != 0) {
                t.chargerType = "USB";
            } else if ((plugged & BatteryManager.BATTERY_PLUGGED_WIRELESS) != 0) {
                t.chargerType = "Wireless";
            } else {
                t.chargerType = "Unplugged";
            }
        }
        BatteryManager bm = (BatteryManager) ctx.getSystemService(Context.BATTERY_SERVICE);
        if (bm != null) {
            long ua = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
            if (ua != Long.MIN_VALUE) {
                // Convert microamps to milliamps (some OEMs report mA directly if |val| < 15000)
                t.currentMa = Math.abs(ua) > 15000 ? (int) (ua / 1000L) : (int) ua;
            }
        }
        t.bypassLikely = t.plugged && (isBypassActive(ctx) || Math.abs(t.currentMa) <= 80);
        return t;
    }
}
