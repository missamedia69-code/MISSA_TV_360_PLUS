package com.missatv.admin;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

/**
 * Liste des appareils (2.2) : code, modèle, Android, pays, version de l'appli, dates, état de
 * l'abonnement. Filtres (abonnés, essai, bloqués, sans nouvelles, pas à jour) et recherche
 * par code ou modèle ; 50 par page. Toucher un appareil : copier le code, offrir des jours.
 */
public class DevicesFragment extends BaseFragment {

    static final String ARG_FILTER = "filter";

    private static final String[][] FILTERS = {
        {"all", "Tous"}, {"subscribed", "Abonnés"}, {"trial", "En essai"}, {"blocked", "Bloqués"},
        {"gone", "Sans nouvelles"}, {"outdated", "Pas à jour"},
    };

    private String filter = "all";
    private String query = "";
    private final List<JSONObject> items = new ArrayList<>();
    private long total = 0;
    private boolean loadingMore = false;

    static DevicesFragment newInstance(String filter) {
        DevicesFragment f = new DevicesFragment();
        Bundle b = new Bundle();
        b.putString(ARG_FILTER, filter);
        f.setArguments(b);
        return f;
    }

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        if (getArguments() != null) filter = getArguments().getString(ARG_FILTER, "all");
    }

    @Override
    protected void load() {
        fetch(0);
    }

    private void fetch(int offset) {
        String path;
        try {
            path = "/admin/devices?filter=" + filter + "&offset=" + offset
                + (query.isEmpty() ? "" : "&q=" + URLEncoder.encode(query, "UTF-8"));
        } catch (Exception e) {
            path = "/admin/devices?filter=" + filter + "&offset=" + offset;
        }
        Api.get(requireContext(), path, new Api.Callback() {
            @Override
            public void ok(byte[] body) {
                loadingMore = false;
                if (!isAdded()) return;
                try {
                    JSONObject o = new JSONObject(Api.text(body));
                    if (offset == 0) items.clear();
                    JSONArray list = o.optJSONArray("items");
                    if (list != null) for (int i = 0; i < list.length(); i++) items.add(list.optJSONObject(i));
                    total = o.optLong("total");
                } catch (Exception e) {
                    showError(0, "Réponse illisible du serveur.");
                    return;
                }
                done();
                render();
            }

            @Override
            public void fail(int status, String message) {
                loadingMore = false;
                if (status == 404) message = "Le serveur n'a pas encore cette fonction : publiez la mise à jour du site.";
                showError(status, message);
            }
        });
    }

    private TextView chip(Context c, String label, boolean on, Runnable click) {
        TextView t = Ui.pill(c, label, on ? Ui.ACCENT : Ui.SURFACE_HIGH, on ? 0xFF1A1400 : Ui.TEXT);
        t.setTextSize(13);
        t.setPadding(Ui.dp(c, 14), Ui.dp(c, 8), Ui.dp(c, 14), Ui.dp(c, 8));
        t.setOnClickListener(v -> click.run());
        return t;
    }

    private void render() {
        if (!isAdded()) return;
        Context c = requireContext();
        content.removeAllViews();

        // Filtres.
        HorizontalScrollView scroll = new HorizontalScrollView(c);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = Ui.horizontal(c);
        chips.setPadding(0, Ui.dp(c, 8), 0, Ui.dp(c, 6));
        for (String[] f : FILTERS) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Ui.dp(c, 8);
            chips.addView(chip(c, f[1], f[0].equals(filter), () -> { filter = f[0]; refresh(); }), lp);
        }
        scroll.addView(chips);
        content.addView(scroll);

        // Recherche.
        EditText search = new EditText(c);
        search.setSingleLine();
        search.setText(query);
        search.setHint("Rechercher un code (MISSA-…) ou un modèle");
        search.setHintTextColor(Ui.DIM);
        search.setTextColor(Ui.TEXT);
        search.setInputType(InputType.TYPE_CLASS_TEXT);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.setOnEditorActionListener((v, actionId, e) -> {
            query = v.getText().toString().trim();
            refresh();
            return true;
        });
        content.addView(search);

        TextView count = Ui.text(c, Fmt.n(total) + " appareil(s)" + (items.size() < total ? " · " + items.size() + " affichés" : ""),
            12.5f, Ui.DIM, false);
        count.setPadding(0, Ui.dp(c, 6), 0, Ui.dp(c, 4));
        content.addView(count);
        setSubtitle(Fmt.n(total) + " appareil(s)");

        if (items.isEmpty()) {
            content.addView(Ui.message(c, "Aucun appareil."));
            return;
        }
        long now = System.currentTimeMillis();
        for (JSONObject d : items) content.addView(deviceCard(c, d, now));

        if (items.size() < total) {
            MaterialButton more = new MaterialButton(c, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
            more.setText(loadingMore ? "Chargement…" : "Voir plus");
            more.setAllCaps(false);
            more.setOnClickListener(v -> {
                if (loadingMore) return;
                loadingMore = true;
                more.setText("Chargement…");
                fetch(items.size());
            });
            content.addView(more);
        }
    }

    private static String stateLabel(String s) {
        switch (s) {
            case "subscribed": return "Abonné";
            case "grace": return "Délai de grâce";
            case "trial": return "Essai";
            default: return "Bloqué";
        }
    }

    private static int stateColor(String s) {
        switch (s) {
            case "subscribed": return Ui.GREEN;
            case "grace": return Ui.ACCENT;
            case "trial": return Ui.BLUE;
            default: return Ui.RED;
        }
    }

    private MaterialCardView deviceCard(Context c, JSONObject d, long now) {
        MaterialCardView card = Ui.card(c);
        LinearLayout in = Ui.inner(card);
        String state = d.optString("state");

        LinearLayout head = Ui.horizontal(c);
        TextView code = Ui.text(c, d.optString("code"), 15.5f, Ui.TEXT, true);
        head.addView(code, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(Ui.pill(c, stateLabel(state), Ui.alpha(stateColor(state), 60), stateColor(state)));
        in.addView(head);

        StringBuilder device = new StringBuilder();
        String model = d.optString("model");
        device.append(model.isEmpty() ? "Modèle inconnu" : model);
        if (!d.optString("android").isEmpty()) device.append(" · Android ").append(d.optString("android"));
        String country = d.optString("country");
        if (!country.isEmpty()) device.append(" · ").append(Fmt.flag(country)).append(" ").append(Fmt.country(country));
        TextView dv = Ui.text(c, device.toString(), 13.5f, Ui.TEXT, false);
        dv.setPadding(0, Ui.dp(c, 6), 0, 0);
        in.addView(dv);

        String version = d.optString("version");
        StringBuilder meta = new StringBuilder(version.isEmpty() ? "Version inconnue" : "Version " + version);
        meta.append(" · installée ").append(Fmt.ago(d.optLong("firstSeen"), now));
        meta.append(" · vue ").append(Fmt.ago(d.optLong("lastSeen"), now));
        boolean gone = now - d.optLong("lastSeen") > 7L * 24 * 3600 * 1000;
        TextView mt = Ui.text(c, meta.toString(), 12.5f, gone ? Ui.RED : Ui.DIM, false);
        mt.setPadding(0, Ui.dp(c, 3), 0, 0);
        in.addView(mt);

        long expires = d.optLong("expiresAt");
        if (expires > 0) {
            StringBuilder sub = new StringBuilder(expires > now ? "Abonné jusqu'au " : "Abonnement terminé le ");
            sub.append(Fmt.dateTime(expires));
            int linked = d.optInt("linked");
            if (linked > 1) sub.append(" · ").append(linked).append(" appareils");
            if (!d.optString("ownerCode").isEmpty()) sub.append(" · payé par ").append(d.optString("ownerCode"));
            TextView st = Ui.text(c, sub.toString(), 12.5f, expires > now ? Ui.GREEN : Ui.DIM, false);
            st.setPadding(0, Ui.dp(c, 3), 0, 0);
            in.addView(st);
        }

        card.setOnClickListener(v -> actions(d));
        return card;
    }

    private void actions(JSONObject d) {
        Context c = requireContext();
        String code = d.optString("code");
        String[] options = {"Copier le code", "Offrir des jours"};
        new MaterialAlertDialogBuilder(c)
            .setTitle(code)
            .setItems(options, (dialog, which) -> {
                if (which == 0) {
                    ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("code", code));
                    Toast.makeText(c, "Code copié.", Toast.LENGTH_SHORT).show();
                } else {
                    askDays(code);
                }
            })
            .show();
    }

    private void askDays(String code) {
        Context c = requireContext();
        EditText days = new EditText(c);
        days.setInputType(InputType.TYPE_CLASS_NUMBER);
        days.setHint("Nombre de jours (ex. 30)");
        days.setGravity(Gravity.CENTER);
        LinearLayout box = Ui.vertical(c);
        int p = Ui.dp(c, 20);
        box.setPadding(p, Ui.dp(c, 8), p, 0);
        box.addView(days);
        new MaterialAlertDialogBuilder(c)
            .setTitle("Offrir des jours à " + code)
            .setView(box)
            .setPositiveButton("Offrir", (dialog, w) -> {
                int n;
                try {
                    n = Integer.parseInt(days.getText().toString().trim());
                } catch (Exception e) {
                    n = 0;
                }
                if (n <= 0 || n > 3660) {
                    Toast.makeText(c, "Entre 1 et 3660 jours.", Toast.LENGTH_SHORT).show();
                    return;
                }
                grant(code, n);
            })
            .setNegativeButton("Annuler", null)
            .show();
    }

    private void grant(String code, int days) {
        String json = "{\"code\":" + JSONObject.quote(code) + ",\"days\":" + days + "}";
        Api.post(requireContext(), "/admin/grant", json, new Api.Callback() {
            @Override
            public void ok(byte[] body) {
                if (!isAdded()) return;
                Toast.makeText(requireContext(), days + " jour(s) offerts à " + code + ".", Toast.LENGTH_LONG).show();
                refresh();
            }

            @Override
            public void fail(int status, String message) {
                if (!isAdded()) return;
                Toast.makeText(requireContext(), status == 404 ? "Code inconnu." : message, Toast.LENGTH_LONG).show();
            }
        });
    }
}
