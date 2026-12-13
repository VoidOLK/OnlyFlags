package me.mrvoidx.onlyflags.country;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class Countries {

    public static final String UNKNOWN = "XX";

    private static final Set<String> VALID = new HashSet<>();
    private static final Map<String, String> NAMES = new ConcurrentHashMap<>();

    static {
        VALID.addAll(Arrays.asList(Locale.getISOCountries()));
        VALID.add("XK");
    }

    private Countries() {
    }

    public static String normalize(String raw) {
        if (raw == null) {
            return null;
        }
        String code = raw.trim().toUpperCase(Locale.ROOT);
        return VALID.contains(code) ? code : null;
    }

    public static String name(String code) {
        if (code == null || UNKNOWN.equals(code)) {
            return "Unknown";
        }
        return NAMES.computeIfAbsent(code, c -> {
            String name = Locale.of("", c).getDisplayCountry(Locale.ENGLISH);
            return name.isBlank() ? c : name;
        });
    }

    public static String display(String code) {
        String name = name(code);
        if (code == null || UNKNOWN.equals(code) || name.equals(code)) {
            return name;
        }
        return name + " (" + code + ")";
    }
}
