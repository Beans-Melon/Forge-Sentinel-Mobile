package com.codelinecore.forgesentinel;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import java.util.List;

final class ReleaseNotes {
    private record Change(String category, String description) {}
    private record Release(long versionCode, String versionName, List<Change> changes) {}

    // Add each shipped version here so upgrades that skip releases show the intervening changes.
    private static final List<Release> HISTORY = List.of(
            new Release(42, "0.42", List.of(
                    new Change("Added", "Save and reopen bookmarks in FS Browser."),
                    new Change("Restored", "Forge Sentinel Search and animated segmented download progress."),
                    new Change("Improved", "Pause and resume segmented downloads and retry interrupted ranges.")
            )),
            new Release(41, "0.41", List.of(
                    new Change("Added", "FS TUBE in FS Browser with video search, playback, a saved library, and Continue watching."),
                    new Change("Added", "WebBrain AI Companion with local page tools and optional chat through a configured HTTPS model."),
                    new Change("Added", "What’s New? opens after updating. Find the release history anytime in Tools."),
                    new Change("Improved", "Windows Forge Sentinel v0.98 branding across the console, browser, downloads, file manager, media player, and dialogs."),
                    new Change("Improved", "Console navigation stays visible while you scroll, with clearer tab selection and larger touch targets."),
                    new Change("Fixed", "Magnet links pasted into the FS Browser address bar now open Downloads.")
            ))
    );

    private ReleaseNotes() {}

    static void showAfterUpdate(Activity activity, Runnable afterDismiss) {
        PackageInfo installed = packageInfo(activity);
        SharedPreferences preferences = activity.getSharedPreferences("release_notes", Activity.MODE_PRIVATE);
        long previous = preferences.getLong("last_acknowledged_version", -1);
        if (installed == null || installed.getLongVersionCode() <= previous) {
            if (afterDismiss != null) afterDismiss.run();
            return;
        }
        long version = installed.getLongVersionCode();
        long fromVersion = previous < 0 ? version - 1 : previous;
        show(activity, installed.versionName, fromVersion, version, () -> {
            preferences.edit().putLong("last_acknowledged_version", version).apply();
            if (afterDismiss != null) afterDismiss.run();
        });
    }

    static void showHistory(Activity activity) {
        PackageInfo installed = packageInfo(activity);
        if (installed != null) {
            show(activity, installed.versionName, -1, installed.getLongVersionCode(), null);
        }
    }

    private static PackageInfo packageInfo(Activity activity) {
        try {
            return activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0);
        } catch (PackageManager.NameNotFoundException unavailable) {
            return null;
        }
    }

    private static void show(Activity activity, String versionName, long previous, long latest,
                             Runnable acknowledge) {
        ScrollView scroll = new ScrollView(activity);
        LinearLayout content = UiTheme.vertical(activity);
        int padding = UiTheme.dp(activity, 16);
        content.setPadding(padding, 0, padding, padding);
        scroll.addView(content);

        LinearLayout header = UiTheme.horizontal(activity);
        header.addView(UiTheme.brandIcon(activity, 30));
        header.addView(UiTheme.text(activity, "Forge Sentinel Mobile  v" + versionName,
                16, UiTheme.TEXT_PRIMARY, true), new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        UiTheme.add(activity, content, header, 12);

        boolean hasCurrentNotes = HISTORY.stream().anyMatch(release -> release.versionCode() == latest);
        if (!hasCurrentNotes) {
            UiTheme.add(activity, content, UiTheme.text(activity,
                    "Release notes for this build are unavailable.", 14, UiTheme.TEXT_MUTED, false), 10);
        }
        for (Release release : HISTORY) {
            if (release.versionCode() <= previous || release.versionCode() > latest) continue;
            LinearLayout card = UiTheme.card(activity);
            UiTheme.add(activity, card, UiTheme.sectionTitle(activity, "v" + release.versionName()), 10);
            for (Change change : release.changes()) {
                UiTheme.add(activity, card, UiTheme.text(activity, change.category(),
                        13, UiTheme.ORANGE, true), 3);
                UiTheme.add(activity, card, UiTheme.text(activity, change.description(),
                        14, UiTheme.TEXT_PRIMARY, false), 10);
            }
            UiTheme.add(activity, content, card, 10);
        }

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("What’s New?")
                .setView(scroll)
                .setPositiveButton("Done", (window, which) -> {
                    if (acknowledge != null) acknowledge.run();
                })
                .create();
        dialog.setOnCancelListener(window -> {
            if (acknowledge != null) acknowledge.run();
        });
        dialog.show();
    }
}
