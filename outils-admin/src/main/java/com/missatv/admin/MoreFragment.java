package com.missatv.admin;

import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.InputType;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Outils : rappel de mise à jour, annonce dans l'appli, jours offerts, appareils, déconnexion. */
public class MoreFragment extends BaseFragment {

    private JSONObject announcements;

    @Override
    protected void load() {
        Api.get(requireContext(), "/admin/announcements", new Api.Callback() {
            @Override
            public void ok(byte[] body) {
                if (!isAdded()) return;
                try {
                    announcements = new JSONObject(Api.text(body));
                } catch (Exception e) {
                    announcements = null;
                }
                done();
                render();
            }

            @Override
            public void fail(int status, String message) {
                if (status == 403) {
                    showError(status, message);
                    return;
                }
                announcements = null;
                done();
                render();
            }
        });
    }

    private TextInputEditText field(Context c, LinearLayout parent, String hint, int inputType, int lines) {
        TextInputLayout layout = new TextInputLayout(c, null,
            com.google.android.material.R.attr.textInputOutlinedStyle);
        layout.setHint(hint);
        TextInputEditText edit = new TextInputEditText(layout.getContext());
        edit.setInputType(inputType);
        if (lines > 1) {
            edit.setMinLines(lines);
            edit.setGravity(android.view.Gravity.TOP);
        }
        layout.addView(edit);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(c, 8);
        parent.addView(layout, lp);
        return edit;
    }

    private MaterialButton button(Context c, LinearLayout parent, String label, boolean outlined) {
        MaterialButton b = outlined
            ? new MaterialButton(c, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
            : new MaterialButton(c);
        b.setText(label);
        b.setAllCaps(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(c, 10);
        parent.addView(b, lp);
        return b;
    }

    private static String text(TextInputEditText e) {
        return e.getText() == null ? "" : e.getText().toString().trim();
    }

    private void render() {
        if (!isAdded()) return;
        Context c = requireContext();
        content.removeAllViews();
        setSubtitle("Outils d'administration");

        // --- Rappel de mise à jour (2.2) ---
        content.addView(Ui.section(c, "Rappel de mise à jour"));
        MaterialCardView updCard = Ui.card(c);
        LinearLayout upd = Ui.inner(updCard);
        upd.addView(Ui.text(c, "Chargement…", 13, Ui.DIM, false));
        content.addView(updCard);
        loadUpdateReminder(upd);

        // --- Annonce dans l'appli ---
        content.addView(Ui.section(c, "Annonce dans l'appli"));
        MaterialCardView annCard = Ui.card(c);
        LinearLayout ann = Ui.inner(annCard);
        JSONObject active = null;
        JSONArray list = announcements == null ? null : announcements.optJSONArray("announcements");
        if (list != null) {
            long now = announcements.optLong("now", System.currentTimeMillis());
            for (int i = 0; i < list.length(); i++) {
                JSONObject a = list.optJSONObject(i);
                boolean ended = !a.isNull("ends_at") && a.optLong("ends_at") > 0 && a.optLong("ends_at") < now;
                if (a.optInt("active") == 1 && !ended) {
                    active = a;
                    break;
                }
            }
        }
        if (active != null) {
            LinearLayout pillRow = Ui.horizontal(c);
            pillRow.addView(Ui.pill(c, "En ligne", Ui.alpha(Ui.GREEN, 50), Ui.GREEN));
            ann.addView(pillRow);
            TextView t = Ui.text(c, active.optString("title"), 15.5f, Ui.TEXT, true);
            t.setPadding(0, Ui.dp(c, 8), 0, Ui.dp(c, 2));
            ann.addView(t);
            ann.addView(Ui.text(c, active.optString("message"), 13.5f, Ui.TEXT, false));
            String until = active.isNull("ends_at") || active.optLong("ends_at") <= 0
                ? "sans date de fin" : "jusqu'au " + Fmt.dateTime(active.optLong("ends_at"));
            ann.addView(Ui.text(c, "Publiée le " + Fmt.dateTime(active.optLong("at")) + " · " + until, 12, Ui.DIM, false));
            MaterialButton stop = button(c, ann, "Arrêter l'annonce", true);
            stop.setOnClickListener(v -> confirm("Arrêter l'annonce ?", "Elle ne s'affichera plus dans l'appli.",
                () -> post("/admin/announcements", "{\"action\":\"stop\"}", "Annonce arrêtée.")));
        } else {
            ann.addView(Ui.text(c, "Aucune annonce en ligne. Une annonce s'affiche à l'ouverture de l'appli "
                + "(nouveautés, promotion, maintenance…).", 13, Ui.DIM, false));
        }
        TextInputEditText title = field(c, ann, "Titre (80 caractères)", InputType.TYPE_CLASS_TEXT
            | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, 1);
        TextInputEditText message = field(c, ann, "Message", InputType.TYPE_CLASS_TEXT
            | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, 3);
        TextInputEditText link = field(c, ann, "Lien (facultatif, https://…)", InputType.TYPE_CLASS_TEXT
            | InputType.TYPE_TEXT_VARIATION_URI, 1);
        TextInputEditText days = field(c, ann, "Durée en jours (vide = sans fin)", InputType.TYPE_CLASS_NUMBER, 1);
        MaterialButton publish = button(c, ann, active != null ? "Remplacer l'annonce" : "Publier l'annonce", false);
        publish.setOnClickListener(v -> {
            try {
                JSONObject body = new JSONObject();
                body.put("title", text(title));
                body.put("message", text(message));
                if (!text(link).isEmpty()) body.put("link", text(link));
                if (!text(days).isEmpty()) body.put("days", Integer.parseInt(text(days)));
                if (text(title).isEmpty() || text(message).length() < 3) {
                    Toast.makeText(c, "Donnez un titre et un message.", Toast.LENGTH_SHORT).show();
                    return;
                }
                confirm("Publier cette annonce ?", "Tous les utilisateurs la verront à l'ouverture de l'appli.",
                    () -> post("/admin/announcements", body.toString(), "Annonce publiée."));
            } catch (Exception e) {
                Toast.makeText(c, "Vérifiez la durée.", Toast.LENGTH_SHORT).show();
            }
        });
        content.addView(annCard);

        // --- Jours offerts ---
        content.addView(Ui.section(c, "Offrir des jours"));
        MaterialCardView grantCard = Ui.card(c);
        LinearLayout grant = Ui.inner(grantCard);
        grant.addView(Ui.text(c, "Prolonge l'abonnement d'un appareil (code affiché dans l'appli : MISSA-XXXXXX).",
            13, Ui.DIM, false));
        TextInputEditText code = field(c, grant, "Code de l'appareil", InputType.TYPE_CLASS_TEXT
            | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS, 1);
        TextInputEditText grantDays = field(c, grant, "Nombre de jours", InputType.TYPE_CLASS_NUMBER, 1);
        MaterialButton give = button(c, grant, "Offrir", false);
        give.setOnClickListener(v -> {
            String cd = text(code);
            int d;
            try {
                d = Integer.parseInt(text(grantDays));
            } catch (Exception e) {
                d = 0;
            }
            if (cd.isEmpty() || d <= 0 || d > 3660) {
                Toast.makeText(c, "Code et nombre de jours (1 à 3660) nécessaires.", Toast.LENGTH_SHORT).show();
                return;
            }
            final int nd = d;
            confirm("Offrir " + nd + " jour(s) ?", "Appareil " + cd, () -> grant(cd, nd));
        });
        content.addView(grantCard);

        // --- Export ---
        content.addView(Ui.section(c, "Appareils"));
        MaterialCardView exportCard = Ui.card(c);
        LinearLayout export = Ui.inner(exportCard);
        export.addView(Ui.text(c, "Liste de tous les appareils (code, modèle, dates, état d'abonnement), "
            + "enregistrée dans « Téléchargements ». S'ouvre avec Excel ou Google Sheets.", 13, Ui.DIM, false));
        MaterialButton seeList = button(c, export, "Voir la liste des appareils", false);
        seeList.setOnClickListener(v -> DevicesActivity.open(c, "all"));
        MaterialButton csv = button(c, export, "Exporter la liste (CSV)", true);
        csv.setOnClickListener(v -> exportCsv(csv));
        content.addView(exportCard);

        // --- Compte ---
        content.addView(Ui.section(c, "Compte"));
        MaterialCardView accCard = Ui.card(c);
        LinearLayout acc = Ui.inner(accCard);
        MaterialButton web = button(c, acc, "Ouvrir la page web d'administration", true);
        web.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://missatv.pages.dev/admin/")));
            } catch (Exception ignored) {
            }
        });
        MaterialButton logout = button(c, acc, "Se déconnecter", true);
        logout.setOnClickListener(v -> confirm("Se déconnecter ?", "Le mot de passe sera demandé à la prochaine ouverture.",
            () -> {
                Session.clear(c);
                startActivity(new Intent(c, LoginActivity.class));
                requireActivity().finish();
            }));
        acc.addView(Ui.text(c, "MISSA Admin " + versionName(c), 12, Ui.DIM, false));
        content.addView(accCard);
    }

    /**
     * Rappel de mise à jour : part des appareils sur la dernière version et bouton pour relancer
     * tout le monde (notification + fenêtre « Mise à jour » à la prochaine ouverture).
     */
    private void loadUpdateReminder(LinearLayout box) {
        Api.get(requireContext(), "/admin/update-reminder", new Api.Callback() {
            @Override
            public void ok(byte[] body) {
                if (!isAdded()) return;
                try {
                    renderUpdateReminder(box, new JSONObject(Api.text(body)));
                } catch (Exception e) {
                    box.removeAllViews();
                    box.addView(Ui.text(requireContext(), "Réponse illisible du serveur.", 13, Ui.DIM, false));
                }
            }

            @Override
            public void fail(int status, String message) {
                if (!isAdded()) return;
                box.removeAllViews();
                box.addView(Ui.text(requireContext(), status == 404
                    ? "Le serveur n'a pas encore cette fonction : publiez la mise à jour du site." : message,
                    13, Ui.DIM, false));
            }
        });
    }

    private void renderUpdateReminder(LinearLayout box, JSONObject o) {
        Context c = requireContext();
        box.removeAllViews();
        String latest = o.optString("latest");
        long total = o.optLong("total"), upToDate = o.optLong("upToDate");
        box.addView(Ui.text(c, latest.isEmpty() ? "Aucune version publiée." : "Dernière version : " + latest,
            15, Ui.TEXT, true));
        if (total > 0) {
            box.addView(Ui.barRow(c, "À jour (appareils actifs sur 7 jours)", upToDate, total, Ui.GREEN));
            box.addView(Ui.text(c, Fmt.n(total - upToDate) + " appareil(s) sur une ancienne version ("
                + Fmt.pct(total - upToDate, total) + ").", 12.5f, Ui.DIM, false));
        }
        JSONObject r = o.optJSONObject("reminder");
        if (r != null && r.optLong("at") > 0) {
            box.addView(Ui.text(c, (r.optBoolean("important") ? "Rappel important" : "Rappel") + " envoyé le "
                + Fmt.dateTime(r.optLong("at")) + ".", 12.5f, Ui.ACCENT, false));
        }
        box.addView(Ui.text(c, "Les appareils pas à jour reçoivent une notification au plus tous les 3 jours. "
            + "« Relancer » prévient tout le monde aujourd'hui et réaffiche la fenêtre « Mise à jour », même à "
            + "ceux qui avaient choisi « Ignorer ». « Important » la réaffiche à chaque ouverture jusqu'à la mise à jour.",
            12, Ui.DIM, false));
        MaterialButton outdated = button(c, box, "Voir les appareils pas à jour", true);
        outdated.setOnClickListener(v -> DevicesActivity.open(c, "outdated"));
        MaterialButton send = button(c, box, "Relancer le rappel", false);
        send.setOnClickListener(v -> confirm("Relancer le rappel ?",
            "Les appareils pas à jour recevront une notification lors de leur prochain signe de vie (dans les 24 h).",
            () -> post("/admin/update-reminder", "{\"action\":\"send\"}", "Rappel envoyé.")));
        MaterialButton important = button(c, box, "Rappel important", true);
        important.setOnClickListener(v -> confirm("Mise à jour importante ?",
            "La fenêtre « Mise à jour » s'affichera à chaque ouverture de l'appli tant qu'elle n'est pas faite.",
            () -> post("/admin/update-reminder", "{\"action\":\"send\",\"important\":true}", "Rappel important envoyé.")));
        if (r != null && r.optLong("at") > 0) {
            MaterialButton stop = button(c, box, "Arrêter le rappel", true);
            stop.setOnClickListener(v -> confirm("Arrêter le rappel ?", "Les rappels automatiques (tous les 3 jours) continuent.",
                () -> post("/admin/update-reminder", "{\"action\":\"stop\"}", "Rappel arrêté.")));
        }
    }

    private static String versionName(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    private void confirm(String title, String message, Runnable yes) {
        new MaterialAlertDialogBuilder(requireContext())
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("Oui", (d, w) -> yes.run())
            .setNegativeButton("Annuler", null)
            .show();
    }

    private void post(String path, String json, String okMessage) {
        Api.post(requireContext(), path, json, new Api.Callback() {
            @Override
            public void ok(byte[] body) {
                if (!isAdded()) return;
                Toast.makeText(requireContext(), okMessage, Toast.LENGTH_SHORT).show();
                refresh();
            }

            @Override
            public void fail(int status, String message) {
                if (!isAdded()) return;
                Toast.makeText(requireContext(), status == 400 ? "Données refusées (lien en https:// ?)." : message,
                    Toast.LENGTH_LONG).show();
            }
        });
    }

    private void grant(String code, int days) {
        String json = "{\"code\":" + JSONObject.quote(code) + ",\"days\":" + days + "}";
        Api.post(requireContext(), "/admin/grant", json, new Api.Callback() {
            @Override
            public void ok(byte[] body) {
                if (!isAdded()) return;
                String until = "";
                try {
                    JSONObject o = new JSONObject(Api.text(body));
                    if (o.optLong("expiresAt") > 0) until = " Abonné jusqu'au " + Fmt.dateTime(o.optLong("expiresAt")) + ".";
                } catch (Exception ignored) {
                }
                new MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Jours offerts")
                    .setMessage(days + " jour(s) offerts à " + code + "." + until)
                    .setPositiveButton("OK", null)
                    .show();
            }

            @Override
            public void fail(int status, String message) {
                if (!isAdded()) return;
                String m = status == 404 ? "Code inconnu : vérifiez-le dans l'appli de l'utilisateur."
                    : status == 400 ? "Code ou nombre de jours invalide." : message;
                Toast.makeText(requireContext(), m, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void exportCsv(MaterialButton button) {
        button.setEnabled(false);
        button.setText("Préparation…");
        Api.get(requireContext(), "/admin/devices.csv", new Api.Callback() {
            @Override
            public void ok(byte[] body) {
                if (!isAdded()) return;
                button.setEnabled(true);
                button.setText("Exporter la liste (CSV)");
                String name = "missatv-appareils-" + new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date()) + ".csv";
                try {
                    Uri uri = save(requireContext(), name, body);
                    new MaterialAlertDialogBuilder(requireContext())
                        .setTitle("Fichier enregistré")
                        .setMessage(name + " est dans « Téléchargements ».")
                        .setPositiveButton("Ouvrir", (d, w) -> open(uri))
                        .setNegativeButton("Fermer", null)
                        .show();
                } catch (Exception e) {
                    Toast.makeText(requireContext(), "Enregistrement impossible.", Toast.LENGTH_LONG).show();
                }
            }

            @Override
            public void fail(int status, String message) {
                if (!isAdded()) return;
                button.setEnabled(true);
                button.setText("Exporter la liste (CSV)");
                Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private static Uri save(Context c, String name, byte[] bytes) throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME, name);
            values.put(MediaStore.Downloads.MIME_TYPE, "text/csv");
            Uri uri = c.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri == null) throw new IllegalStateException("insert");
            try (OutputStream out = c.getContentResolver().openOutputStream(uri)) {
                if (out == null) throw new IllegalStateException("stream");
                out.write(bytes);
            }
            return uri;
        }
        File dir = c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (dir == null) throw new IllegalStateException("dir");
        File file = new File(dir, name);
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(bytes);
        }
        return null;
    }

    private void open(Uri uri) {
        if (uri == null) return;
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "text/csv");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, "Ouvrir avec"));
        } catch (Exception e) {
            Toast.makeText(requireContext(), "Aucune application pour ouvrir un fichier CSV.", Toast.LENGTH_LONG).show();
        }
    }
}
