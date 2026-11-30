package com.missatv.admin;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;

import com.google.android.material.card.MaterialCardView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Tableau de bord : chiffres clés, courbe des 30 derniers jours, parc d'appareils, versions. */
public class DashboardFragment extends BaseFragment {

    private JSONObject stats;
    private JSONObject details;

    @Override
    protected void load() {
        Api.get(requireContext(), "/admin/stats", new Api.Callback() {
            @Override
            public void ok(byte[] body) {
                if (!isAdded()) return;
                try {
                    stats = new JSONObject(Api.text(body));
                } catch (Exception e) {
                    showError(0, "Réponse illisible du serveur.");
                    return;
                }
                Api.get(requireContext(), "/admin/details", new Api.Callback() {
                    @Override
                    public void ok(byte[] b) {
                        if (!isAdded()) return;
                        try {
                            details = new JSONObject(Api.text(b));
                        } catch (Exception ignored) {
                            details = null;
                        }
                        render();
                    }

                    @Override
                    public void fail(int status, String message) {
                        details = null;
                        render();
                    }
                });
            }

            @Override
            public void fail(int status, String message) {
                showError(status, message);
            }
        });
    }

    /** Tuile qui ouvre la liste des appareils, déjà filtrée. */
    private View tap(View tile, String filter) {
        tile.setOnClickListener(v -> DevicesActivity.open(requireContext(), filter));
        return tile;
    }

    private long n(String key) {
        return stats == null ? 0 : stats.optLong(key, 0);
    }

    private void render() {
        done();
        if (!isAdded() || stats == null) return;
        Context c = requireContext();
        content.removeAllViews();
        long since = stats.optLong("statsSince", 0);
        setSubtitle((since > 0 ? "Depuis le " + Fmt.dateTime(since) + " · " : "")
            + "mis à jour " + Fmt.dateTime(stats.optLong("serverTime", System.currentTimeMillis())));

        content.addView(Ui.section(c, "Aujourd'hui"));
        content.addView(Ui.grid2(c,
            Ui.kpi(c, Fmt.n(n("downloadsToday")), "Téléchargements", "24 dernières heures", Ui.ACCENT),
            Ui.kpi(c, Fmt.n(n("activeToday")), "Appareils actifs", "ouverts en 24 h", Ui.GREEN)
        ));

        // Courbe des 30 derniers jours.
        if (details != null) {
            JSONArray days = details.optJSONArray("days");
            if (days != null && days.length() > 1) {
                content.addView(Ui.section(c, "30 derniers jours"));
                MaterialCardView card = Ui.card(c);
                LinearLayout in = Ui.inner(card);
                in.addView(Ui.legend(c, new String[]{"Téléchargements", "Nouvelles installations"},
                    new int[]{Ui.ACCENT, Ui.BLUE}));
                String[] labels = new String[days.length()];
                float[] dl = new float[days.length()];
                float[] inst = new float[days.length()];
                for (int i = 0; i < days.length(); i++) {
                    JSONObject o = days.optJSONObject(i);
                    labels[i] = Fmt.shortDay(o.optString("day"));
                    dl[i] = o.optLong("downloads");
                    inst[i] = o.optLong("installs");
                }
                LineChartView chart = new LineChartView(c);
                List<LineChartView.Series> list = new ArrayList<>();
                list.add(new LineChartView.Series("Téléch.", dl, Ui.ACCENT));
                list.add(new LineChartView.Series("Install.", inst, Ui.BLUE));
                chart.setData(labels, list, "");
                in.addView(chart);
                in.addView(Ui.text(c, "Touchez la courbe pour voir les chiffres d'un jour.", 11.5f, Ui.DIM, false));
                content.addView(card);
            }
        }

        content.addView(Ui.section(c, "Téléchargements"));
        content.addView(Ui.grid2(c,
            Ui.kpi(c, Fmt.n(n("downloads")), "Au total", null, Ui.ACCENT),
            Ui.kpi(c, Fmt.n(n("downloads7d")), "Sur 7 jours",
                stats.has("downloadsLight7d") ? "dont " + Fmt.n(n("downloadsLight7d")) + " version légère" : null, Ui.ACCENT)
        ));

        // 4.9.8 : parcours sur 30 jours, du téléchargement au paiement.
        JSONObject funnel = stats.optJSONObject("funnel30d");
        if (funnel != null) {
            content.addView(Ui.section(c, "Du téléchargement au paiement (30 jours)"));
            MaterialCardView card = Ui.card(c);
            LinearLayout in = Ui.inner(card);
            long fd = funnel.optLong("downloads"), fi = funnel.optLong("installs");
            long fu = funnel.optLong("usedAfterDay1"), fp = funnel.optLong("paid");
            long max = Math.max(1, Math.max(fd, fi));
            in.addView(Ui.barRow(c, "Téléchargements", fd, max, Ui.ACCENT));
            in.addView(Ui.barRow(c, "Installations (essai commencé)", fi, max, Ui.BLUE));
            in.addView(Ui.barRow(c, "Revenus après le 1er jour", fu, max, Ui.GREEN));
            in.addView(Ui.barRow(c, "Ont payé", fp, max, Ui.PURPLE));
            in.addView(Ui.text(c, "Conversion essai → paiement : " + Fmt.pct(fp, fi)
                + " · installations / téléchargements : " + Fmt.pct(fi, fd), 12, Ui.DIM, false));
            content.addView(card);
        }

        content.addView(Ui.section(c, "Appareils"));
        long devices = n("devices");
        content.addView(Ui.grid2(c,
            tap(Ui.kpi(c, Fmt.n(devices), "Appareils enregistrés", "+" + Fmt.n(n("newDevices7d")) + " en 7 jours · voir la liste ›", Ui.GREEN), "all"),
            tap(Ui.kpi(c, Fmt.n(n("activeToday")), "Actifs aujourd'hui", "sur 7 jours : " + Fmt.n(n("active7d")) + " ›", Ui.GREEN), "active"),
            tap(Ui.kpi(c, Fmt.n(n("newDevices7d")), "Nouvelles installations", "7 derniers jours ›", Ui.GREEN), "new"),
            Ui.kpi(c, Fmt.n(n("stillInstalled")), "Encore installée", "signe de vie < 3 jours", Ui.GREEN),
            tap(Ui.kpi(c, Fmt.n(n("silent")), "Silencieux", "3 à 7 jours ›", Ui.ACCENT), "silent"),
            tap(Ui.kpi(c, Fmt.n(n("probablyUninstalled")), "Probablement désinstallée", "plus de 7 jours ›", Ui.RED), "gone"),
            tap(Ui.kpi(c, Fmt.n(n("trackedDaily")), "Suivis chaque jour", "les autres : sans suivi quotidien ›", Ui.BLUE), "untracked")
        ));
        content.addView(Ui.text(c, "Touchez un chiffre marqué › pour voir la liste des appareils.", 11.5f, Ui.DIM, false));

        content.addView(Ui.section(c, "Abonnements"));
        content.addView(Ui.grid2(c,
            tap(Ui.kpi(c, Fmt.n(n("subscribed")), "Abonnés", "voir la liste ›", Ui.GREEN), "subscribed"),
            tap(Ui.kpi(c, Fmt.n(n("inTrial")), "En essai", "voir la liste ›", Ui.BLUE), "trial"),
            tap(Ui.kpi(c, Fmt.n(n("trialOver")), "Essai terminé", "jamais abonnés ›", Ui.ACCENT), "trialOver"),
            tap(Ui.kpi(c, Fmt.n(n("subExpired")), "Abonnement expiré", "non renouvelé ›", Ui.RED), "expired"),
            Ui.kpi(c, Fmt.n(n("payments")), "Paiements", null, Ui.PURPLE),
            Ui.kpi(c, Fmt.fcfa(n("revenue")), "Revenus", "paiements réussis", Ui.PURPLE)
        ));

        // Versions en circulation.
        JSONArray versions = stats.optJSONArray("versions");
        if (versions != null && versions.length() > 0) {
            content.addView(Ui.section(c, "Versions (7 jours)"));
            MaterialCardView card = Ui.card(c);
            LinearLayout in = Ui.inner(card);
            long max = 0;
            for (int i = 0; i < versions.length(); i++) max = Math.max(max, versions.optJSONObject(i).optLong("n"));
            for (int i = 0; i < versions.length(); i++) {
                JSONObject o = versions.optJSONObject(i);
                in.addView(Ui.barRow(c, "Version " + o.optString("version"), o.optLong("n"), max, Ui.BLUE));
            }
            content.addView(card);
        }

        // Protection des contenus.
        JSONObject access = stats.optJSONObject("contentAccess7d");
        if (access != null) {
            long with = access.optLong("withToken"), without = access.optLong("without");
            content.addView(Ui.section(c, "Protection des contenus"));
            View tile = Ui.kpi(c, Fmt.pct(with, with + without), "Demandes avec jeton (7 j)",
                Fmt.n(with) + " avec, " + Fmt.n(without) + " sans · mode « " + access.optString("mode") + " »",
                with + without > 0 && with * 100 / Math.max(1, with + without) >= 95 ? Ui.GREEN : Ui.ACCENT);
            content.addView(tile);

            // 4.9.8 : activer / désactiver la protection (retour en arrière en un geste).
            boolean on = "on".equals(access.optString("mode"));
            com.google.android.material.button.MaterialButton toggle =
                new com.google.android.material.button.MaterialButton(c);
            toggle.setAllCaps(false);
            toggle.setText(on ? "Désactiver la protection (mode observation)" : "Activer la protection (refuser sans jeton)");
            toggle.setOnClickListener(v -> new com.google.android.material.dialog.MaterialAlertDialogBuilder(c)
                .setTitle(on ? "Désactiver la protection ?" : "Activer la protection ?")
                .setMessage(on
                    ? "Les contenus seront de nouveau servis à tous, avec ou sans jeton (les demandes restent comptées). À utiliser en cas de problème."
                    : "Les contenus (chaînes, extensions, jeux) ne seront plus servis sans jeton valide. Les versions antérieures à 4.9.3 verront « téléchargez la dernière version ».")
                .setPositiveButton(on ? "Désactiver" : "Activer", (d, w) -> setGating(on ? "log" : "on"))
                .setNegativeButton("Annuler", null)
                .show());
            content.addView(toggle);
        }
    }

    private void setGating(String mode) {
        Api.post(requireContext(), "/admin/content-gating", "{\"mode\":\"" + mode + "\"}", new Api.Callback() {
            @Override
            public void ok(byte[] body) {
                if (!isAdded()) return;
                android.widget.Toast.makeText(requireContext(),
                    "on".equals(mode) ? "Protection activée." : "Protection désactivée (mode observation).",
                    android.widget.Toast.LENGTH_LONG).show();
                refresh();
            }

            @Override
            public void fail(int status, String message) {
                if (!isAdded()) return;
                android.widget.Toast.makeText(requireContext(),
                    status == 404 ? "Serveur pas encore à jour." : message, android.widget.Toast.LENGTH_LONG).show();
            }
        });
    }
}
