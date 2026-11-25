package com.missatv.admin;

import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Mise en forme des nombres et des dates, à la française. */
final class Fmt {
    private static final Locale FR = Locale.FRANCE;

    private Fmt() {}

    static String n(long v) {
        return NumberFormat.getIntegerInstance(FR).format(v);
    }

    static String fcfa(long v) {
        return n(v) + " FCFA";
    }

    static String pct(long part, long total) {
        if (total <= 0) return "—";
        return Math.round(part * 100.0 / total) + " %";
    }

    static String dateTime(long ms) {
        if (ms <= 0) return "—";
        return new SimpleDateFormat("dd/MM/yyyy HH:mm", FR).format(new Date(ms));
    }

    /** « il y a 5 min », « il y a 3 h », « il y a 2 j ». */
    static String ago(long ms, long now) {
        long s = Math.max(0, (now - ms) / 1000);
        if (s < 60) return "à l'instant";
        if (s < 3600) return "il y a " + (s / 60) + " min";
        if (s < 86400) return "il y a " + (s / 3600) + " h";
        return "il y a " + (s / 86400) + " j";
    }

    /** « 2026-11-25 » → « 25/11 » ; « 2026-11-25 14:00 » → « 14h ». */
    static String shortDay(String iso) {
        if (iso == null || iso.length() < 10) return "";
        return iso.substring(8, 10) + "/" + iso.substring(5, 7);
    }

    static String shortHour(String iso) {
        if (iso == null || iso.length() < 13) return "";
        return iso.substring(11, 13) + "h";
    }

    /** Nom d'un pays à partir de son code (CM → Cameroun). */
    static String country(String code) {
        if (code == null || code.length() != 2 || "?".equals(code)) return "Inconnu";
        String name = new Locale("", code).getDisplayCountry(FR);
        return name == null || name.isEmpty() ? code : name;
    }

    static String flag(String code) {
        if (code == null || code.length() != 2) return "🏳";
        int a = Character.codePointAt(code.toUpperCase(Locale.ROOT), 0) - 'A' + 0x1F1E6;
        int b = Character.codePointAt(code.toUpperCase(Locale.ROOT), 1) - 'A' + 0x1F1E6;
        return new String(Character.toChars(a)) + new String(Character.toChars(b));
    }
}
