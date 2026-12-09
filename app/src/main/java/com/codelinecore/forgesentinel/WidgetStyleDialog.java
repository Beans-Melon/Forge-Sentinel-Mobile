package com.codelinecore.forgesentinel;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * In-app Widget Settings customizer for all Forge Sentinel Mobile home screen widgets:
 * - All-in-One FS Hub Widget page order (which widget is seen first)
 * - Background transparency (0% glass -> 100% solid) for each widget
 */
final class WidgetStyleDialog {

    private WidgetStyleDialog() {}

    static void show(Activity activity) {
        ScrollView scroll = new ScrollView(activity);
        LinearLayout root = UiTheme.vertical(activity);
        root.setBackgroundColor(UiTheme.BG);
        int pad = UiTheme.dp(activity, 16);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);

        UiTheme.add(activity, root, UiTheme.text(activity, "WIDGET SETTINGS & ORDER", 15, UiTheme.TEXT_PRIMARY, true), 2);
        UiTheme.add(activity, root, UiTheme.text(activity,
                "Rearrange which widget appears first in the All-in-One FS Hub widget, and adjust background opacity.",
                11, UiTheme.TEXT_MUTED, false), 12);

        // 1. All-in-One Hub Widget Order (First Seen)
        final List<String> order = new ArrayList<>(WidgetAppearancePrefs.getHubOrder(activity));
        LinearLayout orderCard = UiTheme.card(activity);
        UiTheme.add(activity, orderCard, UiTheme.sectionTitle(activity, "ALL-IN-ONE WIDGET ORDER (FIRST SEEN)"), 4);
        UiTheme.add(activity, orderCard, UiTheme.text(activity,
                "Use ▲ / ▼ to choose which FS widget opens first in the unified All-in-One widget.",
                10, UiTheme.TEXT_MUTED, false), 8);
        LinearLayout orderListContainer = UiTheme.vertical(activity);
        UiTheme.add(activity, orderCard, orderListContainer, 0);
        rebuildOrderRows(activity, orderListContainer, order);
        UiTheme.add(activity, root, orderCard, 12);

        // 2. Background Transparency Sliders
        final int[] budgetVal = {WidgetAppearancePrefs.getBudgetOpacity(activity)};
        final int[] notebookVal = {WidgetAppearancePrefs.getNotebookOpacity(activity)};
        final int[] calendarVal = {WidgetAppearancePrefs.getCalendarOpacity(activity)};
        final int[] hubVal = {WidgetAppearancePrefs.getHubOpacity(activity)};

        final SeekBar[] bars = new SeekBar[4];
        final TextView[] labels = new TextView[4];
        final LinearLayout[] previews = new LinearLayout[4];

        LinearLayout presetCard = UiTheme.card(activity);
        UiTheme.add(activity, presetCard, UiTheme.sectionTitle(activity, "APPLY OPACITY TO ALL WIDGETS"), 6);
        UiTheme.add(activity, presetCard, UiTheme.horizontalRail(activity,
                UiTheme.miniPill(activity, "0% Glass", () -> applyPreset(activity, 0, budgetVal, notebookVal, calendarVal, hubVal, bars, labels, previews)),
                UiTheme.miniPill(activity, "30%", () -> applyPreset(activity, 30, budgetVal, notebookVal, calendarVal, hubVal, bars, labels, previews)),
                UiTheme.miniPill(activity, "55%", () -> applyPreset(activity, 55, budgetVal, notebookVal, calendarVal, hubVal, bars, labels, previews)),
                UiTheme.miniPill(activity, "80%", () -> applyPreset(activity, 80, budgetVal, notebookVal, calendarVal, hubVal, bars, labels, previews)),
                UiTheme.miniPill(activity, "100% Solid", () -> applyPreset(activity, 100, budgetVal, notebookVal, calendarVal, hubVal, bars, labels, previews))), 0);
        UiTheme.add(activity, root, presetCard, 10);

        addWidgetSliderCard(activity, root, "FS All-in-One Hub Widget", hubVal, 3, bars, labels, previews);
        addWidgetSliderCard(activity, root, "FS Calendar — Month Grid", calendarVal, 2, bars, labels, previews);
        addWidgetSliderCard(activity, root, "FS Budgeting — Monthly Spending", budgetVal, 0, bars, labels, previews);
        addWidgetSliderCard(activity, root, "FS Notebook — Notes & Reminders", notebookVal, 1, bars, labels, previews);

        new AlertDialog.Builder(activity)
                .setView(scroll)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Apply to Widgets", (d, w) -> {
                    WidgetAppearancePrefs.setHubOrder(activity, order);
                    WidgetAppearancePrefs.setBudgetOpacity(activity, budgetVal[0]);
                    WidgetAppearancePrefs.setNotebookOpacity(activity, notebookVal[0]);
                    WidgetAppearancePrefs.setCalendarOpacity(activity, calendarVal[0]);
                    WidgetAppearancePrefs.setHubOpacity(activity, hubVal[0]);
                    WidgetAppearancePrefs.refreshAllWidgets(activity);
                    Toast.makeText(activity, "Updated widget order & transparency.", Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private static void rebuildOrderRows(Activity activity, LinearLayout container, List<String> order) {
        container.removeAllViews();
        for (int i = 0; i < order.size(); i++) {
            final int idx = i;
            String key = order.get(i);
            String name = widgetDisplayName(key);

            LinearLayout row = UiTheme.horizontal(activity);
            int rPad = UiTheme.dp(activity, 8);
            row.setPadding(rPad, rPad, rPad, rPad);
            row.setBackground(UiTheme.outlinedRounded(UiTheme.BG, i == 0 ? UiTheme.ORANGE : UiTheme.BORDER, 10, activity));

            TextView rank = UiTheme.badge(activity, i == 0 ? "#1 FIRST" : "#" + (i + 1), i == 0 ? UiTheme.ORANGE : UiTheme.TEXT_MUTED);
            row.addView(rank);

            TextView title = UiTheme.text(activity, "  " + name, 12, UiTheme.TEXT_PRIMARY, true);
            row.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            if (i > 0) {
                row.addView(UiTheme.miniPill(activity, "▲", () -> {
                    Collections.swap(order, idx, idx - 1);
                    rebuildOrderRows(activity, container, order);
                }));
            }
            if (i < order.size() - 1) {
                row.addView(UiTheme.miniPill(activity, "▼", () -> {
                    Collections.swap(order, idx, idx + 1);
                    rebuildOrderRows(activity, container, order);
                }));
            }
            UiTheme.add(activity, container, row, 6);
        }
    }

    private static String widgetDisplayName(String key) {
        if (WidgetAppearancePrefs.WIDGET_CALENDAR.equals(key)) return "FS Calendar";
        if (WidgetAppearancePrefs.WIDGET_BUDGET.equals(key)) return "FS Budgeting";
        if (WidgetAppearancePrefs.WIDGET_BIBLE.equals(key)) return "FS Bible";
        return "FS Notebook";
    }

    private static void applyPreset(
            Activity activity,
            int pct,
            int[] bVal, int[] nVal, int[] cVal, int[] hVal,
            SeekBar[] bars, TextView[] labels, LinearLayout[] previews) {
        bVal[0] = pct;
        nVal[0] = pct;
        cVal[0] = pct;
        hVal[0] = pct;
        for (int i = 0; i < 4; i++) {
            if (bars[i] != null) bars[i].setProgress(pct);
            if (labels[i] != null) labels[i].setText(pct + "%");
            if (previews[i] != null) updatePreviewBg(activity, previews[i], pct);
        }
    }

    private static void addWidgetSliderCard(
            Activity activity,
            LinearLayout parent,
            String title,
            int[] holder,
            int index,
            SeekBar[] bars,
            TextView[] labels,
            LinearLayout[] previews) {
        LinearLayout card = UiTheme.card(activity);
        LinearLayout hdr = UiTheme.horizontal(activity);
        hdr.addView(UiTheme.text(activity, title, 12, UiTheme.TEXT_PRIMARY, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView pctTv = UiTheme.badge(activity, holder[0] + "%", UiTheme.ORANGE);
        hdr.addView(pctTv);
        UiTheme.add(activity, card, hdr, 8);

        LinearLayout preview = UiTheme.horizontal(activity);
        int pPad = UiTheme.dp(activity, 10);
        preview.setPadding(pPad, pPad, pPad, pPad);
        preview.addView(UiTheme.text(activity, "Preview Surface", 11, UiTheme.TEXT_PRIMARY, true));
        updatePreviewBg(activity, preview, holder[0]);
        UiTheme.add(activity, card, preview, 8);

        SeekBar sb = new SeekBar(activity);
        sb.setMax(100);
        sb.setProgress(holder[0]);
        sb.setProgressTintList(ColorStateList.valueOf(UiTheme.ORANGE));
        sb.setThumbTintList(ColorStateList.valueOf(UiTheme.ORANGE));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                holder[0] = progress;
                UiTheme.updateBadge(activity, pctTv, progress + "%", UiTheme.ORANGE);
                updatePreviewBg(activity, preview, progress);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        UiTheme.add(activity, card, sb, 0);

        bars[index] = sb;
        labels[index] = pctTv;
        previews[index] = preview;

        UiTheme.add(activity, parent, card, 8);
    }

    private static void updatePreviewBg(Activity activity, LinearLayout preview, int opacityPct) {
        int alpha = (int) Math.round(opacityPct * 2.55);
        int fill = UiTheme.withAlpha(UiTheme.CARD, alpha);
        int stroke = UiTheme.withAlpha(UiTheme.BORDER, Math.max(40, alpha));
        preview.setBackground(UiTheme.outlinedRounded(fill, stroke, 12, activity));
    }
}
