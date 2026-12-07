package com.codelinecore.forgesentinel;

import android.app.Activity;
import android.content.Intent;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Lock screen overlay activity shown when a protected app is launched.
 * Supports PIN unlock, BiometricPrompt, optional Fake-Crash decoy screen,
 * and Intruder Watch logging after 3 failed PIN attempts.
 */
public class AppLockPromptActivity extends Activity {

    static final String EXTRA_TARGET_PKG = "target_pkg";
    static final String EXTRA_TARGET_LABEL = "target_label";

    private String targetPkg = "";
    private String targetLabel = "Protected App";
    private int failedAttempts = 0;

    private LinearLayout decoyBox;
    private LinearLayout unlockBox;
    private EditText pinInput;
    private TextView statusText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(UiTheme.BG);
        getWindow().setNavigationBarColor(UiTheme.BG);

        targetPkg = getIntent().getStringExtra(EXTRA_TARGET_PKG);
        if (targetPkg == null) targetPkg = "";
        String lbl = getIntent().getStringExtra(EXTRA_TARGET_LABEL);
        if (lbl != null && !lbl.isEmpty()) targetLabel = lbl;

        buildUi();
        if (!AppLockConfig.isFakeCrashEnabled(this) && AppLockConfig.isBiometricEnabled(this)) {
            promptBiometric();
        }
    }

    private void buildUi() {
        LinearLayout root = UiTheme.vertical(this);
        root.setBackgroundColor(UiTheme.BG);
        root.setGravity(Gravity.CENTER);
        int pad = UiTheme.dp(this, 24);
        root.setPadding(pad, pad, pad, pad);

        // Decoy Fake-Crash Card (long-press Close App to reveal real PIN screen)
        decoyBox = UiTheme.card(this);
        UiTheme.add(this, decoyBox, UiTheme.text(this, targetLabel + " keeps stopping", 17, UiTheme.TEXT_PRIMARY, true), 8);
        UiTheme.add(this, decoyBox, UiTheme.text(this,
                "The application encountered an unexpected error and needs to close.",
                13, UiTheme.TEXT_MUTED, false), 14);
        Button decoyCloseBtn = UiTheme.secondaryButton(this, "Close app", this::goHome);
        decoyCloseBtn.setOnLongClickListener(v -> {
            decoyBox.setVisibility(View.GONE);
            unlockBox.setVisibility(View.VISIBLE);
            if (AppLockConfig.isBiometricEnabled(this)) promptBiometric();
            return true;
        });
        UiTheme.add(this, decoyBox, decoyCloseBtn, 0);
        UiTheme.add(this, root, decoyBox, 0);

        // Real Unlock Card
        unlockBox = UiTheme.card(this);
        unlockBox.setGravity(Gravity.CENTER_HORIZONTAL);

        LinearLayout hdr = UiTheme.horizontal(this);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.addView(UiTheme.brandIcon(this, 30));
        hdr.addView(UiTheme.text(this, " FS APP LOCKER", 16, UiTheme.ORANGE, true));
        UiTheme.add(this, unlockBox, hdr, 10);

        UiTheme.add(this, unlockBox, UiTheme.text(this, "Locked: " + targetLabel, 15, UiTheme.TEXT_PRIMARY, true), 4);
        statusText = UiTheme.text(this, "Enter your PIN or use Biometrics to continue", 12, UiTheme.TEXT_MUTED, false);
        UiTheme.add(this, unlockBox, statusText, 12);

        pinInput = new EditText(this);
        pinInput.setHint("Enter PIN");
        pinInput.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        pinInput.setTextColor(UiTheme.TEXT_PRIMARY);
        pinInput.setHintTextColor(UiTheme.TEXT_MUTED);
        pinInput.setGravity(Gravity.CENTER);
        pinInput.setTextSize(18);
        pinInput.setPadding(UiTheme.dp(this, 14), UiTheme.dp(this, 10), UiTheme.dp(this, 14), UiTheme.dp(this, 10));
        pinInput.setBackground(UiTheme.outlinedRounded(UiTheme.CARD_ALT, UiTheme.BORDER, 10, this));
        UiTheme.add(this, unlockBox, pinInput, 10);

        UiTheme.add(this, unlockBox, UiTheme.primaryButton(this, "Unlock App", this::checkPin), 8);
        if (AppLockConfig.isBiometricEnabled(this)) {
            UiTheme.add(this, unlockBox, UiTheme.secondaryButton(this, "Use Biometrics", this::promptBiometric), 8);
        }
        UiTheme.add(this, unlockBox, UiTheme.compactButton(this, "Exit to Home", this::goHome), 0);

        UiTheme.add(this, root, unlockBox, 0);

        boolean fake = AppLockConfig.isFakeCrashEnabled(this);
        decoyBox.setVisibility(fake ? View.VISIBLE : View.GONE);
        unlockBox.setVisibility(fake ? View.GONE : View.VISIBLE);

        setContentView(root);
    }

    private void checkPin() {
        String pin = pinInput.getText().toString().trim();
        if (AppLockConfig.verifyPin(this, pin)) {
            unlockAndFinish();
        } else {
            failedAttempts++;
            pinInput.setText("");
            statusText.setText("Incorrect PIN (attempt " + failedAttempts + ")");
            statusText.setTextColor(UiTheme.RED);
            if (failedAttempts >= 3 && AppLockConfig.isIntruderWatchEnabled(this)) {
                Toast.makeText(this, "Intruder alert logged for " + targetLabel, Toast.LENGTH_SHORT).show();
                try {
                    Intent cap = new Intent(this, IntruderCaptureService.class);
                    cap.putExtra(IntruderCaptureService.EXTRA_ATTEMPTS, failedAttempts);
                    startForegroundService(cap);
                } catch (Throwable ignored) {}
            }
        }
    }

    private void promptBiometric() {
        try {
            BiometricManager bm = getSystemService(BiometricManager.class);
            if (bm == null || bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK
                    | BiometricManager.Authenticators.DEVICE_CREDENTIAL) != BiometricManager.BIOMETRIC_SUCCESS) {
                return;
            }
            BiometricPrompt prompt = new BiometricPrompt.Builder(this)
                    .setTitle("FS App Locker")
                    .setSubtitle("Unlock " + targetLabel)
                    .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK
                            | BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                    .build();
            prompt.authenticate(new CancellationSignal(), getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
                @Override
                public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                    runOnUiThread(() -> unlockAndFinish());
                }
            });
        } catch (Throwable ignored) {
        }
    }

    private void unlockAndFinish() {
        AppLockConfig.markUnlocked(this, targetPkg);
        finish();
    }

    private void goHome() {
        Intent home = new Intent(Intent.ACTION_MAIN);
        home.addCategory(Intent.CATEGORY_HOME);
        home.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(home);
        finish();
    }

    @Override
    public void onBackPressed() {
        goHome();
    }
}
