package com.missatv.admin;

import android.content.Intent;
import android.os.Bundle;
import android.view.MenuItem;

import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentTransaction;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.badge.BadgeDrawable;
import com.google.android.material.bottomnavigation.BottomNavigationView;

/**
 * Écran principal : barre du haut (titre, actualiser) et menu du bas
 * (Accueil, Statistiques, Tickets, Plantages, Plus). Les écrans restent en mémoire.
 */
public class MainActivity extends AppCompatActivity {

    private MaterialToolbar toolbar;
    private BottomNavigationView nav;
    private int currentId = R.id.nav_dashboard;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Session.has(this)) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }
        setContentView(R.layout.activity_main);
        toolbar = findViewById(R.id.toolbar);
        toolbar.inflateMenu(R.menu.top_bar);
        toolbar.setOnMenuItemClickListener(this::onTopMenu);
        nav = findViewById(R.id.bottom_nav);
        nav.setOnItemSelectedListener(item -> {
            show(item.getItemId());
            return true;
        });
        nav.setOnItemReselectedListener(item -> {
            BaseFragment f = current();
            if (f != null) f.refresh();
        });
        if (savedInstanceState != null) currentId = savedInstanceState.getInt("tab", R.id.nav_dashboard);
        show(currentId);
        nav.setSelectedItemId(currentId);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("tab", currentId);
    }

    private boolean onTopMenu(MenuItem item) {
        if (item.getItemId() == R.id.action_refresh) {
            BaseFragment f = current();
            if (f != null) f.refresh();
            return true;
        }
        return false;
    }

    private static String tag(int id) {
        return "tab_" + id;
    }

    private BaseFragment current() {
        Fragment f = getSupportFragmentManager().findFragmentByTag(tag(currentId));
        return f instanceof BaseFragment ? (BaseFragment) f : null;
    }

    private static BaseFragment create(int id) {
        if (id == R.id.nav_stats) return new StatsFragment();
        if (id == R.id.nav_tickets) return new TicketsFragment();
        if (id == R.id.nav_crashes) return new CrashesFragment();
        if (id == R.id.nav_more) return new MoreFragment();
        return new DashboardFragment();
    }

    private static String title(int id) {
        if (id == R.id.nav_stats) return "Statistiques";
        if (id == R.id.nav_tickets) return "Tickets";
        if (id == R.id.nav_crashes) return "Plantages";
        if (id == R.id.nav_more) return "Outils";
        return "MISSA TV · Admin";
    }

    private void show(int id) {
        FragmentManager fm = getSupportFragmentManager();
        FragmentTransaction tx = fm.beginTransaction();
        for (Fragment f : fm.getFragments()) {
            if (!tag(id).equals(f.getTag())) tx.hide(f);
        }
        Fragment target = fm.findFragmentByTag(tag(id));
        if (target == null) {
            tx.add(R.id.content, create(id), tag(id));
        } else {
            tx.show(target);
            if (target instanceof BaseFragment && id != currentId) ((BaseFragment) target).refresh();
        }
        tx.commit();
        currentId = id;
        toolbar.setTitle(title(id));
        toolbar.setSubtitle(null);
    }

    void setSubtitle(String s) {
        if (toolbar != null) toolbar.setSubtitle(s);
    }

    /** Pastille du nombre de tickets à traiter sur l'onglet Tickets. */
    void setTicketBadge(int open) {
        if (nav == null) return;
        if (open <= 0) {
            nav.removeBadge(R.id.nav_tickets);
            return;
        }
        BadgeDrawable badge = nav.getOrCreateBadge(R.id.nav_tickets);
        badge.setNumber(open);
        badge.setVisible(true);
    }
}
