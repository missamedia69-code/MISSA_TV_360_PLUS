package com.missatv.admin;

import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.inputmethod.EditorInfo;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

/** Connexion : mot de passe administrateur, vérifié auprès du serveur puis gardé sur l'appareil. */
public class LoginActivity extends AppCompatActivity {

    private TextInputEditText password;
    private MaterialButton go;
    private TextView error;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setFitsSystemWindows(true);
        LinearLayout box = Ui.vertical(this);
        box.setGravity(Gravity.CENTER);
        int p = Ui.dp(this, 28);
        box.setPadding(p, p, p, p);

        TextView brand = Ui.text(this, "MISSA TV", 30, Ui.ACCENT, true);
        brand.setGravity(Gravity.CENTER);
        box.addView(brand);
        TextView sub = Ui.text(this, "Administration", 16, Ui.TEXT, true);
        sub.setGravity(Gravity.CENTER);
        box.addView(sub);
        TextView hint = Ui.text(this, "Entrez le mot de passe administrateur du site. Il sera gardé sur ce téléphone.",
            13.5f, Ui.DIM, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 8));
        box.addView(hint);

        TextInputLayout layout = new TextInputLayout(this, null,
            com.google.android.material.R.attr.textInputOutlinedStyle);
        layout.setHint("Mot de passe administrateur");
        layout.setEndIconMode(TextInputLayout.END_ICON_PASSWORD_TOGGLE);
        password = new TextInputEditText(layout.getContext());
        password.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        password.setImeOptions(EditorInfo.IME_ACTION_DONE);
        password.setOnEditorActionListener((v, id, e) -> {
            if (id == EditorInfo.IME_ACTION_DONE) {
                tryLogin();
                return true;
            }
            return false;
        });
        layout.addView(password);
        box.addView(layout, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT));

        error = Ui.text(this, "", 13, Ui.RED, false);
        error.setGravity(Gravity.CENTER);
        error.setPadding(0, Ui.dp(this, 8), 0, 0);
        box.addView(error);

        go = new MaterialButton(this);
        go.setText("Se connecter");
        go.setAllCaps(false);
        go.setOnClickListener(v -> tryLogin());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 12);
        box.addView(go, lp);

        scroll.addView(box);
        setContentView(scroll);
    }

    private void tryLogin() {
        String token = password.getText() == null ? "" : password.getText().toString().trim();
        if (token.isEmpty()) {
            error.setText("Entrez le mot de passe.");
            return;
        }
        go.setEnabled(false);
        go.setText("Vérification…");
        error.setText("");
        Api.call(token, "GET", "/admin/stats", null, new Api.Callback() {
            @Override
            public void ok(byte[] body) {
                Session.save(LoginActivity.this, token);
                startActivity(new Intent(LoginActivity.this, MainActivity.class));
                finish();
            }

            @Override
            public void fail(int status, String message) {
                go.setEnabled(true);
                go.setText("Se connecter");
                error.setText(status == 403 ? "Mot de passe incorrect." : message);
            }
        });
    }
}
