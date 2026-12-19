package com.example.yestapper;

import android.content.Context;
import android.content.SharedPreferences;

/** Small wrapper around the app's saved settings. */
final class Prefs {
    private static final String FILE = "settings";
    static final String COORD = "coord";
    static final String QUICK = "quick";
    static final String STOP_AFTER = "stop_after";

    private Prefs() {}

    static SharedPreferences get(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static String coord(Context c) {
        return get(c).getString(COORD, "");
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
