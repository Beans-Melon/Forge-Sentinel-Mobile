package com.codelinecore.forgesentinel;

import java.util.List;

/**
 * Immutable point-in-time snapshot of local device diagnostics and security posture.
 */
final class DiagnosticSnapshot {
    enum Severity {
        OK, WARN, CRITICAL
    }

    final long memUsedBytes;
    final long memTotalBytes;
    final int memPercent;
    final boolean lowMemory;
    final Severity memSeverity;

    final long storageUsedBytes;
    final long storageTotalBytes;
    final long storageAvailBytes;
    final int storagePercent;
    final Severity storageSeverity;

    final boolean batteryPresent;
    final int batteryPercent;
    final String batteryStatus;
    final String batteryPlugged;
    final String batteryHealth;
    final int batteryVoltageMv;
    final String batteryTechnology;
    final boolean hasTemperature;
    final double batteryTempC;
    final Severity thermalSeverity;

    final String manufacturer;
    final String model;
    final String brand;
    final String androidVersion;
    final int apiLevel;
    final String securityPatch;
    final String buildType;
    final String buildTags;
    final String abis;
    final int processors;
    final long uptimeMinutes;
    final String socInfo;
    final String displayInfo;
    final int sensorCount;

    final List<SecurityAuditor.AuditCheck> securityChecks;
    final long timestampMs;

    DiagnosticSnapshot(
            long memUsedBytes,
            long memTotalBytes,
            int memPercent,
            boolean lowMemory,
            Severity memSeverity,
            long storageUsedBytes,
            long storageTotalBytes,
            long storageAvailBytes,
            int storagePercent,
            Severity storageSeverity,
            boolean batteryPresent,
            int batteryPercent,
            String batteryStatus,
            String batteryPlugged,
            String batteryHealth,
            int batteryVoltageMv,
            String batteryTechnology,
            boolean hasTemperature,
            double batteryTempC,
            Severity thermalSeverity,
            String manufacturer,
            String model,
            String brand,
            String androidVersion,
            int apiLevel,
            String securityPatch,
            String buildType,
            String buildTags,
            String abis,
            int processors,
            long uptimeMinutes,
            String socInfo,
            String displayInfo,
            int sensorCount,
            List<SecurityAuditor.AuditCheck> securityChecks,
            long timestampMs
    ) {
        this.memUsedBytes = memUsedBytes;
        this.memTotalBytes = memTotalBytes;
        this.memPercent = memPercent;
        this.lowMemory = lowMemory;
        this.memSeverity = memSeverity;
        this.storageUsedBytes = storageUsedBytes;
        this.storageTotalBytes = storageTotalBytes;
        this.storageAvailBytes = storageAvailBytes;
        this.storagePercent = storagePercent;
        this.storageSeverity = storageSeverity;
        this.batteryPresent = batteryPresent;
        this.batteryPercent = batteryPercent;
        this.batteryStatus = batteryStatus;
        this.batteryPlugged = batteryPlugged;
        this.batteryHealth = batteryHealth;
        this.batteryVoltageMv = batteryVoltageMv;
        this.batteryTechnology = batteryTechnology;
        this.hasTemperature = hasTemperature;
        this.batteryTempC = batteryTempC;
        this.thermalSeverity = thermalSeverity;
        this.manufacturer = manufacturer;
        this.model = model;
        this.brand = brand;
        this.androidVersion = androidVersion;
        this.apiLevel = apiLevel;
        this.securityPatch = securityPatch;
        this.buildType = buildType;
        this.buildTags = buildTags;
        this.abis = abis;
        this.processors = processors;
        this.uptimeMinutes = uptimeMinutes;
        this.socInfo = socInfo;
        this.displayInfo = displayInfo;
        this.sensorCount = sensorCount;
        this.securityChecks = securityChecks;
        this.timestampMs = timestampMs;
    }
}
