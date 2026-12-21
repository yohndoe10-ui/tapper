package com.example.yestapper;

import android.content.Context;

import java.util.List;

/** One trigger tab: a phrase, a first tap, a delay and an optional second tap. */
final class Trigger {
    final int number;
    final List<String> phrases;
    final String coordText;
    final double[] coord;
    final long delayMs;
    final String coord2Text;
    final double[] coord2; // null = single tap only

    private Trigger(int number, List<String> phrases, String coordText, double[] coord,
                    long delayMs, String coord2Text, double[] coord2) {
        this.number = number;
        this.phrases = phrases;
        this.coordText = coordText;
        this.coord = coord;
        this.delayMs = delayMs;
        this.coord2Text = coord2Text;
        this.coord2 = coord2;
    }

    /** "Trigger 2 ("go now")" style label for messages. */
    String label() {
        return "Trigger " + number + " (\"" + String.join("\" / \"", phrases) + "\")";
    }

    /**
     * Checks one tab's fields. Returns an error message, or null if they're fine
     * (an empty phrase is fine too: that trigger is just switched off).
     */
    static String check(String phrase, String coord, String delay, String coord2) {
        if (Prefs.parsePhrases(phrase).isEmpty()) return null;
        if (Prefs.parseCoord(coord) == null) {
            return "First tap position should look like (0.102, 0.154)";
        }
        if (Prefs.parseDelayMs(delay) < 0) {
            return "Wait should be a number of seconds, like 1 or 0.5";
        }
        if (coord2 != null && !coord2.trim().isEmpty() && Prefs.parseCoord(coord2) == null) {
            return "Second tap position should look like (0.102, 0.154), or be left empty";
        }
        return null;
    }

    /** Loads trigger n from settings. Null if it's switched off (no phrase) or invalid. */
    static Trigger load(Context c, int n) {
        String phrase = Prefs.phrase(c, n);
        String coord = Prefs.coord(c, n).trim();
        String delay = Prefs.delay(c, n);
        String coord2 = Prefs.coord2(c, n).trim();
        List<String> phrases = Prefs.parsePhrases(phrase);
        if (phrases.isEmpty() || check(phrase, coord, delay, coord2) != null) return null;
        return new Trigger(n, phrases, coord, Prefs.parseCoord(coord), Prefs.parseDelayMs(delay),
                coord2, coord2.isEmpty() ? null : Prefs.parseCoord(coord2));
    }
}
