package com.example.yestapper;

import android.content.Context;
import android.content.SharedPreferences;

/** Small wrapper around the app's saved settings. */
final class Prefs {
    private static final String FILE = "settings";
    static final String TARGET_TEXT = "target_text";
    static final String FALLBACK_XY = "fallback_xy";
    static final String QUICK = "quick";
    static final String STOP_AFTER = "stop_after";

    private Prefs() {}

    static SharedPreferences get(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static String targetText(Context c) {
        return get(c).getString(TARGET_TEXT, "Start");
    }

    static String fallbackXY(Context c) {
        return get(c).getString(FALLBACK_XY, "");
    }

    static boolean quick(Context c) {
        return get(c).getBoolean(QUICK, false);
    }

    static boolean stopAfter(Context c) {
        return get(c).getBoolean(STOP_AFTER, false);
    }

    /** Parses "540,1800" (spaces allowed). Returns null if empty or invalid. */
    static int[] parseXY(String s) {
        if (s == null) return null;
        String[] parts = s.trim().split("\\s*,\\s*");
        if (parts.length != 2) return null;
        try {
            int x = Integer.parseInt(parts[0].trim());
            int y = Integer.parseInt(parts[1].trim());
            if (x < 0 || y < 0) return null;
            return new int[] {x, y};
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
