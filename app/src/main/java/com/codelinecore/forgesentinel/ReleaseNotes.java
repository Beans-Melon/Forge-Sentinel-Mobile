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
            new Release(80, "0.80", List.of(
                    new Change("Fixed", "Torrent files and magnets use libtorrent’s asynchronous queue again, with native start errors shown in FS Download.")
            )),
            new Release(79, "0.79", List.of(
                    new Change("Improved", "FS Torrent uses higher peer limits and adds public trackers after confirming a torrent is public."),
                    new Change("Improved", "Transfers continue through an Android foreground notification and save verified files after downloading.")
            )),
            new Release(78, "0.78", List.of(
                    new Change("Fixed", "FS Browser keeps the webpage directly below the panel and expands the page as the panel hides on scroll.")
            )),
            new Release(77, "0.77", List.of(
                    new Change("Fixed", "Restored the sharp, resize-aware FS Calendar widget and the calendar panel in the All-in-One Hub."),
                    new Change("Improved", "Magnet downloads can fetch pieces out of order. FS Download shows up to 32 progress segments based on the pieces verified by the torrent engine."),
                    new Change("Fixed", "FS Tube uses the installed app identity for embedded playback, accepts pasted YouTube video links, and offers a retry when search is unavailable.")
            )),
            new Release(76, "0.76", List.of(
                    new Change("Fixed", "FS Download torrent crash & window redirect when starting a .torrent download — eliminated UI-thread libtorrent4j JNI calls, replaced transient Alert TorrentHandle references with Sha1Hash background polling, validated .torrent bytes in pure Java before loading via cached TorrentInfo(File), and enabled legacy jniLibs packaging for libjlibtorrent.so."),
                    new Change("Improved", "Starting a .torrent URL in FS Download now fetches metadata and launches the torrent swarm directly in-app without kicking you out to Android's external Save File picker.")
            )),
            new Release(75, "0.75", List.of(
                    new Change("Added", "Double-tap the lower left or lower right half of the Hub widget to switch panels."),
                    new Change("Added", "The Hub has a swipeable view and a Bible tab. FS Bible is also available as a standalone daily verse widget."),
                    new Change("Fixed", "Quick Note keeps Save and Cancel above the keyboard."),
                    new Change("Fixed", "FS Browser resizes websites as its toolbar moves and supports browser-powered sign-in pop-outs.")
            )),
            new Release(74, "0.74", List.of(
                    new Change("Fixed", "FS Calendar and the Hub calendar now render crisp text and circular date badges at each widget size."),
                    new Change("Improved", "Expanded widgets show more event rows, and the shortest Hub layouts show an event summary.")
            )),
            new Release(73, "0.73", List.of(
                    new Change("Fixed", "FS Calendar Widget 'Can't show content' error at maximum / full-screen widget sizes — switched to SizeMode.Single, reduced Binder IPC bitmap footprint to <720 KB, and removed redundant per-cell PendingIntents."),
                    new Change("Added", "Applied the full-height spanning FS Calendar Month Grid format (with continuous multi-day event bars, full-color emojis, ‹ / › month arrows, Today reset, and + Quick-Add pill) to the Calendar tab of the FS All-in-One Hub Widget.")
            )),
            new Release(72, "0.72", List.of(
                    new Change("Improved", "Full-height FS Calendar Month View & Home Screen Widget redesign matching Material Dark Obsidian style: crisp hairline 5/6-week grid (S S M T W T F), Today circular highlight, continuous multi-day spanning event bars with full-color emojis, and stacked color-coded daily event pills."),
                    new Change("Added", "Interactive < / > month navigation arrows, 1-tap Today reset on month title, rounded + Quick-Add pill, and per-day tap deep-linking directly on the FS Calendar Home Screen Widget."),
                    new Change("Fixed", "External Google Calendar all-day multi-day events now map accurately in UTC so leave and flight spans never drift by +1 day in UTC+3.")
            )),
            new Release(71, "0.71", List.of(
                    new Change("Added", "Google Calendar–style 6×7 Month Grid on FS Calendar widget with orange Today highlight, cyan event dots, and next-event countdown footer."),
                    new Change("Added", "FS All-in-One Hub Widget combining FS Calendar, FS Budgeting, and FS Notebook in one switchable widget with side-switch arrows, tappable tabs, and customizable widget order under Widget Settings."),
                    new Change("Added", "FS Browser Language Settings (20 languages) and automatic foreign-page Auto-Translate with a 1-tap Original toggle pill."),
                    new Change("Added", "Custom Home Page Wallpaper in FS Browser (⚙ Settings → Choose Wallpaper / Clear Wallpaper) with adjustable Dark Overlay (15%–90%) and frosted glass cards.")
            )),
            new Release(70, "0.70", List.of(
                    new Change("Improved", "FS Browser full chrome overhaul: single ☰ Menu toggle for bookmarks/FS TUBE/AI/Downloads, compact roll-up Quick Access drawer, customizable Top Panel Offset (0–80 dp) & Bottom Panel Offset (0–120 dp) under ⚙ Settings, smooth roll-up on scroll down, and double-tap screen to smoothly roll the top bar back out."),
                    new Change("Fixed", "Holy Bible Samsung Ultra edge-to-edge button clearance — extended top and bottom bars cleanly past system status/gesture bars with smooth auto-rolling hide on scroll down and reveal on scroll up."),
                    new Change("Added", "Adjustable Widget Background Transparency (0% Glass → 100% Solid) for all widget types — FS Budgeting, FS Notebook, and FS Calendar — under Tools → Privacy, Security & System → Widget Style."),
                    new Change("Added", "FS Uninstaller Auto-Tap Accessibility Service — true 1-click hands-free batch uninstall on Stock Android, Pixel, Samsung One UI, and MIUI with zero ADB, zero root, and zero external helper apps."),
                    new Change("Improved", "Removed all Shizuku dependencies and providers for a cleaner, self-contained Forge Sentinel Mobile build; added strict per-app state guard, first-time Accessibility onboarding, live progress bar, and single completion notification.")
            )),
            new Release(69, "0.69", List.of(
                    new Change("Added", "Full app-wide Shizuku Engine Hub (Tools → Privacy, Security & System → Shizuku Hub) with live UID/API telemetry, 1-tap Wireless Debugging & Shizuku setup buttons, and 1-tap authorization."),
                    new Change("Improved", "Automatic Shizuku activation on batch uninstall — if Shizuku is stopped or awaiting permission, FS Uninstaller opens/authorizes Shizuku automatically and resumes your silent batch uninstall the moment you return.")
            )),
            new Release(68, "0.68", List.of(
                    new Change("Added", "True 1-click Silent Batch Uninstall in FS Uninstaller powered by dedicated ShizukuManager — removed the intermediate confirmation dialog completely."),
                    new Change("Added", "Live Shizuku status pill (Active / Permission Needed / Not Running) with 1-tap authorization, inline real-time batch progress bar, live list updates, and a single expandable completion notification.")
            )),
            new Release(67, "0.67", List.of(
                    new Change("Improved", "Full Forge Sentinel Brand UI Overhaul across the entire app and widgets — Void Obsidian (#0B0D10), Carbon Slate (#14181F), Graphite Steel (#1E242E), Hairline Alloy (#2A313D), Titanium White (#F5F7FA), Brushed Silver (#94A3B8), and Forge Orange (#FF6200) with refined 16dp cards and elevated 4-tier button hierarchy."),
                    new Change("Added", "FS Budgeting & FS Notebook widget instant Quick-Add overlays — tap + Add or + Note right from your home screen to save transactions or pinned notes directly over your wallpaper without opening the main app."),
                    new Change("Fixed", "FS Budgeting widget Reveal / Hide button now updates Glance state reliably with its own dedicated tap target (no parent click interception)."),
                    new Change("Added", "FS Uninstaller single-confirmation Silent Batch Uninstall via Shizuku — remove multiple selected apps with one prompt and zero per-app OS popups."),
                    new Change("Added", "Complete in-app What’s New release notes history for all recent versions.")
            )),
            new Release(66, "0.66", List.of(
                    new Change("Added", "FS Tube Children’s Screentime Timer (⏱ Timer) with 5m–60m presets and custom minutes that halts playback and completely closes the app at 00:00."),
                    new Change("Added", "FS Budgeting widget Balance Privacy Lock / Reveal toggle — balances default to XXXXX.XX until unlocked with a tap."),
                    new Change("Added", "Metals Calc → Installments → FS Budgeting pipeline: register monthly EMI plans (all months + down payment) starting on any chosen day/month directly into Budgeting."),
                    new Change("Improved", "Renamed all home screen widgets by function (FS Notebook — Notes & Reminders, FS Budgeting — Monthly Spending, FS Calendar — Schedule & Flights) with descriptions.")
            )),
            new Release(65, "0.65", List.of(
                    new Change("Added", "Rebuilt FS Calendar with swipeable Month view (inline Day Agenda Drawer), 3D/5D/7D Week timeline, precision Day view (Daily Command Header & free-time gaps), and Agenda view."),
                    new Change("Added", "Direct Android Share-Sheet (ACTION_SEND) screenshot import for monthly rosters and bookings/tickets, Natural Language Quick-Add, two-way Google Calendar sync, Offline Pass Vault, and 2x2 / 4x2 Glance widgets."),
                    new Change("Improved", "Reorganized Overview and Tools: removed the crowded rail under Boost and grouped all Forge Sentinel apps into 5 categorized cards inside Tools.")
            )),
            new Release(64, "0.64", List.of(
                    new Change("Added", "Initial FS Calendar suite with ML Kit OCR scanner, IATA flag tagging, dual-timezone layover clocks, standby activation, and Glance home screen widgets."),
                    new Change("Fixed", "Samsung One UI tablet black-circle launcher icon — replaced with transparent adaptive foreground, monochrome icon, full mipmap densities, and crisp notification status icons.")
            )),
            new Release(62, "0.62", List.of(
                    new Change("Improved", "FS Budgeting full functional audit: Android 11+ safe Bank SMS scanning, custom categories, monthly budget limits, CSV export, and real-time widget sync.")
            )),
            new Release(61, "0.61", List.of(
                    new Change("Added", "FS Budgeting with Compose UI, automatic Bank SMS transaction parser, Room storage, and Jetpack Glance monthly spending widget."),
                    new Change("Added", "FS Notebook with reminders, automated email dispatch (SMTP & Gmail API), two-way Calendar sync, and Glance widgets.")
            )),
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
