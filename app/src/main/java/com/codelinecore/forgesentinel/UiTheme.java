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
 * Shared visual tokens, card containers, and 3-tier button hierarchy for Forge Sentinel Mobile.
 */
final class UiTheme {
    // Pure-black AMOLED Forge Sentinel brand design tokens
    static final int BG = 0xFF000000;
    static final int CARD = 0xFF0A0B0F;
    static final int CARD_ALT = 0xFF12141B;
    static final int BORDER = 0xFF1E222D;
    static final int SELECTION = 0xFF402514;
    static final int TEXT_PRIMARY = 0xFFF4F6FA;
    static final int TEXT_MUTED = 0xFF8B93A4;
    static final int ORANGE = 0xFFFF6600;
    static final int GREEN = 0xFF2ECC71;
    static final int AMBER = 0xFFF39C12;
    static final int RED = 0xFFE74C3C;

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
        d.setStroke(dp(ctx, 1), strokeColor);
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
        t.setLetterSpacing(0.08f);
        t.setPadding(0, dp(ctx, 4), 0, 0);
        return t;
    }

    static View divider(Context ctx) {
        View v = new View(ctx);
        v.setBackgroundColor(BORDER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(ctx, 1)));
        lp.topMargin = dp(ctx, 6);
        lp.bottomMargin = dp(ctx, 8);
        v.setLayoutParams(lp);
        return v;
    }

    static TextView badge(Context ctx, String label, int color) {
        TextView b = text(ctx, label, 11, color, true);
        int padH = dp(ctx, 9);
        int padV = dp(ctx, 3);
        b.setPadding(padH, padV, padH, padV);
        b.setBackground(outlinedRounded(withAlpha(color, 0x22), withAlpha(color, 0x88), 8, ctx));
        return b;
    }

    static void updateBadge(Context ctx, TextView b, String label, int color) {
        b.setText(label);
        b.setTextColor(color);
        b.setBackground(outlinedRounded(withAlpha(color, 0x22), withAlpha(color, 0x88), 8, ctx));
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
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(left, lp1);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp2.leftMargin = dp(ctx, 8);
        row.addView(right, lp2);
        return row;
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
        c.setPadding(dp(ctx, 13), dp(ctx, 11), dp(ctx, 13), dp(ctx, 11));
        c.setBackground(outlinedRounded(CARD, BORDER, 12, ctx));
        return c;
    }

    /** Tier 1: High-emphasis primary CTA button. */
    static Button primaryButton(Context ctx, String title, Runnable action) {
        Button b = styledButton(ctx, title, BG, 14, true, action);
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[]{-android.R.attr.state_enabled}, rounded(BORDER, 8, ctx));
        background.addState(new int[0], buttonSurface(ctx, ORANGE, ORANGE, 8));
        b.setBackground(background);
        b.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}},
                new int[]{TEXT_MUTED, BG}));
        return b;
    }

    /** Tier 2: Outlined secondary action button. */
    static Button secondaryButton(Context ctx, String title, Runnable action) {
        Button b = styledButton(ctx, title, TEXT_PRIMARY, 13, false, action);
        b.setBackground(buttonSurface(ctx, CARD_ALT, BORDER, 8));
        return b;
    }

    /** Tier 3: Compact pill button for 2-up grids and toolbars. */
    static Button compactButton(Context ctx, String title, Runnable action) {
        Button b = styledButton(ctx, title, TEXT_PRIMARY, 13, false, action);
        b.setBackground(buttonSurface(ctx, CARD_ALT, BORDER, 8));
        b.setPadding(dp(ctx, 9), dp(ctx, 7), dp(ctx, 9), dp(ctx, 7));
        return b;
    }

    private static Button styledButton(Context ctx, String title, int fg, int sp, boolean bold, Runnable action) {
        Button b = new Button(ctx);
        b.setAllCaps(false);
        b.setText(title);
        b.setTextColor(fg);
        b.setTextSize(sp);
        if (bold) {
            b.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        }
        b.setStateListAnimator(null);
        b.setMinimumHeight(dp(ctx, 48));
        b.setMinHeight(dp(ctx, 48));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(ctx, 14), dp(ctx, 11), dp(ctx, 14), dp(ctx, 11));
        if (action != null) {
            b.setOnClickListener(v -> action.run());
        }
        return b;
    }

    static void styleSelection(Button button, boolean selected) {
        button.setSelected(selected);
        button.setTextColor(selected ? ORANGE : TEXT_MUTED);
        button.setBackground(buttonSurface(button.getContext(),
                selected ? SELECTION : CARD, selected ? ORANGE : BORDER, 8));
    }

    private static RippleDrawable buttonSurface(Context ctx, int fill, int border, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(withAlpha(TEXT_PRIMARY, 0x33)),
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
