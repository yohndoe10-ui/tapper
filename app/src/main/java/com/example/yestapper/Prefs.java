package com.example.yestapper;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Small wrapper around the app's saved settings. */
final class Prefs {
    private static final String FILE = "settings";
    static final String TRIGGER = "trigger";
    static final String COORD = "coord";
    static final String COORD2 = "coord2";
    static final String DELAY = "delay";
    static final String QUICK = "quick";
    static final String STOP_AFTER = "stop_after";

    private Prefs() {}

    static SharedPreferences get(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static String trigger(Context c) {
        return get(c).getString(TRIGGER, "yes");
    }

    /** Lowercase, letters/digits/apostrophes only, single spaces. */
    static String normalize(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9' ]", " ").trim().replaceAll("\\s+", " ");
    }

    /** "go now, start it" -> ["go now", "start it"]. Commas separate alternative phrases. */
    static List<String> parsePhrases(String s) {
        List<String> out = new ArrayList<>();
        if (s == null) return out;
        for (String part : s.split(",")) {
            String p = normalize(part);
            if (!p.isEmpty() && !out.contains(p)) out.add(p);
        }
        return out;
    }

    static String coord(Context c) {
        return get(c).getString(COORD, "");
    }

    static String coord2(Context c) {
        return get(c).getString(COORD2, "");
    }

    static String delay(Context c) {
        return get(c).getString(DELAY, "1");
    }

    /** Parses seconds like "1", "0.5" or "2s" into milliseconds. -1 if invalid. */
    static long parseDelayMs(String s) {
        if (s == null) return -1;
        String cleaned = s.trim().toLowerCase().replaceAll("s$", "").trim();
        if (cleaned.isEmpty()) return -1;
        try {
            double secs = Double.parseDouble(cleaned);
            if (secs < 0 || secs > 600 || Double.isNaN(secs)) return -1;
            return Math.round(secs * 1000);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    static boolean quick(Context c) {
        return get(c).getBoolean(QUICK, false);
    }

    static boolean stopAfter(Context c) {
        return get(c).getBoolean(STOP_AFTER, false);
    }

    /** Parses "(0.102, 0.154)" or "0.102,0.154" (or pixels like "540, 1800"). Null if invalid. */
    static double[] parseCoord(String s) {
        if (s == null) return null;
        String cleaned = s.replaceAll("[()\\[\\]\\s]", "");
        String[] parts = cleaned.split(",");
        if (parts.length != 2) return null;
        try {
            double x = Double.parseDouble(parts[0]);
            double y = Double.parseDouble(parts[1]);
            if (x < 0 || y < 0 || Double.isNaN(x) || Double.isNaN(y)) return null;
            return new double[] {x, y};
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
