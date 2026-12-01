package com.codelinecore.forgesentinel;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Set;

/**
 * Persists linked cloud destination, selected backup categories, and incremental transfer state.
 */
final class BackupConfig {
    enum DestinationType {
        NONE, SAF_TREE, WEBDAV
    }

    enum Category {
        PHOTOS("Photos"),
        VIDEOS("Videos"),
        CONTACTS("Contacts"),
        DOCUMENTS("Documents"),
        AUDIO("Audio");

        final String label;

        Category(String label) {
            this.label = label;
        }
    }

    private static final String PREFS = "fs_backup_config";
    private static final String LEDGER_PREFS = "fs_backup_ledger";

    private BackupConfig() {}

    static DestinationType getDestinationType(Context ctx) {
        String raw = prefs(ctx).getString("dest_type", DestinationType.NONE.name());
        try {
            return DestinationType.valueOf(raw);
        } catch (IllegalArgumentException e) {
            return DestinationType.NONE;
        }
    }

    static void setSafTree(Context ctx, String treeUri, String displayLabel) {
        prefs(ctx).edit()
                .putString("dest_type", DestinationType.SAF_TREE.name())
                .putString("saf_uri", treeUri)
                .putString("saf_label", displayLabel)
                .apply();
    }

    static void setWebDav(Context ctx, String url, String user, String token) {
        prefs(ctx).edit()
                .putString("dest_type", DestinationType.WEBDAV.name())
                .putString("webdav_url", url)
                .putString("webdav_user", user)
                .putString("webdav_token", token)
                .apply();
    }

    static void clearDestination(Context ctx) {
        prefs(ctx).edit()
                .putString("dest_type", DestinationType.NONE.name())
                .remove("saf_uri")
                .remove("saf_label")
                .remove("webdav_url")
                .remove("webdav_user")
                .remove("webdav_token")
                .apply();
    }

    static String getSafUri(Context ctx) {
        return prefs(ctx).getString("saf_uri", "");
    }

    static String getSafLabel(Context ctx) {
        return prefs(ctx).getString("saf_label", "Linked Cloud Folder");
    }

    static String getWebDavUrl(Context ctx) {
        return prefs(ctx).getString("webdav_url", "");
    }

    static String getWebDavUser(Context ctx) {
        return prefs(ctx).getString("webdav_user", "");
    }

    static String getWebDavToken(Context ctx) {
        return prefs(ctx).getString("webdav_token", "");
    }

    static boolean isCategoryEnabled(Context ctx, Category cat) {
        return prefs(ctx).getBoolean("cat_" + cat.name(), true);
    }

    static void setCategoryEnabled(Context ctx, Category cat, boolean enabled) {
        prefs(ctx).edit().putBoolean("cat_" + cat.name(), enabled).apply();
    }

    static boolean isAutoTransferEnabled(Context ctx) {
        return prefs(ctx).getBoolean("auto_transfer_on_open", false);
    }

    static void setAutoTransferEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean("auto_transfer_on_open", enabled).apply();
    }

    static void recordLastBackup(Context ctx, String summary) {
        prefs(ctx).edit()
                .putLong("last_backup_ms", System.currentTimeMillis())
                .putString("last_backup_summary", summary)
                .apply();
    }

    static long getLastBackupMs(Context ctx) {
        return prefs(ctx).getLong("last_backup_ms", 0L);
    }

    static String getLastBackupSummary(Context ctx) {
        return prefs(ctx).getString("last_backup_summary", "No backups run yet.");
    }

    static boolean isAlreadyTransferred(Context ctx, String signature) {
        Set<String> set = ledger(ctx).getStringSet("transferred", null);
        return set != null && set.contains(signature);
    }

    static void markTransferred(Context ctx, String signature) {
        SharedPreferences lp = ledger(ctx);
        Set<String> existing = lp.getStringSet("transferred", null);
        Set<String> updated = existing != null ? new HashSet<>(existing) : new HashSet<>();
        updated.add(signature);
        lp.edit().putStringSet("transferred", updated).apply();
    }

    static void clearLedger(Context ctx) {
        ledger(ctx).edit().clear().apply();
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static SharedPreferences ledger(Context ctx) {
        return ctx.getSharedPreferences(LEDGER_PREFS, Context.MODE_PRIVATE);
    }
}
