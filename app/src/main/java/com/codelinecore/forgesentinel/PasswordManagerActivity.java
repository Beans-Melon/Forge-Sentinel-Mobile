package com.codelinecore.forgesentinel;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.Environment;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * FS Password Manager Pro (UltraPass-inspired):
 * - AES-256-GCM encrypted local vault with PBKDF2-HMAC-SHA256 master password
 * - Built-in 6-digit RFC-6238 TOTP 2FA authenticator
 * - Configurable Password & Passphrase Generator with live strength meter
 * - Vault Security Audit (weak, reused, old >180d passwords)
 * - Encrypted .fsvault backup export & import + FS Browser quick-launch
 */
public class PasswordManagerActivity extends Activity {

    private char[] masterPassword;
    private final List<PasswordVault.Entry> entries = new ArrayList<>();
    private String activeFilter = "All";
    private String searchQuery = "";

    private LinearLayout lockGate;
    private LinearLayout vaultPane;
    private LinearLayout entriesContainer;
    private TextView vaultBadge;
    private EditText masterInput;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(UiTheme.BG);
        getWindow().setNavigationBarColor(UiTheme.BG);
        buildUi();
        renderLockState();
    }

    private void buildUi() {
        LinearLayout root = UiTheme.vertical(this);
        root.setBackgroundColor(UiTheme.BG);
        UiTheme.insetRoot(root, 14, 10, 14);

        // Top Bar
        LinearLayout topBar = UiTheme.horizontal(this);
        topBar.addView(UiTheme.compactButton(this, "← Back", this::finish));
        topBar.addView(UiTheme.brandIcon(this, 24));
        TextView title = UiTheme.text(this, " FS Vault", 17, UiTheme.TEXT_PRIMARY, true);
        topBar.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        vaultBadge = UiTheme.badge(this, "LOCKED", UiTheme.AMBER);
        topBar.addView(vaultBadge);
        UiTheme.add(this, root, topBar, 2);
        root.addView(UiTheme.divider(this));

        // Lock Gate
        lockGate = UiTheme.card(this);
        boolean exists = PasswordVault.vaultFile(this).exists();
        UiTheme.add(this, lockGate, UiTheme.text(this,
                exists ? "UNLOCK PASSWORD VAULT" : "CREATE MASTER PASSWORD",
                12, UiTheme.ORANGE, true), 6);
        UiTheme.add(this, lockGate, UiTheme.text(this,
                exists
                        ? "Enter your master password to decrypt your AES-256-GCM vault."
                        : "Set a strong master password. Everything is encrypted locally with AES-256-GCM.",
                12, UiTheme.TEXT_MUTED, false), 10);

        masterInput = new EditText(this);
        masterInput.setHint("Master password");
        masterInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        masterInput.setTextColor(UiTheme.TEXT_PRIMARY);
        masterInput.setHintTextColor(UiTheme.TEXT_MUTED);
        masterInput.setPadding(UiTheme.dp(this, 12), UiTheme.dp(this, 10), UiTheme.dp(this, 12), UiTheme.dp(this, 10));
        masterInput.setBackground(UiTheme.outlinedRounded(UiTheme.CARD_ALT, UiTheme.BORDER, 10, this));
        UiTheme.add(this, lockGate, masterInput, 10);

        UiTheme.add(this, lockGate, UiTheme.primaryButton(this,
                exists ? "Unlock Vault" : "Create Encrypted Vault", this::onUnlockOrCreate), 8);
        UiTheme.add(this, lockGate, UiTheme.secondaryButton(this, "Password Generator", this::openGeneratorDialog), 0);
        UiTheme.add(this, root, lockGate, 10);

        // Unlocked Vault Pane
        vaultPane = UiTheme.vertical(this);

        // Action Bar
        LinearLayout actions1 = UiTheme.horizontal(this);
        addWeighted(actions1, UiTheme.primaryButton(this, "+ Add", () -> openEntryEditor(null)), 4);
        addWeighted(actions1, UiTheme.secondaryButton(this, "Generator", this::openGeneratorDialog), 4);
        addWeighted(actions1, UiTheme.secondaryButton(this, "Audit", this::openAuditDialog), 4);
        addWeighted(actions1, UiTheme.compactButton(this, "Lock", this::lockVault), 0);
        UiTheme.add(this, vaultPane, actions1, 6);

        // Backup & Search Row
        LinearLayout actions2 = UiTheme.horizontal(this);
        EditText searchInput = new EditText(this);
        searchInput.setHint("Search vault…");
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
                renderEntries();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        sLp.rightMargin = UiTheme.dp(this, 6);
        actions2.addView(searchInput, sLp);
        actions2.addView(UiTheme.compactButton(this, "Backup", this::openBackupDialog));
        UiTheme.add(this, vaultPane, actions2, 6);

        // Category Chips
        HorizontalScrollView catScroll = new HorizontalScrollView(this);
        catScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout catRow = UiTheme.horizontal(this);
        List<String> filters = new ArrayList<>();
        filters.add("All");
        filters.add("★ Fav");
        filters.addAll(Arrays.asList(PasswordVault.CATEGORIES));
        for (String cat : filters) {
            Button b = UiTheme.compactButton(this, cat, () -> {
                activeFilter = cat;
                renderEntries();
            });
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cLp.rightMargin = UiTheme.dp(this, 6);
            catRow.addView(b, cLp);
        }
        catScroll.addView(catRow);
        UiTheme.add(this, vaultPane, catScroll, 8);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        entriesContainer = UiTheme.vertical(this);
        scroll.addView(entriesContainer);
        vaultPane.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(vaultPane, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
    }

    private void addWeighted(LinearLayout row, View v, int rightMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        if (rightMarginDp > 0) lp.rightMargin = UiTheme.dp(this, rightMarginDp);
        row.addView(v, lp);
    }

    private void renderLockState() {
        boolean unlocked = masterPassword != null;
        lockGate.setVisibility(unlocked ? View.GONE : View.VISIBLE);
        vaultPane.setVisibility(unlocked ? View.VISIBLE : View.GONE);
        UiTheme.updateBadge(this, vaultBadge, unlocked ? "UNLOCKED" : "LOCKED", unlocked ? UiTheme.GREEN : UiTheme.AMBER);
        if (unlocked) renderEntries();
    }

    private void onUnlockOrCreate() {
        String pw = masterInput.getText().toString();
        if (pw.length() < 4) {
            Toast.makeText(this, "Master password must be at least 4 characters", Toast.LENGTH_SHORT).show();
            return;
        }
        char[] chars = pw.toCharArray();
        try {
            if (PasswordVault.exists(this)) {
                List<PasswordVault.Entry> loaded = PasswordVault.unlock(this, chars);
                entries.clear();
                entries.addAll(loaded);
            } else {
                entries.clear();
                PasswordVault.save(this, chars, entries);
                Toast.makeText(this, "Created encrypted vault", Toast.LENGTH_SHORT).show();
            }
            masterPassword = chars;
            masterInput.setText("");
            renderLockState();
        } catch (Exception e) {
            Arrays.fill(chars, '\0');
            Toast.makeText(this, "Wrong master password or corrupt vault", Toast.LENGTH_LONG).show();
        }
    }

    private void lockVault() {
        if (masterPassword != null) {
            Arrays.fill(masterPassword, '\0');
            masterPassword = null;
        }
        entries.clear();
        renderLockState();
    }

    private void saveVaultQuiet() {
        if (masterPassword == null) return;
        try {
            PasswordVault.save(this, masterPassword, entries);
        } catch (Exception e) {
            Toast.makeText(this, "Vault save failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void renderEntries() {
        entriesContainer.removeAllViews();
        int shown = 0;
        for (PasswordVault.Entry e : entries) {
            if ("★ Fav".equals(activeFilter) && !e.favorite) continue;
            if (!"All".equals(activeFilter) && !"★ Fav".equals(activeFilter)
                    && !activeFilter.equals(e.category)) continue;
            if (!searchQuery.isEmpty()) {
                String hay = (e.title + " " + e.username + " " + e.url).toLowerCase(Locale.US);
                if (!hay.contains(searchQuery)) continue;
            }
            shown++;

            LinearLayout card = UiTheme.card(this);
            LinearLayout hdr = UiTheme.horizontal(this);
            hdr.addView(UiTheme.badge(this, e.category.toUpperCase(Locale.US), UiTheme.ORANGE));
            String titleStr = (e.favorite ? "★ " : "") + e.title;
            hdr.addView(UiTheme.text(this, "  " + titleStr, 14, UiTheme.TEXT_PRIMARY, true),
                    new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            if (e.totpSecret != null && !e.totpSecret.trim().isEmpty()) {
                String code = PasswordVault.computeTotp(e.totpSecret);
                if (code != null) {
                    hdr.addView(UiTheme.badge(this, code + " (" + PasswordVault.totpSecondsRemaining() + "s)", UiTheme.GREEN));
                }
            }
            UiTheme.add(this, card, hdr, 3);
            if (!e.username.isEmpty()) {
                UiTheme.add(this, card, UiTheme.text(this, e.username, 12, UiTheme.TEXT_MUTED, false), 0);
            }

            card.setOnClickListener(v -> showEntryDetails(e));
            UiTheme.add(this, entriesContainer, card, 6);
        }

        if (shown == 0) {
            LinearLayout empty = UiTheme.card(this);
            UiTheme.add(this, empty, UiTheme.text(this,
                    "No entries found. Tap + Add to store a login, card, Wi-Fi key, or 2FA secret.",
                    12, UiTheme.TEXT_MUTED, false), 0);
            UiTheme.add(this, entriesContainer, empty, 6);
        }
    }

    private void showEntryDetails(PasswordVault.Entry e) {
        LinearLayout box = UiTheme.vertical(this);
        int p = UiTheme.dp(this, 14);
        box.setPadding(p, p, p, p);

        UiTheme.add(this, box, UiTheme.text(this, "Category: " + e.category, 12, UiTheme.TEXT_MUTED, false), 4);
        if (!e.username.isEmpty()) UiTheme.add(this, box, UiTheme.text(this, "User: " + e.username, 13, UiTheme.TEXT_PRIMARY, false), 4);
        TextView pwView = UiTheme.text(this, "Password: ••••••••", 13, UiTheme.ORANGE, true);
        UiTheme.add(this, box, pwView, 6);

        if (e.totpSecret != null && !e.totpSecret.trim().isEmpty()) {
            String code = PasswordVault.computeTotp(e.totpSecret);
            if (code != null) {
                UiTheme.add(this, box, UiTheme.text(this,
                        "2FA TOTP: " + code + "  (" + PasswordVault.totpSecondsRemaining() + "s left)",
                        14, UiTheme.GREEN, true), 6);
            }
        }
        if (!e.url.isEmpty()) UiTheme.add(this, box, UiTheme.text(this, "URL: " + e.url, 12, UiTheme.TEXT_MUTED, false), 4);
        if (!e.notes.isEmpty()) UiTheme.add(this, box, UiTheme.text(this, "Notes: " + e.notes, 12, UiTheme.TEXT_MUTED, false), 8);

        final boolean[] revealed = {false};
        UiTheme.add(this, box, UiTheme.row2(this,
                UiTheme.compactButton(this, "Show / Hide", () -> {
                    revealed[0] = !revealed[0];
                    pwView.setText("Password: " + (revealed[0] ? e.password : "••••••••"));
                }),
                UiTheme.compactButton(this, e.favorite ? "Unfavorite" : "★ Favorite", () -> {
                    e.favorite = !e.favorite;
                    saveVaultQuiet();
                    renderEntries();
                })), 6);

        UiTheme.add(this, box, UiTheme.row2(this,
                UiTheme.primaryButton(this, "Copy Password", () -> copyClip("Password", e.password)),
                UiTheme.secondaryButton(this, "Copy User", () -> copyClip("Username", e.username))), 6);

        if (!e.url.isEmpty()) {
            UiTheme.add(this, box, UiTheme.compactButton(this, "Open in FS Browser", () -> {
                Intent b = new Intent(this, BrowserActivity.class);
                b.putExtra(BrowserActivity.EXTRA_OPEN_URL, e.url);
                startActivity(b);
            }), 0);
        }

        new AlertDialog.Builder(this)
                .setTitle(e.title)
                .setView(box)
                .setPositiveButton("Edit", (d, w) -> openEntryEditor(e))
                .setNeutralButton("Delete", (d, w) -> {
                    entries.remove(e);
                    saveVaultQuiet();
                    renderEntries();
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void openEntryEditor(PasswordVault.Entry existing) {
        boolean isNew = existing == null;
        PasswordVault.Entry e = isNew ? new PasswordVault.Entry() : existing;

        ScrollView sv = new ScrollView(this);
        LinearLayout box = UiTheme.vertical(this);
        int p = UiTheme.dp(this, 14);
        box.setPadding(p, p, p, p);

        EditText titleIn = field(box, "Title (e.g. GitHub, Bank)", e.title);
        EditText catIn = field(box, "Category (Logins, Cards, Wi-Fi, Notes, Keys)", e.category);
        EditText userIn = field(box, "Username / Email", e.username);
        EditText passIn = field(box, "Password / Secret", e.password);
        UiTheme.add(this, box, UiTheme.compactButton(this, "Generate Strong Password",
                () -> passIn.setText(PasswordVault.generatePassword(20, true, true, true, true))), 8);
        EditText urlIn = field(box, "Website URL (optional)", e.url);
        EditText totpIn = field(box, "2FA TOTP Base32 Secret (optional)", e.totpSecret);
        EditText notesIn = field(box, "Notes (optional)", e.notes);
        sv.addView(box);

        new AlertDialog.Builder(this)
                .setTitle(isNew ? "New Vault Entry" : "Edit Entry")
                .setView(sv)
                .setPositiveButton("Save", (d, w) -> {
                    e.title = titleIn.getText().toString().trim();
                    if (e.title.isEmpty()) e.title = "Untitled";
                    String cat = catIn.getText().toString().trim();
                    e.category = cat.isEmpty() ? "Logins" : cat;
                    e.username = userIn.getText().toString().trim();
                    e.password = passIn.getText().toString();
                    e.url = urlIn.getText().toString().trim();
                    e.totpSecret = totpIn.getText().toString().trim();
                    e.notes = notesIn.getText().toString().trim();
                    e.updatedMs = System.currentTimeMillis();
                    if (isNew) entries.add(0, e);
                    saveVaultQuiet();
                    renderEntries();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private EditText field(LinearLayout parent, String hint, String val) {
        EditText et = new EditText(this);
        et.setHint(hint);
        if (val != null) et.setText(val);
        et.setSingleLine(true);
        UiTheme.add(this, parent, et, 6);
        return et;
    }

    private void openGeneratorDialog() {
        LinearLayout box = UiTheme.vertical(this);
        int p = UiTheme.dp(this, 14);
        box.setPadding(p, p, p, p);

        TextView outTv = UiTheme.text(this, "", 16, UiTheme.ORANGE, true);
        ProgressBar strengthBar = UiTheme.meter(this);
        TextView strengthLbl = UiTheme.text(this, "", 11, UiTheme.GREEN, true);
        UiTheme.add(this, box, outTv, 6);
        UiTheme.add(this, box, strengthBar, 4);
        UiTheme.add(this, box, strengthLbl, 8);

        TextView lenLbl = UiTheme.text(this, "Length: 20", 12, UiTheme.TEXT_PRIMARY, false);
        SeekBar lenBar = new SeekBar(this);
        lenBar.setMax(56);
        lenBar.setProgress(12); // 8 + 12 = 20
        UiTheme.add(this, box, lenLbl, 2);
        UiTheme.add(this, box, lenBar, 6);

        CheckBox upCb = makeCheck("Uppercase (A-Z)", true);
        CheckBox lowCb = makeCheck("Lowercase (a-z)", true);
        CheckBox numCb = makeCheck("Numbers (0-9)", true);
        CheckBox symCb = makeCheck("Symbols (!@#...)", true);
        UiTheme.add(this, box, upCb, 2);
        UiTheme.add(this, box, lowCb, 2);
        UiTheme.add(this, box, numCb, 2);
        UiTheme.add(this, box, symCb, 8);

        Runnable regen = () -> {
            int len = 8 + lenBar.getProgress();
            lenLbl.setText("Length: " + len);
            String pw = PasswordVault.generatePassword(len, upCb.isChecked(), lowCb.isChecked(), numCb.isChecked(), symCb.isChecked());
            outTv.setText(pw);
            int sc = PasswordVault.scorePassword(pw);
            strengthBar.setProgress(sc);
            strengthLbl.setText("Strength: " + sc + "/100 (" + (sc >= 80 ? "ULTRA" : sc >= 60 ? "STRONG" : "FAIR") + ")");
        };
        regen.run();

        lenBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int pr, boolean fromUser) { regen.run(); }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });

        UiTheme.add(this, box, UiTheme.row2(this,
                UiTheme.compactButton(this, "Regenerate", regen),
                UiTheme.compactButton(this, "Passphrase", () -> {
                    String phrase = PasswordVault.generatePassphrase(4);
                    outTv.setText(phrase);
                    int sc = PasswordVault.scorePassword(phrase);
                    strengthBar.setProgress(sc);
                    strengthLbl.setText("Strength: " + sc + "/100 (PASSPHRASE)");
                })), 0);

        new AlertDialog.Builder(this)
                .setTitle("Pro Password Generator")
                .setView(box)
                .setPositiveButton("Copy", (d, w) -> copyClip("Generated Password", outTv.getText().toString()))
                .setNegativeButton("Close", null)
                .show();
    }

    private CheckBox makeCheck(String label, boolean checked) {
        CheckBox cb = new CheckBox(this);
        cb.setText(label);
        cb.setChecked(checked);
        cb.setTextSize(12);
        cb.setButtonTintList(ColorStateList.valueOf(UiTheme.ORANGE));
        return cb;
    }

    private void openAuditDialog() {
        PasswordVault.AuditReport r = PasswordVault.auditVault(entries);
        String msg = "Total entries: " + r.total
                + "\nWeak passwords (<60): " + r.weakCount
                + "\nReused passwords: " + r.reusedCount
                + "\nOld (>180 days): " + r.oldCount
                + (r.findings.isEmpty() ? "\n\nAll vault passwords look healthy!" : "\n\nFindings:\n• " + String.join("\n• ", r.findings));
        new AlertDialog.Builder(this)
                .setTitle("Vault Security Audit")
                .setMessage(msg)
                .setPositiveButton("Close", null)
                .show();
    }

    private void openBackupDialog() {
        File dir = Environment.isExternalStorageManager()
                ? new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "ForgeSentinel/Vault")
                : new File(getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "Vault");
        File backupFile = new File(dir, "FS_Vault_Backup.fsvault");

        new AlertDialog.Builder(this)
                .setTitle("Encrypted Vault Backup")
                .setMessage("Backup path:\n" + backupFile.getAbsolutePath())
                .setPositiveButton("Export Encrypted", (d, w) -> {
                    try {
                        PasswordVault.saveToFile(backupFile, masterPassword, entries);
                        Toast.makeText(this, "Exported encrypted backup!", Toast.LENGTH_LONG).show();
                    } catch (Exception e) {
                        Toast.makeText(this, "Export failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                })
                .setNeutralButton("Import & Merge", (d, w) -> {
                    if (!backupFile.exists()) {
                        Toast.makeText(this, "No backup found at " + backupFile.getName(), Toast.LENGTH_SHORT).show();
                        return;
                    }
                    try {
                        List<PasswordVault.Entry> imported = PasswordVault.importFromFile(backupFile, masterPassword);
                        entries.addAll(imported);
                        saveVaultQuiet();
                        renderEntries();
                        Toast.makeText(this, "Imported " + imported.size() + " entry(s)", Toast.LENGTH_SHORT).show();
                    } catch (Exception e) {
                        Toast.makeText(this, "Import failed: wrong master password or invalid file", Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void copyClip(String label, String val) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText(label, val));
            Toast.makeText(this, label + " copied", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onDestroy() {
        lockVault();
        super.onDestroy();
    }
}
