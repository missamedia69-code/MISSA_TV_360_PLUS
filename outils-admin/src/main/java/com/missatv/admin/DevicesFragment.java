package com.missatv.admin;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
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
 * l'abonnement. Catégories avec leur nombre (4.9.8) et recherche par code ou modèle ; 50 par
 * page. Toucher un appareil : fiche, copier le code, offrir des jours, bloquer / débloquer.
 * 2.5 : client payeur (nom, e-mail, téléphone saisis sur la page SebPay), recherche par nom,
 * numéro ou e-mail, et contact par WhatsApp, appel ou e-mail.
 */
public class DevicesFragment extends BaseFragment {

    static final String ARG_FILTER = "filter";

    /**
     * 4.9.8 : catégories claires (serveur : /admin/device-groups et DEVICE_GROUPS), chacune
     * avec son nombre d'appareils. « Dernier signe de vie » = ouverture de l'appli ou signal
     * quotidien en arrière-plan (versions 4.9.2 et plus).
     */
    private static final String[][] FILTERS = {
        {"all", "Tous"},
        {"active", "Actifs aujourd'hui"},
        {"new", "Nouvelles installations (7 j)"},
        {"trial", "En essai"},
        {"trialOver", "Essai terminé sans payer"},
        {"subscribed", "Abonnés"},
        {"expiring", "Expirent sous 7 jours"},
        {"expired", "Abonnement expiré"},
        {"silent", "Silencieux (3 à 7 j)"},
        {"gone", "Désinstallés probables (7 j +)"},
        {"untracked", "Sans suivi quotidien"},
        {"banned", "Bloqués par vous"},
        {"outdated", "Pas à jour"},
    };

    /** Nombre d'appareils par catégorie (null tant que le serveur n'a pas répondu). */
    private JSONObject groupCounts = null;
    private long groupTotal = -1;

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
        Api.get(requireContext(), "/admin/device-groups", new Api.Callback() {
            @Override
            public void ok(byte[] body) {
                if (!isAdded()) return;
                try {
                    JSONObject o = new JSONObject(Api.text(body));
                    groupCounts = o.optJSONObject("groups");
                    groupTotal = o.optLong("total", -1);
                } catch (Exception ignored) {
                    groupCounts = null;
                }
                if (!items.isEmpty() || total == 0) render();
            }

            @Override
            public void fail(int status, String message) {
                // Serveur pas encore à jour : les catégories s'affichent sans leur nombre.
            }
        });
    }

    private String filterLabel(String[] f) {
        long n = -1;
        if ("all".equals(f[0])) n = groupTotal;
        else if (groupCounts != null && groupCounts.has(f[0])) n = groupCounts.optLong(f[0]);
        return n >= 0 ? f[1] + " · " + Fmt.n(n) : f[1];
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
            chips.addView(chip(c, filterLabel(f), f[0].equals(filter), () -> { filter = f[0]; refresh(); }), lp);
        }
        scroll.addView(chips);
        content.addView(scroll);

        // Recherche.
        EditText search = new EditText(c);
        search.setSingleLine();
        search.setText(query);
        search.setHint("Code (MISSA-…), modèle, nom, numéro ou e-mail du client");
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
            case "banned": return "Bloqué par vous";
            default: return "Essai fini / expiré";
        }
    }

    private static int stateColor(String s) {
        switch (s) {
            case "subscribed": return Ui.GREEN;
            case "grace": return Ui.ACCENT;
            case "trial": return Ui.BLUE;
            case "banned": return Ui.RED;
            default: return Ui.DIM;
        }
    }

    private MaterialCardView deviceCard(Context c, JSONObject d, long now) {
        MaterialCardView card = Ui.card(c);
        LinearLayout in = Ui.inner(card);
        String state = d.optBoolean("banned") ? "banned" : d.optString("state");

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
        if (d.has("tracked") && !d.optBoolean("tracked")) meta.append(" · sans suivi quotidien");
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

        JSONObject cust = d.optJSONObject("customer");
        if (cust != null) {
            StringBuilder who = new StringBuilder("👤 ");
            String name = cust.optString("name");
            who.append(name.isEmpty() ? "Client" : name);
            if (!cust.optString("phone").isEmpty()) who.append(" · ").append(cust.optString("phone"));
            if (!cust.optString("email").isEmpty()) who.append(" · ").append(cust.optString("email"));
            TextView cu = Ui.text(c, who.toString(), 13f, Ui.TEXT, false);
            cu.setPadding(0, Ui.dp(c, 4), 0, 0);
            in.addView(cu);
        }

        card.setOnClickListener(v -> actions(d));
        return card;
    }

    private void actions(JSONObject d) {
        Context c = requireContext();
        String code = d.optString("code");
        boolean banned = d.optBoolean("banned");
        JSONObject cust = d.optJSONObject("customer");
        String phone = cust == null ? "" : cust.optString("phone");
        String email = cust == null ? "" : cust.optString("email");
        List<String> options = new ArrayList<>();
        options.add("Fiche de l'appareil");
        options.add("Copier le code");
        options.add("Offrir des jours");
        options.add(banned ? "Débloquer cet appareil" : "Bloquer cet appareil");
        if (!phone.isEmpty()) {
            options.add("Écrire sur WhatsApp (" + phone + ")");
            options.add("Appeler le " + phone);
        }
        if (!email.isEmpty()) options.add("Envoyer un e-mail (" + email + ")");
        new MaterialAlertDialogBuilder(c)
            .setTitle(code)
            .setItems(options.toArray(new String[0]), (dialog, which) -> {
                String choice = options.get(which);
                if (choice.startsWith("Écrire sur WhatsApp")) {
                    open(new Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + intlDigits(phone))));
                } else if (choice.startsWith("Appeler")) {
                    open(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:+" + intlDigits(phone))));
                } else if (choice.startsWith("Envoyer un e-mail")) {
                    Intent i = new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + email));
                    i.putExtra(Intent.EXTRA_SUBJECT, "MISSA TV 360 PLUS — votre abonnement (" + code + ")");
                    open(i);
                } else if (which == 0) {
                    showDetails(d);
                } else if (which == 1) {
                    ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("code", code));
                    Toast.makeText(c, "Code copié.", Toast.LENGTH_SHORT).show();
                } else if (which == 2) {
                    askDays(code);
                } else {
                    confirmBan(code, !banned);
                }
            })
            .show();
    }

    /** Numéro au format international, sans « + » ; 9 chiffres locaux : Cameroun (237). */
    private static String intlDigits(String phone) {
        String digits = phone.replaceAll("[^0-9]", "");
        if (digits.startsWith("00")) digits = digits.substring(2);
        if (digits.length() == 9) digits = "237" + digits;
        return digits;
    }

    private void open(Intent i) {
        try {
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(requireContext(), "Aucune application pour ouvrir ce contact.", Toast.LENGTH_SHORT).show();
        }
    }

    /** 4.9.8 : tout ce que le serveur sait de l'appareil, sur un écran. */
    private void showDetails(JSONObject d) {
        Context c = requireContext();
        long now = System.currentTimeMillis();
        long first = d.optLong("firstSeen");
        long lastOpen = d.optLong("lastOpen");
        long last = d.optLong("lastSeen");
        long expires = d.optLong("expiresAt");
        String state = d.optBoolean("banned") ? "banned" : d.optString("state");
        StringBuilder t = new StringBuilder();
        t.append("État : ").append(stateLabel(state)).append('\n');
        t.append("Modèle : ").append(d.optString("model").isEmpty() ? "inconnu" : d.optString("model")).append('\n');
        if (!d.optString("android").isEmpty()) t.append("Android : ").append(d.optString("android")).append('\n');
        if (!d.optString("country").isEmpty()) t.append("Pays : ").append(Fmt.flag(d.optString("country"))).append(' ').append(Fmt.country(d.optString("country"))).append('\n');
        t.append("Version de l'appli : ").append(d.optString("version").isEmpty() ? "inconnue" : d.optString("version")).append("\n\n");
        t.append("Installée : ").append(Fmt.dateTime(first)).append(" (").append(Fmt.ago(first, now)).append(")\n");
        long trialEnd = d.optLong("trialEndsAt", first + 24L * 3600 * 1000);
        t.append(trialEnd > now ? "Fin de l'essai : " : "Essai terminé le ").append(Fmt.dateTime(trialEnd)).append('\n');
        if (expires > 0) t.append(expires > now ? "Abonné jusqu'au " : "Abonnement terminé le ").append(Fmt.dateTime(expires)).append('\n');
        if (!d.optString("ownerCode").isEmpty()) t.append("Abonnement payé par : ").append(d.optString("ownerCode")).append('\n');
        if (d.optInt("linked") > 1) t.append("Appareils sur cet abonnement : ").append(d.optInt("linked")).append('\n');
        JSONObject cust = d.optJSONObject("customer");
        if (cust != null) {
            t.append("\nClient (page de paiement SebPay)\n");
            if (!cust.optString("name").isEmpty()) t.append("Nom : ").append(cust.optString("name")).append('\n');
            if (!cust.optString("phone").isEmpty()) t.append("Téléphone : ").append(cust.optString("phone")).append('\n');
            if (!cust.optString("email").isEmpty()) t.append("E-mail : ").append(cust.optString("email")).append('\n');
            if (cust.optLong("at") > 0) t.append("Dernier paiement : ").append(Fmt.dateTime(cust.optLong("at"))).append('\n');
        }
        t.append('\n');
        if (lastOpen > 0) t.append("Dernière ouverture : ").append(Fmt.ago(lastOpen, now)).append('\n');
        t.append("Dernier signe de vie : ").append(Fmt.ago(last, now)).append('\n');
        boolean tracked = !d.has("tracked") || d.optBoolean("tracked");
        if (!tracked) t.append("Pas de signal quotidien (version antérieure à 4.9.2) : « désinstallée » est moins sûr.\n");
        else if (now - last > 7L * 24 * 3600 * 1000) t.append("Aucun signe depuis plus de 7 jours : très probablement désinstallée.\n");
        else if (now - last > 3L * 24 * 3600 * 1000) t.append("Silencieux depuis plus de 3 jours (éteint, hors ligne ou désinstallé).\n");
        new MaterialAlertDialogBuilder(c)
            .setTitle(d.optString("code"))
            .setMessage(t.toString())
            .setPositiveButton("Fermer", null)
            .show();
    }

    /** 4.9.8 : bloquer / débloquer, après confirmation. */
    private void confirmBan(String code, boolean ban) {
        Context c = requireContext();
        new MaterialAlertDialogBuilder(c)
            .setTitle(ban ? "Bloquer " + code + " ?" : "Débloquer " + code + " ?")
            .setMessage(ban
                ? "À sa prochaine connexion (au plus tard sous 12 h), l'application affichera : « Vous avez été bloqué car vous n'avez pas d'accès valide. Contactez le support si vous pensez qu'il s'agit d'une erreur. » Elle ne recevra plus de contenus. Vous pouvez débloquer à tout moment."
                : "L'appareil retrouvera son accès normal (essai ou abonnement) à sa prochaine connexion.")
            .setPositiveButton(ban ? "Bloquer" : "Débloquer", (dialog, w) -> ban(code, ban))
            .setNegativeButton("Annuler", null)
            .show();
    }

    private void ban(String code, boolean ban) {
        String json = "{\"code\":" + JSONObject.quote(code) + ",\"banned\":" + ban + "}";
        Api.post(requireContext(), "/admin/ban", json, new Api.Callback() {
            @Override
            public void ok(byte[] body) {
                if (!isAdded()) return;
                Toast.makeText(requireContext(), ban ? code + " est bloqué." : code + " est débloqué.", Toast.LENGTH_LONG).show();
                refresh();
            }

            @Override
            public void fail(int status, String message) {
                if (!isAdded()) return;
                Toast.makeText(requireContext(), status == 404 ? "Code inconnu, ou serveur pas encore à jour." : message, Toast.LENGTH_LONG).show();
            }
        });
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
