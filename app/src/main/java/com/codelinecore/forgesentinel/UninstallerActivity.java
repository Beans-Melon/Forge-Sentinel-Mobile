package com.codelinecore.forgesentinel;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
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
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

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

import rikka.shizuku.Shizuku;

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
    private static final int REQ_SHIZUKU_UNINSTALL = 6103;
    private static final String PREFS = "fs_uninstaller";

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

    private IChargeShellService shizukuShell;
    private boolean shizukuBound = false;
    private final Shizuku.UserServiceArgs shizukuServiceArgs = new Shizuku.UserServiceArgs(
            new ComponentName("com.codelinecore.forgesentinel", ChargeShellUserService.class.getName()))
            .daemon(false)
            .processNameSuffix("uninstaller_shell")
            .debuggable(false)
            .version(2);
    private final ServiceConnection shizukuConn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            shizukuShell = IChargeShellService.Stub.asInterface(service);
            shizukuBound = true;
            mainHandler.post(() -> updateShizukuBadge());
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            shizukuShell = null;
            shizukuBound = false;
            mainHandler.post(() -> updateShizukuBadge());
        }
    };
    private final Shizuku.OnRequestPermissionResultListener shizukuPermListener = (requestCode, grantResult) -> {
        if (requestCode == REQ_SHIZUKU_UNINSTALL && grantResult == PackageManager.PERMISSION_GRANTED) {
            tryBindShizuku();
            mainHandler.post(() -> Toast.makeText(this, "Shizuku silent batch uninstall enabled!", Toast.LENGTH_SHORT).show());
        }
    };

    private FilterTab activeTab = FilterTab.USER;
    private SortMode sortMode = SortMode.SIZE_DESC;
    private String searchQuery = "";
    private boolean batchMode = false;

    private TextView statsBadge;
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

        buildUi();
        initShizuku();
        loadInstalledApps();
    }

    @Override
    protected void onDestroy() {
        try {
            Shizuku.removeRequestPermissionResultListener(shizukuPermListener);
            if (shizukuBound) {
                Shizuku.unbindUserService(shizukuServiceArgs, shizukuConn, true);
                shizukuBound = false;
            }
        } catch (Throwable ignored) {}
        executor.shutdownNow();
        super.onDestroy();
    }

    private void initShizuku() {
        try {
            Shizuku.addRequestPermissionResultListener(shizukuPermListener);
            if (Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                tryBindShizuku();
            }
        } catch (Throwable ignored) {}
    }

    private void tryBindShizuku() {
        try {
            if (!shizukuBound && Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                Shizuku.bindUserService(shizukuServiceArgs, shizukuConn);
            }
        } catch (Throwable ignored) {}
    }

    private boolean isShizukuSilentReady() {
        try {
            return shizukuBound && shizukuShell != null && Shizuku.pingBinder()
                    && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void updateShizukuBadge() {
        if (statsBadge == null) return;
        if (isShizukuSilentReady()) {
            UiTheme.updateBadge(this, statsBadge, "SILENT READY", UiTheme.GREEN);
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
        pendingSinglePkg = app.packageName;
        Intent i = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + app.packageName));
        i.putExtra(Intent.EXTRA_RETURN_RESULT, true);
        startActivityForResult(i, REQ_UNINSTALL_SINGLE);
    }

    private void startBatchUninstall() {
        if (selectedPackages.isEmpty()) {
            Toast.makeText(this, "No App Selected.", Toast.LENGTH_SHORT).show();
            return;
        }
        batchQueue.clear();
        StringBuilder names = new StringBuilder();
        for (AppItem a : allApps) {
            if (selectedPackages.contains(a.packageName) && a.canUninstall) {
                batchQueue.add(a);
                if (names.length() > 0) names.append("\n");
                names.append("• ").append(a.label);
            }
        }
        if (batchQueue.isEmpty()) return;
        batchIndex = 0;
        batchCompleted = 0;

        if (isShizukuSilentReady()) {
            // Single confirmation -> silent batch uninstall of all selected apps with ZERO per-app OS prompts
            new AlertDialog.Builder(this)
                    .setTitle("Silent Batch Uninstall (" + batchQueue.size() + " apps)")
                    .setMessage(names + "\n\nAll selected apps will be uninstalled silently via Shizuku with no further prompts.")
                    .setPositiveButton("Uninstall All", (d, w) -> runSilentBatchUninstall())
                    .setNegativeButton("Cancel", null)
                    .show();
            return;
        }

        // Check if Shizuku is running but needs permission grant
        boolean shizukuRunning = false;
        try {
            shizukuRunning = Shizuku.pingBinder();
        } catch (Throwable ignored) {}

        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle("Batch Uninstall (" + batchQueue.size() + " apps)")
                .setMessage(names + (shizukuRunning
                        ? "\n\nTap 'Enable Silent Mode' to grant Shizuku and uninstall all apps with ZERO extra prompts."
                        : "\n\nAndroid OS enforces per-app confirmation unless Shizuku is running. Start Shizuku for 1-click silent batch uninstall, or proceed with OS prompts."))
                .setPositiveButton("Proceed", (d, w) -> dispatchNextBatchItem())
                .setNegativeButton("Cancel", null);
        if (shizukuRunning) {
            b.setNeutralButton("Enable Silent Mode", (d, w) -> {
                try {
                    Shizuku.requestPermission(REQ_SHIZUKU_UNINSTALL);
                } catch (Throwable ignored) {}
            });
        }
        b.show();
    }

    private void runSilentBatchUninstall() {
        final List<AppItem> queueCopy = new ArrayList<>(batchQueue);
        UiTheme.updateBadge(this, statsBadge, "0/" + queueCopy.size(), UiTheme.AMBER);
        executor.execute(() -> {
            int removed = 0;
            for (int i = 0; i < queueCopy.size(); i++) {
                AppItem item = queueCopy.get(i);
                final int step = i + 1;
                mainHandler.post(() -> UiTheme.updateBadge(this, statsBadge, step + "/" + queueCopy.size(), UiTheme.AMBER));
                boolean ok = false;
                try {
                    String out = shizukuShell != null ? shizukuShell.execCommand("pm uninstall " + item.packageName) : "";
                    if (out != null && out.toLowerCase(Locale.US).contains("success")) {
                        ok = true;
                    } else if (shizukuShell != null) {
                        String outUser0 = shizukuShell.execCommand("pm uninstall --user 0 " + item.packageName);
                        ok = outUser0 != null && outUser0.toLowerCase(Locale.US).contains("success");
                    }
                } catch (Throwable ignored) {}
                if (ok || !isPackageInstalled(item.packageName)) {
                    removed++;
                    recordUninstalled(item);
                }
            }
            final int totalRemoved = removed;
            mainHandler.post(() -> {
                if (isFinishing()) return;
                Toast.makeText(this, "Silently uninstalled " + totalRemoved + " of " + queueCopy.size() + " app(s).", Toast.LENGTH_LONG).show();
                selectedPackages.clear();
                updateBatchUi();
                loadInstalledApps();
            });
        });
    }

    private void dispatchNextBatchItem() {
        if (batchIndex >= batchQueue.size()) {
            Toast.makeText(this, "Uninstalled " + batchCompleted + " app(s).", Toast.LENGTH_LONG).show();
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
