package com.missatv.admin;

import android.content.Context;
import android.content.Intent;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.appbar.MaterialToolbar;

/** Écran « Appareils » : la liste détaillée, ouverte depuis le tableau de bord ou Outils. */
public class DevicesActivity extends AppCompatActivity {

    static void open(Context c, String filter) {
        c.startActivity(new Intent(c, DevicesActivity.class).putExtra(DevicesFragment.ARG_FILTER, filter));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Session.has(this)) {
            finish();
            return;
        }
        setContentView(R.layout.activity_devices);
        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setTitle("Appareils");
        Drawable back = ContextCompat.getDrawable(this, androidx.appcompat.R.drawable.abc_ic_ab_back_material);
        if (back != null) {
            back = back.mutate();
            back.setColorFilter(Ui.TEXT, PorterDuff.Mode.SRC_IN);
            toolbar.setNavigationIcon(back);
        }
        toolbar.setNavigationOnClickListener(v -> finish());
        if (savedInstanceState == null) {
            String filter = getIntent().getStringExtra(DevicesFragment.ARG_FILTER);
            getSupportFragmentManager().beginTransaction()
                .replace(R.id.content, DevicesFragment.newInstance(filter == null ? "all" : filter))
                .commit();
        }
    }
}
