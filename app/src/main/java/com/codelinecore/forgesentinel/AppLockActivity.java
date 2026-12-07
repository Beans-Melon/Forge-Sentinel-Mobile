package com.codelinecore.forgesentinel;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.AppOpsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Bundle;
import android.os.Process;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * FS App Locker — AppLock Pro-inspired per-app locker manager:
 * PIN + Biometrics, Usage Access & Overlay permissions, Relock policy,
 * Fake-Crash decoy cover, Intruder selfie watch, and searchable app lock list.
 */
public class AppLockActivity extends Activity {

    private static final List<String> RECOMMENDED_KEYWORDS = Arrays.asList(
            "whatsapp", "telegram", "messenger", "instagram", "facebook", "gmail", "mail",
            "photos", "gallery", "bank", "pay", "wallet", "gcash", "maya", "settings", "vending"
    );

    private static final class AppRow {
        final String pkg;
        final String label;
        final boolean isSystem;

        AppRow(String pkg, String label, boolean isSystem) {
            this.pkg = pkg;
            this.label = label;
            this.isSystem = isSystem;
        }
    }

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final List<AppRow> allApps = new ArrayList<>();
    private String searchQuery = "";

    private TextView statusBadge;
    private TextView permStatusText;
    private Button toggleMasterBtn;
    private Button relockBtn;
    private LinearLayout appsContainer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(UiTheme.BG);
        getWindow().setNavigationBarColor(UiTheme.BG);

        buildUi();
        loadInstalledApps();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshHeaderState();
    }

    private void buildUi() {
        LinearLayout root = UiTheme.vertical(this);
        root.setBackgroundColor(UiTheme.BG);
        UiTheme.insetRoot(root, 14, 10, 14);

        // Top Bar
        LinearLayout topBar = UiTheme.horizontal(this);
        topBar.addView(UiTheme.compactButton(this, "← Back", this::finish));
        topBar.addView(UiTheme.brandIcon(this, 24));
        TextView title = UiTheme.text(this, " FS App Locker", 17, UiTheme.TEXT_PRIMARY, true);
        topBar.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        statusBadge = UiTheme.badge(this, "OFF", UiTheme.TEXT_MUTED);
        topBar.addView(statusBadge);
        UiTheme.add(this, root, topBar, 2);
        root.addView(UiTheme.divider(this));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout body = UiTheme.vertical(this);

        // Permissions & Protection Card
        LinearLayout ctrlCard = UiTheme.card(this);
        UiTheme.add(this, ctrlCard, UiTheme.text(this, "APP LOCKER CONTROL", 11, UiTheme.TEXT_MUTED, true), 6);
        permStatusText = UiTheme.text(this, "Checking permissions…", 12, UiTheme.TEXT_PRIMARY, false);
        UiTheme.add(this, ctrlCard, permStatusText, 8);

        UiTheme.add(this, ctrlCard, UiTheme.row2(this,
                UiTheme.compactButton(this, "Usage Access Settings", () -> openSafeSetting(Settings.ACTION_USAGE_ACCESS_SETTINGS)),
                UiTheme.compactButton(this, "Overlay Settings", this::openOverlaySettings)), 8);

        toggleMasterBtn = UiTheme.primaryButton(this, "Enable FS App Locker", this::toggleMasterLock);
        UiTheme.add(this, ctrlCard, toggleMasterBtn, 8);

        relockBtn = UiTheme.compactButton(this, "Relock: " + AppLockConfig.getRelockMode(this).label, this::cycleRelockMode);
        UiTheme.add(this, ctrlCard, UiTheme.row2(this,
                UiTheme.compactButton(this, "Set / Change PIN", this::showSetPinDialog),
                relockBtn), 8);

        CheckBox bioCb = makeCheck("Unlock with Biometrics / Device PIN",
                AppLockConfig.isBiometricEnabled(this),
                c -> AppLockConfig.setBiometricEnabled(this, c));
        CheckBox fakeCb = makeCheck("Fake Crash Decoy (long-press Close to unlock)",
                AppLockConfig.isFakeCrashEnabled(this),
                c -> AppLockConfig.setFakeCrashEnabled(this, c));
        CheckBox intruderCb = makeCheck("Intruder Selfie Watch on 3 wrong PINs",
                AppLockConfig.isIntruderWatchEnabled(this),
                c -> AppLockConfig.setIntruderWatchEnabled(this, c));
        UiTheme.add(this, ctrlCard, bioCb, 2);
        UiTheme.add(this, ctrlCard, fakeCb, 2);
        UiTheme.add(this, ctrlCard, intruderCb, 0);
        UiTheme.add(this, body, ctrlCard, 10);

        // App Protection List Card
        LinearLayout listCard = UiTheme.card(this);
        UiTheme.add(this, listCard, UiTheme.text(this, "PROTECTED APPS", 11, UiTheme.TEXT_MUTED, true), 6);
        UiTheme.add(this, listCard, UiTheme.secondaryButton(this, "Protect Recommended Apps (Social, Mail, Settings)", this::protectRecommended), 8);

        EditText searchInput = new EditText(this);
        searchInput.setHint("Search installed apps…");
        searchInput.setTextColor(UiTheme.TEXT_PRIMARY);
        searchInput.setHintTextColor(UiTheme.TEXT_MUTED);
        searchInput.setTextSize(13);
        searchInput.setSingleLine(true);
        searchInput.setPadding(UiTheme.dp(this, 10), UiTheme.dp(this, 8), UiTheme.dp(this, 10), UiTheme.dp(this, 8));
        searchInput.setBackground(UiTheme.outlinedRounded(UiTheme.CARD_ALT, UiTheme.BORDER, 10, this));
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery = s != null ? s.toString().trim().toLowerCase(Locale.US) : "";
                renderApps();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        UiTheme.add(this, listCard, searchInput, 8);

        appsContainer = UiTheme.vertical(this);
        UiTheme.add(this, listCard, appsContainer, 0);
        UiTheme.add(this, body, listCard, 10);

        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
    }

    private CheckBox makeCheck(String label, boolean initial, java.util.function.Consumer<Boolean> onChange) {
        CheckBox cb = new CheckBox(this);
        cb.setText(label);
        cb.setTextColor(UiTheme.TEXT_PRIMARY);
        cb.setTextSize(12);
        cb.setButtonTintList(ColorStateList.valueOf(UiTheme.ORANGE));
        cb.setChecked(initial);
        cb.setOnCheckedChangeListener((v, checked) -> onChange.accept(checked));
        return cb;
    }

    private void refreshHeaderState() {
        boolean hasUsage = hasUsageStatsPermission();
        boolean hasOverlay = Settings.canDrawOverlays(this);
        boolean enabled = AppLockConfig.isEnabled(this);
        int lockedCount = AppLockConfig.getLockedPackages(this).size();

        permStatusText.setText("Usage Access: " + (hasUsage ? "GRANTED" : "REQUIRED")
                + "  ·  Overlay: " + (hasOverlay ? "GRANTED" : "OPTIONAL")
                + "\nPIN: " + (AppLockConfig.hasPin(this) ? "Configured" : "Not set")
                + "  ·  Locked apps: " + lockedCount);

        UiTheme.updateBadge(this, statusBadge, enabled ? "ACTIVE" : "OFF", enabled ? UiTheme.GREEN : UiTheme.TEXT_MUTED);
        toggleMasterBtn.setText(enabled ? "Disable FS App Locker" : "Enable FS App Locker");

        if (enabled && hasUsage && !AppLockService.running) {
            try {
                startForegroundService(new Intent(this, AppLockService.class));
            } catch (Exception ignored) {}
        }
    }

    private void toggleMasterLock() {
        if (!AppLockConfig.isEnabled(this)) {
            if (!AppLockConfig.hasPin(this)) {
                Toast.makeText(this, "Set a PIN first", Toast.LENGTH_SHORT).show();
                showSetPinDialog();
                return;
            }
            if (!hasUsageStatsPermission()) {
                Toast.makeText(this, "Grant Usage Access first", Toast.LENGTH_LONG).show();
                openSafeSetting(Settings.ACTION_USAGE_ACCESS_SETTINGS);
                return;
            }
            AppLockConfig.setEnabled(this, true);
            startForegroundService(new Intent(this, AppLockService.class));
        } else {
            AppLockConfig.setEnabled(this, false);
            Intent stop = new Intent(this, AppLockService.class);
            stop.setAction(AppLockService.ACTION_STOP);
            startService(stop);
        }
        refreshHeaderState();
    }

    private void cycleRelockMode() {
        AppLockConfig.RelockMode[] all = AppLockConfig.RelockMode.values();
        AppLockConfig.RelockMode cur = AppLockConfig.getRelockMode(this);
        AppLockConfig.RelockMode next = all[(cur.ordinal() + 1) % all.length];
        AppLockConfig.setRelockMode(this, next);
        relockBtn.setText("Relock: " + next.label);
    }

    private void showSetPinDialog() {
        EditText input = new EditText(this);
        input.setHint("4–8 digit PIN");
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        new AlertDialog.Builder(this)
                .setTitle("Set FS App Locker PIN")
                .setView(input)
                .setPositiveButton("Save PIN", (d, w) -> {
                    String p = input.getText().toString().trim();
                    if (p.length() < 4) {
                        Toast.makeText(this, "PIN must be at least 4 digits", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    AppLockConfig.setPin(this, p);
                    Toast.makeText(this, "App Locker PIN saved", Toast.LENGTH_SHORT).show();
                    refreshHeaderState();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void protectRecommended() {
        int added = 0;
        for (AppRow app : allApps) {
            String low = (app.pkg + " " + app.label).toLowerCase(Locale.US);
            for (String kw : RECOMMENDED_KEYWORDS) {
                if (low.contains(kw)) {
                    AppLockConfig.setPackageLocked(this, app.pkg, true);
                    added++;
                    break;
                }
            }
        }
        Toast.makeText(this, "Protected " + added + " recommended app(s)", Toast.LENGTH_SHORT).show();
        refreshHeaderState();
        renderApps();
    }

    private void loadInstalledApps() {
        executor.execute(() -> {
            PackageManager pm = getPackageManager();
            List<ApplicationInfo> apps = pm.getInstalledApplications(0);
            String self = getPackageName();
            List<AppRow> rows = new ArrayList<>();
            for (ApplicationInfo ai : apps) {
                if (self.equals(ai.packageName)) continue;
                if (pm.getLaunchIntentForPackage(ai.packageName) == null
                        && !"com.android.settings".equals(ai.packageName)) continue;
                CharSequence cs = pm.getApplicationLabel(ai);
                String label = cs != null ? cs.toString() : ai.packageName;
                boolean sys = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                rows.add(new AppRow(ai.packageName, label, sys));
            }
            rows.sort((a, b) -> {
                boolean la = AppLockConfig.isPackageLocked(this, a.pkg);
                boolean lb = AppLockConfig.isPackageLocked(this, b.pkg);
                if (la != lb) return la ? -1 : 1;
                return a.label.compareToIgnoreCase(b.label);
            });
            runOnUiThread(() -> {
                allApps.clear();
                allApps.addAll(rows);
                renderApps();
            });
        });
    }

    private void renderApps() {
        appsContainer.removeAllViews();
        Set<String> locked = AppLockConfig.getLockedPackages(this);
        int shown = 0;
        for (AppRow app : allApps) {
            if (!searchQuery.isEmpty()
                    && !app.label.toLowerCase(Locale.US).contains(searchQuery)
                    && !app.pkg.toLowerCase(Locale.US).contains(searchQuery)) {
                continue;
            }
            if (shown++ >= 120) break;

            boolean isLocked = locked.contains(app.pkg);
            LinearLayout row = UiTheme.card(this);
            if (isLocked) {
                row.setBackground(UiTheme.outlinedRounded(UiTheme.SELECTION, UiTheme.ORANGE, 12, this));
            }
            LinearLayout hdr = UiTheme.horizontal(this);
            hdr.addView(UiTheme.badge(this, isLocked ? "LOCKED" : "OPEN", isLocked ? UiTheme.ORANGE : UiTheme.TEXT_MUTED));
            TextView tv = UiTheme.text(this, "  " + app.label, 13, UiTheme.TEXT_PRIMARY, true);
            hdr.addView(tv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            UiTheme.add(this, row, hdr, 2);
            UiTheme.add(this, row, UiTheme.text(this, app.pkg, 10, UiTheme.TEXT_MUTED, false), 0);

            row.setOnClickListener(v -> {
                AppLockConfig.setPackageLocked(this, app.pkg, !isLocked);
                refreshHeaderState();
                renderApps();
            });
            UiTheme.add(this, appsContainer, row, 5);
        }
    }

    private boolean hasUsageStatsPermission() {
        try {
            AppOpsManager appOps = (AppOpsManager) getSystemService(Context.APP_OPS_SERVICE);
            int mode = appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) {
            return false;
        }
    }

    private void openOverlaySettings() {
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception e) {
            openSafeSetting(Settings.ACTION_MANAGE_OVERLAY_PERMISSION);
        }
    }

    private void openSafeSetting(String action) {
        try {
            startActivity(new Intent(action));
        } catch (Exception e) {
            Toast.makeText(this, "Cannot open settings screen", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }
}
