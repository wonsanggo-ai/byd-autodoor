package com.wonsa.bydautodoor;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

/** Shared visual language for the app: deep navy surfaces, soft gradients, electric blue accent. */
final class Ui {
    static final int BG_TOP = Color.parseColor("#070C15");
    static final int BG_BOTTOM = Color.parseColor("#0B1424");
    static final int CARD = Color.parseColor("#111C2E");
    static final int STROKE = Color.parseColor("#1F304B");
    static final int INPUT = Color.parseColor("#0B1423");
    static final int TEXT = Color.parseColor("#EEF3FB");
    static final int SUB = Color.parseColor("#8FA4C0");
    static final int MUTED = Color.parseColor("#5E7393");
    static final int ACCENT = Color.parseColor("#4C9AFF");
    static final int ACCENT_DEEP = Color.parseColor("#1F6FEB");
    static final int GREEN = Color.parseColor("#35D07F");
    static final int AMBER = Color.parseColor("#F5B23C");
    static final int RED = Color.parseColor("#FF6B6B");
    static final int SECONDARY = Color.parseColor("#1A2942");
    static final int DANGER = Color.parseColor("#3B2030");

    private Ui() {
    }

    static int dp(Context c, float v) {
        return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
    }

    static int alpha(int color, float a) {
        int al = Math.max(0, Math.min(255, Math.round(a * 255)));
        return (color & 0x00FFFFFF) | (al << 24);
    }

    static GradientDrawable round(Context c, int color, float radiusDp, int strokeColor, float strokeDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        if (strokeDp > 0) g.setStroke(Math.max(1, dp(c, strokeDp)), strokeColor);
        return g;
    }

    static GradientDrawable grad(Context c, int top, int bottom, float radiusDp, int strokeColor, float strokeDp) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{top, bottom});
        g.setCornerRadius(dp(c, radiusDp));
        if (strokeDp > 0) g.setStroke(Math.max(1, dp(c, strokeDp)), strokeColor);
        return g;
    }

    static Drawable ripple(Drawable base, int rippleColor) {
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), base, null);
    }

    static void rootBackground(View v) {
        v.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{BG_TOP, BG_BOTTOM}));
    }

    static void card(Context c, View v) {
        GradientDrawable g = grad(c, Color.parseColor("#132036"), Color.parseColor("#0F1929"), 22, STROKE, 1);
        v.setBackground(g);
        v.setElevation(dp(c, 1));
    }

    static void primaryButton(Context c, Button b, boolean green) {
        int top = green ? Color.parseColor("#2BBF7F") : Color.parseColor("#3F8DFF");
        int bottom = green ? Color.parseColor("#178A54") : Color.parseColor("#1F6FEB");
        GradientDrawable g = grad(c, top, bottom, 14, 0, 0);
        b.setBackground(ripple(g, 0x4DFFFFFF));
        b.setTextColor(Color.WHITE);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        b.setAllCaps(false);
        b.setStateListAnimator(null);
        b.setElevation(0);
        b.setLetterSpacing(0.01f);
    }

    static void secondaryButton(Context c, Button b) {
        GradientDrawable g = grad(c, Color.parseColor("#1E2F4C"), Color.parseColor("#182641"), 14, Color.parseColor("#2C4266"), 1);
        b.setBackground(ripple(g, 0x40FFFFFF));
        b.setTextColor(Color.parseColor("#DCE8FA"));
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        b.setAllCaps(false);
        b.setStateListAnimator(null);
        b.setElevation(0);
        b.setLetterSpacing(0.01f);
    }

    static void dangerButton(Context c, Button b) {
        GradientDrawable g = round(c, DANGER, 14, Color.parseColor("#5B2E44"), 1);
        b.setBackground(ripple(g, 0x40FFFFFF));
        b.setTextColor(Color.parseColor("#FFA3B5"));
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        b.setAllCaps(false);
        b.setStateListAnimator(null);
        b.setElevation(0);
    }

    static void styleButton(Context c, Button b, int bg) {
        if (bg == Color.parseColor("#24324A")) secondaryButton(c, b);
        else if (bg == Color.parseColor("#2E7D32")) primaryButton(c, b, true);
        else if (bg == Color.parseColor("#4A2431")) dangerButton(c, b);
        else primaryButton(c, b, false);
        b.setTextSize(14);
        b.setPadding(dp(c, 16), dp(c, 11), dp(c, 16), dp(c, 11));
        b.setMinHeight(dp(c, 48));
    }

    static void edit(Context c, EditText e) {
        e.setHintTextColor(MUTED);
        e.setTextColor(TEXT);
        e.setTextSize(14.5f);
        final GradientDrawable normal = grad(c, Color.parseColor("#0C1627"), Color.parseColor("#0A1322"), 14, Color.parseColor("#22344F"), 1);
        final GradientDrawable focused = grad(c, Color.parseColor("#0F1D34"), Color.parseColor("#0B1729"), 14, ACCENT, 1.5f);
        e.setBackground(normal);
        e.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12));
        e.setOnFocusChangeListener((v, has) -> v.setBackground(has ? focused : normal));
    }

    static void switchStyle(Context c, Switch sw) {
        int[][] states = new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}};
        sw.setThumbTintList(new ColorStateList(states, new int[]{Color.WHITE, Color.parseColor("#A7B8D0")}));
        sw.setTrackTintList(new ColorStateList(states, new int[]{Color.parseColor("#2E7DF6"), Color.parseColor("#273852")}));
    }

    static void seekStyle(Context c, SeekBar sb) {
        sb.setProgressTintList(ColorStateList.valueOf(ACCENT));
        sb.setProgressBackgroundTintList(ColorStateList.valueOf(Color.parseColor("#243654")));
        sb.setThumbTintList(ColorStateList.valueOf(Color.parseColor("#8CC0FF")));
        sb.setSplitTrack(false);
    }

    static LinearLayout section(Context c, String label) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.setMargins(0, dp(c, 10), 0, dp(c, 10));
        row.setLayoutParams(rlp);
        View bar = new View(c);
        bar.setBackground(grad(c, Color.parseColor("#6FB5FF"), Color.parseColor("#2F7FF0"), 2, 0, 0));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(c, 3), dp(c, 14));
        blp.setMargins(0, 0, dp(c, 8), 0);
        bar.setLayoutParams(blp);
        row.addView(bar);
        TextView t = new TextView(c);
        t.setText(label);
        t.setTextSize(13f);
        t.setTextColor(Color.parseColor("#A9C4EA"));
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        t.setLetterSpacing(0.04f);
        row.addView(t);
        return row;
    }

    static GradientDrawable inset(Context c) {
        return round(c, Color.parseColor("#0A1322"), 14, Color.parseColor("#1B2C46"), 1);
    }

    static Typeface font(boolean bold) {
        return bold ? Typeface.create("sans-serif-medium", Typeface.BOLD) : Typeface.create("sans-serif", Typeface.NORMAL);
    }
}
