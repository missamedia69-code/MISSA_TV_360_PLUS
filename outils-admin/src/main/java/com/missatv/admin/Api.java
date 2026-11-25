package com.missatv.admin;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Appels à l'API d'administration du site (mêmes adresses que la page /admin/). */
final class Api {
    static final String BASE = "https://missatv.pages.dev/api";

    interface Callback {
        void ok(byte[] body);

        void fail(int status, String message);
    }

    private static final ExecutorService POOL = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Api() {}

    static void get(Context c, String path, Callback cb) {
        call(Session.token(c), "GET", path, null, cb);
    }

    static void post(Context c, String path, String json, Callback cb) {
        call(Session.token(c), "POST", path, json, cb);
    }

    static void call(String token, String method, String path, String json, Callback cb) {
        POOL.execute(() -> {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(BASE + path).openConnection();
                conn.setRequestMethod(method);
                conn.setConnectTimeout(10_000);
                conn.setReadTimeout(20_000);
                conn.setRequestProperty("Authorization", "Bearer " + token);
                conn.setRequestProperty("User-Agent", "MISSA-Admin/2.0");
                if (json != null) {
                    conn.setDoOutput(true);
                    conn.setRequestProperty("Content-Type", "application/json");
                    try (OutputStream out = conn.getOutputStream()) {
                        out.write(json.getBytes(StandardCharsets.UTF_8));
                    }
                }
                int code = conn.getResponseCode();
                InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
                byte[] body = in == null ? new byte[0] : readAll(in);
                if (code == 200) {
                    MAIN.post(() -> cb.ok(body));
                } else {
                    String msg = code == 403 ? "Mot de passe refusé." : "Erreur du serveur (" + code + ").";
                    MAIN.post(() -> cb.fail(code, msg));
                }
            } catch (Exception e) {
                MAIN.post(() -> cb.fail(0, "Pas de connexion. Vérifiez Internet."));
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    private static byte[] readAll(InputStream in) throws Exception {
        try (InputStream input = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = input.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    static String text(byte[] body) {
        return new String(body, StandardCharsets.UTF_8);
    }
}
