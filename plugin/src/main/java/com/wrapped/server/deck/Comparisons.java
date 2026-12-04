package com.wrapped.server.deck;

import java.util.Locale;

public final class Comparisons {
    private Comparisons() {
    }

    public static String hours(long minutes) {
        double hours = minutes / 60.0;
        if (hours < 24) {
            return String.format(Locale.ROOT, "that's %.1f hours", hours);
        }
        double days = hours / 24;
        if (days < 365) {
            return "that's " + (long) days + " days nonstop";
        }
        double years = Math.round(days / 365 * 10) / 10.0;
        String text = years == Math.rint(years) ? String.valueOf((long) years)
                : String.format(Locale.ROOT, "%.1f", years);
        return "that's " + text + " years nonstop";
    }
}
