package com.missatv.admin;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.card.MaterialCardView;

/** Petits éléments d'interface communs (cartes, tuiles de chiffres, titres, barres). */
final class Ui {
    static final int BG = 0xFF111111;
    static final int SURFACE = 0xFF191B22;
    static final int SURFACE_HIGH = 0xFF22252E;
    static final int TEXT = 0xFFE9EAEE;
    static final int DIM = 0xFF9BA0A4;
    static final int ACCENT = 0xFFF5BB00;
    static final int GREEN = 0xFF48E484;
    static final int BLUE = 0xFF4EA8F5;
    static final int RED = 0xFFF25C5C;
    static final int PURPLE = 0xFFB48CF2;

    private Ui() {}

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    static LinearLayout vertical(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout horizontal(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    /** Carte arrondie ; le contenu s'ajoute dans le LinearLayout renvoyé (tag de la carte). */
    static MaterialCardView card(Context c) {
        MaterialCardView card = new MaterialCardView(c);
        card.setCardBackgroundColor(SURFACE);
        card.setRadius(dp(c, 16));
        card.setCardElevation(0);
        card.setStrokeColor(0x24FFFFFF);
        card.setStrokeWidth(dp(c, 1));
        LinearLayout inner = vertical(c);
        int p = dp(c, 14);
        inner.setPadding(p, p, p, p);
        card.addView(inner);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, 6);
        lp.bottomMargin = dp(c, 6);
        card.setLayoutParams(lp);
        card.setTag(inner);
        return card;
    }

    static LinearLayout inner(MaterialCardView card) {
        return (LinearLayout) card.getTag();
    }

    /** Titre de section, barre jaune à gauche. */
    static View section(Context c, String title) {
        LinearLayout row = horizontal(c);
        View bar = new View(c);
        bar.setBackgroundColor(ACCENT);
        row.addView(bar, new LinearLayout.LayoutParams(dp(c, 4), dp(c, 20)));
        TextView t = text(c, title, 17, TEXT, true);
        t.setPadding(dp(c, 10), 0, 0, 0);
        row.addView(t);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, 18);
        lp.bottomMargin = dp(c, 4);
        row.setLayoutParams(lp);
        return row;
    }

    /** Tuile de chiffre : grand nombre coloré, libellé, détail facultatif. */
    static View kpi(Context c, String value, String label, String detail, int color) {
        MaterialCardView card = card(c);
        LinearLayout in = inner(card);
        TextView v = text(c, value, 22, color, true);
        v.setMaxLines(1);
        in.addView(v);
        TextView l = text(c, label, 13, TEXT, true);
        l.setPadding(0, dp(c, 2), 0, 0);
        in.addView(l);
        if (detail != null && !detail.isEmpty()) {
            TextView dt = text(c, detail, 11.5f, DIM, false);
            dt.setPadding(0, dp(c, 2), 0, 0);
            in.addView(dt);
        }
        return card;
    }

    /** Grille de tuiles sur 2 colonnes. */
    static LinearLayout grid2(Context c, View... tiles) {
        LinearLayout col = vertical(c);
        for (int i = 0; i < tiles.length; i += 2) {
            LinearLayout row = horizontal(c);
            row.setGravity(Gravity.TOP);
            for (int k = 0; k < 2; k++) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                if (k == 0) lp.rightMargin = dp(c, 5); else lp.leftMargin = dp(c, 5);
                if (i + k < tiles.length) {
                    View t = tiles[i + k];
                    ViewGroup.LayoutParams old = t.getLayoutParams();
                    if (old instanceof LinearLayout.LayoutParams) {
                        lp.topMargin = ((LinearLayout.LayoutParams) old).topMargin;
                        lp.bottomMargin = ((LinearLayout.LayoutParams) old).bottomMargin;
                    }
                    row.addView(t, lp);
                } else {
                    row.addView(new View(c), lp);
                }
            }
            col.addView(row);
        }
        return col;
    }

    /** Ligne « libellé ……… valeur » avec une barre de proportion dessous. */
    static View barRow(Context c, String label, long value, long max, int color) {
        LinearLayout box = vertical(c);
        box.setPadding(0, dp(c, 6), 0, dp(c, 6));
        LinearLayout row = horizontal(c);
        TextView l = text(c, label, 14, TEXT, false);
        row.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(text(c, Fmt.n(value), 14, color, true));
        box.addView(row);
        LinearLayout track = horizontal(c);
        track.setBackground(round(0x14FFFFFF, dp(c, 3)));
        View fill = new View(c);
        fill.setBackground(round(color, dp(c, 3)));
        float f = max > 0 ? Math.max(0.02f, value / (float) max) : 0f;
        track.setWeightSum(1f);
        track.addView(fill, new LinearLayout.LayoutParams(0, dp(c, 6), f));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 6));
        tl.topMargin = dp(c, 4);
        box.addView(track, tl);
        return box;
    }

    static GradientDrawable round(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        return g;
    }

    /** Pastille de couleur (état d'un ticket, légende d'une courbe). */
    static TextView pill(Context c, String s, int bg, int fg) {
        TextView t = text(c, s, 11.5f, fg, true);
        t.setBackground(round(bg, dp(c, 999)));
        t.setPadding(dp(c, 9), dp(c, 3), dp(c, 9), dp(c, 3));
        return t;
    }

    static View legend(Context c, String[] names, int[] colors) {
        LinearLayout row = horizontal(c);
        for (int i = 0; i < names.length; i++) {
            View dot = new View(c);
            dot.setBackground(round(colors[i], dp(c, 5)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(c, 10), dp(c, 10));
            lp.leftMargin = i == 0 ? 0 : dp(c, 14);
            lp.rightMargin = dp(c, 6);
            row.addView(dot, lp);
            row.addView(text(c, names[i], 12.5f, DIM, false));
        }
        row.setPadding(0, 0, 0, dp(c, 8));
        return row;
    }

    static View message(Context c, String s) {
        TextView t = text(c, s, 14, DIM, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c, 16), dp(c, 32), dp(c, 16), dp(c, 32));
        return t;
    }

    static int alpha(int color, int a) {
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color));
    }
}
