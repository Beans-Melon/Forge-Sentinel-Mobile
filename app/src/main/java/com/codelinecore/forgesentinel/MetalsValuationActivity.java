package com.codelinecore.forgesentinel;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Multi-Metal Jewelry & Accessory Valuation Calculator (XAU, XAG, XPT, XPD, XCU).
 * 100% deterministic math with live spot/FX feeds, manual board overrides,
 * making charges, flexible currency cards, and provenance certification badges.
 */
public class MetalsValuationActivity extends Activity {

    private MarketDataService market;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private MarketDataService.Metal activeMetal = MarketDataService.Metal.GOLD;
    private int activePresetIdx = 0; // -1 = Custom
    private double customPurity = 0.999;

    private MarketDataService.WeightUnit weightUnit = MarketDataService.WeightUnit.GRAMS;
    private MarketDataService.MakingMode makingMode = MarketDataService.MakingMode.PER_GRAM;
    private double grossWeight = 10.0;
    private double deductionG = 0.0;
    private double makingInput = 25.0;
    private double vatPercent = 0.0;
    private String primaryCurrency = "QAR";
    private List<String> pinnedCurrencies = new ArrayList<>();

    private LinearLayout metalRailContainer;
    private LinearLayout purityRailContainer;
    private LinearLayout unitRailContainer;
    private LinearLayout makingModeRow;
    private LinearLayout makingQuickRow;
    private LinearLayout vatRow;
    private LinearLayout currencyGridContainer;

    private EditText customPurityEt;
    private EditText weightEt;
    private EditText deductionEt;
    private EditText makingEt;
    private EditText vatEt;

    private TextView primaryCurrBtn;
    private TextView heroTotalTv;
    private TextView heroPerGramTv;
    private TextView heroBreakdownTv;
    private TextView feedBadgeTv;
    private TextView benchmarkBadgeTv;
    private TextView feedMetaTv;
    private TextView boardOverrideBtn;

    private MarketDataService.ValuationResult lastResult;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);

        market = new MarketDataService(this);
        primaryCurrency = market.getPrimaryCurrency();
        pinnedCurrencies = market.getPinnedCurrencies();

        buildUi();
        recomputeAndRender();
        refreshLiveFeeds(true);
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }

    private void buildUi() {
        LinearLayout root = UiTheme.vertical(this);
        root.setBackgroundColor(UiTheme.BG);
        UiTheme.insetRoot(root, 12, 10, 12);

        // Top Bar
        LinearLayout hdr = UiTheme.horizontal(this);
        Button backBtn = UiTheme.compactButton(this, "←", this::finish);
        hdr.addView(backBtn);

        LinearLayout titleCol = UiTheme.vertical(this);
        titleCol.setPadding(UiTheme.dp(this, 10), 0, UiTheme.dp(this, 6), 0);
        titleCol.addView(UiTheme.text(this, "METALS VALUATION", 14, UiTheme.TEXT_PRIMARY, true));
        titleCol.addView(UiTheme.text(this, "XAU • XAG • XPT • XPD • XCU", 10, UiTheme.TEXT_MUTED, true));
        hdr.addView(titleCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button instTopBtn = UiTheme.miniPill(this, "Installments →", this::openInstallmentWindow);
        instTopBtn.setTextColor(UiTheme.ORANGE);
        hdr.addView(instTopBtn);
        UiTheme.add(this, root, hdr, 8);

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = UiTheme.vertical(this);
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 1. Metal Switcher Card
        LinearLayout metalCard = UiTheme.card(this);
        UiTheme.add(this, metalCard, UiTheme.text(this, "1. METAL & HALLMARK PURITY", 11, UiTheme.TEXT_MUTED, true), 6);
        metalRailContainer = UiTheme.vertical(this);
        UiTheme.add(this, metalCard, metalRailContainer, 8);
        purityRailContainer = UiTheme.vertical(this);
        UiTheme.add(this, metalCard, purityRailContainer, 6);

        customPurityEt = styledInput("Custom purity factor (0.001 – 1.000)", String.valueOf(customPurity));
        customPurityEt.setVisibility(View.GONE);
        customPurityEt.addTextChangedListener(simpleWatcher(s -> {
            customPurity = parseDoubleSafe(s, 0.999);
            recomputeAndRender();
        }));
        UiTheme.add(this, metalCard, customPurityEt, 0);
        UiTheme.add(this, body, metalCard, 8);

        // 2. Hero Pricing Card + Provenance + Currency Grid
        LinearLayout heroCard = UiTheme.card(this);
        LinearLayout provRow = UiTheme.horizontal(this);
        feedBadgeTv = UiTheme.badge(this, "CACHED", UiTheme.AMBER);
        provRow.addView(feedBadgeTv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button refreshBtn = UiTheme.compactButton(this, "↻ Live", () -> refreshLiveFeeds(false));
        provRow.addView(refreshBtn);
        UiTheme.add(this, heroCard, provRow, 4);

        benchmarkBadgeTv = UiTheme.badge(this, "ISO 4217 XAU • LBMA", UiTheme.TEXT_MUTED);
        UiTheme.add(this, heroCard, benchmarkBadgeTv, 4);

        feedMetaTv = UiTheme.text(this, "Tap provenance strip for quote details", 10, UiTheme.TEXT_MUTED, false);
        UiTheme.add(this, heroCard, feedMetaTv, 8);

        View.OnClickListener provClick = v -> showProvenanceDialog();
        feedBadgeTv.setOnClickListener(provClick);
        benchmarkBadgeTv.setOnClickListener(provClick);
        feedMetaTv.setOnClickListener(provClick);

        heroTotalTv = UiTheme.text(this, "—", 24, UiTheme.ORANGE, true);
        UiTheme.add(this, heroCard, heroTotalTv, 2);
        heroPerGramTv = UiTheme.text(this, "All-in / g: —", 12, UiTheme.TEXT_PRIMARY, true);
        UiTheme.add(this, heroCard, heroPerGramTv, 4);
        heroBreakdownTv = UiTheme.text(this, "", 11, UiTheme.TEXT_MUTED, false);
        UiTheme.add(this, heroCard, heroBreakdownTv, 8);

        // Flexible Currency Cards Header
        LinearLayout currHdr = UiTheme.horizontal(this);
        currHdr.addView(UiTheme.text(this, "CONVERTED CURRENCIES", 10, UiTheme.TEXT_MUTED, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button addCurrBtn = UiTheme.compactButton(this, "+ Add Currency", this::showAddCurrencyPicker);
        currHdr.addView(addCurrBtn);
        UiTheme.add(this, heroCard, currHdr, 6);

        currencyGridContainer = UiTheme.vertical(this);
        UiTheme.add(this, heroCard, currencyGridContainer, 8);

        UiTheme.add(this, heroCard, UiTheme.row2(this,
                UiTheme.primaryButton(this, "Open Installment Calculator →", this::openInstallmentWindow),
                boardOverrideBtn = UiTheme.secondaryButton(this, "Board Rate Override", this::showBoardOverrideDialog)), 0);
        UiTheme.add(this, body, heroCard, 8);

        // 3. Weight, Deduction & Making Card
        LinearLayout calcCard = UiTheme.card(this);
        LinearLayout wHdr = UiTheme.horizontal(this);
        wHdr.addView(UiTheme.text(this, "2. WEIGHT & DEDUCTION", 11, UiTheme.TEXT_MUTED, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        primaryCurrBtn = UiTheme.miniPill(this, "Input: " + primaryCurrency + " ▾", this::showPrimaryCurrencyDialog);
        wHdr.addView(primaryCurrBtn);
        UiTheme.add(this, calcCard, wHdr, 6);

        weightEt = styledInput("Gross Weight", "10.0");
        weightEt.addTextChangedListener(simpleWatcher(s -> {
            grossWeight = parseDoubleSafe(s, 0.0);
            recomputeAndRender();
        }));
        deductionEt = styledInput("Stone / Non-Metal Deduction (g)", "0.0");
        deductionEt.addTextChangedListener(simpleWatcher(s -> {
            deductionG = parseDoubleSafe(s, 0.0);
            recomputeAndRender();
        }));
        UiTheme.add(this, calcCard, UiTheme.row2(this, weightEt, deductionEt), 6);

        unitRailContainer = UiTheme.vertical(this);
        UiTheme.add(this, calcCard, unitRailContainer, 8);

        UiTheme.add(this, calcCard, UiTheme.text(this, "3. MAKING PRICE & VAT", 11, UiTheme.TEXT_MUTED, true), 6);
        makingModeRow = UiTheme.vertical(this);
        UiTheme.add(this, calcCard, makingModeRow, 6);

        makingEt = styledInput("Making Charge", "25");
        makingEt.addTextChangedListener(simpleWatcher(s -> {
            makingInput = parseDoubleSafe(s, 0.0);
            recomputeAndRender();
        }));
        vatEt = styledInput("VAT %", "0");
        vatEt.addTextChangedListener(simpleWatcher(s -> {
            vatPercent = parseDoubleSafe(s, 0.0);
            recomputeAndRender();
        }));
        UiTheme.add(this, calcCard, UiTheme.row2(this, makingEt, vatEt), 6);

        makingQuickRow = UiTheme.vertical(this);
        UiTheme.add(this, calcCard, makingQuickRow, 6);
        vatRow = UiTheme.vertical(this);
        UiTheme.add(this, calcCard, vatRow, 0);

        UiTheme.add(this, body, calcCard, 8);

        setContentView(root);
        rebuildSelectors();
    }

    private void rebuildSelectors() {
        // Metal switcher rail
        metalRailContainer.removeAllViews();
        List<View> metalPills = new ArrayList<>();
        for (MarketDataService.Metal m : MarketDataService.Metal.values()) {
            Button b = UiTheme.miniPill(this, m.name + " (" + m.symbol + ")", () -> {
                activeMetal = m;
                activePresetIdx = 0;
                customPurity = m.presets[0].factor;
                customPurityEt.setVisibility(View.GONE);
                rebuildSelectors();
                recomputeAndRender();
            });
            UiTheme.styleSelection(b, m == activeMetal);
            metalPills.add(b);
        }
        metalRailContainer.addView(UiTheme.horizontalRail(this, metalPills.toArray(new View[0])));

        // Purity / Alloy presets rail
        purityRailContainer.removeAllViews();
        List<View> purityPills = new ArrayList<>();
        for (int i = 0; i < activeMetal.presets.length; i++) {
            final int idx = i;
            MarketDataService.PurityPreset p = activeMetal.presets[i];
            Button b = UiTheme.miniPill(this, p.label, () -> {
                activePresetIdx = idx;
                customPurityEt.setVisibility(View.GONE);
                rebuildSelectors();
                recomputeAndRender();
            });
            UiTheme.styleSelection(b, activePresetIdx == i);
            purityPills.add(b);
        }
        Button customBtn = UiTheme.miniPill(this, "Custom", () -> {
            activePresetIdx = -1;
            customPurityEt.setVisibility(View.VISIBLE);
            rebuildSelectors();
            recomputeAndRender();
        });
        UiTheme.styleSelection(customBtn, activePresetIdx == -1);
        purityPills.add(customBtn);
        purityRailContainer.addView(UiTheme.horizontalRail(this, purityPills.toArray(new View[0])));

        // Weight Unit rail
        unitRailContainer.removeAllViews();
        List<View> unitPills = new ArrayList<>();
        for (MarketDataService.WeightUnit u : MarketDataService.WeightUnit.values()) {
            Button b = UiTheme.miniPill(this, u.label, () -> {
                weightUnit = u;
                rebuildSelectors();
                recomputeAndRender();
            });
            UiTheme.styleSelection(b, u == weightUnit);
            unitPills.add(b);
        }
        unitRailContainer.addView(UiTheme.horizontalRail(this, unitPills.toArray(new View[0])));

        // Making Mode row
        makingModeRow.removeAllViews();
        List<View> modeBtns = new ArrayList<>();
        for (MarketDataService.MakingMode mm : MarketDataService.MakingMode.values()) {
            Button b = UiTheme.compactButton(this, mm.label, () -> {
                makingMode = mm;
                rebuildSelectors();
                recomputeAndRender();
            });
            UiTheme.styleSelection(b, mm == makingMode);
            modeBtns.add(b);
        }
        makingModeRow.addView(UiTheme.row3(this, modeBtns.get(0), modeBtns.get(1), modeBtns.get(2)));

        // Making quick pills
        makingQuickRow.removeAllViews();
        double[] quickVals = makingMode == MarketDataService.MakingMode.PERCENTAGE
                ? new double[]{5, 10, 15, 25}
                : new double[]{15, 25, 35, 50};
        String suffix = makingMode == MarketDataService.MakingMode.PERCENTAGE ? "%" : "";
        List<View> qPills = new ArrayList<>();
        for (double qv : quickVals) {
            String lbl = "+" + (int) qv + suffix;
            qPills.add(UiTheme.miniPill(this, lbl, () -> {
                makingInput = qv;
                makingEt.setText(String.valueOf((int) qv));
                recomputeAndRender();
            }));
        }
        makingQuickRow.addView(UiTheme.horizontalRail(this, qPills.toArray(new View[0])));

        // VAT presets
        vatRow.removeAllViews();
        vatRow.addView(UiTheme.horizontalRail(this,
                UiTheme.miniPill(this, "VAT 0%", () -> { vatPercent = 0; vatEt.setText("0"); recomputeAndRender(); }),
                UiTheme.miniPill(this, "VAT 5%", () -> { vatPercent = 5; vatEt.setText("5"); recomputeAndRender(); }),
                UiTheme.miniPill(this, "VAT 12%", () -> { vatPercent = 12; vatEt.setText("12"); recomputeAndRender(); })));
    }

    private double activePurityFactor() {
        if (activePresetIdx >= 0 && activePresetIdx < activeMetal.presets.length) {
            return activeMetal.presets[activePresetIdx].factor;
        }
        return Math.max(0.001, Math.min(1.0, customPurity));
    }

    private String activePurityLabel() {
        if (activePresetIdx >= 0 && activePresetIdx < activeMetal.presets.length) {
            MarketDataService.PurityPreset p = activeMetal.presets[activePresetIdx];
            return activeMetal.name + " • " + p.label + " (" + String.format(Locale.US, "%.4f", p.factor) + ")";
        }
        return activeMetal.name + " • Custom (" + String.format(Locale.US, "%.4f", activePurityFactor()) + ")";
    }

    private void recomputeAndRender() {
        double purity = activePurityFactor();
        lastResult = market.computeValuation(
                activeMetal, grossWeight, weightUnit, deductionG,
                purity, makingMode, makingInput, vatPercent, primaryCurrency);

        MarketDataService.MetalQuote quote = market.getQuote(activeMetal);
        int gDec = activeMetal.gramDecimals;

        // Provenance badges
        if (quote.feedMode == MarketDataService.FeedMode.MANUAL_OVERRIDE) {
            UiTheme.updateBadge(this, feedBadgeTv, "MANUAL COUNTER OVERRIDE", UiTheme.AMBER);
        } else if (quote.feedMode == MarketDataService.FeedMode.LIVE_API) {
            UiTheme.updateBadge(this, feedBadgeTv,
                    "VERIFIED SPOT FEED: " + quote.providerName + " • " + quote.symbol + "/USD", UiTheme.GREEN);
        } else {
            UiTheme.updateBadge(this, feedBadgeTv, "CACHED OFFLINE • " + quote.symbol + "/USD", UiTheme.TEXT_MUTED);
        }

        UiTheme.updateBadge(this, benchmarkBadgeTv,
                "ISO 4217 " + quote.symbol + " • " + quote.benchmark, UiTheme.TEXT_MUTED);

        String tsStr = quote.timestampMs > 0
                ? new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date(quote.timestampMs))
                : "Offline Default";
        feedMetaTv.setText(String.format(Locale.US,
                "Spot: $%.2f/%s • 999: %s %." + gDec + "f/g • %s (tap for details)",
                quote.rawQuoteUsd, quote.rawUnit, primaryCurrency, lastResult.rate999PerGramPrimary, tsStr));

        heroTotalTv.setText(String.format(Locale.US, "%s %,.2f", primaryCurrency, lastResult.finalTotalPrimary));
        heroPerGramTv.setText(String.format(Locale.US,
                "All-In: %s %." + gDec + "f / g  •  Pure %s: %.3f g",
                primaryCurrency, lastResult.allInPerGramPrimary, activeMetal.symbol, lastResult.pureMetalG));
        heroBreakdownTv.setText(String.format(Locale.US,
                "Net: %.3f g  |  Base: %s %,.2f  |  Making: %s %,.2f  |  VAT: %s %,.2f",
                lastResult.netWeightG,
                primaryCurrency, lastResult.baseMetalValuePrimary,
                primaryCurrency, lastResult.makingTotalPrimary,
                primaryCurrency, lastResult.vatAmountPrimary));

        primaryCurrBtn.setText("Input: " + primaryCurrency + " ▾");
        renderCurrencyCards(gDec);

        // Live-sync context for the Installment Calculator Window
        MarketDataService.saveSyncedInstallmentContext(
                this, lastResult.finalTotalPrimary, primaryCurrency, activePurityLabel());
    }

    private void renderCurrencyCards(int gDec) {
        currencyGridContainer.removeAllViews();
        for (int i = 0; i < pinnedCurrencies.size(); i += 2) {
            View left = buildCurrencyTile(pinnedCurrencies.get(i), gDec);
            if (i + 1 < pinnedCurrencies.size()) {
                View right = buildCurrencyTile(pinnedCurrencies.get(i + 1), gDec);
                UiTheme.add(this, currencyGridContainer, UiTheme.row2(this, left, right), 6);
            } else {
                UiTheme.add(this, currencyGridContainer, left, 6);
            }
        }
    }

    private LinearLayout buildCurrencyTile(String code, int gDec) {
        LinearLayout tile = UiTheme.vertical(this);
        tile.setPadding(UiTheme.dp(this, 10), UiTheme.dp(this, 8), UiTheme.dp(this, 10), UiTheme.dp(this, 8));
        tile.setBackground(UiTheme.outlinedRounded(UiTheme.CARD_ALT, UiTheme.BORDER, 10, this));

        LinearLayout hdr = UiTheme.horizontal(this);
        hdr.addView(UiTheme.text(this, code, 11, UiTheme.TEXT_MUTED, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (pinnedCurrencies.size() > 1) {
            TextView rm = UiTheme.text(this, "×", 13, UiTheme.TEXT_MUTED, true);
            rm.setPadding(UiTheme.dp(this, 6), 0, 0, 0);
            rm.setOnClickListener(v -> {
                pinnedCurrencies.remove(code);
                market.setPinnedCurrencies(pinnedCurrencies);
                recomputeAndRender();
            });
            hdr.addView(rm);
        }
        tile.addView(hdr);

        double convTotal = market.convertAmount(lastResult.finalTotalPrimary, primaryCurrency, code);
        double convPerG = market.convertAmount(lastResult.allInPerGramPrimary, primaryCurrency, code);
        double fx = market.getFxRate(code);
        boolean locked = market.hasManualFxOverride(code);

        TextView totalTv = UiTheme.text(this, String.format(Locale.US, "%,.2f", convTotal), 15, UiTheme.TEXT_PRIMARY, true);
        tile.addView(totalTv);

        TextView perGTv = UiTheme.text(this, String.format(Locale.US, "%." + gDec + "f / g", convPerG), 10, UiTheme.TEXT_MUTED, false);
        tile.addView(perGTv);

        TextView fxTv = UiTheme.text(this,
                String.format(Locale.US, "1 USD = %.4f %s%s", fx, code, locked ? " (Lock)" : ""),
                9, locked ? UiTheme.ORANGE : UiTheme.TEXT_MUTED, locked);
        fxTv.setPadding(0, UiTheme.dp(this, 3), 0, 0);
        fxTv.setOnClickListener(v -> showFxOverrideDialog(code, fx));
        tile.addView(fxTv);

        return tile;
    }

    private void refreshLiveFeeds(boolean silent) {
        if (!silent) {
            Toast.makeText(this, "Refreshing live spot & FX feeds…", Toast.LENGTH_SHORT).show();
        }
        executor.execute(() -> {
            boolean ok = market.refreshAllLiveFeeds();
            mainHandler.post(() -> {
                if (isFinishing()) return;
                recomputeAndRender();
                if (!silent) {
                    Toast.makeText(this, ok ? "Live market feeds updated" : "Using cached offline rates", Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private void showProvenanceDialog() {
        MarketDataService.MetalQuote q = market.getQuote(activeMetal);
        String ts = q.timestampMs > 0
                ? new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date(q.timestampMs))
                : "Offline fallback";
        String fxTs = market.getFxTimestampMs() > 0
                ? new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date(market.getFxTimestampMs()))
                : "Offline fallback";

        StringBuilder sb = new StringBuilder();
        sb.append("Metal: ").append(activeMetal.name).append(" (").append(q.symbol).append(")\n");
        sb.append("Benchmark: ").append(q.benchmark).append("\n");
        sb.append("Provider: ").append(q.providerName).append(" [").append(q.feedMode.name()).append("]\n");
        sb.append("Endpoint: ").append(q.endpoint).append("\n");
        sb.append(String.format(Locale.US, "Raw Spot Quote: $%.4f / %s\n", q.rawQuoteUsd, q.rawUnit));
        sb.append(String.format(Locale.US, "Normalized 999 Rate: $%.4f / g\n", q.usdPerGram999));
        sb.append("Metal Timestamp: ").append(ts).append("\n");
        sb.append("FX Timestamp: ").append(fxTs).append(" (open.er-api.com + 3.64 QAR peg)\n\n");
        sb.append("Active FX Pairs:\n");
        for (String c : pinnedCurrencies) {
            sb.append(String.format(Locale.US, "• 1 USD = %.4f %s%s\n",
                    market.getFxRate(c), c, market.hasManualFxOverride(c) ? " [MANUAL]" : ""));
        }

        new AlertDialog.Builder(this)
                .setTitle("Market Provenance & Audit")
                .setMessage(sb.toString())
                .setPositiveButton("Close", null)
                .show();
    }

    private void showBoardOverrideDialog() {
        LinearLayout box = UiTheme.vertical(this);
        box.setPadding(UiTheme.dp(this, 16), UiTheme.dp(this, 12), UiTheme.dp(this, 16), UiTheme.dp(this, 8));

        MarketDataService.MetalQuote q = market.getQuote(activeMetal);
        EditText valEt = styledInput("Spot price in USD", String.format(Locale.US, "%.4f", q.usdPerGram999));
        UiTheme.add(this, box, valEt, 8);

        final MarketDataService.OverrideUnit[] selectedUnit = {MarketDataService.OverrideUnit.PER_GRAM};
        LinearLayout uRow = UiTheme.vertical(this);
        Runnable[] rebuildU = new Runnable[1];
        rebuildU[0] = () -> {
            uRow.removeAllViews();
            List<View> pills = new ArrayList<>();
            for (MarketDataService.OverrideUnit u : MarketDataService.OverrideUnit.values()) {
                Button b = UiTheme.miniPill(this, u.label, () -> {
                    selectedUnit[0] = u;
                    rebuildU[0].run();
                });
                UiTheme.styleSelection(b, selectedUnit[0] == u);
                pills.add(b);
            }
            uRow.addView(UiTheme.horizontalRail(this, pills.toArray(new View[0])));
        };
        rebuildU[0].run();
        UiTheme.add(this, box, uRow, 0);

        new AlertDialog.Builder(this)
                .setTitle(activeMetal.name + " Board Rate Override")
                .setView(box)
                .setPositiveButton("Apply Override", (d, w) -> {
                    double v = parseDoubleSafe(valEt.getText().toString(), 0.0);
                    if (v > 0) {
                        market.setManualMetalOverride(activeMetal, v, selectedUnit[0]);
                        recomputeAndRender();
                    }
                })
                .setNeutralButton("Clear Override", (d, w) -> {
                    market.clearManualMetalOverride(activeMetal);
                    recomputeAndRender();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showFxOverrideDialog(String code, double currentFx) {
        EditText et = styledInput("1 USD = ? " + code, String.format(Locale.US, "%.4f", currentFx));
        new AlertDialog.Builder(this)
                .setTitle("Custom FX Rate (" + code + ")")
                .setView(et)
                .setPositiveButton("Lock Rate", (d, w) -> {
                    double v = parseDoubleSafe(et.getText().toString(), 0.0);
                    if (v > 0) {
                        market.setManualFxOverride(code, v);
                        recomputeAndRender();
                    }
                })
                .setNeutralButton("Use Live Rate", (d, w) -> {
                    market.setManualFxOverride(code, 0.0);
                    recomputeAndRender();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showPrimaryCurrencyDialog() {
        List<String> codes = new ArrayList<>(market.getKnownIsoCurrencies().keySet());
        String[] arr = codes.toArray(new String[0]);
        new AlertDialog.Builder(this)
                .setTitle("Primary Input Currency")
                .setItems(arr, (d, which) -> {
                    primaryCurrency = arr[which];
                    market.setPrimaryCurrency(primaryCurrency);
                    if (!pinnedCurrencies.contains(primaryCurrency)) {
                        pinnedCurrencies.add(0, primaryCurrency);
                        market.setPinnedCurrencies(pinnedCurrencies);
                    }
                    recomputeAndRender();
                })
                .show();
    }

    private void showAddCurrencyPicker() {
        LinearLayout box = UiTheme.vertical(this);
        box.setPadding(UiTheme.dp(this, 14), UiTheme.dp(this, 10), UiTheme.dp(this, 14), UiTheme.dp(this, 10));
        EditText filter = styledInput("Search ISO currency (e.g. AED, EUR, JPY)", "");
        filter.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        UiTheme.add(this, box, filter, 8);

        ScrollView scroll = new ScrollView(this);
        LinearLayout list = UiTheme.vertical(this);
        scroll.addView(list);
        box.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiTheme.dp(this, 300)));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Add Display Currency")
                .setView(box)
                .setNegativeButton("Close", null)
                .create();

        Map<String, String> all = market.getKnownIsoCurrencies();
        Runnable populate = () -> {
            list.removeAllViews();
            String q = filter.getText().toString().trim().toLowerCase(Locale.US);
            for (Map.Entry<String, String> e : all.entrySet()) {
                String code = e.getKey();
                String name = e.getValue();
                if (!q.isEmpty() && !code.toLowerCase(Locale.US).contains(q)
                        && !name.toLowerCase(Locale.US).contains(q)) {
                    continue;
                }
                TextView row = UiTheme.text(this, code + " — " + name, 13,
                        pinnedCurrencies.contains(code) ? UiTheme.ORANGE : UiTheme.TEXT_PRIMARY,
                        pinnedCurrencies.contains(code));
                row.setPadding(UiTheme.dp(this, 8), UiTheme.dp(this, 9), UiTheme.dp(this, 8), UiTheme.dp(this, 9));
                row.setOnClickListener(v -> {
                    if (!pinnedCurrencies.contains(code)) {
                        pinnedCurrencies.add(code);
                        market.setPinnedCurrencies(pinnedCurrencies);
                        recomputeAndRender();
                    }
                    dialog.dismiss();
                });
                list.addView(row);
            }
        };
        filter.addTextChangedListener(simpleWatcher(s -> populate.run()));
        populate.run();
        dialog.show();
    }

    private void openInstallmentWindow() {
        Intent i = new Intent(this, InstallmentCalculatorActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
        i.putExtra(InstallmentCalculatorActivity.EXTRA_PRICE, lastResult != null ? lastResult.finalTotalPrimary : 0.0);
        i.putExtra(InstallmentCalculatorActivity.EXTRA_CURRENCY, primaryCurrency);
        i.putExtra(InstallmentCalculatorActivity.EXTRA_LABEL, activePurityLabel());
        startActivity(i);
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
