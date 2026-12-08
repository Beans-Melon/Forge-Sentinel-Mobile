package com.codelinecore.forgesentinel;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Complete In-App Shizuku Integration & Setup Hub for Forge Sentinel Mobile.
 * Shows live Shizuku status (UID/API), 3-step Wireless Debugging setup controls,
 * 1-tap authorization, and unlocked privileged capabilities across the app.
 */
final class ShizukuHubDialog {

    private ShizukuHubDialog() {}

    static void show(Activity activity) {
        ShizukuManager mgr = ShizukuManager.getInstance(activity);
        mgr.ensureInitialized();

        ScrollView scroll = new ScrollView(activity);
        LinearLayout root = UiTheme.vertical(activity);
        root.setBackgroundColor(UiTheme.BG);
        int pad = UiTheme.dp(activity, 16);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);

        // Header + Live Status Badge
        LinearLayout hdr = UiTheme.horizontal(activity);
        hdr.addView(UiTheme.brandIcon(activity, 26));
        LinearLayout tCol = UiTheme.vertical(activity);
        tCol.setPadding(UiTheme.dp(activity, 8), 0, UiTheme.dp(activity, 8), 0);
        tCol.addView(UiTheme.text(activity, "SHIZUKU ENGINE HUB", 15, UiTheme.TEXT_PRIMARY, true));
        tCol.addView(UiTheme.text(activity, "ADB SHELL PRIVILEGED BRIDGE • NO ROOT", 9, UiTheme.TEXT_MUTED, true));
        hdr.addView(tCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView statusBadge = UiTheme.badge(activity, "CHECKING", UiTheme.TEXT_MUTED);
        hdr.addView(statusBadge);
        UiTheme.add(activity, root, hdr, 12);

        // Live Status Card
        LinearLayout statusCard = UiTheme.card(activity);
        TextView statusDesc = UiTheme.text(activity, "", 12, UiTheme.TEXT_PRIMARY, false);
        UiTheme.add(activity, statusCard, statusDesc, 8);
        TextView metaTv = UiTheme.text(activity, "", 11, UiTheme.TEXT_MUTED, false);
        UiTheme.add(activity, statusCard, metaTv, 0);
        UiTheme.add(activity, root, statusCard, 10);

        // 3-Step Guided Setup Card
        LinearLayout setupCard = UiTheme.card(activity);
        UiTheme.add(activity, setupCard, UiTheme.sectionTitle(activity, "SETUP & ACTIVATION"), 8);
        UiTheme.add(activity, setupCard, UiTheme.text(activity,
                "1. Install Shizuku  →  2. Enable Wireless Debugging & tap Start in Shizuku  →  3. Authorize Forge Sentinel.",
                11, UiTheme.TEXT_MUTED, false), 10);

        UiTheme.add(activity, setupCard, UiTheme.row2(activity,
                UiTheme.secondaryButton(activity, mgr.isShizukuInstalled() ? "Open Shizuku" : "Install Shizuku", () -> mgr.openShizukuApp(activity)),
                UiTheme.secondaryButton(activity, "Wireless Debug", () -> mgr.openDeveloperOptions(activity))), 8);

        UiTheme.add(activity, setupCard,
                UiTheme.primaryButton(activity, "Authorize Forge Sentinel (1-Tap)", () -> mgr.requestPermission(activity)), 0);
        UiTheme.add(activity, root, setupCard, 10);

        // Unlocked Capabilities Card
        LinearLayout capCard = UiTheme.card(activity);
        UiTheme.add(activity, capCard, UiTheme.sectionTitle(activity, "INTEGRATED SENTINEL MODULES"), 6);
        UiTheme.add(activity, capCard, UiTheme.text(activity,
                "• FS Uninstaller — 1-click silent batch uninstall (zero OS popups)\n"
                        + "• Overview Boost — Deep system cache trim & background stop\n"
                        + "• Charge Sentinel — Hardware pass-through charging bridge",
                12, UiTheme.TEXT_PRIMARY, false), 0);
        UiTheme.add(activity, root, capCard, 4);

        ShizukuManager.StatusListener listener = status -> {
            switch (status) {
                case ACTIVE:
                    UiTheme.updateBadge(activity, statusBadge, "ACTIVE", UiTheme.GREEN);
                    statusDesc.setText("Shizuku is running and authorized. Forge Sentinel has silent ADB-shell privileges.");
                    metaTv.setText("UID: " + mgr.getShizukuUid() + " (Shell)  •  API v" + mgr.getShizukuVersion()
                            + (mgr.isSilentReady() ? "  •  UserService Bound" : "  •  Binding…"));
                    break;
                case PERMISSION_NEEDED:
                    UiTheme.updateBadge(activity, statusBadge, "AUTH NEEDED", UiTheme.AMBER);
                    statusDesc.setText("Shizuku service is running! Tap 'Authorize Forge Sentinel' below to grant permission.");
                    metaTv.setText("1-tap authorization enables silent batch uninstall immediately.");
                    break;
                case NOT_RUNNING:
                    UiTheme.updateBadge(activity, statusBadge, "NOT RUNNING", UiTheme.TEXT_MUTED);
                    statusDesc.setText("Shizuku is installed but stopped. Open Wireless Debugging, then open Shizuku and tap Start.");
                    metaTv.setText("No PC or root required — uses Android Wireless Debugging.");
                    break;
                default:
                    UiTheme.updateBadge(activity, statusBadge, "NOT INSTALLED", UiTheme.RED);
                    statusDesc.setText("Install the Shizuku service app to unlock 1-click silent batch uninstallation and deep system controls.");
                    metaTv.setText("Tap 'Install Shizuku' above to get it from Play Store or GitHub.");
                    break;
            }
        };

        mgr.addListener(listener);

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setView(scroll)
                .setPositiveButton("Done", null)
                .create();
        dialog.setOnDismissListener(d -> mgr.removeListener(listener));
        dialog.show();
    }
}
