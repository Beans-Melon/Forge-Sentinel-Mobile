package com.codelinecore.forgesentinel;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/**
 * Shared visual tokens and lightweight view builders for Forge Sentinel Mobile.
 */
final class UiTheme {
    static final int ORANGE = 0xFFFF6600;
    static final int BG = 0xFF101114;
    static final int CARD = 0xFF1E2025;
    static final int CARD_ALT = 0xFF262930;
    static final int TEXT_PRIMARY = Color.WHITE;
    static final int TEXT_MUTED = 0xFFA9AAB0;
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

    static TextView badge(Context ctx, String label, int color) {
        TextView b = text(ctx, label, 11, color, true);
        int padH = dp(ctx, 8);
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

    static ProgressBar meter(Context ctx) {
        ProgressBar p = new ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal);
        p.setMax(100);
        p.setProgressTintList(ColorStateList.valueOf(ORANGE));
        p.setProgressBackgroundTintList(ColorStateList.valueOf(CARD_ALT));
        return p;
    }

    static LinearLayout card(Context ctx) {
        LinearLayout c = vertical(ctx);
        c.setPadding(dp(ctx, 16), dp(ctx, 13), dp(ctx, 16), dp(ctx, 13));
        c.setBackground(rounded(CARD, 14, ctx));
        return c;
    }

    static Button primaryButton(Context ctx, String title, Runnable action) {
        return styledButton(ctx, title, ORANGE, Color.WHITE, action);
    }

    static Button secondaryButton(Context ctx, String title, Runnable action) {
        return styledButton(ctx, title, CARD_ALT, TEXT_PRIMARY, action);
    }

    private static Button styledButton(Context ctx, String title, int bg, int fg, Runnable action) {
        Button b = new Button(ctx);
        b.setAllCaps(false);
        b.setText(title);
        b.setTextColor(fg);
        b.setTextSize(15);
        b.setBackgroundTintList(ColorStateList.valueOf(bg));
        b.setOnClickListener(v -> action.run());
        return b;
    }
}
