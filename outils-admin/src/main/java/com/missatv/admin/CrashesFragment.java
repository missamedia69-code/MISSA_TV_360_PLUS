package com.missatv.admin;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.json.JSONArray;
import org.json.JSONObject;

/** Plantages remontés par l'application : résumé sur 14 jours, puis les 100 derniers. */
public class CrashesFragment extends BaseFragment {

    private JSONObject data;

    @Override
    protected void load() {
        Api.get(requireContext(), "/admin/crashes", new Api.Callback() {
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

    private static String kindLabel(String k) {
        if (k == null) return "Plantage";
        switch (k) {
            case "java": return "Plantage";
            case "memoire": return "Fermée faute de mémoire";
            case "natif": return "Plantage natif";
            case "bloquee": return "Appli figée";
            default: return "Autre";
        }
    }

    private void render() {
        if (!isAdded() || data == null) return;
        Context c = requireContext();
        content.removeAllViews();
        JSONArray list = data.optJSONArray("crashes");
        int count = list == null ? 0 : list.length();
        setSubtitle(count == 0 ? "Aucun plantage remonté" : count + " plantage(s) récents");

        JSONArray byKind = data.optJSONArray("byKind");
        if (byKind != null && byKind.length() > 0) {
            content.addView(Ui.section(c, "14 derniers jours"));
            MaterialCardView card = Ui.card(c);
            LinearLayout in = Ui.inner(card);
            long max = 0;
            for (int i = 0; i < byKind.length(); i++) max = Math.max(max, byKind.optJSONObject(i).optLong("n"));
            for (int i = 0; i < byKind.length(); i++) {
                JSONObject o = byKind.optJSONObject(i);
                in.addView(Ui.barRow(c, kindLabel(o.optString("kind")), o.optLong("n"), max, Ui.RED));
            }
            content.addView(card);
        }

        if (count == 0) {
            content.addView(Ui.message(c, "Aucun plantage. 🎉"));
            return;
        }
        content.addView(Ui.section(c, "Derniers plantages"));
        long now = System.currentTimeMillis();
        for (int i = 0; i < count; i++) {
            JSONObject o = list.optJSONObject(i);
            MaterialCardView card = Ui.card(c);
            LinearLayout in = Ui.inner(card);
            LinearLayout head = Ui.horizontal(c);
            head.addView(Ui.pill(c, kindLabel(o.optString("kind")), Ui.alpha(Ui.RED, 60), Ui.RED));
            TextView when = Ui.text(c, Fmt.ago(o.optLong("at"), now), 12, Ui.DIM, false);
            when.setGravity(android.view.Gravity.END);
            head.addView(when, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            in.addView(head);
            String screen = o.isNull("screen") ? "" : o.optString("screen");
            TextView title = Ui.text(c, firstLine(o.optString("trace")), 13.5f, Ui.TEXT, true);
            title.setPadding(0, Ui.dp(c, 8), 0, Ui.dp(c, 4));
            title.setMaxLines(2);
            in.addView(title);
            in.addView(Ui.text(c, "v" + o.optString("version") + " · Android " + o.optString("android") + " · "
                + o.optString("model") + (screen.isEmpty() ? "" : " · " + screen), 12, Ui.DIM, false));
            card.setOnClickListener(v -> showTrace(o));
            content.addView(card);
        }
    }

    private static String firstLine(String trace) {
        if (trace == null || trace.isEmpty()) return "(sans détail)";
        int nl = trace.indexOf('\n');
        return nl > 0 ? trace.substring(0, nl) : trace;
    }

    private void showTrace(JSONObject o) {
        Context c = requireContext();
        String trace = o.optString("trace");
        TextView t = Ui.text(c, trace, 11.5f, Ui.TEXT, false);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextIsSelectable(true);
        int p = Ui.dp(c, 16);
        t.setPadding(p, p, p, p);
        ScrollView sv = new ScrollView(c);
        sv.addView(t);
        new MaterialAlertDialogBuilder(c)
            .setTitle(kindLabel(o.optString("kind")) + " · " + Fmt.dateTime(o.optLong("at")))
            .setView(sv)
            .setPositiveButton("Fermer", null)
            .setNeutralButton("Copier", (d, w) -> {
                ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("plantage", trace));
                Toast.makeText(c, "Copié.", Toast.LENGTH_SHORT).show();
            })
            .show();
    }
}
