package com.codelinecore.forgesentinel;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.StatFs;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * FS File Manager Pro:
 * - Dual-Pane workspace (Pane A / Pane B + Split View) with 1-tap Copy/Move to Other Pane
 * - Multi-select batch Copy, Move, Zip, AES-256-GCM Encrypt/Decrypt, Delete
 * - Built-in ZIP archive browser & Zip-Slip-safe extractor
 * - Storage Analyzer (recursive folder size breakdown)
 * - Deep recursive search, Show Hidden (.*), Sort (Name/Size/Date), and Bookmarks
 * - Seamless handoff to FS Media Player, Native Torrent Engine, Text Editor & PDF Export
 */
public class FileManagerActivity extends Activity {

    public static final String EXTRA_INITIAL_DIR = "extra_initial_dir";
    public static final String EXTRA_INITIAL_SEARCH = "extra_initial_search";
    private static final String PREFS_BOOKMARKS = "fs_fm_bookmarks";

    private enum SortMode { NAME, SIZE, DATE }

    private final ExecutorService bgExecutor = Executors.newSingleThreadExecutor();
    private final Set<String> selectedPaths = new LinkedHashSet<>();
    private final List<File> clipboardFiles = new ArrayList<>();
    private boolean clipboardCut = false;

    private File dirA;
    private File dirB;
    private boolean activePaneB = false;
    private boolean dualSplit = false;
    private boolean multiSelectMode = false;
    private boolean showHidden = false;
    private boolean deepSearch = false;
    private SortMode sortMode = SortMode.NAME;
    private String searchQuery = "";

    private TextView storageBadge;
    private TextView pathText;
    private LinearLayout permissionBanner;
    private LinearLayout chipsContainer;
    private LinearLayout batchBar;
    private LinearLayout pasteBar;
    private TextView pasteInfoText;
    private LinearLayout panesRow;
    private LinearLayout listA;
    private LinearLayout listB;
    private ScrollView scrollB;

    private Button paneABtn;
    private Button paneBBtn;
    private Button dualBtn;
    private Button selectModeBtn;
    private Button sortBtn;
    private Button hiddenBtn;
    private Button deepBtn;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(UiTheme.BG);
        getWindow().setNavigationBarColor(UiTheme.BG);

        File rootDir = Environment.isExternalStorageManager()
                ? Environment.getExternalStorageDirectory()
                : getFilesDir();
        dirA = rootDir;
        if (getIntent() != null) {
            String initDir = getIntent().getStringExtra(EXTRA_INITIAL_DIR);
            if (initDir != null && !initDir.trim().isEmpty()) {
                File f = new File(initDir.trim());
                if (f.isFile() && f.getParentFile() != null) {
                    dirA = f.getParentFile();
                } else if (f.isDirectory()) {
                    dirA = f;
                }
            }
            String initSearch = getIntent().getStringExtra(EXTRA_INITIAL_SEARCH);
            if (initSearch != null && !initSearch.trim().isEmpty()) {
                searchQuery = initSearch.trim();
            }
        }
        File dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        dirB = (dl != null && dl.exists()) ? dl : rootDir;

        LinearLayout root = UiTheme.vertical(this);
        root.setBackgroundColor(UiTheme.BG);
        UiTheme.insetRoot(root, 12, 10, 12);

        // Top App Bar
        LinearLayout topBar = UiTheme.horizontal(this);
        topBar.addView(UiTheme.compactButton(this, "← Back", this::finish));
        topBar.addView(UiTheme.brandIcon(this, 24));
        TextView title = UiTheme.text(this, " FS File Manager", 17, UiTheme.TEXT_PRIMARY, true);
        topBar.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        storageBadge = UiTheme.badge(this, "STORAGE", UiTheme.ORANGE);
        topBar.addView(storageBadge);
        UiTheme.add(this, root, topBar, 2);
        root.addView(UiTheme.divider(this));

        // Dual-Pane Switcher Row
        LinearLayout paneBar = UiTheme.horizontal(this);
        paneABtn = UiTheme.compactButton(this, "Pane A", () -> switchPane(false));
        paneBBtn = UiTheme.compactButton(this, "Pane B", () -> switchPane(true));
        dualBtn = UiTheme.compactButton(this, "Dual: Off", this::toggleDualSplit);
        selectModeBtn = UiTheme.compactButton(this, "Select", this::toggleMultiSelect);
        Button analyzeBtn = UiTheme.compactButton(this, "Analyze", this::runStorageAnalyzer);

        addWeighted(paneBar, paneABtn, 4);
        addWeighted(paneBar, paneBBtn, 4);
        addWeighted(paneBar, dualBtn, 4);
        addWeighted(paneBar, selectModeBtn, 4);
        addWeighted(paneBar, analyzeBtn, 0);
        UiTheme.add(this, root, paneBar, 6);

        // Quick-Jump Storage & Bookmark Chips
        HorizontalScrollView chipsScroll = new HorizontalScrollView(this);
        chipsScroll.setHorizontalScrollBarEnabled(false);
        chipsContainer = UiTheme.horizontal(this);
        chipsScroll.addView(chipsContainer);
        UiTheme.add(this, root, chipsScroll, 6);
        rebuildChips();

        // Permission Banner
        permissionBanner = UiTheme.card(this);
        UiTheme.add(this, permissionBanner, UiTheme.text(this,
                "Grant 'All files access' for full Internal Storage, Dual-Pane & Archive access.",
                12, UiTheme.AMBER, false), 6);
        UiTheme.add(this, permissionBanner, UiTheme.primaryButton(this, "Grant All Files Access", this::requestAllFilesAccess), 0);
        UiTheme.add(this, root, permissionBanner, 6);

        // Search + Deep/Hidden toggles
        LinearLayout searchRow = UiTheme.horizontal(this);
        EditText searchInput = new EditText(this);
        searchInput.setHint("Search files…");
        searchInput.setTextColor(UiTheme.TEXT_PRIMARY);
        searchInput.setHintTextColor(UiTheme.TEXT_MUTED);
        searchInput.setTextSize(13);
        searchInput.setSingleLine(true);
        searchInput.setPadding(UiTheme.dp(this, 10), UiTheme.dp(this, 8), UiTheme.dp(this, 10), UiTheme.dp(this, 8));
        searchInput.setBackground(UiTheme.outlinedRounded(UiTheme.CARD, UiTheme.BORDER, 10, this));
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery = s != null ? s.toString().trim().toLowerCase(Locale.US) : "";
                renderAll();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        sLp.rightMargin = UiTheme.dp(this, 6);
        searchRow.addView(searchInput, sLp);

        deepBtn = UiTheme.compactButton(this, "Deep: Off", this::toggleDeepSearch);
        hiddenBtn = UiTheme.compactButton(this, ".* Off", this::toggleHidden);
        searchRow.addView(deepBtn);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hLp.leftMargin = UiTheme.dp(this, 4);
        searchRow.addView(hiddenBtn, hLp);
        UiTheme.add(this, root, searchRow, 6);

        // Path + Toolbar
        pathText = UiTheme.text(this, dirA.getAbsolutePath(), 11, UiTheme.ORANGE, true);
        UiTheme.add(this, root, pathText, 4);

        LinearLayout toolbar = UiTheme.horizontal(this);
        addWeighted(toolbar, UiTheme.compactButton(this, "↑ Up", this::navigateUp), 4);
        addWeighted(toolbar, UiTheme.compactButton(this, "+ Dir", this::createNewFolder), 4);
        addWeighted(toolbar, UiTheme.compactButton(this, "+ File", this::createNewFile), 4);
        sortBtn = UiTheme.compactButton(this, "Sort: Name", this::cycleSort);
        addWeighted(toolbar, sortBtn, 4);
        addWeighted(toolbar, UiTheme.compactButton(this, "★ Pin", this::pinCurrentFolder), 0);
        UiTheme.add(this, root, toolbar, 6);

        // Multi-Select Batch Action Bar
        batchBar = UiTheme.vertical(this);
        batchBar.setVisibility(View.GONE);
        LinearLayout bRow1 = UiTheme.horizontal(this);
        addWeighted(bRow1, UiTheme.compactButton(this, "Copy", () -> stageClipboard(false)), 4);
        addWeighted(bRow1, UiTheme.compactButton(this, "Cut", () -> stageClipboard(true)), 4);
        addWeighted(bRow1, UiTheme.compactButton(this, "Zip", this::zipSelected), 4);
        addWeighted(bRow1, UiTheme.compactButton(this, "Encrypt", this::encryptSelected), 0);
        UiTheme.add(this, batchBar, bRow1, 4);
        LinearLayout bRow2 = UiTheme.horizontal(this);
        addWeighted(bRow2, UiTheme.compactButton(this, "To Other Pane", this::copySelectedToOtherPane), 4);
        addWeighted(bRow2, UiTheme.compactButton(this, "Delete", this::deleteSelected), 4);
        addWeighted(bRow2, UiTheme.compactButton(this, "Done", this::clearMultiSelect), 0);
        UiTheme.add(this, batchBar, bRow2, 0);
        UiTheme.add(this, root, batchBar, 6);

        // Clipboard Paste Bar
        pasteBar = UiTheme.horizontal(this);
        pasteBar.setVisibility(View.GONE);
        pasteInfoText = UiTheme.text(this, "0 items", 12, UiTheme.TEXT_PRIMARY, true);
        pasteBar.addView(pasteInfoText, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        pasteBar.addView(UiTheme.primaryButton(this, "Paste Here", this::pasteClipboardHere));
        Button clrClip = UiTheme.compactButton(this, "✕", () -> {
            clipboardFiles.clear();
            pasteBar.setVisibility(View.GONE);
        });
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cLp.leftMargin = UiTheme.dp(this, 6);
        pasteBar.addView(clrClip, cLp);
        UiTheme.add(this, root, pasteBar, 6);

        // Dual Pane Container
        panesRow = UiTheme.horizontal(this);
        ScrollView scrollA = new ScrollView(this);
        scrollA.setFillViewport(true);
        listA = UiTheme.vertical(this);
        scrollA.addView(listA);

        scrollB = new ScrollView(this);
        scrollB.setFillViewport(true);
        listB = UiTheme.vertical(this);
        scrollB.addView(listB);
        scrollB.setVisibility(View.GONE);

        panesRow.addView(scrollA, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        bLp.leftMargin = UiTheme.dp(this, 6);
        panesRow.addView(scrollB, bLp);

        root.addView(panesRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        updatePaneButtons();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStorageBadge();
        permissionBanner.setVisibility(Environment.isExternalStorageManager() ? View.GONE : View.VISIBLE);
        renderAll();
    }

    private File getActiveDir() {
        return activePaneB ? dirB : dirA;
    }

    private void setActiveDir(File dir) {
        if (activePaneB) dirB = dir;
        else dirA = dir;
    }

    private File getOtherDir() {
        return activePaneB ? dirA : dirB;
    }

    private void switchPane(boolean paneB) {
        activePaneB = paneB;
        updatePaneButtons();
        renderAll();
    }

    private void toggleDualSplit() {
        dualSplit = !dualSplit;
        dualBtn.setText(dualSplit ? "Dual: On" : "Dual: Off");
        scrollB.setVisibility(dualSplit ? View.VISIBLE : View.GONE);
        renderAll();
    }

    private void updatePaneButtons() {
        paneABtn.setBackground(UiTheme.outlinedRounded(
                !activePaneB ? UiTheme.ORANGE : UiTheme.CARD_ALT,
                !activePaneB ? UiTheme.ORANGE : UiTheme.BORDER, 8, this));
        paneBBtn.setBackground(UiTheme.outlinedRounded(
                activePaneB ? UiTheme.ORANGE : UiTheme.CARD_ALT,
                activePaneB ? UiTheme.ORANGE : UiTheme.BORDER, 8, this));
    }

    private void rebuildChips() {
        chipsContainer.removeAllViews();
        addQuickChip(chipsContainer, "Internal", Environment.getExternalStorageDirectory());
        addQuickChip(chipsContainer, "Downloads", Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS));
        addQuickChip(chipsContainer, "Documents", Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS));
        addQuickChip(chipsContainer, "Pictures", Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES));
        addQuickChip(chipsContainer, "App Files", getFilesDir());

        SharedPreferences sp = getSharedPreferences(PREFS_BOOKMARKS, MODE_PRIVATE);
        Set<String> pins = sp.getStringSet("pins", Collections.emptySet());
        for (String path : pins) {
            File f = new File(path);
            if (f.exists() && f.isDirectory()) {
                addQuickChip(chipsContainer, "★ " + f.getName(), f);
            }
        }
    }

    private void pinCurrentFolder() {
        File cur = getActiveDir();
        SharedPreferences sp = getSharedPreferences(PREFS_BOOKMARKS, MODE_PRIVATE);
        Set<String> pins = new HashSet<>(sp.getStringSet("pins", Collections.emptySet()));
        String p = cur.getAbsolutePath();
        if (pins.contains(p)) {
            pins.remove(p);
            Toast.makeText(this, "Removed bookmark: " + cur.getName(), Toast.LENGTH_SHORT).show();
        } else {
            pins.add(p);
            Toast.makeText(this, "Pinned: " + cur.getName(), Toast.LENGTH_SHORT).show();
        }
        sp.edit().putStringSet("pins", pins).apply();
        rebuildChips();
    }

    private void addQuickChip(LinearLayout parent, String label, File target) {
        Button chip = UiTheme.compactButton(this, label, () -> {
            if (target != null && target.exists()) {
                setActiveDir(target);
                renderAll();
            } else {
                Toast.makeText(this, label + " folder not accessible", Toast.LENGTH_SHORT).show();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = UiTheme.dp(this, 6);
        parent.addView(chip, lp);
    }

    private void addWeighted(LinearLayout row, View v, int rightMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        if (rightMarginDp > 0) lp.rightMargin = UiTheme.dp(this, rightMarginDp);
        row.addView(v, lp);
    }

    private void refreshStorageBadge() {
        try {
            StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
            String free = DiagnosticsReader.formatGiB(fs.getAvailableBytes());
            UiTheme.updateBadge(this, storageBadge, free + " FREE", UiTheme.GREEN);
        } catch (Exception ignored) {}
    }

    private void requestAllFilesAccess() {
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
            i.setData(Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            } catch (Exception ignored) {}
        }
    }

    private void navigateUp() {
        File parent = getActiveDir().getParentFile();
        if (parent != null && parent.canRead()) {
            setActiveDir(parent);
            renderAll();
        } else {
            Toast.makeText(this, "At root directory", Toast.LENGTH_SHORT).show();
        }
    }

    private void cycleSort() {
        SortMode[] all = SortMode.values();
        sortMode = all[(sortMode.ordinal() + 1) % all.length];
        sortBtn.setText("Sort: " + (sortMode == SortMode.NAME ? "Name" : (sortMode == SortMode.SIZE ? "Size" : "Date")));
        renderAll();
    }

    private void toggleHidden() {
        showHidden = !showHidden;
        hiddenBtn.setText(showHidden ? ".* On" : ".* Off");
        renderAll();
    }

    private void toggleDeepSearch() {
        deepSearch = !deepSearch;
        deepBtn.setText(deepSearch ? "Deep: On" : "Deep: Off");
        renderAll();
    }

    private void toggleMultiSelect() {
        multiSelectMode = !multiSelectMode;
        if (!multiSelectMode) selectedPaths.clear();
        selectModeBtn.setText(multiSelectMode ? "Cancel" : "Select");
        batchBar.setVisibility(multiSelectMode ? View.VISIBLE : View.GONE);
        renderAll();
    }

    private void clearMultiSelect() {
        multiSelectMode = false;
        selectedPaths.clear();
        selectModeBtn.setText("Select");
        batchBar.setVisibility(View.GONE);
        renderAll();
    }

    private void renderAll() {
        File active = getActiveDir();
        pathText.setText((activePaneB ? "[Pane B] " : "[Pane A] ") + active.getAbsolutePath());
        if (dualSplit) {
            renderPane(dirA, listA, false);
            renderPane(dirB, listB, true);
        } else {
            renderPane(active, listA, activePaneB);
        }
    }

    private void renderPane(File dir, LinearLayout container, boolean isPaneB) {
        container.removeAllViews();

        List<File> items = new ArrayList<>();
        if (deepSearch && !searchQuery.isEmpty()) {
            FileOpsPro.deepSearch(dir, searchQuery, items, 150, 0);
        } else {
            File[] raw = dir.listFiles();
            if (raw == null) {
                LinearLayout card = UiTheme.card(this);
                UiTheme.add(this, card, UiTheme.text(this,
                        "Cannot read folder. Grant 'All files access' or tap App Files.",
                        12, UiTheme.AMBER, false), 0);
                UiTheme.add(this, container, card, 6);
                return;
            }
            for (File f : raw) {
                if (!showHidden && f.getName().startsWith(".")) continue;
                if (searchQuery.isEmpty() || f.getName().toLowerCase(Locale.US).contains(searchQuery)) {
                    items.add(f);
                }
            }
        }

        items.sort((a, b) -> {
            if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
            if (sortMode == SortMode.SIZE && !a.isDirectory() && !b.isDirectory()) {
                return Long.compare(b.length(), a.length());
            }
            if (sortMode == SortMode.DATE) {
                return Long.compare(b.lastModified(), a.lastModified());
            }
            return a.getName().compareToIgnoreCase(b.getName());
        });

        if (items.isEmpty()) {
            LinearLayout card = UiTheme.card(this);
            UiTheme.add(this, card, UiTheme.text(this,
                    searchQuery.isEmpty() ? "Empty folder." : "No matches for '" + searchQuery + "'.",
                    12, UiTheme.TEXT_MUTED, false), 0);
            UiTheme.add(this, container, card, 6);
            return;
        }

        SimpleDateFormat df = new SimpleDateFormat("MM-dd HH:mm", Locale.US);
        for (File f : items) {
            LinearLayout card = UiTheme.card(this);
            boolean isSel = selectedPaths.contains(f.getAbsolutePath());
            if (isSel) {
                card.setBackground(UiTheme.outlinedRounded(UiTheme.SELECTION, UiTheme.ORANGE, 12, this));
            }

            LinearLayout header = UiTheme.horizontal(this);
            String tag = f.isDirectory() ? "DIR" : fileTag(f.getName());
            int tagColor = isSel ? UiTheme.ORANGE : (f.isDirectory() ? UiTheme.ORANGE : UiTheme.TEXT_MUTED);
            header.addView(UiTheme.badge(this, tag, tagColor));

            TextView name = UiTheme.text(this, "  " + f.getName(), 13, UiTheme.TEXT_PRIMARY, true);
            header.addView(name, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            UiTheme.add(this, card, header, 3);

            String meta = (f.isDirectory() ? "Folder" : MobileTools.formatSize(f.length()))
                    + " · " + df.format(new Date(f.lastModified()));
            UiTheme.add(this, card, UiTheme.text(this, meta, 11, UiTheme.TEXT_MUTED, false), 0);

            card.setOnClickListener(v -> {
                if (multiSelectMode) {
                    toggleFileSelection(f);
                    return;
                }
                if (f.isDirectory()) {
                    if (dualSplit) {
                        if (isPaneB) dirB = f;
                        else dirA = f;
                        activePaneB = isPaneB;
                        updatePaneButtons();
                    } else {
                        setActiveDir(f);
                    }
                    renderAll();
                } else {
                    showFileActions(f);
                }
            });

            card.setOnLongClickListener(v -> {
                if (!multiSelectMode) {
                    multiSelectMode = true;
                    selectModeBtn.setText("Cancel");
                    batchBar.setVisibility(View.VISIBLE);
                }
                toggleFileSelection(f);
                return true;
            });

            UiTheme.add(this, container, card, 5);
        }
    }

    private void toggleFileSelection(File f) {
        String p = f.getAbsolutePath();
        if (selectedPaths.contains(p)) selectedPaths.remove(p);
        else selectedPaths.add(p);
        renderAll();
    }

    private List<File> getSelectedFiles() {
        List<File> out = new ArrayList<>();
        for (String p : selectedPaths) {
            File f = new File(p);
            if (f.exists()) out.add(f);
        }
        return out;
    }

    private void stageClipboard(boolean cut) {
        List<File> sel = getSelectedFiles();
        if (sel.isEmpty()) {
            Toast.makeText(this, "Select at least one item", Toast.LENGTH_SHORT).show();
            return;
        }
        clipboardFiles.clear();
        clipboardFiles.addAll(sel);
        clipboardCut = cut;
        pasteInfoText.setText((cut ? "Cut: " : "Copied: ") + sel.size() + " item(s)");
        pasteBar.setVisibility(View.VISIBLE);
        clearMultiSelect();
    }

    private void pasteClipboardHere() {
        if (clipboardFiles.isEmpty()) return;
        File destDir = getActiveDir();
        boolean cut = clipboardCut;
        List<File> sources = new ArrayList<>(clipboardFiles);
        Toast.makeText(this, (cut ? "Moving " : "Copying ") + sources.size() + " item(s)…", Toast.LENGTH_SHORT).show();
        bgExecutor.execute(() -> {
            int ok = 0;
            for (File src : sources) {
                try {
                    if (cut) {
                        File dest = new File(destDir, src.getName());
                        if (!src.renameTo(dest)) {
                            FileOpsPro.copyRecursive(src, destDir);
                            FileOpsPro.deleteRecursive(src);
                        }
                    } else {
                        FileOpsPro.copyRecursive(src, destDir);
                    }
                    ok++;
                } catch (Exception ignored) {}
            }
            final int fOk = ok;
            runOnUiThread(() -> {
                if (cut) {
                    clipboardFiles.clear();
                    pasteBar.setVisibility(View.GONE);
                }
                Toast.makeText(this, (cut ? "Moved " : "Copied ") + fOk + " item(s)", Toast.LENGTH_SHORT).show();
                renderAll();
            });
        });
    }

    private void copySelectedToOtherPane() {
        List<File> sel = getSelectedFiles();
        if (sel.isEmpty()) return;
        File target = getOtherDir();
        bgExecutor.execute(() -> {
            int ok = 0;
            for (File f : sel) {
                try {
                    FileOpsPro.copyRecursive(f, target);
                    ok++;
                } catch (Exception ignored) {}
            }
            final int fOk = ok;
            runOnUiThread(() -> {
                clearMultiSelect();
                Toast.makeText(this, "Copied " + fOk + " item(s) to " + target.getName(), Toast.LENGTH_SHORT).show();
            });
        });
    }

    private void zipSelected() {
        List<File> sel = getSelectedFiles();
        if (sel.isEmpty()) return;
        String defName = sel.size() == 1 ? (sel.get(0).getName() + ".zip") : ("Archive_" + System.currentTimeMillis() + ".zip");
        promptName("Create ZIP Archive", defName, zipName -> {
            if (!zipName.toLowerCase(Locale.US).endsWith(".zip")) zipName += ".zip";
            File dest = new File(getActiveDir(), zipName);
            Toast.makeText(this, "Compressing…", Toast.LENGTH_SHORT).show();
            bgExecutor.execute(() -> {
                try {
                    FileOpsPro.zipFiles(sel, dest);
                    runOnUiThread(() -> {
                        clearMultiSelect();
                        Toast.makeText(this, "Created " + dest.getName(), Toast.LENGTH_SHORT).show();
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> Toast.makeText(this, "ZIP failed: " + e.getMessage(), Toast.LENGTH_LONG).show());
                }
            });
        });
    }

    private void encryptSelected() {
        List<File> sel = getSelectedFiles();
        if (sel.isEmpty()) return;
        promptPassword("AES-256 Encrypt Selected", pass -> {
            bgExecutor.execute(() -> {
                int ok = 0;
                for (File f : sel) {
                    if (f.isFile()) {
                        try {
                            FileOpsPro.encryptAesGcm(f, new File(f.getParentFile(), f.getName() + ".fsenc"), pass);
                            ok++;
                        } catch (Exception ignored) {}
                    }
                }
                final int fOk = ok;
                runOnUiThread(() -> {
                    clearMultiSelect();
                    Toast.makeText(this, "Encrypted " + fOk + " file(s) (.fsenc)", Toast.LENGTH_SHORT).show();
                });
            });
        });
    }

    private void deleteSelected() {
        List<File> sel = getSelectedFiles();
        if (sel.isEmpty()) return;
        new AlertDialog.Builder(this)
                .setTitle("Delete " + sel.size() + " item(s)?")
                .setMessage("This cannot be undone.")
                .setPositiveButton("Delete", (d, w) -> bgExecutor.execute(() -> {
                    for (File f : sel) FileOpsPro.deleteRecursive(f);
                    runOnUiThread(() -> {
                        clearMultiSelect();
                        Toast.makeText(this, "Deleted", Toast.LENGTH_SHORT).show();
                    });
                }))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void runStorageAnalyzer() {
        File target = getActiveDir();
        Toast.makeText(this, "Analyzing folder sizes…", Toast.LENGTH_SHORT).show();
        bgExecutor.execute(() -> {
            File[] children = target.listFiles();
            if (children == null) return;
            List<File> list = new ArrayList<>();
            Collections.addAll(list, children);
            List<long[]> sizes = new ArrayList<>();
            long total = 0L;
            for (File f : list) {
                long sz = f.isDirectory() ? FileOpsPro.computeDirSize(f, 0) : f.length();
                sizes.add(new long[]{list.indexOf(f), sz});
                total += sz;
            }
            sizes.sort((a, b) -> Long.compare(b[1], a[1]));
            final long fTotal = Math.max(1L, total);
            runOnUiThread(() -> {
                LinearLayout box = UiTheme.vertical(this);
                int p = UiTheme.dp(this, 12);
                box.setPadding(p, p, p, p);
                UiTheme.add(this, box, UiTheme.text(this,
                        "Total: " + MobileTools.formatSize(fTotal) + " in " + target.getName(),
                        13, UiTheme.ORANGE, true), 8);
                ScrollView sv = new ScrollView(this);
                LinearLayout rows = UiTheme.vertical(this);
                for (int i = 0; i < Math.min(25, sizes.size()); i++) {
                    int idx = (int) sizes.get(i)[0];
                    long sz = sizes.get(i)[1];
                    File f = list.get(idx);
                    int pct = (int) ((sz * 100L) / fTotal);
                    UiTheme.add(this, rows, UiTheme.text(this,
                            (f.isDirectory() ? "[DIR] " : "") + f.getName() + " — " + MobileTools.formatSize(sz) + " (" + pct + "%)",
                            12, UiTheme.TEXT_PRIMARY, false), 3);
                    ProgressBar pb = UiTheme.meter(this);
                    pb.setProgress(pct);
                    UiTheme.add(this, rows, pb, 6);
                }
                sv.addView(rows);
                box.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, UiTheme.dp(this, 320)));
                new AlertDialog.Builder(this)
                        .setTitle("Storage Analyzer")
                        .setView(box)
                        .setPositiveButton("Close", null)
                        .show();
            });
        });
    }

    private String fileTag(String name) {
        String lower = name.toLowerCase(Locale.US);
        if (lower.endsWith(".pdf")) return "PDF";
        if (lower.endsWith(".fsenc")) return "AES";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".webp")) return "IMG";
        if (lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".mov")
                || lower.endsWith(".webm") || lower.endsWith(".avi") || lower.endsWith(".3gp")
                || lower.endsWith(".m4v") || lower.endsWith(".ts")) return "VID";
        if (lower.endsWith(".mp3") || lower.endsWith(".m4a") || lower.endsWith(".aac")
                || lower.endsWith(".ogg") || lower.endsWith(".opus") || lower.endsWith(".wav")
                || lower.endsWith(".flac")) return "AUD";
        if (lower.endsWith(".apk")) return "APK";
        if (lower.endsWith(".torrent")) return "TOR";
        if (lower.endsWith(".zip") || lower.endsWith(".rar") || lower.endsWith(".7z")) return "ZIP";
        if (lower.endsWith(".txt") || lower.endsWith(".md") || lower.endsWith(".json") || lower.endsWith(".log") || lower.endsWith(".csv")) return "TXT";
        return "FILE";
    }

    private void showFileActions(File file) {
        String tag = fileTag(file.getName());
        boolean isTorrent = "TOR".equals(tag);
        boolean isMedia = "VID".equals(tag) || "AUD".equals(tag);
        boolean isZip = file.getName().toLowerCase(Locale.US).endsWith(".zip");
        boolean isEncrypted = "AES".equals(tag);

        List<String> opts = new ArrayList<>();
        if (isTorrent) opts.add("Download Content Natively (FS Engine)");
        if (isTorrent) opts.add("Inspect / Open Torrent (Magnet)");
        if (isMedia) opts.add("Play in FS Media Player");
        if (isZip) {
            opts.add("Browse ZIP Contents");
            opts.add("Extract ZIP Here");
        }
        if (isEncrypted) opts.add("Decrypt (AES-256)");
        else opts.add("Encrypt (AES-256)");
        if (!isTorrent && !isMedia && !isZip && !isEncrypted) {
            opts.add("Edit in Text Editor");
            opts.add("Convert text → PDF (save here)");
        }
        opts.add("Copy to Other Pane");
        opts.add("Duplicate file here");
        opts.add("Compute SHA-256 / MD5");
        opts.add("Properties");
        opts.add("Rename");
        opts.add("Delete");

        new AlertDialog.Builder(this)
                .setTitle(file.getName())
                .setItems(opts.toArray(new String[0]), (d, which) -> {
                    String chosen = opts.get(which);
                    if ("Download Content Natively (FS Engine)".equals(chosen)) {
                        Intent dlIntent = new Intent(this, DownloadManagerActivity.class);
                        dlIntent.putExtra(DownloadManagerActivity.EXTRA_TORRENT_URI, Uri.fromFile(file).toString());
                        startActivity(dlIntent);
                    } else if ("Inspect / Open Torrent (Magnet)".equals(chosen)) {
                        inspectTorrent(file);
                    } else if ("Play in FS Media Player".equals(chosen)) {
                        Intent playIntent = new Intent(this, MediaPlayerActivity.class);
                        playIntent.putExtra(MediaPlayerActivity.EXTRA_MEDIA_URI, Uri.fromFile(file).toString());
                        playIntent.putExtra(MediaPlayerActivity.EXTRA_MEDIA_TITLE, file.getName());
                        startActivity(playIntent);
                    } else if ("Browse ZIP Contents".equals(chosen)) {
                        browseZipDialog(file);
                    } else if ("Extract ZIP Here".equals(chosen)) {
                        extractZipHere(file);
                    } else if ("Encrypt (AES-256)".equals(chosen)) {
                        promptPassword("Encrypt " + file.getName(), pass -> bgExecutor.execute(() -> {
                            try {
                                File dest = new File(file.getParentFile(), file.getName() + ".fsenc");
                                FileOpsPro.encryptAesGcm(file, dest, pass);
                                runOnUiThread(() -> {
                                    Toast.makeText(this, "Encrypted: " + dest.getName(), Toast.LENGTH_SHORT).show();
                                    renderAll();
                                });
                            } catch (Exception e) {
                                runOnUiThread(() -> Toast.makeText(this, "Encrypt failed: " + e.getMessage(), Toast.LENGTH_LONG).show());
                            }
                        }));
                    } else if ("Decrypt (AES-256)".equals(chosen)) {
                        promptPassword("Decrypt " + file.getName(), pass -> bgExecutor.execute(() -> {
                            try {
                                String outName = file.getName().endsWith(".fsenc")
                                        ? file.getName().substring(0, file.getName().length() - 6)
                                        : ("dec_" + file.getName());
                                File dest = new File(file.getParentFile(), outName);
                                FileOpsPro.decryptAesGcm(file, dest, pass);
                                runOnUiThread(() -> {
                                    Toast.makeText(this, "Decrypted: " + dest.getName(), Toast.LENGTH_SHORT).show();
                                    renderAll();
                                });
                            } catch (Exception e) {
                                runOnUiThread(() -> Toast.makeText(this, "Decrypt failed: wrong password or corrupt file", Toast.LENGTH_LONG).show());
                            }
                        }));
                    } else if ("Edit in Text Editor".equals(chosen)) {
                        openEditor(file);
                    } else if ("Convert text → PDF (save here)".equals(chosen)) {
                        convertFileToPdfHere(file);
                    } else if ("Copy to Other Pane".equals(chosen)) {
                        bgExecutor.execute(() -> {
                            try {
                                FileOpsPro.copyRecursive(file, getOtherDir());
                                runOnUiThread(() -> Toast.makeText(this, "Copied to " + getOtherDir().getName(), Toast.LENGTH_SHORT).show());
                            } catch (Exception e) {
                                runOnUiThread(() -> Toast.makeText(this, "Copy failed: " + e.getMessage(), Toast.LENGTH_SHORT).show());
                            }
                        });
                    } else if ("Duplicate file here".equals(chosen)) {
                        duplicateFile(file);
                    } else if ("Compute SHA-256 / MD5".equals(chosen)) {
                        computeHash(file);
                    } else if ("Properties".equals(chosen)) {
                        showProperties(file);
                    } else if ("Rename".equals(chosen)) {
                        promptName("Rename file", file.getName(), newName -> {
                            File dest = new File(file.getParentFile(), newName);
                            if (file.renameTo(dest)) renderAll();
                            else Toast.makeText(this, "Rename failed", Toast.LENGTH_SHORT).show();
                        });
                    } else if ("Delete".equals(chosen)) {
                        confirmDeleteFile(file);
                    }
                })
                .show();
    }

    private void browseZipDialog(File zipFile) {
        bgExecutor.execute(() -> {
            try {
                List<String> entries = FileOpsPro.listZipEntries(zipFile);
                String body = entries.isEmpty() ? "(Empty archive)" : String.join("\n", entries);
                runOnUiThread(() -> new AlertDialog.Builder(this)
                        .setTitle("ZIP: " + zipFile.getName())
                        .setMessage(body)
                        .setPositiveButton("Extract Here", (d, w) -> extractZipHere(zipFile))
                        .setNegativeButton("Close", null)
                        .show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Cannot read ZIP: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        });
    }

    private void extractZipHere(File zipFile) {
        String folder = zipFile.getName().replaceAll("(?i)\\.zip$", "");
        File destDir = new File(getActiveDir(), folder);
        Toast.makeText(this, "Extracting…", Toast.LENGTH_SHORT).show();
        bgExecutor.execute(() -> {
            try {
                int count = FileOpsPro.unzip(zipFile, destDir);
                runOnUiThread(() -> {
                    Toast.makeText(this, "Extracted " + count + " file(s) to " + destDir.getName(), Toast.LENGTH_LONG).show();
                    renderAll();
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Extract failed: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        });
    }

    private void showProperties(File file) {
        String perms = (file.canRead() ? "r" : "-") + (file.canWrite() ? "w" : "-") + (file.canExecute() ? "x" : "-");
        String msg = "Name: " + file.getName()
                + "\nPath: " + file.getAbsolutePath()
                + "\nSize: " + MobileTools.formatSize(file.length()) + " (" + file.length() + " B)"
                + "\nPermissions: " + perms
                + "\nModified: " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date(file.lastModified()));
        new AlertDialog.Builder(this)
                .setTitle("Properties")
                .setMessage(msg)
                .setPositiveButton("Close", null)
                .show();
    }

    private void inspectTorrent(File file) {
        try {
            TorrentHelper.TorrentInfo info = TorrentHelper.parseTorrent(this, Uri.fromFile(file));
            String msg = "Name: " + info.name
                    + "\nSize: " + MobileTools.formatSize(info.totalBytes)
                    + "\nFiles: " + info.fileCount
                    + "\nInfo-Hash: " + info.infoHashHex;
            new AlertDialog.Builder(this)
                    .setTitle("Torrent Details")
                    .setMessage(msg)
                    .setPositiveButton("Download in FS Engine", (d, w) -> {
                        Intent dlIntent = new Intent(this, DownloadManagerActivity.class);
                        dlIntent.putExtra(DownloadManagerActivity.EXTRA_TORRENT_URI, Uri.fromFile(file).toString());
                        startActivity(dlIntent);
                    })
                    .setNeutralButton("Copy Magnet", (d, w) -> {
                        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                        if (cm != null) {
                            cm.setPrimaryClip(ClipData.newPlainText("Magnet", info.magnetUri));
                            Toast.makeText(this, "Magnet link copied", Toast.LENGTH_SHORT).show();
                        }
                    })
                    .setNegativeButton("Close", null)
                    .show();
        } catch (Exception e) {
            Toast.makeText(this, "Could not parse .torrent: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void confirmDeleteFile(File file) {
        new AlertDialog.Builder(this)
                .setTitle("Delete " + file.getName() + "?")
                .setMessage("This cannot be undone.")
                .setPositiveButton("Delete", (d, w) -> {
                    FileOpsPro.deleteRecursive(file);
                    renderAll();
                    Toast.makeText(this, "Deleted", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void createNewFolder() {
        promptName("New folder name", "NewFolder", name -> {
            File target = new File(getActiveDir(), name);
            if (target.mkdirs()) renderAll();
            else Toast.makeText(this, "Could not create folder", Toast.LENGTH_SHORT).show();
        });
    }

    private void createNewFile() {
        promptName("New text file name", "note.txt", name -> openEditor(new File(getActiveDir(), name)));
    }

    private void openEditor(File file) {
        String initial = file.exists() ? readTextSafe(file) : "";
        LinearLayout box = UiTheme.vertical(this);
        int p = UiTheme.dp(this, 12);
        box.setPadding(p, p, p, 0);
        box.setBackgroundColor(UiTheme.BG);

        EditText editor = new EditText(this);
        editor.setText(initial);
        editor.setTextColor(UiTheme.TEXT_PRIMARY);
        editor.setTypeface(Typeface.MONOSPACE);
        editor.setTextSize(13);
        editor.setMinLines(12);
        editor.setMaxLines(20);
        editor.setGravity(Gravity.TOP | Gravity.START);
        box.addView(editor);

        new AlertDialog.Builder(this)
                .setTitle("Editor: " + file.getName())
                .setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    try (FileOutputStream fos = new FileOutputStream(file, false)) {
                        fos.write(editor.getText().toString().getBytes(StandardCharsets.UTF_8));
                        Toast.makeText(this, "Saved " + file.getName(), Toast.LENGTH_SHORT).show();
                        renderAll();
                    } catch (Exception e) {
                        Toast.makeText(this, "Save failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                    }
                })
                .setNeutralButton("Export PDF here", (d, w) -> {
                    File pdfOut = new File(getActiveDir(), file.getName() + ".pdf");
                    try {
                        int pages = PdfConverter.textToPdf(this, editor.getText().toString(), Uri.fromFile(pdfOut));
                        Toast.makeText(this, "Saved " + pdfOut.getName() + " (" + pages + "p)", Toast.LENGTH_LONG).show();
                        renderAll();
                    } catch (Exception e) {
                        Toast.makeText(this, "PDF failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void convertFileToPdfHere(File file) {
        File pdfOut = new File(getActiveDir(), file.getName() + ".pdf");
        String text = readTextSafe(file);
        try {
            int pages = PdfConverter.textToPdf(this, text, Uri.fromFile(pdfOut));
            Toast.makeText(this, "Created " + pdfOut.getName() + " (" + pages + " page(s))", Toast.LENGTH_LONG).show();
            renderAll();
        } catch (Exception e) {
            Toast.makeText(this, "PDF failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void duplicateFile(File src) {
        File dest = new File(getActiveDir(), "copy_" + src.getName());
        try (FileInputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dest)) {
            byte[] buf = new byte[16384];
            int r;
            while ((r = in.read(buf)) != -1) {
                out.write(buf, 0, r);
            }
            renderAll();
            Toast.makeText(this, "Created " + dest.getName(), Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Copy failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void computeHash(File file) {
        Toast.makeText(this, "Computing SHA-256 & MD5…", Toast.LENGTH_SHORT).show();
        bgExecutor.execute(() -> {
            try {
                MobileTools.FileHashes h = MobileTools.computeFileHashes(this, Uri.fromFile(file));
                String msg = "File: " + h.fileName + "\nSize: " + MobileTools.formatSize(h.sizeBytes)
                        + "\n\nSHA-256:\n" + h.sha256 + "\n\nMD5:\n" + h.md5;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    new AlertDialog.Builder(this)
                            .setTitle("File Checksums")
                            .setMessage(msg)
                            .setPositiveButton("Close", null)
                            .setNeutralButton("Copy SHA-256", (d, w) -> {
                                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                                if (cm != null) {
                                    cm.setPrimaryClip(ClipData.newPlainText("SHA-256", h.sha256));
                                    Toast.makeText(this, "SHA-256 copied", Toast.LENGTH_SHORT).show();
                                }
                            })
                            .show();
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Hash failed: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        });
    }

    @Override
    protected void onDestroy() {
        bgExecutor.shutdownNow();
        super.onDestroy();
    }

    private String readTextSafe(File f) {
        StringBuilder sb = new StringBuilder();
        try (FileInputStream fis = new FileInputStream(f);
             BufferedReader br = new BufferedReader(new InputStreamReader(fis, StandardCharsets.UTF_8))) {
            String line;
            int lines = 0;
            while ((line = br.readLine()) != null && lines < 2000) {
                sb.append(line).append("\n");
                lines++;
            }
        } catch (Exception e) {
            return "Unable to read as UTF-8 text: " + e.getMessage();
        }
        return sb.toString();
    }

    private void promptName(String title, String initial, java.util.function.Consumer<String> onConfirm) {
        EditText input = new EditText(this);
        input.setText(initial);
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(input)
                .setPositiveButton("OK", (d, w) -> {
                    String val = input.getText().toString().trim();
                    if (!val.isEmpty()) onConfirm.accept(val);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void promptPassword(String title, java.util.function.Consumer<char[]> onConfirm) {
        EditText input = new EditText(this);
        input.setHint("Enter passphrase");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(input)
                .setPositiveButton("Confirm", (d, w) -> {
                    String val = input.getText().toString();
                    if (!val.isEmpty()) onConfirm.accept(val.toCharArray());
                    else Toast.makeText(this, "Passphrase required", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}
