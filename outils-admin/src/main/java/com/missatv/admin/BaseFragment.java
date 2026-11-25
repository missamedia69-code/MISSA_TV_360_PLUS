package com.missatv.admin;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.widget.NestedScrollView;
import androidx.fragment.app.Fragment;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

/** Écran défilant avec « tirer pour actualiser » ; chaque écran remplit [content] dans load(). */
public abstract class BaseFragment extends Fragment {

    protected SwipeRefreshLayout swipe;
    protected LinearLayout content;
    private boolean loadedOnce = false;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle state) {
        swipe = new SwipeRefreshLayout(requireContext());
        swipe.setColorSchemeColors(Ui.ACCENT);
        swipe.setProgressBackgroundColorSchemeColor(Ui.SURFACE_HIGH);
        NestedScrollView scroll = new NestedScrollView(requireContext());
        scroll.setFillViewport(true);
        content = Ui.vertical(requireContext());
        int p = Ui.dp(requireContext(), 14);
        content.setPadding(p, Ui.dp(requireContext(), 4), p, Ui.dp(requireContext(), 24));
        scroll.addView(content, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT));
        swipe.addView(scroll);
        swipe.setOnRefreshListener(this::refresh);
        return swipe;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        super.onViewCreated(view, state);
        if (!loadedOnce) {
            loadedOnce = true;
            content.addView(Ui.message(requireContext(), "Chargement…"));
        }
        refresh();
    }

    /** Recharge les données de l'écran. */
    public final void refresh() {
        if (!isAdded()) return;
        swipe.setRefreshing(true);
        load();
    }

    protected abstract void load();

    /** À appeler quand les données sont arrivées (ou en erreur). */
    protected void done() {
        if (swipe != null) swipe.setRefreshing(false);
    }

    protected void showError(int status, String message) {
        done();
        if (!isAdded()) return;
        if (status == 403) {
            // Mot de passe changé côté serveur : retour à l'écran de connexion.
            Session.clear(requireContext());
            startActivity(new Intent(requireContext(), LoginActivity.class));
            requireActivity().finish();
            return;
        }
        content.removeAllViews();
        content.addView(Ui.message(requireContext(), message + "\n\nTirez vers le bas pour réessayer."));
    }

    protected void setSubtitle(String s) {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).setSubtitle(s);
        } else if (getActivity() != null) {
            android.view.View t = getActivity().findViewById(R.id.toolbar);
            if (t instanceof com.google.android.material.appbar.MaterialToolbar) {
                ((com.google.android.material.appbar.MaterialToolbar) t).setSubtitle(s);
            }
        }
    }
}
