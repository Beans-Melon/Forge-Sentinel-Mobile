package com.codelinecore.forgesentinel;

import android.app.KeyguardManager;
import android.app.admin.DevicePolicyManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Build;
import android.provider.Settings;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Read-only local security posture checks using standard Android APIs (no special permissions).
 */
final class SecurityAuditor {
    enum Status {
        PASS, WARN, INFO
    }

    static final class AuditCheck {
        final String title;
        final String value;
        final String detail;
        final Status status;

        AuditCheck(String title, String value, String detail, Status status) {
            this.title = title;
            this.value = value;
            this.detail = detail;
            this.status = status;
        }
    }

    private SecurityAuditor() {}

    static List<AuditCheck> run(Context ctx) {
        List<AuditCheck> checks = new ArrayList<>();
        checks.add(checkScreenLock(ctx));
        checks.add(checkEncryption(ctx));
        checks.add(checkAdb(ctx));
        checks.add(checkDeveloperOptions(ctx));
        checks.add(checkBuildSigning());
        checks.add(checkSecurityPatch());
        checks.add(checkAppDebuggable(ctx));
        return checks;
    }

    private static AuditCheck checkScreenLock(Context ctx) {
        KeyguardManager km = (KeyguardManager) ctx.getSystemService(Context.KEYGUARD_SERVICE);
        if (km == null) {
            return new AuditCheck("Screen lock", "Unavailable", "Keyguard service not accessible.", Status.INFO);
        }
        boolean secure = km.isDeviceSecure();
        return new AuditCheck(
                "Screen lock",
                secure ? "Protected (PIN/Pattern/Biometric)" : "Not set",
                secure
                        ? "Device requires authentication before unlocking."
                        : "Enable a PIN, password, or biometric lock in Android Security settings.",
                secure ? Status.PASS : Status.WARN
        );
    }

    private static AuditCheck checkEncryption(Context ctx) {
        DevicePolicyManager dpm = (DevicePolicyManager) ctx.getSystemService(Context.DEVICE_POLICY_SERVICE);
        if (dpm == null) {
            return new AuditCheck("Storage encryption", "Unavailable", "Device policy service not accessible.", Status.INFO);
        }
        int status = dpm.getStorageEncryptionStatus();
        switch (status) {
            case DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE:
            case DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE_PER_USER:
                return new AuditCheck(
                        "Storage encryption",
                        "Active",
                        "Device user data partition is encrypted by Android.",
                        Status.PASS
                );
            case DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE_DEFAULT_KEY:
                return new AuditCheck(
                        "Storage encryption",
                        "Active (default key)",
                        "Encrypted with default key; set a screen lock to strengthen key protection.",
                        Status.WARN
                );
            case DevicePolicyManager.ENCRYPTION_STATUS_INACTIVE:
                return new AuditCheck(
                        "Storage encryption",
                        "Inactive",
                        "Storage encryption is reported inactive.",
                        Status.WARN
                );
            default:
                return new AuditCheck(
                        "Storage encryption",
                        "Unknown / Unsupported",
                        "OS did not report an active encryption state.",
                        Status.INFO
                );
        }
    }

    private static AuditCheck checkAdb(Context ctx) {
        ContentResolver cr = ctx.getContentResolver();
        int adb = Settings.Global.getInt(cr, Settings.Global.ADB_ENABLED, 0);
        boolean enabled = adb == 1;
        return new AuditCheck(
                "USB debugging (ADB)",
                enabled ? "Enabled" : "Disabled",
                enabled
                        ? "ADB is active. Disable USB debugging when not actively developing or testing."
                        : "USB debugging is turned off.",
                enabled ? Status.WARN : Status.PASS
        );
    }

    private static AuditCheck checkDeveloperOptions(Context ctx) {
        ContentResolver cr = ctx.getContentResolver();
        int dev = Settings.Global.getInt(cr, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0);
        boolean enabled = dev == 1;
        return new AuditCheck(
                "Developer options",
                enabled ? "Enabled" : "Disabled",
                enabled
                        ? "Developer options menu is unlocked on this device."
                        : "Developer options are hidden/disabled.",
                enabled ? Status.INFO : Status.PASS
        );
    }

    private static AuditCheck checkBuildSigning() {
        String tags = Build.TAGS != null ? Build.TAGS : "";
        boolean releaseKeys = tags.contains("release-keys");
        return new AuditCheck(
                "OS build signature",
                tags.isEmpty() ? "Unknown" : tags,
                releaseKeys
                        ? "System image is signed with production release-keys."
                        : "Non-release build tags detected (" + tags + ").",
                releaseKeys ? Status.PASS : Status.WARN
        );
    }

    private static AuditCheck checkSecurityPatch() {
        String patch = Build.VERSION.SECURITY_PATCH;
        if (patch == null || patch.trim().isEmpty()) {
            return new AuditCheck("Android security patch", "Unknown", "Patch date not reported.", Status.INFO);
        }
        try {
            SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            Date patchDate = sdf.parse(patch);
            if (patchDate != null) {
                long ageDays = TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - patchDate.getTime());
                if (ageDays > 180) {
                    return new AuditCheck(
                            "Android security patch",
                            patch + " (" + ageDays + "d old)",
                            "Security patch is over 6 months old; check System Update if available.",
                            Status.WARN
                    );
                }
                return new AuditCheck(
                        "Android security patch",
                        patch,
                        "Security patch level is within 180 days of the device clock.",
                        Status.PASS
                );
            }
        } catch (ParseException ignored) {
            // Fall back to INFO if vendor uses a non-standard date string.
        }
        return new AuditCheck("Android security patch", patch, "Reported by OS.", Status.INFO);
    }

    private static AuditCheck checkAppDebuggable(Context ctx) {
        boolean debuggable = (ctx.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        return new AuditCheck(
                "App build mode",
                debuggable ? "Debug build" : "Release build",
                debuggable
                        ? "This APK is a debug test build (not for production distribution)."
                        : "Compiled as a non-debuggable release build.",
                Status.INFO
        );
    }
}
