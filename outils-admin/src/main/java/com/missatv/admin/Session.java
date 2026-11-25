package com.missatv.admin;

import android.content.Context;
import android.content.SharedPreferences;

/** Mot de passe administrateur, gardé dans le stockage privé de l'application. */
final class Session {
    private static final String PREFS = "missa_admin";
    private static final String KEY = "token";

    private Session() {}

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static String token(Context c) {
        return prefs(c).getString(KEY, "");
    }

    static boolean has(Context c) {
        return !token(c).isEmpty();
    }

    static void save(Context c, String token) {
        prefs(c).edit().putString(KEY, token.trim()).apply();
    }

    static void clear(Context c) {
        prefs(c).edit().remove(KEY).apply();
    }
}
