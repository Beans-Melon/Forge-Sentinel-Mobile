package com.codelinecore.forgesentinel;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Formats a human-readable diagnostic & security report for clipboard copy or sharing.
 */
final class ReportFormatter {
    private ReportFormatter() {}

    static String format(DiagnosticSnapshot s, String appVersion) {
        StringBuilder sb = new StringBuilder();
        String ts = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date(s.timestampMs));
        sb.append("Forge Sentinel Mobile ").append(appVersion).append(" — Diagnostic Report\n");
        sb.append("Generated: ").append(ts).append("\n\n");

        sb.append("[Device Overview]\n");
        sb.append("Memory: ").append(DiagnosticsReader.formatGiB(s.memUsedBytes))
                .append(" / ").append(DiagnosticsReader.formatGiB(s.memTotalBytes))
                .append(" (").append(s.memPercent).append("%)")
                .append(s.lowMemory ? " [LOW MEMORY]" : "").append("\n");
        sb.append("Internal Storage: ").append(DiagnosticsReader.formatGiB(s.storageUsedBytes))
                .append(" / ").append(DiagnosticsReader.formatGiB(s.storageTotalBytes))
                .append(" (").append(s.storagePercent).append("%, ")
                .append(DiagnosticsReader.formatGiB(s.storageAvailBytes)).append(" free)\n");
        if (s.batteryPresent) {
            sb.append("Battery: ").append(s.batteryPercent).append("% · ").append(s.batteryStatus)
                    .append(" (").append(s.batteryPlugged).append("), Health: ").append(s.batteryHealth)
                    .append(", Voltage: ").append(s.batteryVoltageMv).append(" mV\n");
        } else {
            sb.append("Battery: Unavailable\n");
        }
        sb.append("Battery Temp: ")
                .append(s.hasTemperature ? String.format(Locale.US, "%.1f °C", s.batteryTempC) : "Unavailable")
                .append("\n\n");

        sb.append("[Security Audit]\n");
        for (SecurityAuditor.AuditCheck c : s.securityChecks) {
            sb.append("- ").append(c.title).append(": ").append(c.value)
                    .append(" [").append(c.status.name()).append("]\n");
        }
        sb.append("\n[Hardware & OS]\n");
        sb.append("Device: ").append(s.manufacturer).append(" ").append(s.model)
                .append(" (").append(s.brand).append(")\n");
        sb.append("Android: ").append(s.androidVersion).append(" (API ").append(s.apiLevel).append(")\n");
        sb.append("Security Patch: ").append(s.securityPatch).append("\n");
        sb.append("SoC: ").append(s.socInfo).append("\n");
        sb.append("ABIs: ").append(s.abis).append("\n");
        sb.append("Processors: ").append(s.processors).append("\n");
        sb.append("Display: ").append(s.displayInfo).append("\n");
        sb.append("Sensors: ").append(s.sensorCount).append("\n");
        sb.append("Uptime: ").append(DiagnosticsReader.formatUptime(s.uptimeMinutes)).append("\n");
        return sb.toString();
    }
}
