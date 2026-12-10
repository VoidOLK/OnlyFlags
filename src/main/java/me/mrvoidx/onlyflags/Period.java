package me.mrvoidx.onlyflags;

import java.util.Locale;

enum Period {
    DAY("Today", "today", 1),
    WEEK("Last 7 days", "last 7 days", 7),
    MONTH("Last 30 days", "last 30 days", 30),
    ALL("All time", "all time", Stats.KEEP_DAYS);

    final String title;
    final String label;
    final int days;

    Period(String title, String label, int days) {
        this.title = title;
        this.label = label;
        this.days = days;
    }

    static Period parse(String raw) {
        if (raw == null) {
            return null;
        }
        return switch (raw.toLowerCase(Locale.ROOT)) {
            case "day", "today" -> DAY;
            case "week" -> WEEK;
            case "month" -> MONTH;
            case "all" -> ALL;
            default -> null;
        };
    }
}
