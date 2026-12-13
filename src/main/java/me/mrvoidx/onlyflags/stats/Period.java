package me.mrvoidx.onlyflags.stats;

import java.util.Locale;

public enum Period {
    DAY("Today", "today", 1),
    WEEK("7 days", "last 7 days", 7),
    MONTH("30 days", "last 30 days", 30),
    ALL("All time", "all time", Stats.KEEP_DAYS);

    private final String title;
    private final String label;
    private final int days;

    Period(String title, String label, int days) {
        this.title = title;
        this.label = label;
        this.days = days;
    }

    public String title() {
        return title;
    }

    public String label() {
        return label;
    }

    public int days() {
        return days;
    }

    public static Period parse(String raw) {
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
