package com.codelinecore.forgesentinel;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.app.NotificationCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * FS Uninstaller Pro:
 * - User / System / History tabs with instant search
 * - 6-way sorting (Name ↑/↓, Size ↑/↓, Date ↑/↓)
 * - Batch multi-select uninstall queue + single-tap uninstall
 * - Launch App, App Details, Search in Google Play, Export/Backup APK, Copy Package ID
 */
public class UninstallerActivity extends Activity {

    private static final int REQ_UNINSTALL_SINGLE = 6101;
    private static final int REQ_UNINSTALL_BATCH = 6102;
    private static final String PREFS = "fs_uninstaller";
    private static final String NOTIF_CHANNEL_ID = "fs_uninstaller_batch";

    private enum FilterTab { USER, SYSTEM, HISTORY }
    private enum SortMode { NAME_ASC, NAME_DESC, SIZE_DESC, SIZE_ASC, DATE_DESC, DATE_ASC }

    private static final class AppItem {
        String label;
        String packageName;
        String versionName;
        String sourceDir;
        long sizeBytes;
        long installTimeMs;
        boolean systemApp;
        boolean canUninstall;
        Drawable icon;
    }

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final List<AppItem> allApps = new ArrayList<>();
    private final Set<String> selectedPackages = new LinkedHashSet<>();
    private final List<AppItem> batchQueue = new ArrayList<>();
    private int batchIndex = 0;
    private int batchCompleted = 0;
    private String pendingSinglePkg = "";
    private boolean pendingAutoBatchAfterGrant = false;
    private boolean batchRunning = false;

    private ShizukuManager shizukuManager;
    private final ShizukuManager.StatusListener shizukuListener = this::onShizukuStatusChanged;

    private FilterTab activeTab = FilterTab.USER;
    private SortMode sortMode = SortMode.SIZE_DESC;
    private String searchQuery = "";
    private boolean batchMode = false;

    private TextView statsBadge;
    private TextView shizukuStatusPill;
    private LinearLayout batchProgressCard;
    private TextView batchProgressTitle;
    private TextView batchProgressSub;
    private ProgressBar batchProgressBar;
    private Button tabUserBtn;
    private Button tabSysBtn;
    private Button tabHistBtn;
    private Button sortBtn;
    private Button batchToggleBtn;
    private LinearLayout batchBar;
    private Button uninstallSelBtn;
    private LinearLayout listContainer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setStatusBarColor(UiTheme.BG);
        getWindow().setNavigationBarColor(UiTheme.BG);

        shizukuManager = ShizukuManager.getInstance(this);
        buildUi();
        shizukuManager.addListener(shizukuListener);
        loadInstalledApps();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (shizukuManager != null) {
            ShizukuManager.Status s = shizukuManager.getStatus();
            onShizukuStatusChanged(s);
            if (pendingAutoBatchAfterGrant && !batchQueue.isEmpty() && !batchRunning) {
                if (s == ShizukuManager.Status.ACTIVE) {
                    pendingAutoBatchAfterGrant = false;
                    runSilentBatchUninstall();
                } else if (s == ShizukuManager.Status.PERMISSION_NEEDED) {
                    shizukuManager.requestPermission(this);
                }
            }
        }
    }

    @Override
    protected void onDestroy() {
        if (shizukuManager != null) {
            shizukuManager.removeListener(shizukuListener);
        }
        executor.shutdownNow();
        super.onDestroy();
    }

    private void onShizukuStatusChanged(ShizukuManager.Status status) {
        if (shizukuStatusPill != null) {
            switch (status) {
                case ACTIVE:
                    UiTheme.updateBadge(this, shizukuStatusPill, "Shizuku: Active", UiTheme.GREEN);
                    break;
                case PERMISSION_NEEDED:
                    UiTheme.updateBadge(this, shizukuStatusPill, "Shizuku: Permission Needed", UiTheme.AMBER);
                    break;
                case NOT_RUNNING:
                    UiTheme.updateBadge(this, shizukuStatusPill, "Shizuku: Not Running", UiTheme.TEXT_MUTED);
                    break;
                default:
                    UiTheme.updateBadge(this, shizukuStatusPill, "Shizuku: Not Installed", UiTheme.DISABLED);
                    break;
            }
        }
        if (pendingAutoBatchAfterGrant && status == ShizukuManager.Status.ACTIVE && !batchQueue.isEmpty() && !batchRunning) {
            pendingAutoBatchAfterGrant = false;
            runSilentBatchUninstall();
        }
    }

    private void buildUi() {
        LinearLayout root = UiTheme.vertical(this);
        root.setBackgroundColor(UiTheme.BG);
        UiTheme.insetRoot(root, 12, 10, 12);

        // Top Bar
        LinearLayout hdr = UiTheme.horizontal(this);
        hdr.addView(UiTheme.compactButton(this, "←", this::finish));
        hdr.addView(UiTheme.brandIcon(this, 24));
        LinearLayout tCol = UiTheme.vertical(this);
        tCol.setPadding(UiTheme.dp(this, 6), 0, UiTheme.dp(this, 6), 0);
        tCol.addView(UiTheme.text(this, "FS UNINSTALLER", 14, UiTheme.TEXT_PRIMARY, true));
        tCol.addView(UiTheme.text(this, "BATCH • APK BACKUP • SORT", 9, UiTheme.TEXT_MUTED, true));
        hdr.addView(tCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        statsBadge = UiTheme.badge(this, "SCAN", UiTheme.ORANGE);
        hdr.addView(statsBadge);
        UiTheme.add(this, root, hdr, 6);

        // Live Shizuku Status Pill Bar (1-tap authorize / open Shizuku)
        LinearLayout shizukuRow = UiTheme.horizontal(this);
        shizukuStatusPill = UiTheme.badge(this, "Shizuku: Checking…", UiTheme.TEXT_MUTED);
        shizukuStatusPill.setOnClickListener(v -> shizukuManager.requestPermissionOrOpen(this));
        shizukuRow.addView(shizukuStatusPill);
        TextView shizukuHint = UiTheme.text(this, "  Tap to authorize 1-click silent uninstall", 10, UiTheme.TEXT_MUTED, false);
        shizukuRow.addView(shizukuHint);
        UiTheme.add(this, root, shizukuRow, 6);

        // Search Bar
        EditText searchEt = new EditText(this);
        searchEt.setHint("Search apps or package name…");
        searchEt.setTextColor(UiTheme.TEXT_PRIMARY);
        searchEt.setHintTextColor(UiTheme.TEXT_MUTED);
        searchEt.setTextSize(13f);
        searchEt.setSingleLine(true);
        searchEt.setPadding(UiTheme.dp(this, 10), UiTheme.dp(this, 7), UiTheme.dp(this, 10), UiTheme.dp(this, 7));
        searchEt.setBackground(UiTheme.outlinedRounded(UiTheme.CARD_ALT, UiTheme.BORDER, 8, this));
        searchEt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                searchQuery = s.toString().trim().toLowerCase(Locale.ROOT);
                renderList();
            }
        });
        UiTheme.add(this, root, searchEt, 6);

        // Category + Sort + Batch Rail
        tabUserBtn = UiTheme.miniPill(this, "User Apps", () -> setTab(FilterTab.USER));
        tabSysBtn = UiTheme.miniPill(this, "System", () -> setTab(FilterTab.SYSTEM));
        tabHistBtn = UiTheme.miniPill(this, "History", () -> setTab(FilterTab.HISTORY));
        sortBtn = UiTheme.miniPill(this, "Sort: Size ↓", this::showSortDialog);
        batchToggleBtn = UiTheme.miniPill(this, "Batch", this::toggleBatchMode);
        Button refreshBtn = UiTheme.miniPill(this, "↻", this::loadInstalledApps);

        UiTheme.add(this, root, UiTheme.horizontalRail(
                this, tabUserBtn, tabSysBtn, tabHistBtn, sortBtn, batchToggleBtn, refreshBtn), 6);

        // Batch Action Bar
        batchBar = UiTheme.row3(this,
                UiTheme.compactButton(this, "Select All", this::selectAllVisible),
                UiTheme.compactButton(this, "Clear", () -> { selectedPackages.clear(); updateBatchUi(); renderList(); }),
                uninstallSelBtn = UiTheme.primaryButton(this, "Uninstall (0)", this::startBatchUninstall));
        batchBar.setVisibility(View.GONE);
        UiTheme.add(this, root, batchBar, 6);

        // Non-blocking inline batch progress banner
        batchProgressCard = UiTheme.card(this);
        batchProgressTitle = UiTheme.text(this, "Uninstalling…", 12, UiTheme.TEXT_PRIMARY, true);
        UiTheme.add(this, batchProgressCard, batchProgressTitle, 4);
        batchProgressBar = UiTheme.meter(this);
        UiTheme.add(this, batchProgressCard, batchProgressBar, 4);
        batchProgressSub = UiTheme.text(this, "", 11, UiTheme.TEXT_MUTED, false);
        UiTheme.add(this, batchProgressCard, batchProgressSub, 0);
        batchProgressCard.setVisibility(View.GONE);
        UiTheme.add(this, root, batchProgressCard, 6);

        ScrollView scroll = new ScrollView(this);
        listContainer = UiTheme.vertical(this);
        scroll.addView(listContainer);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        updateTabPills();
    }

    private void loadInstalledApps() {
        UiTheme.updateBadge(this, statsBadge, "SCAN…", UiTheme.AMBER);
        executor.execute(() -> {
            PackageManager pm = getPackageManager();
            String selfPkg = getPackageName();
            List<ApplicationInfo> installed = pm.getInstalledApplications(PackageManager.GET_META_DATA);
            List<AppItem> loaded = new ArrayList<>();
            for (ApplicationInfo ai : installed) {
                if (selfPkg.equals(ai.packageName)) continue;
                AppItem item = new AppItem();
                CharSequence lbl = ai.loadLabel(pm);
                item.label = lbl != null ? lbl.toString() : ai.packageName;
                item.packageName = ai.packageName;
                item.sourceDir = ai.publicSourceDir != null ? ai.publicSourceDir : ai.sourceDir;
                item.systemApp = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                boolean updatedSys = (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
                item.canUninstall = !item.systemApp || updatedSys;
                item.sizeBytes = (item.sourceDir != null) ? new File(item.sourceDir).length() : 0L;
                try {
                    PackageInfo pi = pm.getPackageInfo(ai.packageName, 0);
                    item.versionName = pi.versionName != null ? pi.versionName : "1.0";
                    item.installTimeMs = pi.firstInstallTime;
                } catch (Exception e) {
                    item.versionName = "—";
                    item.installTimeMs = 0L;
                }
                try {
                    item.icon = ai.loadIcon(pm);
                } catch (Exception ignored) {
                }
                loaded.add(item);
            }
            mainHandler.post(() -> {
                if (isFinishing()) return;
                allApps.clear();
                allApps.addAll(loaded);
                UiTheme.updateBadge(this, statsBadge, loaded.size() + " APPS", UiTheme.GREEN);
                renderList();
            });
        });
    }

    private void setTab(FilterTab tab) {
        activeTab = tab;
        updateTabPills();
        renderList();
    }

    private void updateTabPills() {
        UiTheme.styleSelection(tabUserBtn, activeTab == FilterTab.USER);
        UiTheme.styleSelection(tabSysBtn, activeTab == FilterTab.SYSTEM);
        UiTheme.styleSelection(tabHistBtn, activeTab == FilterTab.HISTORY);
        UiTheme.styleSelection(batchToggleBtn, batchMode);
    }

    private void toggleBatchMode() {
        batchMode = !batchMode;
        if (!batchMode) selectedPackages.clear();
        batchBar.setVisibility(batchMode ? View.VISIBLE : View.GONE);
        updateTabPills();
        updateBatchUi();
        renderList();
    }

    private void updateBatchUi() {
        if (uninstallSelBtn != null) {
            uninstallSelBtn.setText("Uninstall (" + selectedPackages.size() + ")");
            uninstallSelBtn.setEnabled(!selectedPackages.isEmpty());
        }
    }

    private List<AppItem> filteredSortedApps() {
        List<AppItem> out = new ArrayList<>();
        for (AppItem a : allApps) {
            if (activeTab == FilterTab.USER && a.systemApp) continue;
            if (activeTab == FilterTab.SYSTEM && !a.systemApp) continue;
            if (!searchQuery.isEmpty()) {
                boolean match = a.label.toLowerCase(Locale.ROOT).contains(searchQuery)
                        || a.packageName.toLowerCase(Locale.ROOT).contains(searchQuery);
                if (!match) continue;
            }
            out.add(a);
        }
        Comparator<AppItem> cmp;
        switch (sortMode) {
            case NAME_DESC:
                cmp = (a, b) -> b.label.compareToIgnoreCase(a.label);
                break;
            case SIZE_DESC:
                cmp = (a, b) -> Long.compare(b.sizeBytes, a.sizeBytes);
                break;
            case SIZE_ASC:
                cmp = (a, b) -> Long.compare(a.sizeBytes, b.sizeBytes);
                break;
            case DATE_DESC:
                cmp = (a, b) -> Long.compare(b.installTimeMs, a.installTimeMs);
                break;
            case DATE_ASC:
                cmp = (a, b) -> Long.compare(a.installTimeMs, b.installTimeMs);
                break;
            case NAME_ASC:
            default:
                cmp = (a, b) -> a.label.compareToIgnoreCase(b.label);
                break;
        }
        Collections.sort(out, cmp);
        return out;
    }

    private void renderList() {
        listContainer.removeAllViews();
        if (activeTab == FilterTab.HISTORY) {
            renderHistory();
            return;
        }

        List<AppItem> items = filteredSortedApps();
        if (items.isEmpty()) {
            UiTheme.add(this, listContainer, UiTheme.text(this, "No matching apps.", 13, UiTheme.TEXT_MUTED, false), 8);
            return;
        }

        SimpleDateFormat df = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        for (AppItem app : items) {
            LinearLayout card = UiTheme.card(this);
            LinearLayout row = UiTheme.horizontal(this);

            if (batchMode && app.canUninstall) {
                CheckBox cb = new CheckBox(this);
                cb.setChecked(selectedPackages.contains(app.packageName));
                cb.setOnCheckedChangeListener((v, checked) -> {
                    if (checked) selectedPackages.add(app.packageName);
                    else selectedPackages.remove(app.packageName);
                    updateBatchUi();
                });
                row.addView(cb);
            }

            ImageView iv = new ImageView(this);
            if (app.icon != null) iv.setImageDrawable(app.icon);
            int sz = UiTheme.dp(this, 34);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(sz, sz);
            ilp.rightMargin = UiTheme.dp(this, 8);
            row.addView(iv, ilp);

            LinearLayout info = UiTheme.vertical(this);
            info.addView(UiTheme.text(this, app.label, 13, UiTheme.TEXT_PRIMARY, true));
            String dateStr = app.installTimeMs > 0 ? df.format(new Date(app.installTimeMs)) : "System";
            info.addView(UiTheme.text(this,
                    MobileTools.formatSize(app.sizeBytes) + " • v" + app.versionName + " • " + dateStr,
                    10, UiTheme.TEXT_MUTED, false));
            row.addView(info, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            if (!batchMode) {
                Button actBtn = app.canUninstall
                        ? UiTheme.compactButton(this, "Uninstall", () -> uninstallSingle(app))
                        : UiTheme.compactButton(this, "Details", () -> openAppDetails(app.packageName));
                if (app.canUninstall) actBtn.setTextColor(UiTheme.ORANGE);
                row.addView(actBtn);
            }

            card.setOnClickListener(v -> {
                if (batchMode && app.canUninstall) {
                    if (selectedPackages.contains(app.packageName)) selectedPackages.remove(app.packageName);
                    else selectedPackages.add(app.packageName);
                    updateBatchUi();
                    renderList();
                } else {
                    showAppActionsDialog(app);
                }
            });
            card.addView(row);
            UiTheme.add(this, listContainer, card, 6);
        }
    }

    private void showAppActionsDialog(AppItem app) {
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();

        if (app.canUninstall) {
            labels.add("Uninstall " + app.label);
            actions.add(() -> uninstallSingle(app));
        }
        labels.add("Launch App");
        actions.add(() -> launchApp(app));
        labels.add("Application Details (Force Stop / Cache / Disable)");
        actions.add(() -> openAppDetails(app.packageName));
        labels.add("Search in Google Play");
        actions.add(() -> openInPlayStore(app.packageName));
        if (app.sourceDir != null && !app.sourceDir.isEmpty()) {
            labels.add("Backup / Export APK");
            actions.add(() -> backupApk(app));
        }
        labels.add("Copy Package Name");
        actions.add(() -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Package", app.packageName));
                Toast.makeText(this, "Copied " + app.packageName, Toast.LENGTH_SHORT).show();
            }
        });

        new AlertDialog.Builder(this)
                .setTitle(app.label + " (" + MobileTools.formatSize(app.sizeBytes) + ")")
                .setItems(labels.toArray(new String[0]), (d, w) -> actions.get(w).run())
                .setNegativeButton("Close", null)
                .show();
    }

    private void showSortDialog() {
        String[] labels = {
                "By name ascending (A-Z)",
                "By name descending (Z-A)",
                "By size descending (Largest)",
                "By size ascending (Smallest)",
                "By date descending (Newest)",
                "By date ascending (Oldest)"
        };
        SortMode[] modes = {
                SortMode.NAME_ASC, SortMode.NAME_DESC,
                SortMode.SIZE_DESC, SortMode.SIZE_ASC,
                SortMode.DATE_DESC, SortMode.DATE_ASC
        };
        String[] shortTags = {"Name ↑", "Name ↓", "Size ↓", "Size ↑", "Date ↓", "Date ↑"};
        new AlertDialog.Builder(this)
                .setTitle("Sort Applications")
                .setItems(labels, (d, which) -> {
                    sortMode = modes[which];
                    sortBtn.setText("Sort: " + shortTags[which]);
                    renderList();
                })
                .show();
    }

    private void selectAllVisible() {
        for (AppItem a : filteredSortedApps()) {
            if (a.canUninstall) selectedPackages.add(a.packageName);
        }
        updateBatchUi();
        renderList();
    }

    private void uninstallSingle(AppItem app) {
        if (shizukuManager != null && shizukuManager.getStatus() == ShizukuManager.Status.ACTIVE) {
            batchQueue.clear();
            batchQueue.add(app);
            runSilentBatchUninstall();
            return;
        }
        pendingSinglePkg = app.packageName;
        Intent i = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + app.packageName));
        i.putExtra(Intent.EXTRA_RETURN_RESULT, true);
        startActivityForResult(i, REQ_UNINSTALL_SINGLE);
    }

    /**
     * 1-Click Batch Uninstall Trigger — ZERO intermediate confirmation dialogs.
     * Primary: Shizuku silent uninstall.
     * Fallback: Request Shizuku permission once (auto-resumes on grant) or standard ACTION_DELETE queue.
     */
    private void startBatchUninstall() {
        if (batchRunning) return;
        if (selectedPackages.isEmpty()) {
            Toast.makeText(this, "Select at least one app first.", Toast.LENGTH_SHORT).show();
            return;
        }
        batchQueue.clear();
        for (AppItem a : allApps) {
            if (selectedPackages.contains(a.packageName) && a.canUninstall) {
                batchQueue.add(a);
            }
        }
        if (batchQueue.isEmpty()) return;
        batchIndex = 0;
        batchCompleted = 0;

        ShizukuManager.Status status = shizukuManager.getStatus();
        if (status == ShizukuManager.Status.ACTIVE) {
            runSilentBatchUninstall();
            return;
        }
        if (status == ShizukuManager.Status.PERMISSION_NEEDED) {
            pendingAutoBatchAfterGrant = true;
            shizukuManager.requestPermission(this);
            return;
        }
        if (status == ShizukuManager.Status.NOT_RUNNING) {
            // Shizuku is installed but stopped: auto-open Shizuku so user taps Start, then auto-run batch on return
            pendingAutoBatchAfterGrant = true;
            Toast.makeText(this, "Starting Shizuku — tap Start, then return to auto-uninstall.", Toast.LENGTH_LONG).show();
            shizukuManager.openShizukuApp(this);
            return;
        }
        // Fallback when Shizuku is not installed: start OS uninstall queue directly (no extra app modal)
        dispatchNextBatchItem();
    }

    private void runSilentBatchUninstall() {
        if (batchRunning) return;
        batchRunning = true;
        final List<AppItem> queueCopy = new ArrayList<>(batchQueue);
        final int total = queueCopy.size();

        batchProgressCard.setVisibility(View.VISIBLE);
        batchProgressBar.setMax(total);
        batchProgressBar.setProgress(0);
        batchProgressTitle.setText("Uninstalling 0 of " + total + "…");
        batchProgressSub.setText("Connecting to Shizuku silent engine…");
        UiTheme.updateBadge(this, statsBadge, "0/" + total, UiTheme.AMBER);

        executor.execute(() -> {
            // Ensure UserService is bound (wait up to 1.5s if binding just started)
            shizukuManager.bindShellService();
            int waitTries = 0;
            while (!shizukuManager.isSilentReady() && waitTries < 15) {
                try { Thread.sleep(100L); } catch (InterruptedException ignored) { break; }
                waitTries++;
            }

            if (!shizukuManager.isSilentReady()) {
                mainHandler.post(() -> {
                    batchRunning = false;
                    batchProgressCard.setVisibility(View.GONE);
                    Toast.makeText(this, "Shizuku service unavailable — falling back to system uninstall.", Toast.LENGTH_SHORT).show();
                    dispatchNextBatchItem();
                });
                return;
            }

            final List<String> removedNames = new ArrayList<>();
            final List<String> failedDetails = new ArrayList<>();

            for (int i = 0; i < total; i++) {
                final AppItem item = queueCopy.get(i);
                final int step = i + 1;
                mainHandler.post(() -> {
                    batchProgressTitle.setText("Uninstalling " + step + " of " + total + "…");
                    batchProgressSub.setText(item.label + " (" + item.packageName + ")");
                    batchProgressBar.setProgress(step - 1);
                    UiTheme.updateBadge(this, statsBadge, step + "/" + total, UiTheme.AMBER);
                });

                String err = shizukuManager.uninstallSilently(item.packageName);
                boolean gone = (err == null) || !isPackageInstalled(item.packageName);
                if (gone) {
                    removedNames.add(item.label);
                    recordUninstalled(item);
                    mainHandler.post(() -> {
                        allApps.remove(item);
                        selectedPackages.remove(item.packageName);
                        batchProgressBar.setProgress(step);
                        updateBatchUi();
                        renderList();
                    });
                } else {
                    failedDetails.add(item.label + " (" + err + ")");
                    mainHandler.post(() -> batchProgressBar.setProgress(step));
                }
            }

            final int removedCount = removedNames.size();
            mainHandler.post(() -> {
                batchRunning = false;
                if (isFinishing()) return;
                String summary = "Uninstalled " + removedCount + " of " + total + " apps";
                batchProgressTitle.setText(summary);
                batchProgressSub.setText(failedDetails.isEmpty()
                        ? "Completed silently via Shizuku."
                        : "Skipped/Protected: " + failedDetails.size() + " app(s)");
                selectedPackages.clear();
                updateBatchUi();
                postBatchCompletionNotification(removedCount, total, removedNames, failedDetails);
                loadInstalledApps();
                mainHandler.postDelayed(() -> {
                    if (!batchRunning && batchProgressCard != null) {
                        batchProgressCard.setVisibility(View.GONE);
                    }
                }, 5000L);
            });
        });
    }

    private void postBatchCompletionNotification(int removed, int total, List<String> removedNames, List<String> failedDetails) {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel ch = new NotificationChannel(
                        NOTIF_CHANNEL_ID, "FS Uninstaller Batch", NotificationManager.IMPORTANCE_DEFAULT);
                nm.createNotificationChannel(ch);
            }
            String title = "FS Uninstaller — Uninstalled " + removed + " of " + total + " apps";
            StringBuilder details = new StringBuilder();
            if (!removedNames.isEmpty()) {
                details.append("Removed: ").append(String.join(", ", removedNames));
            }
            if (!failedDetails.isEmpty()) {
                if (details.length() > 0) details.append("\n");
                details.append("Failed: ").append(String.join(", ", failedDetails));
            }
            NotificationCompat.Builder nb = new NotificationCompat.Builder(this, NOTIF_CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_stat_fs)
                    .setContentTitle(title)
                    .setContentText(failedDetails.isEmpty() ? "Completed silently via Shizuku." : failedDetails.size() + " protected app(s) could not be removed.")
                    .setStyle(new NotificationCompat.BigTextStyle().bigText(details.toString()))
                    .setAutoCancel(true);
            nm.notify(6199, nb.build());
        } catch (Throwable ignored) {}
    }

    private void dispatchNextBatchItem() {
        if (batchIndex >= batchQueue.size()) {
            String summary = "Uninstalled " + batchCompleted + " of " + batchQueue.size() + " apps";
            Toast.makeText(this, summary, Toast.LENGTH_LONG).show();
            postBatchCompletionNotification(batchCompleted, batchQueue.size(), Collections.emptyList(), Collections.emptyList());
            selectedPackages.clear();
            updateBatchUi();
            loadInstalledApps();
            return;
        }
        AppItem item = batchQueue.get(batchIndex);
        Intent i = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + item.packageName));
        i.putExtra(Intent.EXTRA_RETURN_RESULT, true);
        startActivityForResult(i, REQ_UNINSTALL_BATCH);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_UNINSTALL_SINGLE) {
            if (!isPackageInstalled(pendingSinglePkg)) {
                recordUninstalled(pendingSinglePkg);
            }
            loadInstalledApps();
        } else if (requestCode == REQ_UNINSTALL_BATCH) {
            if (batchIndex < batchQueue.size()) {
                AppItem item = batchQueue.get(batchIndex);
                if (!isPackageInstalled(item.packageName)) {
                    batchCompleted++;
                    recordUninstalled(item);
                }
                batchIndex++;
                dispatchNextBatchItem();
            }
        }
    }

    private boolean isPackageInstalled(String pkg) {
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private void launchApp(AppItem app) {
        Intent launch = getPackageManager().getLaunchIntentForPackage(app.packageName);
        if (launch == null) {
            Toast.makeText(this, app.label + " has no main activity to launch.", Toast.LENGTH_SHORT).show();
            return;
        }
        startActivity(launch);
    }

    private void openAppDetails(String pkg) {
        Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg));
        startActivity(i);
    }

    private void openInPlayStore(String pkg) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + pkg)));
        } catch (Exception e) {
            startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://play.google.com/store/apps/details?id=" + pkg)));
        }
    }

    private void backupApk(AppItem app) {
        executor.execute(() -> {
            try {
                File dir = new File(Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS), "FS-APK-Backups");
                if (!dir.exists()) dir.mkdirs();
                String safe = app.label.replaceAll("[^a-zA-Z0-9._-]", "_");
                File out = new File(dir, safe + "_v" + app.versionName + ".apk");
                try (FileInputStream in = new FileInputStream(new File(app.sourceDir));
                     FileOutputStream fos = new FileOutputStream(out)) {
                    byte[] buf = new byte[32768];
                    int n;
                    while ((n = in.read(buf)) >= 0) fos.write(buf, 0, n);
                }
                mainHandler.post(() -> Toast.makeText(this,
                        "Exported APK to " + out.getAbsolutePath(), Toast.LENGTH_LONG).show());
            } catch (Exception ex) {
                mainHandler.post(() -> Toast.makeText(this,
                        "APK export failed: " + ex.getMessage(), Toast.LENGTH_LONG).show());
            }
        });
    }

    private void recordUninstalled(String pkg) {
        for (AppItem a : allApps) {
            if (a.packageName.equals(pkg)) {
                recordUninstalled(a);
                return;
            }
        }
    }

    private void recordUninstalled(AppItem item) {
        try {
            SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
            JSONArray arr = new JSONArray(p.getString("history_json", "[]"));
            JSONObject o = new JSONObject();
            o.put("label", item.label);
            o.put("pkg", item.packageName);
            o.put("size", item.sizeBytes);
            o.put("ts", System.currentTimeMillis());
            JSONArray next = new JSONArray();
            next.put(o);
            for (int i = 0; i < arr.length() && i < 100; i++) next.put(arr.get(i));
            p.edit().putString("history_json", next.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    private void renderHistory() {
        try {
            SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
            JSONArray arr = new JSONArray(p.getString("history_json", "[]"));
            if (arr.length() == 0) {
                UiTheme.add(this, listContainer, UiTheme.text(this, "No uninstall history yet.", 13, UiTheme.TEXT_MUTED, false), 8);
                return;
            }
            SimpleDateFormat df = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                String label = o.optString("label", "");
                String pkg = o.optString("pkg", "");
                long size = o.optLong("size", 0L);
                long ts = o.optLong("ts", 0L);
                LinearLayout card = UiTheme.card(this);
                UiTheme.add(this, card, UiTheme.text(this, label, 13, UiTheme.TEXT_PRIMARY, true), 2);
                UiTheme.add(this, card, UiTheme.text(this,
                        pkg + " • " + MobileTools.formatSize(size) + " • " + df.format(new Date(ts)),
                        10, UiTheme.TEXT_MUTED, false), 6);
                UiTheme.add(this, card, UiTheme.compactButton(this, "Search in Google Play", () -> openInPlayStore(pkg)), 0);
                UiTheme.add(this, listContainer, card, 6);
            }
        } catch (Exception ignored) {
        }
    }
}
