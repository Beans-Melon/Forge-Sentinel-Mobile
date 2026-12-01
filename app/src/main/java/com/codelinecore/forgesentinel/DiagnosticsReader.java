package com.codelinecore.forgesentinel;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.os.SystemClock;
import android.util.DisplayMetrics;

import java.util.List;
import java.util.Locale;

/**
 * Collects live local device diagnostics with zero special permissions.
 */
final class DiagnosticsReader {
    private DiagnosticsReader() {}

    static DiagnosticSnapshot collect(Context ctx) {
        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mem = new ActivityManager.MemoryInfo();
        if (am != null) {
            am.getMemoryInfo(mem);
        }
        long memUsed = Math.max(0L, mem.totalMem - mem.availMem);
        int memPct = percent(memUsed, mem.totalMem);
        DiagnosticSnapshot.Severity memSev = mem.lowMemory || memPct >= 90
                ? DiagnosticSnapshot.Severity.CRITICAL
                : (memPct >= 78 ? DiagnosticSnapshot.Severity.WARN : DiagnosticSnapshot.Severity.OK);

        StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
        long storageTotal = fs.getTotalBytes();
        long storageAvail = fs.getAvailableBytes();
        long storageUsed = Math.max(0L, storageTotal - storageAvail);
        int storagePct = percent(storageUsed, storageTotal);
        DiagnosticSnapshot.Severity storageSev = storagePct >= 92
                ? DiagnosticSnapshot.Severity.CRITICAL
                : (storagePct >= 80 ? DiagnosticSnapshot.Severity.WARN : DiagnosticSnapshot.Severity.OK);

        Intent bat = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        boolean batPresent = bat != null;
        int batPct = 0;
        String batStatus = "Unavailable";
        String batPlugged = "Unplugged";
        String batHealth = "Unknown";
        int batVoltage = 0;
        String batTech = "Unknown";
        boolean hasTemp = false;
        double tempC = 0.0;
        DiagnosticSnapshot.Severity thermalSev = DiagnosticSnapshot.Severity.OK;

        if (bat != null) {
            int level = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = bat.getIntExtra(BatteryManager.EXTRA_SCALE, 0);
            if (level >= 0 && scale > 0) {
                batPct = percent(level, scale);
            }
            batStatus = batteryStatus(bat);
            batPlugged = batteryPlugged(bat);
            batHealth = batteryHealth(bat);
            batVoltage = Math.max(0, bat.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0));
            String tech = bat.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY);
            if (tech != null && !tech.trim().isEmpty()) {
                batTech = tech;
            }
            int rawTemp = bat.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
            if (rawTemp != Integer.MIN_VALUE) {
                hasTemp = true;
                tempC = rawTemp / 10.0;
                if (tempC >= 45.0) {
                    thermalSev = DiagnosticSnapshot.Severity.CRITICAL;
                } else if (tempC >= 39.0) {
                    thermalSev = DiagnosticSnapshot.Severity.WARN;
                }
            }
        }

        String socInfo = "API < 31";
        if (Build.VERSION.SDK_INT >= 31) {
            socInfo = (Build.SOC_MANUFACTURER + " " + Build.SOC_MODEL).trim();
        }

        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        String displayInfo = dm.widthPixels + " × " + dm.heightPixels + " px (" + dm.densityDpi + " dpi)";

        SensorManager sm = (SensorManager) ctx.getSystemService(Context.SENSOR_SERVICE);
        int sensorCount = sm != null ? sm.getSensorList(Sensor.TYPE_ALL).size() : 0;

        List<SecurityAuditor.AuditCheck> checks = SecurityAuditor.run(ctx);

        return new DiagnosticSnapshot(
                memUsed,
                mem.totalMem,
                memPct,
                mem.lowMemory,
                memSev,
                storageUsed,
                storageTotal,
                storageAvail,
                storagePct,
                storageSev,
                batPresent,
                batPct,
                batStatus,
                batPlugged,
                batHealth,
                batVoltage,
                batTech,
                hasTemp,
                tempC,
                thermalSev,
                Build.MANUFACTURER,
                Build.MODEL,
                Build.BRAND,
                Build.VERSION.RELEASE,
                Build.VERSION.SDK_INT,
                Build.VERSION.SECURITY_PATCH,
                Build.TYPE,
                Build.TAGS,
                String.join(", ", Build.SUPPORTED_ABIS),
                Runtime.getRuntime().availableProcessors(),
                SystemClock.elapsedRealtime() / 60000L,
                socInfo,
                displayInfo,
                sensorCount,
                checks,
                System.currentTimeMillis()
        );
    }

    static String formatGiB(long bytes) {
        return String.format(Locale.US, "%.1f GiB", bytes / 1073741824.0);
    }

    static String formatUptime(long minutes) {
        long days = minutes / 1440L;
        long hours = (minutes % 1440L) / 60L;
        long mins = minutes % 60L;
        if (days > 0) {
            return String.format(Locale.US, "%dd %dh %dm", days, hours, mins);
        }
        if (hours > 0) {
            return String.format(Locale.US, "%dh %dm", hours, mins);
        }
        return String.format(Locale.US, "%dm", mins);
    }

    private static int percent(long used, long total) {
        return total > 0 ? (int) Math.max(0, Math.min(100, Math.round(100.0 * used / total))) : 0;
    }

    private static String batteryStatus(Intent b) {
        int s = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        switch (s) {
            case BatteryManager.BATTERY_STATUS_CHARGING:
                return "Charging";
            case BatteryManager.BATTERY_STATUS_DISCHARGING:
                return "Discharging";
            case BatteryManager.BATTERY_STATUS_FULL:
                return "Full";
            case BatteryManager.BATTERY_STATUS_NOT_CHARGING:
                return "Not charging";
            default:
                return "Unknown";
        }
    }

    private static String batteryPlugged(Intent b) {
        int p = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        switch (p) {
            case BatteryManager.BATTERY_PLUGGED_AC:
                return "AC";
            case BatteryManager.BATTERY_PLUGGED_USB:
                return "USB";
            case BatteryManager.BATTERY_PLUGGED_WIRELESS:
                return "Wireless";
            default:
                return "Battery";
        }
    }

    private static String batteryHealth(Intent b) {
        int h = b.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN);
        switch (h) {
            case BatteryManager.BATTERY_HEALTH_GOOD:
                return "Good";
            case BatteryManager.BATTERY_HEALTH_OVERHEAT:
                return "Overheat";
            case BatteryManager.BATTERY_HEALTH_DEAD:
                return "Dead";
            case BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE:
                return "Over voltage";
            case BatteryManager.BATTERY_HEALTH_COLD:
                return "Cold";
            default:
                return "Unknown";
        }
    }
}
