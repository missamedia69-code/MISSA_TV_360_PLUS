package com.missatv.admin;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;

import org.json.JSONArray;
import org.json.JSONObject;

/** Demandes d'aide des utilisateurs (appli et site) : à traiter, ou toutes. */
public class TicketsFragment extends BaseFragment {

    private boolean showAll = false;
    private JSONObject data;

    @Override
    protected void load() {
        Api.get(requireContext(), "/admin/tickets" + (showAll ? "?status=all" : ""), new Api.Callback() {
            @Override
            public void ok(byte[] body) {
                if (!isAdded()) return;
                try {
                    data = new JSONObject(Api.text(body));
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

    private static String category(String c) {
        switch (c == null ? "" : c) {
            case "probleme": return "Problème";
            case "paiement": return "Paiement";
            case "contenu": return "Contenu";
            case "suggestion": return "Suggestion";
            default: return "Autre";
        }
    }

    private static int categoryColor(String c) {
        switch (c == null ? "" : c) {
            case "probleme": return Ui.RED;
            case "paiement": return Ui.PURPLE;
            case "contenu": return Ui.BLUE;
            case "suggestion": return Ui.GREEN;
            default: return Ui.ACCENT;
        }
    }

    private TextView toggle(Context c, String label, boolean on, Runnable click) {
        TextView t = Ui.pill(c, label, on ? Ui.ACCENT : Ui.SURFACE_HIGH, on ? 0xFF1A1400 : Ui.TEXT);
        t.setTextSize(13);
        t.setPadding(Ui.dp(c, 16), Ui.dp(c, 8), Ui.dp(c, 16), Ui.dp(c, 8));
        t.setOnClickListener(v -> click.run());
        return t;
    }

    private void render() {
        if (!isAdded() || data == null) return;
        Context c = requireContext();
        content.removeAllViews();
        int open = data.optInt("open");
        setSubtitle(open == 0 ? "Aucun ticket à traiter" : open + " ticket(s) à traiter");
        if (getActivity() instanceof MainActivity) ((MainActivity) getActivity()).setTicketBadge(open);

        LinearLayout switcher = Ui.horizontal(c);
        switcher.setGravity(Gravity.CENTER_HORIZONTAL);
        switcher.setPadding(0, Ui.dp(c, 8), 0, Ui.dp(c, 6));
        switcher.addView(toggle(c, "À traiter (" + open + ")", !showAll, () -> { showAll = false; refresh(); }));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.dp(c, 10);
        switcher.addView(toggle(c, "Tous", showAll, () -> { showAll = true; refresh(); }), lp);
        content.addView(switcher);

        JSONArray list = data.optJSONArray("tickets");
        if (list == null || list.length() == 0) {
            content.addView(Ui.message(c, showAll ? "Aucun ticket." : "Rien à traiter. 👍"));
            return;
        }
        long now = System.currentTimeMillis();
        for (int i = 0; i < list.length(); i++) {
            content.addView(ticketCard(c, list.optJSONObject(i), now));
        }
    }

    private MaterialCardView ticketCard(Context c, JSONObject t, long now) {
        MaterialCardView card = Ui.card(c);
        LinearLayout in = Ui.inner(card);
        String cat = t.optString("category");
        boolean done = "done".equals(t.optString("status"));

        LinearLayout head = Ui.horizontal(c);
        head.addView(Ui.pill(c, category(cat), Ui.alpha(categoryColor(cat), 60), categoryColor(cat)));
        if (done) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
            p.leftMargin = Ui.dp(c, 6);
            head.addView(Ui.pill(c, "Traité", Ui.alpha(Ui.GREEN, 50), Ui.GREEN), p);
        }
        TextView when = Ui.text(c, Fmt.ago(t.optLong("at"), now) + " · " + ("site".equals(t.optString("source")) ? "site" : "appli"),
            12, Ui.DIM, false);
        when.setGravity(Gravity.END);
        head.addView(when, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        in.addView(head);

        TextView msg = Ui.text(c, t.optString("message"), 14.5f, Ui.TEXT, false);
        msg.setPadding(0, Ui.dp(c, 10), 0, Ui.dp(c, 6));
        msg.setTextIsSelectable(true);
        in.addView(msg);

        StringBuilder meta = new StringBuilder();
        if (!t.isNull("code") && !t.optString("code").isEmpty()) meta.append("Code ").append(t.optString("code"));
        if (!t.isNull("model") && !t.optString("model").isEmpty()) meta.append(meta.length() > 0 ? " · " : "").append(t.optString("model"));
        if (!t.isNull("app_version") && !t.optString("app_version").isEmpty())
            meta.append(meta.length() > 0 ? " · " : "").append("v").append(t.optString("app_version"));
        meta.append(meta.length() > 0 ? " · " : "").append(Fmt.dateTime(t.optLong("at")));
        TextView m = Ui.text(c, meta.toString(), 12, Ui.DIM, false);
        m.setTextIsSelectable(true);
        in.addView(m);

        LinearLayout actions = Ui.horizontal(c);
        actions.setPadding(0, Ui.dp(c, 8), 0, 0);
        String contact = t.isNull("contact") ? "" : t.optString("contact").trim();
        if (!contact.isEmpty()) {
            MaterialButton reply = new MaterialButton(c, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
            reply.setText(contact.contains("@") ? "Écrire : " + contact : "WhatsApp : " + contact);
            reply.setAllCaps(false);
            reply.setOnClickListener(v -> contact(contact));
            actions.addView(reply, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        }
        MaterialButton status = new MaterialButton(c);
        status.setText(done ? "Rouvrir" : "Marquer traité");
        status.setAllCaps(false);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT);
        sp.leftMargin = Ui.dp(c, 8);
        status.setOnClickListener(v -> setStatus(t.optLong("id"), done ? "open" : "done", status));
        actions.addView(status, sp);
        in.addView(actions);
        return card;
    }

    private void contact(String contact) {
        try {
            Intent i;
            if (contact.contains("@")) {
                i = new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + contact));
                i.putExtra(Intent.EXTRA_SUBJECT, "MISSA TV — votre demande");
            } else {
                String digits = contact.replaceAll("[^0-9+]", "");
                if (digits.startsWith("+")) digits = digits.substring(1);
                // Numéro local à 9 chiffres (Cameroun) : indicatif 237 ajouté.
                if (digits.length() == 9) digits = "237" + digits;
                i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + digits));
            }
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(requireContext(), "Aucune application pour ouvrir ce contact.", Toast.LENGTH_SHORT).show();
        }
    }

    private void setStatus(long id, String status, MaterialButton button) {
        button.setEnabled(false);
        Api.post(requireContext(), "/admin/tickets", "{\"id\":" + id + ",\"status\":\"" + status + "\"}", new Api.Callback() {
            @Override
            public void ok(byte[] body) {
                if (!isAdded()) return;
                Toast.makeText(requireContext(), "done".equals(status) ? "Ticket traité." : "Ticket rouvert.",
                    Toast.LENGTH_SHORT).show();
                refresh();
            }

            @Override
            public void fail(int code, String message) {
                if (!isAdded()) return;
                button.setEnabled(true);
                Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
            }
        });
    }
}
