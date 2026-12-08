package com.codelinecore.forgesentinel;

import android.Manifest;
import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.admin.DevicePolicyManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.SeekBar;
import android.widget.Toast;

import rikka.shizuku.Shizuku;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Main tabbed dashboard for Forge Sentinel Mobile.
 */
public class MainActivity extends Activity {
    public static final String EXTRA_OPEN_NOTEBOOK_COMPOSER = "open_notebook_composer";
    public static final String EXTRA_OPEN_BUDGET = "open_budget";
    public static final String EXTRA_OPEN_BUDGET_ADD = "open_budget_add";
    public static final String EXTRA_OPEN_FS_CALENDAR = "open_fs_calendar";
    private String appVersion = "v0.21";
    private static final long POLL_INTERVAL_MS = 5000L;
    private static final int REQ_BATCH_UNINSTALL = 4201;
    private static final int REQ_PICK_CLOUD_TREE = 4202;
    private static final int REQ_BACKUP_PERMISSIONS = 4203;
    private static final int REQ_INSTALL_UNKNOWN_SOURCES = 4204;
    private static final int REQ_HASH_FILE = 4205;
    private static final int REQ_PICK_IMAGES_FOR_PDF = 4206;
    private static final int REQ_CREATE_IMAGE_PDF = 4207;
    private static final int REQ_OPEN_TEXT_EDITOR = 4208;
    private static final int REQ_CREATE_TEXT_PDF = 4209;
    private static final int REQ_NOTIF_PERMISSION = 4210;
    private static final int REQ_DEVICE_ADMIN = 4211;
    private static final int REQ_INTRUDER_PERMISSIONS = 4212;
    private static final int REQ_STARTUP_PERMISSIONS = 4213;

    private enum Tab {
        OVERVIEW, OPTIMIZE, BACKUP, TOOLS, SECURITY, HARDWARE
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService backupExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService updateExecutor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean backupCancelFlag = new AtomicBoolean(false);
    private boolean backupRunning;
    private boolean updateBusy;
    private UpdateManager.ReleaseInfo availableRelease;
    private Uri pendingInstallApkUri;
    private TextView csHudText;
    private TextView csModeBadge;
    private TextView csStatusText;
    private Button csAuthBtn;
    private final List<Uri> pendingPdfImages = new ArrayList<>();
    private String pendingPdfText = "";
    private boolean active;
    private Tab currentTab = Tab.OVERVIEW;
    private AppInspector.Category currentAppCategory = AppInspector.Category.BLOATWARE;
    private DiagnosticSnapshot latestSnapshot;
    private AppInspector.ScanResult latestAppScan;
    private final Set<String> selectedPackages = new HashSet<>();
    private final Queue<String> uninstallQueue = new ArrayDeque<>();
    private int batchTotal;

    private Button tabOverviewBtn;
    private Button tabOptimizeBtn;
    private Button tabBackupBtn;
    private Button tabToolsBtn;
    private Button tabSecurityBtn;
    private Button tabHardwareBtn;

    private LinearLayout overviewPane;
    private LinearLayout optimizePane;
    private LinearLayout backupPane;
    private LinearLayout toolsPane;
    private LinearLayout securityPane;
    private LinearLayout hardwarePane;

    // Optimize views
    private TextView optimizeRamSummary;
    private TextView optimizeRamBadge;
    private Button filterBloatBtn;
    private Button filterUserBtn;
    private Button filterDisabledBtn;
    private Button selectAllAppsBtn;
    private Button clearAppsBtn;
    private Button batchUninstallBtn;
    private LinearLayout appListContainer;

    // Overview views
    private TextView memValue;
    private TextView memBadge;
    private ProgressBar memBar;
    private TextView storageValue;
    private TextView storageBadge;
    private ProgressBar storageBar;
    private TextView batteryValue;
    private TextView batteryBadge;
    private ProgressBar batteryBar;
    private TextView thermalValue;
    private TextView thermalBadge;
    private TextView updateBadge;
    private TextView updateStatusText;
    private SegmentProgressView updateSegmentBar;
    private Button updateActionBtn;
    private ValueAnimator updateShineAnimator;
    private TextView bgServiceBadge;
    private TextView bgServiceStatusText;
    private Button bgServiceToggleBtn;
    private TextView statusText;

    // Backup views
    private TextView backupDestBadge;
    private TextView backupDestText;
    private TextView backupStatusText;
    private ProgressBar backupProgressBar;
    private Button unlinkCloudBtn;
    private Button startBackupBtn;
    private Button cancelBackupBtn;

    // Tools views
    private TextView toolsNetworkBody;
    private TextView toolsLatencyText;
    private TextView toolsLargeFilesBody;
    private TextView lanSyncBadge;
    private TextView lanSyncStatus;
    private Button lanSyncToggleBtn;

    // Security views
    private LinearLayout rootContentView;
    private TextView intruderBadge;
    private TextView intruderStatusText;
    private Button intruderAdminBtn;
    private TextView securitySummaryTitle;
    private TextView securitySummaryDetail;
    private TextView securitySummaryBadge;
    private LinearLayout securityChecksContainer;

    // Hardware views
    private TextView hwDeviceBody;
    private TextView hwComputeBody;
    private TextView hwBatteryBody;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (active) {
                refresh();
                android.os.PowerManager pm = (android.os.PowerManager) getSystemService(Context.POWER_SERVICE);
                long delay = (pm != null && pm.isPowerSaveMode()) ? (POLL_INTERVAL_MS * 2) : POLL_INTERVAL_MS;
                handler.postDelayed(this, delay);
            }
        }
    };

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleWidgetDeepLink(intent);
    }

    private void handleWidgetDeepLink(Intent intent) {
        if (intent == null) return;
        if (intent.getBooleanExtra(EXTRA_OPEN_NOTEBOOK_COMPOSER, false)) {
            intent.removeExtra(EXTRA_OPEN_NOTEBOOK_COMPOSER);
            Intent nb = new Intent(this, com.codelinecore.forgesentinel.notebook.FsNotebookActivity.class);
            nb.putExtra(com.codelinecore.forgesentinel.notebook.FsNotebookActivity.EXTRA_OPEN_COMPOSER, true);
            startActivity(nb);
        } else if (intent.getBooleanExtra(EXTRA_OPEN_BUDGET, false)
                || intent.getBooleanExtra(EXTRA_OPEN_BUDGET_ADD, false)) {
            boolean openAdd = intent.getBooleanExtra(EXTRA_OPEN_BUDGET_ADD, false);
            intent.removeExtra(EXTRA_OPEN_BUDGET);
            intent.removeExtra(EXTRA_OPEN_BUDGET_ADD);
            Intent bi = new Intent(this, com.codelinecore.forgesentinel.budget.BudgetingActivity.class);
            bi.putExtra(com.codelinecore.forgesentinel.budget.BudgetingActivity.EXTRA_OPEN_ADD, openAdd);
            startActivity(bi);
        } else if (intent.getBooleanExtra(EXTRA_OPEN_FS_CALENDAR, false)) {
            intent.removeExtra(EXTRA_OPEN_FS_CALENDAR);
            startActivity(new Intent(this, com.codelinecore.forgesentinel.fscalendar.ui.calendar.FsCalendarActivity.class));
        }
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            String vn = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            if (vn != null && !vn.trim().isEmpty()) {
                appVersion = "v" + vn.trim();
            }
        } catch (Exception ignored) {}
        getWindow().setStatusBarColor(UiTheme.BG);
        getWindow().setNavigationBarColor(UiTheme.BG);
        ShizukuManager.getInstance(this).ensureInitialized();
        handleWidgetDeepLink(getIntent());

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(UiTheme.BG);

        LinearLayout root = UiTheme.vertical(this);
        rootContentView = root;
        UiTheme.insetRoot(root, 16, 12, 16);

        buildHeader(root);
        buildTabBar(root);
        LinearLayout body = UiTheme.vertical(this);
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);

        overviewPane = UiTheme.vertical(this);
        optimizePane = UiTheme.vertical(this);
        backupPane = UiTheme.vertical(this);
        toolsPane = UiTheme.vertical(this);
        securityPane = UiTheme.vertical(this);
        hardwarePane = UiTheme.vertical(this);

        buildOverviewPane(overviewPane);
        buildOptimizePane(optimizePane);
        buildBackupPane(backupPane);
        buildToolsPane(toolsPane);
        buildSecurityPane(securityPane);
        buildHardwarePane(hardwarePane);

        UiTheme.add(this, body, overviewPane, 8);
        UiTheme.add(this, body, optimizePane, 8);
        UiTheme.add(this, body, backupPane, 8);
        UiTheme.add(this, body, toolsPane, 8);
        UiTheme.add(this, body, securityPane, 8);
        UiTheme.add(this, body, hardwarePane, 8);

        statusText = UiTheme.text(this, "Live readings • Updated while open", 12, UiTheme.TEXT_MUTED, false);
        UiTheme.add(this, body, statusText, 8);
        UiTheme.add(this, body, UiTheme.text(this, "CodeLineCore",
                12, UiTheme.TEXT_MUTED, false), 0);

        selectTab(Tab.OVERVIEW);
        refresh();
        refreshBackupUi();
        refreshBackgroundServiceUi();
        refreshIntruderUi();
        if (!BuildConfig.UPDATE_SMOKE) checkForUpdates(true);
        if (IntruderConfig.isLockdownActive(this)) {
            rootContentView.setVisibility(View.INVISIBLE);
            promptEmergencyPasswordUnlock();
        } else if (IntruderConfig.isBiometricLockEnabled(this)) {
            rootContentView.setVisibility(View.INVISIBLE);
            promptBiometricUnlock(false);
        } else {
            ReleaseNotes.showAfterUpdate(this, this::runStartupSetupIfNeeded);
        }
        if (BackupConfig.isAutoTransferEnabled(this)
                && BackupConfig.getDestinationType(this) != BackupConfig.DestinationType.NONE) {
            startBackupTransfer(true);
        }
    }

    private void buildHeader(LinearLayout root) {
        LinearLayout hdr = UiTheme.horizontal(this);
        hdr.setGravity(android.view.Gravity.CENTER_VERTICAL);

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.fs_icon);
        icon.setBackgroundColor(UiTheme.BG);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(UiTheme.dp(this, 34), UiTheme.dp(this, 34));
        iconLp.rightMargin = UiTheme.dp(this, 10);
        hdr.addView(icon, iconLp);

        LinearLayout titleCol = UiTheme.vertical(this);
        TextView brandTitle = UiTheme.text(this, "FORGE SENTINEL", 16, UiTheme.TEXT_PRIMARY, true);
        brandTitle.setLetterSpacing(0.06f);
        titleCol.addView(brandTitle);
        TextView subTitle = UiTheme.text(this, "MOBILE CONSOLE  ·  " + appVersion.toUpperCase(Locale.US), 10, UiTheme.TEXT_MUTED, true);
        subTitle.setLetterSpacing(0.08f);
        titleCol.addView(subTitle);
        hdr.addView(titleCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button dlBtn = UiTheme.compactButton(this, "Downloads", () -> startActivity(new Intent(this, DownloadManagerActivity.class)));
        hdr.addView(dlBtn);

        UiTheme.add(this, root, hdr, 2);
        root.addView(UiTheme.divider(this));
    }

    private void buildTabBar(LinearLayout root) {
        tabOverviewBtn = createTabButton("Overview", () -> selectTab(Tab.OVERVIEW));
        tabOptimizeBtn = createTabButton("Optimize", () -> selectTab(Tab.OPTIMIZE));
        tabBackupBtn = createTabButton("Backup", () -> selectTab(Tab.BACKUP));
        tabToolsBtn = createTabButton("Tools", () -> selectTab(Tab.TOOLS));
        tabSecurityBtn = createTabButton("Security", () -> selectTab(Tab.SECURITY));
        tabHardwareBtn = createTabButton("Hardware", () -> selectTab(Tab.HARDWARE));

        android.widget.HorizontalScrollView rail = UiTheme.horizontalRail(
                this, tabOverviewBtn, tabOptimizeBtn, tabBackupBtn, tabToolsBtn, tabSecurityBtn, tabHardwareBtn);
        LinearLayout barWrap = UiTheme.vertical(this);
        barWrap.setBackground(UiTheme.outlinedRounded(UiTheme.CARD, UiTheme.BORDER, 16, this));
        int p = UiTheme.dp(this, 6);
        barWrap.setPadding(p, p, p, p);
        barWrap.addView(rail);
        UiTheme.add(this, root, barWrap, 10);
    }

    private Button createTabButton(String label, Runnable onClick) {
        Button b = UiTheme.miniPill(this, label, onClick);
        b.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return b;
    }

    private LinearLayout.LayoutParams tabParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        int m = UiTheme.dp(this, 2);
        lp.setMargins(m, 0, m, 0);
        return lp;
    }

    private void selectTab(Tab tab) {
        currentTab = tab;
        if (overviewPane.getParent() instanceof LinearLayout body
                && body.getParent() instanceof ScrollView scroll) {
            scroll.scrollTo(0, 0);
        }
        overviewPane.setVisibility(tab == Tab.OVERVIEW ? View.VISIBLE : View.GONE);
        optimizePane.setVisibility(tab == Tab.OPTIMIZE ? View.VISIBLE : View.GONE);
        backupPane.setVisibility(tab == Tab.BACKUP ? View.VISIBLE : View.GONE);
        toolsPane.setVisibility(tab == Tab.TOOLS ? View.VISIBLE : View.GONE);
        securityPane.setVisibility(tab == Tab.SECURITY ? View.VISIBLE : View.GONE);
        hardwarePane.setVisibility(tab == Tab.HARDWARE ? View.VISIBLE : View.GONE);

        styleTabButton(tabOverviewBtn, tab == Tab.OVERVIEW);
        styleTabButton(tabOptimizeBtn, tab == Tab.OPTIMIZE);
        styleTabButton(tabBackupBtn, tab == Tab.BACKUP);
        styleTabButton(tabToolsBtn, tab == Tab.TOOLS);
        styleTabButton(tabSecurityBtn, tab == Tab.SECURITY);
        styleTabButton(tabHardwareBtn, tab == Tab.HARDWARE);

        if (tab == Tab.OPTIMIZE && latestAppScan == null) {
            scanAppsAndRender();
        } else if (tab == Tab.TOOLS) {
            refreshToolsNetwork();
        } else if (tab == Tab.SECURITY || tab == Tab.HARDWARE) {
            refresh();
        }
    }

    private void styleTabButton(Button b, boolean selected) {
        UiTheme.styleSelection(b, selected);
    }

    private void buildOverviewPane(LinearLayout pane) {
        // 2x2 Compact Telemetry Grid (all vital metrics visible above the fold)
        memBar = UiTheme.meter(this);
        memBadge = UiTheme.badge(this, "OK", UiTheme.GREEN);
        LinearLayout memTile = createMetricTile("MEMORY", memBadge, memBar);
        memValue = (TextView) memTile.getTag();

        storageBar = UiTheme.meter(this);
        storageBadge = UiTheme.badge(this, "OK", UiTheme.GREEN);
        LinearLayout storageTile = createMetricTile("STORAGE", storageBadge, storageBar);
        storageValue = (TextView) storageTile.getTag();

        UiTheme.add(this, pane, UiTheme.row2(this, memTile, storageTile), 8);

        batteryBar = UiTheme.meter(this);
        batteryBadge = UiTheme.badge(this, "GOOD", UiTheme.GREEN);
        LinearLayout batteryTile = createMetricTile("BATTERY", batteryBadge, batteryBar);
        batteryValue = (TextView) batteryTile.getTag();

        thermalBadge = UiTheme.badge(this, "NORMAL", UiTheme.GREEN);
        LinearLayout thermalTile = createMetricTile("THERMAL", thermalBadge, null);
        thermalValue = (TextView) thermalTile.getTag();

        UiTheme.add(this, pane, UiTheme.row2(this, batteryTile, thermalTile), 10);

        // Strategic Command Dock: Tier-1 Boost CTA
        LinearLayout suiteCard = UiTheme.card(this);
        LinearLayout suiteHdr = UiTheme.horizontal(this);
        suiteHdr.addView(UiTheme.text(this, "FORGE SENTINEL SUITE", 11, UiTheme.TEXT_MUTED, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        suiteHdr.addView(UiTheme.badge(this, "NATIVE", UiTheme.ORANGE));
        UiTheme.add(this, suiteCard, suiteHdr, 6);

        UiTheme.add(this, suiteCard,
                UiTheme.primaryButton(this, "Boost: Clear Background Apps & Notifs", () -> clearBackgroundAndNotifications(true, true)), 0);
        UiTheme.add(this, pane, suiteCard, 8);

        // Collapsible Up/Down Drawer: App Updates
        LinearLayout updateCard = UiTheme.card(this);
        LinearLayout updateHeader = UiTheme.horizontal(this);
        TextView updateTitle = UiTheme.text(this, "APP UPDATES (GITHUB)", 11, UiTheme.TEXT_MUTED, true);
        updateHeader.addView(updateTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        updateBadge = UiTheme.badge(this, appVersion.toUpperCase(Locale.US), UiTheme.TEXT_MUTED);
        LinearLayout.LayoutParams ubLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ubLp.rightMargin = UiTheme.dp(this, 6);
        updateHeader.addView(updateBadge, ubLp);
        TextView updateChev = UiTheme.text(this, "▾", 13, UiTheme.ORANGE, true);
        updateHeader.addView(updateChev);
        UiTheme.add(this, updateCard, updateHeader, 0);

        LinearLayout updateBody = UiTheme.vertical(this);
        updateBody.setVisibility(View.GONE);
        updateBody.setPadding(0, UiTheme.dp(this, 8), 0, 0);
        updateStatusText = UiTheme.text(this, "Repo: " + UpdateManager.getRepo(this), 12, UiTheme.TEXT_PRIMARY, false);
        UiTheme.add(this, updateBody, updateStatusText, 6);
        updateSegmentBar = new SegmentProgressView(this);
        updateSegmentBar.setVisibility(View.GONE);
        UiTheme.add(this, updateBody, updateSegmentBar, 6);
        updateActionBtn = UiTheme.primaryButton(this, "Check for Updates", this::onUpdateButtonClick);
        UiTheme.add(this, updateBody, UiTheme.row2(this,
                updateActionBtn,
                UiTheme.compactButton(this, "Source Settings", this::showUpdateRepoDialog)), 6);
        UiTheme.add(this, updateBody, UiTheme.compactButton(this, "Play Protect Settings", this::openPlayProtectSettings), 0);
        updateCard.addView(updateBody);
        updateHeader.setOnClickListener(v -> {
            boolean show = updateBody.getVisibility() != View.VISIBLE;
            updateBody.setVisibility(show ? View.VISIBLE : View.GONE);
            updateChev.setText(show ? "▴" : "▾");
        });
        UiTheme.add(this, pane, updateCard, 8);

        // Collapsible Up/Down Drawer: Background Monitor Service
        LinearLayout bgCard = UiTheme.card(this);
        LinearLayout bgHeader = UiTheme.horizontal(this);
        TextView bgTitle = UiTheme.text(this, "BACKGROUND MONITOR", 11, UiTheme.TEXT_MUTED, true);
        bgHeader.addView(bgTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        bgServiceBadge = UiTheme.badge(this, "STOPPED", UiTheme.TEXT_MUTED);
        LinearLayout.LayoutParams bgbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bgbLp.rightMargin = UiTheme.dp(this, 6);
        bgHeader.addView(bgServiceBadge, bgbLp);
        TextView bgChev = UiTheme.text(this, "▾", 13, UiTheme.ORANGE, true);
        bgHeader.addView(bgChev);
        UiTheme.add(this, bgCard, bgHeader, 0);

        LinearLayout bgBody = UiTheme.vertical(this);
        bgBody.setVisibility(View.GONE);
        bgBody.setPadding(0, UiTheme.dp(this, 8), 0, 0);
        bgServiceStatusText = UiTheme.text(this, "Keeps live RAM, storage, battery & thermal monitoring active in the background.",
                12, UiTheme.TEXT_PRIMARY, false);
        UiTheme.add(this, bgBody, bgServiceStatusText, 6);
        CheckBox bootCb = new CheckBox(this);
        bootCb.setText("Auto-start on device boot");
        bootCb.setTextColor(UiTheme.TEXT_PRIMARY);
        bootCb.setTextSize(12);
        bootCb.setButtonTintList(ColorStateList.valueOf(UiTheme.ORANGE));
        bootCb.setChecked(SentinelService.isStartOnBootEnabled(this));
        bootCb.setOnCheckedChangeListener((v, checked) -> SentinelService.setStartOnBootEnabled(this, checked));
        UiTheme.add(this, bgBody, bootCb, 6);
        bgServiceToggleBtn = UiTheme.primaryButton(this, "Start background monitor", this::toggleBackgroundService);
        UiTheme.add(this, bgBody, bgServiceToggleBtn, 0);
        bgCard.addView(bgBody);
        bgHeader.setOnClickListener(v -> {
            boolean show = bgBody.getVisibility() != View.VISIBLE;
            bgBody.setVisibility(show ? View.VISIBLE : View.GONE);
            bgChev.setText(show ? "▴" : "▾");
        });
        UiTheme.add(this, pane, bgCard, 8);

        // Collapsible Up/Down Drawer + Roll-to-Side Rail: Quick Actions & Reports
        LinearLayout quickBody = UiTheme.collapsibleCard(
                this, pane, "QUICK ACTIONS & REPORTS", "6", UiTheme.TEXT_MUTED, false, 6);
        UiTheme.add(this, quickBody, UiTheme.horizontalRail(this,
                UiTheme.miniPill(this, "Refresh", this::refresh),
                UiTheme.miniPill(this, "Snapshot", this::showScanDialog),
                UiTheme.miniPill(this, "Copy Report", this::copyReport),
                UiTheme.miniPill(this, "Share Report", this::shareReport),
                UiTheme.miniPill(this, "Storage", () -> openSetting(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)),
                UiTheme.miniPill(this, "Battery", () -> openSetting(Settings.ACTION_BATTERY_SAVER_SETTINGS))), 0);
    }

    private LinearLayout createMetricTile(String label, TextView badge, ProgressBar bar) {
        LinearLayout card = UiTheme.card(this);

        LinearLayout header = UiTheme.horizontal(this);
        TextView title = UiTheme.text(this, label, 10, UiTheme.TEXT_MUTED, true);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        header.addView(title, titleLp);
        header.addView(badge);

        UiTheme.add(this, card, header, 4);
        TextView value = UiTheme.text(this, "—", 14, UiTheme.ORANGE, true);
        value.setMinLines(2);
        value.setMaxLines(2);
        UiTheme.add(this, card, value, 6);
        ProgressBar resolvedBar = bar;
        if (resolvedBar == null) {
            resolvedBar = UiTheme.meter(this);
            resolvedBar.setVisibility(View.INVISIBLE);
        }
        UiTheme.add(this, card, resolvedBar, 0);
        card.setTag(value);
        return card;
    }

    private void buildOptimizePane(LinearLayout pane) {
        UiTheme.add(this, pane, UiTheme.text(this, "Performance & bloatware", 22, UiTheme.TEXT_PRIMARY, true), 10);

        LinearLayout ramCard = UiTheme.card(this);
        LinearLayout ramHeader = UiTheme.horizontal(this);
        TextView ramTitle = UiTheme.text(this, "MEMORY & APP OPTIMIZER", 12, UiTheme.TEXT_MUTED, true);
        LinearLayout.LayoutParams ramLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        ramHeader.addView(ramTitle, ramLp);
        optimizeRamBadge = UiTheme.badge(this, "READY", UiTheme.GREEN);
        ramHeader.addView(optimizeRamBadge);
        UiTheme.add(this, ramCard, ramHeader, 6);

        optimizeRamSummary = UiTheme.text(this, "Checking RAM & installed apps…", 14, UiTheme.TEXT_PRIMARY, false);
        UiTheme.add(this, ramCard, optimizeRamSummary, 6);
        UiTheme.add(this, ramCard, UiTheme.text(this,
                "Android 11+ requires system confirmation to force-stop, disable, or uninstall other apps.",
                12, UiTheme.TEXT_MUTED, false), 0);
        UiTheme.add(this, pane, ramCard, 10);

        UiTheme.add(this, pane, UiTheme.row2(this,
                UiTheme.primaryButton(this, "Clear Background Apps", () -> clearBackgroundAndNotifications(true, false)),
                UiTheme.primaryButton(this, "Clear Notifications", () -> clearBackgroundAndNotifications(false, true))), 8);

        LinearLayout optToolsBody = UiTheme.collapsibleCard(
                this, pane, "STORAGE, USAGE & MEMORY TOOLS", "5", UiTheme.TEXT_MUTED, false, 10);
        UiTheme.add(this, optToolsBody, UiTheme.horizontalRail(this,
                UiTheme.miniPill(this, "Trim & Rescan", this::optimizeMemoryAndRescan),
                UiTheme.miniPill(this, "Duplicates", this::scanDuplicatesDialog),
                UiTheme.miniPill(this, "Clean Temp", this::scanAndCleanJunkDialog),
                UiTheme.miniPill(this, "Screen Time", this::showAppUsageDialog),
                UiTheme.miniPill(this, "All Apps", () -> openSetting(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS))), 0);

        LinearLayout filterBar = UiTheme.horizontal(this);
        filterBar.setBackground(UiTheme.rounded(UiTheme.CARD, 12, this));
        int p = UiTheme.dp(this, 4);
        filterBar.setPadding(p, p, p, p);

        filterBloatBtn = createTabButton("Bloatware", () -> selectAppCategory(AppInspector.Category.BLOATWARE));
        filterUserBtn = createTabButton("User Apps", () -> selectAppCategory(AppInspector.Category.USER_APPS));
        filterDisabledBtn = createTabButton("Disabled", () -> selectAppCategory(AppInspector.Category.DISABLED));

        filterBar.addView(filterBloatBtn, tabParams());
        filterBar.addView(filterUserBtn, tabParams());
        filterBar.addView(filterDisabledBtn, tabParams());
        UiTheme.add(this, pane, filterBar, 10);

        LinearLayout batchRow = UiTheme.horizontal(this);
        selectAllAppsBtn = UiTheme.secondaryButton(this, "Select all", this::selectAllUninstallable);
        selectAllAppsBtn.setTextSize(13);
        clearAppsBtn = UiTheme.secondaryButton(this, "Clear", this::clearSelectedApps);
        clearAppsBtn.setTextSize(13);
        LinearLayout.LayoutParams selLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        batchRow.addView(selectAllAppsBtn, selLp);
        LinearLayout.LayoutParams clrLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        clrLp.leftMargin = UiTheme.dp(this, 8);
        batchRow.addView(clearAppsBtn, clrLp);
        UiTheme.add(this, pane, batchRow, 8);

        batchUninstallBtn = UiTheme.primaryButton(this, "Uninstall selected (0)", this::startBatchUninstall);
        batchUninstallBtn.setVisibility(View.GONE);
        UiTheme.add(this, pane, batchUninstallBtn, 10);

        appListContainer = UiTheme.vertical(this);
        UiTheme.add(this, pane, appListContainer, 6);
    }

    private void buildBackupPane(LinearLayout pane) {
        UiTheme.add(this, pane, UiTheme.text(this, "Cloud backup & auto-transfer", 22, UiTheme.TEXT_PRIMARY, true), 10);

        LinearLayout destCard = UiTheme.card(this);
        LinearLayout destHeader = UiTheme.horizontal(this);
        TextView destTitle = UiTheme.text(this, "LINKED CLOUD SERVICE", 12, UiTheme.TEXT_MUTED, true);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        destHeader.addView(destTitle, dLp);
        backupDestBadge = UiTheme.badge(this, "NOT LINKED", UiTheme.AMBER);
        destHeader.addView(backupDestBadge);
        UiTheme.add(this, destCard, destHeader, 6);

        backupDestText = UiTheme.text(this, "Link a cloud drive folder (Drive, OneDrive, Nextcloud) or WebDAV server.",
                14, UiTheme.TEXT_PRIMARY, false);
        UiTheme.add(this, destCard, backupDestText, 0);
        UiTheme.add(this, pane, destCard, 10);

        unlinkCloudBtn = UiTheme.miniPill(this, "Unlink", () -> {
            BackupConfig.clearDestination(this);
            refreshBackupUi();
            Toast.makeText(this, "Cloud destination unlinked", Toast.LENGTH_SHORT).show();
        });
        UiTheme.add(this, pane, UiTheme.horizontalRail(this,
                UiTheme.primaryButton(this, "Link Cloud / Drive", this::pickCloudFolder),
                UiTheme.miniPill(this, "WebDAV / Nextcloud", this::showWebDavDialog),
                unlinkCloudBtn), 10);

        LinearLayout catCardBody = UiTheme.collapsibleCard(
                this, pane, "CATEGORIES TO BACK UP", "OPTIONS", UiTheme.TEXT_MUTED, false, 10);
        for (BackupConfig.Category cat : BackupConfig.Category.values()) {
            CheckBox cb = new CheckBox(this);
            cb.setText(cat == BackupConfig.Category.CONTACTS ? "Contacts (.vcf)" : cat.label);
            cb.setTextColor(UiTheme.TEXT_PRIMARY);
            cb.setTextSize(13);
            cb.setButtonTintList(ColorStateList.valueOf(UiTheme.ORANGE));
            cb.setChecked(BackupConfig.isCategoryEnabled(this, cat));
            cb.setOnCheckedChangeListener((v, checked) -> BackupConfig.setCategoryEnabled(this, cat, checked));
            UiTheme.add(this, catCardBody, cb, 2);
        }

        CheckBox autoCb = new CheckBox(this);
        autoCb.setText("Auto-transfer new items when app opens");
        autoCb.setTextColor(UiTheme.ORANGE);
        autoCb.setTextSize(13);
        autoCb.setButtonTintList(ColorStateList.valueOf(UiTheme.ORANGE));
        autoCb.setChecked(BackupConfig.isAutoTransferEnabled(this));
        autoCb.setOnCheckedChangeListener((v, checked) -> BackupConfig.setAutoTransferEnabled(this, checked));
        UiTheme.add(this, catCardBody, autoCb, 0);

        LinearLayout progCard = UiTheme.card(this);
        UiTheme.add(this, progCard, UiTheme.text(this, "TRANSFER STATUS", 12, UiTheme.TEXT_MUTED, true), 6);
        backupStatusText = UiTheme.text(this, BackupConfig.getLastBackupSummary(this), 13, UiTheme.TEXT_PRIMARY, false);
        UiTheme.add(this, progCard, backupStatusText, 6);
        backupProgressBar = UiTheme.meter(this);
        backupProgressBar.setVisibility(View.GONE);
        UiTheme.add(this, progCard, backupProgressBar, 0);
        UiTheme.add(this, pane, progCard, 10);

        startBackupBtn = UiTheme.primaryButton(this, "Start Auto-Transfer now", () -> startBackupTransfer(false));
        UiTheme.add(this, pane, startBackupBtn, 8);
        cancelBackupBtn = UiTheme.secondaryButton(this, "Cancel transfer", () -> backupCancelFlag.set(true));
        cancelBackupBtn.setVisibility(View.GONE);
        UiTheme.add(this, pane, cancelBackupBtn, 8);
        UiTheme.add(this, pane, UiTheme.secondaryButton(this, "Reset backup history (re-upload all)", () -> {
            BackupConfig.clearLedger(this);
            Toast.makeText(this, "Backup history cleared", Toast.LENGTH_SHORT).show();
        }), 6);
    }

    private void buildToolsPane(LinearLayout pane) {
        LinearLayout toolsHdr = UiTheme.horizontal(this);
        toolsHdr.addView(UiTheme.sectionTitle(this, "Sentinel Tools"),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        toolsHdr.addView(UiTheme.miniPill(this, "What’s New?", () -> ReleaseNotes.showHistory(this)));
        UiTheme.add(this, pane, toolsHdr, 8);

        // Category 1: Productivity & Daily
        LinearLayout prodCard = UiTheme.card(this);
        LinearLayout prodHdr = UiTheme.horizontal(this);
        prodHdr.addView(UiTheme.text(this, "PRODUCTIVITY & DAILY", 11, UiTheme.TEXT_MUTED, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        prodHdr.addView(UiTheme.badge(this, "DAILY", UiTheme.ORANGE));
        UiTheme.add(this, prodCard, prodHdr, 8);
        UiTheme.add(this, prodCard, UiTheme.row2(this,
                UiTheme.miniPill(this, "FS Calendar", () -> startActivity(new Intent(this, com.codelinecore.forgesentinel.fscalendar.ui.calendar.FsCalendarActivity.class))),
                UiTheme.miniPill(this, "FS Notebook", () -> startActivity(new Intent(this, com.codelinecore.forgesentinel.notebook.FsNotebookActivity.class)))), 6);
        UiTheme.add(this, prodCard, UiTheme.row2(this,
                UiTheme.miniPill(this, "FS Scanner", () -> startActivity(new Intent(this, DocumentScannerActivity.class))),
                UiTheme.miniPill(this, "Holy Bible", () -> startActivity(new Intent(this, HolyBibleActivity.class)))), 0);
        UiTheme.add(this, pane, prodCard, 8);

        // Category 2: Finance & Calculators
        LinearLayout finCard = UiTheme.card(this);
        LinearLayout finHdr = UiTheme.horizontal(this);
        finHdr.addView(UiTheme.text(this, "FINANCE & CALCULATORS", 11, UiTheme.TEXT_MUTED, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        finHdr.addView(UiTheme.badge(this, "FINANCE", UiTheme.GREEN));
        UiTheme.add(this, finCard, finHdr, 8);
        UiTheme.add(this, finCard, UiTheme.row3(this,
                UiTheme.miniPill(this, "Budgeting", () -> startActivity(new Intent(this, com.codelinecore.forgesentinel.budget.BudgetingActivity.class))),
                UiTheme.miniPill(this, "Metals Calc", () -> startActivity(new Intent(this, MetalsValuationActivity.class))),
                UiTheme.miniPill(this, "Installments", () -> startActivity(new Intent(this, InstallmentCalculatorActivity.class)))), 0);
        UiTheme.add(this, pane, finCard, 8);

        // Category 3: Web, Media & Files
        LinearLayout mediaCard = UiTheme.card(this);
        LinearLayout mediaHdr = UiTheme.horizontal(this);
        mediaHdr.addView(UiTheme.text(this, "WEB, MEDIA & FILES", 11, UiTheme.TEXT_MUTED, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        mediaHdr.addView(UiTheme.badge(this, "MEDIA", UiTheme.ORANGE));
        UiTheme.add(this, mediaCard, mediaHdr, 8);
        UiTheme.add(this, mediaCard, UiTheme.row2(this,
                UiTheme.miniPill(this, "FS Browser", () -> startActivity(new Intent(this, BrowserActivity.class))),
                UiTheme.miniPill(this, "Downloads", () -> startActivity(new Intent(this, DownloadManagerActivity.class)))), 6);
        UiTheme.add(this, mediaCard, UiTheme.row2(this,
                UiTheme.miniPill(this, "FS Media", () -> startActivity(new Intent(this, MediaPlayerActivity.class))),
                UiTheme.miniPill(this, "File Manager", this::openFileManagerDialog)), 0);
        UiTheme.add(this, pane, mediaCard, 8);

        // Category 4: Privacy, Security & System
        LinearLayout secSysCard = UiTheme.card(this);
        LinearLayout secSysHdr = UiTheme.horizontal(this);
        secSysHdr.addView(UiTheme.text(this, "PRIVACY, SECURITY & SYSTEM", 11, UiTheme.TEXT_MUTED, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        secSysHdr.addView(UiTheme.badge(this, "SYSTEM", UiTheme.AMBER));
        UiTheme.add(this, secSysCard, secSysHdr, 8);
        UiTheme.add(this, secSysCard, UiTheme.row3(this,
                UiTheme.miniPill(this, "App Locker", () -> startActivity(new Intent(this, AppLockActivity.class))),
                UiTheme.miniPill(this, "FS Vault", () -> startActivity(new Intent(this, PasswordManagerActivity.class))),
                UiTheme.miniPill(this, "FS Uninstaller", () -> startActivity(new Intent(this, UninstallerActivity.class)))), 6);
        UiTheme.add(this, secSysCard, UiTheme.row3(this,
                UiTheme.miniPill(this, "Security Guard", () -> selectTab(Tab.SECURITY)),
                UiTheme.miniPill(this, "Battery Guard", () -> selectTab(Tab.HARDWARE)),
                UiTheme.miniPill(this, "Shizuku Hub", () -> ShizukuHubDialog.show(this))), 0);
        UiTheme.add(this, pane, secSysCard, 8);

        // Category 5: Utilities & Converters
        LinearLayout utilCard = UiTheme.card(this);
        LinearLayout utilHdr = UiTheme.horizontal(this);
        utilHdr.addView(UiTheme.text(this, "UTILITIES & CONVERTERS", 11, UiTheme.TEXT_MUTED, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        utilHdr.addView(UiTheme.badge(this, "UTILS", UiTheme.TEXT_MUTED));
        UiTheme.add(this, utilCard, utilHdr, 8);
        UiTheme.add(this, utilCard, UiTheme.row3(this,
                UiTheme.miniPill(this, "Images → PDF", this::startImagesToPdf),
                UiTheme.miniPill(this, "SHA-256", this::pickFileToHash),
                UiTheme.miniPill(this, "APK Export", this::openApkExtractorDialog)), 0);
        UiTheme.add(this, pane, utilCard, 8);

        LinearLayout netBody = UiTheme.collapsibleCard(
                this, pane, "NETWORK & CONNECTIVITY INSPECTOR", "NET", UiTheme.ORANGE, false, 8);
        toolsNetworkBody = UiTheme.text(this, "Checking active network…", 12, UiTheme.TEXT_PRIMARY, false);
        toolsNetworkBody.setLineSpacing(UiTheme.dp(this, 2), 1f);
        UiTheme.add(this, netBody, toolsNetworkBody, 4);
        toolsLatencyText = UiTheme.text(this, "Tap below to test HTTPS reachability & ISP speed.", 11, UiTheme.TEXT_MUTED, false);
        UiTheme.add(this, netBody, toolsLatencyText, 8);
        UiTheme.add(this, netBody, UiTheme.row3(this,
                UiTheme.primaryButton(this, "Speed Test", this::runSpeedTest),
                UiTheme.compactButton(this, "Latency", this::testToolsLatency),
                UiTheme.compactButton(this, "Wi-Fi", () -> openSetting(Settings.ACTION_WIFI_SETTINGS))), 0);

        LinearLayout largeBody = UiTheme.collapsibleCard(
                this, pane, "STORAGE & HARDWARE DIAGNOSTICS", "SCAN", UiTheme.TEXT_MUTED, false, 8);
        toolsLargeFilesBody = UiTheme.text(this, "Scan MediaStore for the largest files (≥ 10 MiB) taking up space.",
                12, UiTheme.TEXT_MUTED, false);
        toolsLargeFilesBody.setLineSpacing(UiTheme.dp(this, 2), 1f);
        UiTheme.add(this, largeBody, toolsLargeFilesBody, 8);
        UiTheme.add(this, largeBody, UiTheme.row2(this,
                UiTheme.primaryButton(this, "Scan Large Files", this::scanLargestFiles),
                UiTheme.compactButton(this, "Hardware Sensors", this::showAllSensorsDialog)), 0);

        LinearLayout sysCard = UiTheme.card(this);
        LinearLayout lanHdr = UiTheme.horizontal(this);
        TextView lanTitle = UiTheme.text(this, "WINDOWS COMPANION (PORT " + LanSyncService.PORT + ")", 11, UiTheme.TEXT_MUTED, true);
        lanHdr.addView(lanTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        lanSyncBadge = UiTheme.badge(this, "OFF", UiTheme.TEXT_MUTED);
        LinearLayout.LayoutParams lsbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lsbLp.rightMargin = UiTheme.dp(this, 6);
        lanHdr.addView(lanSyncBadge, lsbLp);
        TextView lanChev = UiTheme.text(this, "▾", 13, UiTheme.ORANGE, true);
        lanHdr.addView(lanChev);
        UiTheme.add(this, sysCard, lanHdr, 0);

        LinearLayout sysBody = UiTheme.vertical(this);
        sysBody.setVisibility(View.GONE);
        sysBody.setPadding(0, UiTheme.dp(this, 8), 0, 0);
        lanSyncStatus = UiTheme.text(this, "Start to pair with Forge Sentinel (Windows) over local Wi-Fi.", 12, UiTheme.TEXT_MUTED, false);
        UiTheme.add(this, sysBody, lanSyncStatus, 8);
        lanSyncToggleBtn = UiTheme.primaryButton(this, "Start Wi-Fi Companion", this::toggleLanSync);
        UiTheme.add(this, sysBody, lanSyncToggleBtn, 6);
        UiTheme.add(this, sysBody, UiTheme.row2(this,
                UiTheme.compactButton(this, "Developer options", () -> openSetting(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)),
                UiTheme.compactButton(this, "Date & time", () -> openSetting(Settings.ACTION_DATE_SETTINGS))), 0);
        sysCard.addView(sysBody);
        lanHdr.setOnClickListener(v -> {
            boolean show = sysBody.getVisibility() != View.VISIBLE;
            sysBody.setVisibility(show ? View.VISIBLE : View.GONE);
            lanChev.setText(show ? "▴" : "▾");
        });
        UiTheme.add(this, pane, sysCard, 6);
    }

    private void buildSecurityPane(LinearLayout pane) {
        UiTheme.add(this, pane, UiTheme.sectionTitle(this, "Security & Anti-Theft"), 8);

        // Priority Vault & Locker Bar
        UiTheme.add(this, pane, UiTheme.row2(this,
                UiTheme.primaryButton(this, "FS App Locker →", () -> startActivity(new Intent(this, AppLockActivity.class))),
                UiTheme.primaryButton(this, "FS Vault →", () -> startActivity(new Intent(this, PasswordManagerActivity.class)))), 8);

        LinearLayout guardCard = UiTheme.card(this);
        LinearLayout guardHeader = UiTheme.horizontal(this);
        TextView guardTitle = UiTheme.text(this, "INTRUDER GUARD", 11, UiTheme.TEXT_MUTED, true);
        guardHeader.addView(guardTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        intruderBadge = UiTheme.badge(this, "SETUP", UiTheme.AMBER);
        LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ibLp.rightMargin = UiTheme.dp(this, 6);
        guardHeader.addView(intruderBadge, ibLp);
        TextView guardChev = UiTheme.text(this, "▾", 13, UiTheme.ORANGE, true);
        guardHeader.addView(guardChev);
        UiTheme.add(this, guardCard, guardHeader, 6);

        intruderStatusText = UiTheme.text(this,
                "After 3 wrong unlock attempts: front/rear capture, 5s video, GPS & alert.",
                12, UiTheme.TEXT_PRIMARY, false);
        UiTheme.add(this, guardCard, intruderStatusText, 6);

        intruderAdminBtn = UiTheme.primaryButton(this, "Activate Device Admin", this::requestIntruderAdmin);
        UiTheme.add(this, guardCard, UiTheme.row2(this,
                intruderAdminBtn,
                UiTheme.secondaryButton(this, "Test Capture", this::triggerTestIntruderCapture)), 0);

        LinearLayout guardDrawer = UiTheme.vertical(this);
        guardDrawer.setVisibility(View.GONE);
        guardDrawer.setPadding(0, UiTheme.dp(this, 8), 0, 0);

        CheckBox guardCb = new CheckBox(this);
        guardCb.setText("Arm 3-wrong-PIN intruder capture");
        guardCb.setTextColor(UiTheme.ORANGE);
        guardCb.setTextSize(12);
        guardCb.setButtonTintList(ColorStateList.valueOf(UiTheme.ORANGE));
        guardCb.setChecked(IntruderConfig.isGuardEnabled(this));
        guardCb.setOnCheckedChangeListener((v, checked) -> {
            IntruderConfig.setGuardEnabled(this, checked);
            refreshIntruderUi();
        });
        UiTheme.add(this, guardDrawer, guardCb, 2);

        CheckBox simCb = new CheckBox(this);
        simCb.setText("Alert if SIM card is swapped on reboot");
        simCb.setTextColor(UiTheme.TEXT_PRIMARY);
        simCb.setTextSize(12);
        simCb.setButtonTintList(ColorStateList.valueOf(UiTheme.ORANGE));
        simCb.setChecked(IntruderConfig.isSimWatchEnabled(this));
        simCb.setOnCheckedChangeListener((v, checked) -> {
            IntruderConfig.setSimWatchEnabled(this, checked);
            Toast.makeText(this, checked ? "SIM-swap watch armed" : "SIM-swap watch disabled", Toast.LENGTH_SHORT).show();
        });
        UiTheme.add(this, guardDrawer, simCb, 6);

        UiTheme.add(this, guardDrawer, UiTheme.horizontalRail(this,
                UiTheme.miniPill(this, "Setup Wizard", this::showStartupSetupWizard),
                UiTheme.miniPill(this, "Alert Email", this::showEmailAlertDialog),
                UiTheme.miniPill(this, "Emergency PIN", this::showEmergencyPasswordDialog),
                UiTheme.miniPill(this, "Webhook URL", this::showWebhookDialog),
                UiTheme.miniPill(this, "Alarm Beep", this::toggleLoudBeep),
                UiTheme.miniPill(this, "Lock Phone", this::triggerPhoneLockdown),
                UiTheme.miniPill(this, "Link Scanner", this::showLinkSafetyDialog),
                UiTheme.miniPill(this, "Evidence Log", this::showIntruderEvidenceDialog)), 0);

        guardCard.addView(guardDrawer);
        guardHeader.setOnClickListener(v -> {
            boolean show = guardDrawer.getVisibility() != View.VISIBLE;
            guardDrawer.setVisibility(show ? View.VISIBLE : View.GONE);
            guardChev.setText(show ? "▴" : "▾");
        });
        UiTheme.add(this, pane, guardCard, 8);

        LinearLayout bioBody = UiTheme.collapsibleCard(
                this, pane, "BIOMETRIC APP LOCK", "LOCK", UiTheme.TEXT_MUTED, false, 8);
        CheckBox bioCb = new CheckBox(this);
        bioCb.setText("Require Biometrics / Device Lock to open Forge Sentinel");
        bioCb.setTextColor(UiTheme.TEXT_PRIMARY);
        bioCb.setTextSize(12);
        bioCb.setButtonTintList(ColorStateList.valueOf(UiTheme.ORANGE));
        bioCb.setChecked(IntruderConfig.isBiometricLockEnabled(this));
        bioCb.setOnCheckedChangeListener((v, checked) -> {
            IntruderConfig.setBiometricLockEnabled(this, checked);
            Toast.makeText(this, checked ? "Biometric app lock enabled" : "Biometric app lock disabled", Toast.LENGTH_SHORT).show();
        });
        UiTheme.add(this, bioBody, bioCb, 6);
        UiTheme.add(this, bioBody, UiTheme.compactButton(this, "Test Biometric prompt", () -> promptBiometricUnlock(true)), 0);

        LinearLayout auditBody = UiTheme.collapsibleCard(
                this, pane, "SECURITY POSTURE AUDIT", "AUDIT", UiTheme.ORANGE, false, 6);
        LinearLayout header = UiTheme.horizontal(this);
        securitySummaryTitle = UiTheme.text(this, "Checking device…", 15, UiTheme.TEXT_PRIMARY, true);
        header.addView(securitySummaryTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        securitySummaryBadge = UiTheme.badge(this, "AUDIT", UiTheme.ORANGE);
        header.addView(securitySummaryBadge);
        UiTheme.add(this, auditBody, header, 4);

        securitySummaryDetail = UiTheme.text(this, "Local read-only configuration checks.", 12, UiTheme.TEXT_MUTED, false);
        UiTheme.add(this, auditBody, securitySummaryDetail, 8);

        securityChecksContainer = UiTheme.vertical(this);
        UiTheme.add(this, auditBody, securityChecksContainer, 8);

        UiTheme.add(this, auditBody, UiTheme.row2(this,
                UiTheme.compactButton(this, "Security Settings", () -> openSetting(Settings.ACTION_SECURITY_SETTINGS)),
                UiTheme.compactButton(this, "Play Protect Settings", this::openPlayProtectSettings)), 0);
    }

    private void openPlayProtectSettings() {
        try {
            Intent i = new Intent();
            i.setClassName("com.google.android.gms", "com.google.android.gms.security.settings.VerifyAppsSettingsActivity");
            startActivity(i);
            return;
        } catch (Exception ignored) {
        }
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage("com.android.vending");
            if (launch != null) {
                startActivity(launch);
                return;
            }
        } catch (Exception ignored) {
        }
        openSetting(Settings.ACTION_SECURITY_SETTINGS);
    }

    private void buildHardwarePane(LinearLayout pane) {
        UiTheme.add(this, pane, UiTheme.text(this, "Charge Sentinel & Hardware", 20, UiTheme.TEXT_PRIMARY, true), 8);

        // Charge Sentinel (Bypass & Battery Protection) Card
        LinearLayout csCard = UiTheme.card(this);
        LinearLayout csHdr = UiTheme.horizontal(this);
        csHdr.addView(UiTheme.text(this, "CHARGE SENTINEL (BATTERY GUARD)", 11, UiTheme.TEXT_MUTED, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        csModeBadge = UiTheme.badge(this, ChargeSentinelConfig.getModeLabel(this), UiTheme.AMBER);
        csHdr.addView(csModeBadge);
        UiTheme.add(this, csCard, csHdr, 6);

        csHudText = UiTheme.text(this, "Reading battery telemetry…", 13, UiTheme.TEXT_PRIMARY, true);
        csHudText.setLineSpacing(UiTheme.dp(this, 2), 1f);
        UiTheme.add(this, csCard, csHudText, 4);

        csStatusText = UiTheme.text(this, "Status: " + ChargeSentinelConfig.getLastStatus(this), 11, UiTheme.TEXT_MUTED, false);
        UiTheme.add(this, csCard, csStatusText, 6);

        csAuthBtn = UiTheme.compactButton(this, "Authorize Shizuku", () -> {
            if (!ChargeSentinelConfig.isShizukuAlive()) {
                Toast.makeText(this, "Start the Shizuku service first, then tap Authorize.", Toast.LENGTH_LONG).show();
                return;
            }
            if (ChargeSentinelConfig.isShizukuGranted()) {
                Toast.makeText(this, "Shizuku already authorized!", Toast.LENGTH_SHORT).show();
                refreshChargeSentinelHud();
                return;
            }
            try {
                Shizuku.addRequestPermissionResultListener((requestCode, grantResult) ->
                        handler.post(this::refreshChargeSentinelHud));
                Shizuku.requestPermission(7101);
            } catch (Throwable t) {
                Toast.makeText(this, "Shizuku request failed: " + t.getMessage(), Toast.LENGTH_SHORT).show();
            }
        });
        UiTheme.add(this, csCard, csAuthBtn, 6);

        CheckBox csEnableCb = new CheckBox(this);
        csEnableCb.setText("Enable Charge Sentinel (Event-Driven Guard)");
        csEnableCb.setTextColor(UiTheme.ORANGE);
        csEnableCb.setTextSize(13);
        csEnableCb.setButtonTintList(ColorStateList.valueOf(UiTheme.ORANGE));
        csEnableCb.setChecked(ChargeSentinelConfig.isEnabled(this));
        csEnableCb.setOnCheckedChangeListener((v, checked) -> {
            ChargeSentinelConfig.setEnabled(this, checked);
            Intent svc = new Intent(this, ChargeSentinelService.class);
            if (checked) {
                startForegroundService(svc);
            } else {
                stopService(svc);
            }
            refreshChargeSentinelHud();
        });
        UiTheme.add(this, csCard, csEnableCb, 6);

        TextView cutoffLabel = UiTheme.text(this,
                "Cutoff Limit: " + ChargeSentinelConfig.getCutoffPercent(this) + "%", 12, UiTheme.TEXT_PRIMARY, true);
        UiTheme.add(this, csCard, cutoffLabel, 2);
        SeekBar cutoffBar = new SeekBar(this);
        cutoffBar.setMax(35); // 60..95
        cutoffBar.setProgress(ChargeSentinelConfig.getCutoffPercent(this) - 60);
        UiTheme.add(this, csCard, cutoffBar, 6);

        TextView resumeLabel = UiTheme.text(this,
                "Hysteresis Resume: " + ChargeSentinelConfig.getResumePercent(this) + "%", 12, UiTheme.TEXT_PRIMARY, true);
        UiTheme.add(this, csCard, resumeLabel, 2);
        SeekBar resumeBar = new SeekBar(this);
        resumeBar.setMax(40); // 50..90
        resumeBar.setProgress(ChargeSentinelConfig.getResumePercent(this) - 50);
        UiTheme.add(this, csCard, resumeBar, 6);

        cutoffBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                int c = 60 + p;
                ChargeSentinelConfig.setCutoffPercent(MainActivity.this, c);
                cutoffLabel.setText("Cutoff Limit: " + c + "%");
                int r = ChargeSentinelConfig.getResumePercent(MainActivity.this);
                resumeBar.setProgress(r - 50);
                resumeLabel.setText("Hysteresis Resume: " + r + "%");
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        resumeBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                int r = 50 + p;
                ChargeSentinelConfig.setResumePercent(MainActivity.this, r);
                int clamped = ChargeSentinelConfig.getResumePercent(MainActivity.this);
                if (fromUser && clamped != r) {
                    sb.setProgress(clamped - 50);
                }
                resumeLabel.setText("Hysteresis Resume: " + clamped + "%");
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });

        CheckBox thermalCb = new CheckBox(this);
        thermalCb.setText("Thermal Guard: Force cutoff at ≥ 40.0°C");
        thermalCb.setTextColor(UiTheme.TEXT_PRIMARY);
        thermalCb.setTextSize(12);
        thermalCb.setButtonTintList(ColorStateList.valueOf(UiTheme.ORANGE));
        thermalCb.setChecked(ChargeSentinelConfig.isThermalGuardEnabled(this));
        thermalCb.setOnCheckedChangeListener((v, checked) -> ChargeSentinelConfig.setThermalGuardEnabled(this, checked));
        UiTheme.add(this, csCard, thermalCb, 8);

        LinearLayout webhookBody = UiTheme.collapsibleCard(
                this, csCard, "SMART PLUG WEBHOOK (UNIVERSAL)", "HTTP", UiTheme.TEXT_MUTED, false, 8);
        EditText cutUrlEt = new EditText(this);
        cutUrlEt.setHint("Cutoff Webhook URL (e.g. http://192.168.1.50/off)");
        cutUrlEt.setText(ChargeSentinelConfig.getCutoffWebhook(this));
        cutUrlEt.setTextColor(UiTheme.TEXT_PRIMARY);
        cutUrlEt.setHintTextColor(UiTheme.TEXT_MUTED);
        cutUrlEt.setTextSize(12);
        cutUrlEt.setSingleLine(true);
        cutUrlEt.setBackground(UiTheme.outlinedRounded(UiTheme.CARD_ALT, UiTheme.BORDER, 8, this));
        cutUrlEt.setPadding(UiTheme.dp(this, 8), UiTheme.dp(this, 6), UiTheme.dp(this, 8), UiTheme.dp(this, 6));
        UiTheme.add(this, webhookBody, cutUrlEt, 6);

        EditText resUrlEt = new EditText(this);
        resUrlEt.setHint("Resume Webhook URL (e.g. http://192.168.1.50/on)");
        resUrlEt.setText(ChargeSentinelConfig.getResumeWebhook(this));
        resUrlEt.setTextColor(UiTheme.TEXT_PRIMARY);
        resUrlEt.setHintTextColor(UiTheme.TEXT_MUTED);
        resUrlEt.setTextSize(12);
        resUrlEt.setSingleLine(true);
        resUrlEt.setBackground(UiTheme.outlinedRounded(UiTheme.CARD_ALT, UiTheme.BORDER, 8, this));
        resUrlEt.setPadding(UiTheme.dp(this, 8), UiTheme.dp(this, 6), UiTheme.dp(this, 8), UiTheme.dp(this, 6));
        UiTheme.add(this, webhookBody, resUrlEt, 6);

        UiTheme.add(this, webhookBody, UiTheme.row2(this,
                UiTheme.compactButton(this, "Save Webhooks", () -> {
                    ChargeSentinelConfig.setCutoffWebhook(this, cutUrlEt.getText().toString());
                    ChargeSentinelConfig.setResumeWebhook(this, resUrlEt.getText().toString());
                    refreshChargeSentinelHud();
                    Toast.makeText(this, "Webhooks saved", Toast.LENGTH_SHORT).show();
                }),
                UiTheme.compactButton(this, "Test Trigger", () -> {
                    String u = cutUrlEt.getText().toString().trim();
                    if (u.isEmpty()) {
                        Toast.makeText(this, "Enter a Cutoff Webhook URL first", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    backupExecutor.execute(() -> {
                        try {
                            java.net.HttpURLConnection conn = (java.net.HttpURLConnection) new java.net.URL(u).openConnection();
                            conn.setConnectTimeout(5000);
                            conn.setReadTimeout(5000);
                            int code = conn.getResponseCode();
                            conn.disconnect();
                            handler.post(() -> Toast.makeText(this, "Webhook HTTP " + code, Toast.LENGTH_SHORT).show());
                        } catch (Exception ex) {
                            handler.post(() -> Toast.makeText(this, "Webhook error: " + ex.getMessage(), Toast.LENGTH_LONG).show());
                        }
                    });
                })), 0);

        UiTheme.add(this, csCard, UiTheme.compactButton(this, "Open OS 80% Charge Limit Settings", () -> {
            try {
                openSetting(Settings.ACTION_BATTERY_SAVER_SETTINGS);
            } catch (Exception e) {
                openSetting("android.intent.action.POWER_USAGE_SUMMARY");
            }
        }), 0);
        UiTheme.add(this, pane, csCard, 10);

        hwDeviceBody = addInfoCard(pane, "DEVICE & OPERATING SYSTEM");
        hwComputeBody = addInfoCard(pane, "PROCESSOR, DISPLAY & SENSORS");
        hwBatteryBody = addInfoCard(pane, "BATTERY HARDWARE");

        UiTheme.add(this, pane, UiTheme.primaryButton(this, "Open device info settings",
                () -> openSetting(Settings.ACTION_DEVICE_INFO_SETTINGS)), 6);
    }

    private void refreshChargeSentinelHud() {
        if (csHudText == null || csModeBadge == null) return;
        ChargeSentinelConfig.Telemetry t = ChargeSentinelConfig.readTelemetry(this);
        String flow = t.bypassLikely
                ? "BYPASS ACTIVE (~" + t.currentMa + " mA)"
                : (t.currentMa + " mA");
        csHudText.setText(String.format(Locale.US,
                "%d%%  •  %s  •  %d mV  •  %.1f°C\nCharger: %s",
                t.level, flow, t.voltageMv, t.tempC, t.chargerType));
        String mode = ChargeSentinelConfig.getModeLabel(this);
        int badgeColor = "SHIZUKU BYPASS READY".equals(mode) ? UiTheme.GREEN
                : ("SMART PLUG WEBHOOK".equals(mode) ? UiTheme.ORANGE : UiTheme.AMBER);
        UiTheme.updateBadge(this, csModeBadge, "[" + mode + "]", badgeColor);
        if (csStatusText != null) {
            csStatusText.setText("Status: " + ChargeSentinelConfig.getLastStatus(this));
        }
        if (csAuthBtn != null) {
            boolean showAuth = ChargeSentinelConfig.isShizukuAlive() && !ChargeSentinelConfig.isShizukuGranted();
            csAuthBtn.setVisibility(showAuth || ChargeSentinelConfig.isShizukuInstalled(this) ? View.VISIBLE : View.GONE);
            csAuthBtn.setText(ChargeSentinelConfig.isShizukuGranted() ? "Shizuku Authorized ✓" : "Authorize Shizuku");
        }
    }

    private TextView addInfoCard(LinearLayout parent, String title) {
        LinearLayout card = UiTheme.card(this);
        UiTheme.add(this, card, UiTheme.text(this, title, 12, UiTheme.TEXT_MUTED, true), 6);
        TextView body = UiTheme.text(this, "Loading…", 14, UiTheme.TEXT_PRIMARY, false);
        body.setLineSpacing(UiTheme.dp(this, 3), 1f);
        UiTheme.add(this, card, body, 0);
        UiTheme.add(this, parent, card, 10);
        return body;
    }

    private void refresh() {
        DiagnosticSnapshot s = DiagnosticsReader.collect(this);
        latestSnapshot = s;
        refreshChargeSentinelHud();

        // Overview
        memValue.setText(DiagnosticsReader.formatGiB(s.memUsedBytes) + " / " + DiagnosticsReader.formatGiB(s.memTotalBytes)
                + " (" + s.memPercent + "%)");
        memBar.setProgress(s.memPercent);
        updateSeverityBadge(memBadge, s.memSeverity, s.lowMemory ? "LOW MEM" : (s.memSeverity == DiagnosticSnapshot.Severity.OK ? "OK" : "HIGH"));

        storageValue.setText(DiagnosticsReader.formatGiB(s.storageUsedBytes) + " / " + DiagnosticsReader.formatGiB(s.storageTotalBytes)
                + " (" + s.storagePercent + "%)");
        storageBar.setProgress(s.storagePercent);
        updateSeverityBadge(storageBadge, s.storageSeverity,
                s.storageSeverity == DiagnosticSnapshot.Severity.CRITICAL ? "CRITICAL"
                        : (s.storageSeverity == DiagnosticSnapshot.Severity.WARN ? "HIGH" : "OK"));

        if (s.batteryPresent) {
            batteryValue.setText(s.batteryPercent + "%  ·  " + s.batteryStatus + " (" + s.batteryPlugged + ")");
            batteryBar.setProgress(s.batteryPercent);
            int healthColor = "Good".equals(s.batteryHealth) ? UiTheme.GREEN : UiTheme.AMBER;
            UiTheme.updateBadge(this, batteryBadge, s.batteryHealth.toUpperCase(Locale.US), healthColor);
        } else {
            batteryValue.setText("Unavailable");
            batteryBar.setProgress(0);
            UiTheme.updateBadge(this, batteryBadge, "N/A", UiTheme.TEXT_MUTED);
        }

        if (s.hasTemperature) {
            thermalValue.setText(String.format(Locale.US, "%.1f °C", s.batteryTempC));
            updateSeverityBadge(thermalBadge, s.thermalSeverity,
                    s.thermalSeverity == DiagnosticSnapshot.Severity.CRITICAL ? "HOT"
                            : (s.thermalSeverity == DiagnosticSnapshot.Severity.WARN ? "WARM" : "NORMAL"));
        } else {
            thermalValue.setText("Unavailable");
            UiTheme.updateBadge(this, thermalBadge, "N/A", UiTheme.TEXT_MUTED);
        }

        if (optimizeRamSummary != null) {
            long availMem = Math.max(0L, s.memTotalBytes - s.memUsedBytes);
            optimizeRamSummary.setText("RAM free: " + DiagnosticsReader.formatGiB(availMem)
                    + " of " + DiagnosticsReader.formatGiB(s.memTotalBytes)
                    + " (" + s.memPercent + "% used)");
            updateSeverityBadge(optimizeRamBadge, s.memSeverity,
                    s.lowMemory ? "LOW MEM" : (s.memSeverity == DiagnosticSnapshot.Severity.OK ? "GOOD" : "HIGH"));
        }

        // Security (only rebuild view hierarchy when Security tab is visible or unpopulated)
        if (currentTab == Tab.SECURITY || securityChecksContainer.getChildCount() == 0) {
            int passCount = 0;
            int warnCount = 0;
            for (SecurityAuditor.AuditCheck c : s.securityChecks) {
                if (c.status == SecurityAuditor.Status.PASS) passCount++;
                if (c.status == SecurityAuditor.Status.WARN) warnCount++;
            }
            securitySummaryTitle.setText(warnCount == 0 ? "No warnings detected" : warnCount + " item(s) to review");
            securitySummaryDetail.setText(passCount + " passed · " + warnCount + " warning(s) · " + s.securityChecks.size() + " total checks");
            UiTheme.updateBadge(this, securitySummaryBadge,
                    warnCount == 0 ? "GOOD" : "REVIEW",
                    warnCount == 0 ? UiTheme.GREEN : UiTheme.AMBER);

            securityChecksContainer.removeAllViews();
            for (SecurityAuditor.AuditCheck c : s.securityChecks) {
                LinearLayout card = UiTheme.card(this);
                LinearLayout row = UiTheme.horizontal(this);
                TextView title = UiTheme.text(this, c.title, 15, UiTheme.TEXT_PRIMARY, true);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                row.addView(title, lp);

                int badgeColor = c.status == SecurityAuditor.Status.PASS ? UiTheme.GREEN
                        : (c.status == SecurityAuditor.Status.WARN ? UiTheme.AMBER : UiTheme.TEXT_MUTED);
                row.addView(UiTheme.badge(this, c.status.name(), badgeColor));
                UiTheme.add(this, card, row, 4);

                UiTheme.add(this, card, UiTheme.text(this, c.value, 14, UiTheme.ORANGE, true), 4);
                UiTheme.add(this, card, UiTheme.text(this, c.detail, 12, UiTheme.TEXT_MUTED, false), 0);
                UiTheme.add(this, securityChecksContainer, card, 8);
            }
        }

        // Hardware (only update when Hardware tab is visible or unpopulated)
        if (currentTab == Tab.HARDWARE || "Loading…".contentEquals(hwDeviceBody.getText())) {
            hwDeviceBody.setText(
                    "Manufacturer: " + s.manufacturer + "\n"
                            + "Model: " + s.model + " (" + s.brand + ")\n"
                            + "Android: " + s.androidVersion + " (API " + s.apiLevel + ")\n"
                            + "Security patch: " + s.securityPatch + "\n"
                            + "Build: " + s.buildType + " (" + s.buildTags + ")"
            );
            hwComputeBody.setText(
                    "SoC: " + s.socInfo + "\n"
                            + "Supported ABIs: " + s.abis + "\n"
                            + "Logical processors: " + s.processors + "\n"
                            + "Display: " + s.displayInfo + "\n"
                            + "Hardware sensors: " + s.sensorCount + "\n"
                            + "Uptime since boot: " + DiagnosticsReader.formatUptime(s.uptimeMinutes)
            );
            hwBatteryBody.setText(
                    "Status: " + s.batteryStatus + " (" + s.batteryPlugged + ")\n"
                            + "Health: " + s.batteryHealth + "\n"
                            + "Voltage: " + s.batteryVoltageMv + " mV\n"
                            + "Technology: " + s.batteryTechnology
            );
        }

        String time = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date(s.timestampMs));
        statusText.setText("Live readings • Last updated " + time);
    }

    private void optimizeMemoryAndRescan() {
        System.gc();
        refresh();
        scanAppsAndRender();
        Toast.makeText(this, "Memory trimmed & app list rescanned", Toast.LENGTH_SHORT).show();
    }

    private void clearBackgroundAndNotifications(boolean clearApps, boolean clearNotifs) {
        updateExecutor.execute(() -> {
            int killedCount = 0;
            long freedBytes = 0L;

            if (clearApps) {
                android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
                android.app.ActivityManager.MemoryInfo before = new android.app.ActivityManager.MemoryInfo();
                if (am != null) {
                    am.getMemoryInfo(before);
                    List<android.content.pm.ApplicationInfo> apps = getPackageManager().getInstalledApplications(0);
                    String selfPkg = getPackageName();
                    for (android.content.pm.ApplicationInfo app : apps) {
                        if (selfPkg.equals(app.packageName)) continue;
                        if ((app.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0) continue;
                        try {
                            am.killBackgroundProcesses(app.packageName);
                            killedCount++;
                        } catch (Exception ignored) {
                        }
                    }
                    System.gc();
                    android.app.ActivityManager.MemoryInfo after = new android.app.ActivityManager.MemoryInfo();
                    am.getMemoryInfo(after);
                    freedBytes = Math.max(0L, after.availMem - before.availMem);
                }
            }

            int notifCleared = 0;
            boolean needNotifAccess = false;
            if (clearNotifs) {
                try {
                    android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                    if (nm != null) nm.cancelAll();
                } catch (Exception ignored) {
                }
                if (SentinelNotificationListener.isConnected()) {
                    notifCleared = SentinelNotificationListener.clearAllDeviceNotifications();
                } else {
                    needNotifAccess = true;
                }
            }

            final int fKilled = killedCount;
            final long fFreed = freedBytes;
            final int fNotif = Math.max(0, notifCleared);
            final boolean fNeedAccess = needNotifAccess;

            handler.post(() -> {
                refresh();
                StringBuilder msg = new StringBuilder();
                if (clearApps) {
                    msg.append("Stopped background tasks across ").append(fKilled).append(" apps");
                    if (fFreed > 0) {
                        msg.append(" (freed ").append(MobileTools.formatSize(fFreed)).append(")");
                    }
                }
                if (clearNotifs) {
                    if (msg.length() > 0) msg.append("\n");
                    if (!fNeedAccess) {
                        msg.append("Cleared ").append(fNotif).append(" notification(s).");
                    } else {
                        msg.append("Grant Notification Access to clear notifications from other apps.");
                    }
                }
                Toast.makeText(this, msg.toString(), Toast.LENGTH_LONG).show();

                if (fNeedAccess) {
                    new AlertDialog.Builder(this)
                            .setTitle("Enable Notification Access")
                            .setMessage("Android requires Notification Access for Forge Sentinel Mobile to clear notifications posted by other apps.")
                            .setPositiveButton("Open Settings", (d, w) -> {
                                try {
                                    startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                                } catch (Exception ex) {
                                    Toast.makeText(this, "Could not open Notification Access settings", Toast.LENGTH_SHORT).show();
                                }
                            })
                            .setNegativeButton("Later", null)
                            .show();
                }
            });
        });
    }

    private void scanAppsAndRender() {
        latestAppScan = AppInspector.scan(this);
        if (filterBloatBtn != null) {
            filterBloatBtn.setText("Bloatware (" + latestAppScan.bloatware.size() + ")");
            filterUserBtn.setText("User (" + latestAppScan.userApps.size() + ")");
            filterDisabledBtn.setText("Disabled (" + latestAppScan.disabledApps.size() + ")");
        }
        selectAppCategory(currentAppCategory);
    }

    private void selectAppCategory(AppInspector.Category cat) {
        currentAppCategory = cat;
        styleTabButton(filterBloatBtn, cat == AppInspector.Category.BLOATWARE);
        styleTabButton(filterUserBtn, cat == AppInspector.Category.USER_APPS);
        styleTabButton(filterDisabledBtn, cat == AppInspector.Category.DISABLED);
        renderAppList();
        updateBatchControls();
    }

    private List<AppInspector.AppEntry> currentCategoryEntries() {
        if (latestAppScan == null) return java.util.Collections.emptyList();
        if (currentAppCategory == AppInspector.Category.BLOATWARE) {
            return latestAppScan.bloatware;
        } else if (currentAppCategory == AppInspector.Category.USER_APPS) {
            return latestAppScan.userApps;
        }
        return latestAppScan.disabledApps;
    }

    private void renderAppList() {
        if (appListContainer == null || latestAppScan == null) return;
        appListContainer.removeAllViews();

        List<AppInspector.AppEntry> entries = currentCategoryEntries();
        String emptyMsg;
        if (currentAppCategory == AppInspector.Category.BLOATWARE) {
            emptyMsg = "No known bloatware packages detected among " + latestAppScan.totalScanned + " scanned apps.";
        } else if (currentAppCategory == AppInspector.Category.USER_APPS) {
            emptyMsg = "No user-installed apps found.";
        } else {
            emptyMsg = "No disabled apps found.";
        }

        if (entries.isEmpty()) {
            LinearLayout empty = UiTheme.card(this);
            UiTheme.add(this, empty, UiTheme.text(this, emptyMsg, 13, UiTheme.TEXT_MUTED, false), 0);
            UiTheme.add(this, appListContainer, empty, 8);
            return;
        }

        for (AppInspector.AppEntry entry : entries) {
            LinearLayout card = UiTheme.card(this);

            LinearLayout header = UiTheme.horizontal(this);
            if (entry.canUninstall) {
                CheckBox cb = new CheckBox(this);
                cb.setChecked(selectedPackages.contains(entry.packageName));
                cb.setButtonTintList(ColorStateList.valueOf(UiTheme.ORANGE));
                cb.setOnCheckedChangeListener((buttonView, isChecked) -> {
                    if (isChecked) {
                        selectedPackages.add(entry.packageName);
                    } else {
                        selectedPackages.remove(entry.packageName);
                    }
                    updateBatchControls();
                });
                header.addView(cb);
            }
            TextView title = UiTheme.text(this, entry.label, 15, UiTheme.TEXT_PRIMARY, true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            header.addView(title, lp);

            String badgeLabel = !entry.enabled ? "DISABLED" : (entry.systemApp ? "SYSTEM" : "USER");
            int badgeColor = !entry.enabled ? UiTheme.TEXT_MUTED
                    : (entry.isBloatware() ? UiTheme.AMBER : UiTheme.GREEN);
            header.addView(UiTheme.badge(this, badgeLabel, badgeColor));
            UiTheme.add(this, card, header, 3);

            UiTheme.add(this, card, UiTheme.text(this, entry.packageName, 12, UiTheme.TEXT_MUTED, false), 4);
            if (entry.bloatReason != null) {
                UiTheme.add(this, card, UiTheme.text(this, entry.bloatReason, 12, UiTheme.ORANGE, false), 6);
            }

            LinearLayout actions = UiTheme.horizontal(this);
            Button stopOrDisable = UiTheme.secondaryButton(this,
                    entry.systemApp ? "Force stop / Disable" : "Force stop / Info",
                    () -> openAppDetails(entry.packageName));
            stopOrDisable.setTextSize(13);
            LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            actions.addView(stopOrDisable, btnLp);

            if (entry.canUninstall) {
                Button uninstall = UiTheme.primaryButton(this,
                        entry.updatedSystemApp ? "Uninstall updates" : "Uninstall",
                        () -> requestUninstall(entry.packageName));
                uninstall.setTextSize(13);
                LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                uLp.leftMargin = UiTheme.dp(this, 8);
                actions.addView(uninstall, uLp);
            }

            UiTheme.add(this, card, actions, 0);
            UiTheme.add(this, appListContainer, card, 8);
        }
    }

    private void openAppDetails(String packageName) {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            i.setData(Uri.parse("package:" + packageName));
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "Could not open app settings for " + packageName, Toast.LENGTH_SHORT).show();
        }
    }

    private void requestUninstall(String packageName) {
        try {
            Intent i = new Intent(Intent.ACTION_DELETE);
            i.setData(Uri.parse("package:" + packageName));
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "Could not start uninstall for " + packageName, Toast.LENGTH_SHORT).show();
        }
    }

    private void selectAllUninstallable() {
        for (AppInspector.AppEntry entry : currentCategoryEntries()) {
            if (entry.canUninstall) {
                selectedPackages.add(entry.packageName);
            }
        }
        renderAppList();
        updateBatchControls();
    }

    private void clearSelectedApps() {
        selectedPackages.clear();
        renderAppList();
        updateBatchControls();
    }

    private void updateBatchControls() {
        if (batchUninstallBtn == null) return;
        int count = selectedPackages.size();
        batchUninstallBtn.setVisibility(count > 0 ? View.VISIBLE : View.GONE);
        batchUninstallBtn.setText("Uninstall selected (" + count + ")");
    }

    private void startBatchUninstall() {
        if (selectedPackages.isEmpty()) return;
        uninstallQueue.clear();
        uninstallQueue.addAll(selectedPackages);
        batchTotal = uninstallQueue.size();
        launchNextBatchUninstall();
    }

    private void launchNextBatchUninstall() {
        String pkg = uninstallQueue.poll();
        if (pkg == null) {
            selectedPackages.clear();
            scanAppsAndRender();
            Toast.makeText(this, "Batch uninstall finished (" + batchTotal + " processed)", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Intent i = new Intent(Intent.ACTION_DELETE);
            i.setData(Uri.parse("package:" + pkg));
            i.putExtra(Intent.EXTRA_RETURN_RESULT, true);
            startActivityForResult(i, REQ_BATCH_UNINSTALL);
        } catch (Exception e) {
            launchNextBatchUninstall();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_BATCH_UNINSTALL) {
            launchNextBatchUninstall();
        } else if (requestCode == REQ_DEVICE_ADMIN) {
            refreshIntruderUi();
        } else if (requestCode == REQ_INSTALL_UNKNOWN_SOURCES) {
            if (pendingInstallApkUri != null && UpdateManager.canInstallPackages(this)) {
                Uri uri = pendingInstallApkUri;
                pendingInstallApkUri = null;
                launchApkInstaller(uri);
            }
        } else if (requestCode == REQ_HASH_FILE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            computeAndShowFileHash(data.getData());
        } else if (requestCode == REQ_PICK_IMAGES_FOR_PDF && resultCode == RESULT_OK && data != null) {
            pendingPdfImages.clear();
            if (data.getClipData() != null) {
                for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                    Uri u = data.getClipData().getItemAt(i).getUri();
                    if (u != null) pendingPdfImages.add(u);
                }
            } else if (data.getData() != null) {
                pendingPdfImages.add(data.getData());
            }
            if (!pendingPdfImages.isEmpty()) {
                createPdfDocument(REQ_CREATE_IMAGE_PDF, "ForgeSentinel_Images.pdf");
            }
        } else if (requestCode == REQ_CREATE_IMAGE_PDF && resultCode == RESULT_OK && data != null && data.getData() != null) {
            runImagesToPdf(data.getData());
        } else if (requestCode == REQ_OPEN_TEXT_EDITOR && resultCode == RESULT_OK && data != null && data.getData() != null) {
            openUriInTextEditor(data.getData());
        } else if (requestCode == REQ_CREATE_TEXT_PDF && resultCode == RESULT_OK && data != null && data.getData() != null) {
            runTextToPdf(data.getData());
        } else if (requestCode == REQ_PICK_CLOUD_TREE && resultCode == RESULT_OK && data != null) {
            Uri treeUri = data.getData();
            if (treeUri != null) {
                int flags = data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                try {
                    getContentResolver().takePersistableUriPermission(treeUri,
                            flags == 0 ? (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION) : flags);
                } catch (SecurityException ignored) {
                    // Some providers do not support persistable flags; store URI anyway.
                }
                String label = treeUri.getLastPathSegment() != null ? treeUri.getLastPathSegment() : treeUri.toString();
                BackupConfig.setSafTree(this, treeUri.toString(), label);
                refreshBackupUi();
                Toast.makeText(this, "Cloud folder linked", Toast.LENGTH_SHORT).show();
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_BACKUP_PERMISSIONS) {
            startBackupTransfer(false);
        } else if (requestCode == REQ_NOTIF_PERMISSION) {
            startSentinelService();
        } else if (requestCode == REQ_INTRUDER_PERMISSIONS || requestCode == REQ_STARTUP_PERMISSIONS) {
            refreshIntruderUi();
            if (requestCode == REQ_STARTUP_PERMISSIONS && !IntruderConfig.isSetupCompleted(this)) {
                showStartupSetupWizard();
            }
        }
    }

    private void pickCloudFolder() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(intent, REQ_PICK_CLOUD_TREE);
        } catch (Exception e) {
            Toast.makeText(this, "No folder picker available on this device", Toast.LENGTH_SHORT).show();
        }
    }

    private void showWebDavDialog() {
        LinearLayout box = UiTheme.vertical(this);
        int p = UiTheme.dp(this, 16);
        box.setPadding(p, p, p, 0);

        EditText urlInput = new EditText(this);
        urlInput.setHint("https://cloud.example.com/remote.php/dav/files/user");
        urlInput.setText(BackupConfig.getWebDavUrl(this));
        urlInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        box.addView(urlInput);

        EditText userInput = new EditText(this);
        userInput.setHint("Username (optional)");
        userInput.setText(BackupConfig.getWebDavUser(this));
        box.addView(userInput);

        EditText tokenInput = new EditText(this);
        tokenInput.setHint("App password / token (optional)");
        tokenInput.setText(BackupConfig.getWebDavToken(this));
        tokenInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        box.addView(tokenInput);

        new AlertDialog.Builder(this)
                .setTitle("Link WebDAV / Nextcloud")
                .setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    String url = urlInput.getText().toString().trim();
                    if (url.isEmpty()) {
                        Toast.makeText(this, "Server URL cannot be empty", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    BackupConfig.setWebDav(this, url, userInput.getText().toString().trim(), tokenInput.getText().toString());
                    refreshBackupUi();
                    Toast.makeText(this, "WebDAV cloud linked", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void refreshBackupUi() {
        if (backupDestBadge == null) return;
        BackupConfig.DestinationType type = BackupConfig.getDestinationType(this);
        if (type == BackupConfig.DestinationType.SAF_TREE) {
            UiTheme.updateBadge(this, backupDestBadge, "LINKED", UiTheme.GREEN);
            backupDestText.setText("Cloud Folder: " + BackupConfig.getSafLabel(this) + "\nSaves into /ForgeSentinelBackup/");
            unlinkCloudBtn.setVisibility(View.VISIBLE);
        } else if (type == BackupConfig.DestinationType.WEBDAV) {
            UiTheme.updateBadge(this, backupDestBadge, "WEBDAV", UiTheme.GREEN);
            backupDestText.setText("WebDAV Endpoint: " + BackupConfig.getWebDavUrl(this) + "\nUploads into /ForgeSentinelBackup/");
            unlinkCloudBtn.setVisibility(View.VISIBLE);
        } else {
            UiTheme.updateBadge(this, backupDestBadge, "NOT LINKED", UiTheme.AMBER);
            backupDestText.setText("Link a cloud drive folder (Drive, OneDrive, Nextcloud) or WebDAV server.");
            unlinkCloudBtn.setVisibility(View.GONE);
        }
        if (!backupRunning && backupStatusText != null) {
            backupStatusText.setText(BackupConfig.getLastBackupSummary(this));
        }
    }

    private void startBackupTransfer(boolean silentIfUnpermitted) {
        if (backupRunning) return;
        if (BackupConfig.getDestinationType(this) == BackupConfig.DestinationType.NONE) {
            if (!silentIfUnpermitted) {
                Toast.makeText(this, "Link a cloud destination first", Toast.LENGTH_SHORT).show();
            }
            return;
        }

        List<String> missingPerms = collectMissingBackupPermissions();
        if (!missingPerms.isEmpty()) {
            if (!silentIfUnpermitted) {
                requestPermissions(missingPerms.toArray(new String[0]), REQ_BACKUP_PERMISSIONS);
            }
            return;
        }

        backupRunning = true;
        backupCancelFlag.set(false);
        if (startBackupBtn != null) startBackupBtn.setEnabled(false);
        if (cancelBackupBtn != null) cancelBackupBtn.setVisibility(View.VISIBLE);
        if (backupProgressBar != null) {
            backupProgressBar.setVisibility(View.VISIBLE);
            backupProgressBar.setProgress(0);
        }
        if (backupStatusText != null) {
            backupStatusText.setText("Scanning selected phone categories…");
        }

        backupExecutor.execute(() -> BackupEngine.runBackup(this, backupCancelFlag, new BackupEngine.Listener() {
            @Override
            public void onProgress(int processed, int total, String currentLabel, long bytesTransferred) {
                handler.post(() -> {
                    if (backupProgressBar != null && total > 0) {
                        backupProgressBar.setProgress((int) Math.round(100.0 * processed / total));
                    }
                    if (backupStatusText != null) {
                        backupStatusText.setText("Transferring (" + processed + "/" + total + "): " + currentLabel);
                    }
                });
            }

            @Override
            public void onFinished(String summary, boolean cancelled) {
                handler.post(() -> {
                    backupRunning = false;
                    if (startBackupBtn != null) startBackupBtn.setEnabled(true);
                    if (cancelBackupBtn != null) cancelBackupBtn.setVisibility(View.GONE);
                    if (backupProgressBar != null) backupProgressBar.setVisibility(View.GONE);
                    if (backupStatusText != null) backupStatusText.setText(summary);
                    Toast.makeText(MainActivity.this, summary, Toast.LENGTH_SHORT).show();
                });
            }
        }));
    }

    private List<String> collectMissingBackupPermissions() {
        List<String> missing = new ArrayList<>();
        if (BackupConfig.isCategoryEnabled(this, BackupConfig.Category.CONTACTS)
                && checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.READ_CONTACTS);
        }
        if (Build.VERSION.SDK_INT >= 33) {
            if (BackupConfig.isCategoryEnabled(this, BackupConfig.Category.PHOTOS)
                    && checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.READ_MEDIA_IMAGES);
            }
            if (BackupConfig.isCategoryEnabled(this, BackupConfig.Category.VIDEOS)
                    && checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.READ_MEDIA_VIDEO);
            }
            if (BackupConfig.isCategoryEnabled(this, BackupConfig.Category.AUDIO)
                    && checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.READ_MEDIA_AUDIO);
            }
        } else {
            boolean needsLegacyStorage = BackupConfig.isCategoryEnabled(this, BackupConfig.Category.PHOTOS)
                    || BackupConfig.isCategoryEnabled(this, BackupConfig.Category.VIDEOS)
                    || BackupConfig.isCategoryEnabled(this, BackupConfig.Category.DOCUMENTS)
                    || BackupConfig.isCategoryEnabled(this, BackupConfig.Category.AUDIO);
            if (needsLegacyStorage
                    && checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.READ_EXTERNAL_STORAGE);
            }
        }
        return missing;
    }

    private void updateSeverityBadge(TextView badge, DiagnosticSnapshot.Severity sev, String label) {
        int color = sev == DiagnosticSnapshot.Severity.CRITICAL ? UiTheme.RED
                : (sev == DiagnosticSnapshot.Severity.WARN ? UiTheme.AMBER : UiTheme.GREEN);
        UiTheme.updateBadge(this, badge, label, color);
    }

    private void showScanDialog() {
        refresh();
        DiagnosticSnapshot s = latestSnapshot;
        if (s == null) return;
        new AlertDialog.Builder(this)
                .setTitle("Device diagnostic snapshot")
                .setMessage(ReportFormatter.format(s, appVersion))
                .setPositiveButton("Close", null)
                .setNeutralButton("Copy", (d, w) -> copyReport())
                .show();
    }

    private void copyReport() {
        if (latestSnapshot == null) refresh();
        String report = ReportFormatter.format(latestSnapshot, appVersion);
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("Forge Sentinel Report", report));
            Toast.makeText(this, "Diagnostic report copied to clipboard", Toast.LENGTH_SHORT).show();
        }
    }

    private void shareReport() {
        if (latestSnapshot == null) refresh();
        String report = ReportFormatter.format(latestSnapshot, appVersion);
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, "Forge Sentinel Mobile " + appVersion + " Diagnostic Report");
        send.putExtra(Intent.EXTRA_TEXT, report);
        try {
            startActivity(Intent.createChooser(send, "Share diagnostic report"));
        } catch (Exception e) {
            Toast.makeText(this, "No sharing app available", Toast.LENGTH_SHORT).show();
        }
    }

    private void openSetting(String action) {
        try {
            startActivity(new Intent(action));
        } catch (Exception e) {
            new AlertDialog.Builder(this)
                    .setMessage("This settings screen is not available on your device.")
                    .setPositiveButton("OK", null)
                    .show();
        }
    }

    private void startUpdateButtonShine() {
        if (updateActionBtn == null) return;
        stopUpdateButtonShine();
        ArgbEvaluator eval = new ArgbEvaluator();
        updateShineAnimator = ValueAnimator.ofFloat(0f, 1f, 0f);
        updateShineAnimator.setDuration(1100);
        updateShineAnimator.setRepeatCount(ValueAnimator.INFINITE);
        updateShineAnimator.addUpdateListener(anim -> {
            float f = (float) anim.getAnimatedValue();
            int fill = (int) eval.evaluate(f, UiTheme.ORANGE, 0xFFFFAE33);
            int stroke = (int) eval.evaluate(f, 0xFFFF9E44, 0xFFFFFFFF);
            android.graphics.drawable.GradientDrawable gd = UiTheme.rounded(fill, 12, MainActivity.this);
            gd.setStroke(UiTheme.dp(MainActivity.this, 2), stroke);
            updateActionBtn.setBackground(gd);
            float scale = 1.0f + (0.025f * f);
            updateActionBtn.setScaleX(scale);
            updateActionBtn.setScaleY(scale);
        });
        updateShineAnimator.start();
    }

    private void stopUpdateButtonShine() {
        if (updateShineAnimator != null) {
            updateShineAnimator.cancel();
            updateShineAnimator = null;
        }
        if (updateActionBtn != null) {
            updateActionBtn.setScaleX(1.0f);
            updateActionBtn.setScaleY(1.0f);
            updateActionBtn.setBackground(UiTheme.rounded(UiTheme.ORANGE, 8, this));
        }
    }

    private void onUpdateButtonClick() {
        if (updateBusy) return;
        if (availableRelease != null && availableRelease.updateAvailable) {
            downloadAndInstallUpdate(availableRelease);
        } else {
            checkForUpdates(false);
        }
    }

    private void checkForUpdates(boolean silent) {
        if (updateBusy) return;
        updateBusy = true;
        if (!silent && updateBadge != null) {
            UiTheme.updateBadge(this, updateBadge, "CHECKING", UiTheme.ORANGE);
            updateStatusText.setText("Checking " + UpdateManager.getRepo(this) + "…");
            updateActionBtn.setText("Checking...");
            updateActionBtn.setEnabled(false);
        }

        updateExecutor.execute(() -> {
            try {
                UpdateManager.ReleaseInfo info = UpdateManager.checkLatestSync(this, appVersion);
                handler.post(() -> {
                    updateBusy = false;
                    availableRelease = info;
                    if (updateActionBtn != null) updateActionBtn.setEnabled(true);
                    if (info.updateAvailable) {
                        UiTheme.updateBadge(this, updateBadge, "Update Available: " + info.tagName, UiTheme.ORANGE);
                        updateStatusText.setText("New release " + info.tagName + " ready (" + info.apkName + ").");
                        updateActionBtn.setText("Update to " + info.tagName);
                        startUpdateButtonShine();
                    } else {
                        stopUpdateButtonShine();
                        UiTheme.updateBadge(this, updateBadge, "UP TO DATE", UiTheme.GREEN);
                        updateStatusText.setText("You are on the latest release (" + appVersion + ").");
                        updateActionBtn.setText("Up to Date");
                    }
                });
            } catch (Exception e) {
                handler.post(() -> {
                    updateBusy = false;
                    if (updateActionBtn != null) updateActionBtn.setEnabled(true);
                    if (!silent && updateBadge != null) {
                        UiTheme.updateBadge(this, updateBadge, "RETRY", UiTheme.AMBER);
                        updateStatusText.setText(e.getMessage() != null ? e.getMessage() : "Update check failed.");
                        updateActionBtn.setText("Retry Update Check");
                    }
                });
            }
        });
    }

    private void downloadAndInstallUpdate(UpdateManager.ReleaseInfo release) {
        stopUpdateButtonShine();
        updateBusy = true;
        UiTheme.updateBadge(this, updateBadge, "DOWNLOADING", UiTheme.ORANGE);
        updateSegmentBar.reset();
        updateSegmentBar.setVisibility(View.VISIBLE);
        updateActionBtn.setEnabled(false);
        updateActionBtn.setText("Downloading (0%)");
        updateStatusText.setText("Downloading " + release.apkName + "…");

        updateExecutor.execute(() -> {
            try {
                Uri apkUri = UpdateManager.downloadAndVerifySync(this, release, appVersion, new UpdateManager.DownloadListener() {
                    @Override
                    public void onProgress(int percent, long downloadedBytes, long totalBytes) {
                        handler.post(() -> {
                            updateSegmentBar.setOverallPercent(percent);
                            updateActionBtn.setText("Downloading (" + percent + "%)");
                            updateStatusText.setText("Downloading " + release.tagName + " (" + percent + "%)…");
                        });
                    }

                    @Override
                    public void onComplete(Uri uri, String error) {}
                });
                handler.post(() -> {
                    updateBusy = false;
                    updateSegmentBar.setOverallPercent(100);
                    updateActionBtn.setEnabled(true);
                    updateActionBtn.setText("Installing & Restarting...");
                    UiTheme.updateBadge(this, updateBadge, "READY TO INSTALL", UiTheme.GREEN);
                    updateStatusText.setText("Verified " + release.tagName + ". Installing…");
                    launchApkInstaller(apkUri);
                });
            } catch (Exception e) {
                handler.post(() -> {
                    updateBusy = false;
                    updateSegmentBar.setVisibility(View.GONE);
                    updateActionBtn.setEnabled(true);
                    updateActionBtn.setText("Retry Update");
                    UiTheme.updateBadge(this, updateBadge, "FAILED", UiTheme.RED);
                    updateStatusText.setText(e.getMessage() != null ? e.getMessage() : "Update download failed.");
                });
            }
        });
    }

    private void launchApkInstaller(Uri apkUri) {
        if (!UpdateManager.canInstallPackages(this)) {
            pendingInstallApkUri = apkUri;
            new AlertDialog.Builder(this)
                    .setTitle("Allow app installs")
                    .setMessage("Grant Forge Sentinel permission to install updates from this source, then return to complete installation.")
                    .setPositiveButton("Open settings", (d, w) -> {
                        try {
                            startActivityForResult(UpdateManager.installPermissionIntent(this), REQ_INSTALL_UNKNOWN_SOURCES);
                        } catch (Exception e) {
                            Toast.makeText(this, "Could not open install permission settings", Toast.LENGTH_SHORT).show();
                        }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
            return;
        }
        try {
            startActivity(UpdateManager.installApkIntent(apkUri));
        } catch (Exception e) {
            Toast.makeText(this, "Could not launch APK installer", Toast.LENGTH_SHORT).show();
        }
    }

    private void showUpdateRepoDialog() {
        LinearLayout box = UiTheme.vertical(this);
        int p = UiTheme.dp(this, 16);
        box.setPadding(p, p, p, 0);

        EditText repoInput = new EditText(this);
        repoInput.setHint("owner/repo (e.g. Beans-Melon/Forge-Sentinel-Mobile)");
        repoInput.setText(UpdateManager.getRepo(this));
        UiTheme.add(this, box, repoInput, 8);

        EditText tokenInput = new EditText(this);
        tokenInput.setHint("Optional GitHub token (private repos / higher rate limit)");
        tokenInput.setText(UpdateManager.getToken(this));
        tokenInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        box.addView(tokenInput);

        new AlertDialog.Builder(this)
                .setTitle("GitHub update source")
                .setView(box)
                .setPositiveButton("Save & check", (d, w) -> {
                    UpdateManager.setConfig(this, repoInput.getText().toString(), tokenInput.getText().toString());
                    availableRelease = null;
                    checkForUpdates(false);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void openFileManagerDialog() {
        startActivity(new Intent(this, FileManagerActivity.class));
    }

    private void openCalculatorDialog() {
        LinearLayout root = UiTheme.vertical(this);
        int p = UiTheme.dp(this, 14);
        root.setPadding(p, p, p, p);
        root.setBackgroundColor(UiTheme.BG);

        EditText exprInput = new EditText(this);
        exprInput.setHint("e.g. (128 * 1024) / sqrt(16) + 2^8");
        exprInput.setTextColor(UiTheme.TEXT_PRIMARY);
        exprInput.setHintTextColor(UiTheme.TEXT_MUTED);
        UiTheme.add(this, root, exprInput, 6);

        TextView resultView = UiTheme.text(this, "= 0", 22, UiTheme.ORANGE, true);
        UiTheme.add(this, root, resultView, 10);

        String[][] rows = {
                {"7", "8", "9", "/"},
                {"4", "5", "6", "*"},
                {"1", "2", "3", "-"},
                {"0", ".", "(", ")"},
                {"sqrt(", "^", "C", "+"}
        };
        for (String[] rowKeys : rows) {
            LinearLayout row = UiTheme.horizontal(this);
            for (int i = 0; i < rowKeys.length; i++) {
                String k = rowKeys[i];
                Button b = UiTheme.secondaryButton(this, k, () -> {
                    if ("C".equals(k)) {
                        exprInput.setText("");
                        resultView.setText("= 0");
                    } else {
                        exprInput.append(k);
                    }
                });
                b.setTextSize(13);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                if (i > 0) lp.leftMargin = UiTheme.dp(this, 4);
                row.addView(b, lp);
            }
            UiTheme.add(this, root, row, 4);
        }

        UiTheme.add(this, root, UiTheme.primaryButton(this, "Calculate (=)", () -> {
            try {
                resultView.setText("= " + CalculatorEngine.evaluateFormatted(exprInput.getText().toString()));
            } catch (Exception e) {
                resultView.setText("Error: " + e.getMessage());
            }
        }), 10);

        TextView convOut = UiTheme.text(this, "Data size converter (enter a number above, tap unit):", 12, UiTheme.TEXT_MUTED, false);
        UiTheme.add(this, root, convOut, 6);
        LinearLayout unitRow = UiTheme.horizontal(this);
        String[] units = {"B", "KiB", "MiB", "GiB", "TiB"};
        for (int i = 0; i < units.length; i++) {
            String u = units[i];
            Button ub = UiTheme.secondaryButton(this, u, () -> {
                try {
                    double v = CalculatorEngine.evaluate(exprInput.getText().toString());
                    convOut.setText(CalculatorEngine.convertDataSize(v, u));
                } catch (Exception e) {
                    convOut.setText("Enter a valid number first.");
                }
            });
            ub.setTextSize(11);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = UiTheme.dp(this, 4);
            unitRow.addView(ub, lp);
        }
        UiTheme.add(this, root, unitRow, 6);

        LinearLayout extraUnitRow = UiTheme.horizontal(this);
        String[] extraUnits = {"°C", "°F", "km", "mi", "kg", "lb"};
        for (int i = 0; i < extraUnits.length; i++) {
            String u = extraUnits[i];
            Button eb = UiTheme.compactButton(this, u, () -> {
                try {
                    double v = CalculatorEngine.evaluate(exprInput.getText().toString());
                    if ("°C".equals(u) || "°F".equals(u)) {
                        convOut.setText(CalculatorEngine.convertTemperature(v, "°C".equals(u) ? "C" : "F"));
                    } else if ("km".equals(u) || "mi".equals(u)) {
                        convOut.setText(CalculatorEngine.convertLength(v, u));
                    } else {
                        convOut.setText(CalculatorEngine.convertWeight(v, u));
                    }
                } catch (Exception e) {
                    convOut.setText("Enter a valid number first.");
                }
            });
            eb.setTextSize(11);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = UiTheme.dp(this, 4);
            extraUnitRow.addView(eb, lp);
        }
        UiTheme.add(this, root, extraUnitRow, 0);

        new AlertDialog.Builder(this)
                .setTitle("Calculator & Data Converter")
                .setView(root)
                .setPositiveButton("Close", null)
                .show();
    }

    private void startImagesToPdf() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("image/*");
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            startActivityForResult(i, REQ_PICK_IMAGES_FOR_PDF);
        } catch (Exception e) {
            Toast.makeText(this, "No image picker available", Toast.LENGTH_SHORT).show();
        }
    }

    private void createPdfDocument(int reqCode, String defaultName) {
        try {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/pdf");
            i.putExtra(Intent.EXTRA_TITLE, defaultName);
            startActivityForResult(i, reqCode);
        } catch (Exception e) {
            Toast.makeText(this, "Cannot open PDF save dialog", Toast.LENGTH_SHORT).show();
        }
    }

    private void runImagesToPdf(Uri outputUri) {
        Toast.makeText(this, "Generating PDF…", Toast.LENGTH_SHORT).show();
        backupExecutor.execute(() -> {
            try {
                int pages = PdfConverter.imagesToPdf(this, pendingPdfImages, outputUri);
                handler.post(() -> Toast.makeText(this, "Saved PDF (" + pages + " page(s))", Toast.LENGTH_LONG).show());
            } catch (Exception e) {
                handler.post(() -> Toast.makeText(this, "PDF failed: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        });
    }

    private void runTextToPdf(Uri outputUri) {
        Toast.makeText(this, "Generating PDF…", Toast.LENGTH_SHORT).show();
        backupExecutor.execute(() -> {
            try {
                int pages = PdfConverter.textToPdf(this, pendingPdfText, outputUri);
                handler.post(() -> Toast.makeText(this, "Saved PDF (" + pages + " page(s))", Toast.LENGTH_LONG).show());
            } catch (Exception e) {
                handler.post(() -> Toast.makeText(this, "PDF failed: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        });
    }

    private void pickTextFileForEditor() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("text/*");
            startActivityForResult(i, REQ_OPEN_TEXT_EDITOR);
        } catch (Exception e) {
            Toast.makeText(this, "No file picker available", Toast.LENGTH_SHORT).show();
        }
    }

    private void openUriInTextEditor(Uri uri) {
        StringBuilder sb = new StringBuilder();
        try (InputStream in = getContentResolver().openInputStream(uri);
             BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append("\n");
            }
        } catch (Exception e) {
            Toast.makeText(this, "Could not read file", Toast.LENGTH_SHORT).show();
            return;
        }
        openTextEditorDialog("Document", sb.toString(), null, null);
    }

    private void openTextEditorDialog(String title, String initialText, File backingFile, Runnable onSaved) {
        LinearLayout box = UiTheme.vertical(this);
        int p = UiTheme.dp(this, 12);
        box.setPadding(p, p, p, 0);
        box.setBackgroundColor(UiTheme.BG);

        EditText editor = new EditText(this);
        editor.setText(initialText);
        editor.setTextColor(UiTheme.TEXT_PRIMARY);
        editor.setTypeface(Typeface.MONOSPACE);
        editor.setTextSize(13);
        editor.setMinLines(10);
        editor.setMaxLines(18);
        editor.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
        box.addView(editor);

        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle("Editor: " + title)
                .setView(box)
                .setNeutralButton("Export PDF", (d, w) -> {
                    pendingPdfText = editor.getText().toString();
                    createPdfDocument(REQ_CREATE_TEXT_PDF, title + ".pdf");
                })
                .setNegativeButton("Close", null);

        if (backingFile != null) {
            b.setPositiveButton("Save", (d, w) -> {
                try (FileOutputStream fos = new FileOutputStream(backingFile, false)) {
                    fos.write(editor.getText().toString().getBytes(StandardCharsets.UTF_8));
                    Toast.makeText(this, "Saved " + backingFile.getName(), Toast.LENGTH_SHORT).show();
                    if (onSaved != null) onSaved.run();
                } catch (Exception e) {
                    Toast.makeText(this, "Save failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                }
            });
        } else {
            b.setPositiveButton("Copy text", (d, w) -> {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText(title, editor.getText().toString()));
                    Toast.makeText(this, "Copied to clipboard", Toast.LENGTH_SHORT).show();
                }
            });
        }
        b.show();
    }

    private String readFileTextSafe(File f) {
        StringBuilder sb = new StringBuilder();
        try (FileInputStream fis = new FileInputStream(f);
             BufferedReader br = new BufferedReader(new InputStreamReader(fis, StandardCharsets.UTF_8))) {
            String line;
            int lines = 0;
            while ((line = br.readLine()) != null && lines < 1500) {
                sb.append(line).append("\n");
                lines++;
            }
        } catch (Exception e) {
            return "Unable to read as UTF-8 text: " + e.getMessage();
        }
        return sb.toString();
    }

    private void runSpeedTest() {
        if (toolsLatencyText != null) {
            toolsLatencyText.setText("Running 3x ping + 2 MB speed probe…");
        }
        refreshToolsNetwork();
        updateExecutor.execute(() -> {
            String res = MobileTools.runSpeedAndPingTest();
            handler.post(() -> {
                if (toolsLatencyText != null) {
                    toolsLatencyText.setText(res);
                }
            });
        });
    }

    private void openPasswordGeneratorDialog() {
        LinearLayout box = UiTheme.vertical(this);
        int p = UiTheme.dp(this, 14);
        box.setPadding(p, p, p, p);
        box.setBackgroundColor(UiTheme.BG);

        final int[] len = {16};
        TextView out = UiTheme.text(this, "", 16, UiTheme.ORANGE, true);
        out.setTypeface(Typeface.MONOSPACE);
        UiTheme.add(this, box, out, 8);

        CheckBox up = new CheckBox(this);
        up.setText("Uppercase (A-Z)");
        up.setTextColor(UiTheme.TEXT_PRIMARY);
        up.setChecked(true);
        up.setButtonTintList(ColorStateList.valueOf(UiTheme.ORANGE));

        CheckBox lo = new CheckBox(this);
        lo.setText("Lowercase (a-z)");
        lo.setTextColor(UiTheme.TEXT_PRIMARY);
        lo.setChecked(true);
        lo.setButtonTintList(ColorStateList.valueOf(UiTheme.ORANGE));

        CheckBox dg = new CheckBox(this);
        dg.setText("Digits (2-9)");
        dg.setTextColor(UiTheme.TEXT_PRIMARY);
        dg.setChecked(true);
        dg.setButtonTintList(ColorStateList.valueOf(UiTheme.ORANGE));

        CheckBox sy = new CheckBox(this);
        sy.setText("Symbols (!@#$%^&*)");
        sy.setTextColor(UiTheme.TEXT_PRIMARY);
        sy.setChecked(true);
        sy.setButtonTintList(ColorStateList.valueOf(UiTheme.ORANGE));

        UiTheme.add(this, box, up, 2);
        UiTheme.add(this, box, lo, 2);
        UiTheme.add(this, box, dg, 2);
        UiTheme.add(this, box, sy, 8);

        Runnable regen = () -> out.setText(MobileTools.generatePassword(
                len[0], up.isChecked(), lo.isChecked(), dg.isChecked(), sy.isChecked()));

        LinearLayout lenRow = UiTheme.horizontal(this);
        int[] lengths = {12, 16, 24, 32};
        for (int i = 0; i < lengths.length; i++) {
            int lVal = lengths[i];
            Button lb = UiTheme.compactButton(this, lVal + " ch", () -> {
                len[0] = lVal;
                regen.run();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = UiTheme.dp(this, 4);
            lenRow.addView(lb, lp);
        }
        UiTheme.add(this, box, lenRow, 8);
        UiTheme.add(this, box, UiTheme.primaryButton(this, "Generate new", regen), 0);
        regen.run();

        new AlertDialog.Builder(this)
                .setTitle("Secure Password Generator")
                .setView(box)
                .setPositiveButton("Copy", (d, w) -> {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("Password", out.getText().toString()));
                        Toast.makeText(this, "Password copied to clipboard", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void openApkExtractorDialog() {
        AppInspector.ScanResult scan = latestAppScan != null ? latestAppScan : AppInspector.scan(this);
        List<AppInspector.AppEntry> apps = scan.userApps;
        if (apps.isEmpty()) {
            Toast.makeText(this, "No user-installed apps found to export.", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] labels = new String[apps.size()];
        for (int i = 0; i < apps.size(); i++) {
            labels[i] = apps.get(i).label + "\n" + apps.get(i).packageName;
        }
        new AlertDialog.Builder(this)
                .setTitle("Export App APK (" + apps.size() + ")")
                .setItems(labels, (d, which) -> {
                    AppInspector.AppEntry chosen = apps.get(which);
                    Toast.makeText(this, "Exporting " + chosen.label + "…", Toast.LENGTH_SHORT).show();
                    backupExecutor.execute(() -> {
                        try {
                            File out = MobileTools.exportAppApk(this, chosen.packageName);
                            handler.post(() -> Toast.makeText(this,
                                    "Saved " + out.getName() + " (" + MobileTools.formatSize(out.length()) + ")",
                                    Toast.LENGTH_LONG).show());
                        } catch (Exception e) {
                            handler.post(() -> Toast.makeText(this, "Export failed: " + e.getMessage(), Toast.LENGTH_LONG).show());
                        }
                    });
                })
                .setPositiveButton("Close", null)
                .show();
    }

    private void openVoiceRecorderDialog() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_INTRUDER_PERMISSIONS);
            Toast.makeText(this, "Grant Microphone permission, then tap Voice Memo Recorder again.", Toast.LENGTH_LONG).show();
            return;
        }

        LinearLayout box = UiTheme.vertical(this);
        int p = UiTheme.dp(this, 16);
        box.setPadding(p, p, p, p);
        box.setBackgroundColor(UiTheme.BG);

        TextView timerText = UiTheme.text(this, "00:00  ·  Ready", 20, UiTheme.ORANGE, true);
        UiTheme.add(this, box, timerText, 10);

        final android.media.MediaRecorder[] rec = {null};
        final File[] outFile = {null};
        final boolean[] recording = {false};
        final long[] startMs = {0L};

        Button toggleBtn = UiTheme.primaryButton(this, "Start Recording", null);
        UiTheme.add(this, box, toggleBtn, 0);

        final Runnable[] tickRef = new Runnable[1];
        tickRef[0] = () -> {
            if (recording[0]) {
                long sec = (System.currentTimeMillis() - startMs[0]) / 1000L;
                timerText.setText(String.format(Locale.US, "%02d:%02d  ·  Recording…", sec / 60, sec % 60));
                handler.postDelayed(tickRef[0], 500);
            }
        };

        toggleBtn.setOnClickListener(v -> {
            if (!recording[0]) {
                try {
                    File dir = Environment.isExternalStorageManager()
                            ? new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "ForgeSentinel/VoiceMemos")
                            : new File(getFilesDir(), "voice_memos");
                    dir.mkdirs();
                    String name = "Memo_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".m4a";
                    outFile[0] = new File(dir, name);

                    android.media.MediaRecorder mr = new android.media.MediaRecorder();
                    mr.setAudioSource(android.media.MediaRecorder.AudioSource.MIC);
                    mr.setOutputFormat(android.media.MediaRecorder.OutputFormat.MPEG_4);
                    mr.setAudioEncoder(android.media.MediaRecorder.AudioEncoder.AAC);
                    mr.setAudioEncodingBitRate(128000);
                    mr.setAudioSamplingRate(44100);
                    mr.setOutputFile(outFile[0].getAbsolutePath());
                    mr.prepare();
                    mr.start();

                    rec[0] = mr;
                    recording[0] = true;
                    startMs[0] = System.currentTimeMillis();
                    toggleBtn.setText("Stop & Save");
                    handler.post(tickRef[0]);
                } catch (Exception e) {
                    Toast.makeText(this, "Recorder failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                }
            } else {
                recording[0] = false;
                handler.removeCallbacks(tickRef[0]);
                try {
                    if (rec[0] != null) {
                        rec[0].stop();
                        rec[0].release();
                        rec[0] = null;
                    }
                    timerText.setText("Saved: " + (outFile[0] != null ? outFile[0].getName() : "memo.m4a"));
                    toggleBtn.setText("Start New Recording");
                } catch (Exception e) {
                    Toast.makeText(this, "Save failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                }
            }
        });

        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle("Voice Memo Recorder")
                .setView(box)
                .setPositiveButton("Close", null)
                .create();
        d.setOnDismissListener(dialog -> {
            recording[0] = false;
            handler.removeCallbacks(tickRef[0]);
            if (rec[0] != null) {
                try {
                    rec[0].stop();
                } catch (Exception ignored) {}
                try {
                    rec[0].release();
                } catch (Exception ignored) {}
            }
        });
        d.show();
    }

    private void refreshToolsNetwork() {
        if (toolsNetworkBody != null) {
            toolsNetworkBody.setText(MobileTools.inspectNetwork(this));
        }
    }

    private void testToolsLatency() {
        if (toolsLatencyText != null) {
            toolsLatencyText.setText("Testing reachability…");
        }
        refreshToolsNetwork();
        updateExecutor.execute(() -> {
            String res = MobileTools.testConnectivityLatency();
            handler.post(() -> {
                if (toolsLatencyText != null) {
                    toolsLatencyText.setText(res);
                }
            });
        });
    }

    private void pickFileToHash() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, REQ_HASH_FILE);
        } catch (Exception e) {
            Toast.makeText(this, "No file picker available", Toast.LENGTH_SHORT).show();
        }
    }

    private void computeAndShowFileHash(Uri uri) {
        Toast.makeText(this, "Computing SHA-256 & MD5…", Toast.LENGTH_SHORT).show();
        backupExecutor.execute(() -> {
            try {
                MobileTools.FileHashes h = MobileTools.computeFileHashes(this, uri);
                String msg = "File: " + h.fileName + "\nSize: " + MobileTools.formatSize(h.sizeBytes)
                        + "\n\nSHA-256:\n" + h.sha256 + "\n\nMD5:\n" + h.md5;
                handler.post(() -> new AlertDialog.Builder(this)
                        .setTitle("File checksums")
                        .setMessage(msg)
                        .setPositiveButton("Close", null)
                        .setNeutralButton("Copy SHA-256", (d, w) -> {
                            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                            if (cm != null) {
                                cm.setPrimaryClip(ClipData.newPlainText("SHA-256", h.sha256));
                                Toast.makeText(this, "SHA-256 copied", Toast.LENGTH_SHORT).show();
                            }
                        })
                        .show());
            } catch (Exception e) {
                handler.post(() -> Toast.makeText(this, "Hash failed: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        });
    }

    private void scanLargestFiles() {
        if (toolsLargeFilesBody != null) {
            toolsLargeFilesBody.setText("Scanning MediaStore…");
        }
        backupExecutor.execute(() -> {
            List<MobileTools.LargeFile> files = MobileTools.findLargestFiles(this, 15);
            StringBuilder sb = new StringBuilder();
            if (files.isEmpty()) {
                sb.append("No files ≥ 10 MiB found (or media/storage permission not yet granted in Backup tab).");
            } else {
                for (int i = 0; i < files.size(); i++) {
                    MobileTools.LargeFile f = files.get(i);
                    sb.append(i + 1).append(". ").append(f.name)
                            .append(" — ").append(MobileTools.formatSize(f.sizeBytes)).append("\n");
                }
                sb.append("\nTap here or any item in the popup to open in FS File Manager.");
            }
            String result = sb.toString().trim();
            handler.post(() -> {
                if (toolsLargeFilesBody != null) {
                    toolsLargeFilesBody.setText(result);
                    if (!files.isEmpty()) {
                        toolsLargeFilesBody.setOnClickListener(v -> showLargeFilesPicker(files));
                    }
                }
                if (!files.isEmpty()) {
                    showLargeFilesPicker(files);
                }
            });
        });
    }

    private void showLargeFilesPicker(List<MobileTools.LargeFile> files) {
        String[] labels = new String[files.size()];
        for (int i = 0; i < files.size(); i++) {
            MobileTools.LargeFile f = files.get(i);
            labels[i] = (i + 1) + ". " + f.name + "  (" + MobileTools.formatSize(f.sizeBytes) + ")";
        }
        new AlertDialog.Builder(this)
                .setTitle("Large Files — Open in FS File Manager")
                .setItems(labels, (d, which) -> {
                    MobileTools.LargeFile f = files.get(which);
                    Intent i = new Intent(this, FileManagerActivity.class);
                    if (f.path != null && !f.path.isEmpty()) {
                        i.putExtra(FileManagerActivity.EXTRA_INITIAL_DIR, f.path);
                    }
                    i.putExtra(FileManagerActivity.EXTRA_INITIAL_SEARCH, f.name);
                    startActivity(i);
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void launchDeadPixelTest() {
        final int[] colors = {Color.RED, Color.GREEN, Color.BLUE, Color.WHITE, Color.BLACK};
        final String[] names = {"Red", "Green", "Blue", "White", "Black"};
        final int[] idx = {0};

        AlertDialog dialog = new AlertDialog.Builder(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen).create();
        LinearLayout screen = UiTheme.vertical(this);
        screen.setBackgroundColor(colors[0]);
        TextView hint = UiTheme.text(this, "Red (1/5) — Tap anywhere to cycle colors", 14, Color.WHITE, true);
        hint.setPadding(UiTheme.dp(this, 20), UiTheme.dp(this, 36), UiTheme.dp(this, 20), UiTheme.dp(this, 20));
        screen.addView(hint);

        screen.setOnClickListener(v -> {
            idx[0]++;
            if (idx[0] >= colors.length) {
                dialog.dismiss();
                return;
            }
            screen.setBackgroundColor(colors[idx[0]]);
            hint.setTextColor(colors[idx[0]] == Color.WHITE ? Color.BLACK : Color.WHITE);
            hint.setText(names[idx[0]] + " (" + (idx[0] + 1) + "/" + colors.length + ") — Tap to cycle");
        });
        dialog.setView(screen);
        dialog.show();
    }

    private void showAllSensorsDialog() {
        SensorManager sm = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        if (sm == null) {
            Toast.makeText(this, "Sensor service unavailable", Toast.LENGTH_SHORT).show();
            return;
        }
        List<Sensor> sensors = sm.getSensorList(Sensor.TYPE_ALL);
        StringBuilder sb = new StringBuilder();
        for (Sensor s : sensors) {
            sb.append("• ").append(s.getName()).append("\n  ")
                    .append(s.getVendor()).append(" · ").append(String.format(Locale.US, "%.2f mA", s.getPower())).append("\n");
        }
        new AlertDialog.Builder(this)
                .setTitle("Hardware sensors (" + sensors.size() + ")")
                .setMessage(sb.length() > 0 ? sb.toString().trim() : "No sensors reported.")
                .setPositiveButton("Close", null)
                .show();
    }

    private void toggleBackgroundService() {
        if (SentinelService.running) {
            Intent stop = new Intent(this, SentinelService.class);
            stop.setAction(SentinelService.ACTION_STOP);
            startService(stop);
            SentinelService.running = false;
            refreshBackgroundServiceUi();
            Toast.makeText(this, "Background monitor stopped", Toast.LENGTH_SHORT).show();
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF_PERMISSION);
            return;
        }
        startSentinelService();
    }

    private void startSentinelService() {
        startForegroundService(new Intent(this, SentinelService.class));
        SentinelService.running = true;
        refreshBackgroundServiceUi();
        Toast.makeText(this, "Forge Sentinel is now running in the background", Toast.LENGTH_SHORT).show();
    }

    private void refreshBackgroundServiceUi() {
        if (bgServiceBadge == null || bgServiceToggleBtn == null) return;
        boolean running = SentinelService.running;
        UiTheme.updateBadge(this, bgServiceBadge,
                running ? "ACTIVE" : "STOPPED",
                running ? UiTheme.GREEN : UiTheme.TEXT_MUTED);
        bgServiceToggleBtn.setText(running ? "Stop background monitor" : "Start background monitor");
        bgServiceStatusText.setText(running
                ? "Running in background (15s live telemetry notification)."
                : "Keeps live RAM, storage, battery & thermal monitoring active in the background.");
    }

    private void promptBiometricUnlock(boolean testOnly) {
        BiometricPrompt.Builder builder = new BiometricPrompt.Builder(this)
                .setTitle("Forge Sentinel Security")
                .setSubtitle(testOnly ? "Biometric verification test" : "Authenticate to unlock Forge Sentinel")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK
                        | BiometricManager.Authenticators.DEVICE_CREDENTIAL);

        BiometricPrompt prompt = builder.build();
        prompt.authenticate(new CancellationSignal(), getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
            @Override
            public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                handler.post(() -> {
                    if (rootContentView != null) {
                        rootContentView.setVisibility(View.VISIBLE);
                    }
                    if (testOnly) {
                        Toast.makeText(MainActivity.this, "Biometric verification succeeded", Toast.LENGTH_SHORT).show();
                    } else {
                        ReleaseNotes.showAfterUpdate(MainActivity.this, null);
                    }
                });
            }

            @Override
            public void onAuthenticationError(int errorCode, CharSequence errString) {
                handler.post(() -> {
                    if (testOnly) {
                        Toast.makeText(MainActivity.this, "Biometric test: " + errString, Toast.LENGTH_SHORT).show();
                    } else {
                        finish();
                    }
                });
            }
        });
    }

    private void requestIntruderAdmin() {
        if (IntruderConfig.isDeviceAdminActive(this)) {
            Toast.makeText(this, "Device Admin is already active", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Intent i = new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN);
            i.putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, IntruderConfig.adminComponent(this));
            i.putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "Allows Forge Sentinel to count failed lockscreen unlock attempts and trigger Intruder Guard after 3 wrong PINs.");
            startActivityForResult(i, REQ_DEVICE_ADMIN);
        } catch (Exception e) {
            Toast.makeText(this, "Could not open Device Admin prompt", Toast.LENGTH_SHORT).show();
        }
    }

    private void requestIntruderPermissions() {
        List<String> needed = new ArrayList<>();
        String[] perms = {
                Manifest.permission.CAMERA,
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.RECEIVE_SMS,
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
        };
        for (String p : perms) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) {
                needed.add(p);
            }
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (needed.isEmpty()) {
            Toast.makeText(this, "All Intruder Guard permissions are already granted", Toast.LENGTH_SHORT).show();
            return;
        }
        requestPermissions(needed.toArray(new String[0]), REQ_INTRUDER_PERMISSIONS);
    }

    private void showWebhookDialog() {
        EditText input = new EditText(this);
        input.setHint("https://your-endpoint.example.com/intruder-alert");
        input.setText(IntruderConfig.getAlertWebhookUrl(this));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        new AlertDialog.Builder(this)
                .setTitle("Intruder Alert Webhook URL")
                .setMessage("Forge Sentinel will POST JSON (device, failed attempts, GPS coordinates, Google Maps link, capture status) here on trigger.")
                .setView(input)
                .setPositiveButton("Save", (d, w) -> {
                    IntruderConfig.setAlertWebhookUrl(this, input.getText().toString());
                    refreshIntruderUi();
                    Toast.makeText(this, "Webhook saved", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void triggerTestIntruderCapture() {
        Intent svc = new Intent(this, IntruderCaptureService.class);
        svc.putExtra(IntruderCaptureService.EXTRA_ATTEMPTS, IntruderConfig.getThreshold(this));
        svc.putExtra(IntruderCaptureService.EXTRA_SIMULATED, true);
        startForegroundService(svc);
        Toast.makeText(this, "Running Intruder Capture test (front, rear, 5s video, GPS)…", Toast.LENGTH_LONG).show();
    }

    private void showIntruderEvidenceDialog() {
        List<File> events = IntruderConfig.listEvidenceFolders(this);
        if (events.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("Intruder Evidence Log")
                    .setMessage("No intruder events recorded yet.")
                    .setPositiveButton("Close", null)
                    .show();
            return;
        }
        String[] names = new String[events.size()];
        for (int i = 0; i < events.size(); i++) {
            names[i] = events.get(i).getName();
        }
        new AlertDialog.Builder(this)
                .setTitle("Intruder Evidence Log (" + events.size() + ")")
                .setItems(names, (d, which) -> {
                    File dir = events.get(which);
                    File report = new File(dir, "report.txt");
                    String msg = report.exists() ? readFileTextSafe(report) : ("Folder: " + dir.getAbsolutePath());

                    ScrollView sv = new ScrollView(this);
                    LinearLayout box = UiTheme.vertical(this);
                    int p = UiTheme.dp(this, 14);
                    box.setPadding(p, p, p, p);
                    box.setBackgroundColor(UiTheme.BG);
                    UiTheme.add(this, box, UiTheme.text(this, msg, 12, UiTheme.TEXT_PRIMARY, false), 10);

                    String[] photoNames = {"front.jpg", "rear.jpg"};
                    for (String pn : photoNames) {
                        File pf = new File(dir, pn);
                        if (pf.exists() && pf.length() > 0) {
                            android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeFile(pf.getAbsolutePath());
                            if (bmp != null) {
                                UiTheme.add(this, box, UiTheme.text(this, pn, 11, UiTheme.ORANGE, true), 4);
                                ImageView iv = new ImageView(this);
                                iv.setImageBitmap(bmp);
                                iv.setAdjustViewBounds(true);
                                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                                LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(
                                        LinearLayout.LayoutParams.MATCH_PARENT, UiTheme.dp(this, 180));
                                iLp.bottomMargin = UiTheme.dp(this, 8);
                                box.addView(iv, iLp);
                            }
                        }
                    }
                    File vid = new File(dir, "video_5s.mp4");
                    if (vid.exists() && vid.length() > 0) {
                        UiTheme.add(this, box, UiTheme.primaryButton(this, "Play 5s Video (video_5s.mp4)", () -> {
                            try {
                                Intent play = new Intent(Intent.ACTION_VIEW);
                                Uri vUri = ApkFileProvider.uriForEvidenceFile(getPackageName(), dir.getName(), "video_5s.mp4");
                                play.setDataAndType(vUri, "video/mp4");
                                play.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                startActivity(play);
                            } catch (Exception e) {
                                Toast.makeText(this, "No video player available", Toast.LENGTH_SHORT).show();
                            }
                        }), 4);
                    }
                    sv.addView(box);

                    new AlertDialog.Builder(this)
                            .setTitle("Event " + dir.getName())
                            .setView(sv)
                            .setPositiveButton("Close", null)
                            .setNeutralButton("Email evidence", (dd, ww) -> emailEvidenceFolder(dir, msg))
                            .show();
                })
                .setPositiveButton("Close", null)
                .show();
    }

    private void emailEvidenceFolder(File dir, String reportText) {
        ArrayList<Uri> uris = new ArrayList<>();
        String[] names = {"front.jpg", "rear.jpg", "video_5s.mp4", "report.txt"};
        for (String n : names) {
            File f = new File(dir, n);
            if (f.exists() && f.length() > 0) {
                uris.add(ApkFileProvider.uriForEvidenceFile(getPackageName(), dir.getName(), n));
            }
        }
        Intent send = new Intent(Intent.ACTION_SEND_MULTIPLE);
        send.setType("*/*");
        String to = IntruderConfig.getAlertEmail(this);
        if (!to.isEmpty()) {
            send.putExtra(Intent.EXTRA_EMAIL, new String[]{to});
        }
        send.putExtra(Intent.EXTRA_SUBJECT, "Forge Sentinel Intruder Evidence — " + dir.getName());
        send.putExtra(Intent.EXTRA_TEXT, reportText);
        send.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(send, "Send intruder evidence"));
        } catch (Exception e) {
            Toast.makeText(this, "No email app available", Toast.LENGTH_SHORT).show();
        }
    }

    private void showEmailAlertDialog() {
        LinearLayout box = UiTheme.vertical(this);
        int p = UiTheme.dp(this, 16);
        box.setPadding(p, p, p, 0);

        EditText toInput = new EditText(this);
        toInput.setHint("Alert recipient email (e.g. you@gmail.com)");
        toInput.setText(IntruderConfig.getAlertEmail(this));
        toInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        box.addView(toInput);

        EditText hostInput = new EditText(this);
        hostInput.setHint("SMTP host (optional for auto-send, e.g. smtp.gmail.com)");
        hostInput.setText(IntruderConfig.getSmtpHost(this));
        box.addView(hostInput);

        EditText portInput = new EditText(this);
        portInput.setHint("SMTP SSL port (default 465)");
        portInput.setText(String.valueOf(IntruderConfig.getSmtpPort(this)));
        portInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        box.addView(portInput);

        EditText userInput = new EditText(this);
        userInput.setHint("SMTP sender email");
        userInput.setText(IntruderConfig.getSmtpUser(this));
        userInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        box.addView(userInput);

        EditText passInput = new EditText(this);
        passInput.setHint("SMTP App Password (for background auto-send)");
        passInput.setText(IntruderConfig.getSmtpPassword(this));
        passInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        box.addView(passInput);

        new AlertDialog.Builder(this)
                .setTitle("Alert Email & SMTP")
                .setMessage("Enter your alert email. Add SMTP credentials (e.g. Gmail App Password) for automatic background sending.")
                .setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    int port = 465;
                    try {
                        port = Integer.parseInt(portInput.getText().toString().trim());
                    } catch (Exception ignored) {}
                    IntruderConfig.setEmailConfig(
                            this,
                            toInput.getText().toString(),
                            hostInput.getText().toString(),
                            port,
                            userInput.getText().toString(),
                            passInput.getText().toString()
                    );
                    refreshIntruderUi();
                    Toast.makeText(this, "Alert email settings saved", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showEmergencyPasswordDialog() {
        EditText input = new EditText(this);
        input.setHint("Predetermined secret password");
        input.setText(IntruderConfig.getEmergencyPassword(this));
        new AlertDialog.Builder(this)
                .setTitle("Predetermined Emergency Password")
                .setMessage("Text this password to your phone via SMS:\n"
                        + "• <PASS> BEEP — Loud max-volume alarm\n"
                        + "• <PASS> LOCK — Lock phone + Lockdown + Capture\n"
                        + "• <PASS> LOCATE — Capture GPS/photos & email")
                .setView(input)
                .setPositiveButton("Save", (d, w) -> {
                    IntruderConfig.setEmergencyPassword(this, input.getText().toString());
                    refreshIntruderUi();
                    Toast.makeText(this, "Emergency password saved", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void promptEmergencyPasswordUnlock() {
        EditText input = new EditText(this);
        input.setHint("Enter predetermined password");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        new AlertDialog.Builder(this)
                .setTitle("Phone in Lockdown Mode")
                .setMessage("Enter your predetermined emergency password or use Biometrics to clear lockdown.")
                .setCancelable(false)
                .setView(input)
                .setPositiveButton("Unlock", (d, w) -> {
                    String expected = IntruderConfig.getEmergencyPassword(this);
                    if (expected.isEmpty() || expected.equals(input.getText().toString().trim())) {
                        IntruderConfig.setLockdownActive(this, false);
                        if (rootContentView != null) rootContentView.setVisibility(View.VISIBLE);
                        Toast.makeText(this, "Lockdown cleared", Toast.LENGTH_SHORT).show();
                        ReleaseNotes.showAfterUpdate(this, null);
                    } else {
                        Toast.makeText(this, "Incorrect password", Toast.LENGTH_SHORT).show();
                        promptEmergencyPasswordUnlock();
                    }
                })
                .setNeutralButton("Use Biometrics", (d, w) -> {
                    IntruderConfig.setLockdownActive(this, false);
                    promptBiometricUnlock(false);
                })
                .show();
    }

    private void toggleLoudBeep() {
        if (AlarmBeepService.ringing) {
            Intent stop = new Intent(this, AlarmBeepService.class);
            stop.setAction(AlarmBeepService.ACTION_STOP);
            startService(stop);
            Toast.makeText(this, "Loud alarm stopped", Toast.LENGTH_SHORT).show();
        } else {
            startForegroundService(new Intent(this, AlarmBeepService.class));
            Toast.makeText(this, "Playing loud alarm beep…", Toast.LENGTH_SHORT).show();
        }
    }

    private void triggerPhoneLockdown() {
        if (!IntruderConfig.isDeviceAdminActive(this)) {
            Toast.makeText(this, "Activate Device Admin first to lock the phone", Toast.LENGTH_SHORT).show();
            return;
        }
        IntruderConfig.setLockdownActive(this, true);
        DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
        if (dpm != null) {
            dpm.lockNow();
        }
    }

    private void refreshIntruderUi() {
        if (intruderBadge == null || intruderStatusText == null) return;
        boolean admin = IntruderConfig.isDeviceAdminActive(this);
        boolean armed = admin && IntruderConfig.isGuardEnabled(this);
        boolean cam = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
        boolean loc = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;

        UiTheme.updateBadge(this, intruderBadge,
                armed ? "ARMED" : (admin ? "PAUSED" : "SETUP"),
                armed ? UiTheme.GREEN : UiTheme.AMBER);

        if (intruderAdminBtn != null) {
            intruderAdminBtn.setText(admin ? "Device Admin active (watching PINs)" : "Activate Device Admin (Watch Unlock)");
        }
        int events = IntruderConfig.listEvidenceFolders(this).size();
        String email = IntruderConfig.getAlertEmail(this);
        String phone = IntruderConfig.getRecoveryPhone(this);
        String smsPass = IntruderConfig.getEmergencyPassword(this);
        intruderStatusText.setText("Threshold: " + IntruderConfig.getThreshold(this) + " wrong PINs · Camera: "
                + (cam ? "Ready" : "Missing") + " · GPS: " + (loc ? "Ready" : "Missing")
                + "\nAlert email: " + (email.isEmpty() ? "Not set" : email)
                + (phone.isEmpty() ? "" : " · Phone: " + phone)
                + " · SMS Secret: " + (smsPass.isEmpty() ? "Not set" : "Configured")
                + " · Events logged: " + events);
    }

    private void runStartupSetupIfNeeded() {
        List<String> needed = collectAllRuntimePermissions();
        if (!needed.isEmpty()) {
            requestPermissions(needed.toArray(new String[0]), REQ_STARTUP_PERMISSIONS);
            return;
        }
        if (!IntruderConfig.isSetupCompleted(this)) {
            showStartupSetupWizard();
        }
    }

    private List<String> collectAllRuntimePermissions() {
        List<String> list = new ArrayList<>();
        List<String> candidates = new ArrayList<>(Arrays.asList(
                Manifest.permission.CAMERA,
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.RECEIVE_SMS,
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.READ_CONTACTS
        ));
        if (Build.VERSION.SDK_INT >= 33) {
            candidates.add(Manifest.permission.POST_NOTIFICATIONS);
            candidates.add(Manifest.permission.READ_MEDIA_IMAGES);
            candidates.add(Manifest.permission.READ_MEDIA_VIDEO);
            candidates.add(Manifest.permission.READ_MEDIA_AUDIO);
        } else {
            candidates.add(Manifest.permission.READ_EXTERNAL_STORAGE);
        }
        for (String p : candidates) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) {
                list.add(p);
            }
        }
        return list;
    }

    private void showStartupSetupWizard() {
        ScrollView sv = new ScrollView(this);
        LinearLayout box = UiTheme.vertical(this);
        int p = UiTheme.dp(this, 16);
        box.setPadding(p, p, p, p);
        box.setBackgroundColor(UiTheme.BG);

        UiTheme.add(this, box, UiTheme.text(this,
                "Complete your Forge Sentinel Mobile security & recovery profile:",
                13, UiTheme.TEXT_MUTED, false), 10);

        EditText emailInput = new EditText(this);
        emailInput.setHint("Alert Email Address (for intruder & GPS alerts)");
        emailInput.setText(IntruderConfig.getAlertEmail(this));
        emailInput.setTextColor(UiTheme.TEXT_PRIMARY);
        emailInput.setHintTextColor(UiTheme.TEXT_MUTED);
        emailInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        UiTheme.add(this, box, emailInput, 8);

        EditText phoneInput = new EditText(this);
        phoneInput.setHint("Recovery / Alert Mobile Number (optional)");
        phoneInput.setText(IntruderConfig.getRecoveryPhone(this));
        phoneInput.setTextColor(UiTheme.TEXT_PRIMARY);
        phoneInput.setHintTextColor(UiTheme.TEXT_MUTED);
        phoneInput.setInputType(InputType.TYPE_CLASS_PHONE);
        UiTheme.add(this, box, phoneInput, 8);

        EditText passInput = new EditText(this);
        passInput.setHint("Predetermined Secret Password (SMS BEEP / LOCK)");
        passInput.setText(IntruderConfig.getEmergencyPassword(this));
        passInput.setTextColor(UiTheme.TEXT_PRIMARY);
        passInput.setHintTextColor(UiTheme.TEXT_MUTED);
        UiTheme.add(this, box, passInput, 10);

        CheckBox bioCb = new CheckBox(this);
        bioCb.setText("Enable Biometric App Lock (Fingerprint / Face)");
        bioCb.setTextColor(UiTheme.TEXT_PRIMARY);
        bioCb.setChecked(IntruderConfig.isBiometricLockEnabled(this));
        bioCb.setButtonTintList(ColorStateList.valueOf(UiTheme.ORANGE));
        UiTheme.add(this, box, bioCb, 4);

        CheckBox guardCb = new CheckBox(this);
        guardCb.setText("Arm 3-Wrong-PIN Intruder Capture & SIM-Swap Watch");
        guardCb.setTextColor(UiTheme.TEXT_PRIMARY);
        guardCb.setChecked(true);
        guardCb.setButtonTintList(ColorStateList.valueOf(UiTheme.ORANGE));
        UiTheme.add(this, box, guardCb, 4);

        CheckBox adminCb = new CheckBox(this);
        adminCb.setText("Activate Device Admin now (required for 3-Wrong-PIN watch)");
        adminCb.setTextColor(UiTheme.ORANGE);
        adminCb.setChecked(!IntruderConfig.isDeviceAdminActive(this));
        adminCb.setButtonTintList(ColorStateList.valueOf(UiTheme.ORANGE));
        UiTheme.add(this, box, adminCb, 0);

        sv.addView(box);
        new AlertDialog.Builder(this)
                .setTitle("Forge Sentinel — Startup Setup")
                .setCancelable(false)
                .setView(sv)
                .setPositiveButton("Save & Activate", (d, w) -> {
                    IntruderConfig.setEmailConfig(
                            this,
                            emailInput.getText().toString(),
                            IntruderConfig.getSmtpHost(this),
                            IntruderConfig.getSmtpPort(this),
                            IntruderConfig.getSmtpUser(this),
                            IntruderConfig.getSmtpPassword(this)
                    );
                    IntruderConfig.setRecoveryPhone(this, phoneInput.getText().toString());
                    IntruderConfig.setEmergencyPassword(this, passInput.getText().toString());
                    IntruderConfig.setBiometricLockEnabled(this, bioCb.isChecked());
                    IntruderConfig.setGuardEnabled(this, guardCb.isChecked());
                    IntruderConfig.setSimWatchEnabled(this, guardCb.isChecked());
                    IntruderConfig.setSetupCompleted(this, true);
                    refreshIntruderUi();
                    Toast.makeText(this, "Startup setup saved", Toast.LENGTH_SHORT).show();
                    if (adminCb.isChecked() && !IntruderConfig.isDeviceAdminActive(this)) {
                        requestIntruderAdmin();
                    }
                })
                .setNegativeButton("Skip for now", (d, w) -> IntruderConfig.setSetupCompleted(this, true))
                .show();
    }

    private void scanDuplicatesDialog() {
        if (!Environment.isExternalStorageManager()) {
            Toast.makeText(this, "Grant 'All files access' in File Manager first to scan device duplicates.", Toast.LENGTH_LONG).show();
            openFileManagerDialog();
            return;
        }
        Toast.makeText(this, "Scanning for exact duplicate files…", Toast.LENGTH_SHORT).show();
        backupExecutor.execute(() -> {
            List<StorageOptimizer.DuplicateGroup> groups = StorageOptimizer.findDuplicates(Environment.getExternalStorageDirectory(), 4000);
            long totalReclaim = 0L;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < Math.min(15, groups.size()); i++) {
                StorageOptimizer.DuplicateGroup g = groups.get(i);
                totalReclaim += g.reclaimableBytes();
                sb.append("• ").append(g.files.get(0).getName())
                        .append(" (").append(g.files.size()).append(" copies, ")
                        .append(MobileTools.formatSize(g.reclaimableBytes())).append(" extra)\n");
            }
            long finalReclaim = totalReclaim;
            String msg = groups.isEmpty()
                    ? "No exact duplicate files found."
                    : "Found " + groups.size() + " duplicate group(s) (" + MobileTools.formatSize(finalReclaim) + " reclaimable):\n\n" + sb.toString().trim();
            handler.post(() -> {
                AlertDialog.Builder b = new AlertDialog.Builder(this)
                        .setTitle("Duplicate File Finder")
                        .setMessage(msg)
                        .setPositiveButton("Close", null);
                if (!groups.isEmpty()) {
                    b.setNeutralButton("Delete duplicates (keep newest)", (d, w) -> backupExecutor.execute(() -> {
                        long freed = StorageOptimizer.deleteDuplicatesKeepNewest(groups);
                        handler.post(() -> Toast.makeText(this, "Freed " + MobileTools.formatSize(freed), Toast.LENGTH_LONG).show());
                    }));
                }
                b.show();
            });
        });
    }

    private void scanAndCleanJunkDialog() {
        if (!Environment.isExternalStorageManager()) {
            Toast.makeText(this, "Grant 'All files access' in File Manager first to clean temp files.", Toast.LENGTH_LONG).show();
            openFileManagerDialog();
            return;
        }
        Toast.makeText(this, "Scanning for temp files & empty folders…", Toast.LENGTH_SHORT).show();
        backupExecutor.execute(() -> {
            StorageOptimizer.JunkReport rep = StorageOptimizer.scanJunkAndEmptyDirs(Environment.getExternalStorageDirectory());
            String msg = "Temp / 0-byte files: " + rep.tempFiles.size()
                    + " (" + MobileTools.formatSize(rep.tempBytes) + ")\n"
                    + "Empty folders: " + rep.emptyDirs.size();
            handler.post(() -> {
                AlertDialog.Builder b = new AlertDialog.Builder(this)
                        .setTitle("Temp & Empty Folder Cleaner")
                        .setMessage(msg)
                        .setPositiveButton("Close", null);
                if (!rep.tempFiles.isEmpty() || !rep.emptyDirs.isEmpty()) {
                    b.setNeutralButton("Clean now", (d, w) -> backupExecutor.execute(() -> {
                        int removed = StorageOptimizer.cleanJunk(rep);
                        handler.post(() -> Toast.makeText(this, "Removed " + removed + " item(s)", Toast.LENGTH_LONG).show());
                    }));
                }
                b.show();
            });
        });
    }

    private void showAppUsageDialog() {
        if (!StorageOptimizer.hasUsageStatsPermission(this)) {
            new AlertDialog.Builder(this)
                    .setTitle("Usage Access Required")
                    .setMessage("Grant Usage Access to Forge Sentinel Mobile to see today's foreground screen-time per app.")
                    .setPositiveButton("Open settings", (d, w) -> openSetting(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                    .setNegativeButton("Cancel", null)
                    .show();
            return;
        }
        List<StorageOptimizer.AppUsageEntry> list = StorageOptimizer.getTodayUsage(this, 20);
        if (list.isEmpty()) {
            Toast.makeText(this, "No app usage recorded today yet.", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] labels = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            StorageOptimizer.AppUsageEntry e = list.get(i);
            labels[i] = e.label + " — " + e.foregroundMinutes + " min";
        }
        new AlertDialog.Builder(this)
                .setTitle("App Screen-Time Today")
                .setItems(labels, (d, which) -> openAppDetails(list.get(which).packageName))
                .setPositiveButton("Close", null)
                .show();
    }

    private void toggleLanSync() {
        if (LanSyncService.running) {
            Intent stop = new Intent(this, LanSyncService.class);
            stop.setAction(LanSyncService.ACTION_STOP);
            startService(stop);
            LanSyncService.running = false;
            refreshLanSyncUi();
            Toast.makeText(this, "Wi-Fi Companion stopped", Toast.LENGTH_SHORT).show();
        } else {
            startForegroundService(new Intent(this, LanSyncService.class));
            LanSyncService.running = true;
            handler.postDelayed(this::refreshLanSyncUi, 350);
            Toast.makeText(this, "Wi-Fi Companion started", Toast.LENGTH_SHORT).show();
        }
    }

    private void refreshLanSyncUi() {
        if (lanSyncBadge == null || lanSyncToggleBtn == null) return;
        boolean on = LanSyncService.running;
        UiTheme.updateBadge(this, lanSyncBadge, on ? "ACTIVE" : "OFF", on ? UiTheme.GREEN : UiTheme.TEXT_MUTED);
        lanSyncToggleBtn.setText(on ? "Stop Wi-Fi Companion" : "Start Wi-Fi Companion");
        if (on) {
            String url = "http://" + LanSyncService.getLocalIpAddress() + ":" + LanSyncService.PORT
                    + "/?pin=" + LanSyncService.activePin;
            lanSyncStatus.setText("Open on Windows PC:\n" + url);
        } else {
            lanSyncStatus.setText("Start to pair with Forge Sentinel (Windows) over local Wi-Fi.");
        }
    }

    private void showLinkSafetyDialog() {
        EditText input = new EditText(this);
        input.setHint("Paste suspicious URL to inspect");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        new AlertDialog.Builder(this)
                .setTitle("Link Safety Scanner")
                .setView(input)
                .setPositiveButton("Inspect", (d, w) -> {
                    String u = input.getText().toString().trim();
                    String warn = BrowserShield.checkUrlSafety(u);
                    boolean tracker = BrowserShield.isTrackerHost(u);
                    String res = (warn == null && !tracker)
                            ? "No obvious phishing/tracker patterns detected.\n\nURL: " + u
                            : ((warn != null ? "⚠ " + warn + "\n" : "")
                               + (tracker ? "⚠ Known ad/tracker domain.\n" : "")
                               + "\nURL: " + u);
                    new AlertDialog.Builder(this)
                            .setTitle(warn == null && !tracker ? "Link Looks Clean" : "Link Warning")
                            .setMessage(res)
                            .setPositiveButton("Close", null)
                            .show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    @Override
    protected void onStart() {
        super.onStart();
        active = true;
        refreshBackgroundServiceUi();
        refreshIntruderUi();
        refreshLanSyncUi();
        handler.removeCallbacks(tick);
        handler.post(tick);
        if (currentTab == Tab.OPTIMIZE && uninstallQueue.isEmpty()) {
            scanAppsAndRender();
        }
    }

    @Override
    protected void onStop() {
        active = false;
        handler.removeCallbacks(tick);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        stopUpdateButtonShine();
        handler.removeCallbacksAndMessages(null);
        backupExecutor.shutdownNow();
        updateExecutor.shutdownNow();
        super.onDestroy();
    }
}
