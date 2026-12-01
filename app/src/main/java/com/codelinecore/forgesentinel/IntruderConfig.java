package com.codelinecore.forgesentinel;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Persists Lockwatch-style intruder guard settings, biometric app lock, failed attempt counter,
 * and local evidence storage.
 */
final class IntruderConfig {
    private static final String PREFS = "fs_intruder_guard";

    private IntruderConfig() {}

    static ComponentName adminComponent(Context ctx) {
        return new ComponentName(ctx, IntruderAdminReceiver.class);
    }

    static boolean isDeviceAdminActive(Context ctx) {
        DevicePolicyManager dpm = (DevicePolicyManager) ctx.getSystemService(Context.DEVICE_POLICY_SERVICE);
        return dpm != null && dpm.isAdminActive(adminComponent(ctx));
    }

    static boolean isGuardEnabled(Context ctx) {
        return prefs(ctx).getBoolean("guard_enabled", true);
    }

    static void setGuardEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean("guard_enabled", enabled).apply();
    }

    static boolean isBiometricLockEnabled(Context ctx) {
        return prefs(ctx).getBoolean("biometric_lock", false);
    }

    static void setBiometricLockEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean("biometric_lock", enabled).apply();
    }

    static int getThreshold(Context ctx) {
        return prefs(ctx).getInt("wrong_threshold", 3);
    }

    static void setThreshold(Context ctx, int threshold) {
        prefs(ctx).edit().putInt("wrong_threshold", Math.max(1, Math.min(10, threshold))).apply();
    }

    static int getFailedAttempts(Context ctx) {
        return prefs(ctx).getInt("failed_attempts", 0);
    }

    static int incrementFailedAttempts(Context ctx) {
        int next = getFailedAttempts(ctx) + 1;
        prefs(ctx).edit().putInt("failed_attempts", next).apply();
        return next;
    }

    static void resetFailedAttempts(Context ctx) {
        prefs(ctx).edit().putInt("failed_attempts", 0).apply();
    }

    static String getAlertWebhookUrl(Context ctx) {
        return prefs(ctx).getString("alert_webhook_url", "");
    }

    static void setAlertWebhookUrl(Context ctx, String url) {
        prefs(ctx).edit().putString("alert_webhook_url", url != null ? url.trim() : "").apply();
    }

    static String getAlertEmail(Context ctx) {
        return prefs(ctx).getString("alert_email", "");
    }

    static String getSmtpHost(Context ctx) {
        return prefs(ctx).getString("smtp_host", "smtp.gmail.com");
    }

    static int getSmtpPort(Context ctx) {
        return prefs(ctx).getInt("smtp_port", 465);
    }

    static String getSmtpUser(Context ctx) {
        return prefs(ctx).getString("smtp_user", "");
    }

    static String getSmtpPassword(Context ctx) {
        return prefs(ctx).getString("smtp_pass", "");
    }

    static void setEmailConfig(Context ctx, String alertEmail, String smtpHost, int smtpPort, String smtpUser, String smtpPass) {
        prefs(ctx).edit()
                .putString("alert_email", alertEmail != null ? alertEmail.trim() : "")
                .putString("smtp_host", smtpHost != null && !smtpHost.trim().isEmpty() ? smtpHost.trim() : "smtp.gmail.com")
                .putInt("smtp_port", smtpPort > 0 ? smtpPort : 465)
                .putString("smtp_user", smtpUser != null ? smtpUser.trim() : "")
                .putString("smtp_pass", smtpPass != null ? smtpPass : "")
                .apply();
    }

    static String getEmergencyPassword(Context ctx) {
        return prefs(ctx).getString("emergency_password", "");
    }

    static void setEmergencyPassword(Context ctx, String pass) {
        prefs(ctx).edit().putString("emergency_password", pass != null ? pass.trim() : "").apply();
    }

    static String getRecoveryPhone(Context ctx) {
        return prefs(ctx).getString("recovery_phone", "");
    }

    static void setRecoveryPhone(Context ctx, String phone) {
        prefs(ctx).edit().putString("recovery_phone", phone != null ? phone.trim() : "").apply();
    }

    static boolean isSetupCompleted(Context ctx) {
        return prefs(ctx).getBoolean("setup_completed", false);
    }

    static void setSetupCompleted(Context ctx, boolean done) {
        prefs(ctx).edit().putBoolean("setup_completed", done).apply();
    }

    static boolean isLockdownActive(Context ctx) {
        return prefs(ctx).getBoolean("lockdown_active", false);
    }

    static void setLockdownActive(Context ctx, boolean active) {
        prefs(ctx).edit().putBoolean("lockdown_active", active).apply();
    }

    static boolean isSimWatchEnabled(Context ctx) {
        return prefs(ctx).getBoolean("sim_watch", false);
    }

    static void setSimWatchEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean("sim_watch", enabled).apply();
        if (enabled) {
            prefs(ctx).edit().putString("sim_sig", currentSimSignature(ctx)).apply();
        }
    }

    static String getSavedSimSignature(Context ctx) {
        return prefs(ctx).getString("sim_sig", "");
    }

    static String currentSimSignature(Context ctx) {
        try {
            android.telephony.TelephonyManager tm =
                    (android.telephony.TelephonyManager) ctx.getSystemService(Context.TELEPHONY_SERVICE);
            if (tm == null) return "";
            return (tm.getSimOperator() + "|" + tm.getSimOperatorName() + "|" + tm.getSimCountryIso()).trim();
        } catch (Exception e) {
            return "";
        }
    }

    static File evidenceDir(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "intruder_evidence");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    static List<File> listEvidenceFolders(Context ctx) {
        File[] dirs = evidenceDir(ctx).listFiles(File::isDirectory);
        if (dirs == null || dirs.length == 0) return Collections.emptyList();
        List<File> list = Arrays.asList(dirs);
        list.sort((a, b) -> b.getName().compareTo(a.getName()));
        return list;
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
