package com.codelinecore.forgesentinel;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.StatFs;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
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
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Full-screen File Manager for Forge Sentinel Mobile with quick-jump shortcuts,
 * live search, sort toggle, folder/file creation, duplicate, rename, delete,
 * SHA-256/MD5 hashing, text editor, and PDF export.
 */
public class FileManagerActivity extends Activity {
    private final ExecutorService bgExecutor = Executors.newSingleThreadExecutor();
    private File currentDir;
    private String searchQuery = "";
    private boolean sortBySize = false;

    private TextView storageBadge;
    private TextView pathText;
    private LinearLayout permissionBanner;
    private LinearLayout fileListContainer;
    private Button sortBtn;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(UiTheme.BG);
        getWindow().setNavigationBarColor(UiTheme.BG);

        currentDir = Environment.isExternalStorageManager()
                ? Environment.getExternalStorageDirectory()
                : getFilesDir();

        LinearLayout root = UiTheme.vertical(this);
        root.setBackgroundColor(UiTheme.BG);
        int padH = UiTheme.dp(this, 14);
        int padTop = UiTheme.dp(this, 12);
        int padBot = UiTheme.dp(this, 14);
        root.setPadding(padH, padTop, padH, padBot);

        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets sys = insets.getInsets(WindowInsets.Type.systemBars());
                v.setPadding(padH + sys.left, padTop + sys.top, padH + sys.right, padBot + sys.bottom);
                return insets;
            });
        }

        // Top App Bar
        LinearLayout topBar = UiTheme.horizontal(this);
        Button backBtn = UiTheme.compactButton(this, "← Back", this::finish);
        topBar.addView(backBtn);
        topBar.addView(UiTheme.brandIcon(this, 26));

        TextView title = UiTheme.text(this, "  File Manager", 18, UiTheme.TEXT_PRIMARY, true);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        topBar.addView(title, tLp);

        storageBadge = UiTheme.badge(this, "STORAGE", UiTheme.ORANGE);
        topBar.addView(storageBadge);
        UiTheme.add(this, root, topBar, 10);

        // Quick-Jump Storage Chips
        HorizontalScrollView chipsScroll = new HorizontalScrollView(this);
        chipsScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = UiTheme.horizontal(this);
        addQuickChip(chips, "Internal", Environment.getExternalStorageDirectory());
        addQuickChip(chips, "Downloads", Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS));
        addQuickChip(chips, "Documents", Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS));
        addQuickChip(chips, "Pictures", Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES));
        addQuickChip(chips, "DCIM", Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM));
        addQuickChip(chips, "App Files", getFilesDir());
        chipsScroll.addView(chips);
        UiTheme.add(this, root, chipsScroll, 8);

        // Permission Banner (shown if All Files Access is not yet granted)
        permissionBanner = UiTheme.card(this);
        UiTheme.add(this, permissionBanner, UiTheme.text(this,
                "Grant 'All files access' to browse Internal Storage, Downloads, and Documents.",
                12, UiTheme.AMBER, false), 6);
        UiTheme.add(this, permissionBanner, UiTheme.primaryButton(this, "Grant All Files Access", this::requestAllFilesAccess), 0);
        UiTheme.add(this, root, permissionBanner, 8);

        // Search box
        EditText searchInput = new EditText(this);
        searchInput.setHint("Search files in current folder…");
        searchInput.setTextColor(UiTheme.TEXT_PRIMARY);
        searchInput.setHintTextColor(UiTheme.TEXT_MUTED);
        searchInput.setTextSize(14);
        searchInput.setPadding(UiTheme.dp(this, 12), UiTheme.dp(this, 9), UiTheme.dp(this, 12), UiTheme.dp(this, 9));
        searchInput.setBackground(UiTheme.outlinedRounded(UiTheme.CARD, UiTheme.BORDER, 10, this));
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery = s != null ? s.toString().trim().toLowerCase(Locale.US) : "";
                renderDirectory();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        UiTheme.add(this, root, searchInput, 8);

        // Breadcrumb + Toolbar
        pathText = UiTheme.text(this, currentDir.getAbsolutePath(), 12, UiTheme.ORANGE, true);
        UiTheme.add(this, root, pathText, 6);

        LinearLayout toolbar = UiTheme.horizontal(this);
        Button upBtn = UiTheme.compactButton(this, "↑ Up", this::navigateUp);
        Button newDirBtn = UiTheme.compactButton(this, "+ Folder", this::createNewFolder);
        Button newFileBtn = UiTheme.compactButton(this, "+ File", this::createNewFile);
        sortBtn = UiTheme.compactButton(this, "Sort: Name", this::toggleSort);

        Button[] tools = {upBtn, newDirBtn, newFileBtn, sortBtn};
        for (int i = 0; i < tools.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = UiTheme.dp(this, 6);
            toolbar.addView(tools[i], lp);
        }
        UiTheme.add(this, root, toolbar, 10);

        // Full-height File List
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        fileListContainer = UiTheme.vertical(this);
        scroll.addView(fileListContainer);
        LinearLayout.LayoutParams listLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(scroll, listLp);

        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStorageBadge();
        permissionBanner.setVisibility(Environment.isExternalStorageManager() ? View.GONE : View.VISIBLE);
        renderDirectory();
    }

    private void addQuickChip(LinearLayout parent, String label, File target) {
        Button chip = UiTheme.compactButton(this, label, () -> {
            if (target != null && target.exists()) {
                currentDir = target;
                renderDirectory();
            } else {
                Toast.makeText(this, label + " folder not accessible", Toast.LENGTH_SHORT).show();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.rightMargin = UiTheme.dp(this, 6);
        parent.addView(chip, lp);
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
        File parent = currentDir.getParentFile();
        if (parent != null && parent.canRead()) {
            currentDir = parent;
            renderDirectory();
        } else {
            Toast.makeText(this, "At root directory", Toast.LENGTH_SHORT).show();
        }
    }

    private void toggleSort() {
        sortBySize = !sortBySize;
        sortBtn.setText(sortBySize ? "Sort: Size" : "Sort: Name");
        renderDirectory();
    }

    private void renderDirectory() {
        pathText.setText(currentDir.getAbsolutePath());
        fileListContainer.removeAllViews();

        File[] raw = currentDir.listFiles();
        if (raw == null) {
            LinearLayout card = UiTheme.card(this);
            UiTheme.add(this, card, UiTheme.text(this,
                    "Cannot read this folder. Grant 'All files access' or tap App Files above.",
                    13, UiTheme.AMBER, false), 0);
            UiTheme.add(this, fileListContainer, card, 8);
            return;
        }

        List<File> items = new ArrayList<>();
        for (File f : raw) {
            if (searchQuery.isEmpty() || f.getName().toLowerCase(Locale.US).contains(searchQuery)) {
                items.add(f);
            }
        }

        items.sort((a, b) -> {
            if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
            if (sortBySize && !a.isDirectory() && !b.isDirectory()) {
                return Long.compare(b.length(), a.length());
            }
            return a.getName().compareToIgnoreCase(b.getName());
        });

        if (items.isEmpty()) {
            LinearLayout card = UiTheme.card(this);
            UiTheme.add(this, card, UiTheme.text(this,
                    searchQuery.isEmpty() ? "This folder is empty." : "No files match '" + searchQuery + "'.",
                    13, UiTheme.TEXT_MUTED, false), 0);
            UiTheme.add(this, fileListContainer, card, 8);
            return;
        }

        SimpleDateFormat df = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
        for (File f : items) {
            LinearLayout card = UiTheme.card(this);
            LinearLayout header = UiTheme.horizontal(this);

            String tag = f.isDirectory() ? "DIR" : fileTag(f.getName());
            int tagColor = f.isDirectory() ? UiTheme.ORANGE : UiTheme.TEXT_MUTED;
            TextView badge = UiTheme.badge(this, tag, tagColor);
            header.addView(badge);

            TextView name = UiTheme.text(this, "  " + f.getName(), 14, UiTheme.TEXT_PRIMARY, true);
            LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            header.addView(name, nLp);
            UiTheme.add(this, card, header, 4);

            String meta = (f.isDirectory() ? "Folder" : MobileTools.formatSize(f.length()))
                    + "  ·  " + df.format(new Date(f.lastModified()));
            UiTheme.add(this, card, UiTheme.text(this, meta, 11, UiTheme.TEXT_MUTED, false), 0);

            card.setOnClickListener(v -> {
                if (f.isDirectory()) {
                    currentDir = f;
                    renderDirectory();
                } else {
                    showFileActions(f);
                }
            });
            UiTheme.add(this, fileListContainer, card, 6);
        }
    }

    private String fileTag(String name) {
        String lower = name.toLowerCase(Locale.US);
        if (lower.endsWith(".pdf")) return "PDF";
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
        String[] opts;
        if (isTorrent) {
            opts = new String[]{
                    "Download Content Natively (FS Engine)",
                    "Inspect / Open Torrent (Magnet)",
                    "Compute SHA-256 / MD5",
                    "Rename",
                    "Delete"
            };
        } else if (isMedia) {
            opts = new String[]{
                    "Play in FS Media Player",
                    "Duplicate file here",
                    "Compute SHA-256 / MD5",
                    "Rename",
                    "Delete"
            };
        } else {
            opts = new String[]{
                    "Edit in Text Editor",
                    "Convert text → PDF (save here)",
                    "Duplicate file here",
                    "Compute SHA-256 / MD5",
                    "Rename",
                    "Delete"
            };
        }
        new AlertDialog.Builder(this)
                .setTitle(file.getName())
                .setItems(opts, (d, which) -> {
                    if (isTorrent) {
                        if (which == 0) {
                            Intent dlIntent = new Intent(this, DownloadManagerActivity.class);
                            dlIntent.putExtra(DownloadManagerActivity.EXTRA_TORRENT_URI, Uri.fromFile(file).toString());
                            startActivity(dlIntent);
                        } else if (which == 1) inspectTorrent(file);
                        else if (which == 2) computeHash(file);
                        else if (which == 3) {
                            promptName("Rename file", file.getName(), newName -> {
                                File dest = new File(file.getParentFile(), newName);
                                if (file.renameTo(dest)) renderDirectory();
                                else Toast.makeText(this, "Rename failed", Toast.LENGTH_SHORT).show();
                            });
                        } else if (which == 4) {
                            confirmDeleteFile(file);
                        }
                        return;
                    }
                    if (isMedia) {
                        if (which == 0) {
                            Intent playIntent = new Intent(this, MediaPlayerActivity.class);
                            playIntent.putExtra(MediaPlayerActivity.EXTRA_MEDIA_URI, Uri.fromFile(file).toString());
                            playIntent.putExtra(MediaPlayerActivity.EXTRA_MEDIA_TITLE, file.getName());
                            startActivity(playIntent);
                        } else if (which == 1) {
                            duplicateFile(file);
                        } else if (which == 2) {
                            computeHash(file);
                        } else if (which == 3) {
                            promptName("Rename file", file.getName(), newName -> {
                                File dest = new File(file.getParentFile(), newName);
                                if (file.renameTo(dest)) renderDirectory();
                                else Toast.makeText(this, "Rename failed", Toast.LENGTH_SHORT).show();
                            });
                        } else if (which == 4) {
                            confirmDeleteFile(file);
                        }
                        return;
                    }
                    if (which == 0) {
                        openEditor(file);
                    } else if (which == 1) {
                        convertFileToPdfHere(file);
                    } else if (which == 2) {
                        duplicateFile(file);
                    } else if (which == 3) {
                        computeHash(file);
                    } else if (which == 4) {
                        promptName("Rename file", file.getName(), newName -> {
                            File dest = new File(file.getParentFile(), newName);
                            if (file.renameTo(dest)) renderDirectory();
                            else Toast.makeText(this, "Rename failed", Toast.LENGTH_SHORT).show();
                        });
                    } else if (which == 5) {
                        confirmDeleteFile(file);
                    }
                })
                .show();
    }

    private void confirmDeleteFile(File file) {
        new AlertDialog.Builder(this)
                .setTitle("Delete " + file.getName() + "?")
                .setPositiveButton("Delete", (dd, ww) -> {
                    if (file.delete()) {
                        renderDirectory();
                        Toast.makeText(this, "Deleted", Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(this, "Delete failed", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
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
                    .setPositiveButton("Open in Torrent App", (d, w) -> {
                        if (!TorrentHelper.openMagnetInClient(this, info.magnetUri)) {
                            Toast.makeText(this, "No torrent client app installed. Magnet copied!", Toast.LENGTH_LONG).show();
                            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Magnet", info.magnetUri));
                        }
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
            Toast.makeText(this, "Could not parse .torrent: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void createNewFolder() {
        promptName("New folder name", "", name -> {
            File target = new File(currentDir, name);
            if (target.mkdirs()) renderDirectory();
            else Toast.makeText(this, "Could not create folder", Toast.LENGTH_SHORT).show();
        });
    }

    private void createNewFile() {
        promptName("New text file name", "note.txt", name -> openEditor(new File(currentDir, name)));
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
                        renderDirectory();
                    } catch (Exception e) {
                        Toast.makeText(this, "Save failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                    }
                })
                .setNeutralButton("Export PDF here", (d, w) -> {
                    File pdfOut = new File(currentDir, file.getName() + ".pdf");
                    try {
                        int pages = PdfConverter.textToPdf(this, editor.getText().toString(), Uri.fromFile(pdfOut));
                        Toast.makeText(this, "Saved " + pdfOut.getName() + " (" + pages + "p)", Toast.LENGTH_LONG).show();
                        renderDirectory();
                    } catch (Exception e) {
                        Toast.makeText(this, "PDF failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void convertFileToPdfHere(File file) {
        File pdfOut = new File(currentDir, file.getName() + ".pdf");
        String text = readTextSafe(file);
        try {
            int pages = PdfConverter.textToPdf(this, text, Uri.fromFile(pdfOut));
            Toast.makeText(this, "Created " + pdfOut.getName() + " (" + pages + " page(s))", Toast.LENGTH_LONG).show();
            renderDirectory();
        } catch (Exception e) {
            Toast.makeText(this, "PDF failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void duplicateFile(File src) {
        File dest = new File(currentDir, "copy_" + src.getName());
        try (FileInputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dest)) {
            byte[] buf = new byte[16384];
            int r;
            while ((r = in.read(buf)) != -1) {
                out.write(buf, 0, r);
            }
            renderDirectory();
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
}
