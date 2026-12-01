package com.codelinecore.forgesentinel;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Inspects installed packages using PackageManager to surface bloatware candidates,
 * user-installed apps, and disabled packages without root access.
 */
final class AppInspector {
    enum Category {
        BLOATWARE, USER_APPS, DISABLED
    }

    static final class AppEntry {
        final String label;
        final String packageName;
        final boolean systemApp;
        final boolean updatedSystemApp;
        final boolean enabled;
        final boolean canUninstall;
        final String bloatReason;

        AppEntry(
                String label,
                String packageName,
                boolean systemApp,
                boolean updatedSystemApp,
                boolean enabled,
                boolean canUninstall,
                String bloatReason
        ) {
            this.label = label;
            this.packageName = packageName;
            this.systemApp = systemApp;
            this.updatedSystemApp = updatedSystemApp;
            this.enabled = enabled;
            this.canUninstall = canUninstall;
            this.bloatReason = bloatReason;
        }

        boolean isBloatware() {
            return bloatReason != null;
        }
    }

    static final class ScanResult {
        final List<AppEntry> bloatware;
        final List<AppEntry> userApps;
        final List<AppEntry> disabledApps;
        final int totalScanned;

        ScanResult(List<AppEntry> bloatware, List<AppEntry> userApps, List<AppEntry> disabledApps, int totalScanned) {
            this.bloatware = bloatware;
            this.userApps = userApps;
            this.disabledApps = disabledApps;
            this.totalScanned = totalScanned;
        }
    }

    private static final class BloatRule {
        final String prefix;
        final String reason;

        BloatRule(String prefix, String reason) {
            this.prefix = prefix;
            this.reason = reason;
        }
    }

    private static final BloatRule[] BLOAT_RULES = new BloatRule[]{
            new BloatRule("com.facebook.system", "Preloaded Meta/Facebook installer service"),
            new BloatRule("com.facebook.appmanager", "Preloaded Meta/Facebook app manager"),
            new BloatRule("com.facebook.services", "Preloaded Meta/Facebook background service"),
            new BloatRule("com.facebook.katana", "Preloaded social app"),
            new BloatRule("com.instagram.android", "Preloaded social app"),
            new BloatRule("com.zhiliaoapp.musically", "Preloaded social video app"),
            new BloatRule("com.ss.android.ugc.trill", "Preloaded social video app"),
            new BloatRule("com.ironsource.", "Preloaded ad/app-discovery service (ironSource)"),
            new BloatRule("com.aura.oobe.", "Preloaded app-recommendation service (Aura)"),
            new BloatRule("com.dti.", "Preloaded app-installer service (Digital Turbine)"),
            new BloatRule("com.LogiaGroup.", "Preloaded carrier app-installer"),
            new BloatRule("com.miui.analytics", "OEM analytics/telemetry package"),
            new BloatRule("com.miui.msa.global", "OEM system ad service (MSA)"),
            new BloatRule("com.xiaomi.mipicks", "OEM third-party app store"),
            new BloatRule("com.xiaomi.glgm", "OEM preloaded game center"),
            new BloatRule("com.samsung.android.bixby.", "OEM assistant preload"),
            new BloatRule("com.samsung.android.app.spage", "OEM feed/news panel preload"),
            new BloatRule("com.samsung.android.game.", "OEM game launcher/service preload"),
            new BloatRule("com.samsung.android.arzone", "OEM AR preload"),
            new BloatRule("com.samsung.sree", "OEM partner preload"),
            new BloatRule("com.heytap.market", "OEM third-party app store"),
            new BloatRule("com.heytap.browser", "OEM preloaded browser"),
            new BloatRule("com.oppo.market", "OEM third-party app store"),
            new BloatRule("com.vivo.appstore", "OEM third-party app store"),
            new BloatRule("com.verizon.", "Carrier preloaded app"),
            new BloatRule("com.vzw.", "Carrier preloaded app"),
            new BloatRule("com.att.", "Carrier preloaded app"),
            new BloatRule("com.tmobile.", "Carrier preloaded app"),
            new BloatRule("com.sprint.", "Carrier preloaded app"),
            new BloatRule("com.microsoft.appmanager", "Preloaded companion service"),
            new BloatRule("com.netflix.partner.activation", "Preloaded partner activation stub"),
            new BloatRule("com.spotify.music", "Preloaded media app"),
            new BloatRule("com.amazon.mShop.", "Preloaded shopping app"),
            new BloatRule("com.amazon.appmanager", "Preloaded Amazon app manager")
    };

    private AppInspector() {}

    static ScanResult scan(Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        String selfPkg = ctx.getPackageName();
        List<ApplicationInfo> installed = pm.getInstalledApplications(PackageManager.GET_META_DATA);

        List<AppEntry> bloatware = new ArrayList<>();
        List<AppEntry> userApps = new ArrayList<>();
        List<AppEntry> disabledApps = new ArrayList<>();

        for (ApplicationInfo ai : installed) {
            if (selfPkg.equals(ai.packageName)) {
                continue;
            }
            boolean isSystem = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            boolean isUpdatedSystem = (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
            boolean enabled = ai.enabled;
            boolean canUninstall = !isSystem || isUpdatedSystem;

            CharSequence rawLabel = pm.getApplicationLabel(ai);
            String label = rawLabel != null ? rawLabel.toString().trim() : ai.packageName;
            if (label.isEmpty()) {
                label = ai.packageName;
            }

            String bloatReason = classifyBloatware(ai.packageName, isSystem);
            AppEntry entry = new AppEntry(
                    label,
                    ai.packageName,
                    isSystem,
                    isUpdatedSystem,
                    enabled,
                    canUninstall,
                    bloatReason
            );

            if (bloatReason != null) {
                bloatware.add(entry);
            }
            if (!isSystem) {
                userApps.add(entry);
            }
            if (!enabled) {
                disabledApps.add(entry);
            }
        }

        Comparator<AppEntry> byStateThenName = (a, b) -> {
            if (a.enabled != b.enabled) {
                return a.enabled ? -1 : 1;
            }
            return a.label.compareToIgnoreCase(b.label);
        };

        Collections.sort(bloatware, byStateThenName);
        Collections.sort(userApps, byStateThenName);
        Collections.sort(disabledApps, (a, b) -> a.label.compareToIgnoreCase(b.label));

        return new ScanResult(bloatware, userApps, disabledApps, installed.size());
    }

    private static String classifyBloatware(String packageName, boolean isSystem) {
        String lower = packageName.toLowerCase(Locale.US);
        for (BloatRule rule : BLOAT_RULES) {
            if (lower.startsWith(rule.prefix.toLowerCase(Locale.US))) {
                if (isSystem || lower.contains("facebook") || lower.contains("ironsource")
                        || lower.contains("aura") || lower.contains("dti") || lower.contains("analytics")
                        || lower.contains("msa") || lower.contains("verizon") || lower.contains("att.")
                        || lower.contains("tmobile")) {
                    return rule.reason;
                }
            }
        }
        return null;
    }
}
