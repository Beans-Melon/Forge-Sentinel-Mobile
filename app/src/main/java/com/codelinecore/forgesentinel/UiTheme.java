package com.codelinecore.forgesentinel;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/**
 * Official Forge Sentinel Brand System:
 * Void Obsidian (#0B0D10), Carbon Slate (#14181F), Graphite Steel (#1E242E), Hairline Alloy (#2A313D),
 * Titanium White (#F5F7FA), Brushed Silver (#94A3B8), Pewter Gray (#64748B),
 * Forge Orange (#FF6200 / Pressed #E95700), and semantic status colors.
 */
final class UiTheme {
    // Official Forge Sentinel Core Palette
    static final int BG = 0xFF0B0D10;             // Void Obsidian — main canvas & nav bars
    static final int CARD = 0xFF14181F;           // Carbon Slate — cards, ledgers, modals, widgets
    static final int CARD_ALT = 0xFF1E242E;       // Graphite Steel — inputs, active tabs, pressed surfaces
    static final int BORDER = 0xFF2A313D;         // Hairline Alloy — card outlines, separators, grid lines
    static final int SELECTION = 0xFF1E242E;      // Graphite Steel active surface
    static final int TEXT_PRIMARY = 0xFFF5F7FA;   // Titanium White — headings, key figures
    static final int TEXT_MUTED = 0xFF94A3B8;     // Brushed Silver — subtitles, timestamps, metadata
    static final int DISABLED = 0xFF64748B;       // Pewter Gray — disabled controls, inactive icons

    // Brand Accent & Interaction
    static final int ORANGE = 0xFFFF6200;         // Forge Orange — primary CTA, shield accent, selection
    static final int ORANGE_HOVER = 0xFFFF7B26;   // Forge Orange Hover — highlighted states
    static final int ORANGE_PRESSED = 0xFFE95700; // Forge Orange Pressed — pressed primary actions

    // Semantic Status Colors (always paired with label or icon)
    static final int GREEN = 0xFF4ADE80;          // Success
    static final int AMBER = 0xFFFBBF24;          // Warning
    static final int RED = 0xFFF87171;            // Error
    static final int INFO = 0xFF60A5FA;           // Information

    private UiTheme() {}

    static int dp(Context ctx, float n) {
        return (int) (n * ctx.getResources().getDisplayMetrics().density + 0.5f);
    }

    static GradientDrawable rounded(int color, int radiusDp, Context ctx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(ctx, radiusDp));
        return d;
    }

    static GradientDrawable outlinedRounded(int fillColor, int strokeColor, int radiusDp, Context ctx) {
        GradientDrawable d = rounded(fillColor, radiusDp, ctx);
        d.setStroke(Math.max(1, dp(ctx, 1)), strokeColor);
        return d;
    }

    static LinearLayout vertical(Context ctx) {
        LinearLayout l = new LinearLayout(ctx);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout horizontal(Context ctx) {
        LinearLayout l = new LinearLayout(ctx);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static TextView text(Context ctx, String s, int sp, int color, boolean bold) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) {
            t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        }
        return t;
    }

    static TextView sectionTitle(Context ctx, String s) {
        TextView t = text(ctx, s.toUpperCase(java.util.Locale.US), 11, TEXT_MUTED, true);
        t.setLetterSpacing(0.10f);
        t.setPadding(0, dp(ctx, 6), 0, dp(ctx, 2));
        return t;
    }

    static View divider(Context ctx) {
        View v = new View(ctx);
        v.setBackgroundColor(BORDER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(ctx, 1)));
        lp.topMargin = dp(ctx, 8);
        lp.bottomMargin = dp(ctx, 10);
        v.setLayoutParams(lp);
        return v;
    }

    static TextView badge(Context ctx, String label, int color) {
        TextView b = text(ctx, label, 10, color, true);
        b.setLetterSpacing(0.06f);
        int padH = dp(ctx, 10);
        int padV = dp(ctx, 4);
        b.setPadding(padH, padV, padH, padV);
        b.setBackground(outlinedRounded(withAlpha(color, 0x22), withAlpha(color, 0x66), 10, ctx));
        return b;
    }

    static void updateBadge(Context ctx, TextView b, String label, int color) {
        b.setText(label);
        b.setTextColor(color);
        b.setBackground(outlinedRounded(withAlpha(color, 0x22), withAlpha(color, 0x66), 10, ctx));
    }

    static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    static void add(Context ctx, LinearLayout parent, View child, int bottomMarginDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        p.bottomMargin = dp(ctx, bottomMarginDp);
        parent.addView(child, p);
    }

    static LinearLayout row2(Context ctx, View left, View right) {
        LinearLayout row = horizontal(ctx);
        row.setGravity(Gravity.TOP);
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        row.addView(left, lp1);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        lp2.leftMargin = dp(ctx, 8);
        row.addView(right, lp2);
        return row;
    }

    static LinearLayout row3(Context ctx, View v1, View v2, View v3) {
        LinearLayout row = horizontal(ctx);
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(v1, lp1);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp2.leftMargin = dp(ctx, 8);
        row.addView(v2, lp2);
        LinearLayout.LayoutParams lp3 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp3.leftMargin = dp(ctx, 8);
        row.addView(v3, lp3);
        return row;
    }

    /** Horizontal roll-to-side rail for compact action pills without vertical bloat. */
    static android.widget.HorizontalScrollView horizontalRail(Context ctx, View... items) {
        android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(ctx);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout track = horizontal(ctx);
        for (int i = 0; i < items.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = dp(ctx, 6);
            track.addView(items[i], lp);
        }
        hsv.addView(track);
        return hsv;
    }

    /** Up/Down collapsible drawer card; returns the inner body LinearLayout. */
    static LinearLayout collapsibleCard(
            Context ctx,
            LinearLayout parent,
            String title,
            String badgeText,
            int badgeColor,
            boolean expandedByDefault,
            int bottomMarginDp) {
        LinearLayout c = card(ctx);
        LinearLayout hdr = horizontal(ctx);
        TextView titleTv = text(ctx, title, 11, TEXT_MUTED, true);
        titleTv.setLetterSpacing(0.08f);
        hdr.addView(titleTv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        if (badgeText != null && !badgeText.isEmpty()) {
            TextView b = badge(ctx, badgeText, badgeColor);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            blp.rightMargin = dp(ctx, 8);
            hdr.addView(b, blp);
        }

        TextView chevron = text(ctx, expandedByDefault ? "▴" : "▾", 14, ORANGE, true);
        chevron.setPadding(dp(ctx, 4), 0, dp(ctx, 2), 0);
        hdr.addView(chevron);

        LinearLayout body = vertical(ctx);
        body.setVisibility(expandedByDefault ? View.VISIBLE : View.GONE);
        body.setPadding(0, dp(ctx, 10), 0, 0);

        hdr.setOnClickListener(v -> {
            boolean show = body.getVisibility() != View.VISIBLE;
            body.setVisibility(show ? View.VISIBLE : View.GONE);
            chevron.setText(show ? "▴" : "▾");
        });

        c.addView(hdr);
        c.addView(body);
        add(ctx, parent, c, bottomMarginDp);
        return body;
    }

    static ProgressBar meter(Context ctx) {
        ProgressBar p = new ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal);
        p.setMax(100);
        p.setProgressTintList(ColorStateList.valueOf(ORANGE));
        p.setProgressBackgroundTintList(ColorStateList.valueOf(CARD_ALT));
        return p;
    }

    static LinearLayout card(Context ctx) {
        LinearLayout c = vertical(ctx);
        c.setPadding(dp(ctx, 15), dp(ctx, 13), dp(ctx, 15), dp(ctx, 13));
        c.setBackground(outlinedRounded(CARD, BORDER, 16, ctx));
        return c;
    }

    /** Tier 1: High-emphasis Forge Orange primary CTA with Void Obsidian text and pressed state. */
    static Button primaryButton(Context ctx, String title, Runnable action) {
        Button b = styledButton(ctx, title, BG, 13, true, 44, 14, 8, action);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{-android.R.attr.state_enabled}, outlinedRounded(CARD_ALT, BORDER, 12, ctx));
        states.addState(new int[]{android.R.attr.state_pressed}, rounded(ORANGE_PRESSED, 12, ctx));
        states.addState(new int[0], rounded(ORANGE, 12, ctx));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(withAlpha(BG, 0x28)), states, null));
        b.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}},
                new int[]{DISABLED, BG}));
        return b;
    }

    /** Tier 2: Graphite Steel outlined secondary action button. */
    static Button secondaryButton(Context ctx, String title, Runnable action) {
        Button b = styledButton(ctx, title, TEXT_PRIMARY, 12, true, 40, 12, 7, action);
        b.setBackground(buttonSurface(ctx, CARD_ALT, BORDER, 11));
        return b;
    }

    /** Tier 3: Compact action button for grids, toolbars, and inline controls. */
    static Button compactButton(Context ctx, String title, Runnable action) {
        Button b = styledButton(ctx, title, TEXT_PRIMARY, 11, true, 36, 10, 6, action);
        b.setBackground(buttonSurface(ctx, CARD_ALT, BORDER, 10));
        return b;
    }

    /** Tier 4: Pill button for horizontal rails and categorized Tools tiles. */
    static Button miniPill(Context ctx, String title, Runnable action) {
        Button b = styledButton(ctx, title, TEXT_PRIMARY, 11, true, 36, 12, 6, action);
        b.setBackground(buttonSurface(ctx, CARD_ALT, BORDER, 18));
        return b;
    }

    private static Button styledButton(
            Context ctx, String title, int fg, int sp, boolean bold,
            int minHeightDp, int padHDp, int padVDp, Runnable action) {
        Button b = new Button(ctx);
        b.setAllCaps(false);
        b.setText(title);
        b.setTextColor(fg);
        b.setTextSize(sp);
        b.setSingleLine(true);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (bold) {
            b.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        }
        b.setStateListAnimator(null);
        b.setMinimumHeight(dp(ctx, minHeightDp));
        b.setMinHeight(dp(ctx, minHeightDp));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(ctx, padHDp), dp(ctx, padVDp), dp(ctx, padHDp), dp(ctx, padVDp));
        if (action != null) {
            b.setOnClickListener(v -> action.run());
        }
        return b;
    }

    static void styleSelection(Button button, boolean selected) {
        button.setSelected(selected);
        button.setTextColor(selected ? TEXT_PRIMARY : TEXT_MUTED);
        button.setBackground(buttonSurface(button.getContext(),
                selected ? CARD_ALT : CARD, selected ? ORANGE : BORDER, 14));
    }

    private static RippleDrawable buttonSurface(Context ctx, int fill, int border, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(withAlpha(TEXT_PRIMARY, 0x26)),
                outlinedRounded(fill, border, radius, ctx), null);
    }

    static void insetRoot(View root, int horizontalDp, int topDp, int bottomDp) {
        Context ctx = root.getContext();
        int horizontal = dp(ctx, horizontalDp);
        int top = dp(ctx, topDp);
        int bottom = dp(ctx, bottomDp);
        root.setPadding(horizontal, top, horizontal, bottom);
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(
                        android.view.WindowInsets.Type.systemBars()
                                | android.view.WindowInsets.Type.displayCutout());
                view.setPadding(horizontal + bars.left, top + bars.top,
                        horizontal + bars.right, bottom + bars.bottom);
                return insets;
            });
        }
    }

    static ImageView brandIcon(Context ctx, int sizeDp) {
        ImageView iv = new ImageView(ctx);
        iv.setImageResource(R.drawable.fs_icon);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int sz = dp(ctx, sizeDp);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sz, sz);
        lp.leftMargin = dp(ctx, 8);
        lp.rightMargin = dp(ctx, 4);
        iv.setLayoutParams(lp);
        return iv;
    }
}
