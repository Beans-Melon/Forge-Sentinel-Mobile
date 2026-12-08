package com.codelinecore.forgesentinel;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.codelinecore.forgesentinel.budget.BudgetingActivity;
import com.codelinecore.forgesentinel.budget.InstallmentBudgetBridge;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Separate Installment Plan Calculator Window.
 * Supports real-time sync with MetalsValuationActivity or standalone manual pricing,
 * Flat vs. Reducing Balance interest, processing fees, multi-currency EMI equivalents,
 * and a full month-by-month amortization schedule.
 */
public class InstallmentCalculatorActivity extends Activity
        implements SharedPreferences.OnSharedPreferenceChangeListener {

    public static final String EXTRA_PRICE = "extra_price";
    public static final String EXTRA_CURRENCY = "extra_currency";
    public static final String EXTRA_LABEL = "extra_label";

    private MarketDataService market;
    private SharedPreferences marketPrefs;

    private boolean syncedToValuation = true;
    private double itemPrice = 5000.0;
    private String primaryCurrency = "QAR";
    private String itemLabel = "Standalone Calculation";

    private boolean downPaymentIsPercent = true;
    private double downPaymentInput = 20.0;
    private int termMonths = 12;

    private boolean rateIsMonthly = true;
    private double rateInput = 1.0; // %
    private boolean flatRateMethod = true; // true = Flat Rate, false = Reducing Balance

    private boolean feeIsPercent = false;
    private double feeInput = 0.0;

    private double lastComputedEmi = 0.0;
    private double lastComputedDownAmt = 0.0;
    private double lastComputedAdminFee = 0.0;

    private TextView syncBadgeTv;
    private TextView syncLabelTv;
    private Button syncToggleBtn;
    private EditText priceEt;
    private EditText downEt;
    private EditText termEt;
    private EditText rateEt;
    private EditText feeEt;

    private Button downModeBtn;
    private Button rateUnitBtn;
    private Button feeModeBtn;
    private LinearLayout methodRow;

    private TextView emiHeroTv;
    private TextView emiSubTv;
    private TextView cashCompareTv;
    private LinearLayout multiCurrEmiRow;
    private LinearLayout scheduleBody;

    private boolean suppressWatcher = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);

        market = new MarketDataService(this);
        marketPrefs = getApplicationContext().getSharedPreferences("fs_metals_market", Context.MODE_PRIVATE);
        marketPrefs.registerOnSharedPreferenceChangeListener(this);

        if (getIntent() != null && getIntent().hasExtra(EXTRA_PRICE)) {
            itemPrice = Math.max(0.0, getIntent().getDoubleExtra(EXTRA_PRICE, 0.0));
            String c = getIntent().getStringExtra(EXTRA_CURRENCY);
            if (c != null && !c.isEmpty()) primaryCurrency = c;
            String lbl = getIntent().getStringExtra(EXTRA_LABEL);
            if (lbl != null && !lbl.isEmpty()) itemLabel = lbl;
            syncedToValuation = true;
        } else {
            double synced = MarketDataService.getSyncedTotal(this);
            if (synced > 0) {
                itemPrice = synced;
                primaryCurrency = MarketDataService.getSyncedCurrency(this);
                itemLabel = MarketDataService.getSyncedLabel(this);
                syncedToValuation = true;
            } else {
                syncedToValuation = false;
            }
        }

        buildUi();
        recomputeAndRender();
    }

    @Override
    protected void onDestroy() {
        if (marketPrefs != null) {
            marketPrefs.unregisterOnSharedPreferenceChangeListener(this);
        }
        super.onDestroy();
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
        if (!syncedToValuation) return;
        if ("sync_total".equals(key) || "sync_currency".equals(key) || "sync_label".equals(key)) {
            runOnUiThread(() -> {
                itemPrice = MarketDataService.getSyncedTotal(this);
                primaryCurrency = MarketDataService.getSyncedCurrency(this);
                itemLabel = MarketDataService.getSyncedLabel(this);
                suppressWatcher = true;
                priceEt.setText(String.format(Locale.US, "%.2f", itemPrice));
                suppressWatcher = false;
                recomputeAndRender();
            });
        }
    }

    private void buildUi() {
        LinearLayout root = UiTheme.vertical(this);
        root.setBackgroundColor(UiTheme.BG);
        UiTheme.insetRoot(root, 12, 10, 12);

        // Top Bar
        LinearLayout hdr = UiTheme.horizontal(this);
        hdr.addView(UiTheme.compactButton(this, "←", this::finish));

        LinearLayout titleCol = UiTheme.vertical(this);
        titleCol.setPadding(UiTheme.dp(this, 10), 0, UiTheme.dp(this, 6), 0);
        titleCol.addView(UiTheme.text(this, "INSTALLMENT PLANNER", 14, UiTheme.TEXT_PRIMARY, true));
        syncLabelTv = UiTheme.text(this, itemLabel, 10, UiTheme.TEXT_MUTED, true);
        titleCol.addView(syncLabelTv);
        hdr.addView(titleCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        syncBadgeTv = UiTheme.badge(this, syncedToValuation ? "SYNCED" : "MANUAL",
                syncedToValuation ? UiTheme.GREEN : UiTheme.AMBER);
        hdr.addView(syncBadgeTv);
        UiTheme.add(this, root, hdr, 8);

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = UiTheme.vertical(this);
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 1. Hero Summary Card
        LinearLayout heroCard = UiTheme.card(this);
        UiTheme.add(this, heroCard, UiTheme.text(this, "MONTHLY PAYMENT (EMI)", 11, UiTheme.TEXT_MUTED, true), 2);
        emiHeroTv = UiTheme.text(this, "—", 24, UiTheme.ORANGE, true);
        UiTheme.add(this, heroCard, emiHeroTv, 4);
        emiSubTv = UiTheme.text(this, "", 11, UiTheme.TEXT_PRIMARY, false);
        UiTheme.add(this, heroCard, emiSubTv, 4);
        cashCompareTv = UiTheme.text(this, "", 11, UiTheme.TEXT_MUTED, false);
        UiTheme.add(this, heroCard, cashCompareTv, 8);

        UiTheme.add(this, heroCard, UiTheme.text(this, "MONTHLY EQUIVALENTS", 10, UiTheme.TEXT_MUTED, true), 4);
        multiCurrEmiRow = UiTheme.vertical(this);
        UiTheme.add(this, heroCard, multiCurrEmiRow, 10);
        UiTheme.add(this, heroCard,
                UiTheme.primaryButton(this, "Register Plan in FS Budgeting →", this::openSendToBudgetDialog), 0);
        UiTheme.add(this, body, heroCard, 8);

        // 2. Price & Sync Card
        LinearLayout priceCard = UiTheme.card(this);
        LinearLayout pHdr = UiTheme.horizontal(this);
        pHdr.addView(UiTheme.text(this, "ITEM TOTAL PRICE (" + primaryCurrency + ")", 11, UiTheme.TEXT_MUTED, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        syncToggleBtn = UiTheme.miniPill(this, syncedToValuation ? "Unlock Manual" : "Sync Valuation", () -> {
            syncedToValuation = !syncedToValuation;
            if (syncedToValuation) {
                itemPrice = MarketDataService.getSyncedTotal(this);
                primaryCurrency = MarketDataService.getSyncedCurrency(this);
                itemLabel = MarketDataService.getSyncedLabel(this);
                suppressWatcher = true;
                priceEt.setText(String.format(Locale.US, "%.2f", itemPrice));
                suppressWatcher = false;
            }
            priceEt.setEnabled(!syncedToValuation);
            recomputeAndRender();
        });
        pHdr.addView(syncToggleBtn);
        UiTheme.add(this, priceCard, pHdr, 6);

        priceEt = styledInput("Item Price", String.format(Locale.US, "%.2f", itemPrice));
        priceEt.setEnabled(!syncedToValuation);
        priceEt.addTextChangedListener(simpleWatcher(s -> {
            if (suppressWatcher) return;
            itemPrice = parseDoubleSafe(s, 0.0);
            recomputeAndRender();
        }));
        UiTheme.add(this, priceCard, priceEt, 0);
        UiTheme.add(this, body, priceCard, 8);

        // 3. Plan Configuration Card
        LinearLayout cfgCard = UiTheme.card(this);
        UiTheme.add(this, cfgCard, UiTheme.text(this, "DOWN PAYMENT & TERM", 11, UiTheme.TEXT_MUTED, true), 6);

        downEt = styledInput("Down Payment", "20");
        downEt.addTextChangedListener(simpleWatcher(s -> {
            downPaymentInput = parseDoubleSafe(s, 0.0);
            recomputeAndRender();
        }));
        downModeBtn = UiTheme.compactButton(this, "%", () -> {
            downPaymentIsPercent = !downPaymentIsPercent;
            downModeBtn.setText(downPaymentIsPercent ? "%" : primaryCurrency);
            recomputeAndRender();
        });
        LinearLayout downRow = UiTheme.horizontal(this);
        downRow.addView(downEt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams dmLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dmLp.leftMargin = UiTheme.dp(this, 6);
        downRow.addView(downModeBtn, dmLp);
        UiTheme.add(this, cfgCard, downRow, 6);

        UiTheme.add(this, cfgCard, UiTheme.horizontalRail(this,
                UiTheme.miniPill(this, "0%", () -> setDownPercent(0)),
                UiTheme.miniPill(this, "10%", () -> setDownPercent(10)),
                UiTheme.miniPill(this, "20%", () -> setDownPercent(20)),
                UiTheme.miniPill(this, "30%", () -> setDownPercent(30))), 8);

        termEt = styledInput("Term (Months)", "12");
        termEt.setInputType(InputType.TYPE_CLASS_NUMBER);
        termEt.addTextChangedListener(simpleWatcher(s -> {
            termMonths = Math.max(1, Math.min(360, (int) parseDoubleSafe(s, 12)));
            recomputeAndRender();
        }));
        UiTheme.add(this, cfgCard, termEt, 6);

        List<View> termPills = new ArrayList<>();
        for (int m : new int[]{3, 6, 9, 12, 18, 24, 36}) {
            termPills.add(UiTheme.miniPill(this, m + "m", () -> {
                termMonths = m;
                termEt.setText(String.valueOf(m));
                recomputeAndRender();
            }));
        }
        UiTheme.add(this, cfgCard, UiTheme.horizontalRail(this, termPills.toArray(new View[0])), 8);

        UiTheme.add(this, cfgCard, UiTheme.text(this, "INTEREST RATE & METHOD", 11, UiTheme.TEXT_MUTED, true), 6);
        methodRow = UiTheme.vertical(this);
        UiTheme.add(this, cfgCard, methodRow, 6);

        rateEt = styledInput("Interest Rate %", "1.0");
        rateEt.addTextChangedListener(simpleWatcher(s -> {
            rateInput = parseDoubleSafe(s, 0.0);
            recomputeAndRender();
        }));
        rateUnitBtn = UiTheme.compactButton(this, "% / mo", () -> {
            rateIsMonthly = !rateIsMonthly;
            rateUnitBtn.setText(rateIsMonthly ? "% / mo" : "% / yr");
            recomputeAndRender();
        });
        LinearLayout rateRow = UiTheme.horizontal(this);
        rateRow.addView(rateEt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams rmLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rmLp.leftMargin = UiTheme.dp(this, 6);
        rateRow.addView(rateUnitBtn, rmLp);
        UiTheme.add(this, cfgCard, rateRow, 6);

        feeEt = styledInput("Processing / Admin Fee (optional)", "0");
        feeEt.addTextChangedListener(simpleWatcher(s -> {
            feeInput = parseDoubleSafe(s, 0.0);
            recomputeAndRender();
        }));
        feeModeBtn = UiTheme.compactButton(this, primaryCurrency + " Flat", () -> {
            feeIsPercent = !feeIsPercent;
            feeModeBtn.setText(feeIsPercent ? "% Fee" : primaryCurrency + " Flat");
            recomputeAndRender();
        });
        LinearLayout feeRow = UiTheme.horizontal(this);
        feeRow.addView(feeEt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams fmLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fmLp.leftMargin = UiTheme.dp(this, 6);
        feeRow.addView(feeModeBtn, fmLp);
        UiTheme.add(this, cfgCard, feeRow, 0);

        UiTheme.add(this, body, cfgCard, 8);

        // 4. Collapsible Month-by-Month Amortization Schedule
        scheduleBody = UiTheme.collapsibleCard(
                this, body, "AMORTIZATION SCHEDULE (MONTH-BY-MONTH)", "TABLE", UiTheme.ORANGE, true, 8);

        setContentView(root);
        rebuildMethodButtons();
    }

    private void rebuildMethodButtons() {
        methodRow.removeAllViews();
        Button flatBtn = UiTheme.compactButton(this, "Flat Rate (Retail)", () -> {
            flatRateMethod = true;
            rebuildMethodButtons();
            recomputeAndRender();
        });
        Button redBtn = UiTheme.compactButton(this, "Reducing Balance", () -> {
            flatRateMethod = false;
            rebuildMethodButtons();
            recomputeAndRender();
        });
        UiTheme.styleSelection(flatBtn, flatRateMethod);
        UiTheme.styleSelection(redBtn, !flatRateMethod);
        methodRow.addView(UiTheme.row2(this, flatBtn, redBtn));
    }

    private void setDownPercent(double pct) {
        downPaymentIsPercent = true;
        downModeBtn.setText("%");
        downPaymentInput = pct;
        downEt.setText(String.valueOf((int) pct));
        recomputeAndRender();
    }

    private void recomputeAndRender() {
        UiTheme.updateBadge(this, syncBadgeTv, syncedToValuation ? "SYNCED" : "MANUAL",
                syncedToValuation ? UiTheme.GREEN : UiTheme.AMBER);
        syncLabelTv.setText(syncedToValuation ? itemLabel : "Standalone Calculation");
        syncToggleBtn.setText(syncedToValuation ? "Unlock Manual" : "Sync Valuation");

        double safePrice = Math.max(0.0, itemPrice);
        double downAmt = downPaymentIsPercent
                ? safePrice * (Math.max(0.0, Math.min(100.0, downPaymentInput)) / 100.0)
                : Math.max(0.0, Math.min(safePrice, downPaymentInput));
        double principal = Math.max(0.0, safePrice - downAmt);
        int n = Math.max(1, termMonths);
        double monthlyRate = rateIsMonthly
                ? Math.max(0.0, rateInput) / 100.0
                : (Math.max(0.0, rateInput) / 100.0) / 12.0;

        double adminFee = feeIsPercent
                ? principal * (Math.max(0.0, feeInput) / 100.0)
                : Math.max(0.0, feeInput);

        double emi;
        double totalInterest;
        if (flatRateMethod) {
            totalInterest = principal * monthlyRate * n;
            emi = (principal + totalInterest) / n;
        } else {
            if (monthlyRate <= 0.0) {
                emi = principal / n;
                totalInterest = 0.0;
            } else {
                double pow = Math.pow(1.0 + monthlyRate, n);
                emi = (principal * monthlyRate * pow) / (pow - 1.0);
                totalInterest = (emi * n) - principal;
            }
        }

        double totalExtra = totalInterest + adminFee;
        double grandTotal = downAmt + (emi * n) + adminFee;
        double markupPct = safePrice > 0.0 ? (totalExtra / safePrice) * 100.0 : 0.0;

        lastComputedEmi = emi;
        lastComputedDownAmt = downAmt;
        lastComputedAdminFee = adminFee;

        emiHeroTv.setText(String.format(Locale.US, "%s %,.2f / mo", primaryCurrency, emi));
        emiSubTv.setText(String.format(Locale.US,
                "Financed: %s %,.2f  •  Down: %s %,.2f  •  Interest+Fees: %s %,.2f (+%.2f%%)",
                primaryCurrency, principal,
                primaryCurrency, downAmt,
                primaryCurrency, totalExtra, markupPct));
        cashCompareTv.setText(String.format(Locale.US,
                "Grand Total Installment: %s %,.2f  vs  Cash Price: %s %,.2f",
                primaryCurrency, grandTotal, primaryCurrency, safePrice));

        // Multi-currency monthly equivalents
        multiCurrEmiRow.removeAllViews();
        List<String> pinned = market.getPinnedCurrencies();
        List<View> pills = new ArrayList<>();
        for (String code : pinned) {
            double convEmi = market.convertAmount(emi, primaryCurrency, code);
            Button b = UiTheme.miniPill(this,
                    String.format(Locale.US, "%s %,.2f/mo", code, convEmi), null);
            b.setTextColor(UiTheme.TEXT_PRIMARY);
            pills.add(b);
        }
        multiCurrEmiRow.addView(UiTheme.horizontalRail(this, pills.toArray(new View[0])));

        renderScheduleTable(principal, n, monthlyRate, emi);
    }

    private void renderScheduleTable(double principal, int n, double monthlyRate, double emi) {
        scheduleBody.removeAllViews();
        scheduleBody.addView(scheduleRow("Mo", "Payment", "Principal", "Interest", "Balance", true));

        double balance = principal;
        double flatPrincipalPerMo = principal / n;
        double flatInterestPerMo = emi - flatPrincipalPerMo;

        for (int m = 1; m <= n; m++) {
            double interestPortion;
            double principalPortion;
            if (flatRateMethod) {
                interestPortion = flatInterestPerMo;
                principalPortion = flatPrincipalPerMo;
            } else {
                interestPortion = balance * monthlyRate;
                principalPortion = Math.min(balance, emi - interestPortion);
            }
            balance = Math.max(0.0, balance - principalPortion);
            scheduleBody.addView(scheduleRow(
                    String.valueOf(m),
                    String.format(Locale.US, "%,.2f", emi),
                    String.format(Locale.US, "%,.2f", principalPortion),
                    String.format(Locale.US, "%,.2f", interestPortion),
                    String.format(Locale.US, "%,.2f", balance),
                    false));
        }
    }

    private LinearLayout scheduleRow(String c1, String c2, String c3, String c4, String c5, boolean header) {
        LinearLayout row = UiTheme.horizontal(this);
        row.setPadding(0, UiTheme.dp(this, 4), 0, UiTheme.dp(this, 4));
        int color = header ? UiTheme.TEXT_MUTED : UiTheme.TEXT_PRIMARY;
        row.addView(cell(c1, 0.55f, color, header, Gravity.START));
        row.addView(cell(c2, 1f, color, header, Gravity.END));
        row.addView(cell(c3, 1f, color, header, Gravity.END));
        row.addView(cell(c4, 1f, color, header, Gravity.END));
        row.addView(cell(c5, 1.1f, header ? UiTheme.TEXT_MUTED : UiTheme.ORANGE, header, Gravity.END));
        return row;
    }

    private TextView cell(String text, float weight, int color, boolean bold, int gravity) {
        TextView tv = UiTheme.text(this, text, bold ? 10 : 11, color, bold);
        tv.setGravity(gravity);
        tv.setSingleLine(true);
        tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight));
        return tv;
    }

    private void openSendToBudgetDialog() {
        if (lastComputedEmi <= 0.0 && lastComputedDownAmt <= 0.0) {
            Toast.makeText(this, "Enter an item price first.", Toast.LENGTH_SHORT).show();
            return;
        }

        final Calendar chosenStart = Calendar.getInstance();
        final SimpleDateFormat dateFmt = new SimpleDateFormat("dd MMM yyyy", Locale.US);

        LinearLayout box = UiTheme.vertical(this);
        box.setBackgroundColor(UiTheme.CARD);
        int pad = UiTheme.dp(this, 16);
        box.setPadding(pad, pad, pad, pad);

        UiTheme.add(this, box, UiTheme.text(this, "SEND INSTALLMENT TO BUDGETING", 13, UiTheme.ORANGE, true), 4);
        UiTheme.add(this, box, UiTheme.text(this,
                String.format(Locale.US, "Monthly EMI: %s %,.2f × %d month(s)", primaryCurrency, lastComputedEmi, termMonths),
                12, UiTheme.TEXT_PRIMARY, true), 10);

        EditText titleEt = styledInput("Plan Name", syncedToValuation ? itemLabel : "Installment Plan");
        titleEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        UiTheme.add(this, box, titleEt, 10);

        TextView dateLabelTv = UiTheme.text(this, "", 12, UiTheme.TEXT_PRIMARY, true);
        Runnable refreshDateLabel = () -> dateLabelTv.setText(String.format(Locale.US,
                "Starts: %s (Due every day %d of the month)",
                dateFmt.format(chosenStart.getTime()),
                chosenStart.get(Calendar.DAY_OF_MONTH)));
        refreshDateLabel.run();
        UiTheme.add(this, box, dateLabelTv, 6);

        Button pickDateBtn = UiTheme.compactButton(this, "Pick Start Day / Month", () -> {
            new DatePickerDialog(
                    this,
                    (view, year, month, dayOfMonth) -> {
                        chosenStart.set(Calendar.YEAR, year);
                        chosenStart.set(Calendar.MONTH, month);
                        chosenStart.set(Calendar.DAY_OF_MONTH, dayOfMonth);
                        refreshDateLabel.run();
                    },
                    chosenStart.get(Calendar.YEAR),
                    chosenStart.get(Calendar.MONTH),
                    chosenStart.get(Calendar.DAY_OF_MONTH)
            ).show();
        });
        UiTheme.add(this, box, pickDateBtn, 10);

        CheckBox allMonthsCb = new CheckBox(this);
        allMonthsCb.setText("Auto-register all " + termMonths + " monthly installments");
        allMonthsCb.setTextColor(UiTheme.TEXT_PRIMARY);
        allMonthsCb.setTextSize(12f);
        allMonthsCb.setButtonTintList(ColorStateList.valueOf(UiTheme.ORANGE));
        allMonthsCb.setChecked(true);
        UiTheme.add(this, box, allMonthsCb, 4);

        CheckBox downCb = new CheckBox(this);
        double upfront = lastComputedDownAmt + lastComputedAdminFee;
        downCb.setText(String.format(Locale.US, "Include Down Payment + Fees (%s %,.2f)", primaryCurrency, upfront));
        downCb.setTextColor(UiTheme.TEXT_MUTED);
        downCb.setTextSize(12f);
        downCb.setButtonTintList(ColorStateList.valueOf(UiTheme.ORANGE));
        downCb.setChecked(upfront > 0.0);
        downCb.setVisibility(upfront > 0.0 ? View.VISIBLE : View.GONE);
        UiTheme.add(this, box, downCb, 8);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(box)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Register in Budgeting", (d, w) -> {
                    String label = titleEt.getText() != null ? titleEt.getText().toString().trim() : itemLabel;
                    InstallmentBudgetBridge.registerInstallmentPlan(
                            this,
                            label,
                            lastComputedEmi,
                            lastComputedDownAmt,
                            lastComputedAdminFee,
                            termMonths,
                            primaryCurrency,
                            chosenStart.get(Calendar.YEAR),
                            chosenStart.get(Calendar.MONTH),
                            chosenStart.get(Calendar.DAY_OF_MONTH),
                            downCb.isChecked(),
                            allMonthsCb.isChecked(),
                            count -> {
                                Toast.makeText(this,
                                        "Registered " + count + " installment entries in FS Budgeting",
                                        Toast.LENGTH_LONG).show();
                                startActivity(new Intent(this, BudgetingActivity.class));
                            }
                    );
                })
                .create();
        dialog.show();
    }

    private EditText styledInput(String hint, String initial) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setText(initial);
        et.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        et.setTextColor(UiTheme.TEXT_PRIMARY);
        et.setHintTextColor(UiTheme.TEXT_MUTED);
        et.setTextSize(13f);
        et.setSingleLine(true);
        et.setPadding(UiTheme.dp(this, 10), UiTheme.dp(this, 7), UiTheme.dp(this, 10), UiTheme.dp(this, 7));
        et.setBackground(UiTheme.outlinedRounded(UiTheme.CARD_ALT, UiTheme.BORDER, 8, this));
        return et;
    }

    private static TextWatcher simpleWatcher(java.util.function.Consumer<String> onChange) {
        return new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { onChange.accept(s.toString()); }
        };
    }

    private static double parseDoubleSafe(String s, double fallback) {
        try {
            if (s == null || s.trim().isEmpty()) return fallback;
            return Double.parseDouble(s.trim());
        } catch (Exception e) {
            return fallback;
        }
    }
}
