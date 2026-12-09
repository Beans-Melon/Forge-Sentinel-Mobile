package com.codelinecore.forgesentinel;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

/**
 * In-app Widget Background Transparency customizer for all Forge Sentinel Mobile widgets:
 * - FS Budgeting — Monthly Spending
 * - FS Notebook — Notes & Reminders
 * - FS Calendar — Schedule & Flights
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

        UiTheme.add(activity, root, UiTheme.text(activity, "WIDGET TRANSPARENCY", 15, UiTheme.TEXT_PRIMARY, true), 2);
        UiTheme.add(activity, root, UiTheme.text(activity,
                "Adjust background opacity (0% transparent glass → 100% solid Carbon Slate) for each home screen widget.",
                11, UiTheme.TEXT_MUTED, false), 12);

        final int[] budgetVal = {WidgetAppearancePrefs.getBudgetOpacity(activity)};
        final int[] notebookVal = {WidgetAppearancePrefs.getNotebookOpacity(activity)};
        final int[] calendarVal = {WidgetAppearancePrefs.getCalendarOpacity(activity)};

        final SeekBar[] bars = new SeekBar[3];
        final TextView[] labels = new TextView[3];
        final LinearLayout[] previews = new LinearLayout[3];

        // Quick global preset pills
        LinearLayout presetCard = UiTheme.card(activity);
        UiTheme.add(activity, presetCard, UiTheme.sectionTitle(activity, "APPLY TO ALL WIDGETS"), 6);
        UiTheme.add(activity, presetCard, UiTheme.horizontalRail(activity,
                UiTheme.miniPill(activity, "0% Glass", () -> applyPreset(activity, 0, budgetVal, notebookVal, calendarVal, bars, labels, previews)),
                UiTheme.miniPill(activity, "30%", () -> applyPreset(activity, 30, budgetVal, notebookVal, calendarVal, bars, labels, previews)),
                UiTheme.miniPill(activity, "55%", () -> applyPreset(activity, 55, budgetVal, notebookVal, calendarVal, bars, labels, previews)),
                UiTheme.miniPill(activity, "80%", () -> applyPreset(activity, 80, budgetVal, notebookVal, calendarVal, bars, labels, previews)),
                UiTheme.miniPill(activity, "100% Solid", () -> applyPreset(activity, 100, budgetVal, notebookVal, calendarVal, bars, labels, previews))), 0);
        UiTheme.add(activity, root, presetCard, 10);

        addWidgetSliderCard(activity, root, "FS Budgeting — Monthly Spending", budgetVal, 0, bars, labels, previews);
        addWidgetSliderCard(activity, root, "FS Notebook — Notes & Reminders", notebookVal, 1, bars, labels, previews);
        addWidgetSliderCard(activity, root, "FS Calendar — Schedule & Flights", calendarVal, 2, bars, labels, previews);

        new AlertDialog.Builder(activity)
                .setView(scroll)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Apply to Widgets", (d, w) -> {
                    WidgetAppearancePrefs.setBudgetOpacity(activity, budgetVal[0]);
                    WidgetAppearancePrefs.setNotebookOpacity(activity, notebookVal[0]);
                    WidgetAppearancePrefs.setCalendarOpacity(activity, calendarVal[0]);
                    WidgetAppearancePrefs.refreshAllWidgets(activity);
                    Toast.makeText(activity, "Updated transparency on all Forge Sentinel widgets.", Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private static void applyPreset(
            Activity activity,
            int pct,
            int[] bVal, int[] nVal, int[] cVal,
            SeekBar[] bars, TextView[] labels, LinearLayout[] previews) {
        bVal[0] = pct;
        nVal[0] = pct;
        cVal[0] = pct;
        for (int i = 0; i < 3; i++) {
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
