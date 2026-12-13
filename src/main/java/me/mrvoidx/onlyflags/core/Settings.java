package me.mrvoidx.onlyflags.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.bukkit.configuration.file.FileConfiguration;

public record Settings(String mineSkinKey, String defaultCountry, String fallbackText, boolean protectColor,
                       boolean remember, boolean statistics, boolean updateChecker, List<String> pregenerate) {

    private static final Pattern CODE = Pattern.compile("[A-Z]{2}");

    public static Settings from(FileConfiguration config) {
        String country = config.getString("default-country", "").trim().toUpperCase(Locale.ROOT);
        List<String> codes = new ArrayList<>();
        for (String raw : config.getStringList("pregenerate")) {
            String code = raw.trim().toUpperCase(Locale.ROOT);
            if (CODE.matcher(code).matches() && !codes.contains(code)) {
                codes.add(code);
            }
        }
        return new Settings(
                config.getString("mineskin-api-key", "").trim(),
                CODE.matcher(country).matches() ? country : "",
                config.getString("fallback-text", ""),
                enabled(config, "protect-flag-color"),
                enabled(config, "remember-players"),
                enabled(config, "statistics"),
                enabled(config, "update-checker"),
                List.copyOf(codes));
    }

    public boolean hasApiKey() {
        return !mineSkinKey.isBlank();
    }

    private static boolean enabled(FileConfiguration config, String key) {
        return !"false".equalsIgnoreCase(config.getString(key, "true"));
    }
}
