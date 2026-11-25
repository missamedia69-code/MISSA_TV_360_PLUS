package com.missatv.admin;

import android.content.Context;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.card.MaterialCardView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Statistiques détaillées : courbes sur 48 h ou 30 jours, revenus par jour, heures de la
 * journée, pays, provenance, modèles d'appareils et derniers téléchargements.
 */
public class StatsFragment extends BaseFragment {

    private JSONObject details;
    private boolean days30 = true;

    @Override
    protected void load() {
        Api.get(requireContext(), "/admin/details", new Api.Callback() {
            @Override
            public void ok(byte[] body) {
                if (!isAdded()) return;
                try {
                    details = new JSONObject(Api.text(body));
                } catch (Exception e) {
                    showError(0, "Réponse illisible du serveur.");
                    return;
                }
                done();
                render();
            }

            @Override
            public void fail(int status, String message) {
                showError(status, message);
            }
        });
    }

    private TextView toggle(Context c, String label, boolean on, Runnable click) {
        TextView t = Ui.pill(c, label, on ? Ui.ACCENT : Ui.SURFACE_HIGH, on ? 0xFF1A1400 : Ui.TEXT);
        t.setTextSize(13);
        t.setPadding(Ui.dp(c, 16), Ui.dp(c, 8), Ui.dp(c, 16), Ui.dp(c, 8));
        t.setOnClickListener(v -> click.run());
        return t;
    }

    private void render() {
        if (!isAdded() || details == null) return;
        Context c = requireContext();
        content.removeAllViews();
        setSubtitle("Heures du Cameroun (UTC+1)");

        // Choix de la période.
        LinearLayout switcher = Ui.horizontal(c);
        switcher.setGravity(Gravity.CENTER_HORIZONTAL);
        switcher.setPadding(0, Ui.dp(c, 8), 0, 0);
        switcher.addView(toggle(c, "30 jours", days30, () -> { days30 = true; render(); }));
        TextView second = toggle(c, "48 heures", !days30, () -> { days30 = false; render(); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.dp(c, 10);
        switcher.addView(second, lp);
        content.addView(switcher);

        JSONArray series = details.optJSONArray(days30 ? "days" : "hours");
        if (series != null && series.length() > 1) {
            int n = series.length();
            String[] labels = new String[n];
            float[] dl = new float[n], inst = new float[n];
            long totalDl = 0, totalInst = 0;
            for (int i = 0; i < n; i++) {
                JSONObject o = series.optJSONObject(i);
                labels[i] = days30 ? Fmt.shortDay(o.optString("day")) : Fmt.shortHour(o.optString("hour"));
                dl[i] = o.optLong("downloads");
                inst[i] = o.optLong("installs");
                totalDl += o.optLong("downloads");
                totalInst += o.optLong("installs");
            }
            content.addView(Ui.section(c, "Téléchargements et installations"));
            content.addView(Ui.grid2(c,
                Ui.kpi(c, Fmt.n(totalDl), "Téléchargements", days30 ? "sur 30 jours" : "sur 48 heures", Ui.ACCENT),
                Ui.kpi(c, Fmt.n(totalInst), "Nouvelles installations", Fmt.pct(totalInst, totalDl) + " des téléchargements", Ui.BLUE)
            ));
            MaterialCardView card = Ui.card(c);
            LinearLayout in = Ui.inner(card);
            in.addView(Ui.legend(c, new String[]{"Téléchargements", "Installations"}, new int[]{Ui.ACCENT, Ui.BLUE}));
            LineChartView chart = new LineChartView(c);
            List<LineChartView.Series> list = new ArrayList<>();
            list.add(new LineChartView.Series("Téléch.", dl, Ui.ACCENT));
            list.add(new LineChartView.Series("Install.", inst, Ui.BLUE));
            chart.setData(labels, list, "");
            in.addView(chart);
            content.addView(card);
        }

        // Revenus et paiements par jour (30 jours).
        JSONArray days = details.optJSONArray("days");
        if (days30 && days != null && days.length() > 0) {
            int n = days.length();
            String[] labels = new String[n];
            float[] fcfa = new float[n];
            long total = 0, count = 0;
            for (int i = 0; i < n; i++) {
                JSONObject o = days.optJSONObject(i);
                labels[i] = Fmt.shortDay(o.optString("day"));
                fcfa[i] = o.optLong("fcfa");
                total += o.optLong("fcfa");
                count += o.optLong("payments");
            }
            content.addView(Ui.section(c, "Revenus"));
            content.addView(Ui.grid2(c,
                Ui.kpi(c, Fmt.fcfa(total), "Encaissés", "sur 30 jours", Ui.PURPLE),
                Ui.kpi(c, Fmt.n(count), "Paiements réussis", "sur 30 jours", Ui.PURPLE)
            ));
            MaterialCardView card = Ui.card(c);
            BarChartView bars = new BarChartView(c);
            bars.setData(labels, fcfa, Ui.PURPLE, " FCFA");
            Ui.inner(card).addView(bars);
            content.addView(card);
        }

        // Heures de la journée.
        JSONArray hod = details.optJSONArray("hourOfDay");
        if (hod != null && hod.length() == 24) {
            String[] labels = new String[24];
            float[] v = new float[24];
            int best = 0;
            for (int i = 0; i < 24; i++) {
                labels[i] = i + "h";
                v[i] = hod.optJSONObject(i).optLong("downloads");
                if (v[i] > v[best]) best = i;
            }
            content.addView(Ui.section(c, "Heures de téléchargement"));
            MaterialCardView card = Ui.card(c);
            LinearLayout in = Ui.inner(card);
            in.addView(Ui.text(c, "Heure la plus active : " + best + "h – " + (best + 1) + "h (30 derniers jours)",
                12.5f, Ui.DIM, false));
            BarChartView bars = new BarChartView(c);
            bars.setData(labels, v, Ui.GREEN, "");
            in.addView(bars);
            content.addView(card);
        }

        addList(c, "Pays (30 jours)", details.optJSONArray("countries"), "country", true, Ui.GREEN);
        addList(c, "Provenance des téléchargements", details.optJSONArray("sources"), "source", false, Ui.ACCENT);
        addList(c, "Modèles d'appareils (30 jours)", details.optJSONArray("models"), "model", false, Ui.BLUE);

        // Derniers téléchargements.
        JSONArray recent = details.optJSONArray("recent");
        if (recent != null && recent.length() > 0) {
            content.addView(Ui.section(c, "Derniers téléchargements"));
            MaterialCardView card = Ui.card(c);
            LinearLayout in = Ui.inner(card);
            long now = details.optLong("serverTime", System.currentTimeMillis());
            for (int i = 0; i < Math.min(20, recent.length()); i++) {
                JSONObject o = recent.optJSONObject(i);
                String cc = o.isNull("country") ? null : o.optString("country");
                LinearLayout row = Ui.horizontal(c);
                row.setPadding(0, Ui.dp(c, 5), 0, Ui.dp(c, 5));
                TextView who = Ui.text(c, Fmt.flag(cc) + "  " + Fmt.country(cc) + " · " + sourceLabel(o.optString("source")),
                    13.5f, Ui.TEXT, false);
                row.addView(who, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                row.addView(Ui.text(c, Fmt.ago(o.optLong("at"), now), 12.5f, Ui.DIM, false));
                in.addView(row);
            }
            content.addView(card);
        }
    }

    private static String sourceLabel(String s) {
        if (s == null || s.isEmpty() || "direct".equals(s)) return "lien direct";
        return s;
    }

    private void addList(Context c, String title, JSONArray arr, String key, boolean isCountry, int color) {
        if (arr == null || arr.length() == 0) return;
        content.addView(Ui.section(c, title));
        MaterialCardView card = Ui.card(c);
        LinearLayout in = Ui.inner(card);
        long max = 0, total = 0;
        for (int i = 0; i < arr.length(); i++) {
            long v = arr.optJSONObject(i).optLong("n");
            max = Math.max(max, v);
            total += v;
        }
        for (int i = 0; i < Math.min(12, arr.length()); i++) {
            JSONObject o = arr.optJSONObject(i);
            String raw = o.optString(key);
            String label = isCountry ? Fmt.flag(raw) + "  " + Fmt.country(raw)
                : ("source".equals(key) ? sourceLabel(raw) : ("?".equals(raw) ? "Inconnu" : raw));
            long v = o.optLong("n");
            in.addView(Ui.barRow(c, label + "  ·  " + Fmt.pct(v, total), v, max, color));
        }
        content.addView(card);
    }
}
